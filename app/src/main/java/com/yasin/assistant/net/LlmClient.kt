package com.yasin.assistant.net

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One API failure with the HTTP code and the response text, so callers can decide what to do. */
class LlmException(val code: Int, val body: String, message: String) : IOException(message) {
    fun isThoughtSignature(): Boolean =
        code == 400 && (body.contains("thought_signature", true) || body.contains("thought signature", true))

    fun isModelMissing(): Boolean {
        val b = body.lowercase()
        return code == 404 ||
            (b.contains("model") && (b.contains("not found") || b.contains("not_found") ||
                b.contains("does not exist") || b.contains("not available") || b.contains("is not supported") ||
                b.contains("unknown model") || b.contains("invalid model")))
    }

    fun isAuth(): Boolean = code == 401 || code == 403 ||
        body.contains("API_KEY_INVALID", true) || body.contains("API key not valid", true) ||
        body.contains("incorrect api key", true) || body.contains("invalid api key", true)

    fun isRateLimit(): Boolean = code == 429 || body.contains("RESOURCE_EXHAUSTED", true) ||
        body.contains("rate limit", true) || body.contains("quota", true)

    fun isRetryable(): Boolean = code == 408 || code == 409 || code == 425 || code >= 500 || isRateLimit()
}

/**
 * Small client for any OpenAI-compatible /chat/completions endpoint.
 * Uses HttpURLConnection and org.json so the APK stays small.
 * Gemini 3 thought signatures are kept on each tool call and sent back unchanged.
 */
object LlmClient {

    /** Google's documented placeholder for a replayed function call that has no signature. */
    const val DUMMY_SIGNATURE = "skip_thought_signature_validator"

    data class ToolCall(
        val id: String,
        val name: String,
        val arguments: String,
        val thoughtSignature: String? = null
    )
    data class Reply(
        val content: String,
        val toolCalls: List<ToolCall>,
        val thoughtSignature: String? = null,
        val tokensIn: Int = 0,
        val tokensOut: Int = 0
    )

    /** Reads a thought signature from every field Google or a gateway uses, on an object or its google child. */
    private fun readSignature(o: JSONObject?): String? {
        if (o == null) return null
        val direct = o.optString("thoughtSignature", "").ifBlank { null }
            ?: o.optString("thought_signature", "").ifBlank { null }
        if (direct != null) return direct
        val google = o.optJSONObject("extra_content")?.optJSONObject("google") ?: o.optJSONObject("google")
        return google?.optString("thought_signature", "")?.ifBlank { null }
            ?: google?.optString("thoughtSignature", "")?.ifBlank { null }
    }

    private fun isAnthropic(baseUrl: String): Boolean = baseUrl.contains("anthropic.com", true)

    fun isGemini(baseUrl: String): Boolean =
        baseUrl.contains("generativelanguage.googleapis.com", true)

    fun chat(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: JSONArray,
        tools: JSONArray,
        thinkingOff: Boolean = false,
        readTimeoutMs: Int = 60000
    ): Reply {
        if (isAnthropic(baseUrl)) return anthropicChat(baseUrl, apiKey, model, messages, tools)
        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
        if (tools.length() > 0) {
            body.put("tools", tools)
            body.put("tool_choice", "auto")
        }
        if (thinkingOff && isGemini(baseUrl)) {
            // Ask Gemini 3 not to think on this retry. Ignored by other providers.
            body.put(
                "google",
                JSONObject().put("thinking_config", JSONObject().put("thinking_budget", 0).put("include_thoughts", false))
            )
        }
        val json = post(baseUrl, apiKey, body, readTimeoutMs)
        return parseReply(json)
    }

    /** Parses one non-streaming chat completion reply, including tool calls, signatures and token usage. */
    fun parseReply(json: JSONObject): Reply {
        val choices = json.optJSONArray("choices")
            ?: throw LlmException(200, json.toString().take(300), "Bad reply: no choices")
        if (choices.length() == 0) throw LlmException(200, json.toString().take(300), "Bad reply: empty choices")
        val msg = choices.getJSONObject(0).optJSONObject("message") ?: JSONObject()
        val content = msg.optString("content", "").let { if (it == "null") "" else it }
        // Some gateways put the signature on the whole message instead of the tool call.
        val msgSig = readSignature(msg)
        val calls = ArrayList<ToolCall>()
        val tc = msg.optJSONArray("tool_calls")
        if (tc != null) {
            for (i in 0 until tc.length()) {
                val o = tc.getJSONObject(i)
                val fn = o.optJSONObject("function") ?: continue
                // Gemini 3 OpenAI-compatible reply: tool_calls[i].extra_content.google.thought_signature
                // Also accept tool_calls[i].thought_signature / thoughtSignature and legacy function.thought_signature.
                val sig = readSignature(o) ?: readSignature(fn)
                calls.add(
                    ToolCall(
                        id = o.optString("id", "call_$i").ifBlank { "call_$i" },
                        name = fn.optString("name", ""),
                        arguments = fn.optString("arguments", "{}").let { if (it.isBlank()) "{}" else it },
                        thoughtSignature = sig
                    )
                )
            }
        }
        val usage = json.optJSONObject("usage")
        val tin = usage?.optInt("prompt_tokens", 0) ?: 0
        val tout = usage?.optInt("completion_tokens", 0) ?: 0
        return Reply(content, calls, msgSig, tin, tout)
    }

    /**
     * 1.22.0: streaming chat (Server-Sent Events, "stream": true) for OpenAI-compatible endpoints.
     * Text deltas go to [onDelta] as they arrive; the final Reply holds the full text and tool calls.
     * If the server answers with plain JSON instead of a stream, that reply is parsed normally.
     */
    fun chatStream(
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: JSONArray,
        tools: JSONArray,
        readTimeoutMs: Int = 60000,
        onDelta: ((String) -> Unit)? = null
    ): Reply {
        if (isAnthropic(baseUrl)) return anthropicChat(baseUrl, apiKey, model, messages, tools)
        val body = JSONObject().put("model", model).put("messages", messages).put("stream", true)
        if (tools.length() > 0) {
            body.put("tools", tools)
            body.put("tool_choice", "auto")
        }
        val base = baseUrl.trim().trimEnd('/')
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = readTimeoutMs.coerceIn(5000, 180000)
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.setRequestProperty("Accept", "text/event-stream")
        conn.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        conn.setRequestProperty("X-Title", "Yasin Assistant")
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                throw errorFrom(code, err)
            }
            val acc = com.yasin.assistant.brain.SseAccumulator()
            val plain = StringBuilder()
            var sawSse = false
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val t = line.trim()
                    if (!sawSse && t.isNotEmpty()) {
                        if (t.startsWith("data:") || t.startsWith(":") || t.startsWith("event:")) {
                            sawSse = true
                        } else if (t.startsWith("{")) {
                            // Plain JSON reply: no streaming from this provider.
                            plain.append(line).append('\n')
                            while (true) {
                                val rest = reader.readLine() ?: break
                                plain.append(rest).append('\n')
                            }
                            break
                        }
                    }
                    if (sawSse || t.startsWith("data:")) {
                        val delta = acc.feedLine(line)
                        if (delta.isNotEmpty() && onDelta != null) {
                            try { onDelta(delta) } catch (e: Exception) {}
                        }
                    }
                }
            }
            if (plain.isNotBlank()) return parseReply(JSONObject(plain.toString()))
            if (acc.error().isNotBlank() && acc.reply().content.isBlank() && acc.reply().toolCalls.isEmpty()) {
                throw LlmException(200, acc.error(), "Stream error: ${acc.error()}")
            }
            return acc.reply()
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Build the assistant message that holds tool calls, keeping each thought signature unchanged.
     * For Gemini the signature is kept on the tool call (extra_content.google.thought_signature),
     * on the message (thoughtSignature, used by some gateways) and a safe dummy is added when one
     * is missing. Other providers get a clean message with no Gemini-only fields.
     */
    fun assistantToolMessage(
        content: String,
        calls: List<ToolCall>,
        gemini: Boolean,
        messageSignature: String? = null
    ): JSONObject {
        val assistant = JSONObject().put("role", "assistant").put("content", content)
        val tcArr = JSONArray()
        var firstSig: String? = null
        for ((index, tc) in calls.withIndex()) {
            val o = JSONObject().put("id", tc.id).put("type", "function")
                .put("function", JSONObject().put("name", tc.name).put("arguments", tc.arguments))
            if (gemini) {
                // Gemini 3 needs a signature on the first function call of every step.
                val sig = tc.thoughtSignature?.ifBlank { null }
                    ?: if (index == 0) (messageSignature?.ifBlank { null } ?: DUMMY_SIGNATURE) else null
                if (sig != null) {
                    if (firstSig == null) firstSig = sig
                    o.put("extra_content", JSONObject().put("google", JSONObject().put("thought_signature", sig)))
                }
            }
            tcArr.put(o)
        }
        assistant.put("tool_calls", tcArr)
        if (gemini) {
            val msgSig = firstSig ?: messageSignature?.ifBlank { null } ?: DUMMY_SIGNATURE
            assistant.put("thoughtSignature", msgSig)
        }
        return assistant
    }

    /** Ask a vision model about one JPEG photo (base64). Returns the text answer. */
    fun vision(baseUrl: String, apiKey: String, model: String, prompt: String, imageBase64: String): String =
        visionMulti(baseUrl, apiKey, model, prompt, listOf(imageBase64))

    /** Ask a vision model about several JPEG frames (base64) in one request. */
    fun visionMulti(baseUrl: String, apiKey: String, model: String, prompt: String, imagesBase64: List<String>): String {
        if (isAnthropic(baseUrl)) return anthropicVision(baseUrl, apiKey, model, prompt, imagesBase64)
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
        for (b64 in imagesBase64) {
            content.put(
                JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:image/jpeg;base64," + b64))
            )
        }
        val messages = JSONArray().put(JSONObject().put("role", "user").put("content", content))
        val body = JSONObject().put("model", model).put("messages", messages)
        val json = post(baseUrl, apiKey, body)
        val msg = json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
        return msg?.optString("content", "")?.trim().orEmpty().ifEmpty { "(no text in the reply)" }
    }

    /**
     * Send a short audio clip (base64) to Google Gemini's native API for listening.
     * Only works with a Gemini key; other providers do not accept audio here.
     */
    fun geminiAudio(apiKey: String, model: String, prompt: String, audioBase64: String, mime: String): String {
        val raw = model.trim()
        val m = if (raw.contains("gemini", true) && !raw.contains("tts", true)) raw else "gemini-3.5-flash-lite"
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent?key=" + apiKey.trim()
        val parts = JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", mime).put("data", audioBase64)))
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 90000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = try {
                    JSONObject(text).optJSONObject("error")?.optString("message") ?: text.take(200)
                } catch (e: Exception) {
                    text.take(200)
                }
                throw LlmException(code, text, "HTTP $code: $msg")
            }
            val json = JSONObject(text)
            val partsOut = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            val sb = StringBuilder()
            if (partsOut != null) {
                for (i in 0 until partsOut.length()) {
                    val t = partsOut.optJSONObject(i)?.optString("text", "").orEmpty()
                    if (t.isNotEmpty()) sb.append(t)
                }
            }
            return sb.toString().trim().ifEmpty { "(no text in the reply)" }
        } finally {
            conn.disconnect()
        }
    }

    fun testConnection(baseUrl: String, apiKey: String, model: String): String {
        if (baseUrl.isBlank()) throw LlmException(0, "", "Base URL is empty.")
        if (apiKey.isBlank()) throw LlmException(401, "", "API key is empty.")
        if (model.isBlank()) throw LlmException(404, "", "Model is empty.")
        val messages = JSONArray().put(
            JSONObject().put("role", "user").put("content", "Reply with the single word: OK")
        )
        if (isAnthropic(baseUrl)) {
            val r = chat(baseUrl, apiKey, model, messages, JSONArray())
            return r.content.trim().ifEmpty { "(connected, empty reply)" }
        }
        val body = JSONObject().put("model", model).put("messages", messages)
        val json = post(baseUrl, apiKey, body)
        val msg = json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
        return msg?.optString("content", "")?.trim().orEmpty().ifEmpty { "(connected, empty reply)" }
    }

    // ---------- Anthropic (Claude) Messages API ----------

    /** Converts OpenAI-style message content (text or image blocks) to Anthropic content blocks. */
    private fun anthropicContent(content: Any?): Any {
        if (content == null) return ""
        if (content is String) return content
        if (content is JSONArray) {
            val out = JSONArray()
            for (i in 0 until content.length()) {
                val b = content.optJSONObject(i) ?: continue
                when (b.optString("type")) {
                    "text" -> out.put(JSONObject().put("type", "text").put("text", b.optString("text")))
                    "image_url" -> {
                        val url = b.optJSONObject("image_url")?.optString("url").orEmpty()
                        val data = url.substringAfter("base64,", "")
                        val media = when {
                            url.startsWith("data:image/png") -> "image/png"
                            url.startsWith("data:image/webp") -> "image/webp"
                            else -> "image/jpeg"
                        }
                        if (data.isNotEmpty()) {
                            out.put(
                                JSONObject().put("type", "image")
                                    .put("source", JSONObject().put("type", "base64").put("media_type", media).put("data", data))
                            )
                        }
                    }
                }
            }
            return out
        }
        return content.toString()
    }

    private fun anthropicChat(baseUrl: String, apiKey: String, model: String, messages: JSONArray, tools: JSONArray): Reply {
        val system = StringBuilder()
        val out = JSONArray()
        var lastToolMsg: JSONObject? = null
        for (i in 0 until messages.length()) {
            val m = messages.optJSONObject(i) ?: continue
            when (m.optString("role")) {
                "system" -> {
                    val s = m.optString("content", "")
                    if (s.isNotEmpty()) {
                        if (system.isNotEmpty()) system.append("\n\n")
                        system.append(s)
                    }
                }
                "user" -> {
                    lastToolMsg = null
                    out.put(JSONObject().put("role", "user").put("content", anthropicContent(m.opt("content"))))
                }
                "assistant" -> {
                    lastToolMsg = null
                    val blocks = JSONArray()
                    val txt = m.optString("content", "")
                    if (txt.isNotBlank() && txt != "null") blocks.put(JSONObject().put("type", "text").put("text", txt))
                    val tcs = m.optJSONArray("tool_calls")
                    if (tcs != null) {
                        for (k in 0 until tcs.length()) {
                            val o = tcs.optJSONObject(k) ?: continue
                            val fn = o.optJSONObject("function") ?: continue
                            val input = try { JSONObject(fn.optString("arguments", "{}").ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
                            blocks.put(
                                JSONObject().put("type", "tool_use")
                                    .put("id", o.optString("id", "call_$k"))
                                    .put("name", fn.optString("name"))
                                    .put("input", input)
                            )
                        }
                    }
                    if (blocks.length() == 0) blocks.put(JSONObject().put("type", "text").put("text", "..."))
                    out.put(JSONObject().put("role", "assistant").put("content", blocks))
                }
                "tool" -> {
                    val block = JSONObject().put("type", "tool_result")
                        .put("tool_use_id", m.optString("tool_call_id"))
                        .put("content", m.optString("content"))
                    val last = lastToolMsg
                    if (last != null) {
                        (last.opt("content") as JSONArray).put(block)
                    } else {
                        val u = JSONObject().put("role", "user").put("content", JSONArray().put(block))
                        out.put(u)
                        lastToolMsg = u
                    }
                }
            }
        }
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", 4096)
            .put("messages", out)
        if (system.isNotEmpty()) body.put("system", system.toString())
        if (tools.length() > 0) {
            val tArr = JSONArray()
            for (i in 0 until tools.length()) {
                val t = tools.optJSONObject(i) ?: continue
                val fn = t.optJSONObject("function") ?: continue
                tArr.put(
                    JSONObject().put("name", fn.optString("name"))
                        .put("description", fn.optString("description"))
                        .put("input_schema", fn.optJSONObject("parameters") ?: JSONObject().put("type", "object").put("properties", JSONObject()))
                )
            }
            if (tArr.length() > 0) {
                body.put("tools", tArr)
                body.put("tool_choice", JSONObject().put("type", "auto"))
            }
        }
        val json = postAnthropic(baseUrl, apiKey, body)
        val blocks = json.optJSONArray("content") ?: JSONArray()
        val text = StringBuilder()
        val calls = ArrayList<ToolCall>()
        for (i in 0 until blocks.length()) {
            val b = blocks.optJSONObject(i) ?: continue
            when (b.optString("type")) {
                "text" -> text.append(b.optString("text"))
                "tool_use" -> calls.add(
                    ToolCall(
                        id = b.optString("id", "call_$i").ifBlank { "call_$i" },
                        name = b.optString("name"),
                        arguments = (b.opt("input") ?: JSONObject()).toString()
                    )
                )
            }
        }
        return Reply(text.toString().trim(), calls)
    }

    private fun anthropicVision(baseUrl: String, apiKey: String, model: String, prompt: String, imagesBase64: List<String>): String {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
        for (b64 in imagesBase64) {
            content.put(
                JSONObject().put("type", "image")
                    .put("source", JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", b64))
            )
        }
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", 1024)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val json = postAnthropic(baseUrl, apiKey, body)
        val blocks = json.optJSONArray("content") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until blocks.length()) {
            val b = blocks.optJSONObject(i) ?: continue
            if (b.optString("type") == "text") sb.append(b.optString("text"))
        }
        return sb.toString().trim().ifEmpty { "(no text in the reply)" }
    }

    private fun errorFrom(code: Int, text: String): LlmException {
        val msg = try {
            val o = JSONObject(text)
            val err = o.optJSONObject("error")
            err?.optString("message") ?: o.optString("message").ifBlank { null } ?: o.toString()
        } catch (e: Exception) {
            text.take(300)
        }
        return LlmException(code, text, "HTTP $code: $msg")
    }

    private fun postAnthropic(baseUrl: String, apiKey: String, body: JSONObject): JSONObject {
        val base = baseUrl.trim().trimEnd('/')
        val url = if (base.endsWith("/messages")) base else "$base/messages"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.setRequestProperty("x-api-key", apiKey.trim())
        conn.setRequestProperty("anthropic-version", "2023-06-01")
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw errorFrom(code, text)
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    /** Result of one speech-to-text HTTP try, with the real HTTP status and error body. */
    data class WhisperResult(val text: String?, val http: Int, val error: String = "")

    /** OpenAI-compatible speech-to-text (Groq / OpenAI Whisper). Multipart upload of a WAV file. */
    fun whisperTranscribe(url: String, apiKey: String, model: String, wavBytes: ByteArray, language: String): String? =
        whisperTranscribeDetailed(url, apiKey, model, wavBytes, language).text

    /** Same as [whisperTranscribe] but keeps the real HTTP status and error body for the Voice log. */
    fun whisperTranscribeDetailed(url: String, apiKey: String, model: String, wavBytes: ByteArray, language: String): WhisperResult {
        val boundary = "----AETHER" + System.currentTimeMillis()
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = 45000
        conn.doOutput = true
        conn.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        try {
            conn.outputStream.use { os ->
                fun part(s: String) { os.write(s.toByteArray(Charsets.UTF_8)) }
                part("--$boundary\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\n$model\r\n")
                if (language.isNotBlank()) part("--$boundary\r\nContent-Disposition: form-data; name=\"language\"\r\n\r\n$language\r\n")
                part("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"voice.wav\"\r\nContent-Type: audio/wav\r\n\r\n")
                os.write(wavBytes)
                part("\r\n--$boundary--\r\n")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val body = try {
                    conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }?.replace(Regex("\\s+"), " ")?.trim()?.take(300)
                } catch (e: Exception) { null }
                return WhisperResult(null, code, body.orEmpty())
            }
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return WhisperResult(JSONObject(text).optString("text", "").trim().ifEmpty { null }, code)
        } catch (e: Exception) {
            val code = (e as? LlmException)?.code ?: 0
            return WhisperResult(null, code, (e.message ?: e.javaClass.simpleName).replace(Regex("\\s+"), " ").take(300))
        } finally {
            conn.disconnect()
        }
    }

    fun post(baseUrl: String, apiKey: String, body: JSONObject, readTimeoutMs: Int = 60000): JSONObject {
        val base = baseUrl.trim().trimEnd('/')
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = readTimeoutMs.coerceIn(5000, 180000)
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        conn.setRequestProperty("X-Title", "Yasin Assistant")
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw errorFrom(code, text)
            return JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }
}
