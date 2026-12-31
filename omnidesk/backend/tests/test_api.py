"""OMNIDESK backend tests (run without Docker or a real desktop)."""
from __future__ import annotations

import asyncio
import time

import pytest
from fastapi import HTTPException
from starlette.websockets import WebSocketDisconnect

from app.auth import check_transport, token_ok
from app.config import Settings
from app.store import Store
from app.tasks import TaskManager
from tests.conftest import TINY_JPEG, TOKEN


def wait_task(client, headers, task_id, statuses=("done", "failed", "cancelled"), timeout=8.0):
    end = time.time() + timeout
    last = None
    while time.time() < end:
        r = client.get(f"/api/tasks/{task_id}", headers=headers)
        assert r.status_code == 200
        last = r.json()["task"]
        if last["status"] in statuses:
            return last
        time.sleep(0.05)
    raise AssertionError(f"task did not reach {statuses}: {last}")


# ---------- auth / transport ----------

def test_health_is_public_and_api_needs_token(client):
    r = client.get("/health")
    assert r.status_code == 200
    assert r.json()["status"] == "ok" and r.json()["service"] == "omnidesk"

    assert client.get("/api/status").status_code == 401
    assert client.get("/api/status", headers={"Authorization": "Bearer wrong"}).status_code == 401
    assert client.get("/api/status", headers={"Authorization": "Bearer " + TOKEN}).status_code == 200


def test_token_compare_and_https_rule():
    assert token_ok("abc", "abc")
    assert not token_ok("abc", "abd")
    assert not token_ok("abc", None)
    assert not token_ok("", "abc")

    s = Settings(token="x", require_https_remote=True)
    # Local loopback may use http.
    check_transport(s, "127.0.0.1", False)
    check_transport(s, "localhost", False)
    check_transport(s, "testclient", False)
    # Remote over http is refused...
    with pytest.raises(HTTPException) as e:
        check_transport(s, "203.0.113.10", False)
    assert e.value.status_code == 403
    # ...unless HTTPS (direct or via proxy) or explicitly allowed.
    check_transport(s, "203.0.113.10", True)
    check_transport(Settings(token="x", require_https_remote=True, allow_insecure_remote=True), "203.0.113.10", False)
    check_transport(Settings(token="x", require_https_remote=False), "203.0.113.10", False)


def test_no_token_refuses_to_start(tmp_path):
    with pytest.raises(RuntimeError):
        from app.main import create_app
        create_app(settings=Settings(token="", data_dir=str(tmp_path / "d"), workspace=str(tmp_path / "w")))


# ---------- computer ----------

def test_computer_start_stop_and_screenshot(client, auth_headers, fake_computer):
    st = client.get("/api/status", headers=auth_headers).json()
    assert st["mode"] == "single-computer"
    assert st["computer"]["running"] is False
    assert st["capabilities"]["playwright"] is True
    assert st["desktop_url"].startswith("/novnc/")

    # Screenshot while stopped -> honest 503.
    r = client.get("/api/computer/screenshot", headers=auth_headers)
    assert r.status_code == 503

    r = client.post("/api/computer/start", headers=auth_headers)
    assert r.status_code == 200
    assert r.json()["computer"]["running"] is True
    assert fake_computer.calls == ["start"]

    r = client.get("/api/computer/screenshot", headers=auth_headers)
    assert r.status_code == 200
    assert r.headers["content-type"] == "image/jpeg"
    assert r.content.startswith(b"\xff\xd8") and r.content[: len(TINY_JPEG)] == TINY_JPEG

    r = client.post("/api/computer/stop", headers=auth_headers)
    assert r.status_code == 200 and r.json()["computer"]["running"] is False
    assert client.get("/api/computer/screenshot", headers=auth_headers).status_code == 503

    audit = client.get("/api/audit", headers=auth_headers).json()["entries"]
    actions = [e["action"] for e in audit]
    assert "computer.start" in actions and "computer.stop" in actions


def test_screen_websocket_streams_frames_and_needs_token(client, auth_headers, fake_computer):
    client.post("/api/computer/start", headers=auth_headers)
    with client.websocket_connect("/ws/screen?token=" + TOKEN) as ws:
        frame = ws.receive_bytes()
        assert frame.startswith(b"\xff\xd8")
        frame2 = ws.receive_bytes()
        assert frame2.startswith(b"\xff\xd8")
    # Wrong token: connection is closed.
    with pytest.raises(WebSocketDisconnect):
        with client.websocket_connect("/ws/screen?token=wrong") as ws:
            ws.receive_bytes()


# ---------- tasks / approval ----------

def test_shell_task_needs_approval_then_runs(client, auth_headers):
    r = client.post("/api/tasks", headers=auth_headers, json={"kind": "shell", "payload": {"command": "echo hello-omnidesk"}})
    assert r.status_code == 202
    t = r.json()["task"]
    assert t["status"] == "awaiting_approval" and t["approved"] is False
    # It must not run before approval.
    time.sleep(0.3)
    assert client.get(f"/api/tasks/{t['id']}", headers=auth_headers).json()["task"]["status"] == "awaiting_approval"

    r = client.post(f"/api/tasks/{t['id']}/approve", headers=auth_headers, json={"approved": True})
    assert r.status_code == 200
    done = wait_task(client, auth_headers, t["id"])
    assert done["status"] == "done", done
    assert done["result"]["exit_code"] == 0
    assert "hello-omnidesk" in done["result"]["stdout"]
    assert done["attempts"] == 1
    assert done["agent"] == "jarvis"


def test_failed_shell_is_reported_honestly(client, auth_headers):
    r = client.post(
        "/api/tasks", headers=auth_headers,
        json={"kind": "shell", "payload": {"command": "echo oops >&2; exit 3"}, "approved": True},
    )
    assert r.status_code == 201
    t = r.json()["task"]
    assert t["status"] == "queued" and t["approved"] is True
    done = wait_task(client, auth_headers, t["id"])
    assert done["status"] == "failed"
    assert "exit" in done["error"].lower() and "3" in done["error"]
    assert done["result"] is None


def test_task_can_be_rejected_and_cancelled(client, auth_headers):
    r = client.post("/api/tasks", headers=auth_headers, json={"kind": "shell", "payload": {"command": "echo nope"}})
    tid = r.json()["task"]["id"]
    r = client.post(f"/api/tasks/{tid}/approve", headers=auth_headers, json={"approved": False})
    assert r.json()["task"]["status"] == "cancelled"
    # 1.25.0: cancelling an already finished/cancelled task is an honest 409, not a fake 200.
    assert client.post(f"/api/tasks/{tid}/cancel", headers=auth_headers).status_code == 409
    assert client.get("/api/tasks/99999", headers=auth_headers).status_code == 404


def test_terminal_and_browser_shortcuts_always_wait_for_approval(client, auth_headers, fake_browser):
    r = client.post("/api/terminal", headers=auth_headers, json={"command": "echo terminal", "approved": True})
    assert r.status_code == 202
    t = r.json()["task"]
    # Even if the client sent approved=true, the shortcut queues it for explicit approval.
    assert t["kind"] == "shell" and t["status"] == "awaiting_approval"
    client.post(f"/api/tasks/{t['id']}/approve", headers=auth_headers, json={"approved": True})
    done = wait_task(client, auth_headers, t["id"])
    assert done["status"] == "done" and "terminal" in done["result"]["stdout"]

    r = client.post("/api/browser", headers=auth_headers, json={"actions": [{"action": "open", "url": "https://example.com"}, {"action": "screenshot"}], "approved": True})
    assert r.status_code == 202
    tb = r.json()["task"]
    assert tb["kind"] == "browser" and tb["status"] == "awaiting_approval"
    client.post(f"/api/tasks/{tb['id']}/approve", headers=auth_headers, json={"approved": True})
    bdone = wait_task(client, auth_headers, tb["id"])
    assert bdone["status"] == "done", bdone
    assert len(fake_browser.actions_seen) == 2
    # 1.25.0: every agent writes into its own isolated workspace folder.
    assert bdone["result"]["screenshot"].startswith("agents/jarvis/screenshots/browser-")
    assert "jarvis" in fake_browser.agents_seen


def test_browser_failure_is_failed_not_faked(client, auth_headers, fake_browser):
    fake_browser.fail = True
    r = client.post(
        "/api/tasks", headers=auth_headers,
        json={"kind": "browser", "payload": {"actions": [{"action": "open", "url": "https://example.com"}]}, "approved": True},
    )
    done = wait_task(client, auth_headers, r.json()["task"]["id"])
    assert done["status"] == "failed"
    assert "Browser exploded" in done["error"]


def test_screenshot_task_and_unknown_kind(client, auth_headers, fake_computer):
    client.post("/api/computer/start", headers=auth_headers)
    r = client.post("/api/tasks", headers=auth_headers, json={"kind": "screenshot", "payload": {}})
    assert r.status_code == 201
    t = r.json()["task"]
    assert t["status"] == "queued"
    done = wait_task(client, auth_headers, t["id"])
    assert done["status"] == "done", done
    assert done["result"]["path"].startswith("agents/jarvis/screenshots/screen-")
    assert done["result"]["bytes"] >= len(TINY_JPEG)
    # The file is really in the jarvis agent workspace.
    files = client.get("/api/files", headers=auth_headers, params={"path": "screenshots", "agent": "jarvis"}).json()["files"]
    assert any(f["name"] == done["result"]["path"].split("/")[-1] for f in files)

    r = client.post("/api/tasks", headers=auth_headers, json={"kind": "format-disk", "payload": {}})
    assert r.status_code == 400
    r = client.post("/api/tasks", headers=auth_headers, json={"kind": "shell", "payload": {}})
    assert r.status_code == 400
    # Unknown agent falls back to jarvis.
    r = client.post("/api/tasks", headers=auth_headers, json={"kind": "shell", "payload": {"command": "echo x"}, "agent": "hacker"})
    assert r.json()["task"]["agent"] == "jarvis"


# ---------- files ----------

def test_files_upload_list_download_and_escape_blocked(client, auth_headers, tmp_path):
    # 1.25.0: files in an agent workspace (jarvis is the default agent for delete).
    r = client.post("/api/files/upload", headers=auth_headers, params={"path": "notes/hello.txt", "agent": "jarvis"}, files={"file": ("hello.txt", b"hi omnidesk", "text/plain")})
    assert r.status_code == 200
    assert r.json()["file"]["size"] == 11

    r = client.get("/api/files", headers=auth_headers, params={"path": "notes", "agent": "jarvis"})
    assert [f["name"] for f in r.json()["files"]] == ["hello.txt"]

    r = client.get("/api/files/download", headers=auth_headers, params={"path": "notes/hello.txt", "agent": "jarvis"})
    assert r.status_code == 200 and r.content == b"hi omnidesk"

    # Shared root workspace still works when no agent is given.
    r = client.post("/api/files/upload", headers=auth_headers, params={"path": "shared/hello.txt"}, files={"file": ("hello.txt", b"shared", "text/plain")})
    assert r.status_code == 200

    # Path escape and absolute paths are blocked (agent workspace and shared workspace).
    for bad in ("../outside.txt", "notes/../../outside.txt", "/etc/passwd"):
        for extra in ({}, {"agent": "jarvis"}):
            r = client.post("/api/files/upload", headers=auth_headers, params={"path": bad, **extra}, files={"file": ("x", b"x", "text/plain")})
            assert r.status_code == 400, bad
            r = client.get("/api/files/download", headers=auth_headers, params={"path": bad, **extra})
            assert r.status_code == 400, bad

    assert client.get("/api/files/download", headers=auth_headers, params={"path": "missing.txt", "agent": "jarvis"}).status_code == 404

    # Delete goes through the task queue and needs approval.
    r = client.post("/api/files/delete", headers=auth_headers, json={"path": "notes/hello.txt", "agent": "jarvis"})
    assert r.status_code == 202
    t = r.json()["task"]
    assert t["status"] == "awaiting_approval"
    client.post(f"/api/tasks/{t['id']}/approve", headers=auth_headers, json={"approved": True})
    done = wait_task(client, auth_headers, t["id"])
    assert done["status"] == "done" and done["result"]["deleted"] == "notes/hello.txt"
    assert client.get("/api/files/download", headers=auth_headers, params={"path": "notes/hello.txt", "agent": "jarvis"}).status_code == 404


# ---------- recovery (app closed / backend restarted mid-task) ----------

def test_recovery_requeues_interrupted_task_and_respects_max_attempts(settings, fake_computer, fake_browser):
    store = Store(settings.db_path)
    # Simulate a task that was running when the backend died (2 attempts used).
    tid = store.create_task("shell", {"command": "echo recovered"}, "jarvis", "queued", approved=True)
    store.pop_next_queued()  # now running, attempts=1
    running = store.get_task(tid)
    assert running["status"] == "running" and running["attempts"] == 1
    # A second task already used all attempts.
    tid2 = store.create_task("shell", {"command": "echo dead"}, "jarvis", "queued", approved=True)
    store.pop_next_queued()
    store.pop_next_queued() if False else None
    # force attempts to max for the second task
    with store._lock:  # noqa: SLF001 - test setup
        store._conn.execute("UPDATE tasks SET attempts=? WHERE id=?", (settings.task_max_attempts, tid2))
        store._conn.commit()
    store.add_audit("test", "setup", "two interrupted tasks")

    # Restart: create a new app on the same data dir -> recovery runs in lifespan.
    from fastapi.testclient import TestClient
    from app.main import create_app
    app2 = create_app(settings=settings, computer=fake_computer, browser=fake_browser, start_worker=True)
    with TestClient(app2) as c2:
        headers = {"Authorization": f"Bearer {TOKEN}"}
        # First task was requeued and then executed by the worker.
        done = wait_task(c2, headers, tid)
        assert done["status"] == "done" and "recovered" in done["result"]["stdout"]
        assert done["attempts"] == 2
        # Second task was not retried again: failed honestly.
        dead = c2.get(f"/api/tasks/{tid2}", headers=headers).json()["task"]
        assert dead["status"] == "failed"
        assert "Interrupted too many times" in dead["error"]
        # Audit has the recovery line.
        actions = [e["action"] for e in c2.get("/api/audit", headers=headers).json()["entries"]]
        assert "task.recovery" in actions


def test_task_manager_direct_errors(settings, fake_computer, fake_browser):
    store = Store(settings.db_path)
    tm = TaskManager(settings, store, fake_computer, fake_browser)
    # Screenshot while the computer is stopped fails honestly.
    t = tm.enqueue("screenshot", {})
    asyncio.run(tm.run_once())
    done = store.get_task(t["id"])
    assert done["status"] == "failed" and "stopped" in done["error"].lower()
    # Shell timeout is bounded.
    small = Settings(token="x", data_dir=settings.data_dir, workspace=settings.workspace, shell_timeout_sec=1)
    tm2 = TaskManager(small, store, fake_computer, fake_browser)
    t2 = tm2.enqueue("shell", {"command": "sleep 5"}, approved=True)
    asyncio.run(tm2.run_once())
    done2 = store.get_task(t2["id"])
    assert done2["status"] == "failed" and "timed out" in done2["error"].lower()
    # Shell disabled.
    off = Settings(token="x", data_dir=settings.data_dir, workspace=settings.workspace, shell_enabled=False)
    tm3 = TaskManager(off, store, fake_computer, fake_browser)
    t3 = tm3.enqueue("shell", {"command": "echo no"}, approved=True)
    asyncio.run(tm3.run_once())
    assert store.get_task(t3["id"])["status"] == "failed"
    # cwd escape refused.
    t4 = tm2.enqueue("shell", {"command": "echo x", "cwd": "../"}, approved=True)
    asyncio.run(tm2.run_once())
    assert store.get_task(t4["id"])["status"] == "failed"
    store.close()


# ---------- 1.25.0: sessions, isolated agent workspaces, cancellation ----------

def test_agent_workspaces_are_isolated(client, auth_headers):
    # Shell runs inside the agent's own folder (pwd shows the real isolated path).
    r1 = client.post("/api/tasks", headers=auth_headers, json={
        "kind": "shell", "payload": {"command": "pwd"}, "agent": "researcher", "approved": True})
    r2 = client.post("/api/tasks", headers=auth_headers, json={
        "kind": "shell", "payload": {"command": "pwd"}, "agent": "developer", "approved": True})
    d1 = wait_task(client, auth_headers, r1.json()["task"]["id"])
    d2 = wait_task(client, auth_headers, r2.json()["task"]["id"])
    assert d1["status"] == "done" and d2["status"] == "done"
    assert "agents/researcher" in d1["result"]["stdout"] and "agents/developer" not in d1["result"]["stdout"]
    assert "agents/developer" in d2["result"]["stdout"]
    assert d1["result"]["agent"] == "researcher" and d1["result"]["agent_workspace"] == "agents/researcher"

    # Files belong to one agent only.
    up = client.post("/api/files/upload", headers=auth_headers, params={"path": "notes/plan.txt", "agent": "researcher"},
                     files={"file": ("plan.txt", b"researcher secret", "text/plain")})
    assert up.status_code == 200
    mine = client.get("/api/files/download", headers=auth_headers, params={"path": "notes/plan.txt", "agent": "researcher"})
    assert mine.status_code == 200 and mine.content == b"researcher secret"
    other = client.get("/api/files/download", headers=auth_headers, params={"path": "notes/plan.txt", "agent": "developer"})
    assert other.status_code == 404
    dev_list = client.get("/api/files", headers=auth_headers, params={"path": "notes", "agent": "developer"})
    assert dev_list.status_code == 400  # folder does not exist in the developer workspace yet
    # Escape attempts and unknown agents are refused.
    bad = client.post("/api/files/upload", headers=auth_headers, params={"path": "../../escape.txt", "agent": "researcher"},
                      files={"file": ("x", b"x", "text/plain")})
    assert bad.status_code == 400
    assert client.get("/api/files", headers=auth_headers, params={"agent": "hacker"}).status_code == 400
    # Shell cwd cannot leave the agent workspace.
    esc = client.post("/api/tasks", headers=auth_headers, json={
        "kind": "shell", "payload": {"command": "echo x", "cwd": "../../../"}, "agent": "researcher", "approved": True})
    de = wait_task(client, auth_headers, esc.json()["task"]["id"])
    assert de["status"] == "failed"

    # Delete is scoped: deleting in the wrong agent fails, the right agent succeeds.
    wrong = client.post("/api/files/delete", headers=auth_headers, json={"path": "notes/plan.txt", "agent": "developer"})
    client.post(f"/api/tasks/{wrong.json()['task']['id']}/approve", headers=auth_headers, json={"approved": True})
    dw = wait_task(client, auth_headers, wrong.json()["task"]["id"])
    assert dw["status"] == "failed"
    right = client.post("/api/files/delete", headers=auth_headers, json={"path": "notes/plan.txt", "agent": "researcher"})
    client.post(f"/api/tasks/{right.json()['task']['id']}/approve", headers=auth_headers, json={"approved": True})
    dr = wait_task(client, auth_headers, right.json()["task"]["id"])
    assert dr["status"] == "done" and dr["result"]["deleted"] == "notes/plan.txt"
    assert client.get("/api/files/download", headers=auth_headers,
                      params={"path": "notes/plan.txt", "agent": "researcher"}).status_code == 404


def test_per_agent_browser_contexts_are_separate(client, auth_headers, fake_browser):
    for agent in ("researcher", "editor"):
        r = client.post("/api/tasks", headers=auth_headers, json={
            "kind": "browser", "agent": agent, "approved": True,
            "payload": {"actions": [{"action": "open", "url": "https://example.com"}, {"action": "screenshot"}]}})
        done = wait_task(client, auth_headers, r.json()["task"]["id"])
        assert done["status"] == "done", done
        assert done["result"]["agent"] == agent
        assert done["result"]["screenshot"].startswith(f"agents/{agent}/screenshots/browser-")
        assert done["result"]["actions"][0]["agent"] == agent
    assert "researcher" in fake_browser.agents_seen and "editor" in fake_browser.agents_seen
    assert "screenshot:researcher" in fake_browser.agents_seen and "screenshot:editor" in fake_browser.agents_seen


def test_session_lifecycle_task_binding_pause_resume_stop(client, auth_headers):
    r = client.post("/api/sessions", headers=auth_headers, json={"agent": "researcher"})
    assert r.status_code == 201
    s = r.json()["session"]
    sid = s["id"]
    assert s["agent"] == "researcher" and s["status"] == "running" and sid
    assert any(x["id"] == sid for x in client.get("/api/sessions", headers=auth_headers).json()["sessions"])
    assert client.get("/api/sessions/" + sid, headers=auth_headers).json()["session"]["status"] == "running"
    assert client.post("/api/sessions/" + sid + "/heartbeat", headers=auth_headers).status_code == 200
    assert client.get("/api/sessions/does-not-exist", headers=auth_headers).status_code == 404
    assert client.post("/api/sessions", headers=auth_headers, json={"agent": "hacker"}).status_code == 400

    # A task tied to the session runs as the session's agent (agent field in the body is ignored).
    r = client.post("/api/tasks", headers=auth_headers, json={
        "kind": "shell", "payload": {"command": "echo bound"}, "agent": "jarvis", "approved": True, "session_id": sid})
    assert r.status_code == 201
    t = r.json()["task"]
    assert t["session_id"] == sid and t["agent"] == "researcher"
    done = wait_task(client, auth_headers, t["id"])
    assert done["status"] == "done" and "bound" in done["result"]["stdout"]

    # Logs list the session's tasks and audit trail.
    logs = client.get(f"/api/sessions/{sid}/logs", headers=auth_headers).json()
    assert logs["session"]["id"] == sid
    assert any(x["id"] == t["id"] for x in logs["tasks"])
    assert any(sid in str(e.get("detail", "")) for e in logs["audit"])

    # Pause: the agent's queued task does not run, but another agent's task still runs.
    paused = client.post(f"/api/sessions/{sid}/pause", headers=auth_headers)
    assert paused.json()["session"]["status"] == "paused"
    assert "researcher" in paused.json()["paused_agents"]
    r1 = client.post("/api/tasks", headers=auth_headers, json={
        "kind": "shell", "payload": {"command": "echo paused-one"}, "approved": True, "session_id": sid})
    t1 = r1.json()["task"]
    r2 = client.post("/api/tasks", headers=auth_headers, json={
        "kind": "shell", "payload": {"command": "echo other-agent"}, "agent": "editor", "approved": True})
    t2 = r2.json()["task"]
    d2 = wait_task(client, auth_headers, t2["id"])
    assert d2["status"] == "done" and "other-agent" in d2["result"]["stdout"]
    time.sleep(0.3)
    assert client.get(f"/api/tasks/{t1['id']}", headers=auth_headers).json()["task"]["status"] == "queued"

    # Resume: the paused task runs.
    resumed = client.post(f"/api/sessions/{sid}/resume", headers=auth_headers)
    assert resumed.json()["session"]["status"] == "running"
    d1 = wait_task(client, auth_headers, t1["id"])
    assert d1["status"] == "done" and "paused-one" in d1["result"]["stdout"]

    # Stop: pause first so the queued task is still waiting, then stop cancels it and refuses new tasks.
    client.post(f"/api/sessions/{sid}/pause", headers=auth_headers)
    rq = client.post("/api/tasks", headers=auth_headers, json={
        "kind": "shell", "payload": {"command": "echo queued-at-stop"}, "approved": True, "session_id": sid})
    tq = rq.json()["task"]
    stopped = client.post(f"/api/sessions/{sid}/stop", headers=auth_headers)
    assert stopped.json()["session"]["status"] == "stopped"
    assert stopped.json()["cancelled_tasks"] >= 1
    assert client.get(f"/api/tasks/{tq['id']}", headers=auth_headers).json()["task"]["status"] == "cancelled"
    late = client.post("/api/tasks", headers=auth_headers, json={
        "kind": "shell", "payload": {"command": "echo late"}, "approved": True, "session_id": sid})
    assert late.status_code == 400
    assert client.post(f"/api/sessions/{sid}/pause", headers=auth_headers).status_code == 409


def test_running_shell_task_can_be_cancelled(client, auth_headers):
    r = client.post("/api/tasks", headers=auth_headers, json={
        "kind": "shell", "payload": {"command": "sleep 20", "timeout_sec": 60}, "approved": True})
    tid = r.json()["task"]["id"]
    wait_task(client, auth_headers, tid, statuses=("running",))
    c = client.post(f"/api/tasks/{tid}/cancel", headers=auth_headers)
    assert c.status_code == 200
    done = wait_task(client, auth_headers, tid, statuses=("cancelled", "failed", "done"), timeout=6)
    assert done["status"] == "cancelled", done
    assert "Cancelled" in done["error"]
    # A finished task cannot be cancelled again.
    assert client.post(f"/api/tasks/{tid}/cancel", headers=auth_headers).status_code == 409


def test_agent_queue_limit_is_enforced(settings, fake_computer, fake_browser):
    from dataclasses import replace
    from fastapi.testclient import TestClient
    from app.main import create_app
    s = replace(settings, agent_max_pending=2)
    app2 = create_app(settings=s, computer=fake_computer, browser=fake_browser, start_worker=False)
    headers = {"Authorization": f"Bearer {TOKEN}"}
    with TestClient(app2) as c:
        for i in range(2):
            r = c.post("/api/tasks", headers=headers, json={"kind": "shell", "payload": {"command": f"echo {i}"}, "agent": "editor"})
            assert r.status_code == 202
        over = c.post("/api/tasks", headers=headers, json={"kind": "shell", "payload": {"command": "echo over"}, "agent": "editor"})
        assert over.status_code == 400 and "active tasks" in over.json()["detail"]
        # Another agent still has room.
        other = c.post("/api/tasks", headers=headers, json={"kind": "shell", "payload": {"command": "echo ok"}, "agent": "qa"})
        assert other.status_code == 202


def test_ws_control_needs_token_and_runs_session_commands(client, auth_headers):
    sid = client.post("/api/sessions", headers=auth_headers, json={"agent": "developer"}).json()["session"]["id"]
    with pytest.raises(WebSocketDisconnect):
        with client.websocket_connect(f"/ws/control/{sid}?token=wrong") as ws:
            ws.receive_json()
    with client.websocket_connect(f"/ws/control/{sid}?token={TOKEN}") as ws:
        first = ws.receive_json()
        assert first["type"] == "session" and first["session"]["id"] == sid
        ws.send_json({"type": "ping"})
        ws.send_json({"type": "command", "kind": "shell", "payload": {"command": "echo ws-control"}, "approved": True})
        task_msg = None
        pong = False
        for _ in range(20):
            m = ws.receive_json()
            if m.get("type") == "pong":
                pong = True
            if m.get("type") == "task":
                task_msg = m
                break
        assert pong, "ping was not answered"
        assert task_msg is not None
        tid = task_msg["task"]["id"]
        assert task_msg["task"]["agent"] == "developer" and task_msg["task"]["session_id"] == sid
    done = wait_task(client, auth_headers, tid)
    assert done["status"] == "done" and "ws-control" in done["result"]["stdout"]
    # Unknown session closes with an error message.
    with client.websocket_connect(f"/ws/control/nope?token={TOKEN}") as ws:
        m = ws.receive_json()
        assert m["type"] == "error"
    # Status reports the new capabilities and session count.
    st = client.get("/api/status", headers=auth_headers).json()
    assert st["capabilities"]["per_agent_workspaces"] is True
    assert st["capabilities"]["sessions"] is True
    assert len(st["agents"]) == 8
