package com.yasin.assistant.voice

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder

/**
 * 1.27.0: client for the AETHER backend (Cloudflare Worker in aether-backend/).
 *
 * The backend keeps the real Gemini API key on the server and gives the app a short-lived
 * Gemini Live ephemeral token (Google `v1beta/auth_tokens`, used as `?access_token=` on the
 * Live WebSocket). The app sends only its own backend token, as `Authorization: Bearer ...`.
 *
 * Security: the backend token is sent only in the Authorization header over HTTPS (plain HTTP
 * only for loopback / private LAN hosts for local tests). Neither the backend token nor the
 * returned ephemeral token is ever logged or put into an error text.
 */
object LiveTokenBroker {
    const val ENDPOINT_LIVE_TOKEN = "/v1/live/token"
    const val ENDPOINT_LIVE_WS = "/v1/live/ws"
    const val ENDPOINT_HEALTH = "/health"
    const val ENDPOINT_STATUS = "/v1/service/status"
    const val MIN_TOKEN_LEN = 8
    const val MAX_RESPONSE_BYTES = 64 * 1024

    data class TokenReply(
        val token: String,
        val model: String,
        val expiresAt: String,
        val newSessionExpiresAt: String,
        val error: String,
        val status: Int
    ) {
        val ok: Boolean get() = token.isNotBlank() && error.isEmpty()

        companion object {
            fun fail(error: String, status: Int = 0): TokenReply =
                TokenReply("", "", "", "", error, status)
        }
    }

    /** Returns null when the configuration can be used, else a short reason code. */
    fun validateConfig(baseUrl: String, backendToken: String): String? {
        val u = baseUrl.trim()
        if (u.isEmpty()) return "url_empty"
        val parsed = try {
            URL(u)
        } catch (e: Exception) {
            return "url_invalid"
        }
        val scheme = parsed.protocol.lowercase()
        val host = parsed.host.lowercase()
        if (scheme != "https" && scheme != "http") return "url_invalid"
        if (scheme == "http" && !isLocalHost(host)) return "https_required"
        if (backendToken.trim().length < MIN_TOKEN_LEN) return "token_too_short"
        return null
    }

    /** Plain HTTP is accepted only for loopback, emulator host and private LAN addresses. */
    fun isLocalHost(host: String): Boolean {
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "10.0.2.2") return true
        val parts = host.split("."); if (parts.size != 4 || parts.any { it.toIntOrNull() !in 0..255 }) return false
        if (parts[0] == "10" || (parts[0] == "192" && parts[1] == "168")) return true
        if (host.startsWith("172.")) {
            val second = host.split(".").getOrNull(1)?.toIntOrNull() ?: return false
            return second in 16..31
        }
        return false
    }

    /** Host only, for logs. Never includes the token or query. */
    fun hostOf(baseUrl: String): String = try {
        URL(baseUrl.trim()).host.lowercase()
    } catch (e: Exception) {
        "invalid"
    }

    /** 1.28.0: strips an optional "models/" prefix from a model id. */
    fun normalizeModel(model: String): String = model.trim().removePrefix("models/")

    /** 1.28.0: connection facts for the Worker WebSocket relay. Never holds the app token. */
    data class RelayTarget(
        val wsUrl: String,
        val host: String,
        val port: Int,
        val pathAndQuery: String,
        val secure: Boolean
    )

    /**
     * 1.28.0: turns the saved backend URL into the Worker relay WebSocket target:
     * https://host -> wss://host/v1/live/ws (http -> ws only for loopback / private LAN tests).
     * The app token is sent in the Authorization header, never in the URL.
     */
    fun relayTarget(baseUrl: String, model: String = ""): RelayTarget? {
        val u = baseUrl.trim()
        if (u.isEmpty()) return null
        val parsed = try {
            URL(u)
        } catch (e: Exception) {
            return null
        }
        val scheme = parsed.protocol.lowercase()
        val host = parsed.host.lowercase()
        if (host.isEmpty()) return null
        val secure: Boolean
        val wsScheme: String
        when (scheme) {
            "https" -> {
                secure = true
                wsScheme = "wss"
            }
            "http" -> {
                if (!isLocalHost(host)) return null
                secure = false
                wsScheme = "ws"
            }
            else -> return null
        }
        val port = if (parsed.port > 0) parsed.port else if (secure) 443 else 80
        val basePath = parsed.path.orEmpty().trimEnd('/')
        val m = normalizeModel(model)
        val query = if (m.isEmpty()) "" else "?model=" + URLEncoder.encode(m, "UTF-8")
        val pathAndQuery = basePath + ENDPOINT_LIVE_WS + query
        val portPart = if ((secure && port == 443) || (!secure && port == 80)) "" else ":$port"
        return RelayTarget("$wsScheme://$host$portPart$pathAndQuery", host, port, pathAndQuery, secure)
    }

    /** Full relay WebSocket URL without the app token. Empty when the URL is not usable. */
    fun relayWsUrl(baseUrl: String, model: String = ""): String = relayTarget(baseUrl, model)?.wsUrl.orEmpty()

    fun buildRequestBody(model: String): String {
        val m = model.trim()
        if (m.isEmpty()) return "{}"
        return "{\"model\":" + jsonString(m) + "}"
    }

    private fun jsonString(s: String): String {
        val sb = StringBuilder("\"")
        for (ch in s) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) sb.append(String.format("\\u%04x", ch.code)) else sb.append(ch)
            }
        }
        return sb.append("\"").toString()
    }

    /** Parses the backend's 200 reply. Never throws. */
    fun parseTokenReply(body: String): TokenReply {
        val o = try {
            JSONObject(body)
        } catch (e: Exception) {
            return TokenReply.fail("bad_reply")
        }
        val token = o.optString("token", "").trim()
        if (token.isEmpty()) return TokenReply.fail("bad_reply")
        return TokenReply(
            token = token,
            model = o.optString("model", "").trim(),
            expiresAt = o.optString("expiresAt", "").trim(),
            newSessionExpiresAt = o.optString("newSessionExpiresAt", "").trim(),
            error = "",
            status = 200
        )
    }

    /** Maps a backend HTTP status to a short error code the app already understands. */
    fun errorForStatus(status: Int): String = when {
        status in 200..299 -> ""
        status == 401 || status == 403 -> "unauthorized"
        status == 429 -> "rate_limited"
        status == 503 -> "backend_not_configured"
        status == 413 -> "too_long"
        status == 400 || status == 422 -> "bad_request"
        status in 500..599 -> "server"
        else -> "http_$status"
    }

    /** Reads the short `error` field from a backend error body. Never includes secrets. */
    private fun backendError(body: String, status: Int): String {
        val code = try {
            JSONObject(body).optString("error", "").trim()
        } catch (e: Exception) {
            ""
        }
        return when (code) {
            "unauthorized" -> "unauthorized"
            "backend_token_missing", "gemini_key_missing" -> "backend_not_configured"
            "model_not_allowed" -> "bad_request"
            "gemini_rate_limited" -> "rate_limited"
            "gemini_key_rejected" -> "key_rejected"
            "gemini_unreachable", "gemini_upstream_error" -> "server"
            "not_found" -> "model_missing"
            else -> errorForStatus(status)
        }
    }

    private fun urlFor(baseUrl: String, path: String): String = baseUrl.trim().trimEnd('/') + path

    /**
     * Asks the backend for one Gemini Live ephemeral token. Blocking call: use on Dispatchers.IO.
     * Never throws; every failure is a TokenReply with error set and token blank.
     */
    fun fetchToken(
        baseUrl: String,
        backendToken: String,
        model: String = "",
        connectTimeoutMs: Int = 8000,
        readTimeoutMs: Int = 12000
    ): TokenReply {
        val cfgErr = validateConfig(baseUrl, backendToken)
        if (cfgErr != null) return TokenReply.fail(cfgErr)
        val body = buildRequestBody(model).toByteArray(Charsets.UTF_8)
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(urlFor(baseUrl, ENDPOINT_LIVE_TOKEN)).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Authorization", "Bearer " + backendToken.trim())
                setFixedLengthStreamingMode(body.size)
            }
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errText = try {
                    conn.errorStream?.use { input -> String(readBounded(input, 2048), Charsets.UTF_8) }.orEmpty()
                } catch (e: Exception) {
                    ""
                }
                return TokenReply.fail(backendError(errText, code), code)
            }
            val text = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_RESPONSE_BYTES) return TokenReply.fail("bad_reply", code)
                    out.write(buf, 0, n)
                }
                out.toString("UTF-8")
            }
            val reply = parseTokenReply(text)
            return if (reply.ok) reply.copy(status = code) else TokenReply.fail(reply.error, code)
        } catch (e: SocketTimeoutException) {
            return TokenReply.fail("timeout")
        } catch (e: IOException) {
            return TokenReply.fail("network")
        } catch (e: Exception) {
            return TokenReply.fail("network")
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
            }
        }
    }

    /** Bounded read without InputStream.readNBytes (API 33+; minSdk is 26). */
    private fun readBounded(input: java.io.InputStream, max: Int): ByteArray {
        val buf = ByteArray(max); var off = 0
        while (off < max) {
            val n = try { input.read(buf, off, max - off) } catch (e: Exception) { -1 }
            if (n <= 0) break
            off += n
        }
        return buf.copyOf(off)
    }
}
