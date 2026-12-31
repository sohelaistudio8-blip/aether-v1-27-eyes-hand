"""Model and voice profile metadata. Licences are recorded from the model cards
checked on 2026-12-29 (see docs/RESEARCH-AND-LIMITS.md for the full table).
"""
from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class EngineSpec:
    id: str
    title: str
    kind: str                      # "indic_tiny" | "piper" | "kokoro"
    languages: tuple[str, ...]
    voices: tuple[str, ...]
    default_voice: str
    sample_rate: int
    model_license: str
    commercial_use: str            # short honest note
    source: str
    footprint_mb: int
    location: str                  # relative path inside AETHER_MODELS_DIR
    needs_gpu: bool = False
    streaming: bool = True         # sentence-level streaming supported by the server
    note: str = ""


ENGINE_SPECS: dict[str, EngineSpec] = {
    "indic_bn": EngineSpec(
        id="indic_bn",
        title="Indic Tiny TTS Bengali (ONNX, female/male)",
        kind="indic_tiny",
        languages=("bn",),
        voices=("female", "male"),
        default_voice="female",
        sample_rate=24000,
        model_license="CC-BY-4.0 (weights, trained on AI4Bharat Rasa); runtime code MIT",
        commercial_use="Allowed with attribution (CC-BY-4.0).",
        source="https://huggingface.co/sulabhkatiyar/indic-tiny-tts-bengali",
        footprint_mb=96,
        location="indic_tiny_bengali",
        note="22.5M params, CPU ONNX, Bengali script + English words via lookup table.",
    ),
    "piper_bn": EngineSpec(
        id="piper_bn",
        title="Piper bn_BD-google-medium (16 speakers)",
        kind="piper",
        languages=("bn",),
        voices=("default",),
        default_voice="default",
        sample_rate=22050,
        model_license="piper-voices repo MIT; model card training data CC-BY-SA-4.0 (OpenSLR 37) + CMU licence",
        commercial_use="Repo MIT; training data share-alike terms must be kept. Fallback only.",
        source="https://huggingface.co/rhasspy/piper-voices/tree/main/bn/bn_BD/google/medium",
        footprint_mb=77,
        location="piper/bn_BD-google-medium.onnx",
        note="Fallback Bengali engine. Default speaker; quality lower than indic_bn in published CER tests.",
    ),
    "kokoro_en": EngineSpec(
        id="kokoro_en",
        title="Kokoro-82M v1.0 (ONNX, 54 voices)",
        kind="kokoro",
        languages=("en",),
        voices=("af_heart", "af_bella", "af_nicole", "bf_emma", "am_michael"),
        default_voice="af_heart",
        sample_rate=24000,
        model_license="Apache-2.0",
        commercial_use="Allowed (Apache-2.0).",
        source="https://huggingface.co/hexgrad/Kokoro-82M",
        footprint_mb=353,
        location="kokoro",
        note="English only. No Bengali voice exists in Kokoro v1.0.",
    ),
    "piper_en": EngineSpec(
        id="piper_en",
        title="Piper en_US-amy-medium (female)",
        kind="piper",
        languages=("en",),
        voices=("default",),
        default_voice="default",
        sample_rate=22050,
        model_license="piper-voices repo MIT; MODEL_CARD dataset terms",
        commercial_use="MIT repo; check MODEL_CARD dataset terms before redistribution.",
        source="https://huggingface.co/rhasspy/piper-voices/tree/main/en/en_US/amy/medium",
        footprint_mb=63,
        location="piper/en_US-amy-medium.onnx",
        note="Small fast English fallback.",
    ),
}

# Preferred order per language: first available engine wins, next is the fallback.
LANGUAGE_ROUTES: dict[str, tuple[str, ...]] = {
    "bn": ("indic_bn", "piper_bn"),
    "en": ("kokoro_en", "piper_en"),
}

# Named companion profiles exposed by GET /v1/voices.
VOICE_PROFILES: dict[str, dict[str, str]] = {
    "companion_female": {
        "language": "auto",
        "description": "AETHER companion female voice. Bengali -> indic_bn female; English -> kokoro_en af_heart.",
        "bn_engine": "indic_bn",
        "bn_voice": "female",
        "en_engine": "kokoro_en",
        "en_voice": "af_heart",
    },
    "aether_bengali_female": {
        "language": "bn",
        "description": "Calm Bengali female voice (Indic Tiny TTS Bengali female).",
        "bn_engine": "indic_bn",
        "bn_voice": "female",
    },
    "aether_bengali_male": {
        "language": "bn",
        "description": "Bengali male voice (Indic Tiny TTS Bengali male).",
        "bn_engine": "indic_bn",
        "bn_voice": "male",
    },
    "aether_english_female": {
        "language": "en",
        "description": "English female voice (Kokoro af_heart).",
        "en_engine": "kokoro_en",
        "en_voice": "af_heart",
    },
    "aether_english_male": {
        "language": "en",
        "description": "English male voice (Kokoro am_michael).",
        "en_engine": "kokoro_en",
        "en_voice": "am_michael",
    },
    "piper_bengali": {
        "language": "bn",
        "description": "Piper bn_BD-google-medium fallback voice.",
        "bn_engine": "piper_bn",
        "bn_voice": "default",
    },
    "piper_english": {
        "language": "en",
        "description": "Piper en_US-amy-medium fallback voice.",
        "en_engine": "piper_en",
        "en_voice": "default",
    },
}


def detect_language(text: str, requested: str = "auto") -> str:
    """'auto' uses the Unicode Bengali block (U+0980..U+09FF)."""
    req = (requested or "auto").strip().lower()
    if req not in ("auto", "bn", "en"):
        raise ValueError("language must be auto, bn or en")
    if req != "auto":
        return req
    return "bn" if any("\u0980" <= ch <= "\u09ff" for ch in text) else "en"
