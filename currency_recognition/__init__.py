"""Offline Indian currency recognition prototype powered by Ollama moondream:1.8b."""

from currency_recognition.config import SUPPORTED_DENOMINATIONS, AppConfig
from currency_recognition.service import CurrencyRecognitionService, RecognitionResult

__all__ = [
    "AppConfig",
    "CurrencyRecognitionService",
    "RecognitionResult",
    "SUPPORTED_DENOMINATIONS",
]
