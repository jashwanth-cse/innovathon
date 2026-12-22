"""Comprehensive unit and API tests for currency_recognition (offline, no network needed)."""

from __future__ import annotations

import io
import json
from dataclasses import dataclass
from unittest.mock import MagicMock

import pytest
import requests
from PIL import Image, ImageDraw, ImageFilter, ImageFont

from currency_recognition.app import create_app
from currency_recognition.config import SUPPORTED_DENOMINATIONS, AppConfig, load_env_file
from currency_recognition.gemini_client import (
    GeminiAPIError,
    GeminiClient,
    GeminiConfigError,
    GeminiMetrics,
    GeminiResult,
    GeminiTimeoutError,
)
from currency_recognition.image_utils import ImageValidationError, prepare_image
from currency_recognition.ollama_client import (
    GenerateMetrics,
    GenerateResult,
    OllamaClient,
    OllamaConnectionError,
    OllamaModelNotFoundError,
    OllamaResponseError,
    OllamaTimeoutError,
)
from currency_recognition.parser import calculate_total, looks_like_currency, parse_model_response
from currency_recognition.service import CurrencyRecognitionService
from currency_recognition.tts import TTSError, format_total_announcement, synthesize_wav


def _make_note_image_bytes(
    text: str = "Rs 500",
    *,
    size: tuple[int, int] = (640, 320),
    bg: tuple[int, int, int] = (185, 190, 180),
    fmt: str = "JPEG",
    blur_radius: float = 0.0,
) -> bytes:
    img = Image.new("RGB", size, bg)
    draw = ImageDraw.Draw(img)
    draw.rectangle([16, 16, size[0] - 16, size[1] - 16], outline=(35, 40, 35), width=5)
    try:
        font_lg = ImageFont.truetype("arial.ttf", max(24, size[1] // 4))
        font_sm = ImageFont.truetype("arial.ttf", max(14, size[1] // 11))
    except OSError:
        font_lg = ImageFont.load_default()
        font_sm = ImageFont.load_default()
    draw.text((32, 32), "RESERVE BANK OF INDIA", fill=(20, 25, 20), font=font_sm)
    draw.text((36, size[1] // 2 - 20), text, fill=(10, 15, 10), font=font_lg)
    if blur_radius > 0:
        img = img.filter(ImageFilter.GaussianBlur(radius=blur_radius))
    buf = io.BytesIO()
    img.save(buf, format=fmt)
    return buf.getvalue()


def _fake_metrics(wall: float = 2.0) -> GenerateMetrics:
    return GenerateMetrics(
        wall_seconds=wall,
        load_seconds=0.01,
        prompt_eval_seconds=1.1,
        eval_seconds=0.8,
        prompt_eval_count=750,
        eval_count=25,
    )


class _StubOllamaClient:
    def __init__(self, responses: list[str] | None = None, error: Exception | None = None) -> None:
        self._responses = list(responses or [])
        self._error = error
        self.calls: list[str] = []

    def check_health(self):
        from currency_recognition.ollama_client import OllamaHealth

        if isinstance(self._error, OllamaConnectionError):
            return OllamaHealth(
                reachable=False,
                model_available=False,
                model="moondream:1.8b",
                url="http://localhost:11434",
                error=str(self._error),
            )
        return OllamaHealth(
            reachable=True,
            model_available=True,
            model="moondream:1.8b",
            url="http://localhost:11434",
            available_models=("moondream:1.8b",),
        )

    def generate(self, prompt: str, image_b64: str) -> GenerateResult:
        self.calls.append(prompt)
        if self._error is not None:
            raise self._error
        text = self._responses.pop(0) if self._responses else ""
        return GenerateResult(text=text, model="moondream:1.8b", metrics=_fake_metrics())


# ---------------------------------------------------------------------------
# Parser & Python calculation tests
# ---------------------------------------------------------------------------

def test_calculate_total_all_supported_denominations() -> None:
    counts = {10: 3, 20: 2, 50: 1, 100: 4, 200: 1, 500: 2}
    # 30 + 40 + 50 + 400 + 200 + 1000 = 1720
    assert calculate_total(counts) == 1720


def test_calculate_total_rejects_unsupported_and_negative() -> None:
    with pytest.raises(ValueError):
        calculate_total({2000: 1})
    with pytest.raises(ValueError):
        calculate_total({100: -1})
    with pytest.raises(ValueError):
        calculate_total({100: True})  # type: ignore[dict-item]


def test_parse_valid_json_notes_dict_ignores_wrong_model_total() -> None:
    raw = json.dumps(
        {
            "notes": {"10": 1, "20": 0, "50": 2, "100": 1, "200": 1, "500": 2},
            "total": 999999,  # Must be ignored in favor of Python computation
            "unsupported": [],
            "unclear": False,
        }
    )
    res = parse_model_response(raw)
    assert res.status == "ok"
    assert res.parse_mode == "json"
    assert res.counts == {10: 1, 50: 2, 100: 1, 200: 1, 500: 2}
    assert res.total_notes == 7
    assert res.total_amount == 10 + 100 + 100 + 200 + 1000


def test_parse_fenced_json_denominations_list_with_unsupported() -> None:
    raw = """Here is the result:
```json
{
  "denominations": [
    {"value": 500, "count": 1},
    {"value": 2000, "count": 1}
  ],
  "unclear": false
}
```"""
    res = parse_model_response(raw)
    assert res.status == "partial"
    assert res.counts == {500: 1}
    assert res.total_amount == 500
    assert "₹2000 (count: 1)" in res.unsupported_items


def test_parse_moondream_bbox_json_is_rejected_as_invalid() -> None:
    raw = (
        '{"notes": [{"10": 0, "20": 0, "50": 0, "100": 0, "200": 0, "500": 0}],'
        '"unsupported": [], "unclear": false, "in": [0.0, 0.68, 0.99, 0.87]}'
    )
    res = parse_model_response(raw)
    assert res.status == "invalid_response"
    assert res.total_amount == 0


def test_parse_json_invalid_types_and_negative_counts() -> None:
    assert parse_model_response('{"notes": {"500": -2}}').status == "invalid_response"
    assert parse_model_response('{"notes": {"500": "two"}}').status == "invalid_response"
    assert parse_model_response('{"notes": "bad"}').status == "invalid_response"
    assert parse_model_response('{"notes": {"500": 999}}').status == "invalid_response"


def test_parse_natural_language_counted_phrases() -> None:
    res = parse_model_response("I see one 500 rupee note and two 100 rupee notes on the table.")
    assert res.status == "ok"
    assert res.parse_mode == "text"
    assert res.counts == {100: 2, 500: 1}
    assert res.total_amount == 700
    assert res.total_notes == 3


def test_parse_natural_language_ordinals() -> None:
    raw = (
        "There are three Indian rupee notes visible in the image. The value of each note "
        "is printed on it, with the first note being worth 100 rupee, the second note "
        "being worth 50 rupee, and the third note being worth 20 rupee."
    )
    res = parse_model_response(raw)
    assert res.status == "ok"
    assert res.counts == {20: 1, 50: 1, 100: 1}
    assert res.total_amount == 170
    assert res.total_notes == 3


def test_parse_kv_lines() -> None:
    res = parse_model_response("500: 2\n200: 1\n10: 3")
    assert res.status == "ok"
    assert res.counts == {10: 3, 200: 1, 500: 2}
    assert res.total_amount == 1230


def test_parse_unsupported_inr_and_foreign_currency() -> None:
    res_2000 = parse_model_response("The image shows a pink Indian banknote printed with Rs. 2000.")
    assert res_2000.status == "unsupported"
    assert res_2000.total_amount == 0
    assert "₹2000" in res_2000.unsupported_items

    res_usd = parse_model_response("There is a $20 USD bill on the desk.")
    assert res_usd.status == "unsupported"
    assert res_usd.total_amount == 0


def test_parse_plural_shared_denomination_and_word_form() -> None:
    raw = (
        'The image shows two Indian banknotes, both of which are green in color. '
        'The text "Reserve Bank of India" is visible on both of them. '
        'The banknotes are of the Indian Rupee denomination, with the value of 50 Rupees displayed on them.'
    )
    res = parse_model_response(raw)
    assert res.status == "ok"
    assert res.counts == {50: 2}
    assert res.total_notes == 2
    assert res.total_amount == 100

    # Word form
    res_word = parse_model_response(
        'The image shows a green banknote with "fifty Rupees" printed on it.'
    )
    assert res_word.status == "ok"
    assert res_word.counts == {50: 1}
    assert res_word.total_amount == 50


def test_parse_banknote_singular_and_plural_without_bogus_warning() -> None:
    res = parse_model_response("The image features a man holding a 100 Indian Rupee banknote.")
    assert res.status == "ok"
    assert res.counts == {100: 1}
    assert res.total_notes == 1
    assert res.total_amount == 100
    assert res.warnings == []

    res_pair = parse_model_response("There are two 50 Indian Rupee banknotes on the table.")
    assert res_pair.status == "ok"
    assert res_pair.counts == {50: 2}
    assert res_pair.total_notes == 2
    assert res_pair.total_amount == 100
    assert res_pair.warnings == []

    res_another = parse_model_response("I see a 50 Rupee banknote and another 50 Rupee banknote.")
    assert res_another.status == "ok"
    assert res_another.counts == {50: 2}
    assert res_another.total_amount == 100
    assert res_another.warnings == []


def test_parse_contrast_two_notes_does_not_double_count() -> None:
    raw = "The image shows two banknotes, one of which is a 50 Rupee banknote and the other a 500 Rupee banknote."
    res = parse_model_response(raw)
    assert res.status == "ok"
    assert res.counts == {50: 1, 500: 1}
    assert res.total_notes == 2
    assert res.total_amount == 550


def test_parse_each_note_phrase() -> None:
    res = parse_model_response(
        "There are two Indian rupee notes visible in the image. The value of each note is 500 Indian Rupee."
    )
    assert res.status == "ok"
    assert res.counts == {500: 2}
    assert res.total_amount == 1000


def test_parse_unclear_empty_and_garbled_responses() -> None:
    assert parse_model_response("").status == "invalid_response"
    assert parse_model_response("รับมารทรามารทรามารทรามารทรามารทรามารทราม").status == "invalid_response"
    assert parse_model_response("note note note note note note note note note note").status == "invalid_response"
    assert parse_model_response("The image is too blurry to read.").status == "unclear"


def test_parse_decimal_rupee_hallucination() -> None:
    res = parse_model_response(
        "The first note is worth 0.25 rupee and the second note is worth 0.35 rupee."
    )
    assert res.status == "unsupported"
    assert res.total_amount == 0
    assert any("fractional" in w.lower() for w in res.warnings)


def test_looks_like_currency_gatekeeper() -> None:
    assert looks_like_currency("There is a red circle on a white background.") is False
    assert looks_like_currency("The image is blurry and out of focus.") is False
    assert looks_like_currency("A 500 rupee banknote from Reserve Bank of India.") is True


# ---------------------------------------------------------------------------
# Image preprocessing & quality tests
# ---------------------------------------------------------------------------

def test_prepare_image_resizes_large_image_and_converts_rgba() -> None:
    raw = _make_note_image_bytes("Rs 100", size=(1600, 800), fmt="PNG")
    # Re-save as RGBA PNG to verify alpha flattening
    rgba = Image.open(io.BytesIO(raw)).convert("RGBA")
    buf = io.BytesIO()
    rgba.save(buf, format="PNG")
    prepared = prepare_image(buf.getvalue(), filename="note.png", max_side=512)
    assert prepared.metrics.width == 1600
    assert prepared.metrics.height == 800
    assert prepared.metrics.processed_width == 512
    assert prepared.metrics.processed_height == 256
    assert prepared.metrics.encoded_bytes > 0
    assert len(prepared.base64_jpeg) > 100


def test_prepare_image_flags_blank_and_dark_images() -> None:
    dark = Image.new("RGB", (300, 200), (2, 2, 2))
    buf = io.BytesIO()
    dark.save(buf, format="JPEG")
    prepared = prepare_image(buf.getvalue(), filename="dark.jpg")
    assert prepared.metrics.is_severely_unclear is True
    assert prepared.metrics.warnings


def test_prepare_image_rejects_invalid_and_unsupported_files() -> None:
    with pytest.raises(ImageValidationError):
        prepare_image(b"", filename="empty.jpg")
    with pytest.raises(ImageValidationError):
        prepare_image(b"not an image", filename="bad.jpg")
    with pytest.raises(ImageValidationError):
        prepare_image(_make_note_image_bytes(), filename="notes.pdf")
    tiny = Image.new("RGB", (20, 20), (100, 100, 100))
    buf = io.BytesIO()
    tiny.save(buf, format="PNG")
    with pytest.raises(ImageValidationError):
        prepare_image(buf.getvalue(), filename="tiny.png")


# ---------------------------------------------------------------------------
# Ollama client error handling tests
# ---------------------------------------------------------------------------

def test_ollama_client_rejects_remote_url_in_offline_mode() -> None:
    client = OllamaClient(AppConfig(ollama_base_url="https://example.com"))
    with pytest.raises(OllamaConnectionError):
        client.generate("test", "abc")
    health = client.check_health()
    assert health.reachable is False


def test_ollama_client_handles_connection_timeout_404_and_bad_json() -> None:
    sess = MagicMock()
    client = OllamaClient(AppConfig(), session=sess)

    sess.post.side_effect = requests.exceptions.ConnectionError("refused")
    with pytest.raises(OllamaConnectionError):
        client.generate("p", "img")

    sess.post.side_effect = requests.exceptions.Timeout("timeout")
    with pytest.raises(OllamaTimeoutError):
        client.generate("p", "img")

    sess.post.side_effect = None
    resp_404 = MagicMock(status_code=404)
    sess.post.return_value = resp_404
    with pytest.raises(OllamaModelNotFoundError):
        client.generate("p", "img")

    resp_500 = MagicMock(status_code=500)
    resp_500.json.return_value = {"error": "runner crashed"}
    sess.post.return_value = resp_500
    with pytest.raises(OllamaResponseError, match="runner crashed"):
        client.generate("p", "img")

    resp_bad = MagicMock(status_code=200)
    resp_bad.json.return_value = {"unexpected": 123}
    sess.post.return_value = resp_bad
    with pytest.raises(OllamaResponseError, match="missing a string"):
        client.generate("p", "img")


# ---------------------------------------------------------------------------
# Service & Flask API tests
# ---------------------------------------------------------------------------

def test_service_two_pass_happy_path_and_non_currency_short_circuit() -> None:
    img_bytes = _make_note_image_bytes("Rs 500")
    # Pass 1 gives currency cue without denomination -> triggers pass 2
    stub = _StubOllamaClient(
        [
            "The image shows Indian currency notes from Reserve Bank of India.",
            "I see two 500 rupee notes and one 50 rupee note.",
        ]
    )
    service = CurrencyRecognitionService(AppConfig(prompt_mode="two_pass"), client=stub)  # type: ignore[arg-type]
    result = service.recognize_bytes(img_bytes, filename="notes.jpg")
    assert result.status == "ok"
    assert result.counts == {"10": 0, "20": 0, "50": 1, "100": 0, "200": 0, "500": 2}
    assert result.total_amount == 1050
    assert result.total_notes == 3
    assert result.image_info["base64_length"] > 100
    assert len(stub.calls) == 2

    # Pass 1 already extracts full counts -> stops at 1 pass (faster + avoids pass-2 loops)
    fast_stub = _StubOllamaClient(
        [
            'The image shows two Indian banknotes with the value of 50 Rupees displayed on them.'
        ]
    )
    fast_res = CurrencyRecognitionService(AppConfig(prompt_mode="two_pass"), client=fast_stub).recognize_bytes(  # type: ignore[arg-type]
        img_bytes, filename="two50.jpg"
    )
    assert fast_res.status == "ok"
    assert fast_res.counts == {"10": 0, "20": 0, "50": 2, "100": 0, "200": 0, "500": 0}
    assert fast_res.total_amount == 100
    assert len(fast_stub.calls) == 1

    # Pass 2 garbled output triggers fallback instead of silently masking as unclear
    garbled_stub = _StubOllamaClient(
        [
            "The image shows Indian banknotes from Reserve Bank of India.",
            "சலிரிரிரிரிரிரிரிரிரிரிரிரிரிரிர",
            "The image displays Rs 2000.",
        ]
    )
    garbled_res = CurrencyRecognitionService(AppConfig(prompt_mode="two_pass"), client=garbled_stub).recognize_bytes(  # type: ignore[arg-type]
        img_bytes, filename="fallback.jpg"
    )
    assert garbled_res.status == "unsupported"
    assert "₹2000" in garbled_res.unsupported_items
    assert len(garbled_stub.calls) == 3

    # If both pass 2 and fallback are garbled, surface invalid_response explicitly
    all_bad_stub = _StubOllamaClient(
        [
            "The image shows Indian banknotes from Reserve Bank of India.",
            "சலிரிரிரிரிரிரிரிரிரிரிரிரிரிரிர",
            "சலிரிரிரிரிரிரிரிரிரிரிரிரிரிரிர",
        ]
    )
    bad_res = CurrencyRecognitionService(AppConfig(prompt_mode="two_pass"), client=all_bad_stub).recognize_bytes(  # type: ignore[arg-type]
        img_bytes, filename="allbad.jpg"
    )
    assert bad_res.status == "invalid_response"
    assert bad_res.error_code == "invalid_model_response"

    # Two-note image where full pass mentions 2 banknotes but only 1 value -> splits 2 regions
    split_stub = _StubOllamaClient(
        [
            'The image shows two Indian banknotes, one with "fifty Rupees" and the other showing a temple.',
            'The image features a rectangular Indian banknote valued at 50 Rupees.',
            'The image features a 50 Rupee banknote from Reserve Bank of India.',
        ]
    )
    split_res = CurrencyRecognitionService(AppConfig(prompt_mode="two_pass"), client=split_stub).recognize_bytes(  # type: ignore[arg-type]
        img_bytes, filename="two_notes_split.jpg"
    )
    assert split_res.status == "ok"
    assert split_res.counts == {"10": 0, "20": 0, "50": 2, "100": 0, "200": 0, "500": 0}
    assert split_res.total_notes == 2
    assert split_res.total_amount == 100
    assert len(split_stub.calls) == 3

    # Non-currency image should stop after pass 1 (saves CPU + avoids hallucinated notes)
    non_currency_stub = _StubOllamaClient(["A red circle on a plain white background."])
    nc_service = CurrencyRecognitionService(AppConfig(prompt_mode="two_pass"), client=non_currency_stub)  # type: ignore[arg-type]
    nc_result = nc_service.recognize_bytes(img_bytes, filename="circle.jpg")
    assert nc_result.status == "unclear"
    assert nc_result.error_code == "no_currency_detected"
    assert nc_result.total_amount == 0
    assert len(non_currency_stub.calls) == 1


def test_service_handles_ollama_connection_error() -> None:
    img_bytes = _make_note_image_bytes("Rs 200")
    stub = _StubOllamaClient(error=OllamaConnectionError("Ollama down"))
    service = CurrencyRecognitionService(AppConfig(), client=stub)  # type: ignore[arg-type]
    res = service.recognize_bytes(img_bytes, filename="note.jpg")
    assert res.status == "ollama_error"
    assert res.error_code == "ollama_connection_error"


def test_flask_endpoints() -> None:
    stub = _StubOllamaClient(
        [
            "An Indian rupee banknote showing 200 Rupees.",
            "There is one 200 rupee note visible.",
        ]
    )
    service = CurrencyRecognitionService(AppConfig(), client=stub)  # type: ignore[arg-type]
    app = create_app(service=service)
    client = app.test_client()

    # Home page renders without external CDN references or broken JS escapes
    home = client.get("/")
    assert home.status_code == 200
    html = home.get_data(as_text=True)
    assert "Indian Currency Recognition" in html
    assert "gemini" not in html.lower()
    assert "http://" not in html and "https://" not in html
    assert r'\nResponse: ' in html
    assert r'.join("\n\n---\n\n")' in html
    assert r'\nTokens: ' in html
    assert 'id="openCameraBtn"' in html
    assert 'id="captureBtn"' in html
    assert 'id="retakeBtn"' in html
    assert 'id="closeCameraBtn"' in html
    assert "getUserMedia" in html
    assert "camera-capture.jpg" in html
    assert 'id="replayAudioBtn"' in html
    assert 'id="stopAudioBtn"' in html
    assert 'id="autoSpeakToggle"' in html
    assert "/api/speak" in html

    # Health endpoint
    health = client.get("/api/health")
    assert health.status_code == 200
    h_json = health.get_json()
    assert h_json["status"] == "ok"
    assert h_json["backend"] == "running"
    assert h_json["ollama_reachable"] is True
    assert h_json["model_available"] is True
    assert h_json["supported_denominations"] == list(SUPPORTED_DENOMINATIONS)

    # Missing file (both routes)
    missing = client.post("/api/recognize")
    assert missing.status_code == 400
    assert missing.get_json()["error_code"] == "missing_file"
    missing_alias = client.post("/api/recognize-currency")
    assert missing_alias.status_code == 400
    assert missing_alias.get_json() == {
        "success": False,
        "error": {
            "code": "MISSING_IMAGE",
            "message": "Please provide an image file using multipart/form-data field 'image'.",
        },
    }

    # Valid upload (file picker workflow)
    img_bytes = _make_note_image_bytes("Rs 200")
    resp = client.post(
        "/api/recognize",
        data={"image": (io.BytesIO(img_bytes), "test.jpg"), "prompt_mode": "two_pass"},
        content_type="multipart/form-data",
    )
    assert resp.status_code == 200
    payload = resp.get_json()
    assert payload["status"] == "ok"
    assert payload["counts"]["200"] == 1
    assert payload["total_amount"] == 200

    # Valid camera capture upload (reuses the exact same /api/recognize pipeline)
    cam_stub = _StubOllamaClient(["A green Indian banknote valued at 50 Rupees."])
    cam_app = create_app(service=CurrencyRecognitionService(AppConfig(), client=cam_stub))  # type: ignore[arg-type]
    cam_resp = cam_app.test_client().post(
        "/api/recognize",
        data={"image": (io.BytesIO(_make_note_image_bytes("Rs 50")), "camera-capture.jpg"), "prompt_mode": "two_pass"},
        content_type="multipart/form-data",
    )
    assert cam_resp.status_code == 200
    cam_payload = cam_resp.get_json()
    assert cam_payload["status"] == "ok"
    assert cam_payload["counts"]["50"] == 1
    assert cam_payload["recognized_denominations"] == [50]
    assert cam_payload["currency"] == "INR"
    assert cam_payload["total_amount"] == 50
    assert cam_payload["announcement_text"] == "Total amount: 50 rupees."

    # REST API POST /api/recognize-currency returns standardized REST schema
    alias_stub = _StubOllamaClient(["I see two 50 Rupee banknotes and one 100 Rupee banknote."])
    alias_app = create_app(service=CurrencyRecognitionService(AppConfig(), client=alias_stub))  # type: ignore[arg-type]
    alias_client = alias_app.test_client()
    alias_resp = alias_client.post(
        "/api/recognize-currency",
        data={"image": (io.BytesIO(_make_note_image_bytes("Rs 100")), "api_test.jpg")},
        content_type="multipart/form-data",
    )
    assert alias_resp.status_code == 200
    assert alias_resp.get_json() == {
        "success": True,
        "message": "Currency recognized successfully",
        "currency": "INR",
        "notes": [
            {"denomination": 50, "count": 2, "subtotal": 100},
            {"denomination": 100, "count": 1, "subtotal": 100},
        ],
        "total_notes": 3,
        "total_amount": 200,
    }

    # Unsupported format (400 UNSUPPORTED_FORMAT)
    unsup_fmt = alias_client.post(
        "/api/recognize-currency",
        data={"image": (io.BytesIO(b"data"), "note.pdf")},
        content_type="multipart/form-data",
    )
    assert unsup_fmt.status_code == 400
    assert unsup_fmt.get_json()["success"] is False
    assert unsup_fmt.get_json()["error"]["code"] == "UNSUPPORTED_FORMAT"

    # Corrupt image bytes with .jpg extension (400 INVALID_IMAGE)
    corrupt_resp = alias_client.post(
        "/api/recognize-currency",
        data={"image": (io.BytesIO(b"not-a-real-image"), "fake.jpg")},
        content_type="multipart/form-data",
    )
    assert corrupt_resp.status_code == 400
    assert corrupt_resp.get_json()["success"] is False
    assert corrupt_resp.get_json()["error"]["code"] == "INVALID_IMAGE"

    # Unclear image (422 UNCLEAR_IMAGE)
    unclear_app = create_app(
        service=CurrencyRecognitionService(
            AppConfig(),
            client=_StubOllamaClient(["A red circle on a white background."]),  # type: ignore[arg-type]
        )
    )
    unclear_resp = unclear_app.test_client().post(
        "/api/recognize-currency",
        data={"image": (io.BytesIO(_make_note_image_bytes("Rs 50")), "circle.png")},
        content_type="multipart/form-data",
    )
    assert unclear_resp.status_code == 422
    assert unclear_resp.get_json()["success"] is False
    assert unclear_resp.get_json()["error"]["code"] == "UNCLEAR_IMAGE"

    # Ollama unavailable (503 OLLAMA_UNAVAILABLE)
    down_api_app = create_app(
        service=CurrencyRecognitionService(
            AppConfig(),
            client=_StubOllamaClient(error=OllamaConnectionError("Ollama down")),  # type: ignore[arg-type]
        )
    )
    down_api_resp = down_api_app.test_client().post(
        "/api/recognize-currency",
        data={"image": (io.BytesIO(_make_note_image_bytes("Rs 50")), "note.jpg")},
        content_type="multipart/form-data",
    )
    assert down_api_resp.status_code == 503
    assert down_api_resp.get_json()["success"] is False
    assert down_api_resp.get_json()["error"]["code"] == "OLLAMA_UNAVAILABLE"

    # Unknown API route returns JSON 404 (not HTML)
    api_404 = alias_client.get("/api/does-not-exist")
    assert api_404.status_code == 404
    assert api_404.get_json()["success"] is False
    assert api_404.get_json()["error"]["code"] == "NOT_FOUND"

    # Wrong method on /api/recognize-currency returns JSON 405
    api_405 = alias_client.get("/api/recognize-currency")
    assert api_405.status_code == 405
    assert api_405.get_json()["success"] is False
    assert api_405.get_json()["error"]["code"] == "METHOD_NOT_ALLOWED"

    # TTS /api/speak validation & WAV output
    bad_tts_missing = client.post("/api/speak", json={})
    assert bad_tts_missing.status_code == 400
    bad_tts_neg = client.post("/api/speak", json={"total_amount": -10})
    assert bad_tts_neg.status_code == 400
    bad_tts_bool = client.post("/api/speak", json={"total_amount": True})
    assert bad_tts_bool.status_code == 400
    bad_tts_str = client.post("/api/speak", json={"total_amount": "100"})
    assert bad_tts_str.status_code == 400

    tts_resp = client.post("/api/speak", json={"total_amount": 100})
    assert tts_resp.status_code == 200
    assert tts_resp.mimetype == "audio/wav"
    assert tts_resp.data[:4] == b"RIFF"
    assert tts_resp.headers["X-Announcement-Text"] == "Total amount: 100 rupees."

    tts_status = client.get("/api/tts/status")
    assert tts_status.status_code == 200
    assert tts_status.get_json()["available"] is True

    # Ollama unreachable -> 503
    down_app = create_app(
        service=CurrencyRecognitionService(
            AppConfig(),
            client=_StubOllamaClient(error=OllamaConnectionError("refused")),  # type: ignore[arg-type]
        )
    )
    down_resp = down_app.test_client().post(
        "/api/recognize",
        data={"image": (io.BytesIO(img_bytes), "test.jpg")},
        content_type="multipart/form-data",
    )
    assert down_resp.status_code == 503
    assert down_resp.get_json()["error_code"] == "ollama_connection_error"


# ---------------------------------------------------------------------------
# Offline TTS tests
# ---------------------------------------------------------------------------

def test_format_total_announcement_strictly_validates_integer() -> None:
    assert format_total_announcement(100) == "Total amount: 100 rupees."
    assert format_total_announcement(0) == "Total amount: 0 rupees."
    assert format_total_announcement(550) == "Total amount: 550 rupees."
    for bad in (-10, 10.5, True, "100", None):
        with pytest.raises(ValueError):
            format_total_announcement(bad)  # type: ignore[arg-type]


def test_service_sets_announcement_text_only_for_valid_python_total() -> None:
    img_bytes = _make_note_image_bytes("Rs 50")
    ok_stub = _StubOllamaClient(["A 50 Rupee banknote and another 50 Rupee banknote."])
    ok_res = CurrencyRecognitionService(AppConfig(), client=ok_stub).recognize_bytes(  # type: ignore[arg-type]
        img_bytes, filename="two50.jpg"
    )
    assert ok_res.total_amount == 100
    assert ok_res.announcement_text == "Total amount: 100 rupees."

    unsup_stub = _StubOllamaClient(["The image shows Rs. 2000."])
    unsup_res = CurrencyRecognitionService(AppConfig(), client=unsup_stub).recognize_bytes(  # type: ignore[arg-type]
        img_bytes, filename="2000.jpg"
    )
    assert unsup_res.total_amount == 0
    assert unsup_res.announcement_text == ""


def test_local_sapi_synthesize_wav() -> None:
    try:
        audio = synthesize_wav("Total amount: 100 rupees.")
    except TTSError:
        pytest.skip("Windows SAPI TTS not available in this environment")
    assert audio.wav_bytes[:4] == b"RIFF"
    assert audio.wav_bytes[8:12] == b"WAVE"
    assert len(audio.wav_bytes) > 10_000
    assert audio.text == "Total amount: 100 rupees."
    assert audio.voice_name


# ---------------------------------------------------------------------------
# .env loader & Hybrid remote-primary + Ollama-fallback tests
# ---------------------------------------------------------------------------

class _StubGeminiClient:
    def __init__(self, text: str = "", error: Exception | None = None, configured: bool = True) -> None:
        self._text = text
        self._error = error
        self.configured = configured
        self.calls = 0

    def generate(self, prompt: str, image_b64: str, *, mime_type: str = "image/jpeg") -> GeminiResult:
        self.calls += 1
        if self._error is not None:
            raise self._error
        return GeminiResult(
            text=self._text,
            model="gemini-2.5-flash",
            metrics=GeminiMetrics(wall_seconds=0.8, prompt_tokens=300, output_tokens=40),
        )


def test_load_env_file_does_not_override_existing(tmp_path, monkeypatch) -> None:
    env_file = tmp_path / ".env"
    env_file.write_text(
        '# comment\nTEST_CURR_NEW="hello"\nTEST_CURR_EXISTING=from_file\n',
        encoding="utf-8",
    )
    monkeypatch.delenv("TEST_CURR_NEW", raising=False)
    monkeypatch.setenv("TEST_CURR_EXISTING", "from_os")
    load_env_file((env_file,))
    import os

    assert os.environ["TEST_CURR_NEW"] == "hello"
    assert os.environ["TEST_CURR_EXISTING"] == "from_os"


def test_gemini_client_uses_header_key_and_handles_errors() -> None:
    unconf = GeminiClient(AppConfig(gemini_api_key="", enable_cloud_recognition=True))
    assert unconf.configured is False
    with pytest.raises(GeminiConfigError):
        unconf.generate("p", "abc")

    sess = MagicMock()
    ok_resp = MagicMock(status_code=200)
    ok_resp.json.return_value = {
        "candidates": [
            {"content": {"parts": [{"text": '{"notes":{"50":2,"100":1},"unsupported":[],"unclear":false}'}]}}
        ],
        "usageMetadata": {"promptTokenCount": 250, "candidatesTokenCount": 35},
    }
    sess.post.return_value = ok_resp
    client = GeminiClient(AppConfig(gemini_api_key="secret-test-key", enable_cloud_recognition=True), session=sess)
    res = client.generate("prompt", "b64data")
    assert '"50":2' in res.text
    call_kwargs = sess.post.call_args.kwargs
    assert call_kwargs["headers"]["x-goog-api-key"] == "secret-test-key"
    assert "secret-test-key" not in sess.post.call_args.args[0]

    sess.post.return_value = MagicMock(status_code=500)
    with pytest.raises(GeminiAPIError, match="HTTP 500"):
        client.generate("prompt", "b64data")

    sess.post.side_effect = requests.exceptions.Timeout("timeout")
    with pytest.raises(GeminiTimeoutError):
        client.generate("prompt", "b64data")


def test_hybrid_primary_success_and_ollama_fallback_preserve_contracts() -> None:
    img_bytes = _make_note_image_bytes("Rs 100")

    # 1. Primary succeeds -> Ollama is NOT called; Python computes total (ignores fake model total).
    gemini_ok = _StubGeminiClient(
        '{"notes":{"50":2,"100":1},"total":999999,"unsupported":[],"unclear":false}'
    )
    ollama_stub = _StubOllamaClient(["A 500 Rupee banknote."])
    svc_ok = CurrencyRecognitionService(
        AppConfig(gemini_api_key="dummy-key", enable_cloud_recognition=True),
        client=ollama_stub,  # type: ignore[arg-type]
        gemini_client=gemini_ok,  # type: ignore[arg-type]
    )
    app_ok = create_app(service=svc_ok)
    tc = app_ok.test_client()

    health = tc.get("/api/health").get_json()
    assert health["status"] == "ok"
    assert health["recognition_mode"] == "hybrid"
    assert health["remote_configured"] is True
    assert "dummy-key" not in str(health)

    rest_resp = tc.post(
        "/api/recognize-currency",
        data={"image": (io.BytesIO(img_bytes), "notes.jpg")},
        content_type="multipart/form-data",
    )
    assert rest_resp.status_code == 200
    assert rest_resp.get_json() == {
        "success": True,
        "message": "Currency recognized successfully",
        "currency": "INR",
        "notes": [
            {"denomination": 50, "count": 2, "subtotal": 100},
            {"denomination": 100, "count": 1, "subtotal": 100},
        ],
        "total_notes": 3,
        "total_amount": 200,
    }
    assert gemini_ok.calls == 1
    assert len(ollama_stub.calls) == 0

    # 2. Primary fails -> automatically falls back to local Ollama.
    gemini_fail = _StubGeminiClient(error=GeminiAPIError("network down"))
    ollama_fallback = _StubOllamaClient(["A green Indian banknote valued at 50 Rupees."])
    svc_fb = CurrencyRecognitionService(
        AppConfig(gemini_api_key="dummy-key", enable_cloud_recognition=True),
        client=ollama_fallback,  # type: ignore[arg-type]
        gemini_client=gemini_fail,  # type: ignore[arg-type]
    )
    fb_res = svc_fb.recognize_bytes(img_bytes, filename="notes.jpg")
    assert fb_res.status == "ok"
    assert fb_res.counts == {"10": 0, "20": 0, "50": 1, "100": 0, "200": 0, "500": 0}
    assert fb_res.total_amount == 50
    assert fb_res.announcement_text == "Total amount: 50 rupees."
    assert gemini_fail.calls == 1
    assert len(ollama_fallback.calls) == 1
    assert any("fallback" in w.lower() for w in fb_res.warnings)

    # 3. Primary returns invalid JSON -> falls back to local Ollama.
    gemini_bad = _StubGeminiClient("not valid json {oops")
    ollama_fb2 = _StubOllamaClient(["A 200 Rupee banknote."])
    svc_fb2 = CurrencyRecognitionService(
        AppConfig(gemini_api_key="dummy-key", enable_cloud_recognition=True),
        client=ollama_fb2,  # type: ignore[arg-type]
        gemini_client=gemini_bad,  # type: ignore[arg-type]
    )
    fb2_res = svc_fb2.recognize_bytes(img_bytes, filename="notes.jpg")
    assert fb2_res.status == "ok"
    assert fb2_res.total_amount == 200
    assert len(ollama_fb2.calls) == 1
