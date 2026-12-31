package com.yasin.assistant.voice

import com.yasin.assistant.net.TtsCodec
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.26.0: Gemini TTS through the documented Interactions API (docs checked 2026-12-29).
 *
 * Why the old code got HTTP 404 on the phone:
 *  - "gemini-2.5-flash-tts" is not a real model id (invented in 1.20.x) -> HTTP 404 on every try.
 *  - "gemini-3.8-flash-tts" is a real model, but since the Interactions API it takes the
 *    /v1beta/interactions body (input / response_format / generation_config.speech_config), not
 *    the old generateContent speechConfig body.
 *
 * Verified TTS models:
 *  - Interactions API: gemini-3.8-flash-tts, gemini-3.8-flash-lite-tts, gemini-3.1-flash-tts-preview
 *  - Legacy generateContent: gemini-2.5-flash-preview-tts, gemini-2.5-pro-preview-tts
 * The TTS docs language table lists Bangla for Gemini 3.8 Flash TTS and Flash-Lite TTS.
 *
 * Streaming ("stream": true) returns SSE step.delta events with headerless PCM16 24 kHz mono
 * (audio/l16); unary 3.8 returns a complete WAV (audio/wav).
 */
object GeminiTtsApi {
    const val INTERACTIONS_URL = "https://generativelanguage.googleapis.com/v1beta/interactions"
    const val INTERACTIONS_BASE = "https://generativelanguage.googleapis.com/v1beta"
    const val DEFAULT_MODEL = "gemini-3.8-flash-tts"
    val INTERACTIONS_MODELS = listOf("gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts", "gemini-3.1-flash-tts-preview")
    val GENERATE_CONTENT_MODELS = listOf("gemini-2.5-flash-preview-tts", "gemini-2.5-pro-preview-tts")
    val ALL_MODELS: List<String> = INTERACTIONS_MODELS + GENERATE_CONTENT_MODELS

    fun usesInteractions(model: String): Boolean =
        model.startsWith("gemini-3.8") || model == "gemini-3.1-flash-tts-preview"

    /** Interactions request body for one single-speaker TTS call. */
    fun interactionsBody(model: String, text: String, voiceName: String, style: String = "", stream: Boolean = false): String {
        val part = JSONObject().put("type", "text").put("text", text)
        if (style.isNotBlank()) {
            part.put("annotations", JSONArray().put(JSONObject().put("type", "speech_metadata").put("style", style)))
        }
        val body = JSONObject()
            .put("model", model)
            .put("input", JSONArray().put(JSONObject().put("type", "user_input").put("content", JSONArray().put(part))))
            .put("response_format", JSONObject().put("type", "audio"))
            .put("generation_config", JSONObject().put("speech_config", JSONObject().put("voice", voiceName)))
            .put("store", false)
        if (stream) body.put("stream", true)
        return body.toString()
    }

    /** Unary interactions reply -> playable WAV bytes, or null when there is no audio block. */
    fun parseInteractionAudio(json: String): ByteArray? {
        val root = try { JSONObject(json) } catch (e: Exception) { return null }
        val steps = root.optJSONArray("steps") ?: return null
        var found: ByteArray? = null
        for (i in 0 until steps.length()) {
            val st = steps.optJSONObject(i) ?: continue
            if (st.optString("type") != "model_output") continue
            val content = st.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val c = content.optJSONObject(j) ?: continue
                if (c.optString("type") != "audio") continue
                val data = c.optString("data", "")
                if (data.isBlank()) continue
                val mime = c.optString("mime_type", c.optString("mimeType", ""))
                val raw = TtsCodec.decodeBase64(data) ?: continue
                if (raw.isEmpty()) continue
                found = TtsCodec.toPlayableWav(raw, mime)
            }
        }
        return found
    }

    /** A streamed audio delta (raw PCM16 24 kHz mono, base64). */
    data class AudioDelta(val pcm: ByteArray, val sampleRate: Int = 24000, val channels: Int = 1)

    /**
     * Parse one SSE "data:" payload of an interactions stream. Returns null for non-audio events
     * (step.start, step.stop, interaction.completed, [DONE], text deltas).
     */
    fun parseSseDelta(data: String): AudioDelta? {
        val d = data.trim()
        if (d.isEmpty() || d == "[DONE]") return null
        val o = try { JSONObject(d) } catch (e: Exception) { return null }
        if (o.optString("event_type") != "step.delta") return null
        val delta = o.optJSONObject("delta") ?: return null
        if (delta.optString("type") != "audio") return null
        val b64 = delta.optString("data", "")
        if (b64.isBlank()) return null
        val pcm = TtsCodec.decodeBase64(b64) ?: return null
        if (pcm.isEmpty()) return null
        val rate = delta.optInt("sample_rate", 24000).let { if (it in 8000..48000) it else 24000 }
        val ch = delta.optInt("channels", 1).coerceIn(1, 2)
        return AudioDelta(pcm, rate, ch)
    }

    /** Extract the JSON payloads of SSE "data:" lines from a chunk of text. */
    fun sseDataLines(chunk: String): List<String> =
        chunk.split('\n').mapNotNull { line ->
            val t = line.trim()
            if (t.startsWith("data:")) t.removePrefix("data:").trim().takeIf { it.isNotEmpty() && it != "[DONE]" } else null
        }

    /** Error object inside a REST/SSE reply: (http code, message). */
    fun errorFrom(json: String): Pair<Int, String>? {
        val o = try { JSONObject(json) } catch (e: Exception) { return null }
        val e = o.optJSONObject("error") ?: return null
        return e.optInt("code", 0) to e.optString("message", "")
    }
}
