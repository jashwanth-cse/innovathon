"""Command-line tester for offline Indian currency recognition."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from currency_recognition.config import (
    DEFAULT_MAX_IMAGE_SIDE,
    DEFAULT_MODEL,
    DEFAULT_NUM_PREDICT,
    DEFAULT_OLLAMA_URL,
    VALID_PROMPT_MODES,
    AppConfig,
    default_num_thread,
)
from currency_recognition.service import CurrencyRecognitionService


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(
        description="Recognize Indian currency notes (₹10–₹500) offline using Ollama moondream:1.8b."
    )
    p.add_argument("image", type=Path, help="Path to an image file of Indian currency notes.")
    p.add_argument("--mode", choices=sorted(VALID_PROMPT_MODES), default="two_pass")
    p.add_argument("--model", default=DEFAULT_MODEL)
    p.add_argument("--url", default=DEFAULT_OLLAMA_URL)
    p.add_argument("--threads", type=int, default=default_num_thread())
    p.add_argument("--max-side", type=int, default=DEFAULT_MAX_IMAGE_SIDE)
    p.add_argument("--num-predict", type=int, default=DEFAULT_NUM_PREDICT)
    p.add_argument("--no-quality-check", action="store_true")
    p.add_argument("--speak", action="store_true", help="Speak the Python-calculated total offline.")
    p.add_argument("--json", action="store_true", help="Print full JSON result.")
    return p


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    if not args.image.is_file():
        print(f"Error: file not found: {args.image}", file=sys.stderr)
        return 2

    config = AppConfig(
        ollama_base_url=args.url,
        model=args.model,
        num_thread=args.threads,
        max_image_side=args.max_side,
        num_predict=args.num_predict,
        prompt_mode=args.mode,
        check_image_quality=not args.no_quality_check,
    )
    service = CurrencyRecognitionService(config)
    result = service.recognize_bytes(args.image.read_bytes(), filename=args.image.name)

    if args.json:
        print(json.dumps(result.to_dict(), indent=2, ensure_ascii=False))
    else:
        print(f"Status : {result.status}")
        print(f"Message: {result.message}")
        print("Counts :")
        for denom, count in result.counts.items():
            if count > 0:
                print(f"  ₹{denom}: {count} (₹{int(denom) * count:,})")
        print(f"Total  : ₹{result.total_amount:,} ({result.total_notes} supported note(s))")
        if result.unsupported_items:
            print(f"Unsupported: {', '.join(result.unsupported_items)}")
        if result.warnings:
            print(f"Warnings   : {' | '.join(result.warnings)}")
        if result.timings:
            t = result.timings
            print(
                f"Timing : wall={t['total_wall_seconds']}s load={t['load_seconds']}s "
                f"peval={t['prompt_eval_seconds']}s eval={t['eval_seconds']}s"
            )

    if args.speak and result.announcement_text:
        from currency_recognition.tts import TTSError, speak_direct

        try:
            voice_name = speak_direct(result.announcement_text)
            print(f"Spoken ({voice_name}): {result.announcement_text}")
        except TTSError as exc:
            print(f"TTS warning: {exc}", file=sys.stderr)

    return 0 if result.status in ("ok", "partial") else 1


if __name__ == "__main__":
    raise SystemExit(main())
