package com.yasin.assistant.net

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * Pure helpers for the online voices: Gemini request body, response parsing (base64 PCM or WAV),
 * WAV header wrapping / fixing, and audio sanity checks for ElevenLabs MP3 and Gemini WAV.
 * No Android classes here, so the unit test runs on the computer without a phone.
 */
object TtsCodec {

    /**
     * 1.26.0 (docs checked 2026-12-29): the invented id "gemini-2.5-flash-tts" is removed - it is
     * not a real Gemini TTS model and was the cause of HTTP 404 on the phone. Real models:
     *  - Interactions API: gemini-3.8-flash-tts, gemini-3.8-flash-lite-tts, gemini-3.1-flash-tts-preview
     *  - Legacy generateContent: gemini-2.5-flash-preview-tts, gemini-2.5-pro-preview-tts
     * [geminiBody] is the legacy generateContent body for the 2.5 preview models; the 3.x models
     * use GeminiTtsApi.interactionsBody.
     */
    const val GEMINI_TTS_MODEL = "gemini-3.8-flash-tts"
    const val GEMINI_TTS_FALLBACK = "gemini-3.8-flash-lite-tts"
    const val GEMINI_TTS_LEGACY = "gemini-2.5-flash-preview-tts"
    val GEMINI_TTS_MODELS = com.yasin.assistant.voice.GeminiTtsApi.ALL_MODELS
    private const val STYLE = "sweet, soft, gentle, warm young Bengali woman, slow and caring"

    /** Legacy Gemini generateContent TTS body (2.5 preview models): speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName. */
    fun geminiBody(text: String, voiceName: String, model: String = GEMINI_TTS_MODEL): String {
        val part = JSONObject().put("text", text)
        val voiceConfig = JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName))
        return JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(part))))
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig", voiceConfig))
            )
            .toString()
    }

    fun styleHint(): String = STYLE

    /** Gemini TTS response JSON -> playable WAV bytes, or null when the reply has no audio. */
    fun parseGeminiAudio(json: String): ByteArray? {
        val resp = try { JSONObject(json) } catch (e: Exception) { return null }
        val parts = resp.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: return null
        for (i in 0 until parts.length()) {
            val p = parts.optJSONObject(i) ?: continue
            val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
            val data = inline.optString("data")
            if (data.isEmpty()) continue
            val mime = inline.optString("mimeType").ifEmpty { inline.optString("mime_type") }
            val audio = decodeBase64(data) ?: continue
            if (audio.isEmpty()) continue
            return toPlayableWav(audio, mime)
        }
        return null
    }

    fun decodeBase64(data: String): ByteArray? {
        val clean = data.trim()
        return try {
            Base64.getDecoder().decode(clean)
        } catch (e: Exception) {
            try { Base64.getMimeDecoder().decode(clean) } catch (e2: Exception) { null }
        }
    }

    /** A complete WAV (RIFF) is kept and its size fields fixed; raw PCM gets a 16-bit mono WAV header. */
    fun toPlayableWav(audio: ByteArray, mime: String = ""): ByteArray? {
        if (audio.size < 16) return null
        if (isRiffWav(audio)) return fixWavSizes(audio)
        val rate = Regex("rate=(\\d+)").find(mime)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 8000..48000 } ?: 24000
        val pcm = if (audio.size % 2 == 1) audio.copyOf(audio.size - 1) else audio
        if (pcm.isEmpty()) return null
        return wavFromPcm(pcm, rate, 1)
    }

    fun isRiffWav(b: ByteArray): Boolean =
        b.size >= 44 &&
            b[0] == 'R'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte() && b[3] == 'F'.code.toByte() &&
            b[8] == 'W'.code.toByte() && b[9] == 'A'.code.toByte() && b[10] == 'V'.code.toByte() && b[11] == 'E'.code.toByte()

    /**
     * Make the RIFF and data chunk sizes match the real byte count (a WAV with size 0 plays silently).
     * Returns null when there is no fmt chunk or no audio data.
     */
    fun fixWavSizes(b: ByteArray): ByteArray? {
        if (!isRiffWav(b)) return null
        var pos = 12
        var hasFmt = false
        var dataPos = -1
        while (pos + 8 <= b.size) {
            val id = String(b, pos, 4, Charsets.US_ASCII)
            val size = le32(b, pos + 4).toLong() and 0xffffffffL
            if (id == "fmt ") hasFmt = true
            if (id == "data") { dataPos = pos + 8; break }
            val next = pos + 8 + size + (size and 1L)
            if (next <= pos || next > b.size) break
            pos = next.toInt()
        }
        if (!hasFmt || dataPos < 0 || dataPos > b.size) return null
        // Keep a correct data size when real chunks follow the audio, so they are not played as noise.
        val declared = le32(b, dataPos - 4).toLong() and 0xffffffffL
        val dataSize = if (declared >= 2 && isChunkAt(b, dataPos + declared + (declared and 1L))) declared.toInt()
        else b.size - dataPos
        if (dataSize < 2) return null
        val out = b.copyOf()
        putLe32(out, 4, out.size - 8)
        putLe32(out, dataPos - 4, dataSize)
        return out
    }

    /** True when a complete RIFF chunk (printable id, size that fits) starts at [pos]. */
    private fun isChunkAt(b: ByteArray, pos: Long): Boolean {
        if (pos + 8 > b.size) return false
        val p = pos.toInt()
        for (i in p until p + 4) {
            val c = b[i].toInt().toChar()
            if (!(c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == ' ' || c == '_')) return false
        }
        val size = le32(b, p + 4).toLong() and 0xffffffffL
        return pos + 8 + size <= b.size
    }

    fun wavFromPcm(pcm: ByteArray, sampleRate: Int, channels: Int): ByteArray {
        val bits = 16
        val byteRate = sampleRate * channels * bits / 8
        val blockAlign = channels * bits / 8
        val out = ByteArrayOutputStream(pcm.size + 44)
        fun le32(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff); out.write((v shr 16) and 0xff); out.write((v shr 24) and 0xff) }
        fun le16(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff) }
        out.write("RIFF".toByteArray(Charsets.US_ASCII)); le32(36 + pcm.size); out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII)); le32(16); le16(1); le16(channels); le32(sampleRate)
        le32(byteRate); le16(blockAlign); le16(bits)
        out.write("data".toByteArray(Charsets.US_ASCII)); le32(pcm.size)
        out.write(pcm)
        return out.toByteArray()
    }

    /** WAV layout, used by the AudioTrack streaming player. */
    data class WavInfo(val sampleRate: Int, val channels: Int, val bits: Int, val pcmOffset: Int, val pcmSize: Int)

    /** 1.19.6: real audio duration from the WAV header (24 kHz / 16-bit / mono = 48000 bytes per second). */
    fun wavDurationMs(b: ByteArray): Long {
        val info = parseWav(b) ?: return 0L
        val frameBytes = info.channels * (info.bits / 8)
        if (frameBytes <= 0 || info.sampleRate <= 0) return 0L
        return info.pcmSize.toLong() / frameBytes * 1000L / info.sampleRate
    }

    /** 1.19.6: frame count for a WAV file. */
    fun wavFrames(b: ByteArray): Int {
        val info = parseWav(b) ?: return 0
        val frameBytes = info.channels * (info.bits / 8)
        if (frameBytes <= 0) return 0
        return info.pcmSize / frameBytes
    }

    fun parseWav(b: ByteArray): WavInfo? {
        if (!isRiffWav(b)) return null
        var pos = 12
        var rate = 0
        var channels = 0
        var bits = 0
        while (pos + 8 <= b.size) {
            val id = String(b, pos, 4, Charsets.US_ASCII)
            val size = le32(b, pos + 4).toLong() and 0xffffffffL
            val body = pos + 8
            if (id == "fmt " && body + 16 <= b.size) {
                channels = le16(b, body + 2)
                rate = le32(b, body + 4)
                bits = le16(b, body + 14)
            } else if (id == "data") {
                var n = size
                if (n <= 0 || body + n > b.size) n = (b.size - body).toLong()
                if (rate <= 0 || channels <= 0) return null
                return WavInfo(rate, channels, bits, body, n.toInt())
            }
            val next = body + size + (size and 1L)
            if (next <= pos || next > b.size) break
            pos = next.toInt()
        }
        return null
    }

    /** True when the bytes look like real audio for this engine (catches JSON error pages and empty shells). */
    fun isPlayable(bytes: ByteArray, provider: String): Boolean {
        if (provider == "gemini") {
            val w = parseWav(bytes) ?: return false
            return w.pcmSize >= 160 && w.bits == 16 && w.channels in 1..2 && w.sampleRate in 8000..48000
        }
        // MP3: ID3 tag or MPEG frame sync, never an HTML/JSON error body.
        if (bytes.size < 600) return false
        val id3 = bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()
        val sync = (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xE0) == 0xE0
        return id3 || sync
    }

    private fun le16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)

    private fun le32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or
            ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)

    private fun putLe32(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xff).toByte()
        b[o + 1] = ((v shr 8) and 0xff).toByte()
        b[o + 2] = ((v shr 16) and 0xff).toByte()
        b[o + 3] = ((v shr 24) and 0xff).toByte()
    }
}
