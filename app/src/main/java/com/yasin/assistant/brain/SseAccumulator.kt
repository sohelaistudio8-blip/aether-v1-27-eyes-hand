package com.yasin.assistant.brain

import com.yasin.assistant.net.LlmClient
import org.json.JSONObject

/**
 * Accumulates OpenAI-compatible SSE stream chunks ("data: {...}") into one final reply.
 * Text deltas are returned to the caller for live display; tool-call deltas are merged by index.
 */
class SseAccumulator {
    private class CallAcc {
        var id = ""
        var name = ""
        val args = StringBuilder()
    }

    private val content = StringBuilder()
    private val calls = LinkedHashMap<Int, CallAcc>()
    private var promptTokens = 0
    private var completionTokens = 0
    private var done = false
    private var errorMessage = ""

    fun isDone(): Boolean = done
    fun error(): String = errorMessage

    /** Feeds one SSE line. Returns the new text delta (empty when the line adds no text). */
    fun feedLine(raw: String): String {
        val line = raw.trim()
        if (!line.startsWith("data:")) return ""
        val data = line.removePrefix("data:").trim()
        if (data.isEmpty()) return ""
        if (data == "[DONE]") {
            done = true
            return ""
        }
        val o = try {
            JSONObject(data)
        } catch (e: Exception) {
            return ""
        }
        o.optJSONObject("error")?.let { err ->
            errorMessage = err.optString("message", err.toString()).take(200)
        }
        o.optJSONObject("usage")?.let {
            promptTokens = it.optInt("prompt_tokens", promptTokens)
            completionTokens = it.optInt("completion_tokens", completionTokens)
        }
        val choice = o.optJSONArray("choices")?.optJSONObject(0) ?: return ""
        val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return ""
        delta.optJSONArray("tool_calls")?.let { tc ->
            for (i in 0 until tc.length()) {
                val c = tc.optJSONObject(i) ?: continue
                val idx = c.optInt("index", i)
                val acc = calls.getOrPut(idx) { CallAcc() }
                val id = c.optString("id", "")
                if (id.isNotBlank()) acc.id = id
                val fn = c.optJSONObject("function")
                if (fn != null) {
                    val n = fn.optString("name", "")
                    if (n.isNotBlank()) acc.name = n
                    val chunk = fn.optString("arguments", "")
                    if (chunk.isNotBlank() && chunk != "null") acc.args.append(chunk)
                }
            }
        }
        val text = delta.optString("content", "").let { if (it == "null") "" else it }
        if (text.isNotEmpty()) content.append(text)
        return text
    }

    fun reply(): LlmClient.Reply {
        val tcs = calls.entries.sortedBy { it.key }.mapNotNull { (i, acc) ->
            if (acc.name.isBlank()) null else LlmClient.ToolCall(
                id = acc.id.ifBlank { "call_$i" },
                name = acc.name,
                arguments = acc.args.toString().ifBlank { "{}" }
            )
        }
        return LlmClient.Reply(content.toString(), tcs, null, promptTokens, completionTokens)
    }
}
