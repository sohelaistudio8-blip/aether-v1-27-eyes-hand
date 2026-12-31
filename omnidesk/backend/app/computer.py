"""Virtual computer controller: Xvfb + XFCE + x11vnc + noVNC inside the OMNIDESK container.

The same interface can later be backed by a Docker/per-VM controller (fleet stage);
the Android app and the tasks only talk to [Computer].
"""
from __future__ import annotations

import json
import os
import shutil
import subprocess
import time
from pathlib import Path
from typing import Optional

from .config import Settings
from .store import Store


class ComputerError(Exception):
    pass


class ComputerNotRunning(ComputerError):
    pass


class Computer:
    def start(self) -> dict:
        raise NotImplementedError

    def stop(self) -> dict:
        raise NotImplementedError

    def status(self) -> dict:
        raise NotImplementedError

    def screenshot(self) -> bytes:
        raise NotImplementedError


class LocalComputer(Computer):
    """Runs the desktop session as child processes (started/stopped by the API)."""

    def __init__(self, settings: Settings, store: Store):
        self.settings = settings
        self.store = store
        self._procs: list[subprocess.Popen] = []
        self._started_at: float = 0.0
        self._last_error: str = ""
        try:
            self._started_at = float(store.kv_get("computer_started_at", "0") or 0)
        except Exception:
            self._started_at = 0.0

    def _cmds(self) -> list[tuple[str, list[str], dict]]:
        s = self.settings
        d = s.desktop_commands or {}
        display = s.display
        env = {"DISPLAY": display}
        out: list[tuple[str, list[str], dict]] = []
        out.append(("xvfb", d.get("xvfb", ["Xvfb", display, "-screen", "0", s.screen_size, "-nolisten", "tcp"]), {}))
        out.append(("xfce", d.get("xfce", ["xfce4-session"]), env))
        out.append((
            "x11vnc",
            d.get("x11vnc", ["x11vnc", "-display", display, "-forever", "-shared", "-nopw", "-rfbport", str(s.vnc_port), "-quiet"]),
            {},
        ))
        web_root = d.get("novnc_web", "/usr/share/novnc")
        out.append((
            "novnc",
            d.get("novnc", ["websockify", "--web", web_root, str(s.novnc_port), f"127.0.0.1:{s.vnc_port}"]),
            {},
        ))
        return out

    def start(self) -> dict:
        if self._alive():
            return self.status()
        self._procs = []
        errors = []
        for name, argv, env in self._cmds():
            exe = shutil.which(argv[0])
            if not exe and not Path(argv[0]).exists():
                errors.append(f"{name}: command not found ({argv[0]})")
                continue
            full_env = dict(os.environ)
            full_env.update(env)
            try:
                log = open(Path(self.settings.data_dir) / f"desktop-{name}.log", "ab")
                p = subprocess.Popen(argv, env=full_env, stdout=log, stderr=log, start_new_session=True)
                self._procs.append(p)
            except Exception as e:  # noqa: BLE001
                errors.append(f"{name}: {e.__class__.__name__}: {e}")
        time.sleep(0.8)
        if not self._alive():
            self._last_error = "; ".join(errors) or "desktop processes did not stay alive (Xvfb/XFCE/noVNC missing in this environment)"
            raise ComputerError(self._last_error)
        self._started_at = time.time()
        self.store.kv_set("computer_started_at", str(self._started_at))
        self.store.kv_set("computer_state", "running")
        return self.status()

    def stop(self) -> dict:
        # Stop in reverse order (novnc, x11vnc, xfce, xvfb); the whole process group if possible.
        for p in reversed(self._procs):
            try:
                if p.poll() is None:
                    p.terminate()
            except Exception:
                pass
        deadline = time.time() + 3
        for p in reversed(self._procs):
            try:
                left = max(0.0, deadline - time.time())
                p.wait(timeout=left)
            except Exception:
                try:
                    p.kill()
                except Exception:
                    pass
        self._procs = []
        self._started_at = 0.0
        self.store.kv_set("computer_started_at", "0")
        self.store.kv_set("computer_state", "stopped")
        return self.status()

    def _alive(self) -> bool:
        if not self._procs:
            return False
        first = self._procs[0]
        return first.poll() is None

    def status(self) -> dict:
        running = self._alive()
        return {
            "running": running,
            "display": self.settings.display,
            "screen": self.settings.screen_size,
            "novnc_url": self.settings.public_novnc_url() if running else "",
            "novnc_port": self.settings.novnc_port,
            "started_at": self._started_at if running else 0.0,
            "error": "" if running or not self._last_error else self._last_error,
        }

    def screenshot(self) -> bytes:
        if not self._alive():
            raise ComputerNotRunning("The virtual computer is stopped. Start it first.")
        d = self.settings.desktop_commands or {}
        argv = d.get("screenshot", ["import", "-display", self.settings.display, "-window", "root", "jpg:-"])
        try:
            r = subprocess.run(argv, capture_output=True, timeout=15)
        except FileNotFoundError as e:
            raise ComputerError(f"screenshot tool missing: {e}") from e
        except subprocess.TimeoutExpired as e:
            raise ComputerError("screenshot timed out") from e
        data = r.stdout or b""
        if r.returncode != 0 or len(data) < 4 or data[:2] != b"\xff\xd8":
            err = (r.stderr or b"").decode("utf-8", "replace").strip()[:200]
            raise ComputerError(f"screenshot failed (exit {r.returncode}): {err or 'no JPEG data'}")
        return data
