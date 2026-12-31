"""Provider-independent TTS engine layer for the AETHER Voice Server.

Engines load lazily from AETHER_MODELS_DIR. No engine calls any paid API.
If a model file is missing the engine is reported unavailable; nothing is faked.
"""
from __future__ import annotations

import asyncio
import sys
import threading
import time
from dataclasses import dataclass, field
from pathlib import Path

from .audio import to_pcm16
from .config import Settings
from .models_registry import ENGINE_SPECS, LANGUAGE_ROUTES, EngineSpec


class EngineUnavailable(Exception):
    """The engine cannot run here (model files missing or dependency missing)."""


class SynthesisError(Exception):
    """A synthesis attempt failed for this engine."""

    def __init__(self, message: str, code: str = "engine_error"):
        super().__init__(message)
        self.code = code


@dataclass
class Synthesized:
    pcm: bytes
    sample_rate: int
    engine_id: str
    voice: str


class BaseEngine:
    def __init__(self, spec: EngineSpec, settings: Settings):
        self.spec = spec
        self.settings = settings
        self._loaded = False

    def available(self) -> bool:
        raise NotImplementedError

    def load(self) -> None:
        raise NotImplementedError

    def synthesize(self, text: str, voice: str, speed: float) -> Synthesized:
        raise NotImplementedError


class IndicTinyEngine(BaseEngine):
    """Indic Tiny TTS Bengali ONNX: CC-BY-4.0, 24 kHz, female + male, no torch."""

    def __init__(self, spec: EngineSpec, settings: Settings):
        super().__init__(spec, settings)
        self.folder = settings.models_dir / spec.location
        self._tts = None

    def available(self) -> bool:
        return (
            (self.folder / "config.json").is_file()
            and (self.folder / "onnx" / "text_encoder.onnx").is_file()
            and (self.folder / "onnx" / "flow_decoder.onnx").is_file()
            and (self.folder / "onnx" / "vocoder.onnx").is_file()
            and (self.folder / "indic_tiny_tts" / "export" / "onnx_infer.py").is_file()
        )

    def load(self) -> None:
        if self._loaded:
            return
        if not self.available():
            raise EngineUnavailable(f"model files not found in {self.folder}")
        try:
            if str(self.folder) not in sys.path:
                sys.path.insert(0, str(self.folder))
            from indic_tiny_tts.export.onnx_infer import TinyTTSOnnx  # type: ignore

            self._tts = TinyTTSOnnx(str(self.folder), threads=self.settings.thread_count)
        except Exception as exc:  # dependency or model error
            raise EngineUnavailable(f"indic_bn load failed: {exc}") from exc
        self._loaded = True

    def synthesize(self, text: str, voice: str, speed: float) -> Synthesized:
        if not self._loaded:
            self.load()
        v = (voice or self.spec.default_voice).strip().lower()
        if v not in self.spec.voices:
            raise ValueError(f"unknown voice for indic_bn: {voice}")
        wav = self._tts.synthesize(text, voice=v, speed=float(speed))
        return Synthesized(to_pcm16(wav), int(self._tts.sample_rate), self.spec.id, v)


class PiperEngine(BaseEngine):
    """Piper ONNX voice (MIT runtime). Used for Bengali fallback and English fallback."""

    def __init__(self, spec: EngineSpec, settings: Settings):
        super().__init__(spec, settings)
        self.model_path = settings.models_dir / spec.location
        self._voice = None

    def available(self) -> bool:
        return self.model_path.is_file() and self.model_path.with_suffix(".onnx.json").is_file()

    def load(self) -> None:
        if self._loaded:
            return
        if not self.available():
            raise EngineUnavailable(f"model files not found in {self.model_path}")
        try:
            from piper import PiperVoice  # type: ignore

            self._voice = PiperVoice.load(str(self.model_path))
        except Exception as exc:
            raise EngineUnavailable(f"{self.spec.id} load failed: {exc}") from exc
        self._loaded = True

    def synthesize(self, text: str, voice: str, speed: float) -> Synthesized:
        if not self._loaded:
            self.load()
        from piper import SynthesisConfig  # type: ignore

        speaker = None
        v = (voice or "default").strip().lower()
        if v not in ("", "default"):
            if v.isdigit():
                speaker = int(v)
            else:
                raise ValueError(f"unknown voice for {self.spec.id}: {voice}")
        speed = max(0.5, min(2.0, float(speed)))
        cfg = SynthesisConfig(speaker_id=speaker, length_scale=1.0 / speed)
        chunks = list(self._voice.synthesize(text, syn_config=cfg))
        pcm = b"".join(c.audio_int16_bytes for c in chunks)
        sr = int(self._voice.config.sample_rate)
        return Synthesized(pcm, sr, self.spec.id, v or "default")


class KokoroEngine(BaseEngine):
    """Kokoro-82M v1.0 ONNX (Apache-2.0). English only."""

    def __init__(self, spec: EngineSpec, settings: Settings):
        super().__init__(spec, settings)
        self.folder = settings.models_dir / spec.location
        self._kokoro = None

    def available(self) -> bool:
        return (self.folder / "kokoro-v1.0.onnx").is_file() and (self.folder / "voices-v1.0.bin").is_file()

    def load(self) -> None:
        if self._loaded:
            return
        if not self.available():
            raise EngineUnavailable(f"model files not found in {self.folder}")
        try:
            from kokoro_onnx import Kokoro  # type: ignore

            self._kokoro = Kokoro(
                str(self.folder / "kokoro-v1.0.onnx"),
                str(self.folder / "voices-v1.0.bin"),
            )
        except Exception as exc:
            raise EngineUnavailable(f"kokoro_en load failed: {exc}") from exc
        self._loaded = True

    def synthesize(self, text: str, voice: str, speed: float) -> Synthesized:
        if not self._loaded:
            self.load()
        v = (voice or self.spec.default_voice).strip()
        if v not in self._kokoro.get_voices():
            raise ValueError(f"unknown voice for kokoro_en: {voice}")
        samples, sr = self._kokoro.create(text, voice=v, speed=float(speed), lang="en-us")
        return Synthesized(to_pcm16(samples), int(sr), self.spec.id, v)


def _make_engine(spec: EngineSpec, settings: Settings) -> BaseEngine:
    if spec.kind == "indic_tiny":
        return IndicTinyEngine(spec, settings)
    if spec.kind == "piper":
        return PiperEngine(spec, settings)
    if spec.kind == "kokoro":
        return KokoroEngine(spec, settings)
    raise EngineUnavailable(f"unknown engine kind {spec.kind}")


@dataclass
class SynthesisResult:
    pcm: bytes
    sample_rate: int
    engine_id: str
    voice: str
    language: str
    elapsed_s: float
    fallbacks: list[str] = field(default_factory=list)


class EngineManager:
    """Lazy engine cache, concurrency limit, timeout and ordered fallback."""

    def __init__(self, settings: Settings):
        self.settings = settings
        self._engines: dict[str, BaseEngine] = {
            eid: _make_engine(spec, settings) for eid, spec in ENGINE_SPECS.items()
        }
        self._load_lock = threading.Lock()
        self._sem = asyncio.Semaphore(settings.max_concurrency)
        self.last_errors: list[str] = []

    def available(self, engine_id: str) -> bool:
        eng = self._engines.get(engine_id)
        return bool(eng and eng.available())

    def loaded(self, engine_id: str) -> bool:
        eng = self._engines.get(engine_id)
        return bool(eng and eng._loaded)

    def status(self) -> list[dict]:
        out = []
        for eid, eng in self._engines.items():
            s = eng.spec
            out.append(
                {
                    "id": eid,
                    "title": s.title,
                    "languages": list(s.languages),
                    "voices": list(s.voices),
                    "default_voice": s.default_voice,
                    "sample_rate": s.sample_rate,
                    "model_license": s.model_license,
                    "commercial_use": s.commercial_use,
                    "source": s.source,
                    "footprint_mb": s.footprint_mb,
                    "needs_gpu": s.needs_gpu,
                    "available": eng.available(),
                    "loaded": eng._loaded,
                }
            )
        return out

    def _ensure_loaded(self, engine_id: str) -> BaseEngine:
        eng = self._engines[engine_id]
        if not eng.available():
            raise EngineUnavailable(f"model files not found for {engine_id}")
        with self._load_lock:
            if not eng._loaded:
                eng.load()
        return eng

    def warm(self, engine_ids: list[str]) -> None:
        for eid in engine_ids:
            if eid in self._engines and self._engines[eid].available():
                self._ensure_loaded(eid)

    def _candidates(self, language: str, preferred_engine: str) -> list[str]:
        order: list[str] = []
        if preferred_engine and preferred_engine in self._engines:
            order.append(preferred_engine)
        for eid in LANGUAGE_ROUTES.get(language, ()):
            if eid not in order:
                order.append(eid)
        return [e for e in order if language in self._engines[e].spec.languages]

    async def synthesize(
        self,
        text: str,
        language: str,
        voice: str = "",
        preferred_engine: str = "",
        speed: float = 1.0,
        timeout_s: float | None = None,
    ) -> SynthesisResult:
        timeout = self.settings.tts_timeout_s if timeout_s is None else timeout_s
        candidates = self._candidates(language, preferred_engine)
        if not candidates:
            raise SynthesisError(f"no engine registered for language {language}", "unsupported_language")
        errors: list[str] = []
        tried: list[str] = []
        t0 = time.monotonic()
        for eid in candidates:
            eng = self._engines[eid]
            if not eng.available():
                errors.append(f"{eid}: model_not_installed")
                continue
            # Voice names are engine-specific: a profile voice for the preferred
            # engine must not be passed to a fallback engine that rejects it.
            eng_voice = voice if (not voice or voice in eng.spec.voices or voice == "default" or voice.isdigit()) else ""
            try:
                async with self._sem:
                    result = await asyncio.wait_for(
                        asyncio.to_thread(self._run_engine, eng, text, eng_voice, speed),
                        timeout=timeout,
                    )
                if not result.pcm or len(result.pcm) % 2 or result.sample_rate <= 0:
                    raise ValueError("engine returned empty/invalid audio")
                self.last_errors = errors
                result.language = language
                result.elapsed_s = round(time.monotonic() - t0, 4)
                result.fallbacks = tried
                return result
            except asyncio.TimeoutError:
                errors.append(f"{eid}: timeout after {timeout:g}s")
                tried.append(eid)
            except EngineUnavailable as exc:
                errors.append(f"{eid}: {exc}")
                tried.append(eid)
            except ValueError as exc:
                errors.append(f"{eid}: {exc}")
                tried.append(eid)
            except Exception as exc:
                errors.append(f"{eid}: {type(exc).__name__}: {exc}")
                tried.append(eid)
        self.last_errors = errors
        code = "engine_timeout" if errors and all("timeout" in e for e in errors) else "engine_unavailable"
        raise SynthesisError("; ".join(errors) or "no engine available", code)

    def _run_engine(self, eng: BaseEngine, text: str, voice: str, speed: float) -> Synthesized:
        if not eng._loaded:
            with self._load_lock:
                if not eng._loaded:
                    eng.load()
        return eng.synthesize(text, voice, speed)
