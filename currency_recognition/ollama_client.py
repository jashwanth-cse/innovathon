"""Offline HTTP client for the local Ollama API (http://localhost:11434)."""

from __future__ import annotations

import time
from dataclasses import dataclass
from urllib.parse import urlparse

import requests

from currency_recognition.config import AppConfig

LOCAL_HOSTS = frozenset({"localhost", "127.0.0.1", "::1"})


class OllamaError(RuntimeError):
    """Base error for local Ollama failures."""


class OllamaConnectionError(OllamaError):
    """Raised when the local Ollama server is unreachable."""


class OllamaTimeoutError(OllamaError):
    """Raised when local CPU inference exceeds the timeout."""


class OllamaModelNotFoundError(OllamaError):
    """Raised when the requested model is not installed locally (no auto-download)."""


class OllamaResponseError(OllamaError):
    """Raised when Ollama returns an HTTP error or invalid JSON envelope."""


@dataclass(frozen=True)
class OllamaHealth:
    """Status of the local Ollama daemon and configured model."""

    reachable: bool
    model_available: bool
    model: str
    url: str
    available_models: tuple[str, ...] = ()
    error: str | None = None


@dataclass(frozen=True)
class GenerateMetrics:
    """Timing metrics returned by Ollama /api/generate."""

    wall_seconds: float
    load_seconds: float
    prompt_eval_seconds: float
    eval_seconds: float
    prompt_eval_count: int
    eval_count: int
    done_reason: str = ""


@dataclass(frozen=True)
class GenerateResult:
    """Raw text response plus CPU timing metrics."""

    text: str
    model: str
    metrics: GenerateMetrics


def _validate_local_url(url: str, allow_remote: bool) -> None:
    parsed = urlparse(url)
    if parsed.scheme not in ("http", "https"):
        raise OllamaConnectionError(f"Unsupported Ollama URL scheme: '{parsed.scheme}'.")
    host = (parsed.hostname or "").lower()
    if not allow_remote and host not in LOCAL_HOSTS:
        raise OllamaConnectionError(
            f"Refusing non-local Ollama URL '{url}' in offline mode. "
            "Use http://localhost:11434 or explicitly enable remote access."
        )


def _ns_to_s(value: object) -> float:
    if isinstance(value, (int, float)) and value >= 0:
        return round(float(value) / 1_000_000_000.0, 3)
    return 0.0


class OllamaClient:
    """Minimal, dependency-light client for Ollama /api/generate and /api/tags."""

    def __init__(self, config: AppConfig, session: requests.Session | None = None) -> None:
        self.config = config
        self._session = session or requests.Session()
        # Ensure system HTTP proxies never intercept localhost traffic.
        self._session.trust_env = False

    def check_health(self) -> OllamaHealth:
        """Check local Ollama reachability and whether the configured model is present."""
        try:
            _validate_local_url(self.config.tags_url, self.config.allow_remote_ollama)
            resp = self._session.get(self.config.tags_url, timeout=self.config.health_timeout)
        except OllamaConnectionError as exc:
            return OllamaHealth(
                reachable=False,
                model_available=False,
                model=self.config.model,
                url=self.config.ollama_base_url,
                error=str(exc),
            )
        except requests.RequestException:
            return OllamaHealth(
                reachable=False,
                model_available=False,
                model=self.config.model,
                url=self.config.ollama_base_url,
                error=(
                    f"Cannot connect to Ollama at {self.config.ollama_base_url}. "
                    "Start Ollama with 'ollama serve' and retry."
                ),
            )

        if resp.status_code != 200:
            return OllamaHealth(
                reachable=True,
                model_available=False,
                model=self.config.model,
                url=self.config.ollama_base_url,
                error=f"Ollama /api/tags returned HTTP {resp.status_code}.",
            )

        try:
            payload = resp.json()
            models = tuple(
                str(item.get("name", ""))
                for item in payload.get("models", [])
                if isinstance(item, dict) and item.get("name")
            )
        except (ValueError, AttributeError):
            return OllamaHealth(
                reachable=True,
                model_available=False,
                model=self.config.model,
                url=self.config.ollama_base_url,
                error="Ollama /api/tags returned invalid JSON.",
            )

        available = self.config.model in models
        error = None
        if not available:
            error = (
                f"Model '{self.config.model}' is not installed locally. "
                f"Pull it manually once with: ollama pull {self.config.model}"
            )
        return OllamaHealth(
            reachable=True,
            model_available=available,
            model=self.config.model,
            url=self.config.ollama_base_url,
            available_models=models,
            error=error,
        )

    def generate(self, prompt: str, image_b64: str) -> GenerateResult:
        """Send an image + prompt to Ollama /api/generate with CPU-optimized options."""
        _validate_local_url(self.config.generate_url, self.config.allow_remote_ollama)

        payload = {
            "model": self.config.model,
            "prompt": prompt,
            "images": [image_b64],
            "stream": False,
            "keep_alive": self.config.keep_alive,
            "options": self.config.ollama_options(),
        }

        t0 = time.perf_counter()
        try:
            resp = self._session.post(
                self.config.generate_url,
                json=payload,
                timeout=self.config.inference_timeout,
            )
        except requests.exceptions.Timeout as exc:
            raise OllamaTimeoutError(
                f"Ollama CPU inference timed out after {self.config.inference_timeout:.0f}s. "
                "Try reducing max image size or using 'single_pass' mode."
            ) from exc
        except requests.exceptions.ConnectionError as exc:
            raise OllamaConnectionError(
                f"Could not connect to Ollama at {self.config.ollama_base_url}. "
                "Ensure Ollama is running locally ('ollama serve')."
            ) from exc
        except requests.RequestException as exc:
            raise OllamaConnectionError(f"Ollama request failed: {exc}") from exc
        wall = round(time.perf_counter() - t0, 3)

        if resp.status_code == 404:
            raise OllamaModelNotFoundError(
                f"Model '{self.config.model}' was not found in local Ollama. "
                f"Download it manually first with: ollama pull {self.config.model}"
            )
        if resp.status_code != 200:
            detail = ""
            try:
                err_json = resp.json()
                if isinstance(err_json, dict) and err_json.get("error"):
                    detail = f": {err_json['error']}"
            except ValueError:
                pass
            if "not found" in detail.lower():
                raise OllamaModelNotFoundError(
                    f"Model '{self.config.model}' is not installed locally. "
                    f"Download it manually first with: ollama pull {self.config.model}"
                )
            raise OllamaResponseError(f"Ollama returned HTTP {resp.status_code}{detail}.")

        try:
            data = resp.json()
        except ValueError as exc:
            raise OllamaResponseError("Ollama returned invalid JSON.") from exc

        if not isinstance(data, dict) or "response" not in data or not isinstance(data["response"], str):
            raise OllamaResponseError("Ollama response JSON is missing a string 'response' field.")

        metrics = GenerateMetrics(
            wall_seconds=wall,
            load_seconds=_ns_to_s(data.get("load_duration")),
            prompt_eval_seconds=_ns_to_s(data.get("prompt_eval_duration")),
            eval_seconds=_ns_to_s(data.get("eval_duration")),
            prompt_eval_count=int(data.get("prompt_eval_count") or 0),
            eval_count=int(data.get("eval_count") or 0),
            done_reason=str(data.get("done_reason") or ""),
        )
        return GenerateResult(
            text=data["response"],
            model=str(data.get("model") or self.config.model),
            metrics=metrics,
        )
