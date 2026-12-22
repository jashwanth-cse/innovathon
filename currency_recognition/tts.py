"""Offline local Text-to-Speech (TTS) engine using built-in Windows SAPI voices.

No downloads, cloud APIs, or temporary audio files on disk.
"""

from __future__ import annotations

import io
import wave
from dataclasses import dataclass

# SAPI SAFT22kHz16BitMono audio format constant
_SAFT_22KHZ_16BIT_MONO = 22
_SAMPLE_RATE = 22050
_CHANNELS = 1
_SAMPLE_WIDTH = 2  # 16-bit PCM

# Preference order for natural, clear local English voices already installed on Windows.
_PREFERRED_VOICE_KEYWORDS: tuple[str, ...] = (
    "india",
    "en-in",
    "hazel",
    "great britain",
    "en-gb",
    "zira",
    "united states",
    "en-us",
    "david",
)


class TTSError(RuntimeError):
    """Raised when local offline TTS synthesis is unavailable or fails."""


@dataclass(frozen=True)
class TTSAudio:
    """Synthesized in-memory WAV audio plus metadata."""

    wav_bytes: bytes
    voice_name: str
    text: str


def format_total_announcement(total_amount: int) -> str:
    """Build the spoken phrase strictly from the Python-calculated integer total."""
    if isinstance(total_amount, bool) or not isinstance(total_amount, int) or total_amount < 0:
        raise ValueError(f"Invalid total_amount for speech announcement: {total_amount!r}")
    return f"Total amount: {total_amount} rupees."


def _pcm_to_wav(pcm_bytes: bytes, *, sample_rate: int = _SAMPLE_RATE) -> bytes:
    buf = io.BytesIO()
    with wave.open(buf, "wb") as wf:
        wf.setnchannels(_CHANNELS)
        wf.setsampwidth(_SAMPLE_WIDTH)
        wf.setframerate(sample_rate)
        wf.writeframes(pcm_bytes)
    return buf.getvalue()


def _voice_rank(description: str) -> int:
    lower = description.lower()
    for idx, keyword in enumerate(_PREFERRED_VOICE_KEYWORDS):
        if keyword in lower:
            return idx
    return len(_PREFERRED_VOICE_KEYWORDS)


def _select_best_voice(speaker: object) -> tuple[object | None, str]:
    voices = speaker.GetVoices()  # type: ignore[attr-defined]
    best_voice = None
    best_name = ""
    best_rank = len(_PREFERRED_VOICE_KEYWORDS) + 1
    for i in range(voices.Count):
        candidate = voices.Item(i)
        desc = str(candidate.GetDescription())
        rank = _voice_rank(desc)
        if rank < best_rank:
            best_rank = rank
            best_voice = candidate
            best_name = desc
    if best_voice is not None:
        speaker.Voice = best_voice  # type: ignore[attr-defined]
    elif voices.Count > 0:
        fallback = voices.Item(0)
        speaker.Voice = fallback  # type: ignore[attr-defined]
        best_name = str(fallback.GetDescription())
    return best_voice, best_name


def _import_sapi():
    try:
        import pythoncom  # type: ignore[import-untyped]
        import win32com.client  # type: ignore[import-untyped]
    except ImportError as exc:
        raise TTSError(
            "Local Windows SAPI TTS (pywin32/win32com) is not available in this Python environment."
        ) from exc
    return pythoncom, win32com.client


def list_local_voices() -> list[str]:
    """Return installed local SAPI voice descriptions."""
    pythoncom, win32_client = _import_sapi()
    pythoncom.CoInitialize()
    try:
        speaker = win32_client.Dispatch("SAPI.SpVoice")
        voices = speaker.GetVoices()
        return [str(voices.Item(i).GetDescription()) for i in range(voices.Count)]
    except Exception as exc:
        raise TTSError(f"Could not enumerate local TTS voices: {exc}") from exc
    finally:
        pythoncom.CoUninitialize()


def get_default_voice_name() -> str:
    """Return the description of the preferred local voice without synthesizing audio."""
    pythoncom, win32_client = _import_sapi()
    pythoncom.CoInitialize()
    try:
        speaker = win32_client.Dispatch("SAPI.SpVoice")
        _, name = _select_best_voice(speaker)
        return name
    except Exception as exc:
        raise TTSError(f"Could not access local TTS voice: {exc}") from exc
    finally:
        pythoncom.CoUninitialize()


def synthesize_wav(text: str, *, rate: int = 0) -> TTSAudio:
    """Synthesize clear offline speech into in-memory WAV bytes using Windows SAPI."""
    cleaned = (text or "").strip()
    if not cleaned:
        raise ValueError("Cannot synthesize empty speech text.")

    pythoncom, win32_client = _import_sapi()
    pythoncom.CoInitialize()
    try:
        speaker = win32_client.Dispatch("SAPI.SpVoice")
        _, voice_name = _select_best_voice(speaker)
        speaker.Rate = max(-10, min(10, int(rate)))
        speaker.Volume = 100

        stream = win32_client.Dispatch("SAPI.SpMemoryStream")
        stream.Format.Type = _SAFT_22KHZ_16BIT_MONO
        speaker.AudioOutputStream = stream
        speaker.Speak(cleaned)
        pcm = bytes(stream.GetData())
        if not pcm:
            raise TTSError("Local TTS engine produced empty audio output.")
        return TTSAudio(
            wav_bytes=_pcm_to_wav(pcm, sample_rate=_SAMPLE_RATE),
            voice_name=voice_name,
            text=cleaned,
        )
    except TTSError:
        raise
    except Exception as exc:
        raise TTSError(f"Local offline TTS synthesis failed: {exc}") from exc
    finally:
        pythoncom.CoUninitialize()


def speak_direct(text: str, *, rate: int = 0) -> str:
    """Speak text directly through the local default audio device (used by CLI --speak)."""
    cleaned = (text or "").strip()
    if not cleaned:
        raise ValueError("Cannot speak empty text.")

    pythoncom, win32_client = _import_sapi()
    pythoncom.CoInitialize()
    try:
        speaker = win32_client.Dispatch("SAPI.SpVoice")
        _, voice_name = _select_best_voice(speaker)
        speaker.Rate = max(-10, min(10, int(rate)))
        speaker.Volume = 100
        speaker.Speak(cleaned)
        return voice_name
    except TTSError:
        raise
    except Exception as exc:
        raise TTSError(f"Local offline speech playback failed: {exc}") from exc
    finally:
        pythoncom.CoUninitialize()
