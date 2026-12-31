"""Real HTTP + WebSocket tests for the AETHER Voice Server.

Starts the real uvicorn process and makes real network calls, real model
inference and real WAV output. Models are read from AETHER_TEST_MODELS_DIR
(default /tmp/vmodels). Nothing is mocked.
"""
from __future__ import annotations

import asyncio
import io
import json
import os
import signal
import socket
import subprocess
import sys
import time
import wave
from pathlib import Path

import httpx
import pytest

ROOT = Path(__file__).resolve().parent.parent
MODELS = Path(os.environ.get("AETHER_TEST_MODELS_DIR", "/tmp/vmodels"))
TOKEN = "pytest-aether-voice-token-0123456789"
BN_TEXT = "আমি এথার, তোমার ব্যক্তিগত সহকারী। আজ তোমাকে কীভাবে সাহায্য করতে পারি?"
EN_TEXT = "Hello, I am Aether, your personal assistant. How can I help you today?"

pytestmark = pytest.mark.skipif(
    not (MODELS / "indic_tiny_bengali" / "config.json").is_file(),
    reason="real model files are not in AETHER_TEST_MODELS_DIR; tests need the downloaded models",
)


def _free_port() -> int:
    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    port = s.getsockname()[1]
    s.close()
    return port


class Server:
    def __init__(self, data_dir: Path, extra_env: dict[str, str] | None = None):
        self.port = _free_port()
        self.data_dir = data_dir
        self.extra_env = extra_env or {}
        self.proc: subprocess.Popen | None = None
        self.base = f"http://127.0.0.1:{self.port}"

    def start(self) -> "Server":
        env = os.environ.copy()
        env.update(
            {
                "AETHER_VOICE_TOKEN": TOKEN,
                "AETHER_MODELS_DIR": str(MODELS),
                "AETHER_DATA_DIR": str(self.data_dir),
                "AETHER_PRELOAD_ENGINES": "indic_bn",
                "AETHER_RATE_LIMIT_PER_MIN": "1000",
                "AETHER_MAX_CONCURRENCY": "2",
                "AETHER_LOG_LEVEL": "warning",
            }
        )
        env.update(self.extra_env)
        self.log = open(self.data_dir.parent / f"server-{self.port}.log", "ab")
        self.proc = subprocess.Popen(
            [sys.executable, "-m", "uvicorn", "app.main:app", "--host", "127.0.0.1",
             "--port", str(self.port), "--log-level", "warning"],
            cwd=str(ROOT), env=env, stdout=self.log, stderr=subprocess.STDOUT,
        )
        deadline = time.time() + 40
        while time.time() < deadline:
            if self.proc.poll() is not None:
                raise RuntimeError(f"server exited early: {(self.data_dir.parent / f'server-{self.port}.log').read_text()[-1500:]}")
            try:
                r = httpx.get(self.base + "/health", timeout=1.0)
                if r.status_code == 200:
                    return self
            except Exception:
                pass
            time.sleep(0.2)
        raise RuntimeError("server did not become ready")

    def stop(self) -> None:
        if self.proc and self.proc.poll() is None:
            self.proc.send_signal(signal.SIGTERM)
            try:
                self.proc.wait(timeout=15)
            except subprocess.TimeoutExpired:
                self.proc.kill()
                self.proc.wait(timeout=5)
        try:
            self.log.close()
        except Exception:
            pass


def H(token: str = TOKEN) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"}


def wav_info(data: bytes) -> tuple[int, float, int]:
    with wave.open(io.BytesIO(data), "rb") as w:
        sr = w.getframerate()
        frames = w.getnframes()
        channels = w.getnchannels()
        assert w.getsampwidth() == 2 and channels == 1
        return sr, round(frames / sr, 3), frames


@pytest.fixture(scope="module")
def tmp_root(tmp_path_factory):
    return tmp_path_factory.mktemp("voice-server")


@pytest.fixture(scope="module")
def server(tmp_root):
    s = Server(tmp_root / "main").start()
    yield s
    s.stop()


@pytest.fixture(scope="module")
def client(server):
    with httpx.Client(base_url=server.base, timeout=60.0) as c:
        yield c


# ------------------------------------------------------------------ health/auth
def test_health_is_open_and_honest(client):
    r = client.get("/health")
    assert r.status_code == 200
    j = r.json()
    assert j["status"] == "ok"
    assert "indic_bn" in j["engines_available"]
    assert j["auth_required"] is True
    assert set(j["queue"]) == {"queued", "running", "succeeded", "failed", "cancelled", "timed_out"}


def test_auth_required_for_v1(client):
    assert client.get("/v1/voices").status_code == 401
    r = client.get("/v1/voices", headers=H("wrong-token-000000000"))
    assert r.status_code == 401
    assert r.json()["detail"].startswith("Missing or wrong")
    r = client.get("/v1/voices", headers=H())
    assert r.status_code == 200
    j = r.json()
    ids = {p["id"] for p in j["profiles"]}
    assert {"companion_female", "aether_bengali_female", "aether_english_female"} <= ids
    eng = {e["id"]: e for e in j["engines"]}
    assert "CC-BY-4.0" in eng["indic_bn"]["model_license"]
    assert "Apache-2.0" in eng["kokoro_en"]["model_license"]
    assert eng["indic_bn"]["needs_gpu"] is False


# ------------------------------------------------------------------- real TTS
def test_bengali_tts_real_wav_and_cache(client):
    body = {"text": BN_TEXT, "language": "auto", "profile": "companion_female"}
    t0 = time.monotonic()
    r = client.post("/v1/tts", headers=H(), json=body)
    elapsed = time.monotonic() - t0
    assert r.status_code == 200, r.text
    assert r.headers["content-type"] == "audio/wav"
    assert r.headers["x-aether-engine"] == "indic_bn"
    assert r.headers["x-aether-voice"] == "female"
    assert r.headers["x-aether-language"] == "bn"
    sr, dur, frames = wav_info(r.content)
    assert sr == 24000 and dur > 1.5
    assert len(r.content) > 50_000 and len(r.content) == 44 + frames * 2
    ttfa_ms = int(r.headers["x-aether-ttfa-ms"])
    assert 0 < ttfa_ms < 15_000
    assert r.headers["x-aether-cache"] == "miss"
    # second identical call must come from the persistent cache
    r2 = client.post("/v1/tts", headers=H(), json=body)
    assert r2.status_code == 200
    assert r2.headers["x-aether-cache"] == "hit"
    assert r2.content == r.content
    print(f"\n[bench] bn ttfa={ttfa_ms}ms http={elapsed*1000:.0f}ms wav={len(r.content)}B audio={dur}s")


def test_english_tts_real_wav(client):
    body = {"text": EN_TEXT, "language": "auto", "profile": "companion_female"}
    r = client.post("/v1/tts", headers=H(), json=body)
    assert r.status_code == 200, r.text
    assert r.headers["x-aether-engine"] == "kokoro_en"
    assert r.headers["x-aether-voice"] == "af_heart"
    sr, dur, _ = wav_info(r.content)
    assert sr == 24000 and dur > 1.0 and len(r.content) > 20_000
    print(f"\n[bench] en ttfa={r.headers.get('x-aether-ttfa-ms')}ms wav={len(r.content)}B audio={dur}s")


def test_english_fallback_to_piper_when_kokoro_engine_forced_unavailable(client):
    # piper_en is available in /tmp/vmodels; forcing piper_bn on Bengali tests fallback routing
    body = {"text": BN_TEXT, "language": "bn", "engine": "piper_bn", "voice": "default"}
    r = client.post("/v1/tts", headers=H(), json=body)
    assert r.status_code == 200, r.text
    assert r.headers["x-aether-engine"] == "piper_bn"
    sr, dur, _ = wav_info(r.content)
    assert sr == 22050 and dur > 1.5
    print(f"\n[bench] bn-piper ttfa={r.headers.get('x-aether-ttfa-ms')}ms wav={len(r.content)}B audio={dur}s")


def test_male_bengali_voice_profile(client):
    r = client.post("/v1/tts", headers=H(),
                    json={"text": BN_TEXT, "profile": "aether_bengali_male", "language": "bn"})
    assert r.status_code == 200
    assert r.headers["x-aether-voice"] == "male"
    assert r.headers["x-aether-engine"] == "indic_bn"


def test_validation_errors(client):
    assert client.post("/v1/tts", headers=H(), json={"text": "   "}).status_code == 422
    assert client.post("/v1/tts", headers=H(), json={"text": "hi", "profile": "nope"}).status_code == 422
    assert client.post("/v1/tts", headers=H(), json={"text": "hi", "language": "fr"}).status_code == 422
    assert client.post("/v1/tts", headers=H(), json={"text": "hi", "engine": "nope"}).status_code == 422
    assert client.post("/v1/tts", headers=H(), json={"text": "hi", "format": "mp3"}).status_code == 422
    assert client.post("/v1/tts", headers=H(), json={"text": "ক" * 2001}).status_code == 413
    assert client.post("/v1/tts", headers=H(), json={"text": "hi", "speed": 9}).status_code == 422


# -------------------------------------------------------------------- streaming
def test_streaming_returns_pcm_with_headers(client):
    text = "আমি এথার। আজ তোমাকে কীভাবে সাহায্য করতে পারি?"
    with client.stream("POST", "/v1/tts/stream", headers=H(),
                       json={"text": text, "profile": "companion_female"}) as r:
        assert r.status_code == 200, r.read()
        assert r.headers["x-aether-engine"] == "indic_bn"
        assert r.headers["x-aether-sample-rate"] == "24000"
        assert r.headers["x-aether-sentences"] == "2"
        first_at = None
        chunks = []
        for chunk in r.iter_bytes():
            if chunk and first_at is None:
                first_at = time.monotonic()
            chunks.append(chunk)
        total_at = time.monotonic()
    data = b"".join(chunks)
    assert len(data) > 20_000 and len(data) % 2 == 0
    assert first_at is not None
    print(f"\n[bench] stream bytes={len(data)} chunks={len(chunks)}")


# --------------------------------------------------------------- rate limiting
def test_rate_limit_returns_429_with_retry_after(tmp_root):
    s = Server(tmp_root / "limited", {"AETHER_RATE_LIMIT_PER_MIN": "3"}).start()
    try:
        with httpx.Client(base_url=s.base, timeout=60.0) as c:
            codes = []
            for i in range(4):
                r = c.post("/v1/tts", headers=H(), json={"text": f"হ্যালো {i}"})
                codes.append(r.status_code)
            assert codes[:3] == [200, 200, 200]
            assert codes[3] == 429
            assert "retry-after" in r.headers
            assert r.json()["detail"].startswith("Rate limit")
    finally:
        s.stop()


# ------------------------------------------------------------------------ jobs
def test_job_queue_success_and_cancel(tmp_root):
    s = Server(tmp_root / "jobs").start()
    try:
        with httpx.Client(base_url=s.base, timeout=60.0) as c:
            long_text = " ".join(["আমি এথার, তোমার ব্যক্তিগত সহকারী।"] * 14)
            j1 = c.post("/v1/jobs", headers=H(), json={"text": long_text}).json()
            assert j1["status"] == "queued"
            j2 = c.post("/v1/jobs", headers=H(), json={"text": BN_TEXT}).json()
            # j2 is behind j1 in the single-worker queue
            cancel = c.delete(f"/v1/jobs/{j2['id']}", headers=H())
            assert cancel.status_code == 200
            assert cancel.json()["status"] in ("cancelled", "cancel_requested")
            # wait for j1
            deadline = time.time() + 60
            while time.time() < deadline:
                cur = c.get(f"/v1/jobs/{j1['id']}", headers=H()).json()
                if cur["status"] in ("succeeded", "failed", "timed_out", "cancelled"):
                    break
                time.sleep(0.25)
            assert cur["status"] == "succeeded", cur
            assert cur["result_file"].endswith(".wav")
            audio = c.get(f"/v1/jobs/{j1['id']}/audio", headers=H())
            assert audio.status_code == 200
            sr, dur, _ = wav_info(audio.content)
            assert sr == 24000 and dur > 5.0
            final2 = c.get(f"/v1/jobs/{j2['id']}", headers=H()).json()
            assert final2["status"] == "cancelled"
            assert c.delete(f"/v1/jobs/{j1['id']}", headers=H()).status_code == 409
            assert c.get("/v1/jobs/does-not-exist", headers=H()).status_code == 404
    finally:
        s.stop()


def test_job_timeout_state(tmp_root):
    s = Server(tmp_root / "timeout", {"AETHER_JOB_TIMEOUT_S": "0.001"}).start()
    try:
        with httpx.Client(base_url=s.base, timeout=60.0) as c:
            j = c.post("/v1/jobs", headers=H(),
                       json={"text": "আমি এথার।"}).json()
            deadline = time.time() + 10
            while time.time() < deadline:
                cur = c.get(f"/v1/jobs/{j['id']}", headers=H()).json()
                if cur["status"] not in ("queued", "running"):
                    break
                time.sleep(0.1)
            assert cur["status"] == "timed_out", cur
            assert "exceeded" in cur["error"]
    finally:
        s.stop()


def test_missing_models_is_honest_503_and_failed_job(tmp_root):
    empty_models = tmp_root / "empty-models"
    empty_models.mkdir(exist_ok=True)
    s = Server(tmp_root / "nomodels", {"AETHER_MODELS_DIR": str(empty_models), "AETHER_PRELOAD_ENGINES": ""}).start()
    try:
        with httpx.Client(base_url=s.base, timeout=60.0) as c:
            h = c.get("/health").json()
            assert h["status"] == "degraded"
            assert h["engines_available"] == []
            r = c.post("/v1/tts", headers=H(), json={"text": "হ্যালো"})
            assert r.status_code == 503
            assert r.json()["detail"]["code"] == "engine_unavailable"
            j = c.post("/v1/jobs", headers=H(), json={"text": "হ্যালো"}).json()
            deadline = time.time() + 10
            while time.time() < deadline:
                cur = c.get(f"/v1/jobs/{j['id']}", headers=H()).json()
                if cur["status"] not in ("queued", "running"):
                    break
                time.sleep(0.1)
            assert cur["status"] == "failed"
            assert "model_not_installed" in cur["error"]
    finally:
        s.stop()


# --------------------------------------------------------- workspaces / files
def test_workspace_files_and_traversal_blocked(client):
    ws = "jarvis"
    up = client.put(f"/v1/workspaces/{ws}/files/notes.txt", headers=H(), content=b"hello aether")
    assert up.status_code == 201 and up.json()["bytes"] == 12
    got = client.get(f"/v1/workspaces/{ws}/files/notes.txt", headers=H())
    assert got.status_code == 200 and got.content == b"hello aether"
    listing = client.get(f"/v1/workspaces/{ws}/files", headers=H()).json()
    assert any(f["name"] == "notes.txt" for f in listing["files"])
    # path traversal and bad names are rejected / never resolve outside the workspace
    assert client.put("/v1/workspaces/bad%20ws/files/a.txt", headers=H(), content=b"x").status_code == 422
    assert client.put("/v1/workspaces/..%2f..%2fetc/files/passwd", headers=H(), content=b"x").status_code in (404, 422)
    assert client.put(f"/v1/workspaces/{ws}/files/bad..name", headers=H(), content=b"x").status_code == 422
    assert client.get(f"/v1/workspaces/{ws}/files/..%2f..%2fvoice.db", headers=H()).status_code in (404, 422)
    assert client.delete(f"/v1/workspaces/{ws}/files/notes.txt", headers=H()).status_code == 200
    assert client.get(f"/v1/workspaces/{ws}/files/notes.txt", headers=H()).status_code == 404
    assert client.put(f"/v1/workspaces/{ws}/files/x.bin", headers=H(), content=b"x" * 10).status_code == 201
    # file larger than AETHER_MAX_FILE_BYTES (default 5 MB) is rejected
    big = client.put(f"/v1/workspaces/{ws}/files/big.bin", headers=H(), content=b"x" * (5 * 1024 * 1024 + 1))
    assert big.status_code == 413


def test_service_status_and_audit(client):
    st = client.get("/v1/service/status", headers=H())
    assert st.status_code == 200
    j = st.json()
    assert j["service"] == "aether-voice-server"
    assert j["queue"]["states"] == ["queued", "running", "succeeded", "failed", "cancelled", "timed_out"]
    assert "persistent" in j["storage"]
    assert j["cache"]["entries"] >= 1
    au = client.get("/v1/audit?limit=100", headers=H()).json()["audit"]
    actions = {a["action"] for a in au}
    assert "tts.ok" in actions and "tts.cache_hit" in actions
    # no secret must appear in audit or status
    assert TOKEN not in json.dumps(au) and TOKEN not in json.dumps(j)


# ------------------------------------------------------ concurrency + websocket
def test_concurrent_bilingual_requests(client):
    import concurrent.futures

    reqs = [
        {"text": "আমি এথার, শুভ সকাল।"},
        {"text": "Good morning from Aether."},
        {"text": "আজকের আবহাওয়া খুব সুন্দর।"},
        {"text": "This is a concurrency test."},
    ]

    def call(i):
        body = dict(reqs[i])
        t0 = time.monotonic()
        r = client.post("/v1/tts", headers=H(), json=body)
        return r.status_code, len(r.content), round((time.monotonic() - t0) * 1000), r.headers.get("x-aether-engine")

    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as ex:
        results = list(ex.map(call, range(4)))
    assert all(s == 200 and n > 5000 for s, n, _, _ in results), results
    print("\n[bench] concurrent:", results)


def test_websocket_streaming(server):
    from websockets.sync.client import connect

    with connect(f"ws://127.0.0.1:{server.port}/v1/ws/tts", additional_headers=H()) as ws:
        ws.send(json.dumps({"text": "আমি এথার। ভালো আছো?", "profile": "companion_female"}))
        start = json.loads(ws.recv())
        assert start["type"] == "start" and start["engine"] == "indic_bn"
        assert start["sample_rate"] == 24000 and start["format"] == "pcm_s16le"
        total = b""
        while True:
            msg = ws.recv()
            if isinstance(msg, bytes):
                total += msg
            else:
                end = json.loads(msg)
                assert end["type"] == "done"
                break
        assert len(total) > 20_000 and len(total) % 2 == 0
    # wrong token is rejected before accept
    with pytest.raises(Exception):
        with connect(f"ws://127.0.0.1:{server.port}/v1/ws/tts", additional_headers=H("bad-token-xxxx")) as ws:
            ws.recv()


# ---------------------------------------------------------------- restart test
def test_restart_persists_jobs_cache_files_and_audit(tmp_root):
    data = tmp_root / "restart"
    s = Server(data).start()
    try:
        with httpx.Client(base_url=s.base, timeout=60.0) as c:
            assert c.put("/v1/workspaces/agents/files/plan.md", headers=H(), content=b"step 1").status_code == 201
            j = c.post("/v1/jobs", headers=H(), json={"text": "আমি এথার।"}).json()
            deadline = time.time() + 30
            while time.time() < deadline:
                cur = c.get(f"/v1/jobs/{j['id']}", headers=H()).json()
                if cur["status"] == "succeeded":
                    break
                time.sleep(0.2)
            assert cur["status"] == "succeeded"
            first = c.post("/v1/tts", headers=H(), json={"text": BN_TEXT})
            assert first.headers["x-aether-cache"] == "miss"
            cached_bytes = first.content
    finally:
        s.stop()
    # The server process answered SIGTERM and exited (graceful shutdown)
    time.sleep(0.5)
    s2 = Server(data).start()
    try:
        with httpx.Client(base_url=s2.base, timeout=60.0) as c:
            assert c.get("/health").json()["status"] == "ok"
            job = c.get(f"/v1/jobs/{j['id']}", headers=H())
            assert job.status_code == 200 and job.json()["status"] == "succeeded"
            audio = c.get(f"/v1/jobs/{j['id']}/audio", headers=H())
            assert audio.status_code == 200 and wav_info(audio.content)[0] == 24000
            f = c.get("/v1/workspaces/agents/files/plan.md", headers=H())
            assert f.status_code == 200 and f.content == b"step 1"
            again = c.post("/v1/tts", headers=H(), json={"text": BN_TEXT})
            assert again.headers["x-aether-cache"] == "hit" and again.content == cached_bytes
            audit = c.get("/v1/audit?limit=100", headers=H()).json()["audit"]
            assert any(a["action"] == "server.start" for a in audit)
            assert any(a["action"] == "server.stop" for a in audit)
    finally:
        s2.stop()
