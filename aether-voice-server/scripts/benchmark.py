#!/usr/bin/env python3
"""Real benchmark against the running AETHER Voice Server (uvicorn subprocess).

Measures time-to-first-audio (TTFA), total time, WAV size, audio length, real-time
factor, cache hit latency, streaming first-chunk latency, concurrency and server
peak memory / CPU. Saves real WAV samples in samples/ and results in
samples/benchmark.json.
"""
from __future__ import annotations

import io
import json
import os
import signal
import socket
import subprocess
import sys
import tempfile
import time
import wave
from pathlib import Path

import httpx

ROOT = Path(__file__).resolve().parent.parent
MODELS = Path(os.environ.get("AETHER_TEST_MODELS_DIR", "/tmp/vmodels"))
OUT = ROOT / "samples"
TOKEN = "benchmark-token-0123456789abcdef"
BN = "আমি এথার, তোমার ব্যক্তিগত সহকারী। আজ তোমাকে কীভাবে সাহায্য করতে পারি?"
BN_MALE = "নমস্কার! আজকের আবহাওয়া খুব সুন্দর।"
EN = "Hello, I am Aether, your personal assistant. How can I help you today?"


def free_port() -> int:
    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    p = s.getsockname()[1]
    s.close()
    return p


def wav_meta(data: bytes) -> dict:
    with wave.open(io.BytesIO(data), "rb") as w:
        sr, frames = w.getframerate(), w.getnframes()
        return {"sample_rate": sr, "audio_s": round(frames / sr, 3), "pcm_bytes": frames * 2}


def proc_stats(pid: int) -> dict:
    status = Path(f"/proc/{pid}/status").read_text()
    rss_kb = 0
    vmhwm_kb = 0
    for line in status.splitlines():
        if line.startswith("VmRSS:"):
            rss_kb = int(line.split()[1])
        if line.startswith("VmHWM:"):
            vmhwm_kb = int(line.split()[1])
    stat = Path(f"/proc/{pid}/stat").read_text().split()
    cpu_ticks = int(stat[13]) + int(stat[14])
    return {"rss_mb": round(rss_kb / 1024, 1), "peak_rss_mb": round(vmhwm_kb / 1024, 1), "cpu_ticks": cpu_ticks}


def main() -> int:
    if not (MODELS / "indic_tiny_bengali" / "config.json").is_file():
        print("models not found; run scripts/download_models.py first", file=sys.stderr)
        return 1
    OUT.mkdir(exist_ok=True)
    port = free_port()
    tmp = tempfile.mkdtemp(prefix="aether-bench-")
    env = os.environ.copy()
    env.update(
        {
            "AETHER_VOICE_TOKEN": TOKEN,
            "AETHER_MODELS_DIR": str(MODELS),
            "AETHER_DATA_DIR": tmp,
            "AETHER_PRELOAD_ENGINES": "indic_bn",
            "AETHER_RATE_LIMIT_PER_MIN": "10000",
            "AETHER_MAX_CONCURRENCY": "2",
        }
    )
    t_boot = time.monotonic()
    proc = subprocess.Popen(
        [sys.executable, "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1", "--port", str(port),
         "--log-level", "warning", "--workers", "1"],
        cwd=str(ROOT), env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    base = f"http://127.0.0.1:{port}"
    try:
        deadline = time.time() + 40
        while time.time() < deadline:
            try:
                if httpx.get(base + "/health", timeout=1).status_code == 200:
                    break
            except Exception:
                pass
            time.sleep(0.1)
        boot_s = round(time.monotonic() - t_boot, 2)
        H = {"Authorization": f"Bearer {TOKEN}"}
        results: dict = {
            "date": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
            "host": {"cpu_count": os.cpu_count(), "gpu": None, "ram_mb_total": round(
                int(Path("/proc/meminfo").read_text().split("MemTotal:")[1].split()[0]) / 1024)},
            "server": {"start_to_health_s": boot_s},
            "models": {},
            "calls": [],
        }
        # model footprint on disk
        for eid, rel in [("indic_bn", "indic_tiny_bengali"), ("piper_bn", "piper/bn_BD-google-medium.onnx"),
                         ("kokoro_en", "kokoro"), ("piper_en", "piper/en_US-amy-medium.onnx")]:
            p = MODELS / rel
            if p.is_dir():
                size = sum(f.stat().st_size for f in p.rglob("*") if f.is_file())
            elif p.is_file():
                size = p.stat().st_size + (p.with_suffix(".onnx.json").stat().st_size if p.with_suffix(".onnx.json").is_file() else 0)
            else:
                size = 0
            results["models"][eid] = {"disk_mb": round(size / 1048576, 1), "present": size > 0}

        with httpx.Client(base_url=base, timeout=120.0) as c:
            def tts(name: str, payload: dict, file: str | None = None) -> dict:
                s0 = proc_stats(proc.pid)
                t0 = time.monotonic()
                r = c.post("/v1/tts", headers=H, json=payload)
                http_ms = round((time.monotonic() - t0) * 1000)
                assert r.status_code == 200, (name, r.status_code, r.text[:300])
                s1 = proc_stats(proc.pid)
                meta = wav_meta(r.content)
                if file:
                    (OUT / file).write_bytes(r.content)
                rec = {
                    "name": name, "engine": r.headers["x-aether-engine"], "voice": r.headers["x-aether-voice"],
                    "language": r.headers["x-aether-language"], "cache": r.headers["x-aether-cache"],
                    "ttfa_ms": int(r.headers.get("x-aether-ttfa-ms", 0)) or None,
                    "http_total_ms": http_ms, "wav_bytes": len(r.content), **meta,
                    "rtf_from_ttfa": round(meta["audio_s"] / (max(1, int(r.headers.get("x-aether-ttfa-ms", 0))) / 1000), 2)
                    if r.headers.get("x-aether-ttfa-ms") else None,
                    "server_cpu_s": round((s1["cpu_ticks"] - s0["cpu_ticks"]) / os.sysconf("SC_CLK_TCK"), 3),
                    "rss_mb": s1["rss_mb"], "peak_rss_mb": s1["peak_rss_mb"],
                }
                results["calls"].append(rec)
                print(json.dumps(rec, ensure_ascii=False))
                return rec

            # Bengali (preloaded engine)
            tts("bn_indic_female", {"text": BN, "profile": "companion_female"}, "bn_indic_female.wav")
            tts("bn_indic_female_cache_hit", {"text": BN, "profile": "companion_female"})
            tts("bn_indic_male", {"text": BN_MALE, "profile": "aether_bengali_male", "language": "bn"}, "bn_indic_male.wav")
            tts("bn_piper_fallback", {"text": BN, "profile": "piper_bengali", "language": "bn"}, "bn_piper_female.wav")
            # English (Kokoro loads lazily on the first call)
            tts("en_kokoro_cold_load", {"text": EN, "profile": "companion_female"}, "en_kokoro_female.wav")
            tts("en_kokoro_warm", {"text": "This is the second English call after the model is loaded.", "profile": "companion_female"})
            tts("en_kokoro_cache_hit", {"text": EN, "profile": "companion_female"})
            tts("en_piper_fallback", {"text": EN, "profile": "piper_english", "language": "en"}, "en_piper_female.wav")

            # streaming: time to first chunk
            text2 = "আমি এথার। আজ তোমাকে কীভাবে সাহায্য করতে পারি?"
            t0 = time.monotonic()
            with c.stream("POST", "/v1/tts/stream", headers=H,
                          json={"text": text2, "profile": "companion_female"}) as r:
                first_ms = None
                data = bytearray()
                for chunk in r.iter_bytes():
                    if chunk and first_ms is None:
                        first_ms = round((time.monotonic() - t0) * 1000)
                    data.extend(chunk)
                total_ms = round((time.monotonic() - t0) * 1000)
            stream_rec = {
                "name": "bn_stream_2_sentences", "engine": r.headers.get("x-aether-engine"),
                "sentences": r.headers.get("x-aether-sentences"), "first_chunk_ms": first_ms,
                "total_ms": total_ms, "pcm_bytes": len(data), "sample_rate": int(r.headers["x-aether-sample-rate"]),
                "audio_s": round(len(data) / 2 / int(r.headers["x-aether-sample-rate"]), 3),
            }
            results["calls"].append(stream_rec)
            print(json.dumps(stream_rec, ensure_ascii=False))

            # concurrency: 4 mixed requests at the same time
            import concurrent.futures

            jobs = [
                {"text": "আমি এথার, শুভ সকাল।"},
                {"text": "Good morning from Aether."},
                {"text": "আজকের আবহাওয়া খুব সুন্দর।"},
                {"text": "This is a concurrency test."},
            ]
            def one(p):
                t0 = time.monotonic()
                r = c.post("/v1/tts", headers=H, json=p)
                return {"engine": r.headers.get("x-aether-engine"), "status": r.status_code,
                        "audio_s": wav_meta(r.content)["audio_s"] if r.status_code == 200 else 0,
                        "total_ms": round((time.monotonic() - t0) * 1000)}
            with concurrent.futures.ThreadPoolExecutor(max_workers=4) as ex:
                conc = list(ex.map(one, jobs))
            results["concurrency_4"] = conc
            print("concurrency:", json.dumps(conc, ensure_ascii=False))

            results["server"].update(proc_stats(proc.pid))
            st = c.get("/v1/service/status", headers=H).json()
            results["cache"] = st["cache"]
            results["queue"] = st["queue"]["counts"]
        (OUT / "benchmark.json").write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
        print("saved", OUT / "benchmark.json")
        return 0
    finally:
        proc.send_signal(signal.SIGTERM)
        try:
            proc.wait(timeout=15)
        except subprocess.TimeoutExpired:
            proc.kill()
        # remove temporary data dir
        import shutil

        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
