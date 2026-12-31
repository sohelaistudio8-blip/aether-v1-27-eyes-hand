package com.yasin.assistant.net

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * AETHER 1.27.0 hook: client for the self-hosted AETHER Voice Server (aether-voice-server/).
 *
 * STATUS: ready hook only. It is OFF by default (Prefs.aetherVoiceServerEnabled=false) and is
 * NOT wired into the 1.26.0 live-call path, so the current voice engine and provider fallback
 * (Gemini Live -> streaming Gemini TTS -> ElevenLabs -> Android TTS only if its switch is on)
 * stay exactly the same. When the owner turns it on in a later version, this client sends the
 * text to POST /v1/tts with a Bearer token and returns the real WAV bytes from the server.
 *
 * Security: the token is sent only in the Authorization header over HTTPS (plain HTTP is
 * allowed only for loopback / private LAN hosts for local tests). The token is never logged
 * or put into an error text.
 */
object SelfHostedVoice {
    const val ENDPOINT_TTS = "/v1/tts"
    const val ENDPOINT_HEALTH = "/health"
    const val DEFAULT_PROFILE = "companion_female"
    const val HEADER_ENGINE = "X-Aether-Engine"
    const val HEADER_VOICE = "X-Aether-Voice"
    const val HEADER_TTFA_MS = "X-Aether-Ttfa-Ms"
    const val MIN_TOKEN_LEN = 8
    const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024

    data class Reply(
        val bytes: ByteArray?,
        val error: String,
        val status: Int,
        val engine: String = "",
        val voice: String = "",
        val ttfaMs: Int = 0,
        val contentType: String = ""
    ) {
        val ok: Boolean get() = bytes != null && bytes.isNotEmpty() && error.isEmpty()
    }

    /** Returns null when the configuration can be used, else a short reason code. */
    fun validateConfig(baseUrl: String, token: String): String? {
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
        if (token.trim().length < MIN_TOKEN_LEN) return "token_too_short"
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

    /** Companion profile mapping: the server keeps the same female companion voice per language. */
    fun profileFor(lang: String, gender: String): String {
        val male = gender.equals("male", ignoreCase = true)
        return when (lang.lowercase()) {
            "bn" -> if (male) "aether_bengali_male" else "aether_bengali_female"
            else -> if (male) "aether_english_male" else "aether_english_female"
        }
    }

    /** Minimal JSON body (org.json is not used so the JVM unit test has no Android dependency). */
    fun buildBody(text: String, language: String, profile: String, speed: Float): String {
        val lang = if (language == "bn" || language == "en") language else "auto"
        val sp = String.format(java.util.Locale.US, "%.2f", speed.coerceIn(0.5f, 2.0f))
        return "{\"text\":" + jsonString(text) + ",\"language\":" + jsonString(lang) +
            ",\"profile\":" + jsonString(profile) + ",\"speed\":" + sp + ",\"format\":\"wav\"}"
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

    /** Maps an HTTP status from the voice server to the same error codes the app already shows. */
    fun errorForStatus(status: Int): String = when {
        status in 200..299 -> ""
        status == 401 || status == 403 -> "key_rejected"
        status == 404 -> "model_missing"
        status == 413 -> "too_long"
        status == 422 -> "bad_request"
        status == 429 -> "rate_limited"
        status == 503 || status == 504 -> "server"
        status in 500..599 -> "server"
        else -> "http_$status"
    }

    fun isWav(bytes: ByteArray): Boolean {
        if (bytes.size < 44) return false
        return bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() && bytes[11] == 'E'.code.toByte()
    }

    private fun urlFor(baseUrl: String, path: String): String = baseUrl.trim().trimEnd('/') + path

    /**
     * Synthesizes [text] with the self-hosted server. Blocking call: use on Dispatchers.IO.
     * Never throws; every failure is returned as a Reply with a short error code.
     */
    fun synthesize(
        baseUrl: String,
        token: String,
        text: String,
        language: String,
        gender: String = "female",
        speed: Float = 1.0f,
        profile: String = "",
        connectTimeoutMs: Int = 8000,
        readTimeoutMs: Int = 30000
    ): Reply {
        val cfgErr = validateConfig(baseUrl, token)
        if (cfgErr != null) return Reply(null, cfgErr, 0)
        val clean = text.trim()
        if (clean.isEmpty()) return Reply(null, "empty_text", 0)
        val prof = profile.ifBlank { profileFor(language, gender) }
        val body = buildBody(clean, language, prof, speed).toByteArray(Charsets.UTF_8)
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(urlFor(baseUrl, ENDPOINT_TTS)).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                doOutput = true
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "audio/wav")
                setRequestProperty("Authorization", "Bearer " + token.trim())
                setFixedLengthStreamingMode(body.size)
            }
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            val contentType = conn.contentType.orEmpty()
            val engine = conn.getHeaderField(HEADER_ENGINE).orEmpty()
            val voice = conn.getHeaderField(HEADER_VOICE).orEmpty()
            val ttfa = conn.getHeaderField(HEADER_TTFA_MS)?.toIntOrNull() ?: 0
            if (code !in 200..299) {
                // Read a small part of the error body for the log; never include the token.
                try {
                    conn.errorStream?.use { input -> val buf = ByteArray(512); var off = 0; while (off < 512) { val n = try { input.read(buf, off, 512 - off) } catch (e: Exception) { -1 }; if (n <= 0) break; off += n }; buf.copyOf(off) }
                } catch (e: Exception) {
                }
                return Reply(null, errorForStatus(code), code, engine, voice, ttfa, contentType)
            }
            val bytes = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_RESPONSE_BYTES) return Reply(null, "bad_audio", code, engine, voice, ttfa, contentType)
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            if (bytes.isEmpty()) return Reply(null, "no_audio", code, engine, voice, ttfa, contentType)
            if (!isWav(bytes)) return Reply(null, "bad_audio", code, engine, voice, ttfa, contentType)
            return Reply(bytes, "", code, engine, voice, ttfa, contentType)
        } catch (e: SocketTimeoutException) {
            return Reply(null, "timeout", 0)
        } catch (e: IOException) {
            return Reply(null, "network", 0)
        } catch (e: Exception) {
            return Reply(null, "network", 0)
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
            }
        }
    }
}
