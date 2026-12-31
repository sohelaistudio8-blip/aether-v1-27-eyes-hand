"""OMNIDESK backend settings. Everything comes from the environment; nothing is hardcoded."""
from __future__ import annotations

import os
from dataclasses import dataclass, field
from pathlib import Path


def _env_bool(name: str, default: bool) -> bool:
    raw = os.environ.get(name)
    if raw is None:
        return default
    return raw.strip().lower() in ("1", "true", "yes", "on")


@dataclass
class Settings:
    # Auth: one shared secret token (set OMNIDESK_TOKEN). Empty token = backend refuses to start.
    token: str = ""
    # Local first, cloud ready. Remote hosts must use HTTPS unless explicitly allowed.
    require_https_remote: bool = True
    allow_insecure_remote: bool = False
    # Data (SQLite db, tasks, audit) and the user workspace for files / terminal.
    data_dir: str = "/data"
    workspace: str = "/workspace"
    # Desktop (Xvfb + XFCE + x11vnc + noVNC) inside the container.
    display: str = ":1"
    screen_size: str = "1280x800x24"
    vnc_port: int = 5900
    novnc_port: int = 6080
    desktop_commands: dict = field(default_factory=dict)
    # Screen streaming.
    stream_fps: float = 1.0
    jpeg_quality: int = 60
    # Limits.
    max_upload_mb: int = 25
    shell_timeout_sec: int = 30
    shell_enabled: bool = True
    # 1.25.0: per-agent resource limits (bounded queue per agent, bounded output).
    agent_max_pending: int = 20
    # Tasks need approved=true for sensitive kinds when this is on.
    require_approval: bool = True
    task_max_attempts: int = 3
    autostart_desktop: bool = False
    version: str = "1.25.0"

    @classmethod
    def from_env(cls) -> "Settings":
        s = cls(
            token=os.environ.get("OMNIDESK_TOKEN", "").strip(),
            require_https_remote=_env_bool("OMNIDESK_REQUIRE_HTTPS", True),
            allow_insecure_remote=_env_bool("OMNIDESK_ALLOW_INSECURE_REMOTE", False),
            data_dir=os.environ.get("OMNIDESK_DATA_DIR", "/data"),
            workspace=os.environ.get("OMNIDESK_WORKSPACE", "/workspace"),
            display=os.environ.get("OMNIDESK_DISPLAY", ":1"),
            screen_size=os.environ.get("OMNIDESK_SCREEN_SIZE", "1280x800x24"),
            vnc_port=int(os.environ.get("OMNIDESK_VNC_PORT", "5900")),
            novnc_port=int(os.environ.get("OMNIDESK_NOVNC_PORT", "6080")),
            stream_fps=float(os.environ.get("OMNIDESK_STREAM_FPS", "1.0")),
            jpeg_quality=int(os.environ.get("OMNIDESK_JPEG_QUALITY", "60")),
            max_upload_mb=int(os.environ.get("OMNIDESK_MAX_UPLOAD_MB", "25")),
            shell_timeout_sec=int(os.environ.get("OMNIDESK_SHELL_TIMEOUT_SEC", "30")),
            shell_enabled=_env_bool("OMNIDESK_SHELL_ENABLED", True),
            agent_max_pending=int(os.environ.get("OMNIDESK_AGENT_MAX_PENDING", "20")),
            require_approval=_env_bool("OMNIDESK_REQUIRE_APPROVAL", True),
            task_max_attempts=int(os.environ.get("OMNIDESK_TASK_MAX_ATTEMPTS", "3")),
            autostart_desktop=_env_bool("OMNIDESK_AUTOSTART", False),
        )
        return s

    @property
    def db_path(self) -> str:
        return str(Path(self.data_dir) / "omnidesk.db")

    def public_novnc_url(self) -> str:
        """Relative noVNC path; the Android client joins it to the server URL it was configured with."""
        return "/novnc/vnc.html?autoconnect=true&resize=scale"
