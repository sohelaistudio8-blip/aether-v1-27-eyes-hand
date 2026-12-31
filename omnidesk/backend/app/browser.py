"""Browser automation through Playwright (Chromium). Imported lazily; a clear error if missing.

1.25.0: one isolated browser context per agent (own cookies/storage/page) inside the one Chromium
browser. This is a separate browser context, NOT a separate machine.
"""
from __future__ import annotations

import asyncio
from typing import Any

from .config import Settings
from .files import normalize_agent


class BrowserError(Exception):
    pass


class BrowserController:
    """Playwright Chromium controller; one isolated context per agent on the single Jarvis computer."""

    def __init__(self, settings: Settings):
        self.settings = settings
        self._pw = None
        self._browser = None
        self._contexts: dict[str, Any] = {}
        self._pages: dict[str, Any] = {}
        self._lock = asyncio.Lock()

    def available(self) -> bool:
        try:
            import playwright.async_api  # noqa: F401
            return True
        except Exception:
            return False

    async def _launch(self):
        if self._browser is not None:
            return
        try:
            from playwright.async_api import async_playwright
        except Exception as e:  # noqa: BLE001
            raise BrowserError(
                "Playwright is not installed on this backend. Browser control is unavailable (pip install playwright && playwright install chromium)."
            ) from e
        try:
            self._pw = await async_playwright().start()
            import os
            env = {"DISPLAY": self.settings.display} if os.environ.get("DISPLAY") or self.settings.display else {}
            try:
                self._browser = await self._pw.chromium.launch(headless=False, env=env)
            except Exception:
                # No display in this environment: fall back to headless so text tasks still work.
                self._browser = await self._pw.chromium.launch(headless=True)
        except Exception as e:  # noqa: BLE001
            await self.close()
            raise BrowserError(f"Could not start Chromium: {e.__class__.__name__}: {e}") from e

    async def _ensure(self, agent: str = "jarvis"):
        a = normalize_agent(agent)
        if a in self._pages:
            return self._pages[a]
        await self._launch()
        try:
            ctx = await self._browser.new_context(viewport={"width": 1280, "height": 760})
            page = await ctx.new_page()
            self._contexts[a] = ctx
            self._pages[a] = page
            return page
        except Exception as e:  # noqa: BLE001
            await self.close()
            raise BrowserError(f"Could not start Chromium: {e.__class__.__name__}: {e}") from e

    async def run_actions(self, actions: list[dict], agent: str = "jarvis") -> list[dict]:
        """Runs browser actions in the agent's own context and returns one honest result per action."""
        if not isinstance(actions, list) or not actions:
            raise BrowserError("No browser actions given")
        if len(actions) > 25:
            raise BrowserError("Too many browser actions in one task (max 25)")
        a = normalize_agent(agent)
        async with self._lock:
            results: list[dict] = []
            for i, act in enumerate(actions):
                if not isinstance(act, dict):
                    raise BrowserError(f"Action {i + 1} is not an object")
                name = str(act.get("action", "")).strip().lower()
                try:
                    if name == "close":
                        await self._close_context(a)
                        results.append({"action": "close", "agent": a})
                        continue
                    page = await self._ensure(a)
                    if name == "open":
                        url = str(act.get("url", "")).strip()
                        if not (url.startswith("http://") or url.startswith("https://")):
                            raise BrowserError("open needs an http(s) url")
                        await page.goto(url, wait_until="domcontentloaded", timeout=30_000)
                        results.append({"action": "open", "url": url, "title": await page.title(), "agent": a})
                    elif name == "click":
                        sel = str(act.get("selector", "")).strip()
                        if not sel:
                            raise BrowserError("click needs a selector")
                        await page.click(sel, timeout=10_000)
                        results.append({"action": "click", "selector": sel, "agent": a})
                    elif name == "fill":
                        sel = str(act.get("selector", "")).strip()
                        if not sel:
                            raise BrowserError("fill needs a selector")
                        await page.fill(sel, str(act.get("text", "")), timeout=10_000)
                        results.append({"action": "fill", "selector": sel, "agent": a})
                    elif name == "press":
                        key = str(act.get("key", "")).strip() or "Enter"
                        await page.keyboard.press(key)
                        results.append({"action": "press", "key": key, "agent": a})
                    elif name == "text":
                        sel = str(act.get("selector", "body")).strip() or "body"
                        txt = await page.inner_text(sel, timeout=10_000)
                        results.append({"action": "text", "selector": sel, "text": txt[:4000], "agent": a})
                    elif name == "title":
                        results.append({"action": "title", "title": await page.title(), "agent": a})
                    elif name == "wait":
                        ms = int(act.get("ms", 1000))
                        await asyncio.sleep(max(0, min(ms, 15_000)) / 1000.0)
                        results.append({"action": "wait", "ms": ms, "agent": a})
                    elif name == "screenshot":
                        # Handled by the task manager (it saves the JPEG in the agent workspace).
                        results.append({"action": "screenshot", "note": "saved by task manager", "agent": a})
                    else:
                        raise BrowserError(f"Unknown browser action: {name}")
                except BrowserError:
                    raise
                except Exception as e:  # noqa: BLE001
                    raise BrowserError(f"Action {i + 1} ({name}) failed: {e.__class__.__name__}: {str(e)[:200]}") from e
            return results

    async def screenshot(self, agent: str = "jarvis") -> bytes:
        a = normalize_agent(agent)
        async with self._lock:
            page = await self._ensure(a)
            try:
                return await page.screenshot(type="jpeg", quality=self.settings.jpeg_quality)
            except Exception as e:  # noqa: BLE001
                raise BrowserError(f"Browser screenshot failed: {e}") from e

    async def _close_context(self, agent: str) -> None:
        ctx = self._contexts.pop(agent, None)
        self._pages.pop(agent, None)
        try:
            if ctx is not None:
                await ctx.close()
        except Exception:
            pass

    async def close(self) -> None:
        for a in list(self._contexts.keys()):
            await self._close_context(a)
        for obj in (self._browser,):
            try:
                if obj is not None:
                    await obj.close()
            except Exception:
                pass
        try:
            if self._pw is not None:
                await self._pw.stop()
        except Exception:
            pass
        self._pw = self._browser = None
        self._contexts = {}
        self._pages = {}
