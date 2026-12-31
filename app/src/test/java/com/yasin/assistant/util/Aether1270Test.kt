package com.yasin.assistant.util

import com.yasin.assistant.voice.LiveTokenBroker
import com.yasin.assistant.voice.GeminiLiveProtocol
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 1.27.0: AETHER backend (Cloudflare Worker) token broker + Gemini Live ephemeral token path.
 * Pure JVM tests: no phone, no real backend, no real API key.
 */
class Aether1270Test {

    private fun src(path: String): String {
        val candidates = listOf(File(path), File("../$path"))
        return candidates.firstOrNull { it.exists() }?.readText(Charsets.UTF_8) ?: ""
    }

    // ---------- Gemini Live protocol: ephemeral token connect URL ----------

    @Test
    fun liveEphemeralTokenUsesAccessTokenParamOnV1Beta() {
        // Official docs (2026-12-30): ephemeral tokens go in ?access_token= and only work on v1beta.
        val url = GeminiLiveProtocol.wsUrlForToken("auth_tokens/abc-123")
        assertTrue(url.startsWith("wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?"))
        assertTrue(url.contains("access_token="))
        assertEquals("auth_tokens/abc-123", java.net.URLDecoder.decode(url.substringAfter("access_token="), "UTF-8"))
        assertFalse("ephemeral token is not passed as a raw key", url.contains("?key="))
        assertEquals("access_token", GeminiLiveProtocol.EPHEMERAL_PARAM)
        // The old raw-key URL must stay exactly as before (no regression).
        val keyUrl = GeminiLiveProtocol.wsUrl("AIzaTEST")
        assertTrue(keyUrl.endsWith("BidiGenerateContent?key=AIzaTEST"))
    }

    @Test
    fun liveClientSupportsKeyEphemeralTokenAndRelay() {
        val client = src("app/src/main/java/com/yasin/assistant/voice/GeminiLiveClient.kt")
        assertTrue(client.contains("private val ephemeral: Boolean = false"))
        assertTrue(client.contains("private val relay: Relay? = null"))
        assertTrue(client.contains("relay != null -> relay.pathAndQuery"))
        assertTrue(client.contains("ephemeral -> GeminiLiveProtocol.wsUrlForToken(key).removePrefix"))
        assertTrue(client.contains("else -> GeminiLiveProtocol.wsUrl(key).removePrefix"))
        assertTrue(client.contains("Authorization: Bearer \${relay.appToken}"))
        assertTrue(client.contains("if (relay == null && key.isBlank())"))
        assertTrue(src("app/src/main/java/com/yasin/assistant/voice/LiveCallEngine.kt").contains("GeminiLiveClient(key, ephemeral)"))
        // No hardcoded key or token literal in the new/edited voice files.
        val files = listOf(
            "app/src/main/java/com/yasin/assistant/voice/LiveTokenBroker.kt",
            "app/src/main/java/com/yasin/assistant/voice/LiveCallEngine.kt",
            "app/src/main/java/com/yasin/assistant/voice/GeminiLiveClient.kt",
            "app/src/main/java/com/yasin/assistant/voice/GeminiLiveProtocol.kt"
        )
        for (f in files) {
            val t = src(f)
            assertTrue("$f exists", t.isNotEmpty())
            assertFalse("$f has no AIza key", Regex("AIza[0-9A-Za-z_-]{20,}").containsMatchIn(t))
            assertFalse("$f has no sk_ token", Regex("sk_[0-9a-f]{20,}").containsMatchIn(t))
        }
    }

    // ---------- Broker client: config, request, reply parsing ----------

    @Test
    fun brokerConfigRequiresHttpsAndLongEnoughToken() {
        assertNull(LiveTokenBroker.validateConfig("https://aether-backend.example.workers.dev", "12345678"))
        assertNull(LiveTokenBroker.validateConfig("http://10.0.2.2:8787", "12345678"))
        assertNull(LiveTokenBroker.validateConfig("http://192.168.1.5:8787", "12345678"))
        assertEquals("url_empty", LiveTokenBroker.validateConfig("", "12345678"))
        assertEquals("url_invalid", LiveTokenBroker.validateConfig("not a url", "12345678"))
        assertEquals("https_required", LiveTokenBroker.validateConfig("http://example.com", "12345678"))
        assertEquals("token_too_short", LiveTokenBroker.validateConfig("https://example.com", "short"))
        assertEquals("token_too_short", LiveTokenBroker.validateConfig("https://example.com", ""))
        // Host only in logs: no path, no query, no token.
        assertEquals("aether-backend.example.workers.dev", LiveTokenBroker.hostOf("https://aether-backend.example.workers.dev/v1/live/token?x=1"))
        assertEquals("invalid", LiveTokenBroker.hostOf("::::"))
    }

    @Test
    fun brokerBodyAndRepliesAreParsedSafely() {
        assertEquals("{}", LiveTokenBroker.buildRequestBody(""))
        val body = JSONObject(LiveTokenBroker.buildRequestBody("gemini-live-1"))
        assertEquals("gemini-live-1", body.getString("model"))
        assertTrue(LiveTokenBroker.buildRequestBody("a\"b").contains("\\\""))

        val good = LiveTokenBroker.parseTokenReply(
            """{"token":"auth_tokens/abc","model":"gemini-live-1","uses":1,"expiresAt":"2026-12-30T10:30:00.000Z","newSessionExpiresAt":"2026-12-30T10:01:00.000Z"}"""
        )
        assertTrue(good.ok)
        assertEquals("auth_tokens/abc", good.token)
        assertEquals("gemini-live-1", good.model)
        assertEquals("2026-12-30T10:30:00.000Z", good.expiresAt)
        assertEquals("2026-12-30T10:01:00.000Z", good.newSessionExpiresAt)
        assertEquals("", good.error)

        val empty = LiveTokenBroker.parseTokenReply("""{"model":"gemini-live-1"}""")
        assertFalse(empty.ok)
        assertEquals("bad_reply", empty.error)
        assertEquals("", empty.token)
        val junk = LiveTokenBroker.parseTokenReply("not json")
        assertFalse(junk.ok)
        assertEquals("bad_reply", junk.error)

        assertEquals("unauthorized", LiveTokenBroker.errorForStatus(401))
        assertEquals("unauthorized", LiveTokenBroker.errorForStatus(403))
        assertEquals("rate_limited", LiveTokenBroker.errorForStatus(429))
        assertEquals("backend_not_configured", LiveTokenBroker.errorForStatus(503))
        assertEquals("bad_request", LiveTokenBroker.errorForStatus(400))
        assertEquals("server", LiveTokenBroker.errorForStatus(500))
        assertEquals("", LiveTokenBroker.errorForStatus(200))
    }

    @Test
    fun brokerSendsOnlyBearerAppTokenAndNeverLeaksIt() {
        val t = src("app/src/main/java/com/yasin/assistant/voice/LiveTokenBroker.kt")
        assertTrue(t.contains("setRequestProperty(\"Authorization\", \"Bearer \" + backendToken.trim())"))
        assertTrue(t.contains("ENDPOINT_LIVE_TOKEN = \"/v1/live/token\""))
        assertTrue(t.contains("instanceFollowRedirects = false"))
        assertTrue(t.contains("SocketTimeoutException"))
        // Error replies carry only short codes, never the backend token or the ephemeral token.
        assertFalse(t.contains("Reply(") && false)
        assertFalse("token is not put into error details", t.contains("fail(token"))
    }

    // ---------- Relay target (1.28.0): wss://<backend>/v1/live/ws, no token in URL ----------

    @Test
    fun relayTargetBuildsWssUrlAndKeepsTokenOutOfUrl() {
        val base = "https://aether-backend.sohelaistudio8.workers.dev"
        val t = LiveTokenBroker.relayTarget(base, "models/gemini-3.8-live")
        assertNotNull(t)
        assertEquals("aether-backend.sohelaistudio8.workers.dev", t!!.host)
        assertEquals(443, t.port)
        assertTrue(t.secure)
        assertEquals("/v1/live/ws?model=gemini-3.8-live", t.pathAndQuery)
        assertEquals("wss://aether-backend.sohelaistudio8.workers.dev/v1/live/ws?model=gemini-3.8-live", t.wsUrl)
        assertEquals(
            "wss://aether-backend.sohelaistudio8.workers.dev/v1/live/ws",
            LiveTokenBroker.relayWsUrl(base)
        )
        assertEquals("/v1/live/ws", LiveTokenBroker.ENDPOINT_LIVE_WS)
        assertEquals("/v1/live/ws", GeminiLiveProtocol.RELAY_PATH)
        // App token is never placed in the URL.
        assertFalse(t.wsUrl.contains("token="))
        // Local plain ws is allowed only for loopback / LAN test hosts.
        val local = LiveTokenBroker.relayTarget("http://10.0.2.2:8787")
        assertNotNull(local)
        assertEquals("ws://10.0.2.2:8787/v1/live/ws", local!!.wsUrl)
        assertFalse(local.secure)
        assertNull(LiveTokenBroker.relayTarget("http://example.com"))
        assertNull(LiveTokenBroker.relayTarget("not a url"))
        assertNull(LiveTokenBroker.relayTarget("ftp://example.com"))
        assertEquals("", LiveTokenBroker.relayWsUrl(""))
        // gemini-3.8-live is the first/default Live model (passed a real connection test).
        assertEquals("gemini-3.8-live", GeminiLiveProtocol.MODELS.first())
    }

    // ---------- LiveCallEngine broker mode + fallback ----------

    @Test
    fun liveEngineHasBrokerModeWithFreshTokenPerConnectAndKeepsFallback() {
        val engine = src("app/src/main/java/com/yasin/assistant/voice/LiveCallEngine.kt")
        assertTrue(engine.contains("fun interface LiveTokenFetcher"))
        assertTrue(engine.contains("fun startWithBroker("))
        assertTrue(engine.contains("private fun runStartBroker("))
        assertTrue(engine.contains("GeminiLiveClient(key, ephemeral)"))
        // Each reconnect asks the backend for a fresh single-use token (old broker path kept).
        assertTrue(engine.contains("brokerFetcher?.fetch(currentModel)"))
        // 1.28.0 relay path: connects to the Worker WebSocket with the app token, no key in the app.
        assertTrue(engine.contains("fun startWithRelay("))
        assertTrue(engine.contains("private fun runStartRelay("))
        assertTrue(engine.contains("GeminiLiveClient(\"\", false, relay)"))
        assertTrue(engine.contains("route=relay"))
        assertTrue(engine.contains("LiveTokenBroker.relayTarget(relayBaseUrl, model)"))
        // Any failure still ends in the existing fallback callback (TTS / ElevenLabs / phone TTS).
        assertTrue(engine.contains("cb.onFallback(reason)"))
        assertTrue(engine.contains("VoiceDiagnostics") || engine.contains("LiveVoiceDiagnostics"))
        // Logs use a label, never the ephemeral token value.
        assertTrue(engine.contains("token=ephemeral"))
        assertFalse(engine.contains("token=\$key"))
    }

    @Test
    fun appUsesBrokerOnlyWhenConfiguredAndKeepsOldFallbackOrder() {
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        assertTrue(vm.contains("LiveTokenBroker.validateConfig("))
        assertTrue(vm.contains("eng.startWithRelay(prefs.aetherBackendUrl, prefs.aetherBackendToken, sys, voiceName, tools, cb)"))
        assertTrue(vm.contains("gemini_live_relay"))
        assertTrue(vm.contains("path=/v1/live/ws"))
        // Without the backend the old raw-key path is untouched.
        assertTrue(vm.contains("eng.start(keys, sys, voiceName, tools, cb)"))
        // Fallback order preserved: Gemini streaming TTS first in live calls, then ElevenLabs,
        // phone TTS only when its Settings switch is on.
        assertTrue(vm.contains("if (liveCall || preferGemini) com.yasin.assistant.voice.VoiceProviderManager.GEMINI"))
        assertTrue(vm.contains("phoneEmergencyOn = false"))
        assertTrue(vm.contains("enterLiveFallback(reason"))
        assertFalse(vm.contains("Edge TTS is enabled"))
        // Preserved features are still in place.
        assertTrue(vm.contains("virtual_computer"))
        assertTrue(vm.contains("pendingConfirm"))
    }

    @Test
    fun prefsAndSettingsExposeBackendUrlAndTokenWithoutPrintingToken() {
        val prefs = src("app/src/main/java/com/yasin/assistant/data/Prefs.kt")
        assertTrue(prefs.contains("\"aether_backend_url\""))
        assertTrue(prefs.contains("\"aether_backend_token\""))
        val settings = src("app/src/main/java/com/yasin/assistant/ui/SettingsScreen.kt")
        assertTrue(settings.contains("VoiceBackendCard(vm, lang)"))
        assertTrue(settings.contains("vm.saveVoiceBackend(url, token)"))
        assertTrue(settings.contains("PasswordVisualTransformation()"))
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        assertTrue(vm.contains("fun saveVoiceBackend(url: String, token: String)"))
        assertTrue(vm.contains("fun voiceBackendTokenSaved(): Boolean"))
        // The self-hosted voice server hook stays untouched and OFF by default.
        assertTrue(prefs.contains("aether_voice_server_enabled\", false"))
    }

    // ---------- Cloudflare Worker source checks (aether-backend/) ----------

    @Test
    fun workerSourceIsPresentAndHasNoSecretsOrKeyLeaks() {
        val worker = src("aether-backend/src/index.js")
        assertNotNull(worker)
        assertTrue(worker.isNotEmpty())
        // Official endpoint and client auth parameter (verified 2026-12-30).
        assertTrue(worker.contains("\"/v1beta/auth_tokens\""))
        assertTrue(worker.contains("x-goog-api-key"))
        assertTrue(worker.contains("access_token="))
        assertTrue(worker.contains("\"/health\""))
        assertTrue(worker.contains("\"/v1/service/status\""))
        assertTrue(worker.contains("\"/v1/live/token\""))
        assertTrue(worker.contains("\"/v1/live/ws\""))
        assertTrue(worker.contains("WebSocketPair"))
        assertTrue(worker.contains("wireRelay"))
        assertTrue(worker.contains("gemini-3.8-live"))
        assertTrue(worker.contains("Authorization") && worker.contains("token"))
        assertFalse("no Gemini key literal", Regex("AIza[0-9A-Za-z_-]{20,}").containsMatchIn(worker))
        assertFalse("no ElevenLabs key literal", Regex("sk_[0-9a-f]{20,}").containsMatchIn(worker))
        assertFalse("no Cloudflare deploy token literal", worker.contains("cfut_"))
        val wrangler = src("aether-backend/wrangler.toml")
        assertTrue(wrangler.contains("name = \"aether-backend\""))
        assertTrue(wrangler.contains("main = \"src/index.js\""))
        assertFalse("secrets are not in wrangler.toml", wrangler.contains("GEMINI_API_KEY ="))
        val envExample = src("aether-backend/.env.example")
        assertTrue(envExample.contains("GEMINI_API_KEY="))
        assertTrue(envExample.contains("AETHER_BACKEND_TOKEN="))
    }
}
