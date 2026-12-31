"""Task manager: persistent queue + background worker + honest results + per-agent workspaces.

1.25.0:
- Every agent has an isolated workspace folder (<workspace>/agents/<agent>/) used as shell cwd and
  for its files, screenshots and browser context. All agents share the one Jarvis computer.
- Per-agent bounded queue (resource limit) and pause/resume of an agent's queue.
- A running shell task can be cancelled: its process group is killed and the task is marked
  "cancelled" honestly (never "done").
- Tasks can belong to a live session; stopping the session cancels its queued tasks.
"""
from __future__ import annotations

import asyncio
import json
import os
import signal
import time
from pathlib import Path
from typing import Any, Optional

from .browser import BrowserController, BrowserError
from .computer import Computer, ComputerError
from .config import Settings
from .files import (
    AGENT_SET,
    FileError,
    agent_root,
    agent_safe_path,
    delete_path,
    normalize_agent,
    safe_path,
    workspace_root,
)
from .store import Store

SUPPORTED_KINDS = {"shell", "browser", "screenshot", "file.delete"}
# Sensitive kinds execute only after approved=true (the Android app asks Yasin on the approval card first).
SENSITIVE_KINDS = {"shell", "browser", "file.delete"}
ALLOWED_AGENTS = set(AGENT_SET)


class TaskError(Exception):
    pass


class TaskManager:
    def __init__(self, settings: Settings, store: Store, computer: Computer, browser: BrowserController):
        self.settings = settings
        self.store = store
        self.computer = computer
        self.browser = browser
        self._stop = asyncio.Event()
        self._wake = asyncio.Event()
        self._worker: Optional[asyncio.Task] = None
        # 1.25.0: running processes per task id (for real cancellation), paused agents, cancelled ids.
        self._procs: dict[int, asyncio.subprocess.Process] = {}
        self._paused_agents: set[str] = set()
        self._cancelled: set[int] = set()

    # ---------- queue ----------

    def needs_approval(self, kind: str) -> bool:
        return self.settings.require_approval and kind in SENSITIVE_KINDS

    def enqueue(self, kind: str, payload: dict, agent: str = "jarvis", approved: bool = False,
                session_id: Optional[str] = None) -> dict:
        kind = (kind or "").strip().lower()
        if kind not in SUPPORTED_KINDS:
            raise TaskError(f"Unknown task kind: {kind}. Supported: {', '.join(sorted(SUPPORTED_KINDS))}")
        if not isinstance(payload, dict):
            raise TaskError("payload must be an object")
        agent = normalize_agent(agent)
        # A task that belongs to a session uses the session's agent and must not target a dead session.
        sid = (session_id or "").strip() or None
        if sid is not None:
            s = self.store.get_session(sid)
            if not s:
                raise TaskError("Unknown session")
            if s["status"] == "stopped":
                raise TaskError("Session is stopped; create a new session first")
            agent = s["agent"]
        self._validate(kind, payload)
        # Resource limit per agent: bounded pending queue.
        limit = max(1, int(self.settings.agent_max_pending))
        if self.store.count_active_for_agent(agent) >= limit:
            raise TaskError(f"Agent '{agent}' already has {limit} active tasks; wait for one to finish or cancel one")
        if self.needs_approval(kind) and not approved:
            status = "awaiting_approval"
        else:
            status = "queued"
        tid = self.store.create_task(kind, payload, agent, status, approved=(approved or not self.needs_approval(kind)), session_id=sid)
        detail = f"#{tid} {kind} agent={agent} status={status}" + (f" session={sid}" if sid else "")
        self.store.add_audit("owner", "task.create", detail)
        self._wake.set()
        return self.store.get_task(tid) or {}

    def _validate(self, kind: str, payload: dict) -> None:
        if kind == "shell":
            cmd = payload.get("command")
            if not isinstance(cmd, str) or not cmd.strip():
                raise TaskError("shell task needs payload.command (a non-empty string)")
        elif kind == "browser":
            actions = payload.get("actions")
            if actions is None:
                # Allow a single action in payload itself.
                a = payload.get("action")
                if isinstance(a, str) and a.strip():
                    actions = [{k: v for k, v in payload.items()}]
                else:
                    raise TaskError("browser task needs payload.actions (a list of actions)")
            if not isinstance(actions, list) or not actions:
                raise TaskError("browser task needs a non-empty actions list")
        elif kind == "screenshot":
            pass
        elif kind == "file.delete":
            p = payload.get("path")
            if not isinstance(p, str) or not p.strip():
                raise TaskError("file.delete task needs payload.path")

    def approve(self, task_id: int) -> Optional[dict]:
        t = self.store.get_task(task_id)
        if not t:
            return None
        if t["status"] != "awaiting_approval":
            return t
        self.store.set_task_status(task_id, "queued", approved=True)
        self.store.add_audit("owner", "task.approve", f"#{task_id} {t['kind']}")
        self._wake.set()
        return self.store.get_task(task_id)

    def cancel(self, task_id: int) -> Optional[dict]:
        t = self.store.get_task(task_id)
        if not t:
            return None
        if t["status"] in ("queued", "awaiting_approval"):
            self.store.set_task_status(task_id, "cancelled", error="Cancelled by owner")
            self.store.add_audit("owner", "task.cancel", f"#{task_id} {t['kind']}")
            return self.store.get_task(task_id)
        if t["status"] == "running":
            # 1.25.0: real cancellation of a running task. The worker stops the process group and
            # marks the task cancelled; the API never pretends it is cancelled before that.
            self._cancelled.add(task_id)
            self._kill_proc(task_id)
            self.store.add_audit("owner", "task.cancel.running", f"#{task_id} {t['kind']} stop requested")
            return self.store.get_task(task_id)
        self.store.add_audit("owner", "task.cancel.refused", f"#{task_id} status={t['status']}", ok=False)
        return self.store.get_task(task_id)

    def _kill_proc(self, task_id: int) -> None:
        proc = self._procs.get(task_id)
        if proc is None:
            return
        try:
            os.killpg(os.getpgid(proc.pid), signal.SIGKILL)
        except Exception:
            try:
                proc.kill()
            except Exception:
                pass

    # ---------- per-agent pause / resume ----------

    def pause_agent(self, agent: str) -> list[str]:
        a = normalize_agent(agent)
        self._paused_agents.add(a)
        self.store.add_audit("owner", "agent.pause", a)
        return sorted(self._paused_agents)

    def resume_agent(self, agent: str) -> list[str]:
        a = normalize_agent(agent)
        self._paused_agents.discard(a)
        self.store.add_audit("owner", "agent.resume", a)
        self._wake.set()
        return sorted(self._paused_agents)

    def paused_agents(self) -> list[str]:
        return sorted(self._paused_agents)

    def recovery(self) -> int:
        """Called once at startup. A task that was running when the process died is retried safely."""
        fixed = 0
        for t in self.store.tasks_with_status("running"):
            if t["attempts"] >= max(1, self.settings.task_max_attempts):
                self.store.finish_task(t["id"], "failed", result=t.get("result"), error="Interrupted too many times (backend restarted mid-task)")
            else:
                self.store.requeue_task(t["id"], error="Recovered after backend restart; will retry")
            fixed += 1
        if fixed:
            self.store.add_audit("system", "task.recovery", f"{fixed} interrupted task(s) handled")
        return fixed

    def counts(self) -> dict:
        out = {}
        for st in ("awaiting_approval", "queued", "running", "done", "failed", "cancelled"):
            out[st] = len(self.store.tasks_with_status(st))
        return out

    # ---------- worker ----------

    def start_worker(self) -> None:
        if self._worker is None or self._worker.done():
            self._stop = asyncio.Event()
            self._worker = asyncio.create_task(self.worker_loop(), name="omnidesk-worker")

    async def stop_worker(self) -> None:
        self._stop.set()
        self._wake.set()
        for tid in list(self._procs.keys()):
            self._kill_proc(tid)
        if self._worker is not None:
            try:
                await asyncio.wait_for(self._worker, timeout=5)
            except Exception:
                self._worker.cancel()
            self._worker = None

    async def worker_loop(self) -> None:
        while not self._stop.is_set():
            try:
                did = await self.run_once()
            except Exception:  # noqa: BLE001
                did = False
            if did:
                continue
            self._wake.clear()
            try:
                await asyncio.wait_for(self._wake.wait(), timeout=0.4)
            except asyncio.TimeoutError:
                pass

    async def run_once(self) -> bool:
        task = self.store.pop_next_queued(skip_agents=self._paused_agents)
        if not task:
            return False
        await self.execute(task)
        return True

    async def execute(self, task: dict) -> None:
        tid = int(task["id"])
        kind = task["kind"]
        payload = task["payload"] or {}
        agent = normalize_agent(task.get("agent"))
        started = time.time()
        if tid in self._cancelled:
            self._cancelled.discard(tid)
            self.store.finish_task(tid, "cancelled", result=None, error="Cancelled by owner before start")
            return
        try:
            if kind == "shell":
                result = await self._run_shell(payload, agent, tid)
            elif kind == "browser":
                result = await self._run_browser(payload, tid, agent)
            elif kind == "screenshot":
                result = self._run_screenshot(tid, agent)
            elif kind == "file.delete":
                root = agent_root(self.settings, agent)
                result = delete_path(self.settings, str(payload.get("path", "")), root=root)
                result["agent"] = agent
                result["agent_workspace"] = f"agents/{agent}"
                self.store.add_audit("owner", "file.delete", f"agent={agent} {result.get('deleted', '')}")
            else:
                raise TaskError(f"Unknown task kind: {kind}")
            result["duration_ms"] = int((time.time() - started) * 1000)
            result.setdefault("agent", agent)
            result.setdefault("agent_workspace", f"agents/{agent}")
            if tid in self._cancelled:
                self._cancelled.discard(tid)
                self.store.finish_task(tid, "cancelled", result=None, error="Cancelled by owner")
                self.store.add_audit("worker", "task.cancelled", f"#{tid} {kind} agent={agent}")
            else:
                self.store.finish_task(tid, "done", result=result, error="")
                self.store.add_audit("worker", "task.done", f"#{tid} {kind} agent={agent}")
        except Exception as e:  # noqa: BLE001
            if tid in self._cancelled:
                self._cancelled.discard(tid)
                self.store.finish_task(tid, "cancelled", result=None, error="Cancelled by owner")
                self.store.add_audit("worker", "task.cancelled", f"#{tid} {kind} agent={agent}")
            else:
                msg = f"{e.__class__.__name__}: {str(e)[:500]}"
                self.store.finish_task(tid, "failed", result=None, error=msg)
                self.store.add_audit("worker", "task.failed", f"#{tid} {kind} agent={agent}: {msg}", ok=False)
        finally:
            self._procs.pop(tid, None)

    async def _run_shell(self, payload: dict, agent: str, tid: int) -> dict:
        if not self.settings.shell_enabled:
            raise TaskError("Shell commands are disabled on this backend (OMNIDESK_SHELL_ENABLED=0)")
        cmd = str(payload.get("command", ""))
        if not cmd.strip():
            raise TaskError("Empty command")
        if len(cmd) > 4000:
            raise TaskError("Command is too long (max 4000 characters)")
        timeout = payload.get("timeout_sec", self.settings.shell_timeout_sec)
        try:
            timeout = int(timeout)
        except Exception:
            timeout = self.settings.shell_timeout_sec
        timeout = max(1, min(timeout, 120))
        root = agent_root(self.settings, agent)
        raw_cwd = str(payload.get("cwd", "") or "")
        try:
            cwd = safe_path(self.settings, raw_cwd, root=root) if raw_cwd else root
        except FileError as e:
            raise TaskError(str(e)) from e
        if not cwd.exists() or not cwd.is_dir():
            raise TaskError("cwd is not a folder inside the agent workspace")
        env = dict(os.environ)
        env.update({"HOME": str(root), "TERM": "dumb", "OMNIDESK_TASK": "1", "OMNIDESK_AGENT": agent})
        env.pop("OMNIDESK_TOKEN", None)
        proc = await asyncio.create_subprocess_shell(
            cmd,
            cwd=str(cwd),
            env=env,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
            start_new_session=True,
        )
        self._procs[tid] = proc
        try:
            out, err = await asyncio.wait_for(proc.communicate(), timeout=timeout)
        except asyncio.TimeoutError:
            try:
                os.killpg(os.getpgid(proc.pid), signal.SIGKILL)
            except Exception:
                try:
                    proc.kill()
                except Exception:
                    pass
            try:
                await asyncio.wait_for(proc.communicate(), timeout=2)
            except Exception:
                pass
            if tid in self._cancelled:
                raise TaskError("Cancelled by owner")
            raise TaskError(f"Command timed out after {timeout}s")
        except asyncio.CancelledError:
            try:
                os.killpg(os.getpgid(proc.pid), signal.SIGKILL)
            except Exception:
                pass
            raise
        if tid in self._cancelled:
            raise TaskError("Cancelled by owner")
        code = proc.returncode if proc.returncode is not None else -1
        result = {
            "exit_code": code,
            "stdout": (out or b"").decode("utf-8", "replace")[-8000:],
            "stderr": (err or b"").decode("utf-8", "replace")[-4000:],
            "cwd": str(cwd.relative_to(root)).replace(os.sep, "/") or ".",
            "workspace": f"agents/{agent}",
        }
        if code != 0:
            raise TaskError(f"Command exited with code {code}: {(result['stderr'] or result['stdout']).strip()[:300]}")
        return result

    async def _run_browser(self, payload: dict, tid: int, agent: str) -> dict:
        actions = payload.get("actions")
        if actions is None:
            actions = [{k: v for k, v in payload.items()}]
        if not isinstance(actions, list) or not actions:
            raise TaskError("browser task needs actions")
        want_shot = any(isinstance(a, dict) and str(a.get("action", "")).lower() == "screenshot" for a in actions)
        try:
            results = await self.browser.run_actions(actions, agent=agent)
        except BrowserError as e:
            raise TaskError(str(e)) from e
        except TypeError:
            # Test doubles / older controllers with the single-agent signature.
            results = await self.browser.run_actions(actions)
        for r in results:
            if isinstance(r, dict):
                r.setdefault("agent", agent)
        out: dict[str, Any] = {"actions": results, "agent": agent, "workspace": f"agents/{agent}"}
        if want_shot:
            try:
                try:
                    jpg = await self.browser.screenshot(agent=agent)
                except TypeError:
                    jpg = await self.browser.screenshot()
                folder = agent_safe_path(self.settings, agent, "screenshots")
                folder.mkdir(parents=True, exist_ok=True)
                name = f"browser-{tid}.jpg"
                (folder / name).write_bytes(jpg)
                out["screenshot"] = f"agents/{agent}/screenshots/{name}"
            except BrowserError as e:
                out["screenshot_error"] = str(e)[:200]
        return out

    def _run_screenshot(self, tid: int, agent: str) -> dict:
        try:
            jpg = self.computer.screenshot()
        except ComputerError as e:
            raise TaskError(str(e)) from e
        folder = agent_safe_path(self.settings, agent, "screenshots")
        folder.mkdir(parents=True, exist_ok=True)
        name = f"screen-{tid}.jpg"
        (folder / name).write_bytes(jpg)
        return {
            "path": f"agents/{agent}/screenshots/{name}",
            "workspace_path": f"screenshots/{name}",
            "bytes": len(jpg),
            "agent": agent,
            "workspace": f"agents/{agent}",
        }
