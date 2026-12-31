"""Runtime settings for the AETHER Voice Server. All values come from env vars.

No secret is ever logged or returned. The token comes from AETHER_VOICE_TOKEN.
"""
from __future__ import annotations

import os
from dataclasses import dataclass, field
from pathlib import Path


def _env_int(name: str, default: int, lo: int = 0) -> int:
    try:
        return max(lo, int(os.environ.get(name, str(default))))
    except ValueError:
        return default


def _env_float(name: str, default: float, lo: float = 0.0) -> float:
    try:
        return max(lo, float(os.environ.get(name, str(default))))
    except ValueError:
        return default


@dataclass
class Settings:
    token: str = field(default_factory=lambda: os.environ.get("AETHER_VOICE_TOKEN", "").strip())
    allow_insecure: bool = field(default_factory=lambda: os.environ.get("AETHER_ALLOW_INSECURE", "0") == "1")
    models_dir: Path = field(default_factory=lambda: Path(os.environ.get("AETHER_MODELS_DIR", "models")))
    data_dir: Path = field(default_factory=lambda: Path(os.environ.get("AETHER_DATA_DIR", "data")))
    rate_limit_per_min: int = field(default_factory=lambda: _env_int("AETHER_RATE_LIMIT_PER_MIN", 60))
    max_concurrency: int = field(default_factory=lambda: _env_int("AETHER_MAX_CONCURRENCY", 1, 1))
    tts_timeout_s: float = field(default_factory=lambda: _env_float("AETHER_TTS_TIMEOUT_S", 30.0, 0.01))
    job_timeout_s: float = field(default_factory=lambda: _env_float("AETHER_JOB_TIMEOUT_S", 120.0, 0.01))
    cache_max_mb: int = field(default_factory=lambda: _env_int("AETHER_CACHE_MAX_MB", 200))
    max_text_chars: int = field(default_factory=lambda: _env_int("AETHER_MAX_TEXT_CHARS", 2000, 1))
    max_file_bytes: int = field(default_factory=lambda: _env_int("AETHER_MAX_FILE_BYTES", 5 * 1024 * 1024, 1))
    preload_engines: tuple[str, ...] = field(
        default_factory=lambda: tuple(
            x.strip() for x in os.environ.get("AETHER_PRELOAD_ENGINES", "indic_bn").split(",") if x.strip()
        )
    )
    thread_count: int = field(default_factory=lambda: _env_int("AETHER_THREADS", 2, 1))

    def __post_init__(self) -> None:
        self.models_dir = Path(self.models_dir)
        self.data_dir = Path(self.data_dir)

    def validate(self) -> None:
        if not self.token and not self.allow_insecure:
            raise RuntimeError(
                "AETHER_VOICE_TOKEN is not set. Set a strong token in the server environment. "
                "Do not run this server on a public network without a token."
            )
        if self.token and len(self.token) < 8 and not self.allow_insecure:
            raise RuntimeError("AETHER_VOICE_TOKEN is too short (use at least 8 characters).")
