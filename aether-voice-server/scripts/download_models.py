#!/usr/bin/env python3
"""Download the open-weight voice models into AETHER_MODELS_DIR (default ./models).

Models and licences (checked 2026-12-29):
  indic_tiny_bengali   Indic Tiny TTS Bengali (ONNX)  CC-BY-4.0 weights / MIT code  ~96 MB
  piper/bn_BD-...      Piper bn_BD-google-medium      repo MIT / data CC-BY-SA+CMU  ~77 MB
  piper/en_US-amy-...  Piper en_US-amy-medium         repo MIT / MODEL_CARD terms   ~63 MB
  kokoro/              Kokoro-82M v1.0 ONNX           Apache-2.0                    ~353 MB

No paid API, no account and no card are needed. Run:
    python scripts/download_models.py                # Bengali + Piper English
    python scripts/download_models.py --with-kokoro  # also Kokoro English
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def fetch(url: str, dest: Path, min_bytes: int = 1024) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    if dest.is_file() and dest.stat().st_size >= min_bytes:
        print(f"  exists {dest.name} ({dest.stat().st_size} bytes)")
        return
    tmp = dest.with_suffix(dest.suffix + ".part")
    print(f"  get {url}")
    urllib.request.urlretrieve(url, tmp)
    if tmp.stat().st_size < min_bytes:
        tmp.unlink(missing_ok=True)
        raise RuntimeError(f"download too small: {url}")
    tmp.replace(dest)


def download_indic(models_dir: Path) -> None:
    from huggingface_hub import snapshot_download

    dest = models_dir / "indic_tiny_bengali"
    print("[1/4] Indic Tiny TTS Bengali (CC-BY-4.0)")
    snapshot_download(
        "sulabhkatiyar/indic-tiny-tts-bengali",
        local_dir=str(dest),
        allow_patterns=["indic_tiny_tts/*", "onnx/*", "config.json", "MANIFEST.json",
                        "pyproject.toml", "README.md", "LICENSE.md"],
    )


def download_piper(models_dir: Path) -> None:
    print("[2/4] Piper voices (MIT runtime / see MODEL_CARD for data terms)")
    base = "https://huggingface.co/rhasspy/piper-voices/resolve/main"
    files = {
        "bn/bn_BD/google/medium/bn_BD-google-medium.onnx": "piper/bn_BD-google-medium.onnx",
        "bn/bn_BD/google/medium/bn_BD-google-medium.onnx.json": "piper/bn_BD-google-medium.onnx.json",
        "bn/bn_BD/google/medium/MODEL_CARD": "piper/bn_BD-google-medium.MODEL_CARD",
        "en/en_US/amy/medium/en_US-amy-medium.onnx": "piper/en_US-amy-medium.onnx",
        "en/en_US/amy/medium/en_US-amy-medium.onnx.json": "piper/en_US-amy-medium.onnx.json",
        "en/en_US/amy/medium/MODEL_CARD": "piper/en_US-amy-medium.MODEL_CARD",
    }
    for src, rel in files.items():
        fetch(f"{base}/{src}", models_dir / rel, min_bytes=100)


def download_kokoro(models_dir: Path) -> None:
    print("[3/4] Kokoro-82M v1.0 ONNX (Apache-2.0)")
    base = "https://github.com/thewh1teagle/kokoro-onnx/releases/download/model-files-v1.0"
    fetch(f"{base}/kokoro-v1.0.onnx", models_dir / "kokoro" / "kokoro-v1.0.onnx", min_bytes=1_000_000)
    fetch(f"{base}/voices-v1.0.bin", models_dir / "kokoro" / "voices-v1.0.bin", min_bytes=100_000)


def write_manifest(models_dir: Path) -> None:
    manifest = {
        "note": "Open-weight models downloaded from Hugging Face / GitHub. Licences are recorded per engine in app/models_registry.py.",
        "generated_by": "scripts/download_models.py",
        "sources": {
            "indic_tiny_bengali": "https://huggingface.co/sulabhkatiyar/indic-tiny-tts-bengali (CC-BY-4.0 weights, MIT code)",
            "piper": "https://huggingface.co/rhasspy/piper-voices (MIT repo; data terms in MODEL_CARD)",
            "kokoro": "https://huggingface.co/hexgrad/Kokoro-82M (Apache-2.0); ONNX export thewh1teagle/kokoro-onnx",
        },
    }
    (models_dir / "MODELS.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--models-dir", default=os.environ.get("AETHER_MODELS_DIR", str(ROOT / "models")))
    ap.add_argument("--with-kokoro", action="store_true", help="also download Kokoro English (~353 MB)")
    ap.add_argument("--no-piper", action="store_true")
    args = ap.parse_args()
    models_dir = Path(args.models_dir).resolve()
    models_dir.mkdir(parents=True, exist_ok=True)
    print(f"models dir: {models_dir}")
    download_indic(models_dir)
    if not args.no_piper:
        download_piper(models_dir)
    if args.with_kokoro:
        download_kokoro(models_dir)
    else:
        print("[3/4] Kokoro skipped (use --with-kokoro to download English quality voice)")
    write_manifest(models_dir)
    print("[4/4] done")
    return 0


if __name__ == "__main__":
    sys.exit(main())
