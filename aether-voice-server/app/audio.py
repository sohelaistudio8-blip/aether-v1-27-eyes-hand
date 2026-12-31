"""Audio helpers: PCM16 WAV encoding and sentence splitting for streaming."""
from __future__ import annotations

import re
import struct
import numpy as np

_SENT_SPLIT = re.compile(r"(?<=[।!?।.!?])\s+")


def to_pcm16(samples: np.ndarray) -> bytes:
    """float waveform [-1, 1] -> signed 16-bit little-endian mono bytes."""
    clipped = np.clip(np.asarray(samples, dtype=np.float32), -1.0, 1.0)
    return (clipped * 32767.0).astype("<i2").tobytes()


def wav_header(sample_rate: int, data_bytes: int) -> bytes:
    """44-byte RIFF/WAVE header for mono PCM16."""
    channels = 1
    bits = 16
    byte_rate = sample_rate * channels * bits // 8
    block_align = channels * bits // 8
    return struct.pack(
        "<4sI4s4sIHHIIHH4sI",
        b"RIFF",
        36 + data_bytes,
        b"WAVE",
        b"fmt ",
        16,
        1,
        channels,
        sample_rate,
        byte_rate,
        block_align,
        bits,
        b"data",
        data_bytes,
    )


def wrap_wav(sample_rate: int, pcm: bytes) -> bytes:
    return wav_header(sample_rate, len(pcm)) + pcm


def split_sentences(text: str) -> list[str]:
    """Sentence-level split for low-latency streaming. Keeps the punctuation."""
    parts = [p.strip() for p in _SENT_SPLIT.split(text.strip()) if p.strip()]
    return parts or ([text.strip()] if text.strip() else [])
