"""In-memory image validation, preprocessing, and fast local quality checks.

No uploaded images are saved to disk.
"""

from __future__ import annotations

import base64
import io
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageFilter, ImageOps, ImageStat, UnidentifiedImageError

from currency_recognition.config import (
    ALLOWED_EXTENSIONS,
    DEFAULT_JPEG_QUALITY,
    DEFAULT_MAX_IMAGE_SIDE,
    MAX_BRIGHTNESS_MEAN,
    MAX_UPLOAD_BYTES,
    MIN_BRIGHTNESS_MEAN,
    MIN_EDGE_VARIANCE,
    MIN_IMAGE_DIMENSION,
)


class ImageValidationError(ValueError):
    """Raised when an uploaded image cannot be accepted for processing."""


@dataclass(frozen=True)
class ImageQualityMetrics:
    """Fast local heuristics computed in-memory before calling the VLM."""

    width: int
    height: int
    processed_width: int
    processed_height: int
    encoded_bytes: int
    base64_length: int
    jpeg_quality: int
    brightness_mean: float
    edge_variance: float
    warnings: tuple[str, ...]
    is_severely_unclear: bool


@dataclass(frozen=True)
class PreparedImage:
    """CPU-optimized JPEG base64 payload ready for Ollama /api/generate."""

    base64_jpeg: str
    metrics: ImageQualityMetrics
    processed: Image.Image | None = None


def split_two_regions(rgb_img: Image.Image) -> tuple[tuple[str, str], tuple[str, str]]:
    """Split an image into two base64 JPEG halves along the clearest natural gap.

    Compares the mean brightness/flatness of the central horizontal band vs the
    central vertical band to decide whether notes are stacked top/bottom or placed
    side-by-side. Returns ((label_a, b64_a), (label_b, b64_b)).
    """
    w, h = rgb_img.size
    gray = rgb_img.convert("L")

    # Evaluate central 16% band along both axes; lower variance indicates a background gap.
    h_band = gray.crop((0, int(h * 0.42), w, max(int(h * 0.42) + 1, int(h * 0.58))))
    v_band = gray.crop((int(w * 0.42), 0, max(int(w * 0.42) + 1, int(w * 0.58)), h))
    h_var = float(ImageStat.Stat(h_band).var[0])
    v_var = float(ImageStat.Stat(v_band).var[0])

    if h_var <= v_var:
        mid = h // 2
        regions = [("region_top", (0, 0, w, mid)), ("region_bottom", (0, mid, w, h))]
    else:
        mid = w // 2
        regions = [("region_left", (0, 0, mid, h)), ("region_right", (mid, 0, w, h))]

    encoded_regions: list[tuple[str, str]] = []
    for label, box in regions:
        crop = rgb_img.crop(box)
        buf = io.BytesIO()
        crop.save(buf, format="JPEG", quality=92, optimize=True)
        encoded_regions.append((label, base64.b64encode(buf.getvalue()).decode("ascii")))
    return encoded_regions[0], encoded_regions[1]


def _validate_filename(filename: str | None) -> None:
    if not filename:
        return
    ext = Path(filename).suffix.lower()
    if ext and ext not in ALLOWED_EXTENSIONS:
        allowed = ", ".join(sorted(ALLOWED_EXTENSIONS))
        raise ImageValidationError(
            f"Unsupported image file type '{ext}'. Allowed formats: {allowed}."
        )


def _compute_edge_variance(rgb_img: Image.Image) -> float:
    """Estimate image sharpness using edge-filtered grayscale variance (no numpy needed)."""
    gray = rgb_img.convert("L")
    # Downsample to a consistent size so variance is comparable across resolutions.
    sample = gray.copy()
    sample.thumbnail((256, 256), Image.Resampling.BILINEAR)
    edges = sample.filter(ImageFilter.FIND_EDGES)
    stat = ImageStat.Stat(edges)
    return float(stat.var[0])


def _compute_brightness(rgb_img: Image.Image) -> float:
    gray = rgb_img.convert("L")
    return float(ImageStat.Stat(gray).mean[0])


def prepare_image(
    raw_bytes: bytes,
    *,
    filename: str | None = None,
    max_side: int = DEFAULT_MAX_IMAGE_SIDE,
    jpeg_quality: int = DEFAULT_JPEG_QUALITY,
    max_upload_bytes: int = MAX_UPLOAD_BYTES,
) -> PreparedImage:
    """Validate, EXIF-orient, resize, assess quality, and base64-encode an image."""
    _validate_filename(filename)

    if not raw_bytes:
        raise ImageValidationError("Uploaded file is empty.")
    if len(raw_bytes) > max_upload_bytes:
        limit_mb = max_upload_bytes / (1024 * 1024)
        raise ImageValidationError(
            f"Image exceeds the maximum allowed size of {limit_mb:.0f} MB."
        )

    try:
        with Image.open(io.BytesIO(raw_bytes)) as opened:
            opened.load()
            oriented = ImageOps.exif_transpose(opened)
            orig_w, orig_h = oriented.size
            if orig_w < MIN_IMAGE_DIMENSION or orig_h < MIN_IMAGE_DIMENSION:
                raise ImageValidationError(
                    f"Image is too small ({orig_w}×{orig_h} px). "
                    f"Upload at least {MIN_IMAGE_DIMENSION}×{MIN_IMAGE_DIMENSION} px."
                )
            if oriented.mode in ("RGBA", "LA", "PA"):
                background = Image.new("RGB", oriented.size, (255, 255, 255))
                alpha = oriented.convert("RGBA").split()[-1]
                background.paste(oriented.convert("RGB"), mask=alpha)
                rgb = background
            else:
                rgb = oriented.convert("RGB")
    except ImageValidationError:
        raise
    except (UnidentifiedImageError, OSError, SyntaxError, ValueError) as exc:
        raise ImageValidationError(
            "Invalid or corrupted image file. Please upload a valid JPEG, PNG, WebP, or BMP image."
        ) from exc

    # Resize down for CPU-efficient encoding without upscaling small photos.
    bounded_side = max(256, min(1024, int(max_side)))
    processed = rgb.copy()
    if max(processed.size) > bounded_side:
        processed.thumbnail((bounded_side, bounded_side), Image.Resampling.LANCZOS)
    proc_w, proc_h = processed.size

    brightness = _compute_brightness(processed)
    edge_var = _compute_edge_variance(processed)

    warnings: list[str] = []
    severely_unclear = False
    if brightness < MIN_BRIGHTNESS_MEAN:
        warnings.append("Image is very dark; lighting may prevent accurate note reading.")
        severely_unclear = True
    elif brightness > MAX_BRIGHTNESS_MEAN:
        warnings.append("Image is heavily overexposed or blank.")
        severely_unclear = True

    if edge_var < MIN_EDGE_VARIANCE:
        warnings.append("Image appears very blurry or lacks readable detail.")
        severely_unclear = True

    buf = io.BytesIO()
    processed.save(buf, format="JPEG", quality=max(50, min(95, int(jpeg_quality))), optimize=True)
    encoded = buf.getvalue()
    b64 = base64.b64encode(encoded).decode("ascii")

    return PreparedImage(
        base64_jpeg=b64,
        metrics=ImageQualityMetrics(
            width=orig_w,
            height=orig_h,
            processed_width=proc_w,
            processed_height=proc_h,
            encoded_bytes=len(encoded),
            base64_length=len(b64),
            jpeg_quality=max(50, min(95, int(jpeg_quality))),
            brightness_mean=round(brightness, 1),
            edge_variance=round(edge_var, 1),
            warnings=tuple(warnings),
            is_severely_unclear=severely_unclear,
        ),
        processed=processed,
    )
