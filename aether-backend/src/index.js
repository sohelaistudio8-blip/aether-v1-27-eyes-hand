/**
 * AETHER Backend (Cloudflare Worker) - Gemini Live WebSocket relay + token broker.
 *
 * Purpose: the real Gemini API key stays on the server. The Android app holds only the
 * backend's own token (AETHER_BACKEND_TOKEN) and opens a WebSocket to this Worker. The Worker
 * connects to Google's BidiGenerateContent WebSocket with the real key (server side only) and
 * relays text and binary frames in both directions, unchanged.
 *
 * Why a relay: with this Google account/key, an ephemeral token alone was rejected on the Live
 * WebSocket (CLOSED 1008 "Permission denied on the service"). A real connection worked only when
 * the real API key was also present. The relay keeps that key on the server.
 *
 * Secrets (wrangler secret put, never in code or git):
 * - GEMINI_API_KEY        real Gemini API key (server side only)
 * - AETHER_BACKEND_TOKEN  random long token that the AETHER app sends as Bearer
 *
 * Nothing here ever logs or returns a secret. Error replies carry short codes only.
 */

const VERSION = "1.1.0";
const SERVICE = "aether-backend";
const UPSTREAM_PATH = "/v1beta/auth_tokens";
const WS_PATH = "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent";
const LIVE_WS_PATH = "/v1/live/ws";
const RELAY_DEFAULT_MODEL = "gemini-3.8-live";
const DEFAULT_API_BASE = "https://generativelanguage.googleapis.com";
const DEFAULT_WS_BASE = "wss://generativelanguage.googleapis.com";
const DEFAULT_MODELS = [
  "gemini-3.8-live",
  "gemini-live-1",
  "gemini-2.5-flash-native-audio-preview-12-2025"
];
const DEFAULT_TOKEN_TTL_SEC = 1800; // 30 minutes (API default)
const DEFAULT_SESSION_TTL_SEC = 60; // 1 minute to start a new session (API default)
const MAX_TTL_SEC = 20 * 3600; // API limit: less than 20 hours in the future
const MAX_BODY_BYTES = 16 * 1024;

export function jsonResponse(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      ...extraHeaders
    }
  });
}

/** Constant-time string compare, so a wrong token cannot be guessed by timing. */
export function safeEqual(a, b) {
  const enc = new TextEncoder();
  const x = enc.encode(String(a));
  const y = enc.encode(String(b));
  if (x.length !== y.length || x.length === 0) return false;
  let diff = 0;
  for (let i = 0; i < x.length; i++) diff |= x[i] ^ y[i];
  return diff === 0;
}

/** Returns "ok", "config_missing" (no AETHER_BACKEND_TOKEN set) or "unauthorized". */
export function checkAuth(request, env) {
  const expected = String(env.AETHER_BACKEND_TOKEN || "").trim();
  if (!expected) return "config_missing";
  const header = String(request.headers.get("Authorization") || "").trim();
  const m = /^Bearer\s+(.+)$/i.exec(header);
  if (!m) return "unauthorized";
  return safeEqual(m[1].trim(), expected) ? "ok" : "unauthorized";
}

/**
 * Auth for WebSocket endpoints: `Authorization: Bearer <token>` header, or `?token=<token>`
 * query parameter for clients that cannot set headers. Returns same codes as checkAuth.
 */
export function checkAuthOrQuery(request, env, url) {
  const expected = String(env.AETHER_BACKEND_TOKEN || "").trim();
  if (!expected) return "config_missing";
  const header = String(request.headers.get("Authorization") || "").trim();
  const m = /^Bearer\s+(.+)$/i.exec(header);
  if (m) return safeEqual(m[1].trim(), expected) ? "ok" : "unauthorized";
  const q = String(url.searchParams.get("token") || url.searchParams.get("access_token") || "").trim();
  if (q) return safeEqual(q, expected) ? "ok" : "unauthorized";
  return "unauthorized";
}

export function normalizeModel(raw) {
  let m = String(raw || "").trim();
  if (m.startsWith("models/")) m = m.slice(7);
  return m;
}

export function allowedModels(env) {
  const raw = String(env.ALLOWED_MODELS || "").trim();
  if (!raw) return [...DEFAULT_MODELS];
  const list = raw.split(",").map((s) => normalizeModel(s)).filter(Boolean);
  return list; // set-but-empty fails closed
}

function intVar(value, fallback, min, max) {
  const n = Number.parseInt(String(value ?? ""), 10);
  const v = Number.isFinite(n) ? n : fallback;
  return Math.min(max, Math.max(min, v));
}

/** Remove any key-looking value from an upstream message before returning it. */
function redact(text, env) {
  let s = String(text || "").replace(/\s+/g, " ").trim();
  const key = String(env.GEMINI_API_KEY || "").trim();
  if (key && key.length >= 6) s = s.split(key).join("[redacted]");
  s = s.replace(/([?&](?:key|access_token)=)[^&\s"']+/gi, "$1[redacted]");
  return s.slice(0, 300);
}

function upstreamMessage(bodyText) {
  try {
    const o = JSON.parse(bodyText);
    return String(o?.error?.message || "");
  } catch (_) {
    return "";
  }
}

async function handleLiveToken(request, env, deps) {
  const auth = checkAuth(request, env);
  if (auth === "config_missing") {
    return jsonResponse({ error: "backend_token_missing" }, 503);
  }
  if (auth !== "ok") return jsonResponse({ error: "unauthorized" }, 401);

  const apiKey = String(env.GEMINI_API_KEY || "").trim();
  if (!apiKey) return jsonResponse({ error: "gemini_key_missing" }, 503);

  // Body is optional: {"model": "gemini-live-1"}
  let requestedModel = "";
  const declared = Number(request.headers.get("content-length") || 0);
  if (declared > MAX_BODY_BYTES) return jsonResponse({ error: "body_too_large" }, 413);
  const rawBody = await request.text();
  if (new TextEncoder().encode(rawBody).length > MAX_BODY_BYTES) return jsonResponse({ error: "body_too_large" }, 413);
  if (rawBody.trim().length > 0) {
    let parsed;
    try {
      parsed = JSON.parse(rawBody);
    } catch (_) {
      return jsonResponse({ error: "bad_request" }, 400);
    }
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return jsonResponse({ error: "bad_request" }, 400);
    if ("model" in parsed && typeof parsed.model !== "string") return jsonResponse({ error: "bad_request" }, 400);
    if (typeof parsed.model === "string") requestedModel = normalizeModel(parsed.model);
  }

  const models = allowedModels(env);
  const model = requestedModel || models[0];
  if (!models.includes(model)) {
    return jsonResponse({ error: "model_not_allowed", allowedModels: models }, 400);
  }

  const nowMs = deps.now();
  const ttlSec = intVar(env.GEMINI_TOKEN_TTL_SECONDS, DEFAULT_TOKEN_TTL_SEC, 30, MAX_TTL_SEC);
  const sessionTtlSec = intVar(
    env.GEMINI_SESSION_START_TTL_SECONDS,
    DEFAULT_SESSION_TTL_SEC,
    5,
    ttlSec
  );
  const expiresAt = new Date(nowMs + ttlSec * 1000).toISOString();
  const newSessionExpiresAt = new Date(nowMs + sessionTtlSec * 1000).toISOString();

  const upstreamBody = JSON.stringify({
    uses: 1,
    expireTime: expiresAt,
    newSessionExpireTime: newSessionExpiresAt
  });

  const apiBase = String(env.GEMINI_API_BASE || DEFAULT_API_BASE).replace(/\/+$/, "");
  const wsBase = String(env.GEMINI_WS_BASE || DEFAULT_WS_BASE).replace(/\/+$/, "");

  let res;
  try {
    res = await deps.fetch(apiBase + UPSTREAM_PATH, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "x-goog-api-key": apiKey
      },
      body: upstreamBody,
      signal: AbortSignal.timeout(10000)
    });
  } catch (_) {
    return jsonResponse({ error: "gemini_unreachable" }, 502);
  }

  let text;
  try { text = await res.text(); } catch (_) { return jsonResponse({ error: "gemini_unreachable" }, 502); }
  if (!res.ok) {
    const status = res.status;
    const message = redact(upstreamMessage(text), env);
    if (status === 429) {
      return jsonResponse({ error: "gemini_rate_limited", upstreamStatus: status, message }, 429);
    }
    if (status === 401 || status === 403) {
      return jsonResponse({ error: "gemini_key_rejected", upstreamStatus: status, message }, 502);
    }
    if (status === 400) {
      return jsonResponse({ error: "gemini_bad_request", upstreamStatus: status, message }, 400);
    }
    return jsonResponse({ error: "gemini_upstream_error", upstreamStatus: status, message }, 502);
  }

  let token = "";
  try {
    const reply = JSON.parse(text);
    token = String(reply?.name || "").trim();
  } catch (_) {
    token = "";
  }
  if (!token) return jsonResponse({ error: "gemini_bad_reply" }, 502);

  return jsonResponse({
    token,
    model,
    uses: 1,
    expiresAt,
    newSessionExpiresAt,
    authParam: "access_token",
    wsUrl: `${wsBase}${WS_PATH}?access_token=${encodeURIComponent(token)}`
  });
}

/** Upstream Gemini Live WebSocket URL. Contains the real key, server side only: never return it. */
export function buildUpstreamWsUrl(env, apiKey) {
  const wsBase = String(env.GEMINI_WS_BASE || DEFAULT_WS_BASE).replace(/\/+$/, "");
  return `${wsBase}${WS_PATH}?key=${encodeURIComponent(apiKey)}`;
}

/**
 * URL used for the Workers `fetch(..., { headers: { Upgrade: "websocket" } })` call.
 * Workers fetch takes an http(s) URL plus the Upgrade header; wss:// makes fetch throw.
 */
export function buildUpstreamRelayUrl(env, apiKey) {
  const base = String(env.GEMINI_WS_BASE || DEFAULT_WS_BASE)
    .replace(/\/+$/, "")
    .replace(/^wss:/i, "https:")
    .replace(/^ws:/i, "http:");
  return `${base}${WS_PATH}?key=${encodeURIComponent(apiKey)}`;
}

const RESERVED_CLOSE_CODES = new Set([1004, 1005, 1006, 1012, 1013, 1014, 1015]);

/** Close codes 1006 etc. cannot be sent in a close frame; map them to 1011. */
export function safeCloseCode(code) {
  const c = Number(code);
  if (!Number.isFinite(c) || c < 1000 || c >= 5000 || RESERVED_CLOSE_CODES.has(c)) return 1011;
  if (c === 1016 || c === 1100 || c === 2000) return 1011;
  return c;
}

function safeClose(ws, code, reason) {
  try {
    if (!ws) return;
    ws.close(safeCloseCode(code), String(reason || "").slice(0, 123));
  } catch (_) {}
}

/**
 * Relay logic between the client socket and the upstream Gemini socket.
 * - Text and binary frames pass through unchanged.
 * - The first client text frame, when [opts.model] is set, has its setup.model replaced with
 *   "models/<model>", so the Worker decides the model (validated against ALLOWED_MODELS).
 * - Close/error on either side closes the other side with the same code (or 1011 if reserved).
 */
export function wireRelay(clientWs, upstreamWs, opts = {}) {
  const model = opts.model ? normalizeModel(opts.model) : "";
  let clientClosed = false;
  let upstreamClosed = false;
  let firstClientText = true;

  function rewriteSetup(data) {
    if (!model || typeof data !== "string") return data;
    try {
      const obj = JSON.parse(data);
      if (obj && typeof obj === "object" && !Array.isArray(obj) && obj.setup && typeof obj.setup === "object" && !Array.isArray(obj.setup)) {
        obj.setup.model = "models/" + model;
        return JSON.stringify(obj);
      }
    } catch (_) {}
    return data;
  }

  function onClientMessage(ev) {
    if (upstreamClosed) return;
    let data = ev?.data;
    if (!firstClientText && typeof data === "string") {
      // Any later setup frame is rewritten too: the allowlist model always wins.
      data = rewriteSetup(data);
    }
    if (firstClientText) {
      // Model allowlist: first frame MUST be a setup frame we rewrite; anything
      // else could smuggle a later unrewritten setup with a disallowed model.
      let isSetup = false;
      if (typeof data === "string") {
        try { const o = JSON.parse(data); isSetup = !!(o && typeof o === "object" && !Array.isArray(o) && o.setup && typeof o.setup === "object" && !Array.isArray(o.setup)); } catch (_) {}
      }
      if (!isSetup) { safeClose(clientWs, 1008, "setup required"); safeClose(upstreamWs, 1008, "setup required"); clientClosed = true; upstreamClosed = true; return; }
      firstClientText = false;
      data = rewriteSetup(data);
    }
    try {
      upstreamWs.send(data);
    } catch (_) {
      clientClosed = true; upstreamClosed = true;
      safeClose(upstreamWs, 1011, "upstream send failed");
      safeClose(clientWs, 1011, "upstream send failed");
    }
  }

  function onUpstreamMessage(ev) {
    if (clientClosed) return;
    try {
      clientWs.send(ev?.data);
    } catch (_) {
      clientClosed = true; upstreamClosed = true;
      safeClose(clientWs, 1011, "client send failed");
      safeClose(upstreamWs, 1011, "client send failed");
    }
  }

  function onClientClose(ev) {
    if (clientClosed) return;
    clientClosed = true;
    if (!upstreamClosed) {
      upstreamClosed = true;
      safeClose(upstreamWs, ev?.code, "client closed");
    }
  }

  function onUpstreamClose(ev) {
    if (upstreamClosed) return;
    upstreamClosed = true;
    if (!clientClosed) {
      clientClosed = true;
      safeClose(clientWs, ev?.code, "upstream closed");
    }
  }

  function onClientError() {
    if (clientClosed) return;
    clientClosed = true;
    if (!upstreamClosed) {
      upstreamClosed = true;
      safeClose(upstreamWs, 1011, "client error");
    }
  }

  function onUpstreamError() {
    if (upstreamClosed) return;
    upstreamClosed = true;
    if (!clientClosed) {
      clientClosed = true;
      safeClose(clientWs, 1011, "upstream error");
    }
  }

  clientWs.addEventListener("message", onClientMessage);
  upstreamWs.addEventListener("message", onUpstreamMessage);
  clientWs.addEventListener("close", onClientClose);
  upstreamWs.addEventListener("close", onUpstreamClose);
  clientWs.addEventListener("error", onClientError);
  upstreamWs.addEventListener("error", onUpstreamError);

  return { onClientMessage, onUpstreamMessage, onClientClose, onUpstreamClose };
}

async function handleLiveRelay(request, env, url, deps) {
  if (request.method.toUpperCase() !== "GET") return jsonResponse({ error: "method_not_allowed" }, 405);
  const upgrade = String(request.headers.get("Upgrade") || "").toLowerCase();
  if (upgrade !== "websocket") return jsonResponse({ error: "upgrade_required" }, 426);

  const auth = checkAuthOrQuery(request, env, url);
  if (auth === "config_missing") return jsonResponse({ error: "backend_token_missing" }, 503);
  if (auth !== "ok") return jsonResponse({ error: "unauthorized" }, 401);

  const apiKey = String(env.GEMINI_API_KEY || "").trim();
  if (!apiKey) return jsonResponse({ error: "gemini_key_missing" }, 503);

  const models = allowedModels(env);
  const requested = normalizeModel(url.searchParams.get("model") || "");
  const model = requested || (models.includes(RELAY_DEFAULT_MODEL) ? RELAY_DEFAULT_MODEL : models[0]);
  if (!models.includes(model)) {
    return jsonResponse({ error: "model_not_allowed", allowedModels: models }, 400);
  }

  let upstreamResp;
  try {
    upstreamResp = await deps.fetch(buildUpstreamRelayUrl(env, apiKey), {
      headers: { Upgrade: "websocket" },
      signal: AbortSignal.timeout(10000)
    });
  } catch (_) {
    return jsonResponse({ error: "gemini_unreachable" }, 502);
  }

  const upstream = upstreamResp?.webSocket;
  if (!upstream || upstreamResp.status !== 101) {
    try {
      if (upstream && typeof upstream.close === "function") upstream.close(1011, "upstream rejected");
    } catch (_) {}
    const status = Number(upstreamResp?.status) || 502;
    if (status === 429) {
      return jsonResponse({ error: "gemini_rate_limited", upstreamStatus: status }, 429);
    }
    if (status === 401 || status === 403) {
      return jsonResponse({ error: "gemini_key_rejected", upstreamStatus: status }, 502);
    }
    return jsonResponse({ error: "gemini_upstream_error", upstreamStatus: status }, 502);
  }

  const pair = deps.webSocketPair();
  const client = pair[0];
  const server = pair[1];
  server.accept();
  upstream.accept();
  wireRelay(server, upstream, { model });

  return deps.wsResponse(client);
}

function handleStatus(request, env) {
  const auth = checkAuth(request, env);
  if (auth === "config_missing") {
    return jsonResponse({ error: "backend_token_missing" }, 503);
  }
  if (auth !== "ok") return jsonResponse({ error: "unauthorized" }, 401);
  return jsonResponse({
    status: "ok",
    service: SERVICE,
    version: VERSION,
    geminiKeyConfigured: Boolean(String(env.GEMINI_API_KEY || "").trim()),
    backendTokenConfigured: true,
    allowedModels: allowedModels(env),
    relayPath: LIVE_WS_PATH,
    relayDefaultModel: (() => { const m = allowedModels(env); return m.includes(RELAY_DEFAULT_MODEL) ? RELAY_DEFAULT_MODEL : (m[0] || null); })(),
    tokenTtlSeconds: intVar(env.GEMINI_TOKEN_TTL_SECONDS, DEFAULT_TOKEN_TTL_SEC, 30, MAX_TTL_SEC),
    sessionStartTtlSeconds: intVar(
      env.GEMINI_SESSION_START_TTL_SECONDS,
      DEFAULT_SESSION_TTL_SEC,
      5,
      intVar(env.GEMINI_TOKEN_TTL_SECONDS, DEFAULT_TOKEN_TTL_SEC, 30, MAX_TTL_SEC)
    ),
    upstream: "generativelanguage.googleapis.com" + UPSTREAM_PATH
  });
}

export async function handleRequest(request, env = {}, deps = {}) {
  const fetchImpl = deps.fetch || ((...a) => fetch(...a));
  const now = deps.now || (() => Date.now());
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";
  const method = request.method.toUpperCase();

  if (path === "/health") {
    if (method !== "GET" && method !== "HEAD") return jsonResponse({ error: "method_not_allowed" }, 405);
    return jsonResponse({ status: "ok", service: SERVICE, version: VERSION });
  }

  if (path === "/v1/service/status") {
    if (method !== "GET") return jsonResponse({ error: "method_not_allowed" }, 405);
    return handleStatus(request, env);
  }

  if (path === "/v1/live/token") {
    if (method !== "POST") return jsonResponse({ error: "method_not_allowed" }, 405);
    return handleLiveToken(request, env, { fetch: fetchImpl, now });
  }

  if (path === LIVE_WS_PATH) {
    return handleLiveRelay(request, env, url, {
      fetch: fetchImpl,
      webSocketPair: deps.webSocketPair || (() => new WebSocketPair()),
      wsResponse: deps.wsResponse || ((client) => new Response(null, { status: 101, webSocket: client }))
    });
  }

  return jsonResponse({ error: "not_found" }, 404);
}

export default {
  async fetch(request, env) {
    return handleRequest(request, env);
  }
};
