package com.yasin.assistant.voice

/**
 * 1.26.0: one error classifier for every voice provider (Gemini Live, Gemini TTS, ElevenLabs).
 * Pure Kotlin, unit tested. No API key ever enters this file.
 *
 * - 429 quota exhausted ("You exceeded your current quota, please check your plan and billing
 *   details") is NOT a temporary rate limit: the key is done for that path and the engine moves to
 *   the next key/provider at once. A real rate limit (Retry-After, "rate limit") gets exponential
 *   backoff with jitter and obeys Retry-After.
 * - 404 (invalid model / endpoint), 401/403 (bad key / no permission) mark the path dead: the same
 *   key + model is never tried again in this session.
 */
object VoiceErrors {
    const val QUOTA_EXHAUSTED = "quota_exhausted"
    const val RATE_LIMITED = "rate_limited"
    const val KEY_REJECTED = "key_rejected"
    const val KEY_NOT_ALLOWED = "key_not_allowed_tts"
    const val FORBIDDEN = "forbidden"
    const val MODEL_MISSING = "model_missing"
    const val MODEL_REFUSED = "model_refused"
    const val VOICE_MISSING = "voice_missing"
    const val BAD_REQUEST = "bad_request"
    const val SERVER = "server"
    const val NETWORK = "network"
    const val TIMEOUT = "timeout"
    const val NO_AUDIO = "no_audio"
    const val BAD_AUDIO = "bad_audio"

    data class Classified(
        val code: String,
        val http: Int,
        /** True when the quota is gone (do not retry this key). */
        val quota: Boolean = false,
        /** True when waiting and trying the same key again can succeed. */
        val retryable: Boolean = false,
        /** Retry-After seconds from the server, 0 when absent. */
        val retryAfterSec: Int = 0
    )

    fun parseRetryAfter(value: String?): Int {
        val v = value?.trim().orEmpty()
        if (v.isEmpty()) return 0
        v.toIntOrNull()?.let { return it.coerceIn(0, 120) }
        return 0
    }

    private fun bodyOf(body: String?): String = body?.lowercase().orEmpty()

    /** Classify an HTTP reply of any voice engine. [engine] is "gemini", "gemini_live" or "elevenlabs". */
    fun classifyHttp(engine: String, status: Int, body: String?, retryAfterSec: Int = 0): Classified {
        val b = bodyOf(body)
        // Voice/account specific errors first (they can arrive with 400/404/422).
        if (b.contains("voice_not_found") || b.contains("voice not found")) return Classified(VOICE_MISSING, status)
        if (b.contains("invalid_api_key") || b.contains("invalid api key") || b.contains("api key not valid") ||
            b.contains("api_key_invalid")
        ) return Classified(KEY_REJECTED, status, retryable = false)
        if (engine != "elevenlabs" && (b.contains("permission_denied") || b.contains("permission denied"))) {
            return Classified(if (status == 403) KEY_NOT_ALLOWED else KEY_REJECTED, status)
        }
        val quotaWords = b.contains("exceeded your current quota") || b.contains("check your plan and billing") ||
            b.contains("billing details") || b.contains("billing is not enabled") || b.contains("insufficient_quota") ||
            b.contains("insufficient quota")
        val rateWords = b.contains("rate limit") || b.contains("rate_limit") || b.contains("too many requests") ||
            b.contains("requests per minute") || b.contains("tokens per minute")
        if (status == 429) {
            if (quotaWords || (b.contains("quota") && !rateWords)) {
                return Classified(QUOTA_EXHAUSTED, status, quota = true)
            }
            return Classified(RATE_LIMITED, status, retryable = true, retryAfterSec = retryAfterSec)
        }
        if (b.contains("quota") && !rateWords && status != 404) {
            // Gemini reports spent quota sometimes as 403/400 with "quota" in the body.
            return Classified(QUOTA_EXHAUSTED, status, quota = true)
        }
        return when (status) {
            401 -> Classified(KEY_REJECTED, status)
            402 -> Classified(QUOTA_EXHAUSTED, status, quota = true)
            403 -> Classified(if (engine == "elevenlabs") FORBIDDEN else KEY_NOT_ALLOWED, status)
            404 -> Classified(MODEL_MISSING, status)
            400, 422 -> if (engine == "elevenlabs") Classified(MODEL_REFUSED, status) else Classified(BAD_REQUEST, status)
            408 -> Classified(TIMEOUT, status, retryable = true)
            in 500..599 -> Classified(SERVER, status, retryable = true)
            in 200..299 -> Classified("", status)
            else -> Classified(NETWORK, status, retryable = false)
        }
    }

    /**
     * A path (key + model) that must never be retried in this session: wrong key, no permission,
     * model not available, or spent quota on that key.
     */
    fun isDeadPath(code: String): Boolean = when (code) {
        KEY_REJECTED, KEY_NOT_ALLOWED, FORBIDDEN, MODEL_MISSING, MODEL_REFUSED, QUOTA_EXHAUSTED -> true
        else -> false
    }

    /** Short Bangla + English meaning of a voice error code for the diagnostics and the log. */
    fun text(lang: String, code: String): String = VoiceProviderManager.errorText(lang, code)

    /**
     * Client-side reason for a closed Live WebSocket.
     * 1008 policy violation (bad key / not allowed) is a dead path; 1013 try again later / 1006
     * abnormal closure is temporary and gets a reconnect with backoff.
     */
    fun fromWsClose(closeCode: Int, reason: String): String {
        val r = reason.lowercase()
        if (r.contains("quota") || r.contains("resource_exhausted")) return QUOTA_EXHAUSTED
        if (r.contains("not found") || r.contains("not_found")) return MODEL_MISSING
        if (r.contains("api key") || r.contains("unauthenticated") || r.contains("permission")) return KEY_REJECTED
        return when (closeCode) {
            1008 -> KEY_REJECTED
            1011 -> SERVER
            1013 -> RATE_LIMITED
            else -> NETWORK
        }
    }
}

/**
 * Session cache of dead (key + model) paths so a 404/401/403/quota reply is never retried.
 * Only the last 4 characters of a key are stored, never the key itself.
 */
object DeadPathCache {
    private val entries = HashMap<String, Pair<String, Long>>()
    private const val TTL_MS = 10 * 60 * 1000L

    private fun keyOf(engine: String, keyTail: String, model: String): String = "$engine|$keyTail|$model"

    @Synchronized
    fun mark(engine: String, keyTail: String, model: String, code: String, now: Long = System.currentTimeMillis()) {
        entries[keyOf(engine, keyTail, model)] = code to now
    }

    @Synchronized
    fun isDead(engine: String, keyTail: String, model: String, now: Long = System.currentTimeMillis()): Boolean {
        val e = entries[keyOf(engine, keyTail, model)] ?: return false
        if (now - e.second > TTL_MS) {
            entries.remove(keyOf(engine, keyTail, model))
            return false
        }
        return true
    }

    @Synchronized
    fun codeOf(engine: String, keyTail: String, model: String): String = entries[keyOf(engine, keyTail, model)]?.first.orEmpty()

    @Synchronized
    fun clear() { entries.clear() }

    @Synchronized
    fun size(): Int = entries.size
}
