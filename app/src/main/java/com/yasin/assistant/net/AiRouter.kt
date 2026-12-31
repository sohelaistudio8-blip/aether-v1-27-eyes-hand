package com.yasin.assistant.net

import android.util.Log
import com.yasin.assistant.data.Prefs
import com.yasin.assistant.data.Providers
import org.json.JSONArray
import org.json.JSONObject

/** Thrown when every configured AI provider failed. Callers show one short friendly line. */
class AiUnavailableException(cause: Throwable? = null) : Exception("AI unavailable", cause)

/**
 * Runs one AI request over the provider chain: the active provider first, then Gemini, Groq
 * and OpenAI when a key is saved. Handles:
 * - Gemini 3 thought signatures (kept unchanged, dummy signature added when one is missing)
 * - 404 / model-not-found: retries with a fallback model and saves it as the new default
 * - 400 thought_signature: retries once with thinking off, then moves to the next provider
 * - 401/403/429/5xx/network: retries once, then moves to the next provider
 * The path used is written to logcat with tag AETHER_AI.
 */
object AiRouter {

    private const val TAG = "AETHER_AI"

    data class Target(val providerId: String, val baseUrl: String, val apiKey: String, val model: String)

    private fun list(prefs: Prefs): List<Target> {
        val out = ArrayList<Target>()
        val primary = Target(prefs.providerId, prefs.baseUrl, prefs.apiKey.trim(), prefs.model.trim())
        if (primary.apiKey.isNotBlank() && primary.baseUrl.isNotBlank()) out.add(primary)
        for (id in listOf("gemini", "groq", "zai", "openrouter", "openai")) {
            if (out.any { it.providerId == id && it.apiKey.isNotBlank() }) continue
            val key = prefs.keyFor(id)
            if (key.isNotBlank()) {
                out.add(Target(id, Providers.byId(id).baseUrl, key, prefs.modelFor(id)))
            }
        }
        return out
    }

    private fun targets(prefs: Prefs): List<Target> = list(prefs)

    /** 1.22.0: keys for one target in healthy round-robin order (legacy single key still works). */
    private fun keysOf(prefs: Prefs, t: Target): List<String> {
        val keys = prefs.keysFor(t.providerId).ifEmpty { listOf(t.apiKey) }.filter { it.isNotBlank() }
        if (keys.isEmpty()) return emptyList()
        return try {
            com.yasin.assistant.brain.BrainRuntime.orderedKeys(t.providerId, keys)
        } catch (e: Exception) {
            keys
        }
    }

    private fun recordKey(prefs: Prefs, t: Target, keys: List<String>, key: String, err: Throwable?, tokensIn: Int = 0, tokensOut: Int = 0) {
        try {
            if (err == null) {
                com.yasin.assistant.brain.BrainRuntime.recordKey(t.providerId, keys, key, ok = true, tokensIn = tokensIn, tokensOut = tokensOut)
            } else {
                val kind = when (err) {
                    is LlmException -> com.yasin.assistant.brain.NetBrainExecutor.classify(err).kind
                    is java.io.IOException -> com.yasin.assistant.brain.FailKind.NETWORK
                    else -> com.yasin.assistant.brain.FailKind.UNKNOWN
                }
                com.yasin.assistant.brain.BrainRuntime.recordKey(t.providerId, keys, key, ok = false, kind = kind)
            }
        } catch (e: Exception) {
        }
    }

    private fun isGemini(t: Target): Boolean =
        t.providerId == "gemini" || LlmClient.isGemini(t.baseUrl)

    /** Reads a thought signature from every field Google or a gateway uses. */
    private fun sigOf(o: JSONObject?): String? {
        if (o == null) return null
        val direct = o.optString("thoughtSignature", "").ifBlank { null }
            ?: o.optString("thought_signature", "").ifBlank { null }
        if (direct != null) return direct
        val google = o.optJSONObject("extra_content")?.optJSONObject("google") ?: o.optJSONObject("google")
        return google?.optString("thought_signature", "")?.ifBlank { null }
            ?: google?.optString("thoughtSignature", "")?.ifBlank { null }
    }

    /**
     * Copies messages for one provider.
     * Gemini: every function call of the current turn keeps its own signature unchanged; when one
     * is missing the safe dummy signature is used, so a bare function call is NEVER sent.
     * The signature is placed on the tool call (extra_content.google.thought_signature) and on the
     * assistant message (thoughtSignature) because different Google gateways read different fields.
     * Stale tool calls with no matching tool result are dropped.
     * Other providers (Groq, OpenAI...): a clean copy with every Gemini-only field stripped.
     */
    fun prepareMessages(messages: JSONArray, gemini: Boolean, forceDummy: Boolean = false): JSONArray {
        val out = JSONArray()
        val resultIds = HashSet<String>()
        for (i in 0 until messages.length()) {
            val m = messages.optJSONObject(i) ?: continue
            if (m.optString("role") == "tool") {
                val id = m.optString("tool_call_id")
                if (id.isNotEmpty()) resultIds.add(id)
            }
        }
        for (i in 0 until messages.length()) {
            val m = messages.optJSONObject(i) ?: continue
            val role = m.optString("role")
            val tcs = m.optJSONArray("tool_calls")
            if (role == "assistant" && tcs != null) {
                val firstId = tcs.optJSONObject(0)?.optString("id", "").orEmpty()
                // Never send a function call whose tool result is not in the request (stale/broken history).
                if (firstId.isNotEmpty() && firstId !in resultIds) {
                    Log.w(TAG, "dropped stale tool call $firstId with no tool result")
                    continue
                }
                val anySig = sigOf(m)
                val content = if (m.isNull("content")) "" else m.optString("content", "")
                val copy = JSONObject().put("role", "assistant").put("content", content)
                val newCalls = JSONArray()
                var firstUse: String? = null
                for (k in 0 until tcs.length()) {
                    val tc = tcs.optJSONObject(k) ?: continue
                    val fn = tc.optJSONObject("function") ?: JSONObject()
                    val o = JSONObject().put("id", tc.optString("id", "call_$k"))
                        .put("type", tc.optString("type", "function"))
                        .put("function", JSONObject().put("name", fn.optString("name")).put("arguments", fn.optString("arguments", "{}")))
                    if (gemini) {
                        val sig = sigOf(tc)
                        // Parallel calls: only the first call carries the step signature.
                        val use = sig ?: if (k == 0) (anySig ?: LlmClient.DUMMY_SIGNATURE) else null
                        if (use != null) {
                            if (firstUse == null) firstUse = use
                            o.put("extra_content", JSONObject().put("google", JSONObject().put("thought_signature", use)))
                        }
                    }
                    newCalls.put(o)
                }
                copy.put("tool_calls", newCalls)
                if (gemini) {
                    // Message-level field read by some Google-compatible gateways.
                    copy.put("thoughtSignature", firstUse ?: anySig ?: LlmClient.DUMMY_SIGNATURE)
                }
                out.put(copy)
            } else if (role == "tool") {
                val id = m.optString("tool_call_id")
                if (id.isNotEmpty() && id !in resultIds) continue
                val content = if (m.isNull("content")) "" else m.optString("content", "")
                out.put(JSONObject().put("role", "tool").put("tool_call_id", id).put("content", content))
            } else if (role == "assistant") {
                val content = if (m.isNull("content")) "" else m.optString("content", "")
                val o = JSONObject().put("role", "assistant").put("content", content)
                if (gemini) {
                    val sig = sigOf(m)
                    if (sig != null) o.put("thoughtSignature", sig)
                }
                out.put(o)
            } else {
                // system / user: clean copy of only the standard OpenAI fields.
                val o = JSONObject().put("role", role).put("content", m.opt("content") ?: "")
                if (role == "user" && m.has("name") && m.optString("name").isNotBlank()) o.put("name", m.optString("name"))
                out.put(o)
            }
        }
        return out
    }

    private fun tryChat(prefs: Prefs, t: Target, messages: JSONArray, tools: JSONArray): LlmClient.Reply {
        val gem = isGemini(t)
        val prepared = prepareMessages(messages, gem)
        try {
            val r = LlmClient.chat(t.baseUrl, t.apiKey, t.model, prepared, tools)
            Log.i(TAG, "chat ok via ${t.providerId}/${t.model}")
            return r
        } catch (e: LlmException) {
            if (e.isModelMissing()) {
                val alt = fallbackFor(prefs, t)
                if (alt != null) {
                    Log.w(TAG, "model ${t.providerId}/${t.model} missing, retry with $alt")
                    try {
                        val r = LlmClient.chat(t.baseUrl, t.apiKey, alt, prepared, tools)
                        prefs.saveModelFor(t.providerId, alt)
                        Log.i(TAG, "model replaced with $alt for ${t.providerId}")
                        onModelSaved?.invoke(t.providerId, alt)
                        return r
                    } catch (e2: LlmException) {
                        if (!e2.isThoughtSignature()) throw e2
                    }
                }
            }
            if (e.isThoughtSignature()) {
                Log.w(TAG, "thought_signature error from ${t.providerId}/${t.model}; retry once with thinking off")
                val fixed = prepareMessages(messages, gem, forceDummy = true)
                try {
                    val r = LlmClient.chat(t.baseUrl, t.apiKey, t.model, fixed, tools, thinkingOff = true)
                    Log.i(TAG, "chat ok after thinking-off retry via ${t.providerId}")
                    return r
                } catch (e2: LlmException) {
                    if (e2.isModelMissing()) {
                        val alt = fallbackFor(prefs, t)
                        if (alt != null) {
                            try {
                                val r = LlmClient.chat(t.baseUrl, t.apiKey, alt, fixed, tools)
                                prefs.saveModelFor(t.providerId, alt)
                                onModelSaved?.invoke(t.providerId, alt)
                                return r
                            } catch (e3: LlmException) {
                                if (!e3.isThoughtSignature()) throw e3
                            }
                        }
                    }
                    throw e2
                }
            }
            if (e.isRetryable() && !e.isRateLimit()) {
                Log.w(TAG, "retry once after HTTP ${e.code} from ${t.providerId}")
                return try {
                    LlmClient.chat(t.baseUrl, t.apiKey, t.model, prepared, tools)
                } catch (e2: LlmException) {
                    if (e2.isModelMissing()) {
                        val alt = fallbackFor(prefs, t)
                        if (alt != null) {
                            val r = LlmClient.chat(t.baseUrl, t.apiKey, alt, prepared, tools)
                            prefs.saveModelFor(t.providerId, alt)
                            onModelSaved?.invoke(t.providerId, alt)
                            return r
                        }
                    }
                    throw e2
                }
            }
            throw e
        } catch (e: java.io.IOException) {
            Log.w(TAG, "network error from ${t.providerId}: ${e.javaClass.simpleName}")
            return try {
                LlmClient.chat(t.baseUrl, t.apiKey, t.model, prepared, tools)
            } catch (e2: LlmException) {
                if (e2.isModelMissing()) {
                    val alt = fallbackFor(prefs, t)
                    if (alt != null) {
                        val r = LlmClient.chat(t.baseUrl, t.apiKey, alt, prepared, tools)
                        prefs.saveModelFor(t.providerId, alt)
                        onModelSaved?.invoke(t.providerId, alt)
                        return r
                    }
                }
                throw e2
            }
        }
    }

    private fun fallbackFor(prefs: Prefs, t: Target): String? {
        val list = Providers.fallbackModels(t.providerId).filter { it != t.model }
        // A custom model that is not a known default: only try the known good default first.
        return list.firstOrNull { it != prefs.modelFor(t.providerId) } ?: list.firstOrNull()
    }

    /** Called when a model name is replaced automatically, so the UI can refresh. */
    @Volatile
    var onModelSaved: ((String, String) -> Unit)? = null

    /**
     * 1.22.0: Chat with tools over the fallback chain, rotating every saved key of each provider.
     * A failed key cools down alone; the next key of the same provider is tried before switching
     * provider. Throws AiUnavailableException when all keys and providers fail.
     */
    fun chat(prefs: Prefs, messages: JSONArray, tools: JSONArray): LlmClient.Reply {
        val list = targets(prefs)
        if (list.isEmpty()) throw AiUnavailableException()
        var last: Throwable? = null
        for (t in list) {
            val keys = keysOf(prefs, t)
            if (keys.isEmpty()) continue
            var providerFailed = false
            for (key in keys) {
                val target = t.copy(apiKey = key)
                try {
                    val r = tryChat(prefs, target, messages, tools)
                    recordKey(prefs, t, keys, key, null, r.tokensIn, r.tokensOut)
                    return r
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    last = e
                    recordKey(prefs, t, keys, key, e)
                    Log.w(TAG, "provider ${t.providerId} key …${key.takeLast(4)} failed: ${e.javaClass.simpleName} ${(e.message ?: "").take(100)}")
                    // Model/bad-request errors are not key problems: stop trying other keys.
                    val keyScoped = when (e) {
                        is LlmException -> com.yasin.assistant.brain.NetBrainExecutor.classify(e).kind.keyScoped
                        is java.io.IOException -> true
                        else -> false
                    }
                    if (!keyScoped) { providerFailed = true; break }
                }
            }
            if (!providerFailed) Log.w(TAG, "every key of ${t.providerId} failed, switching provider")
            Log.w(TAG, "switching to next provider after ${t.providerId}/${t.model}")
        }
        Log.w(TAG, "all providers failed after ${list.size} tries")
        throw AiUnavailableException(last)
    }

    /** Vision request (photos, screenshots, video frames) over the same fallback chain with key rotation. */
    fun vision(prefs: Prefs, prompt: String, imagesBase64: List<String>): String {
        val list = targets(prefs)
        if (list.isEmpty()) throw AiUnavailableException()
        var last: Throwable? = null
        for (t in list) {
            val keys = keysOf(prefs, t)
            for (key in keys) {
                try {
                    val r = LlmClient.visionMulti(t.baseUrl, key, t.model, prompt, imagesBase64)
                    if (r.startsWith("(no text")) {
                        val alt = Providers.fallbackModels(t.providerId).firstOrNull { it != t.model }
                        if (alt != null) {
                            try {
                                val r2 = LlmClient.visionMulti(t.baseUrl, key, alt, prompt, imagesBase64)
                                if (!r2.startsWith("(no text")) {
                                    recordKey(prefs, t, keys, key, null)
                                    return r2
                                }
                            } catch (e: Exception) {
                                if (e is LlmException && e.isModelMissing()) {
                                    prefs.saveModelFor(t.providerId, alt)
                                    onModelSaved?.invoke(t.providerId, alt)
                                }
                            }
                        }
                    }
                    if (!r.startsWith("(no text")) {
                        recordKey(prefs, t, keys, key, null)
                        return r
                    }
                    last = LlmException(200, r, "empty vision reply")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    last = e
                    recordKey(prefs, t, keys, key, e)
                    Log.w(TAG, "vision failed via ${t.providerId}: ${(e.message ?: "").take(100)}")
                    val keyScoped = e is LlmException && com.yasin.assistant.brain.NetBrainExecutor.classify(e).kind.keyScoped
                    if (!keyScoped) break
                }
            }
        }
        throw AiUnavailableException(last)
    }

    /** Listen to a short audio clip through Gemini (any saved Gemini key, rotating on failure). Returns null on failure. */
    fun geminiAudio(prefs: Prefs, prompt: String, audioBase64: String, mime: String): String? {
        val keys = prefs.keysFor("gemini").ifEmpty { listOf(prefs.keyFor("gemini")) }.filter { it.isNotBlank() }
        if (keys.isEmpty()) return null
        val models = LinkedHashSet<String>()
        val cur = prefs.modelFor("gemini")
        if (cur.contains("gemini", true)) models.add(cur)
        models.add("gemini-3.5-flash-lite")
        for (m in models) {
            for (key in keys) {
                try {
                    val r = LlmClient.geminiAudio(key, m, prompt, audioBase64, mime)
                    if (!r.startsWith("(no text")) return r
                } catch (e: Exception) {
                    Log.w(TAG, "gemini audio failed with $m: ${(e.message ?: "").take(80)}")
                }
            }
        }
        return null
    }

    private fun hasBangla(s: String): Boolean = s.any { it in '\u0980'..'\u09FF' }
    private fun hasArabic(s: String): Boolean = s.any { it in '\u0600'..'\u06FF' }
    private fun hasLatin(s: String): Boolean = s.count { it in 'a'..'z' || it in 'A'..'Z' } >= 4

    /** True when a Bangla-speech transcription is believable: has Bangla script and not Arabic script. */
    private fun goodBangla(s: String): Boolean = hasBangla(s) && !hasArabic(s)

    /** Result of the speech-to-text chain with the real cause of every failure. */
    data class TranscribeResult(
        val text: String?,
        val engine: String = "",
        val error: String = "",
        val tried: List<String> = emptyList(),
        val http: Int = 0,
        val body: String = ""
    ) {
        val ok: Boolean get() = !text.isNullOrBlank()
    }

    /** True when at least one speech-to-text engine has a key saved (Gemini audio, Groq, OpenAI). */
    fun hasSttKey(prefs: Prefs): Boolean =
        prefs.keyFor("gemini").isNotBlank() || prefs.keyFor("groq").isNotBlank() || prefs.keyFor("openai").isNotBlank()

    /** Speech-to-text chain for our own recorded audio: Gemini audio, then Groq Whisper, then OpenAI Whisper. */
    fun transcribe(prefs: Prefs, wavBytes: ByteArray, lang: String): String? =
        transcribeDetailed(prefs, wavBytes, lang).text

    /**
     * Same chain as [transcribe], but keeps the real cause of every failure:
     * engine, model, HTTP status, error body, script rejection and missing keys.
     */
    fun transcribeDetailed(prefs: Prefs, wavBytes: ByteArray, lang: String): TranscribeResult {
        if (wavBytes.isEmpty()) return TranscribeResult(null, "", "empty_audio", listOf("input: empty audio"))
        val b64 = android.util.Base64.encodeToString(wavBytes, android.util.Base64.NO_WRAP)
        // 1.15: speech to text stays locked to Bangla (never auto-switches to Arabic or English).
        val bn = true
        val prompt = "Transcribe this speech exactly as spoken, in BANGLA (Bengali) script only. The speaker is speaking Bangla. Never write Arabic script and never write English. Reply with only the Bangla transcription text."
        val tried = ArrayList<String>()
        var fallbackLatin: String? = null
        var lastHttp = 0
        var lastBody = ""
        var anyKey = false
        // 1. Gemini audio (all saved Gemini keys in healthy order).
        val gKeys = prefs.keysFor("gemini").ifEmpty { listOf(prefs.keyFor("gemini")) }.filter { it.isNotBlank() }
        if (gKeys.isEmpty()) {
            tried.add("gemini: no_key")
        } else {
            anyKey = true
            val models = LinkedHashSet<String>()
            val cur = prefs.modelFor("gemini")
            if (cur.contains("gemini", true) && !cur.contains("tts", true)) models.add(cur)
            models.add("gemini-3.5-flash-lite")
            for (m in models) {
              for (gKey in gKeys) {
                for (attempt in 0 until 2) {
                    try {
                        val g = LlmClient.geminiAudio(gKey, m, prompt, b64, "audio/wav")
                        if (!g.startsWith("(no text")) {
                            val clean = g.replace("```", "").trim().lines().firstOrNull { it.isNotBlank() }.orEmpty().trim('"', ' ')
                            if (clean.isNotEmpty() && clean.length < 600) {
                                if (goodBangla(clean)) {
                                    tried.add("gemini/$m: ok (${clean.length} chars)")
                                    return TranscribeResult(clean, "gemini", "", tried)
                                }
                                if (!hasArabic(clean)) fallbackLatin = clean
                                tried.add("gemini/$m attempt=$attempt: rejected script (not Bangla): ${clean.take(60)}")
                                continue
                            }
                            tried.add("gemini/$m attempt=$attempt: empty text")
                        } else {
                            tried.add("gemini/$m attempt=$attempt: no text in reply")
                        }
                    } catch (e: Exception) {
                        val code = (e as? LlmException)?.code ?: 0
                        lastHttp = code
                        lastBody = ((e as? LlmException)?.body ?: e.message.orEmpty()).replace(Regex("\\s+"), " ").take(300)
                        tried.add("gemini/$m attempt=$attempt HTTP $code: ${e.message.orEmpty().take(160)} ${lastBody.take(120)}")
                    }
                }
              }
            }
        }
        // 2. Groq / OpenAI Whisper with the Bangla language hint (stricter language lock).
        for (id in listOf("groq", "openai")) {
            val keys = prefs.keysFor(id).ifEmpty { listOf(prefs.keyFor(id)) }.filter { it.isNotBlank() }
            if (keys.isEmpty()) {
                tried.add("$id: no_key")
                continue
            }
            anyKey = true
            val base = if (id == "groq") "https://api.groq.com/openai/v1/audio/transcriptions" else "https://api.openai.com/v1/audio/transcriptions"
            val model = if (id == "groq") "whisper-large-v3-turbo" else "whisper-1"
            for (key in keys) {
            try {
                val r = LlmClient.whisperTranscribeDetailed(base, key, model, wavBytes, if (bn) "bn" else "")
                if (r.http !in 200..299) {
                    lastHttp = r.http
                    lastBody = r.error.take(300)
                    tried.add("$id/$model HTTP ${r.http}: ${r.error.take(200)}")
                    continue
                }
                val clean = r.text?.trim().orEmpty()
                if (clean.isEmpty()) {
                    tried.add("$id/$model: empty text")
                    continue
                }
                if (goodBangla(clean)) {
                    tried.add("$id/$model: ok (${clean.length} chars)")
                    return TranscribeResult(clean, id, "", tried, r.http)
                }
                if (!hasArabic(clean) && !hasLatin(clean)) {
                    tried.add("$id/$model: ok (no script markers)")
                    return TranscribeResult(clean, id, "", tried, r.http)
                }
                if (!hasArabic(clean)) fallbackLatin = fallbackLatin ?: clean
                tried.add("$id/$model: rejected script (not Bangla): ${clean.take(60)}")
            } catch (e: Exception) {
                tried.add("$id: exception ${e.javaClass.simpleName}: ${e.message.orEmpty().take(160)}")
            }
            }
        }
        if (!anyKey) return TranscribeResult(null, "", "no_key", tried, 0, "")
        if (bn) {
            if (!fallbackLatin.isNullOrBlank()) {
                tried.add("result: Bengali script not found, using fallback transcript")
                return TranscribeResult(fallbackLatin, "fallback", "", tried, lastHttp, lastBody)
            }
            return TranscribeResult(null, "", "no_bangla_transcript", tried, lastHttp, lastBody)
        }
        return TranscribeResult(null, "", "failed", tried, lastHttp, lastBody)
    }

    /** Replaces old saved model ids with the new working defaults. Safe to run on every start. */
    fun fixStaleModels(prefs: Prefs) {
        for (id in listOf("gemini", "groq")) {
            val saved = prefs.modelFor(id)
            if (Providers.isStale(id, saved) || saved.isBlank()) {
                val good = Providers.defaultOf(id)
                prefs.saveModelFor(id, good)
                if (prefs.providerId == id) prefs.model = good
                onModelSaved?.invoke(id, good)
                Log.i(TAG, "stale model for $id replaced with $good")
            }
            if (prefs.providerId == id && Providers.isStale(id, prefs.model)) {
                prefs.model = Providers.defaultOf(id)
            }
        }
    }

    /** Quiet startup check: replace stale model names, then probe candidates in order until one answers. */
    fun selfCheck(prefs: Prefs) {
        fixStaleModels(prefs)
        val t = Target(prefs.providerId, prefs.baseUrl, prefs.apiKey.trim(), prefs.model.trim())
        if (t.apiKey.isBlank() || t.baseUrl.isBlank()) return
        if (t.providerId !in listOf("gemini", "groq", "openai")) return
        val candidates = LinkedHashSet<String>()
        candidates.add(t.model)
        candidates.addAll(Providers.fallbackModels(t.providerId))
        for (m in candidates) {
            if (m.isBlank()) continue
            try {
                LlmClient.testConnection(t.baseUrl, t.apiKey, m)
                if (m != t.model) {
                    prefs.model = m
                    prefs.saveModelFor(t.providerId, m)
                    onModelSaved?.invoke(t.providerId, m)
                    Log.i(TAG, "self-check switched ${t.providerId} to $m")
                }
                return
            } catch (e: Exception) {
                Log.w(TAG, "self-check ${t.providerId}/$m failed: ${(e.message ?: "").take(80)}")
            }
        }
    }

    /** Simple result code for the "Test key" buttons: ok, key_empty, model_empty, bad_key, model_missing, limit, server, network, timeout. */
    fun testKey(baseUrl: String, model: String, key: String): String {
        if (key.trim().isEmpty()) return "key_empty"
        if (baseUrl.trim().isEmpty()) return "bad_url"
        if (model.trim().isEmpty()) return "model_empty"
        return try {
            LlmClient.testConnection(baseUrl, key, model)
            "ok"
        } catch (e: LlmException) {
            when {
                e.isThoughtSignature() -> "ok"
                e.isModelMissing() -> "model_missing"
                e.isAuth() -> "bad_key"
                e.isRateLimit() -> "limit"
                e.code >= 500 -> "server"
                e.code == 0 -> "network"
                else -> "bad_request"
            }
        } catch (e: java.net.SocketTimeoutException) {
            "timeout"
        } catch (e: Exception) {
            "network"
        }
    }
}
