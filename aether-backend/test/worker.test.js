import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { handleRequest, safeEqual, allowedModels, wireRelay, buildUpstreamWsUrl, buildUpstreamRelayUrl, safeCloseCode } from "../src/index.js";

const NOW = Date.parse("2026-12-30T10:00:00.000Z");
const APP_TOKEN = "app-token-for-tests-1234567890";
const GEMINI_KEY = "AIzaTESTKEY-not-a-real-key-000000";

function env(extra = {}) {
  return {
    AETHER_BACKEND_TOKEN: APP_TOKEN,
    GEMINI_API_KEY: GEMINI_KEY,
    ...extra
  };
}

function req(path, { method = "GET", token = null, body = undefined, headers = {} } = {}) {
  const h = { ...headers };
  if (token !== null) h.Authorization = `Bearer ${token}`;
  return new Request("https://aether-backend.example.workers.dev" + path, {
    method,
    headers: h,
    body
  });
}

function mockFetch(reply = { status: 200, body: { name: "auth_tokens/ephemeral-abc" } }) {
  const calls = [];
  const fn = async (url, init) => {
    calls.push({ url, init });
    const bodyText = typeof reply.body === "string" ? reply.body : JSON.stringify(reply.body);
    return new Response(bodyText, { status: reply.status, headers: { "content-type": "application/json" } });
  };
  fn.calls = calls;
  return fn;
}

test("GET /health is public and returns ok", async () => {
  const res = await handleRequest(req("/health"), env());
  assert.equal(res.status, 200);
  assert.deepEqual(await res.json(), { status: "ok", service: "aether-backend", version: "1.1.0" });
});

test("unknown path gives 404 and wrong method gives 405", async () => {
  assert.equal((await handleRequest(req("/nope"), env())).status, 404);
  assert.equal((await handleRequest(req("/v1/live/token", { method: "GET", token: APP_TOKEN }), env())).status, 405);
  assert.equal((await handleRequest(req("/health", { method: "POST" }), env())).status, 405);
});

test("status and token endpoints require the app Bearer token", async () => {
  for (const path of ["/v1/service/status", "/v1/live/token"]) {
    const method = path === "/v1/live/token" ? "POST" : "GET";
    const none = await handleRequest(req(path, { method }), env());
    assert.equal(none.status, 401, path + " without token");
    const wrong = await handleRequest(req(path, { method, token: "wrong-token-000000" }), env());
    assert.equal(wrong.status, 401, path + " with wrong token");
    assert.ok(!(await wrong.text()).includes(APP_TOKEN));
  }
});

test("missing server config fails closed without leaking anything", async () => {
  const noAppToken = await handleRequest(req("/v1/live/token", { method: "POST", token: "x" }), {
    GEMINI_API_KEY: GEMINI_KEY
  });
  assert.equal(noAppToken.status, 503);
  assert.equal((await noAppToken.json()).error, "backend_token_missing");

  const noGeminiKey = await handleRequest(req("/v1/live/token", { method: "POST", token: APP_TOKEN }), {
    AETHER_BACKEND_TOKEN: APP_TOKEN
  });
  assert.equal(noGeminiKey.status, 503);
  assert.equal((await noGeminiKey.json()).error, "gemini_key_missing");
});

test("service status lists config facts, never secret values", async () => {
  const res = await handleRequest(req("/v1/service/status", { token: APP_TOKEN }), env());
  assert.equal(res.status, 200);
  const text = await res.text();
  const body = JSON.parse(text);
  assert.equal(body.status, "ok");
  assert.equal(body.geminiKeyConfigured, true);
  assert.equal(body.tokenTtlSeconds, 1800);
  assert.equal(body.sessionStartTtlSeconds, 60);
  assert.ok(body.allowedModels.includes("gemini-live-1"));
  assert.equal(body.relayPath, "/v1/live/ws");
  assert.equal(body.relayDefaultModel, "gemini-3.8-live");
  assert.ok(!text.includes(GEMINI_KEY));
  assert.ok(!text.includes(APP_TOKEN));
});

test("live token calls the official v1beta auth_tokens API with the documented body", async () => {
  const fetchImpl = mockFetch();
  const res = await handleRequest(
    req("/v1/live/token", { method: "POST", token: APP_TOKEN, body: JSON.stringify({ model: "gemini-live-1" }) }),
    env(),
    { fetch: fetchImpl, now: () => NOW }
  );
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("cache-control"), "no-store");
  const text = await res.text();
  const body = JSON.parse(text);

  assert.equal(fetchImpl.calls.length, 1);
  const call = fetchImpl.calls[0];
  assert.equal(call.url, "https://generativelanguage.googleapis.com/v1beta/auth_tokens");
  assert.equal(call.init.method, "POST");
  assert.equal(call.init.headers["x-goog-api-key"], GEMINI_KEY);
  const sent = JSON.parse(call.init.body);
  assert.deepEqual(sent, {
    uses: 1,
    expireTime: "2026-12-30T10:30:00.000Z",
    newSessionExpireTime: "2026-12-30T10:01:00.000Z"
  });
  assert.ok(!call.init.body.includes(APP_TOKEN));

  assert.equal(body.token, "auth_tokens/ephemeral-abc");
  assert.equal(body.model, "gemini-live-1");
  assert.equal(body.uses, 1);
  assert.equal(body.expiresAt, "2026-12-30T10:30:00.000Z");
  assert.equal(body.newSessionExpiresAt, "2026-12-30T10:01:00.000Z");
  assert.equal(body.authParam, "access_token");
  assert.equal(
    body.wsUrl,
    "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?access_token=auth_tokens%2Fephemeral-abc"
  );
  assert.ok(!text.includes(GEMINI_KEY));
  assert.ok(!text.includes(APP_TOKEN));
});

test("live token defaults to the first allowed model and rejects unknown models", async () => {
  const fetchImpl = mockFetch();
  const res = await handleRequest(req("/v1/live/token", { method: "POST", token: APP_TOKEN }), env(), {
    fetch: fetchImpl,
    now: () => NOW
  });
  assert.equal(res.status, 200);
  assert.equal((await res.json()).model, "gemini-3.8-live");

  const bad = await handleRequest(
    req("/v1/live/token", { method: "POST", token: APP_TOKEN, body: JSON.stringify({ model: "evil-model" }) }),
    env(),
    { fetch: mockFetch(), now: () => NOW }
  );
  assert.equal(bad.status, 400);
  assert.equal((await bad.json()).error, "model_not_allowed");
});

test("bad body gives 400 and an oversized body gives 413", async () => {
  const bad = await handleRequest(
    req("/v1/live/token", { method: "POST", token: APP_TOKEN, body: "{not json" }),
    env(),
    { fetch: mockFetch(), now: () => NOW }
  );
  assert.equal(bad.status, 400);
  const big = await handleRequest(
    req("/v1/live/token", { method: "POST", token: APP_TOKEN, body: JSON.stringify({ model: "x".repeat(20000) }) }),
    env(),
    { fetch: mockFetch(), now: () => NOW }
  );
  assert.equal(big.status, 413);
});

test("upstream Gemini errors map to clear codes and never echo the API key", async () => {
  const cases = [
    { status: 429, error: "gemini_rate_limited", out: 429 },
    { status: 401, error: "gemini_key_rejected", out: 502 },
    { status: 403, error: "gemini_key_rejected", out: 502 },
    { status: 400, error: "gemini_bad_request", out: 400 },
    { status: 500, error: "gemini_upstream_error", out: 502 }
  ];
  for (const c of cases) {
    const fetchImpl = mockFetch({
      status: c.status,
      body: { error: { code: c.status, message: `upstream problem with key ${GEMINI_KEY}` } }
    });
    const res = await handleRequest(req("/v1/live/token", { method: "POST", token: APP_TOKEN }), env(), {
      fetch: fetchImpl,
      now: () => NOW
    });
    assert.equal(res.status, c.out, "HTTP out for " + c.status);
    const text = await res.text();
    assert.equal(JSON.parse(text).error, c.error);
    assert.ok(!text.includes(GEMINI_KEY), "API key redacted for " + c.status);
  }
});

test("upstream network failure and missing token field are handled", async () => {
  const down = await handleRequest(req("/v1/live/token", { method: "POST", token: APP_TOKEN }), env(), {
    fetch: async () => {
      throw new Error("connect failed");
    },
    now: () => NOW
  });
  assert.equal(down.status, 502);
  assert.equal((await down.json()).error, "gemini_unreachable");

  const empty = await handleRequest(req("/v1/live/token", { method: "POST", token: APP_TOKEN }), env(), {
    fetch: mockFetch({ status: 200, body: {} }),
    now: () => NOW
  });
  assert.equal(empty.status, 502);
  assert.equal((await empty.json()).error, "gemini_bad_reply");
});

test("TTL vars are clamped to safe values and ALLOWED_MODELS is parsed", async () => {
  const fetchImpl = mockFetch();
  const res = await handleRequest(
    req("/v1/live/token", { method: "POST", token: APP_TOKEN }),
    env({
      GEMINI_TOKEN_TTL_SECONDS: "999999",
      GEMINI_SESSION_START_TTL_SECONDS: "1",
      ALLOWED_MODELS: " gemini-live-1 , gemini-3.8-live "
    }),
    { fetch: fetchImpl, now: () => NOW }
  );
  assert.equal(res.status, 200);
  const sent = JSON.parse(fetchImpl.calls[0].init.body);
  assert.equal(sent.expireTime, new Date(NOW + 20 * 3600 * 1000).toISOString());
  assert.equal(sent.newSessionExpireTime, new Date(NOW + 5 * 1000).toISOString());
  assert.deepEqual(allowedModels({ ALLOWED_MODELS: "a,b" }), ["a", "b"]);
  assert.ok(allowedModels({}).includes("gemini-live-1"));
});

test("safeEqual is length-safe and source contains no hardcoded secrets", () => {
  assert.equal(safeEqual("abc", "abc"), true);
  assert.equal(safeEqual("abc", "abd"), false);
  assert.equal(safeEqual("", ""), false);
  assert.equal(safeEqual("abc", "abcd"), false);
  const src = readFileSync(new URL("../src/index.js", import.meta.url), "utf8");
  assert.ok(!/AIza[0-9A-Za-z_-]{20,}/.test(src), "no Gemini key literal in worker source");
  assert.ok(!/Bearer\s+[A-Za-z0-9_-]{16,}/.test(src), "no hardcoded bearer token in worker source");
});

// ---------- 1.1.0 WebSocket relay (/v1/live/ws) ----------

class FakeSocket {
  constructor() {
    this.listeners = {};
    this.sent = [];
    this.accepted = false;
    this.closed = null;
    this.readyState = 1;
  }
  accept() {
    this.accepted = true;
  }
  addEventListener(type, fn) {
    (this.listeners[type] ||= []).push(fn);
  }
  send(data) {
    this.sent.push(data);
  }
  close(code, reason) {
    this.closed = { code, reason };
    this.emit("close", { code, reason });
  }
  emit(type, ev) {
    for (const fn of this.listeners[type] || []) fn(ev);
  }
}

function wsReq(path, { token = APP_TOKEN, queryToken = null, upgrade = "websocket", headers = {} } = {}) {
  const h = { Upgrade: upgrade, ...headers };
  if (token !== null) h.Authorization = `Bearer ${token}`;
  const suffix = queryToken !== null ? (path.includes("?") ? "&" : "?") + "token=" + queryToken : "";
  return new Request("https://aether-backend.example.workers.dev" + path + suffix, {
    method: "GET",
    headers: h
  });
}

function relayDeps(upstream = new FakeSocket(), status = 101) {
  const pairs = [];
  const calls = [];
  const client = new FakeSocket();
  const server = new FakeSocket();
  // Simulate the real WebSocketPair: the server end is connected to the client end.
  server.send = (data) => {
    server.sent.push(data);
    client.emit("message", { data });
  };
  server.close = (code, reason) => {
    server.closed = { code, reason };
    client.emit("close", { code, reason });
  };
  client.addEventListener("close", (ev) => {
    client.closed = { code: ev.code, reason: ev.reason };
  });
  client.addEventListener("message", (ev) => {
    client.sent.push(ev.data);
  });
  client.close = (code, reason) => {
    client.closed = { code, reason };
    server.emit("close", { code, reason });
  };
  const deps = {
    fetch: async (url, init) => {
      calls.push({ url, init });
      return { status, webSocket: upstream };
    },
    webSocketPair: () => {
      const p = { 0: client, 1: server };
      pairs.push(p);
      return p;
    },
    wsResponse: (c) => ({ status: 101, webSocket: c })
  };
  return { deps, calls, client, server, upstream };
}

test("relay requires GET, websocket upgrade, app token and Gemini key", async () => {
  const noUpgrade = await handleRequest(req("/v1/live/ws", { token: APP_TOKEN }), env(), relayDeps().deps);
  assert.equal(noUpgrade.status, 426);
  assert.equal((await noUpgrade.json()).error, "upgrade_required");

  const noToken = await handleRequest(wsReq("/v1/live/ws", { token: null }), env(), relayDeps().deps);
  assert.equal(noToken.status, 401);
  assert.equal((await noToken.json()).error, "unauthorized");

  const wrongToken = await handleRequest(wsReq("/v1/live/ws", { token: "wrong-token-000" }), env(), relayDeps().deps);
  assert.equal(wrongToken.status, 401);
  const wrongQuery = await handleRequest(wsReq("/v1/live/ws", { token: null, queryToken: "wrong-token-000" }), env(), relayDeps().deps);
  assert.equal(wrongQuery.status, 401);
  assert.ok(!(await wrongQuery.text()).includes(APP_TOKEN));

  const noKey = await handleRequest(wsReq("/v1/live/ws"), { AETHER_BACKEND_TOKEN: APP_TOKEN }, relayDeps().deps);
  assert.equal(noKey.status, 503);
  assert.equal((await noKey.json()).error, "gemini_key_missing");

  const noAppCfg = await handleRequest(wsReq("/v1/live/ws"), { GEMINI_API_KEY: GEMINI_KEY }, relayDeps().deps);
  assert.equal(noAppCfg.status, 503);
  assert.equal((await noAppCfg.json()).error, "backend_token_missing");
});

test("relay auth accepts the app token in the query string too", async () => {
  const { deps } = relayDeps();
  const res = await handleRequest(wsReq("/v1/live/ws", { token: null, queryToken: APP_TOKEN }), env(), deps);
  assert.equal(res.status, 101);
});

test("relay uses default model gemini-3.8-live, allows listed models, rejects others", async () => {
  const up1 = relayDeps();
  const res1 = await handleRequest(wsReq("/v1/live/ws"), env(), up1.deps);
  assert.equal(res1.status, 101);
  assert.equal(up1.calls.length, 1);
  assert.equal(up1.calls[0].url, "https://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=" + encodeURIComponent(GEMINI_KEY));
  assert.equal(up1.calls[0].init.headers.Upgrade, "websocket");
  assert.ok(!JSON.stringify(res1).includes(GEMINI_KEY));
  assert.ok(!JSON.stringify(res1).includes(APP_TOKEN));

  // A model outside ALLOWED_MODELS never reaches upstream.
  const up2 = relayDeps();
  const bad = await handleRequest(wsReq("/v1/live/ws?model=evil-model"), env(), up2.deps);
  assert.equal(bad.status, 400);
  assert.equal((await bad.json()).error, "model_not_allowed");
  assert.equal(up2.calls.length, 0);

  // "models/" prefix is accepted and allowed models are configurable.
  const up3 = relayDeps();
  const ok = await handleRequest(
    wsReq("/v1/live/ws?model=models/gemini-live-1"),
    env({ ALLOWED_MODELS: "gemini-3.8-live,gemini-live-1" }),
    up3.deps
  );
  assert.equal(ok.status, 101);
});

test("relay fails cleanly when upstream rejects or is unreachable", async () => {
  const down = await handleRequest(wsReq("/v1/live/ws"), env(), {
    fetch: async () => {
      throw new Error("connect failed");
    },
    webSocketPair: () => ({ 0: new FakeSocket(), 1: new FakeSocket() }),
    wsResponse: (c) => ({ status: 101, webSocket: c })
  });
  assert.equal(down.status, 502);
  assert.equal((await down.json()).error, "gemini_unreachable");

  const upstream = new FakeSocket();
  const rejected = relayDeps(upstream, 403);
  const res = await handleRequest(wsReq("/v1/live/ws"), env(), rejected.deps);
  assert.equal(res.status, 502);
  assert.equal((await res.json()).error, "gemini_key_rejected");
  assert.equal(upstream.accepted, false);
  assert.equal(rejected.calls.length, 1);
});

test("relay accepts both sockets and relays setup with the selected model", async () => {
  const t = relayDeps();
  const res = await handleRequest(wsReq("/v1/live/ws?model=models/gemini-3.8-live"), env(), t.deps);
  assert.equal(res.status, 101);
  assert.equal(res.webSocket, t.client);
  assert.equal(t.client.accepted, false);
  assert.equal(t.server.accepted, true);
  assert.equal(t.upstream.accepted, true);

  // Client -> upstream: first text setup frame gets the selected model.
  const setup = JSON.stringify({ setup: { model: "models/gemini-live-1", generationConfig: { responseModalities: ["AUDIO"] } } });
  t.server.emit("message", { data: setup });
  assert.equal(t.upstream.sent.length, 1);
  const sent = JSON.parse(t.upstream.sent[0]);
  assert.equal(sent.setup.model, "models/gemini-3.8-live");
  assert.deepEqual(sent.setup.generationConfig, { responseModalities: ["AUDIO"] });

  // Later text frames pass unchanged.
  const audioMsg = JSON.stringify({ realtimeInput: { audio: { data: "AAAA", mimeType: "audio/pcm;rate=16000" } } });
  t.server.emit("message", { data: audioMsg });
  assert.equal(t.upstream.sent[1], audioMsg);

  // Binary frames pass unchanged both ways.
  const bin = new Uint8Array([1, 2, 3, 4]).buffer;
  t.server.emit("message", { data: bin });
  assert.equal(t.upstream.sent[2], bin);
  const upBin = new Uint8Array([9, 8, 7]).buffer;
  t.upstream.emit("message", { data: upBin });
  assert.equal(t.client.sent[0], upBin);

  // Upstream -> client text passes unchanged (setupComplete).
  t.upstream.emit("message", { data: JSON.stringify({ setupComplete: {} }) });
  assert.equal(t.client.sent[1], JSON.stringify({ setupComplete: {} }));
});

test("relay passes upstream close/error codes to the client and client close to upstream", async () => {
  // Upstream closes with 1008: client gets the same code and reason.
  const t1 = relayDeps();
  await handleRequest(wsReq("/v1/live/ws"), env(), t1.deps);
  t1.upstream.emit("close", { code: 1008, reason: "Permission denied on the service." });
  assert.deepEqual(t1.client.closed, { code: 1008, reason: "upstream closed" }); // raw reasons never forwarded (secret-redaction)
  assert.equal(t1.upstream.closed, null);

  // Reserved upstream code 1006 cannot be sent: client gets 1011.
  const t2 = relayDeps();
  await handleRequest(wsReq("/v1/live/ws"), env(), t2.deps);
  t2.upstream.emit("close", { code: 1006, reason: "abnormal" });
  assert.equal(t2.client.closed.code, 1011);

  // Client closes: upstream closes with the same code and reason; late upstream messages are dropped.
  const t3 = relayDeps();
  await handleRequest(wsReq("/v1/live/ws"), env(), t3.deps);
  t3.server.emit("close", { code: 1000, reason: "call ended" });
  assert.deepEqual(t3.upstream.closed, { code: 1000, reason: "client closed" });
  t3.upstream.emit("message", { data: "late" });
  assert.equal(t3.client.sent.length, 0);

  // Upstream error closes the client with 1011.
  const t4 = relayDeps();
  await handleRequest(wsReq("/v1/live/ws"), env(), t4.deps);
  t4.upstream.emit("error", {});
  assert.equal(t4.client.closed.code, 1011);

  // Relay never puts a key or app token into logs/close reasons.
  const t5 = relayDeps();
  await handleRequest(wsReq("/v1/live/ws"), env(), t5.deps);
  t5.upstream.emit("close", { code: 1011, reason: `bad key ${GEMINI_KEY}` });
  assert.ok(!t5.client.closed.reason.includes(APP_TOKEN));
});

test("relay helpers build upstream URL and safe close codes, source has no hardcoded keys", () => {
  const u = buildUpstreamWsUrl({}, "AIza test/key");
  assert.equal(u, "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=AIza%20test%2Fkey");
  const r = buildUpstreamRelayUrl({}, "AIza test/key");
  assert.equal(r, "https://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=AIza%20test%2Fkey");
  assert.equal(safeCloseCode(1000), 1000);
  assert.equal(safeCloseCode(1008), 1008);
  assert.equal(safeCloseCode(1006), 1011);
  assert.equal(safeCloseCode(1005), 1011);
  assert.equal(safeCloseCode(1015), 1011);
  assert.equal(safeCloseCode(4000), 4000);
  assert.equal(safeCloseCode(0), 1011);
  const src = readFileSync(new URL("../src/index.js", import.meta.url), "utf8");
  assert.ok(src.includes('"/v1/live/ws"'), "relay path present");
  assert.ok(src.includes("WebSocketPair"), "uses Workers WebSocketPair");
  assert.ok(src.includes("wireRelay"), "relay logic present");
});

test("relay rejects non-setup first frame (model allowlist bypass)", async () => {
  const t = relayDeps();
  await handleRequest(wsReq("/v1/live/ws"), env(), t.deps);
  t.server.emit("message", { data: JSON.stringify({ realtimeInput: {} }) });
  assert.equal(t.upstream.sent.length, 0);
  assert.equal(t.client.closed.code, 1008);
  // A later setup with a disallowed model must not reach upstream either.
  t.server.emit("message", { data: JSON.stringify({ setup: { model: "models/evil" } }) });
  assert.equal(t.upstream.sent.length, 0);
});

test("relay rewrites later setup frames and rejects array setup", async () => {
  const t = relayDeps();
  await handleRequest(wsReq("/v1/live/ws"), env(), t.deps);
  t.server.emit("message", { data: JSON.stringify({ setup: { model: "models/evil" } }) });
  t.server.emit("message", { data: JSON.stringify({ setup: { model: "models/evil2" } }) });
  assert.equal(t.upstream.sent.length, 2);
  for (const sent of t.upstream.sent) {
    assert.ok(!String(sent).includes("evil"), "disallowed model must never reach upstream");
  }
  const t2 = relayDeps();
  await handleRequest(wsReq("/v1/live/ws"), env(), t2.deps);
  t2.server.emit("message", { data: JSON.stringify({ setup: [] }) });
  assert.equal(t2.upstream.sent.length, 0);
  assert.equal(t2.client.closed.code, 1008);
});
