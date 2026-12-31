"""AETHER OMNIDESK backend (1.25.0).

One real Jarvis virtual computer (Xvfb + XFCE + x11vnc + noVNC + Chromium/Playwright) with:
- token auth (local default, HTTPS for remote hosts)
- isolated per-agent workspaces (<workspace>/agents/<agent>/) and isolated browser contexts
- live sessions (create / select / status / heartbeat / pause / resume / stop / logs)
- persistent task queue + background worker + real cancellation
- WebSocket live control and JPEG screen streaming

Run with:  uvicorn app.main:app --host 0.0.0.0 --port 8000
Every /api route needs  Authorization: Bearer <OMNIDESK_TOKEN> .
"""
from __future__ import annotations

import asyncio
import contextlib
import time
from pathlib import Path
from typing import Any, Optional

from fastapi import APIRouter, Depends, FastAPI, File, HTTPException, Request, UploadFile, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse, JSONResponse, Response
from pydantic import BaseModel, Field

from .auth import check_request_sync, check_websocket
from .browser import BrowserController
from .computer import Computer, ComputerError, ComputerNotRunning, LocalComputer
from .config import Settings
from .files import (
    AGENT_SET,
    FileError,
    agent_root,
    agent_safe_path,
    delete_path,
    list_files,
    normalize_agent,
    save_upload,
    safe_path,
    workspace_root,
)
from .store import Store
from .tasks import TaskError, TaskManager


class TaskIn(BaseModel):
    kind: str
    payload: dict = Field(default_factory=dict)
    agent: str = "jarvis"
    approved: bool = False
    session_id: Optional[str] = None


class SessionIn(BaseModel):
    agent: str = "jarvis"


class ApproveIn(BaseModel):
    approved: bool = True


class TerminalIn(BaseModel):
    command: str
    cwd: str = ""
    timeout_sec: int = 30
    agent: str = "jarvis"


class BrowserIn(BaseModel):
    action: Optional[str] = None
    actions: list[dict] = Field(default_factory=list)
    approved: bool = False
    # Extra fields for a single action (url, selector, text, key, ms, agent)
    model_config = {"extra": "allow"}


class FileDeleteIn(BaseModel):
    path: str
    approved: bool = False
    agent: str = "jarvis"


def _agent_or_400(agent: Optional[str]) -> str:
    a = (agent or "jarvis").strip().lower()
    if a not in AGENT_SET:
        raise HTTPException(status_code=400, detail=f"Unknown agent: {a}. Supported: {', '.join(sorted(AGENT_SET))}")
    return a


def create_app(
    settings: Optional[Settings] = None,
    computer: Optional[Computer] = None,
    browser: Optional[BrowserController] = None,
    start_worker: bool = True,
) -> FastAPI:
    settings = settings or Settings.from_env()
    if not settings.token:
        raise RuntimeError("OMNIDESK_TOKEN is not set. Put a long random token in .env or the environment.")
    Path(settings.data_dir).mkdir(parents=True, exist_ok=True)
    workspace_root(settings)
    store = Store(settings.db_path)
    computer = computer or LocalComputer(settings, store)
    browser = browser or BrowserController(settings)
    tasks = TaskManager(settings, store, computer, browser)

    @contextlib.asynccontextmanager
    async def lifespan(app: FastAPI):
        tasks.recovery()
        if settings.autostart_desktop:
            try:
                computer.start()
                store.add_audit("system", "computer.autostart", "started at boot")
            except Exception as e:  # noqa: BLE001
                store.add_audit("system", "computer.autostart.failed", str(e)[:200], ok=False)
        if start_worker:
            tasks.start_worker()
        app.state.worker_started = start_worker
        try:
            yield
        finally:
            await tasks.stop_worker()
            try:
                await browser.close()
            except Exception:
                pass
            store.close()

    app = FastAPI(title="AETHER OMNIDESK", version=settings.version, lifespan=lifespan)
    app.state.settings = settings
    app.state.store = store
    app.state.computer = computer
    app.state.browser = browser
    app.state.tasks = tasks

    # The Android app is a native client (no browser CORS need); allow local dev tools only.
    app.add_middleware(
        CORSMiddleware,
        allow_origin_regex=r"https?://(localhost|127\.0\.0\.1)(:\d+)?",
        allow_methods=["GET", "POST", "DELETE"],
        allow_headers=["Authorization", "Content-Type"],
    )

    def auth(request: Request) -> str:
        return check_request_sync(request, settings)

    api = APIRouter(prefix="/api", dependencies=[Depends(auth)])

    @app.get("/health")
    async def health() -> dict:
        return {"status": "ok", "service": "omnidesk", "version": settings.version}

    @api.get("/status")
    async def status() -> dict:
        st = computer.status()
        st["novnc_url"] = settings.public_novnc_url()
        return {
            "version": settings.version,
            "mode": "single-computer",
            "agents": sorted(AGENT_SET),
            "computer": st,
            "workspace": str(workspace_root(settings)),
            "tasks": tasks.counts(),
            "sessions": {"active": len(store.list_sessions(active_only=True))},
            "paused_agents": tasks.paused_agents(),
            "capabilities": {
                "shell": settings.shell_enabled,
                "playwright": browser.available(),
                "require_approval": settings.require_approval,
                "stream_fps": settings.stream_fps,
                "per_agent_workspaces": True,
                "per_agent_browser_contexts": True,
                "sessions": True,
                "cancel_running": True,
            },
            "desktop_url": settings.public_novnc_url(),
        }

    # ---------- computer ----------

    @api.post("/computer/start")
    async def computer_start() -> dict:
        try:
            st = computer.start()
        except ComputerError as e:
            store.add_audit("owner", "computer.start.failed", str(e)[:300], ok=False)
            raise HTTPException(status_code=503, detail=str(e))
        store.add_audit("owner", "computer.start", f"display={st.get('display')}")
        return {"computer": st}

    @api.post("/computer/stop")
    async def computer_stop() -> dict:
        st = computer.stop()
        store.add_audit("owner", "computer.stop", "stopped")
        return {"computer": st}

    @api.get("/computer/screenshot")
    async def computer_screenshot() -> Response:
        try:
            jpg = computer.screenshot()
        except ComputerNotRunning as e:
            raise HTTPException(status_code=503, detail=str(e))
        except ComputerError as e:
            raise HTTPException(status_code=502, detail=str(e))
        return Response(content=jpg, media_type="image/jpeg", headers={"Cache-Control": "no-store"})

    # ---------- sessions (1.25.0) ----------

    @api.post("/sessions")
    async def session_create(body: SessionIn) -> JSONResponse:
        agent = _agent_or_400(body.agent)
        s = store.create_session(agent, owner="owner")
        # A new session for an agent resumes that agent's queue (an old pause does not stick forever).
        tasks.resume_agent(agent)
        store.add_audit("owner", "session.create", f"{s['id'][:12]} agent={agent}")
        return JSONResponse(status_code=201, content={"session": s})

    @api.get("/sessions")
    async def session_list(active_only: bool = False, limit: int = 50) -> dict:
        return {"sessions": store.list_sessions(limit=limit, active_only=active_only)}

    @api.get("/sessions/{session_id}")
    async def session_get(session_id: str) -> dict:
        s = store.get_session(session_id)
        if not s:
            raise HTTPException(status_code=404, detail="Session not found")
        return {"session": s, "paused_agents": tasks.paused_agents()}

    @api.post("/sessions/{session_id}/heartbeat")
    async def session_heartbeat(session_id: str) -> dict:
        s = store.get_session(session_id)
        if not s:
            raise HTTPException(status_code=404, detail="Session not found")
        if s["status"] == "stopped":
            raise HTTPException(status_code=409, detail="Session is stopped")
        s = store.update_session(session_id, touch=True) or s
        return {"session": s}

    @api.post("/sessions/{session_id}/pause")
    async def session_pause(session_id: str) -> dict:
        s = store.get_session(session_id)
        if not s:
            raise HTTPException(status_code=404, detail="Session not found")
        if s["status"] == "stopped":
            raise HTTPException(status_code=409, detail="Session is stopped")
        s = store.update_session(session_id, status="paused") or s
        tasks.pause_agent(s["agent"])
        store.add_audit("owner", "session.pause", f"{session_id[:12]} agent={s['agent']}")
        return {"session": s, "paused_agents": tasks.paused_agents()}

    @api.post("/sessions/{session_id}/resume")
    async def session_resume(session_id: str) -> dict:
        s = store.get_session(session_id)
        if not s:
            raise HTTPException(status_code=404, detail="Session not found")
        if s["status"] == "stopped":
            raise HTTPException(status_code=409, detail="Session is stopped")
        s = store.update_session(session_id, status="running") or s
        tasks.resume_agent(s["agent"])
        store.add_audit("owner", "session.resume", f"{session_id[:12]} agent={s['agent']}")
        return {"session": s, "paused_agents": tasks.paused_agents()}

    @api.post("/sessions/{session_id}/stop")
    async def session_stop(session_id: str) -> dict:
        s = store.get_session(session_id)
        if not s:
            raise HTTPException(status_code=404, detail="Session not found")
        s = store.update_session(session_id, status="stopped") or s
        cancelled = store.cancel_queued_for_session(session_id)
        tasks.resume_agent(s["agent"])
        store.add_audit("owner", "session.stop", f"{session_id[:12]} agent={s['agent']} cancelled={cancelled}")
        return {"session": s, "cancelled_tasks": cancelled}

    @api.get("/sessions/{session_id}/logs")
    async def session_logs(session_id: str, limit: int = 100) -> dict:
        s = store.get_session(session_id)
        if not s:
            raise HTTPException(status_code=404, detail="Session not found")
        sid = session_id
        audit = [e for e in store.list_audit(500) if sid in str(e.get("detail", ""))][: max(1, min(limit, 200))]
        task_list = store.tasks_for_session(session_id, limit=limit)
        logs = []
        for t in sorted(task_list, key=lambda x: x["id"]):
            logs.append({"at": t["created_at"], "type": "task", "task_id": t["id"], "kind": t["kind"], "status": t["status"], "error": t["error"]})
        return {"session": s, "tasks": task_list, "audit": audit, "logs": logs}

    # ---------- tasks ----------

    @api.post("/tasks")
    async def task_create(body: TaskIn) -> JSONResponse:
        try:
            t = tasks.enqueue(body.kind, body.payload, body.agent, body.approved, session_id=body.session_id)
        except TaskError as e:
            raise HTTPException(status_code=400, detail=str(e))
        code = 202 if t.get("status") == "awaiting_approval" else 201
        return JSONResponse(status_code=code, content={"task": t})

    @api.get("/tasks")
    async def task_list(limit: int = 30, agent: str = "", session_id: str = "") -> dict:
        a = _agent_or_400(agent) if agent else None
        return {"tasks": store.list_tasks(limit, agent=a, session_id=session_id or None)}

    @api.get("/tasks/{task_id}")
    async def task_get(task_id: int) -> dict:
        t = store.get_task(task_id)
        if not t:
            raise HTTPException(status_code=404, detail="Task not found")
        return {"task": t}

    @api.post("/tasks/{task_id}/approve")
    async def task_approve(task_id: int, body: ApproveIn) -> dict:
        if not body.approved:
            t = store.get_task(task_id)
            if not t:
                raise HTTPException(status_code=404, detail="Task not found")
            if t["status"] == "awaiting_approval":
                store.set_task_status(task_id, "cancelled", error="Rejected by owner")
                store.add_audit("owner", "task.reject", f"#{task_id}")
            return {"task": store.get_task(task_id)}
        t = tasks.approve(task_id)
        if not t:
            raise HTTPException(status_code=404, detail="Task not found")
        return {"task": t}

    @api.post("/tasks/{task_id}/cancel")
    async def task_cancel(task_id: int) -> dict:
        t = tasks.cancel(task_id)
        if not t:
            raise HTTPException(status_code=404, detail="Task not found")
        if t["status"] in ("done", "failed", "cancelled"):
            raise HTTPException(status_code=409, detail=f"Task is already {t['status']}")
        return {"task": t}

    # ---------- shortcuts: terminal / browser ----------

    @api.post("/terminal")
    async def terminal(body: TerminalIn) -> JSONResponse:
        # Shell is sensitive: always needs approval (approved=true comes from the Android approval card).
        agent = _agent_or_400(body.agent)
        try:
            t = tasks.enqueue("shell", {"command": body.command, "cwd": body.cwd, "timeout_sec": body.timeout_sec}, agent, approved=False)
        except TaskError as e:
            raise HTTPException(status_code=400, detail=str(e))
        return JSONResponse(status_code=202, content={"task": t})

    @api.post("/browser")
    async def browser_cmd(body: BrowserIn) -> JSONResponse:
        payload: dict[str, Any] = body.model_dump(exclude_none=True)
        payload.pop("approved", None)
        agent = _agent_or_400(str(payload.pop("agent", "jarvis") or "jarvis"))
        try:
            t = tasks.enqueue("browser", payload, agent, approved=False)
        except TaskError as e:
            raise HTTPException(status_code=400, detail=str(e))
        return JSONResponse(status_code=202, content={"task": t})

    @api.post("/tasks/{task_id}/browser-approve-and-run")
    async def browser_preview_approval(task_id: int) -> dict:
        t = store.get_task(task_id)
        if not t:
            raise HTTPException(status_code=404, detail="Task not found")
        return {"task": t}

    # ---------- files (shared workspace or one agent's isolated workspace) ----------

    @api.get("/files")
    async def files_list(path: str = "", agent: str = "") -> dict:
        root = agent_root(settings, _agent_or_400(agent)) if agent else None
        try:
            return {"path": path, "agent": normalize_agent(agent) if agent else "", "files": list_files(settings, path, root=root)}
        except FileError as e:
            raise HTTPException(status_code=400, detail=str(e))

    @api.post("/files/upload")
    async def files_upload(path: str, file: UploadFile = File(...), agent: str = "") -> dict:
        data = await file.read(settings.max_upload_mb * 1024 * 1024 + 1)
        root = agent_root(settings, _agent_or_400(agent)) if agent else None
        try:
            info = save_upload(settings, path, data, root=root)
        except FileError as e:
            raise HTTPException(status_code=400, detail=str(e))
        store.add_audit("owner", "file.upload", f"{info['path']} ({info['size']} bytes)" + (f" agent={agent}" if agent else ""))
        return {"file": info}

    @api.get("/files/download")
    async def files_download(path: str, agent: str = "") -> FileResponse:
        root = agent_root(settings, _agent_or_400(agent)) if agent else None
        try:
            target = safe_path(settings, path, root=root)
        except FileError as e:
            raise HTTPException(status_code=400, detail=str(e))
        if not target.exists() or not target.is_file():
            raise HTTPException(status_code=404, detail="File not found")
        store.add_audit("owner", "file.download", path + (f" agent={agent}" if agent else ""))
        return FileResponse(str(target), filename=target.name)

    @api.post("/files/delete")
    async def files_delete(body: FileDeleteIn) -> JSONResponse:
        # Sensitive: needs explicit approval through the task queue (approved=true is checked there).
        agent = _agent_or_400(body.agent)
        try:
            t = tasks.enqueue("file.delete", {"path": body.path}, agent, approved=False)
        except TaskError as e:
            raise HTTPException(status_code=400, detail=str(e))
        return JSONResponse(status_code=202, content={"task": t})

    # ---------- audit ----------

    @api.get("/audit")
    async def audit(limit: int = 100) -> dict:
        return {"entries": store.list_audit(limit)}

    app.include_router(api)

    # ---------- live screen WebSocket (JPEG frames) ----------

    @app.websocket("/ws/screen")
    async def ws_screen(ws: WebSocket) -> None:
        await ws.accept()
        ok = await check_websocket(ws, settings)
        if not ok:
            return
        fps = max(0.2, min(settings.stream_fps, 5.0))
        interval = 1.0 / fps
        errors = 0
        try:
            while True:
                try:
                    jpg = computer.screenshot()
                    await ws.send_bytes(jpg)
                    errors = 0
                except ComputerNotRunning:
                    await ws.send_json({"type": "status", "running": False, "message": "Virtual computer is stopped"})
                except ComputerError as e:
                    errors += 1
                    await ws.send_json({"type": "error", "message": str(e)[:200]})
                    if errors >= 3:
                        break
                await asyncio.sleep(interval)
        except WebSocketDisconnect:
            pass
        except Exception:  # noqa: BLE001
            with contextlib.suppress(Exception):
                await ws.close()

    # ---------- live control WebSocket (1.25.0): session-scoped status + commands ----------

    @app.websocket("/ws/control/{session_id}")
    async def ws_control(ws: WebSocket, session_id: str) -> None:
        await ws.accept()
        ok = await check_websocket(ws, settings)
        if not ok:
            return
        s = store.get_session(session_id)
        if not s:
            await ws.send_json({"type": "error", "message": "Unknown session"})
            await ws.close(code=4404)
            return
        store.update_session(session_id, touch=True)
        fps = max(0.2, min(settings.stream_fps, 5.0))
        interval = 1.0 / fps
        try:
            await ws.send_json({
                "type": "session",
                "session": store.get_session(session_id),
                "computer": computer.status(),
                "paused_agents": tasks.paused_agents(),
            })
            while True:
                recv = asyncio.create_task(ws.receive_json())
                done, _pending = await asyncio.wait({recv}, timeout=interval)
                if recv in done:
                    try:
                        msg = recv.result()
                    except WebSocketDisconnect:
                        break
                    if isinstance(msg, dict):
                        mtype = str(msg.get("type", "")).strip().lower()
                        cur = store.get_session(session_id)
                        if not cur or cur["status"] == "stopped":
                            await ws.send_json({"type": "session", "session": cur, "message": "Session is stopped"})
                            break
                        if mtype == "ping":
                            await ws.send_json({"type": "pong", "at": time.time()})
                        elif mtype == "command":
                            try:
                                t = tasks.enqueue(
                                    str(msg.get("kind", "")),
                                    msg.get("payload") if isinstance(msg.get("payload"), dict) else {},
                                    cur["agent"],
                                    bool(msg.get("approved", False)),
                                    session_id=session_id,
                                )
                                await ws.send_json({"type": "task", "task": t})
                            except TaskError as e:
                                await ws.send_json({"type": "error", "message": str(e), "code": 400})
                        elif mtype == "pause":
                            store.update_session(session_id, status="paused")
                            tasks.pause_agent(cur["agent"])
                            await ws.send_json({"type": "session", "session": store.get_session(session_id)})
                        elif mtype == "resume":
                            store.update_session(session_id, status="running")
                            tasks.resume_agent(cur["agent"])
                            await ws.send_json({"type": "session", "session": store.get_session(session_id)})
                        elif mtype == "stop":
                            store.update_session(session_id, status="stopped")
                            store.cancel_queued_for_session(session_id)
                            tasks.resume_agent(cur["agent"])
                            await ws.send_json({"type": "session", "session": store.get_session(session_id)})
                            break
                        elif mtype == "screenshot":
                            try:
                                await ws.send_bytes(computer.screenshot())
                            except ComputerError as e:
                                await ws.send_json({"type": "error", "message": str(e)[:200]})
                        else:
                            await ws.send_json({"type": "error", "message": f"Unknown message type: {mtype}"})
                else:
                    recv.cancel()
                    with contextlib.suppress(BaseException):
                        await recv
                cur2 = store.get_session(session_id)
                if not cur2 or cur2["status"] == "stopped":
                    await ws.send_json({"type": "session", "session": cur2, "message": "Session is stopped"})
                    break
                store.update_session(session_id, touch=True)
                await ws.send_json({
                    "type": "status",
                    "session": cur2,
                    "computer": {"running": computer.status().get("running", False)},
                    "tasks": tasks.counts(),
                })
        except WebSocketDisconnect:
            pass
        except Exception:  # noqa: BLE001
            with contextlib.suppress(Exception):
                await ws.close()

    return app


app = create_app() if __import__("os").environ.get("OMNIDESK_TOKEN") else None
