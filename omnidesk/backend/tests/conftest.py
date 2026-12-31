"""Test fixtures: fake virtual computer + fake browser, no Docker / Playwright needed."""
from __future__ import annotations

import sys
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from app.browser import BrowserController  # noqa: E402
from app.computer import Computer, ComputerNotRunning  # noqa: E402
from app.config import Settings  # noqa: E402
from app.main import create_app  # noqa: E402

# Minimal JPEG header + body (only the magic is checked by tests).
TINY_JPEG = b"\xff\xd8\xff\xe0\x00\x10JFIF\x00\x01\x01\x00\x00\x01\x00\x01\x00\x00\xff\xd9"
TOKEN = "test-secret-token-1234567890"


class FakeComputer(Computer):
    def __init__(self):
        self.running = False
        self.fail_screenshot = False
        self.calls: list[str] = []
        self.frames = 0

    def start(self) -> dict:
        self.running = True
        self.calls.append("start")
        return self.status()

    def stop(self) -> dict:
        self.running = False
        self.calls.append("stop")
        return self.status()

    def status(self) -> dict:
        return {
            "running": self.running,
            "display": ":1",
            "screen": "1280x800x24",
            "novnc_url": "/novnc/vnc.html?autoconnect=true&resize=scale" if self.running else "",
            "novnc_port": 6080,
            "started_at": 1234.0 if self.running else 0.0,
            "error": "",
        }

    def screenshot(self) -> bytes:
        if not self.running:
            raise ComputerNotRunning("The virtual computer is stopped. Start it first.")
        if self.fail_screenshot:
            raise RuntimeError("screenshot failed")
        self.frames += 1
        return TINY_JPEG + bytes([self.frames % 256])


class FakeBrowser(BrowserController):
    def __init__(self, settings):
        super().__init__(settings)
        self.actions_seen: list[dict] = []
        self.agents_seen: list[str] = []
        self.fail = False

    def available(self) -> bool:
        return True

    async def run_actions(self, actions: list[dict], agent: str = "jarvis") -> list[dict]:
        if self.fail:
            raise RuntimeError("Browser exploded")
        if not actions:
            raise ValueError("No browser actions given")
        self.actions_seen.extend(actions)
        self.agents_seen.append(agent)
        out = []
        for a in actions:
            out.append({"action": a.get("action", "?"), "ok": True})
        return out

    async def screenshot(self, agent: str = "jarvis") -> bytes:
        self.agents_seen.append("screenshot:" + agent)
        return TINY_JPEG

    async def close(self) -> None:
        return None


@pytest.fixture()
def settings(tmp_path):
    return Settings(
        token=TOKEN,
        data_dir=str(tmp_path / "data"),
        workspace=str(tmp_path / "workspace"),
        require_https_remote=True,
        require_approval=True,
        shell_timeout_sec=5,
        stream_fps=5.0,
        agent_max_pending=20,
    )


@pytest.fixture()
def fake_computer():
    return FakeComputer()


@pytest.fixture()
def fake_browser(settings):
    return FakeBrowser(settings)


@pytest.fixture()
def app(settings, fake_computer, fake_browser):
    return create_app(settings=settings, computer=fake_computer, browser=fake_browser, start_worker=True)


@pytest.fixture()
def client(app):
    with TestClient(app) as c:
        yield c


@pytest.fixture()
def auth_headers():
    return {"Authorization": f"Bearer {TOKEN}"}
