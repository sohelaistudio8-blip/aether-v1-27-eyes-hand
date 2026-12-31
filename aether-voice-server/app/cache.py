"""Persistent audio cache: SQLite index + WAV files on disk, LRU eviction."""
from __future__ import annotations

import hashlib
import sqlite3
import threading
import time
from pathlib import Path


class AudioCache:
    def __init__(self, data_dir: Path, max_mb: int):
        self.dir = data_dir / "cache"
        self.dir.mkdir(parents=True, exist_ok=True)
        self.max_bytes = max(0, max_mb) * 1024 * 1024
        self._lock = threading.Lock()
        self._conn = sqlite3.connect(str(data_dir / "voice.db"), check_same_thread=False, timeout=30)
        self._conn.execute(
            """CREATE TABLE IF NOT EXISTS cache (
                key TEXT PRIMARY KEY, file TEXT NOT NULL, engine TEXT NOT NULL,
                voice TEXT NOT NULL, sample_rate INTEGER NOT NULL, size INTEGER NOT NULL,
                created_at REAL NOT NULL, last_used REAL NOT NULL, hits INTEGER NOT NULL DEFAULT 0
            )"""
        )
        self._conn.commit()

    @staticmethod
    def make_key(profile: str, engine: str, voice: str, lang: str, speed: float, text: str) -> str:
        raw = f"{profile}|{engine}|{voice}|{lang}|{speed:.2f}|{text}".encode("utf-8")
        return hashlib.sha256(raw).hexdigest()

    def get(self, key: str) -> dict | None:
        with self._lock:
            row = self._conn.execute(
                "SELECT file, engine, voice, sample_rate, size FROM cache WHERE key=?", (key,)
            ).fetchone()
            if not row:
                return None
            path = self.dir / row[0]
            if not path.is_file():
                self._conn.execute("DELETE FROM cache WHERE key=?", (key,))
                self._conn.commit()
                return None
            self._conn.execute(
                "UPDATE cache SET last_used=?, hits=hits+1 WHERE key=?", (time.time(), key)
            )
            self._conn.commit()
            return {
                "path": path,
                "engine": row[1],
                "voice": row[2],
                "sample_rate": row[3],
                "size": row[4],
            }

    def put(self, key: str, wav: bytes, engine: str, voice: str, sample_rate: int) -> None:
        if self.max_bytes <= 0:
            return
        fname = f"{key}.wav"
        path = self.dir / fname
        import uuid as _uuid
        tmp = path.with_suffix("." + _uuid.uuid4().hex + ".tmp")
        tmp.write_bytes(wav)
        tmp.replace(path)
        now = time.time()
        with self._lock:
            self._conn.execute(
                """INSERT OR REPLACE INTO cache
                   (key, file, engine, voice, sample_rate, size, created_at, last_used, hits)
                   VALUES (?,?,?,?,?,?,?,?,0)""",
                (key, fname, engine, voice, sample_rate, len(wav), now, now),
            )
            self._conn.commit()
            self._evict_locked()

    def _evict_locked(self) -> None:
        total = self._conn.execute("SELECT COALESCE(SUM(size),0) FROM cache").fetchone()[0]
        if total <= self.max_bytes:
            return
        rows = self._conn.execute("SELECT key, file, size FROM cache ORDER BY last_used ASC").fetchall()
        for key, fname, size in rows:
            if total <= self.max_bytes:
                break
            try:
                (self.dir / fname).unlink(missing_ok=True)
            except OSError:
                pass
            self._conn.execute("DELETE FROM cache WHERE key=?", (key,))
            total -= size
        self._conn.commit()

    def stats(self) -> dict:
        with self._lock:
            row = self._conn.execute(
                "SELECT COUNT(*), COALESCE(SUM(size),0), COALESCE(SUM(hits),0) FROM cache"
            ).fetchone()
        return {
            "entries": row[0],
            "bytes": row[1],
            "hits": row[2],
            "max_bytes": self.max_bytes,
        }

    def close(self) -> None:
        with self._lock:
            self._conn.close()
