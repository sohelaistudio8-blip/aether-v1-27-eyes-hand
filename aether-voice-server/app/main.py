"""AETHER Voice Server: self-hosted TTS + shared service API for the app,
the Virtual Computer (OMNIDESK) and agents.

Run: uvicorn app.main:app --host 0.0.0.0 --port 8000
All /v1 endpoints need `Authorization: Bearer <AETHER_VOICE_TOKEN>`.
"""
from __future__ import annotations

import asyncio
import base64
import json
import time
from contextlib import asynccontextmanager
from typing import Any

from fastapi import Depends, FastAPI, HTTPException, Request, WebSocket, WebSocketDisconnect
from fastapi.responses import FileResponse, JSONResponse, Response, StreamingResponse
from pydantic import BaseModel, Field

from . import __version__
from .audio import split_sentences, wrap_wav
from .cache import AudioCache
from .config import Settings
from .engines import EngineManager, EngineUnavailable, SynthesisError
from .models_registry import ENGINE_SPECS, VOICE_PROFILES, detect_language
from .queue import JobWorker
from .security import RateLimiter, enforce_rate, require_auth
from .store import Store

STARTED_AT = time.time()

settings: Settings
store: Store
cache: AudioCache
engines: EngineManager
limiter: RateLimiter
job_queue: asyncio.Queue[str]
worker: JobWorker


class TTSRequest(BaseModel):
    text: str = Field(min_length=1, max_length=20000)
    language: str = "auto"
    profile: str = "companion_female"
    voice: str = ""
    engine: str = ""
    speed: float = Field(default=1.0, ge=0.5, le=2.0)
    format: str = "wav"


def _check_text(req: TTSRequest) -> str:
    text = req.text.strip()
    if not text:
        raise HTTPException(status_code=422, detail="text is empty")
    if len(text) > settings.max_text_chars:
        raise HTTPException(
            status_code=413, detail=f"text is too long (max {settings.max_text_chars} characters per request)"
        )
    if req.format not in ("wav",):
        raise HTTPException(status_code=422, detail="only wav is supported in this version")
    return text


def _resolve(req: TTSRequest, text: str) -> dict[str, Any]:
    profile = req.profile or "companion_female"
    prof = VOICE_PROFILES.get(profile)
    if prof is None:
        raise HTTPException(status_code=422, detail=f"unknown profile: {profile}")
    try:
        lang = detect_language(text, req.language if req.language else prof.get("language", "auto"))
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    preferred_engine = req.engine.strip() or prof.get(f"{lang}_engine", "")
    preferred_voice = req.voice.strip() or prof.get(f"{lang}_voice", "")
    if preferred_engine and preferred_engine not in ENGINE_SPECS:
        raise HTTPException(status_code=422, detail=f"unknown engine: {preferred_engine}")
    return {
        "language": lang,
        "profile": profile,
        "engine": preferred_engine,
        "voice": preferred_voice,
        "speed": round(float(req.speed), 2),
    }


def _engine_error(exc: SynthesisError) -> HTTPException:
    status = 504 if exc.code == "engine_timeout" else 503
    return HTTPException(status_code=status, detail={"code": exc.code, "message": str(exc)})


# ------------------------------------------------------------------ lifespan
@asynccontextmanager
async def lifespan(app: FastAPI):
    global settings, store, cache, engines, limiter, job_queue, worker
    settings = Settings()
    settings.validate()
    settings.data_dir.mkdir(parents=True, exist_ok=True)
    store = Store(settings.data_dir)
    cache = AudioCache(settings.data_dir, settings.cache_max_mb)
    engines = EngineManager(settings)
    limiter = RateLimiter(settings.rate_limit_per_min)
    job_queue = asyncio.Queue()
    worker = JobWorker(store, engines, job_queue, settings.job_timeout_s)
    # restart recovery: running -> failed, queued -> re-enqueued
    requeued = store.recover_jobs_after_restart()
    for jid in requeued:
        job_queue.put_nowait(jid)
    worker.start()
    # optional warm-up (blocking model load runs in a thread)
    if settings.preload_engines:
        try:
            await asyncio.to_thread(engines.warm, list(settings.preload_engines))
        except Exception as exc:  # keep serving; health reports what is available
            store.audit("system", "engines.preload_failed", f"{type(exc).__name__}: {exc}", ok=False)
    store.audit("system", "server.start", f"version={__version__} requeued={len(requeued)}", ok=True)
    try:
        yield
    finally:
        await worker.stop()
        store.audit("system", "server.stop", "graceful shutdown", ok=True)
        cache.close()
        store.close()


app = FastAPI(title="AETHER Voice Server", version=__version__, lifespan=lifespan)


@app.exception_handler(ValueError)
async def _value_error(_: Request, exc: ValueError):
    return JSONResponse(status_code=422, content={"detail": str(exc)})


# -------------------------------------------------------------------- health
@app.get("/health")
def health():
    eng_status = engines.status() if "engines" in globals() else []
    available = [e["id"] for e in eng_status if e["available"]]
    loaded = [e["id"] for e in eng_status if e["loaded"]]
    return {
        "status": "ok" if available else "degraded",
        "service": "aether-voice-server",
        "version": __version__,
        "uptime_s": round(time.time() - STARTED_AT, 1),
        "auth_required": bool(settings.token),
        "engines_available": available,
        "engines_loaded": loaded,
        "queue": store.job_counts() if "store" in globals() else {},
    }


# -------------------------------------------------------------------- voices
@app.get("/v1/voices")
def voices(request: Request):
    require_auth(request, settings)
    return {
        "profiles": [
            {
                "id": pid,
                "language": p.get("language", "auto"),
                "description": p.get("description", ""),
            }
            for pid, p in VOICE_PROFILES.items()
        ],
        "engines": engines.status(),
        "default_profile": "companion_female",
    }


# ----------------------------------------------------------------------- TTS
async def _synthesize_wav(req: TTSRequest, client: str) -> tuple[bytes, dict[str, str]]:
    text = _check_text(req)
    r = _resolve(req, text)
    key = cache.make_key(r["profile"], r["engine"], r["voice"], r["language"], r["speed"], text)
    cached = cache.get(key)
    if cached:
        wav = cached["path"].read_bytes()
        store.audit(client, "tts.cache_hit", f"engine={cached['engine']} bytes={len(wav)}", ok=True)
        return wav, {
            "X-Aether-Engine": cached["engine"],
            "X-Aether-Voice": cached["voice"],
            "X-Aether-Language": r["language"],
            "X-Aether-Sample-Rate": str(cached["sample_rate"]),
            "X-Aether-Cache": "hit",
            "X-Aether-Audio-Ms": str(round(len(wav) / 2 / cached["sample_rate"] * 1000)),
        }
    t0 = time.monotonic()
    try:
        res = await engines.synthesize(
            text=text,
            language=r["language"],
            voice=r["voice"],
            preferred_engine=r["engine"],
            speed=r["speed"],
        )
    except SynthesisError as exc:
        store.audit(client, "tts.failed", f"{exc.code}: {str(exc)[:200]}", ok=False)
        raise _engine_error(exc) from exc
    wav = wrap_wav(res.sample_rate, res.pcm)
    cache.put(key, wav, res.engine_id, res.voice, res.sample_rate)
    ttfa_ms = round((time.monotonic() - t0) * 1000)
    audio_ms = round(len(res.pcm) / 2 / res.sample_rate * 1000)
    store.audit(
        client, "tts.ok",
        f"engine={res.engine_id} voice={res.voice} lang={res.language} bytes={len(wav)} ms={ttfa_ms}",
        ok=True,
    )
    return wav, {
        "X-Aether-Engine": res.engine_id,
        "X-Aether-Voice": res.voice,
        "X-Aether-Language": res.language,
        "X-Aether-Sample-Rate": str(res.sample_rate),
        "X-Aether-Cache": "miss",
        "X-Aether-Ttfa-Ms": str(ttfa_ms),
        "X-Aether-Audio-Ms": str(audio_ms),
        "X-Aether-Fallbacks": ",".join(res.fallbacks),
    }


@app.post("/v1/tts")
async def tts(req: TTSRequest, request: Request):
    client = enforce_rate(request, limiter, settings)
    wav, headers = await _synthesize_wav(req, client)
    headers["Cache-Control"] = "no-store"
    return Response(content=wav, media_type="audio/wav", headers=headers)


@app.post("/v1/tts/stream")
async def tts_stream(req: TTSRequest, request: Request):
    """Sentence-level streaming. Body is raw PCM16 little-endian mono; sample rate is in headers.
    The first sentence is synthesized before the response starts so headers are exact and
    time-to-first-audio is honest."""
    client = enforce_rate(request, limiter, settings)
    text = _check_text(req)
    r = _resolve(req, text)
    sentences = split_sentences(text)
    try:
        first = await engines.synthesize(
            text=sentences[0], language=r["language"], voice=r["voice"],
            preferred_engine=r["engine"], speed=r["speed"],
        )
    except SynthesisError as exc:
        store.audit(client, "tts.stream_failed", f"{exc.code}", ok=False)
        raise _engine_error(exc) from exc
    store.audit(client, "tts.stream_ok", f"engine={first.engine_id} sentences={len(sentences)}", ok=True)
    headers = {
        "X-Aether-Engine": first.engine_id,
        "X-Aether-Voice": first.voice,
        "X-Aether-Language": r["language"],
        "X-Aether-Sample-Rate": str(first.sample_rate),
        "X-Aether-Sentences": str(len(sentences)),
        "Cache-Control": "no-store",
    }

    async def gen():
        yield first.pcm
        for sentence in sentences[1:]:
            try:
                part = await engines.synthesize(
                    text=sentence, language=r["language"], voice=r["voice"],
                    preferred_engine=r["engine"], speed=r["speed"],
                )
            except SynthesisError as exc:
                store.audit(client, "tts.stream_partial", f"{exc.code}", ok=False)
                return
            yield part.pcm

    return StreamingResponse(gen(), media_type="application/octet-stream", headers=headers)


@app.websocket("/v1/ws/tts")
async def ws_tts(ws: WebSocket):
    """WebSocket TTS: client sends one JSON request, server sends PCM16 binary frames
    followed by a JSON done event. Token via Authorization header or ?token= query."""
    token = ""
    header = ws.headers.get("authorization", "")
    if header.lower().startswith("bearer "):
        token = header[7:].strip()
    if not token:
        token = ws.query_params.get("token", "")
    import hmac

    if settings.token and not (token and hmac.compare_digest(token.encode(), settings.token.encode())):
        await ws.close(code=4401)
        return
    await ws.accept()
    client = "ws:" + (token[:0] or "client")
    try:
        raw = await ws.receive_text()
        if len(raw) > 30000:
            await ws.send_json({"type": "error", "detail": "request too large"})
            await ws.close()
            return
        data = json.loads(raw)
        req = TTSRequest(**data)
        retry = limiter.check(client)
        if retry:
            await ws.send_json({"type": "error", "detail": "rate limit reached", "retry_after": retry})
            await ws.close(code=4429)
            return
        text = _check_text(req)
        r = _resolve(req, text)
        sentences = split_sentences(text)
        meta_sent = False
        for i, sentence in enumerate(sentences):
            res = await engines.synthesize(
                text=sentence, language=r["language"], voice=r["voice"],
                preferred_engine=r["engine"], speed=r["speed"],
            )
            if not meta_sent:
                await ws.send_json(
                    {
                        "type": "start", "engine": res.engine_id, "voice": res.voice,
                        "language": r["language"], "sample_rate": res.sample_rate,
                        "format": "pcm_s16le", "sentences": len(sentences),
                    }
                )
                meta_sent = True
            await ws.send_bytes(res.pcm)
        await ws.send_json({"type": "done", "sentences": len(sentences)})
        store.audit(client, "tts.ws_ok", f"sentences={len(sentences)}", ok=True)
    except WebSocketDisconnect:
        return
    except HTTPException as exc:
        await ws.send_json({"type": "error", "detail": exc.detail})
    except SynthesisError as exc:
        await ws.send_json({"type": "error", "detail": {"code": exc.code, "message": str(exc)}})
        store.audit(client, "tts.ws_failed", exc.code, ok=False)
    except Exception as exc:
        await ws.send_json({"type": "error", "detail": f"{type(exc).__name__}: {exc}"})
    finally:
        try:
            await ws.close()
        except Exception:
            pass


# ---------------------------------------------------------------------- jobs
@app.post("/v1/jobs", status_code=202)
async def create_job(req: TTSRequest, request: Request):
    client = enforce_rate(request, limiter, settings)
    text = _check_text(req)
    r = _resolve(req, text)
    job = store.create_job(
        kind="tts", text=text, language=r["language"], profile=r["profile"],
        voice=r["voice"], engine=r["engine"], speed=r["speed"],
    )
    job_queue.put_nowait(job["id"])
    store.audit(client, "job.queued", f"#{job['id']} lang={r['language']}", ok=True)
    return job


@app.get("/v1/jobs")
def list_jobs(request: Request, limit: int = 20):
    require_auth(request, settings)
    return {"jobs": store.list_jobs(limit), "counts": store.job_counts()}


@app.get("/v1/jobs/{job_id}")
def get_job(job_id: str, request: Request):
    require_auth(request, settings)
    job = store.get_job(job_id)
    if not job:
        raise HTTPException(status_code=404, detail="job not found")
    return job


@app.delete("/v1/jobs/{job_id}")
def cancel_job(job_id: str, request: Request):
    client = require_auth(request, settings)
    job = store.get_job(job_id)
    if not job:
        raise HTTPException(status_code=404, detail="job not found")
    if job["status"] == "queued":
        store.update_job(job_id, status="cancelled", error="cancelled by owner", finished_at=time.time())
        store.audit(client, "job.cancelled", f"#{job_id} (queued)", ok=True)
        return {"id": job_id, "status": "cancelled"}
    if job["status"] == "running":
        store.update_job(job_id, cancel_requested=1)
        store.audit(client, "job.cancel_requested", f"#{job_id} (running)", ok=True)
        return {"id": job_id, "status": "cancel_requested"}
    raise HTTPException(status_code=409, detail=f"job is already {job['status']}")


@app.get("/v1/jobs/{job_id}/audio")
def job_audio(job_id: str, request: Request):
    require_auth(request, settings)
    job = store.get_job(job_id)
    if not job:
        raise HTTPException(status_code=404, detail="job not found")
    if job["status"] != "succeeded" or not job.get("result_file"):
        raise HTTPException(status_code=409, detail=f"job is {job['status']}; no audio")
    path = store.jobs_dir / job["result_file"]
    if not path.is_file():
        raise HTTPException(status_code=404, detail="audio file is missing")
    return FileResponse(path, media_type="audio/wav", filename=f"aether-{job_id}.wav")


# ---------------------------------------------------------------- workspaces
@app.get("/v1/workspaces")
def list_workspaces(request: Request):
    require_auth(request, settings)
    return {"workspaces": store.list_workspaces()}


@app.get("/v1/workspaces/{workspace}/files")
def list_ws_files(workspace: str, request: Request):
    require_auth(request, settings)
    return {"workspace": workspace, "files": store.list_files(workspace)}


@app.put("/v1/workspaces/{workspace}/files/{filename}", status_code=201)
async def put_ws_file(workspace: str, filename: str, request: Request):
    client = require_auth(request, settings)
    data = await request.body()
    if len(data) > settings.max_file_bytes:
        raise HTTPException(status_code=413, detail=f"file is too large (max {settings.max_file_bytes} bytes)")
    info = store.write_file(workspace, filename, data)
    store.audit(client, "file.put", f"{workspace}/{filename} bytes={len(data)}", ok=True)
    return info


@app.get("/v1/workspaces/{workspace}/files/{filename}")
def get_ws_file(workspace: str, filename: str, request: Request):
    require_auth(request, settings)
    path = store.workspace_file(workspace, filename)
    if not path.is_file():
        raise HTTPException(status_code=404, detail="file not found")
    return FileResponse(path, filename=filename, media_type="application/octet-stream")


@app.delete("/v1/workspaces/{workspace}/files/{filename}")
def delete_ws_file(workspace: str, filename: str, request: Request):
    client = require_auth(request, settings)
    if not store.delete_file(workspace, filename):
        raise HTTPException(status_code=404, detail="file not found")
    store.audit(client, "file.delete", f"{workspace}/{filename}", ok=True)
    return {"deleted": filename}


# ------------------------------------------------------------ service + audit
@app.get("/v1/service/status")
def service_status(request: Request):
    require_auth(request, settings)
    return {
        "service": "aether-voice-server",
        "version": __version__,
        "uptime_s": round(time.time() - STARTED_AT, 1),
        "purpose": "Shared voice + task queue + workspace files + health for AETHER app, Virtual Computer and agents",
        "engines": engines.status(),
        "engines_last_errors": engines.last_errors,
        "queue": {"states": ["queued", "running", "succeeded", "failed", "cancelled", "timed_out"],
                  "counts": store.job_counts()},
        "cache": cache.stats(),
        "workspaces": store.list_workspaces(),
        "storage": {
            "data_dir": str(settings.data_dir),
            "persistent": "yes on local disk or a mounted volume; NO on free ephemeral hosting (files are lost on restart)",
        },
    }


@app.get("/v1/audit")
def audit_trail(request: Request, limit: int = 50):
    require_auth(request, settings)
    return {"audit": store.list_audit(limit)}


@app.get("/v1/engines")
def engine_list(request: Request):
    require_auth(request, settings)
    return {"engines": engines.status()}
