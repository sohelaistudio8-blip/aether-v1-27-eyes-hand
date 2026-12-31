package com.yasin.assistant.voice

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * 1.26.0: Gemini streaming TTS (second priority after Gemini Live native audio).
 *
 * POST /v1beta/interactions with "stream": true -> SSE events. Every "step.delta" event with
 * delta.type == "audio" carries base64 raw PCM16 24 kHz mono (audio/l16); each chunk is queued to
 * the streaming player at once, so AETHER starts speaking before the whole answer is synthesized.
 * Falls back cleanly (returns a real code) so the caller can move to ElevenLabs.
 */
object StreamingTts {
    data class Outcome(
        val ok: Boolean,
        val code: String,
        val detail: String,
        val bytes: Int,
        val model: String,
        val http: Int
    )

    fun speak(
        app: Context,
        key: String,
        model: String,
        text: String,
        voiceName: String,
        style: String,
        isCancelled: () -> Boolean
    ): Outcome {
        val body = GeminiTtsApi.interactionsBody(model, text, voiceName, style, stream = true).toByteArray(Charsets.UTF_8)
        var conn: HttpURLConnection? = null
        val player = PcmStreamPlayer(24000)
        var total = 0
        var started = false
        try {
            conn = URL(GeminiTtsApi.INTERACTIONS_URL).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 7000
            conn.readTimeout = 25000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-goog-api-key", key.trim())
            conn.setRequestProperty("Accept", "text/event-stream")
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = try {
                    conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }?.take(500).orEmpty()
                } catch (e: Exception) { "" }
                val c = VoiceErrors.classifyHttp("gemini_tts", code, err)
                player.release()
                return Outcome(false, c.code.ifBlank { "network" }, err.replace(Regex("\\s+"), " ").trim(), 0, model, code)
            }
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (true) {
                    if (isCancelled()) {
                        player.clear()
                        player.release()
                        return Outcome(false, "STOPPED", "cancelled", total, model, code)
                    }
                    val line = reader.readLine() ?: break
                    val t = line.trim()
                    if (!t.startsWith("data:")) continue
                    val data = t.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val delta = GeminiTtsApi.parseSseDelta(data)
                    if (delta != null) {
                        if (!started) {
                            player.start(app.applicationContext)
                            started = true
                        }
                        player.enqueue(delta.pcm)
                        total += delta.pcm.size
                    } else {
                        val err = GeminiTtsApi.errorFrom(data)
                        if (err != null && total == 0) {
                            val c = VoiceErrors.classifyHttp("gemini_tts", err.first, err.second)
                            player.release()
                            return Outcome(false, c.code.ifBlank { "bad_request" }, err.second.take(300), 0, model, code)
                        }
                    }
                }
            }
            if (!started || total == 0) {
                player.release()
                return Outcome(false, "no_audio", "stream returned no audio", 0, model, code)
            }
            if (isCancelled()) {
                player.clear()
                player.release()
                return Outcome(false, "STOPPED", "cancelled", total, model, code)
            }
            player.finish()
            val drained = player.waitIdle(60000)
            val playErr = player.lastError
            player.release()
            if (!drained) {
                return Outcome(false, "playback_timeout", "audio did not finish playing within 60s", total, model, code)
            }
            if (playErr.isNotBlank()) {
                return Outcome(false, "playback_error", playErr.take(200), total, model, code)
            }
            return Outcome(true, "", "", total, model, code)
        } catch (e: Exception) {
            try { player.release() } catch (x: Exception) {}
            val code = if (e is java.net.SocketTimeoutException) "timeout" else "network"
            return Outcome(false, code, (e.message ?: e.javaClass.simpleName).take(200), total, model, 0)
        } finally {
            try { conn?.disconnect() } catch (e: Exception) {}
        }
    }
}
