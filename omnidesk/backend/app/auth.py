"""Token authentication + local-first / HTTPS-for-remote rule."""
from __future__ import annotations

import hmac
from typing import Optional

from fastapi import HTTPException, Request, WebSocket

from .config import Settings

LOCAL_HOSTS = {"127.0.0.1", "::1", "localhost", "testclient"}


def token_ok(expected: str, given: Optional[str]) -> bool:
    if not expected or not given:
        return False
    return hmac.compare_digest(expected.encode("utf-8"), given.strip().encode("utf-8"))


def bearer_from_header(value: Optional[str]) -> Optional[str]:
    if not value:
        return None
    value = value.strip()
    if value.lower().startswith("bearer "):
        return value[7:].strip()
    return value


def is_local_client(host: Optional[str]) -> bool:
    if not host:
        return False
    host = host.strip().lower()
    if host in LOCAL_HOSTS:
        return True
    return host.startswith("127.")


def is_secure_request(request: Request) -> bool:
    proto = (request.headers.get("x-forwarded-proto") or "").split(",")[0].strip().lower()
    if proto == "https":
        return True
    if request.url.scheme == "https":
        return True
    host = request.headers.get("host", "")
    # A TLS-terminating proxy in front of the container usually keeps http inside.
    return host.endswith(":443")


def check_transport(settings: Settings, host: Optional[str], secure: bool) -> None:
    """Local requests may use plain HTTP. Remote requests need HTTPS unless explicitly allowed."""
    if not settings.require_https_remote:
        return
    if is_local_client(host):
        return
    if secure:
        return
    if settings.allow_insecure_remote:
        return
    raise HTTPException(
        status_code=403,
        detail="HTTPS is required for remote OMNIDESK connections. Put the backend behind HTTPS (reverse proxy / TLS) or set OMNIDESK_ALLOW_INSECURE_REMOTE=1 only for a trusted private network.",
    )


def require_token(request: Request, settings: Settings) -> str:
    """FastAPI dependency factory result: returns the actor name ('owner')."""
    given = bearer_from_header(request.headers.get("authorization"))
    if not token_ok(settings.token, given):
        raise HTTPException(status_code=401, detail="Missing or wrong OMNIDESK token")
    return "owner"


def check_request_sync(request: Request, settings: Settings) -> str:
    host = request.client.host if request.client else None
    check_transport(settings, host, is_secure_request(request))
    given = bearer_from_header(request.headers.get("authorization"))
    if not token_ok(settings.token, given):
        raise HTTPException(status_code=401, detail="Missing or wrong OMNIDESK token")
    return "owner"


async def check_websocket(ws: WebSocket, settings: Settings) -> bool:
    """Authenticates a WebSocket (Authorization header or ?token=) and applies the HTTPS rule."""
    host = ws.client.host if ws.client else None
    proto = (ws.headers.get("x-forwarded-proto") or "").split(",")[0].strip().lower()
    secure = proto == "https" or ws.url.scheme == "wss" or ws.headers.get("host", "").endswith(":443")
    try:
        check_transport(settings, host, secure)
    except HTTPException:
        await ws.close(code=4403)
        return False
    given = bearer_from_header(ws.headers.get("authorization")) or ws.query_params.get("token")
    if not token_ok(settings.token, given):
        await ws.close(code=4401)
        return False
    return True
