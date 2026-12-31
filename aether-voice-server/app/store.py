"""Persistent SQLite store: jobs queue, audit trail, workspace files."""
from __future__ import annotations

import re
import sqlite3
import threading
import time
import uuid
from pathlib import Path

_WS_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_-]{0,31}$")
_FILE_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,80}$")

JOB_STATES = ("queued", "running", "succeeded", "failed", "cancelled", "timed_out")


class Store:
    def __init__(self, data_dir: Path):
        self.data_dir = data_dir
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.jobs_dir = data_dir / "jobs"
        self.jobs_dir.mkdir(parents=True, exist_ok=True)
        self.workspaces_dir = data_dir / "workspaces"
        self.workspaces_dir.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        self._conn = sqlite3.connect(str(data_dir / "voice.db"), check_same_thread=False, timeout=30)
        self._conn.row_factory = sqlite3.Row
        self._conn.execute("PRAGMA journal_mode=WAL")
        self._conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS jobs (
                id TEXT PRIMARY KEY, kind TEXT NOT NULL, status TEXT NOT NULL,
                text TEXT NOT NULL, language TEXT NOT NULL, profile TEXT NOT NULL,
                voice TEXT NOT NULL, engine TEXT NOT NULL, speed REAL NOT NULL,
                result_file TEXT, result_engine TEXT, result_voice TEXT,
                sample_rate INTEGER, error TEXT, cancel_requested INTEGER NOT NULL DEFAULT 0,
                created_at REAL NOT NULL, started_at REAL, finished_at REAL
            );
            CREATE TABLE IF NOT EXISTS audit (
                id INTEGER PRIMARY KEY AUTOINCREMENT, ts REAL NOT NULL,
                actor TEXT NOT NULL, action TEXT NOT NULL, detail TEXT NOT NULL,
                ok INTEGER NOT NULL DEFAULT 1
            );
            """
        )
        self._conn.commit()

    # ------------------------------------------------------------------ audit
    def audit(self, actor: str, action: str, detail: str, ok: bool = True) -> None:
        with self._lock:
            self._conn.execute(
                "INSERT INTO audit (ts, actor, action, detail, ok) VALUES (?,?,?,?,?)",
                (time.time(), actor[:64], action[:64], detail[:500], 1 if ok else 0),
            )
            self._conn.commit()

    def list_audit(self, limit: int = 50) -> list[dict]:
        limit = max(1, min(200, limit))
        with self._lock:
            rows = self._conn.execute(
                "SELECT ts, actor, action, detail, ok FROM audit ORDER BY id DESC LIMIT ?", (limit,)
            ).fetchall()
        return [dict(r) for r in rows]

    # ------------------------------------------------------------------- jobs
    def create_job(self, *, kind: str, text: str, language: str, profile: str, voice: str,
                   engine: str, speed: float) -> dict:
        jid = uuid.uuid4().hex[:16]
        now = time.time()
        with self._lock:
            self._conn.execute(
                """INSERT INTO jobs (id, kind, status, text, language, profile, voice, engine, speed, created_at)
                   VALUES (?,?, 'queued', ?,?,?,?,?,?,?)""",
                (jid, kind, text, language, profile, voice, engine, float(speed), now),
            )
            self._conn.commit()
        return self.get_job(jid)  # type: ignore[return-value]

    def get_job(self, job_id: str) -> dict | None:
        with self._lock:
            row = self._conn.execute("SELECT * FROM jobs WHERE id=?", (job_id,)).fetchone()
        return dict(row) if row else None

    def list_jobs(self, limit: int = 20) -> list[dict]:
        limit = max(1, min(100, limit))
        with self._lock:
            rows = self._conn.execute("SELECT * FROM jobs ORDER BY created_at DESC LIMIT ?", (limit,)).fetchall()
        return [dict(r) for r in rows]

    def update_job(self, job_id: str, **fields) -> None:
        allowed = {
            "status", "result_file", "result_engine", "result_voice", "sample_rate",
            "error", "cancel_requested", "started_at", "finished_at",
        }
        keys = [k for k in fields if k in allowed]
        if not keys:
            return
        sql = "UPDATE jobs SET " + ", ".join(f"{k}=?" for k in keys) + " WHERE id=?"
        vals = [fields[k] for k in keys] + [job_id]
        with self._lock:
            self._conn.execute(sql, vals)
            self._conn.commit()

    def jobs_with_status(self, status: str) -> list[dict]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM jobs WHERE status=? ORDER BY created_at ASC", (status,)).fetchall()
        return [dict(r) for r in rows]

    def job_counts(self) -> dict[str, int]:
        with self._lock:
            rows = self._conn.execute("SELECT status, COUNT(*) AS n FROM jobs GROUP BY status").fetchall()
        out = {s: 0 for s in JOB_STATES}
        for r in rows:
            out[r["status"]] = r["n"]
        return out

    def recover_jobs_after_restart(self) -> list[str]:
        """Running jobs are marked failed (interrupted). Queued jobs are returned to re-enqueue."""
        now = time.time()
        with self._lock:
            cur = self._conn.execute(
                """UPDATE jobs SET status='failed', error='interrupted by server restart', finished_at=?
                   WHERE status='running'""",
                (now,),
            )
            interrupted = cur.rowcount
            rows = self._conn.execute(
                "SELECT id FROM jobs WHERE status='queued' ORDER BY created_at ASC"
            ).fetchall()
            self._conn.commit()
        if interrupted:
            self.audit("system", "jobs.recover", f"{interrupted} running job(s) marked failed after restart", ok=True)
        return [r["id"] for r in rows]

    def close(self) -> None:
        with self._lock:
            self._conn.close()

    # ------------------------------------------------------------- workspaces
    @staticmethod
    def safe_workspace(name: str) -> str:
        if not _WS_RE.match(name or ""):
            raise ValueError("workspace name must be 1-32 chars: letters, digits, _ or -")
        return name

    @staticmethod
    def safe_filename(name: str) -> str:
        if not _FILE_RE.match(name or "") or ".." in name:
            raise ValueError("file name must be 1-81 chars: letters, digits, dot, _ or -, no '..'")
        return name

    def workspace_path(self, workspace: str) -> Path:
        ws = self.safe_workspace(workspace)
        p = (self.workspaces_dir / ws).resolve()
        root = self.workspaces_dir.resolve()
        if root not in p.parents and p != root:
            raise ValueError("workspace path escapes the data directory")
        return p

    def workspace_file(self, workspace: str, filename: str) -> Path:
        ws = self.workspace_path(workspace)
        fn = self.safe_filename(filename)
        f = (ws / fn).resolve()
        if f.parent != ws:
            raise ValueError("file path escapes the workspace")
        return f

    def list_workspaces(self) -> list[dict]:
        out = []
        for d in sorted(self.workspaces_dir.iterdir()):
            if d.is_dir() and _WS_RE.match(d.name):
                files = [f for f in d.iterdir() if f.is_file()]
                out.append({"workspace": d.name, "files": len(files), "bytes": sum(f.stat().st_size for f in files)})
        return out

    def list_files(self, workspace: str) -> list[dict]:
        ws = self.workspace_path(workspace)
        if not ws.is_dir():
            return []
        out = []
        for f in sorted(ws.iterdir()):
            if f.is_file():
                st = f.stat()
                out.append({"name": f.name, "bytes": st.st_size, "modified_at": st.st_mtime})
        return out

    def write_file(self, workspace: str, filename: str, data: bytes) -> dict:
        path = self.workspace_file(workspace, filename)
        path.parent.mkdir(parents=True, exist_ok=True)
        import uuid as _uuid
        tmp = path.with_suffix(path.suffix + "." + _uuid.uuid4().hex + ".tmp")
        tmp.write_bytes(data)
        tmp.replace(path)
        st = path.stat()
        return {"workspace": workspace, "name": filename, "bytes": st.st_size, "modified_at": st.st_mtime}

    def delete_file(self, workspace: str, filename: str) -> bool:
        path = self.workspace_file(workspace, filename)
        if not path.is_file():
            return False
        path.unlink()
        return True
