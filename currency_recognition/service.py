"""End-to-end orchestration for offline image-upload currency recognition."""

from __future__ import annotations

import json
from dataclasses import asdict, dataclass, field

from currency_recognition.config import (
    PROMPT_JSON_EXPERIMENTAL,
    PROMPT_PASS1_INSPECT,
    PROMPT_PASS2_COUNT,
    PROMPT_PASS2_TEXT_FALLBACK,
    PROMPT_REMOTE_CURRENCY_JSON,
    PROMPT_SINGLE_PASS,
    SUPPORTED_DENOMINATIONS,
    VALID_PROMPT_MODES,
    AppConfig,
)
from currency_recognition.gemini_client import GeminiClient, GeminiError
from currency_recognition.image_utils import (
    ImageQualityMetrics,
    ImageValidationError,
    prepare_image,
    split_two_regions,
)
from currency_recognition.ollama_client import (
    GenerateMetrics,
    OllamaClient,
    OllamaConnectionError,
    OllamaModelNotFoundError,
    OllamaResponseError,
    OllamaTimeoutError,
)
from currency_recognition.parser import (
    ParsedRecognition,
    calculate_total,
    extract_reported_note_count,
    looks_like_currency,
    parse_model_response,
)
from currency_recognition.tts import format_total_announcement


@dataclass
class RecognitionResult:
    """Complete API/UI response payload."""

    status: str  # ok | partial | unsupported | unclear | invalid_response | validation_error | ollama_error
    message: str
    counts: dict[str, int] = field(default_factory=dict)
    recognized_denominations: list[int] = field(default_factory=list)
    total_amount: int = 0
    total_notes: int = 0
    currency: str = "INR"
    announcement_text: str = ""
    supported_denominations: list[int] = field(
        default_factory=lambda: list(SUPPORTED_DENOMINATIONS)
    )
    unsupported_items: list[str] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)
    model: str = ""
    prompt_mode: str = "two_pass"
    parse_mode: str = "none"
    raw_responses: list[dict[str, str | int]] = field(default_factory=list)
    timings: dict[str, float | int | str] = field(default_factory=dict)
    image_info: dict[str, int | float | bool | str] = field(default_factory=dict)
    error_code: str | None = None

    def to_dict(self) -> dict:
        return asdict(self)


def _format_counts(counts: dict[int, int]) -> dict[str, int]:
    return {str(d): int(counts.get(d, 0)) for d in SUPPORTED_DENOMINATIONS}


def _aggregate_timings(steps: list[GenerateMetrics]) -> dict[str, float | int | str]:
    done_reasons = ",".join(s.done_reason for s in steps if s.done_reason)
    return {
        "passes": len(steps),
        "total_wall_seconds": round(sum(s.wall_seconds for s in steps), 3),
        "load_seconds": round(sum(s.load_seconds for s in steps), 3),
        "prompt_eval_seconds": round(sum(s.prompt_eval_seconds for s in steps), 3),
        "eval_seconds": round(sum(s.eval_seconds for s in steps), 3),
        "prompt_eval_tokens": sum(s.prompt_eval_count for s in steps),
        "eval_tokens": sum(s.eval_count for s in steps),
        "done_reasons": done_reasons,
    }


def _image_info_dict(metrics: ImageQualityMetrics) -> dict[str, int | float | bool | str]:
    return {
        "original_width": metrics.width,
        "original_height": metrics.height,
        "processed_width": metrics.processed_width,
        "processed_height": metrics.processed_height,
        "encoded_format": "JPEG",
        "jpeg_quality": metrics.jpeg_quality,
        "encoded_bytes": metrics.encoded_bytes,
        "base64_length": metrics.base64_length,
        "brightness_mean": metrics.brightness_mean,
        "edge_variance": metrics.edge_variance,
        "is_severely_unclear": metrics.is_severely_unclear,
    }


def _choose_best_parse(
    pass1_parsed: ParsedRecognition,
    pass2_parsed: ParsedRecognition,
) -> ParsedRecognition:
    """Prefer pass 2 when it extracted clearer counts, and never silently swallow invalid_response."""
    if pass2_parsed.status in ("ok", "partial"):
        if pass1_parsed.unsupported_items:
            merged_unsup = list(
                dict.fromkeys([*pass2_parsed.unsupported_items, *pass1_parsed.unsupported_items])
            )
            if merged_unsup and pass2_parsed.status == "ok":
                return ParsedRecognition(
                    status="partial",
                    counts=pass2_parsed.counts,
                    total_amount=pass2_parsed.total_amount,
                    total_notes=pass2_parsed.total_notes,
                    unsupported_items=merged_unsup,
                    warnings=list(dict.fromkeys([*pass1_parsed.warnings, *pass2_parsed.warnings])),
                    parse_mode=pass2_parsed.parse_mode,
                    message=(
                        "Recognized supported notes and detected unsupported denomination(s) "
                        "excluded from the total."
                    ),
                )
        return pass2_parsed
    if pass1_parsed.status in ("ok", "partial", "unsupported"):
        return pass1_parsed
    if pass2_parsed.status in ("unsupported", "invalid_response"):
        return pass2_parsed
    return pass2_parsed


class CurrencyRecognitionService:
    """High-level service combining image prep, local Ollama inference, and Python math."""

    def __init__(
        self,
        config: AppConfig | None = None,
        client: OllamaClient | None = None,
        gemini_client: GeminiClient | None = None,
    ) -> None:
        self.config = config or AppConfig()
        self.client = client or OllamaClient(self.config)
        if gemini_client is not None:
            self.gemini_client: GeminiClient | None = gemini_client
        elif client is None and self.config.remote_enabled:
            self.gemini_client = GeminiClient(self.config)
        else:
            # Avoid unexpected remote calls when callers inject a stub Ollama client for tests.
            self.gemini_client = None

    def recognize_bytes(
        self,
        raw_bytes: bytes,
        *,
        filename: str | None = None,
        prompt_mode: str | None = None,
    ) -> RecognitionResult:
        """Process an uploaded image entirely in-memory and return structured recognition output."""
        mode = (prompt_mode or self.config.prompt_mode).strip().lower()
        if mode not in VALID_PROMPT_MODES:
            return RecognitionResult(
                status="validation_error",
                error_code="invalid_prompt_mode",
                model=self.config.model,
                prompt_mode=mode,
                message=(
                    f"Unsupported prompt mode '{mode}'. "
                    f"Choose one of: {', '.join(sorted(VALID_PROMPT_MODES))}."
                ),
            )

        try:
            prepared = prepare_image(
                raw_bytes,
                filename=filename,
                max_side=self.config.max_image_side,
                jpeg_quality=self.config.jpeg_quality,
            )
        except ImageValidationError as exc:
            return RecognitionResult(
                status="validation_error",
                error_code="invalid_image",
                model=self.config.model,
                prompt_mode=mode,
                message=str(exc),
            )

        warnings = list(prepared.metrics.warnings)
        img_info = _image_info_dict(prepared.metrics)

        # Short-circuit severely dark/blank/heavily blurred images before spending ~8–10s on CPU.
        if self.config.check_image_quality and prepared.metrics.is_severely_unclear:
            return RecognitionResult(
                status="unclear",
                error_code="low_image_quality",
                model=self.config.model,
                prompt_mode=mode,
                warnings=warnings,
                image_info=img_info,
                message=(
                    "The uploaded image appears too blurry, dark, or blank to read reliably. "
                    "Please upload a sharp, well-lit image of the currency notes."
                ),
            )

        raw_responses: list[dict[str, str | int]] = []
        timing_steps: list[GenerateMetrics] = []

        # Primary recognition path: remote vision model when configured & enabled.
        # Falls back automatically to local Ollama moondream:1.8b on any remote failure.
        if self.gemini_client is not None and self.gemini_client.configured:
            try:
                remote_res = self.gemini_client.generate(
                    PROMPT_REMOTE_CURRENCY_JSON,
                    prepared.base64_jpeg,
                    mime_type="image/jpeg",
                )
                remote_obj = json.loads(remote_res.text)
                if not isinstance(remote_obj, dict) or "notes" not in remote_obj:
                    raise ValueError("Remote response missing expected JSON 'notes' field.")
                remote_parsed = parse_model_response(remote_res.text)
                if remote_parsed.status != "invalid_response":
                    remote_metrics = {
                        "passes": 1,
                        "total_wall_seconds": remote_res.metrics.wall_seconds,
                        "load_seconds": 0.0,
                        "prompt_eval_seconds": 0.0,
                        "eval_seconds": remote_res.metrics.wall_seconds,
                        "prompt_eval_tokens": remote_res.metrics.prompt_tokens,
                        "eval_tokens": remote_res.metrics.output_tokens,
                        "done_reasons": "stop",
                    }
                    all_warnings = list(dict.fromkeys([*warnings, *remote_parsed.warnings]))
                    announcement = (
                        format_total_announcement(remote_parsed.total_amount)
                        if remote_parsed.status in ("ok", "partial") and remote_parsed.total_amount > 0
                        else ""
                    )
                    formatted_counts = _format_counts(remote_parsed.counts)
                    recognized_denoms = [int(d) for d, c in formatted_counts.items() if c > 0]
                    return RecognitionResult(
                        status=remote_parsed.status,
                        message=remote_parsed.message,
                        counts=formatted_counts,
                        recognized_denominations=recognized_denoms,
                        total_amount=remote_parsed.total_amount,
                        total_notes=remote_parsed.total_notes,
                        announcement_text=announcement,
                        unsupported_items=remote_parsed.unsupported_items,
                        warnings=all_warnings,
                        model="primary",
                        prompt_mode=mode,
                        parse_mode=remote_parsed.parse_mode,
                        raw_responses=[
                            {
                                "step": "primary",
                                "prompt": "currency_json",
                                "response": remote_res.text,
                                "eval_tokens": remote_res.metrics.output_tokens,
                                "done_reason": "stop",
                            }
                        ],
                        timings=remote_metrics,
                        image_info=img_info,
                    )
                warnings.append("Primary recognition returned an invalid format; used local offline fallback.")
            except (GeminiError, ValueError):
                warnings.append("Primary recognition unavailable; used local offline fallback.")

        try:
            if mode == "two_pass":
                # Pass 1: neutral full description avoids leading-question hallucinations and
                # often captures both note count and denomination cleanly when num_predict is sufficient.
                r1 = self.client.generate(PROMPT_PASS1_INSPECT, prepared.base64_jpeg)
                raw_responses.append(
                    {
                        "step": "inspect",
                        "prompt": PROMPT_PASS1_INSPECT,
                        "response": r1.text,
                        "eval_tokens": r1.metrics.eval_count,
                        "done_reason": r1.metrics.done_reason,
                    }
                )
                timing_steps.append(r1.metrics)

                parsed1 = parse_model_response(r1.text)
                if r1.metrics.done_reason == "length":
                    warnings.append(
                        f"Pass 1 hit max tokens ({self.config.num_predict}); consider raising num_predict."
                    )

                # If pass 1 already extracted explicit supported/unsupported denominations,
                # check whether 2 banknotes were described while fewer than 2 counts were resolved.
                # If so, run neutral inspection on each half split along the clearest gap so
                # moondream:1.8b gets full CLIP resolution for each note (front or back).
                reported_count = extract_reported_note_count(r1.text)
                if (
                    reported_count == 2
                    and parsed1.total_notes < 2
                    and prepared.processed is not None
                    and looks_like_currency(r1.text)
                ):
                    region_a, region_b = split_two_regions(prepared.processed)
                    combined_counts: dict[int, int] = {}
                    combined_unsupported: list[str] = []
                    combined_warnings: list[str] = []
                    regions_ok = 0
                    for r_label, r_b64 in (region_a, region_b):
                        rr = self.client.generate(PROMPT_PASS1_INSPECT, r_b64)
                        raw_responses.append(
                            {
                                "step": r_label,
                                "prompt": PROMPT_PASS1_INSPECT,
                                "response": rr.text,
                                "eval_tokens": rr.metrics.eval_count,
                                "done_reason": rr.metrics.done_reason,
                            }
                        )
                        timing_steps.append(rr.metrics)
                        rp = parse_model_response(rr.text)
                        if rp.status in ("ok", "partial"):
                            regions_ok += 1
                            for denom, cnt in rp.counts.items():
                                combined_counts[denom] = combined_counts.get(denom, 0) + cnt
                            combined_unsupported.extend(rp.unsupported_items)
                            combined_warnings.extend(rp.warnings)
                        elif rp.status == "unsupported":
                            regions_ok += 1
                            combined_unsupported.extend(rp.unsupported_items)
                            combined_warnings.extend(rp.warnings)

                    if regions_ok == 2 and (combined_counts or combined_unsupported):
                        dedup_unsup = list(dict.fromkeys(combined_unsupported))
                        total_notes = sum(combined_counts.values())
                        total_amount = calculate_total(combined_counts)
                        if combined_counts and dedup_unsup:
                            status_val = "partial"
                            msg_val = (
                                "Recognized supported notes across both regions and detected "
                                "unsupported denomination(s) excluded from the total."
                            )
                        elif combined_counts:
                            status_val = "ok"
                            msg_val = (
                                f"Recognized {total_notes} supported note(s) across 2 regions "
                                f"totaling ₹{total_amount:,}."
                            )
                        else:
                            status_val = "unsupported"
                            msg_val = (
                                "Only unsupported denomination(s) or foreign currency were detected. "
                                "Supported INR notes: ₹10, ₹20, ₹50, ₹100, ₹200, ₹500."
                            )
                        parsed = ParsedRecognition(
                            status=status_val,
                            counts=combined_counts,
                            total_amount=total_amount,
                            total_notes=total_notes,
                            unsupported_items=dedup_unsup,
                            warnings=list(dict.fromkeys([
                                "Split image into 2 regions along the clearest gap because 2 banknotes were described in the full image.",
                            ])),
                            parse_mode="text",
                            message=msg_val,
                        )
                        model_used = r1.model
                    elif parsed1.status in ("ok", "partial", "unsupported"):
                        parsed = parsed1
                        model_used = r1.model
                    else:
                        parsed = ParsedRecognition(
                            status="unclear",
                            warnings=list(dict.fromkeys([*parsed1.warnings, *combined_warnings])),
                            parse_mode="text",
                            message=(
                                "Detected multiple banknotes, but could not clearly read both "
                                "denominations. Upload separate sharp photos if possible."
                            ),
                        )
                        model_used = r1.model
                elif parsed1.status in ("ok", "partial", "unsupported"):
                    parsed = parsed1
                    model_used = r1.model
                elif not looks_like_currency(r1.text):
                    if parsed1.status == "invalid_response":
                        return RecognitionResult(
                            status="invalid_response",
                            error_code="invalid_model_response",
                            model=r1.model,
                            prompt_mode=mode,
                            parse_mode=parsed1.parse_mode,
                            warnings=warnings + parsed1.warnings,
                            raw_responses=raw_responses,
                            timings=_aggregate_timings(timing_steps),
                            image_info=img_info,
                            message=parsed1.message,
                        )
                    return RecognitionResult(
                        status="unclear",
                        error_code="no_currency_detected",
                        model=r1.model,
                        prompt_mode=mode,
                        parse_mode=parsed1.parse_mode,
                        warnings=warnings + parsed1.warnings,
                        raw_responses=raw_responses,
                        timings=_aggregate_timings(timing_steps),
                        image_info=img_info,
                        message=(
                            "No clear Indian currency notes were detected in this image. "
                            "Upload a clear photo showing the front or back of the notes."
                        ),
                    )
                else:
                    # Pass 2: reuses warm Ollama image KV cache (~0.2s prompt eval on CPU).
                    r2 = self.client.generate(PROMPT_PASS2_COUNT, prepared.base64_jpeg)
                    raw_responses.append(
                        {
                            "step": "denomination",
                            "prompt": PROMPT_PASS2_COUNT,
                            "response": r2.text,
                            "eval_tokens": r2.metrics.eval_count,
                            "done_reason": r2.metrics.done_reason,
                        }
                    )
                    timing_steps.append(r2.metrics)
                    parsed2 = parse_model_response(r2.text)
                    model_used = r2.model

                    # If pass 2 returned empty/garbled output, retry once with printed-text prompt.
                    if parsed2.status == "invalid_response":
                        r3 = self.client.generate(PROMPT_PASS2_TEXT_FALLBACK, prepared.base64_jpeg)
                        raw_responses.append(
                            {
                                "step": "text_fallback",
                                "prompt": PROMPT_PASS2_TEXT_FALLBACK,
                                "response": r3.text,
                                "eval_tokens": r3.metrics.eval_count,
                                "done_reason": r3.metrics.done_reason,
                            }
                        )
                        timing_steps.append(r3.metrics)
                        parsed3 = parse_model_response(r3.text)
                        parsed = _choose_best_parse(parsed1, parsed3)
                        model_used = r3.model
                    else:
                        parsed = _choose_best_parse(parsed1, parsed2)

            elif mode == "single_pass":
                r1 = self.client.generate(PROMPT_SINGLE_PASS, prepared.base64_jpeg)
                raw_responses.append(
                    {
                        "step": "single",
                        "prompt": PROMPT_SINGLE_PASS,
                        "response": r1.text,
                        "eval_tokens": r1.metrics.eval_count,
                        "done_reason": r1.metrics.done_reason,
                    }
                )
                timing_steps.append(r1.metrics)
                parsed = parse_model_response(r1.text)
                model_used = r1.model

            else:  # json experimental
                r1 = self.client.generate(PROMPT_JSON_EXPERIMENTAL, prepared.base64_jpeg)
                raw_responses.append(
                    {
                        "step": "json",
                        "prompt": PROMPT_JSON_EXPERIMENTAL,
                        "response": r1.text,
                        "eval_tokens": r1.metrics.eval_count,
                        "done_reason": r1.metrics.done_reason,
                    }
                )
                timing_steps.append(r1.metrics)
                parsed = parse_model_response(r1.text)
                model_used = r1.model

        except OllamaModelNotFoundError as exc:
            return RecognitionResult(
                status="ollama_error",
                error_code="model_not_found",
                model=self.config.model,
                prompt_mode=mode,
                warnings=warnings,
                image_info=img_info,
                message=str(exc),
            )
        except OllamaTimeoutError as exc:
            return RecognitionResult(
                status="ollama_error",
                error_code="ollama_timeout",
                model=self.config.model,
                prompt_mode=mode,
                warnings=warnings,
                image_info=img_info,
                message=str(exc),
            )
        except OllamaConnectionError as exc:
            return RecognitionResult(
                status="ollama_error",
                error_code="ollama_connection_error",
                model=self.config.model,
                prompt_mode=mode,
                warnings=warnings,
                image_info=img_info,
                message=str(exc),
            )
        except OllamaResponseError as exc:
            return RecognitionResult(
                status="ollama_error",
                error_code="ollama_response_error",
                model=self.config.model,
                prompt_mode=mode,
                warnings=warnings,
                image_info=img_info,
                message=str(exc),
            )

        all_warnings = list(dict.fromkeys([*warnings, *parsed.warnings]))
        announcement = (
            format_total_announcement(parsed.total_amount)
            if parsed.status in ("ok", "partial") and parsed.total_amount > 0
            else ""
        )
        formatted_counts = _format_counts(parsed.counts)
        recognized_denoms = [int(d) for d, c in formatted_counts.items() if c > 0]
        return RecognitionResult(
            status=parsed.status,
            message=parsed.message,
            counts=formatted_counts,
            recognized_denominations=recognized_denoms,
            total_amount=parsed.total_amount,
            total_notes=parsed.total_notes,
            announcement_text=announcement,
            unsupported_items=parsed.unsupported_items,
            warnings=all_warnings,
            model=model_used,
            prompt_mode=mode,
            parse_mode=parsed.parse_mode,
            raw_responses=raw_responses,
            timings=_aggregate_timings(timing_steps),
            image_info=img_info,
            error_code="invalid_model_response" if parsed.status == "invalid_response" else None,
        )
