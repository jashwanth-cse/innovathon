"""Defensive parser and Python total calculator for moondream:1.8b responses."""

from __future__ import annotations

import json
import re
from collections import Counter
from dataclasses import dataclass, field

from currency_recognition.config import (
    KNOWN_UNSUPPORTED_INR,
    MAX_COUNT_PER_DENOMINATION,
    MAX_TOTAL_NOTES_PER_IMAGE,
    SUPPORTED_DENOMINATIONS,
)

SUPPORTED_SET = frozenset(SUPPORTED_DENOMINATIONS)
UNSUPPORTED_INR_SET = frozenset(KNOWN_UNSUPPORTED_INR)

WORD_TO_COUNT: dict[str, int] = {
    "a": 1,
    "an": 1,
    "one": 1,
    "single": 1,
    "another": 1,
    "two": 2,
    "pair": 2,
    "three": 3,
    "four": 4,
    "five": 5,
    "six": 6,
    "seven": 7,
    "eight": 8,
    "nine": 9,
    "ten": 10,
    "eleven": 11,
    "twelve": 12,
}

ORDINAL_WORDS = r"(?:first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)"
COUNT_TOKEN = r"(?:\d+|" + "|".join(sorted(WORD_TO_COUNT, key=len, reverse=True)) + r")"
SUPPORTED_ALT = "|".join(str(d) for d in sorted(SUPPORTED_DENOMINATIONS, reverse=True))

UNCLEAR_PHRASES: tuple[str, ...] = (
    "unclear",
    "too blurry",
    "very blurry",
    "is blurry",
    "blurred",
    "out of focus",
    "cannot read",
    "can't read",
    "cannot tell",
    "can't tell",
    "not readable",
    "not legible",
    "no legible",
    "unreadable",
    "illegible",
    "no discernible text",
    "no readable text",
    "hard to read",
    "no currency",
    "no bank note",
    "no banknote",
    "no indian rupee",
    "no rupee",
    "no money",
    "no note",
    "not a currency",
    "does not contain currency",
    "does not show any currency",
    "no text",
)

CURRENCY_SIGNAL_RE = re.compile(
    r"\b(?:rupee|rupees|inr|rs\.?|bank\s*note|banknote|currency|money|cash|bill|bills|notes?|denomination|reserve\s+bank|rbi)\b|₹",
    re.IGNORECASE,
)

FOREIGN_CURRENCY_RE = re.compile(
    r"(?:\$\s*\d+|\b\d+(?:\.\d+)?\s*(?:usd|dollars?|eur|euros?|gbp|pounds?|yen|dirhams?|aed)\b|€\s*\d+|£\s*\d+)",
    re.IGNORECASE,
)

DECIMAL_RUPEE_RE = re.compile(
    r"(?:₹|rs\.?|inr)\s*(\d+\.\d+)\b|\b(\d+\.\d+)\s*(?:indian\s+)?(?:rupees?|rs\.?|inr)\b",
    re.IGNORECASE,
)

NOTE_WORD = r"(?:bank\s*notes?|banknotes?|currency\s+notes?|notes?|bills?)"
NOTE_WORD_SINGULAR = r"(?:bank\s*note|banknote|currency\s+note|note|bill)"

# Explicit denomination mentions with numeric values.
MONEY_VALUE_RE = re.compile(
    r"(?:₹|rs\.?|inr)\s*(\d{1,5})(?!\.\d)\b"
    rf"|\b(\d{{1,5}})(?!\.\d)\s*(?:indian\s+)?(?:rupees?|rupee|inr)\s*{NOTE_WORD}?\b"
    r"|\b(?:denomination(?:\s+of)?|worth|value(?:\s+of)?(?:\s+is)?)\s+(?:₹|rs\.?|inr\s*)?(\d{1,5})(?!\.\d)\b",
    re.IGNORECASE,
)

# Explicit count + denomination patterns, e.g. "two 100 rupee notes", "a 100 Indian Rupee banknote", "3 x ₹500".
COUNT_BEFORE_DENOM_RE = re.compile(
    rf"\b({COUNT_TOKEN})\s*(?:x|×|\s)\s*(?:₹|rs\.?|inr\s*)?(\d{{1,5}})(?!\.\d)"
    rf"\s*(?:indian\s+)?(?:rupees?|rupee|rs\.?|inr)?\s*{NOTE_WORD}\b",
    re.IGNORECASE,
)

# Key-value line format, e.g. "500: 2" or "₹100 = 3" or "50 x 2".
KV_LINE_RE = re.compile(
    r"^\s*(?:₹|rs\.?|inr\s*)?(\d{1,5})\s*(?:[:=]|x|×)\s*(\d{1,3})\s*$",
    re.IGNORECASE,
)

# Ordinal list pattern that moondream:1.8b likes to emit:
# "the first note being worth 100 rupee, the second note being worth 50 rupee"
ORDINAL_WORTH_RE = re.compile(
    rf"\b{ORDINAL_WORDS}\s+{NOTE_WORD_SINGULAR}\b[^.,;\n]{{0,40}}?\b(\d{{1,5}})(?!\.\d)\s*(?:indian\s+)?(?:rupees?|rupee|rs\.?|inr)\b",
    re.IGNORECASE,
)

# Generic total note count pattern: "There are two Indian rupee notes ... value of each note is 500"
EACH_NOTE_COUNT_RE = re.compile(
    rf"\bthere\s+(?:are|is)\s+({COUNT_TOKEN})\s+(?:indian\s+)?(?:rupee\s+)?{NOTE_WORD}\b",
    re.IGNORECASE,
)
EACH_VALUE_RE = re.compile(
    rf"\bvalue\s+of\s+each\s+{NOTE_WORD_SINGULAR}\s+is\s*(?:₹|rs\.?|inr\s*)?(\d{{1,5}})(?!\.\d)\b",
    re.IGNORECASE,
)

WORD_TO_DENOM: tuple[tuple[str, int], ...] = (
    ("two thousand", 2000),
    ("one thousand", 1000),
    ("five hundred", 500),
    ("two hundred", 200),
    ("one hundred", 100),
    ("hundred", 100),
    ("fifty", 50),
    ("twenty", 20),
    ("ten", 10),
)

WORD_DENOM_RE = re.compile(
    r"\b(" + "|".join(re.escape(w) for w, _ in WORD_TO_DENOM) + r")\s+(?:indian\s+)?(?:rupees?|rupee)\b",
    re.IGNORECASE,
)
WORD_DENOM_MAP: dict[str, int] = dict(WORD_TO_DENOM)

# Plural note count mention, e.g. "two Indian banknotes", "3 green currency notes"
PLURAL_NOTES_RE = re.compile(
    rf"\b({COUNT_TOKEN})\s+(?:(?:indian|green|blue|pink|purple|brown|orange|yellow|gray|grey|rectangular|paper|new|old|currency|rupee)\s+){{0,3}}(?:bank\s*notes?|banknotes?|currency\s+notes?|notes?|bills?)\b",
    re.IGNORECASE,
)

SHARED_DENOM_CUES: tuple[str, ...] = (
    "displayed on them",
    "printed on them",
    "written on them",
    "on both of them",
    "on both notes",
    "on both banknotes",
    "both of them",
    "same denomination",
    "each worth",
    "each note is",
    "each banknote is",
    "all of them",
    "all worth",
)

# Per-note contrast phrasing, e.g. "one of which is a 50 Rupee banknote and the other a 500 Rupee banknote"
CONTRAST_DENOM_RE = re.compile(
    r"\b(?:one(?:\s+of\s+which)?\s+is(?:\s+a)?|the\s+other(?:\s+is)?(?:\s+a)?|left\s+(?:bank\s*note|note)\s+is(?:\s+a)?|right\s+(?:bank\s*note|note)\s+is(?:\s+a)?|top\s+(?:bank\s*note|note)\s+is(?:\s+a)?|bottom\s+(?:bank\s*note|note)\s+is(?:\s+a)?)"
    r"\s+(?:₹|rs\.?|inr\s*)?(\d{1,5})(?!\.\d)\s*(?:indian\s+)?(?:rupees?|rupee|inr)\b",
    re.IGNORECASE,
)

# Denomination-then-count phrasing: "500: 2 notes" / "Rs 100 (2)" / "100 rupee note x 2"
DENOM_THEN_COUNT_RE = re.compile(
    rf"(?:₹|rs\.?|inr\s*)?(\d{{1,5}})\s*(?:indian\s+)?(?:rupees?|rupee|rs\.?|inr)?\s*{NOTE_WORD}?\s*(?:x|×|\()\s*(\d{{1,3}})\)?",
    re.IGNORECASE,
)

CODE_FENCE_RE = re.compile(r"```(?:json)?\s*(.*?)\s*```", re.DOTALL | re.IGNORECASE)
NON_LATIN_RE = re.compile(r"[^\x00-\x7F₹×•–—’‘“”]")


@dataclass
class ParsedRecognition:
    """Structured parse output with deterministic Python total calculation."""

    status: str  # "ok" | "partial" | "unsupported" | "unclear" | "invalid_response"
    counts: dict[int, int] = field(default_factory=dict)
    total_amount: int = 0
    total_notes: int = 0
    unsupported_items: list[str] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)
    parse_mode: str = "none"  # "json" | "text" | "none"
    message: str = ""


def calculate_total(counts: dict[int, int]) -> int:
    """Calculate total INR amount strictly in Python from validated counts."""
    total = 0
    for denom, count in counts.items():
        if denom not in SUPPORTED_SET:
            raise ValueError(f"Unsupported denomination: {denom}")
        if not isinstance(count, int) or isinstance(count, bool) or count < 0:
            raise ValueError(f"Invalid note count for ₹{denom}: {count!r}")
        total += denom * count
    return total


def _to_int_count(token: str) -> int | None:
    cleaned = token.strip().lower()
    if cleaned.isdigit():
        return int(cleaned)
    return WORD_TO_COUNT.get(cleaned)


def _is_garbage_response(text: str) -> bool:
    """Detect empty output, punctuation-only noise, non-English loops, or runaway repetition."""
    stripped = text.strip()
    if not stripped or not re.search(r"[A-Za-z0-9]", stripped):
        return True
    # Check for heavy non-ASCII garbage (like moondream's Thai loop bug).
    if len(stripped) >= 12:
        non_ascii_ratio = len(NON_LATIN_RE.findall(stripped)) / len(stripped)
        if non_ascii_ratio > 0.35:
            return True
    # Check for degenerate repeating substrings (e.g. "abababababab" or "foo foo foo foo foo").
    words = stripped.lower().split()
    if len(words) >= 8:
        top_word, freq = Counter(words).most_common(1)[0]
        if len(top_word) >= 2 and freq / len(words) >= 0.7:
            return True
    if re.search(r"(.{3,16})\1{4,}", stripped):
        return True
    return False


def _extract_json_object(text: str) -> dict | None:
    """Extract a JSON dict if present (raw or fenced), rejecting malformed payloads."""
    candidates: list[str] = [text.strip()]
    for match in CODE_FENCE_RE.finditer(text):
        candidates.append(match.group(1).strip())
    first_brace = text.find("{")
    last_brace = text.rfind("}")
    if 0 <= first_brace < last_brace:
        candidates.append(text[first_brace : last_brace + 1])

    for cand in candidates:
        if not (cand.startswith("{") and cand.endswith("}")):
            continue
        try:
            obj = json.loads(cand)
        except json.JSONDecodeError:
            continue
        if isinstance(obj, dict):
            return obj
    return None


def _build_result(
    counts: dict[int, int],
    unsupported: list[str],
    warnings: list[str],
    parse_mode: str,
    *,
    unclear_flag: bool = False,
    invalid_reason: str | None = None,
) -> ParsedRecognition:
    if invalid_reason:
        return ParsedRecognition(
            status="invalid_response",
            warnings=warnings,
            parse_mode=parse_mode,
            message=invalid_reason,
        )

    cleaned_counts = {
        int(d): int(c)
        for d, c in sorted(counts.items())
        if int(d) in SUPPORTED_SET and int(c) > 0
    }
    dedup_unsupported = list(dict.fromkeys(unsupported))

    # Reject absurd hallucinated counts.
    for denom, count in cleaned_counts.items():
        if count > MAX_COUNT_PER_DENOMINATION:
            return ParsedRecognition(
                status="invalid_response",
                warnings=warnings,
                parse_mode=parse_mode,
                message=(
                    f"Model returned an implausible count ({count}) for ₹{denom}. "
                    "Please retry with a clearer photo."
                ),
            )

    total_notes = sum(cleaned_counts.values())
    if total_notes > MAX_TOTAL_NOTES_PER_IMAGE:
        return ParsedRecognition(
            status="invalid_response",
            warnings=warnings,
            parse_mode=parse_mode,
            message=(
                f"Model returned an implausible total note count ({total_notes}). "
                "Please retry with fewer notes or a clearer photo."
            ),
        )

    total_amount = calculate_total(cleaned_counts)

    if cleaned_counts and dedup_unsupported:
        return ParsedRecognition(
            status="partial",
            counts=cleaned_counts,
            total_amount=total_amount,
            total_notes=total_notes,
            unsupported_items=dedup_unsupported,
            warnings=warnings,
            parse_mode=parse_mode,
            message=(
                "Recognized supported notes and detected unsupported denomination(s) "
                "excluded from the total."
            ),
        )
    if cleaned_counts:
        if unclear_flag:
            warnings.append(
                "Model also indicated some uncertainty; verify the counts against the image."
            )
        return ParsedRecognition(
            status="ok",
            counts=cleaned_counts,
            total_amount=total_amount,
            total_notes=total_notes,
            warnings=warnings,
            parse_mode=parse_mode,
            message=f"Recognized {total_notes} supported note(s) totaling ₹{total_amount:,}.",
        )
    if dedup_unsupported:
        return ParsedRecognition(
            status="unsupported",
            unsupported_items=dedup_unsupported,
            warnings=warnings,
            parse_mode=parse_mode,
            message=(
                "Only unsupported denomination(s) or foreign currency were detected. "
                "Supported INR notes: ₹10, ₹20, ₹50, ₹100, ₹200, ₹500."
            ),
        )
    return ParsedRecognition(
        status="unclear",
        warnings=warnings,
        parse_mode=parse_mode,
        message=(
            "Could not clearly recognize any supported Indian currency notes. "
            "Upload a well-lit, sharp photo showing the note denomination clearly."
        ),
    )


def _parse_json_payload(obj: dict) -> ParsedRecognition | None:
    """Validate structured JSON matching either {'notes': {...}} or {'denominations': [...]}."""
    counts: dict[int, int] = {}
    unsupported: list[str] = []
    warnings: list[str] = []

    raw_unsupported = obj.get("unsupported", [])
    if isinstance(raw_unsupported, list):
        for item in raw_unsupported:
            if isinstance(item, (int, float)) and not isinstance(item, bool):
                # Ignore moondream bounding-box hallucination floats in [0, 1].
                if isinstance(item, float) and 0.0 <= item <= 1.0:
                    return None
                unsupported.append(f"₹{int(item)}" if float(item).is_integer() else str(item))
            elif isinstance(item, str) and item.strip():
                unsupported.append(item.strip())

    unclear_flag = bool(obj.get("unclear", False))

    if "in" in obj and isinstance(obj.get("in"), list):
        return None

    if "notes" in obj:
        notes = obj["notes"]
        if isinstance(notes, dict):
            iterable = list(notes.items())
        elif isinstance(notes, list):
            # moondream sometimes wraps dicts in a list and emits bbox keys like "in".
            if any(isinstance(x, dict) and "in" in x for x in notes):
                return None
            iterable = []
            for entry in notes:
                if not isinstance(entry, dict):
                    return None
                iterable.extend(entry.items())
        else:
            return _build_result(
                {}, [], [], "json", invalid_reason="Model JSON field 'notes' has an invalid type."
            )

        for raw_key, raw_val in iterable:
            key_clean = re.sub(r"[₹,\s]|rs\.?|inr", "", str(raw_key), flags=re.IGNORECASE)
            if not key_clean.isdigit():
                return _build_result(
                    {}, [], [], "json",
                    invalid_reason=f"Invalid denomination key in model JSON: {raw_key!r}.",
                )
            denom = int(key_clean)
            if isinstance(raw_val, bool) or not isinstance(raw_val, (int, float)) or int(raw_val) != raw_val:
                return _build_result(
                    {}, [], [], "json",
                    invalid_reason=f"Invalid count for denomination {denom}: {raw_val!r}.",
                )
            count = int(raw_val)
            if count < 0:
                return _build_result(
                    {}, [], [], "json",
                    invalid_reason=f"Negative note count returned for denomination {denom}.",
                )
            if denom in SUPPORTED_SET:
                if count > 0:
                    counts[denom] = counts.get(denom, 0) + count
            elif count > 0:
                unsupported.append(f"₹{denom} (count: {count})")

        return _build_result(counts, unsupported, warnings, "json", unclear_flag=unclear_flag)

    if "denominations" in obj:
        entries = obj["denominations"]
        if not isinstance(entries, list):
            return _build_result(
                {}, [], [], "json",
                invalid_reason="Model JSON field 'denominations' must be a list.",
            )
        for entry in entries:
            if not isinstance(entry, dict) or "value" not in entry:
                return _build_result(
                    {}, [], [], "json",
                    invalid_reason="Model JSON entry in 'denominations' is missing 'value'.",
                )
            raw_denom = entry["value"]
            raw_count = entry.get("count", 1)
            if isinstance(raw_denom, bool) or not isinstance(raw_denom, (int, float)):
                return _build_result(
                    {}, [], [], "json",
                    invalid_reason=f"Invalid denomination value: {raw_denom!r}.",
                )
            if isinstance(raw_count, bool) or not isinstance(raw_count, (int, float)) or int(raw_count) != raw_count:
                return _build_result(
                    {}, [], [], "json",
                    invalid_reason=f"Invalid note count: {raw_count!r}.",
                )
            denom = int(raw_denom)
            count = int(raw_count)
            if count < 0:
                return _build_result(
                    {}, [], [], "json",
                    invalid_reason=f"Negative note count returned for denomination {denom}.",
                )
            if denom in SUPPORTED_SET:
                if count > 0:
                    counts[denom] = counts.get(denom, 0) + count
            elif count > 0:
                unsupported.append(f"₹{denom} (count: {count})")
        return _build_result(counts, unsupported, warnings, "json", unclear_flag=unclear_flag)

    return None


def _parse_text_response(text: str) -> ParsedRecognition:
    """Parse moondream's natural-language or key-value response conservatively."""
    lower = text.lower()
    warnings: list[str] = []
    unsupported: list[str] = []
    counts: Counter[int] = Counter()

    # Track decimal rupee hallucinations (e.g. "0.25 rupee") from moondream on blurry/non-note images.
    decimal_matches = [m.group(1) or m.group(2) for m in DECIMAL_RUPEE_RE.finditer(text)]
    if decimal_matches:
        for val in decimal_matches:
            unsupported.append(f"₹{val}")
        warnings.append(
            "Model mentioned fractional rupee values, which are not valid banknotes "
            "(often indicates a blurry or non-currency image)."
        )

    for match in FOREIGN_CURRENCY_RE.finditer(text):
        unsupported.append(match.group(0).strip())

    unclear_flag = any(phrase in lower for phrase in UNCLEAR_PHRASES)

    # 1. Strict key-value lines (e.g. "500: 2\n100: 1")
    non_empty_lines = [ln.strip() for ln in text.splitlines() if ln.strip()]
    kv_matches = [KV_LINE_RE.match(ln) for ln in non_empty_lines]
    if non_empty_lines and all(kv_matches):
        for m in kv_matches:
            assert m is not None
            denom = int(m.group(1))
            count = int(m.group(2))
            if denom in SUPPORTED_SET:
                if count > 0:
                    counts[denom] += count
            elif count > 0:
                unsupported.append(f"₹{denom} (count: {count})")
        return _build_result(dict(counts), unsupported, warnings, "text", unclear_flag=unclear_flag)

    # 2. Ordinal pattern ("first note being worth 100 rupee, second note being worth 50 rupee")
    ordinal_hits = [int(m.group(1)) for m in ORDINAL_WORTH_RE.finditer(text)]
    if ordinal_hits:
        for denom in ordinal_hits:
            if denom in SUPPORTED_SET:
                counts[denom] += 1
            else:
                unsupported.append(f"₹{denom}")
        return _build_result(dict(counts), unsupported, warnings, "text", unclear_flag=unclear_flag)

    # 2b. Per-note contrast pattern ("one of which is a 50 Rupee banknote and the other a 500 Rupee banknote")
    contrast_hits = [int(m.group(1)) for m in CONTRAST_DENOM_RE.finditer(text)]
    if len(contrast_hits) >= 2:
        for denom in contrast_hits:
            if denom in SUPPORTED_SET:
                counts[denom] += 1
            else:
                unsupported.append(f"₹{denom}")
        return _build_result(dict(counts), unsupported, warnings, "text", unclear_flag=unclear_flag)

    # 3. Explicit count + denomination phrases ("two 100 rupee notes", "3 x ₹500 notes")
    found_counted = False
    for m in COUNT_BEFORE_DENOM_RE.finditer(text):
        cnt = _to_int_count(m.group(1))
        denom = int(m.group(2))
        if cnt is None or cnt <= 0:
            continue
        # Guard against "100 rupee note" being misread if someone wrote "500 100 rupee"
        if denom in SUPPORTED_SET:
            counts[denom] += cnt
            found_counted = True
        elif denom in UNSUPPORTED_INR_SET or denom >= 1:
            unsupported.append(f"₹{denom} (count: {cnt})")
            found_counted = True

    if not found_counted:
        for m in DENOM_THEN_COUNT_RE.finditer(text):
            denom = int(m.group(1))
            cnt = int(m.group(2))
            if cnt <= 0:
                continue
            if denom in SUPPORTED_SET:
                counts[denom] += cnt
                found_counted = True
            elif denom in UNSUPPORTED_INR_SET:
                unsupported.append(f"₹{denom} (count: {cnt})")
                found_counted = True

    if found_counted:
        return _build_result(dict(counts), unsupported, warnings, "text", unclear_flag=unclear_flag)

    # 4. "There are two ... value of each note is 500"
    each_count_m = EACH_NOTE_COUNT_RE.search(text)
    each_val_m = EACH_VALUE_RE.search(text)
    if each_count_m and each_val_m:
        cnt = _to_int_count(each_count_m.group(1))
        denom = int(each_val_m.group(1))
        if cnt and cnt > 0:
            if denom in SUPPORTED_SET:
                counts[denom] += cnt
            else:
                unsupported.append(f"₹{denom} (count: {cnt})")
            return _build_result(dict(counts), unsupported, warnings, "text", unclear_flag=unclear_flag)

    # 5. Direct denomination mentions (numeric + word forms like "fifty Rupees")
    seen_supported: set[int] = set()
    for m in MONEY_VALUE_RE.finditer(text):
        raw_num = m.group(1) or m.group(2) or m.group(3)
        if not raw_num:
            continue
        denom = int(raw_num)
        if denom in SUPPORTED_SET:
            seen_supported.add(denom)
        elif denom in UNSUPPORTED_INR_SET or denom in (200, 500, 1000, 2000) or denom > 0:
            unsupported.append(f"₹{denom}")

    for m in WORD_DENOM_RE.finditer(text):
        denom = WORD_DENOM_MAP.get(m.group(1).strip().lower())
        if denom is None:
            continue
        if denom in SUPPORTED_SET:
            seen_supported.add(denom)
        elif denom in UNSUPPORTED_INR_SET:
            unsupported.append(f"₹{denom}")

    if seen_supported:
        # If exactly one supported denomination is mentioned together with a plural note count
        # AND a cue stating that denomination applies to all/both notes, use that count.
        inferred_count = 1
        if len(seen_supported) == 1 and not unsupported:
            plural_m = PLURAL_NOTES_RE.search(text)
            if plural_m:
                cand_cnt = _to_int_count(plural_m.group(1))
                if cand_cnt and 2 <= cand_cnt <= MAX_COUNT_PER_DENOMINATION:
                    if any(cue in lower for cue in SHARED_DENOM_CUES):
                        inferred_count = cand_cnt
        for denom in sorted(seen_supported):
            counts[denom] = inferred_count
        if inferred_count == 1:
            warnings.append(
                "Explicit per-denomination counts were not clear in the model reply; "
                "counted 1 note per distinct mentioned denomination."
            )
        return _build_result(dict(counts), unsupported, warnings, "text", unclear_flag=unclear_flag)

    # No valid currency detected — check if purely decimal hallucination / unclear / non-currency
    if decimal_matches and not unsupported:
        return _build_result({}, [], warnings, "text", unclear_flag=True)

    return _build_result({}, unsupported, warnings, "text", unclear_flag=unclear_flag)


def extract_reported_note_count(text: str) -> int | None:
    """Return the plural note count stated in a description (e.g. 'two Indian banknotes' -> 2)."""
    if not isinstance(text, str) or _is_garbage_response(text):
        return None
    m = PLURAL_NOTES_RE.search(text)
    if not m:
        return None
    cnt = _to_int_count(m.group(1))
    if cnt is not None and 2 <= cnt <= MAX_TOTAL_NOTES_PER_IMAGE:
        return cnt
    return None


def looks_like_currency(inspect_text: str) -> bool:
    """Gatekeeper check on pass-1 neutral description before running pass-2 counting."""
    if _is_garbage_response(inspect_text):
        return False
    lower = inspect_text.lower()
    if any(phrase in lower for phrase in UNCLEAR_PHRASES):
        # Allow through only if it explicitly names a currency denomination anyway.
        if not MONEY_VALUE_RE.search(inspect_text):
            return False
    if CURRENCY_SIGNAL_RE.search(inspect_text):
        return True
    if MONEY_VALUE_RE.search(inspect_text):
        return True
    return False


def parse_model_response(raw_text: str) -> ParsedRecognition:
    """Parse raw Ollama response text into validated counts and Python-computed total."""
    if not isinstance(raw_text, str):
        return ParsedRecognition(
            status="invalid_response",
            message="Model response was not text.",
        )

    cleaned = raw_text.strip()
    if _is_garbage_response(cleaned):
        return ParsedRecognition(
            status="invalid_response",
            message=(
                "The model returned an empty or garbled response. "
                "Try uploading a clearer image or switching prompt mode."
            ),
        )

    json_obj = _extract_json_object(cleaned)
    if json_obj is not None:
        parsed = _parse_json_payload(json_obj)
        if parsed is not None:
            return parsed
        return ParsedRecognition(
            status="invalid_response",
            parse_mode="json",
            message=(
                "The model returned malformed or unexpected JSON (for example, "
                "missing note counts). Try the 'two_pass' or 'single_pass' prompt mode."
            ),
        )

    return _parse_text_response(cleaned)
