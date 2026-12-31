"""SQLite storage for tasks, audit log, sessions (1.25.0) and small key/value state (stdlib only)."""
from __future__ import annotations

import json
import sqlite3
import threading
import time
import uuid
from pathlib import Path
from typing import Any, Optional


class Store:
    def __init__(self, db_path: str):
        self.db_path = db_path
        Path(db_path).parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.RLock()
        self._conn = sqlite3.connect(db_path, check_same_thread=False)
        self._conn.row_factory = sqlite3.Row
        with self._lock:
            self._conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS tasks (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    kind TEXT NOT NULL,
                    payload TEXT NOT NULL,
                    agent TEXT NOT NULL DEFAULT 'jarvis',
                    status TEXT NOT NULL,
                    approved INTEGER NOT NULL DEFAULT 0,
                    attempts INTEGER NOT NULL DEFAULT 0,
                    result TEXT,
                    error TEXT,
                    created_at REAL NOT NULL,
                    started_at REAL,
                    finished_at REAL
                );
                CREATE TABLE IF NOT EXISTS audit (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    at REAL NOT NULL,
                    actor TEXT NOT NULL,
                    action TEXT NOT NULL,
                    detail TEXT NOT NULL,
                    ok INTEGER NOT NULL
                );
                CREATE TABLE IF NOT EXISTS kv (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                );
                CREATE TABLE IF NOT EXISTS sessions (
                    id TEXT PRIMARY KEY,
                    agent TEXT NOT NULL,
                    status TEXT NOT NULL,
                    owner TEXT NOT NULL DEFAULT 'owner',
                    created_at REAL NOT NULL,
                    updated_at REAL NOT NULL,
                    last_seen REAL NOT NULL,
                    meta TEXT
                );
                """
            )
            # Old databases from 1.24.0 have no session_id column: add it without losing data.
            cols = {r["name"] for r in self._conn.execute("PRAGMA table_info(tasks)").fetchall()}
            if "session_id" not in cols:
                self._conn.execute("ALTER TABLE tasks ADD COLUMN session_id TEXT")
            self._conn.commit()

    # ---------- tasks ----------

    def create_task(self, kind: str, payload: dict, agent: str, status: str, approved: bool,
                    session_id: Optional[str] = None) -> int:
        with self._lock:
            cur = self._conn.execute(
                "INSERT INTO tasks(kind,payload,agent,status,approved,created_at,session_id) VALUES(?,?,?,?,?,?,?)",
                (kind, json.dumps(payload, ensure_ascii=False), agent, status, 1 if approved else 0, time.time(), session_id),
            )
            self._conn.commit()
            return int(cur.lastrowid)

    def get_task(self, task_id: int) -> Optional[dict]:
        with self._lock:
            row = self._conn.execute("SELECT * FROM tasks WHERE id=?", (task_id,)).fetchone()
        return self._task(row) if row else None

    def list_tasks(self, limit: int = 30, agent: Optional[str] = None, session_id: Optional[str] = None) -> list[dict]:
        clauses = []
        args: list[Any] = []
        if agent:
            clauses.append("agent=?")
            args.append(agent)
        if session_id:
            clauses.append("session_id=?")
            args.append(session_id)
        where = (" WHERE " + " AND ".join(clauses)) if clauses else ""
        args.append(max(1, min(limit, 200)))
        with self._lock:
            rows = self._conn.execute(f"SELECT * FROM tasks{where} ORDER BY id DESC LIMIT ?", tuple(args)).fetchall()
        return [self._task(r) for r in rows]

    def pop_next_queued(self, skip_agents: Optional[set[str]] = None) -> Optional[dict]:
        with self._lock:
            skip = sorted(a for a in (skip_agents or set()) if a)
            if skip:
                marks = ",".join("?" for _ in skip)
                row = self._conn.execute(
                    f"SELECT * FROM tasks WHERE status='queued' AND agent NOT IN ({marks}) ORDER BY id ASC LIMIT 1",
                    tuple(skip),
                ).fetchone()
            else:
                row = self._conn.execute(
                    "SELECT * FROM tasks WHERE status='queued' ORDER BY id ASC LIMIT 1"
                ).fetchone()
            if not row:
                return None
            now = time.time()
            self._conn.execute(
                "UPDATE tasks SET status='running', started_at=?, attempts=attempts+1 WHERE id=? AND status='queued'",
                (now, row["id"]),
            )
            self._conn.commit()
            return self.get_task(int(row["id"]))

    def finish_task(self, task_id: int, status: str, result: Any = None, error: str = "") -> None:
        with self._lock:
            self._conn.execute(
                "UPDATE tasks SET status=?, result=?, error=?, finished_at=? WHERE id=?",
                (
                    status,
                    json.dumps(result, ensure_ascii=False) if result is not None else None,
                    error[:2000] if error else None,
                    time.time(),
                    task_id,
                ),
            )
            self._conn.commit()

    def set_task_status(self, task_id: int, status: str, approved: Optional[bool] = None, error: str = "") -> bool:
        with self._lock:
            row = self._conn.execute("SELECT id FROM tasks WHERE id=?", (task_id,)).fetchone()
            if not row:
                return False
            if approved is None:
                self._conn.execute("UPDATE tasks SET status=?, error=? WHERE id=?", (status, error or None, task_id))
            else:
                self._conn.execute(
                    "UPDATE tasks SET status=?, approved=?, error=? WHERE id=?",
                    (status, 1 if approved else 0, error or None, task_id),
                )
            self._conn.commit()
            return True

    def requeue_task(self, task_id: int, error: str = "") -> None:
        with self._lock:
            self._conn.execute(
                "UPDATE tasks SET status='queued', started_at=NULL, error=? WHERE id=?", (error or None, task_id)
            )
            self._conn.commit()

    def tasks_with_status(self, status: str) -> list[dict]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM tasks WHERE status=? ORDER BY id ASC", (status,)).fetchall()
        return [self._task(r) for r in rows]

    def tasks_for_session(self, session_id: str, limit: int = 100) -> list[dict]:
        return self.list_tasks(limit=limit, session_id=session_id)

    def count_active_for_agent(self, agent: str) -> int:
        with self._lock:
            row = self._conn.execute(
                "SELECT COUNT(*) AS n FROM tasks WHERE agent=? AND status IN ('awaiting_approval','queued','running')",
                (agent,),
            ).fetchone()
        return int(row["n"]) if row else 0

    def cancel_queued_for_session(self, session_id: str) -> int:
        with self._lock:
            cur = self._conn.execute(
                "UPDATE tasks SET status='cancelled', error=?, finished_at=? "
                "WHERE session_id=? AND status IN ('queued','awaiting_approval')",
                ("Session stopped; nothing ran", time.time(), session_id),
            )
            self._conn.commit()
            return int(cur.rowcount or 0)

    def _task(self, row: sqlite3.Row) -> dict:
        result = row["result"]
        if result:
            try:
                result = json.loads(result)
            except Exception:
                pass
        keys = row.keys()
        return {
            "id": row["id"],
            "kind": row["kind"],
            "payload": json.loads(row["payload"]),
            "agent": row["agent"],
            "status": row["status"],
            "approved": bool(row["approved"]),
            "attempts": row["attempts"],
            "result": result,
            "error": row["error"] or "",
            "created_at": row["created_at"],
            "started_at": row["started_at"],
            "finished_at": row["finished_at"],
            "session_id": row["session_id"] if "session_id" in keys else None,
        }

    # ---------- sessions (1.25.0) ----------

    def create_session(self, agent: str, owner: str = "owner", meta: Optional[dict] = None) -> dict:
        sid = uuid.uuid4().hex
        now = time.time()
        with self._lock:
            self._conn.execute(
                "INSERT INTO sessions(id,agent,status,owner,created_at,updated_at,last_seen,meta) VALUES(?,?,?,?,?,?,?,?)",
                (sid, agent, "running", owner, now, now, now, json.dumps(meta or {})),
            )
            self._conn.commit()
        return self.get_session(sid) or {}

    def get_session(self, session_id: str) -> Optional[dict]:
        with self._lock:
            row = self._conn.execute("SELECT * FROM sessions WHERE id=?", (session_id,)).fetchone()
        return self._session(row) if row else None

    def list_sessions(self, limit: int = 50, active_only: bool = False) -> list[dict]:
        where = " WHERE status IN ('running','paused')" if active_only else ""
        with self._lock:
            rows = self._conn.execute(
                f"SELECT * FROM sessions{where} ORDER BY created_at DESC LIMIT ?",
                (max(1, min(limit, 200)),),
            ).fetchall()
        return [self._session(r) for r in rows]

    def update_session(self, session_id: str, status: Optional[str] = None, touch: bool = False) -> Optional[dict]:
        now = time.time()
        with self._lock:
            row = self._conn.execute("SELECT id FROM sessions WHERE id=?", (session_id,)).fetchone()
            if not row:
                return None
            if status is not None:
                self._conn.execute(
                    "UPDATE sessions SET status=?, updated_at=?, last_seen=? WHERE id=?", (status, now, now, session_id)
                )
            elif touch:
                self._conn.execute("UPDATE sessions SET last_seen=? WHERE id=?", (now, session_id))
            self._conn.commit()
        return self.get_session(session_id)

    def _session(self, row: sqlite3.Row) -> dict:
        try:
            meta = json.loads(row["meta"]) if row["meta"] else {}
        except Exception:
            meta = {}
        return {
            "id": row["id"],
            "agent": row["agent"],
            "status": row["status"],
            "owner": row["owner"],
            "created_at": row["created_at"],
            "updated_at": row["updated_at"],
            "last_seen": row["last_seen"],
            "meta": meta,
        }

    # ---------- audit ----------

    def add_audit(self, actor: str, action: str, detail: str, ok: bool = True) -> None:
        with self._lock:
            self._conn.execute(
                "INSERT INTO audit(at,actor,action,detail,ok) VALUES(?,?,?,?,?)",
                (time.time(), actor, action, detail[:1000], 1 if ok else 0),
            )
            self._conn.commit()

    def list_audit(self, limit: int = 100) -> list[dict]:
        with self._lock:
            rows = self._conn.execute("SELECT * FROM audit ORDER BY id DESC LIMIT ?", (max(1, min(limit, 500)),)).fetchall()
        return [
            {"id": r["id"], "at": r["at"], "actor": r["actor"], "action": r["action"], "detail": r["detail"], "ok": bool(r["ok"])}
            for r in rows
        ]

    # ---------- kv ----------

    def kv_get(self, key: str, default: str = "") -> str:
        with self._lock:
            row = self._conn.execute("SELECT value FROM kv WHERE key=?", (key,)).fetchone()
        return row["value"] if row else default

    def kv_set(self, key: str, value: str) -> None:
        with self._lock:
            self._conn.execute(
                "INSERT INTO kv(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value", (key, value)
            )
            self._conn.commit()

    def close(self) -> None:
        with self._lock:
            try:
                self._conn.close()
            except Exception:
                pass
