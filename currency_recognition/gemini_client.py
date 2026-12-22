"""Remote vision recognition client (Gemini REST API) with typed errors and no key leakage."""

from __future__ import annotations

import time
from dataclasses import dataclass

import requests

from currency_recognition.config import AppConfig

GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta/models"


class GeminiError(RuntimeError):
    """Base error for remote recognition failures (triggers local Ollama fallback)."""


class GeminiConfigError(GeminiError):
    """Raised when remote recognition is disabled or missing an API key."""


class GeminiTimeoutError(GeminiError):
    """Raised when remote recognition times out."""


class GeminiAPIError(GeminiError):
    """Raised when remote recognition returns an HTTP error or invalid payload."""


@dataclass(frozen=True)
class GeminiMetrics:
    """Timing and token metrics for remote recognition."""

    wall_seconds: float
    prompt_tokens: int
    output_tokens: int


@dataclass(frozen=True)
class GeminiResult:
    """Raw JSON text response plus timing metrics."""

    text: str
    model: str
    metrics: GeminiMetrics


class GeminiClient:
    """Lightweight REST client for Gemini generateContent (zero extra SDK dependencies)."""

    def __init__(self, config: AppConfig, session: requests.Session | None = None) -> None:
        self.config = config
        self._session = session or requests.Session()

    @property
    def configured(self) -> bool:
        return bool(self.config.enable_cloud_recognition and self.config.gemini_api_key)

    def generate(self, prompt: str, image_b64: str, *, mime_type: str = "image/jpeg") -> GeminiResult:
        """Send an in-memory base64 image + prompt and return structured text response."""
        if not self.configured:
            raise GeminiConfigError("Remote recognition is not configured.")

        endpoint = f"{GEMINI_API_BASE}/{self.config.gemini_model}:generateContent"
        payload = {
            "contents": [
                {
                    "parts": [
                        {"text": prompt},
                        {
                            "inline_data": {
                                "mime_type": mime_type,
                                "data": image_b64,
                            }
                        },
                    ]
                }
            ],
            "generationConfig": {
                "temperature": 0,
                "responseMimeType": "application/json",
            },
        }
        # Pass API key via header (never in URL query string) so it stays out of URL logs.
        headers = {
            "Content-Type": "application/json",
            "x-goog-api-key": self.config.gemini_api_key,
        }

        t0 = time.perf_counter()
        try:
            resp = self._session.post(
                endpoint,
                headers=headers,
                json=payload,
                timeout=self.config.gemini_timeout,
            )
        except requests.exceptions.Timeout as exc:
            raise GeminiTimeoutError(
                f"Remote recognition timed out after {self.config.gemini_timeout:.0f}s."
            ) from exc
        except requests.RequestException as exc:
            raise GeminiAPIError("Remote recognition request failed.") from exc
        wall = round(time.perf_counter() - t0, 3)

        if resp.status_code != 200:
            raise GeminiAPIError(f"Remote recognition returned HTTP {resp.status_code}.")

        try:
            data = resp.json()
        except ValueError as exc:
            raise GeminiAPIError("Remote recognition returned invalid JSON envelope.") from exc

        try:
            candidates = data.get("candidates") or []
            parts = candidates[0]["content"]["parts"]
            text = "".join(str(p.get("text", "")) for p in parts if isinstance(p, dict)).strip()
        except (IndexError, KeyError, TypeError, AttributeError) as exc:
            raise GeminiAPIError("Remote recognition response is missing candidate text.") from exc

        if not text:
            raise GeminiAPIError("Remote recognition returned empty text.")

        usage = data.get("usageMetadata") if isinstance(data, dict) else {}
        if not isinstance(usage, dict):
            usage = {}
        metrics = GeminiMetrics(
            wall_seconds=wall,
            prompt_tokens=int(usage.get("promptTokenCount") or 0),
            output_tokens=int(usage.get("candidatesTokenCount") or 0),
        )
        return GeminiResult(
            text=text,
            model=self.config.gemini_model,
            metrics=metrics,
        )
