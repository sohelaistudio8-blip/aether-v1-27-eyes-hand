"""Workspace files: safe paths (no escape from the workspace), list, upload, download, delete.

1.25.0: every agent gets its own isolated workspace directory under <workspace>/agents/<agent>/.
An isolated directory is NOT a separate virtual machine: all agents share the one Jarvis computer
(same desktop), but their files, shell cwd and browser context are separated.
"""
from __future__ import annotations

import os
from pathlib import Path
from typing import Optional

from .config import Settings

AGENTS = ("jarvis", "researcher", "developer", "editor", "manager", "munshi", "operator", "qa")
AGENT_SET = set(AGENTS)


class FileError(Exception):
    pass


def normalize_agent(agent: Optional[str]) -> str:
    a = (agent or "jarvis").strip().lower()
    return a if a in AGENT_SET else "jarvis"


def workspace_root(settings: Settings) -> Path:
    root = Path(settings.workspace).resolve()
    root.mkdir(parents=True, exist_ok=True)
    return root


def agent_root(settings: Settings, agent: Optional[str]) -> Path:
    """Isolated folder for one agent: <workspace>/agents/<agent>/."""
    root = workspace_root(settings) / "agents" / normalize_agent(agent)
    root.mkdir(parents=True, exist_ok=True)
    return root


def _root(settings: Settings, root: Optional[Path]) -> Path:
    if root is not None:
        r = Path(root).resolve()
        r.mkdir(parents=True, exist_ok=True)
        return r
    return workspace_root(settings)


def safe_path(settings: Settings, rel: str, root: Optional[Path] = None) -> Path:
    """Resolves a client path inside [root] (the workspace or one agent workspace)."""
    base = _root(settings, root)
    raw = (rel or "").replace("\\", "/").strip()
    if raw.startswith("/") or raw.startswith("~"):
        raise FileError("Path must be relative to the workspace")
    target = (base / raw).resolve()
    try:
        target.relative_to(base)
    except ValueError:
        raise FileError("Path escapes the workspace")
    return target


def agent_safe_path(settings: Settings, agent: Optional[str], rel: str) -> Path:
    return safe_path(settings, rel, root=agent_root(settings, agent))


def list_files(settings: Settings, rel: str = "", root: Optional[Path] = None) -> list[dict]:
    base = _root(settings, root)
    folder = safe_path(settings, rel, root=base)
    if not folder.exists():
        raise FileError("Folder does not exist")
    if not folder.is_dir():
        raise FileError("Not a folder")
    out = []
    for p in sorted(folder.iterdir(), key=lambda x: (not x.is_dir(), x.name.lower())):
        try:
            st = p.stat()
        except Exception:
            continue
        out.append({
            "name": p.name,
            "path": str(p.relative_to(base)).replace(os.sep, "/"),
            "is_dir": p.is_dir(),
            "size": 0 if p.is_dir() else st.st_size,
            "modified": st.st_mtime,
        })
    return out


def save_upload(settings: Settings, rel: str, data: bytes, root: Optional[Path] = None) -> dict:
    max_bytes = settings.max_upload_mb * 1024 * 1024
    if len(data) > max_bytes:
        raise FileError(f"File is larger than the {settings.max_upload_mb} MB limit")
    base = _root(settings, root)
    target = safe_path(settings, rel, root=base)
    if target.exists() and target.is_dir():
        raise FileError("Target is a folder")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(data)
    return {"path": str(target.relative_to(base)).replace(os.sep, "/"), "size": len(data)}


def delete_path(settings: Settings, rel: str, root: Optional[Path] = None) -> dict:
    base = _root(settings, root)
    target = safe_path(settings, rel, root=base)
    if target == base:
        raise FileError("Refusing to delete the workspace root")
    if not target.exists():
        raise FileError("File does not exist")
    if target.is_dir():
        raise FileError("Only files can be deleted here")
    target.unlink()
    return {"deleted": str(target.relative_to(base)).replace(os.sep, "/")}
