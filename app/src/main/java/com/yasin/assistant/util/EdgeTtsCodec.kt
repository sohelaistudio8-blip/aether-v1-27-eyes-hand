package com.yasin.assistant.util

import java.math.BigInteger
import java.security.MessageDigest
import java.util.Locale

/**
 * 1.19.4: free online voice via the Microsoft Edge read-aloud WebSocket (no API key).
 * Pure Kotlin helpers only, so the unit tests run on a computer.
 *
 * 1.19.5 security fix (audit D8): the service token literal was removed. Edge TTS cannot work
 * without that hardcoded token, so the engine is disabled in [EdgeTts.ENABLED] and
 * [com.yasin.assistant.net.VoiceEngine.edgeSpeech] does not call the network.
 * The codec helpers stay for reference and tests; a caller must pass a token explicitly.
 */
object EdgeTtsCodec {
    const val HOST = "api.msedgeservices.com"
    const val PATH = "/tts/cognitiveservices/websocket/v1"
    const val GEC_VERSION = "1-143.0.3650.75"
    const val OUTPUT_FORMAT = "audio-24khz-48kbitrate-mono-mp3"
    const val ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold"
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"
    private const val WIN_EPOCH_SECONDS = 11644473600L

    /** Voices in try order. Bangla female first (Nabanita), then Tanishaa; male: Pradeep, Bashkar. */
    fun voicesFor(lang: String, gender: String): List<String> {
        val male = gender.equals("male", true)
        if (lang == "bn") {
            return if (male) listOf("bn-BD-PradeepNeural", "bn-IN-BashkarNeural")
            else listOf("bn-BD-NabanitaNeural", "bn-IN-TanishaaNeural")
        }
        return if (male) listOf("en-US-GuyNeural", "en-US-EricNeural")
        else listOf("en-US-AriaNeural", "en-US-JennyNeural")
    }

    fun langTag(voice: String): String = when {
        voice.startsWith("bn-BD") -> "bn-BD"
        voice.startsWith("bn-IN") -> "bn-IN"
        voice.startsWith("en-US") -> "en-US"
        else -> voice.split("-").take(2).joinToString("-")
    }

    /** Sec-MS-GEC v1: uppercase SHA-256 of "<windows ticks><token>", rounded down to 5 minutes. */
    fun secMsGec(unixMs: Long, token: String): String {
        var sec = (unixMs / 1000L) + WIN_EPOCH_SECONDS
        sec -= sec % 300L
        val ticks = BigInteger.valueOf(sec).multiply(BigInteger.valueOf(10_000_000L)).toString()
        val digest = MessageDigest.getInstance("SHA-256").digest((ticks + token).toByteArray(Charsets.US_ASCII))
        val sb = StringBuilder(64)
        for (b in digest) sb.append(String.format(Locale.US, "%02X", b.toInt() and 0xFF))
        return sb.toString()
    }

    /** Full wss URL with the caller-supplied token, Sec-MS-GEC and connection id. No token is stored here. */
    fun wsUrl(unixMs: Long, connectionId: String, token: String): String =
        "wss://$HOST$PATH?Ocp-Apim-Subscription-Key=$token" +
            "&Sec-MS-GEC=${secMsGec(unixMs, token)}" +
            "&Sec-MS-GEC-Version=$GEC_VERSION" +
            "&ConnectionId=$connectionId"

    fun escapeXml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;")

    /** Edge rate in percent from AETHER speed (0.88 -> -12, 1.0 -> 0). */
    fun ratePct(speed: Float): Int = (((speed.coerceIn(0.7f, 1.2f) - 1f) * 100f).toInt()).coerceIn(-30, 20)

    fun configMessage(timestamp: String): String {
        val cfg = "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"false\"},\"outputFormat\":\"$OUTPUT_FORMAT\"}}}}"
        return "X-Timestamp:$timestamp\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n$cfg"
    }

    fun ssmlMessage(timestamp: String, requestId: String, text: String, voice: String, speed: Float): String {
        val tag = langTag(voice)
        val pct = ratePct(speed)
        val rate = (if (pct >= 0) "+" else "") + pct + "%"
        val ssml = "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$tag'>" +
            "<voice name='$voice'><prosody pitch='+0Hz' rate='$rate' volume='+0%'>${escapeXml(text)}</prosody></voice></speak>"
        return "X-RequestId:$requestId\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:$timestamp\r\nPath:ssml\r\n\r\n$ssml"
    }

    // ---- RFC 6455 frame helpers ----

    fun mask(payload: ByteArray, maskKey: ByteArray): ByteArray {
        val out = ByteArray(payload.size)
        for (i in payload.indices) out[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
        return out
    }

    /** Masked client frame (FIN=1). opcode 1 = text, 8 = close, 10 = pong. */
    fun clientFrame(payload: ByteArray, opcode: Int = 1, maskKey: ByteArray = byteArrayOf(0x12, 0x34, 0x56, 0x78)): ByteArray {
        val len = payload.size
        val out = java.io.ByteArrayOutputStream()
        out.write(0x80 or (opcode and 0x0F))
        when {
            len < 126 -> out.write(0x80 or len)
            len <= 0xFFFF -> {
                out.write(0x80 or 126)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x80 or 127)
                for (shift in intArrayOf(56, 48, 40, 32, 24, 16, 8, 0)) {
                    out.write(((len.toLong() shr shift) and 0xFF).toInt())
                }
            }
        }
        val m = if (maskKey.size == 4) maskKey else byteArrayOf(1, 2, 3, 4)
        out.write(m)
        out.write(mask(payload, m))
        return out.toByteArray()
    }

    /** Server binary payload: 2-byte big-endian header length, header text, then audio bytes. */
    fun audioFromServerPayload(payload: ByteArray): ByteArray? {
        if (payload.size < 4) return null
        val hl = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
        if (hl <= 0 || 2 + hl > payload.size) return null
        val header = String(payload, 2, hl, Charsets.UTF_8)
        if (!header.contains("Path:audio")) return null
        val audio = payload.copyOfRange(2 + hl, payload.size)
        return if (audio.isEmpty()) null else audio
    }

    fun isTurnEnd(text: String): Boolean = text.contains("Path:turn.end")
}
