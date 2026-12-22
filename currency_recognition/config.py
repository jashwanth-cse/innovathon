"""Configuration defaults tuned for CPU inference on Intel i9-13900H / 16 GB RAM."""

from __future__ import annotations

import os
from dataclasses import dataclass, field
from pathlib import Path

SUPPORTED_DENOMINATIONS: tuple[int, ...] = (10, 20, 50, 100, 200, 500)
KNOWN_UNSUPPORTED_INR: tuple[int, ...] = (1, 2, 5, 1000, 2000)

DEFAULT_OLLAMA_URL = "http://localhost:11434"
DEFAULT_MODEL = "moondream:1.8b"

DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
DEFAULT_GEMINI_TIMEOUT_SECONDS = 20.0

# Empirically chosen on i9-13900H (14 cores / 20 threads, Intel Iris Xe, 16 GB RAM):
# - num_gpu=0 forces CPU-only inference (no iGPU offload overhead).
# - num_thread=10 avoids hyperthreading/E-core contention while leaving UI/OS responsive.
# - num_ctx=1024 fits moondream's ~729 image tokens + prompt + short answer in less RAM.
# - num_predict=192 prevents "Describe this image." from truncating before stating the denomination
#   (the real two-₹50 photo stopped at 96 tokens right before the denomination sentence).
# - keep_alive="10m" keeps the 1.7 GB model warm in RAM (drops load_duration from ~2.5s to ~0.01s)
#   and reuses the image KV cache on pass 2 (~8s -> ~0.2s prompt eval).
DEFAULT_NUM_THREAD = 10
DEFAULT_NUM_GPU = 0
DEFAULT_NUM_CTX = 1024
DEFAULT_NUM_PREDICT = 192
DEFAULT_TEMPERATURE = 0.0
DEFAULT_KEEP_ALIVE = "10m"

# Image preprocessing limits (no raw files written to disk).
# 768 px + JPEG quality 92 preserves small banknote digits (e.g. ₹50 front/back) while keeping
# moondream's CLIP token count unchanged (~741 tokens).
DEFAULT_MAX_IMAGE_SIDE = 768
DEFAULT_JPEG_QUALITY = 92
MAX_UPLOAD_BYTES = 15 * 1024 * 1024  # 15 MB
ALLOWED_EXTENSIONS: frozenset[str] = frozenset({".jpg", ".jpeg", ".png", ".webp", ".bmp"})

# Quality check thresholds (local fast heuristic before expensive CPU VLM call).
MIN_IMAGE_DIMENSION = 64
MIN_BRIGHTNESS_MEAN = 18.0
MAX_BRIGHTNESS_MEAN = 250.0
MIN_EDGE_VARIANCE = 18.0  # Detects flat/blank/heavily blurred images quickly

# Parser safety bounds against hallucination loops.
MAX_COUNT_PER_DENOMINATION = 50
MAX_TOTAL_NOTES_PER_IMAGE = 100

# Network timeouts (seconds) for local Ollama.
HEALTH_TIMEOUT_SECONDS = 3.0
INFERENCE_TIMEOUT_SECONDS = 90.0

# Prompts calibrated empirically on local moondream:1.8b (single-sentence prompts avoid
# the model's immediate <|endoftext|> bug on multi-sentence/instruction prompts).
PROMPT_PASS1_INSPECT = "Describe this image."
PROMPT_PASS2_COUNT = "What is the denomination of each banknote in this image?"
PROMPT_PASS2_TEXT_FALLBACK = "What text and numbers are printed on this image?"
PROMPT_SINGLE_PASS = "Describe this image."
PROMPT_JSON_EXPERIMENTAL = (
    "Identify and count all Indian rupee currency notes in this image. "
    "Supported denominations: 10, 20, 50, 100, 200, 500. "
    'Respond ONLY with valid JSON: {"notes": {"10": 0, "20": 0, "50": 0, "100": 0, "200": 0, "500": 0}, '
    '"unsupported": [], "unclear": false}'
)

PROMPT_REMOTE_CURRENCY_JSON = (
    "Inspect this image and identify every distinct physical Indian Rupee (INR) banknote visible "
    "(recognize both front and back designs, folded/angled notes, and notes held by a person). "
    "Supported denominations are ONLY: 10, 20, 50, 100, 200, 500. "
    "Rules: "
    "(1) Do NOT double-count multiple denomination numerals printed on the same single banknote. "
    "(2) If two separate banknotes are shown (for example front and back of two separate notes in one image), count each physical banknote. "
    "(3) Put any unsupported INR denominations (1, 2, 5, 1000, 2000) or foreign currency notes in 'unsupported'. "
    "(4) If the image is too blurry, dark, or contains no currency notes, set 'unclear': true and keep all counts 0. "
    "(5) Do NOT calculate or return a total. "
    "Respond ONLY with valid JSON matching this exact schema: "
    '{"notes": {"10": 0, "20": 0, "50": 0, "100": 0, "200": 0, "500": 0}, "unsupported": [], "unclear": false}'
)

VALID_PROMPT_MODES: frozenset[str] = frozenset({"two_pass", "single_pass", "json"})

_PACKAGE_DIR = Path(__file__).resolve().parent
_REPO_ROOT = _PACKAGE_DIR.parent


def load_env_file(paths: tuple[Path, ...] | None = None) -> None:
    """Load simple KEY=VALUE pairs from .env using stdlib only (does not override os.environ)."""
    candidates = paths or (_PACKAGE_DIR / ".env", _REPO_ROOT / ".env")
    for env_path in candidates:
        if not env_path.is_file():
            continue
        try:
            content = env_path.read_text(encoding="utf-8")
        except OSError:
            continue
        for raw_line in content.splitlines():
            line = raw_line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, value = line.split("=", 1)
            key = key.strip()
            value = value.strip()
            if not key or key in os.environ:
                continue
            if len(value) >= 2 and value[0] == value[-1] and value[0] in ('"', "'"):
                value = value[1:-1]
            os.environ[key] = value


# Load local .env once on module import so all entrypoints (app, cli) pick up config cleanly.
load_env_file()


def _env_bool(name: str, default: bool) -> bool:
    raw = os.environ.get(name)
    if raw is None or raw.strip() == "":
        return default
    return raw.strip().lower() not in ("0", "false", "no", "off")


def _env_float(name: str, default: float) -> float:
    raw = os.environ.get(name)
    if raw is None or raw.strip() == "":
        return default
    try:
        return max(1.0, float(raw.strip()))
    except ValueError:
        return default


def default_num_thread() -> int:
    """Pick a safe CPU thread count without oversubscribing logical cores."""
    logical = os.cpu_count() or DEFAULT_NUM_THREAD
    # On hybrid CPUs like i9-13900H (20 logical), 10 threads is a strong sweet spot.
    if logical >= 16:
        return 10
    return max(1, min(DEFAULT_NUM_THREAD, logical - 1 if logical > 2 else logical))


@dataclass(frozen=True)
class AppConfig:
    """Runtime settings for currency recognition (hybrid remote + local Ollama fallback)."""

    ollama_base_url: str = field(
        default_factory=lambda: os.environ.get("OLLAMA_HOST_URL", DEFAULT_OLLAMA_URL)
    )
    model: str = field(
        default_factory=lambda: os.environ.get("CURRENCY_OLLAMA_MODEL", DEFAULT_MODEL)
    )
    num_thread: int = DEFAULT_NUM_THREAD
    num_gpu: int = DEFAULT_NUM_GPU
    num_ctx: int = DEFAULT_NUM_CTX
    num_predict: int = DEFAULT_NUM_PREDICT
    temperature: float = DEFAULT_TEMPERATURE
    keep_alive: str = DEFAULT_KEEP_ALIVE
    max_image_side: int = DEFAULT_MAX_IMAGE_SIDE
    jpeg_quality: int = DEFAULT_JPEG_QUALITY
    health_timeout: float = HEALTH_TIMEOUT_SECONDS
    inference_timeout: float = INFERENCE_TIMEOUT_SECONDS
    prompt_mode: str = "two_pass"
    allow_remote_ollama: bool = False
    check_image_quality: bool = True

    # Optional remote primary provider (loaded from .env / os.environ; never serialized).
    enable_cloud_recognition: bool = field(
        default_factory=lambda: _env_bool("ENABLE_CLOUD_RECOGNITION", True)
    )
    gemini_api_key: str = field(
        default_factory=lambda: os.environ.get("GEMINI_API_KEY", "").strip(),
        repr=False,
    )
    gemini_model: str = field(
        default_factory=lambda: os.environ.get("GEMINI_MODEL", DEFAULT_GEMINI_MODEL).strip()
        or DEFAULT_GEMINI_MODEL
    )
    gemini_timeout: float = field(
        default_factory=lambda: _env_float("GEMINI_TIMEOUT_SECONDS", DEFAULT_GEMINI_TIMEOUT_SECONDS)
    )

    @property
    def remote_enabled(self) -> bool:
        return bool(self.enable_cloud_recognition and self.gemini_api_key)

    @property
    def generate_url(self) -> str:
        return f"{self.ollama_base_url.rstrip('/')}/api/generate"

    @property
    def tags_url(self) -> str:
        return f"{self.ollama_base_url.rstrip('/')}/api/tags"

    def ollama_options(self) -> dict[str, int | float]:
        """Return consistent Ollama CPU options (stability keeps KV cache warm)."""
        return {
            "temperature": self.temperature,
            "num_gpu": self.num_gpu,
            "num_thread": max(1, min(32, int(self.num_thread))),
            "num_ctx": max(512, min(2048, int(self.num_ctx))),
            "num_predict": max(32, min(256, int(self.num_predict))),
        }
