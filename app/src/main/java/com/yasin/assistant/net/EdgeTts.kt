package com.yasin.assistant.net

import com.yasin.assistant.util.EdgeTtsCodec
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 1.19.4: free online voice with no API key, using the Microsoft Edge read-aloud WebSocket.
 * Minimal RFC 6455 client over TLS (no third-party library). Returns MP3 bytes or the real error.
 *
 * 1.19.5 security fix (audit D8): the hardcoded service token was removed. Edge TTS is DISABLED.
 * [VoiceEngine.edgeSpeech] returns a disabled outcome and never calls the network.
 */
object EdgeTts {

    /** Edge TTS needs a hardcoded service token, so it is disabled in this build. */
    const val ENABLED = false

    data class Result(val bytes: ByteArray?, val voice: String, val status: Int, val error: String = "")

    private const val CONNECT_TIMEOUT = 8000
    private const val READ_TIMEOUT = 15000

    private fun stamp(nowMs: Long): String {
        val f = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("GMT")
        return f.format(Date(nowMs))
    }

    private fun randomBytes(n: Int): ByteArray = ByteArray(n).also { SecureRandom().nextBytes(it) }

    fun synthesize(textIn: String, voice: String, speed: Float, token: String = ""): Result {
        if (!ENABLED) return Result(null, voice, 0, "Edge TTS disabled: hardcoded service token removed (audit D8)")
        if (token.isBlank()) return Result(null, voice, 0, "Edge TTS disabled: no service token supplied")
        val text = textIn.replace("⚠", "").trim().take(4000)
        if (text.isEmpty()) return Result(null, voice, 0, "empty text")
        var sock: SSLSocket? = null
        try {
            val raw = SSLSocketFactory.getDefault().createSocket() as SSLSocket
            sock = raw
            raw.connect(InetSocketAddress(EdgeTtsCodec.HOST, 443), CONNECT_TIMEOUT)
            raw.soTimeout = READ_TIMEOUT
            val params = raw.sslParameters
            params.endpointIdentificationAlgorithm = "HTTPS"
            try { params.serverNames = listOf(SNIHostName(EdgeTtsCodec.HOST)) } catch (e: Exception) {}
            raw.sslParameters = params
            raw.startHandshake()
            val input = BufferedInputStream(raw.inputStream)
            val output = raw.outputStream

            val now = System.currentTimeMillis()
            val connId = UUID.randomUUID().toString().replace("-", "")
            val pathQuery = EdgeTtsCodec.wsUrl(now, connId, token).removePrefix("wss://${EdgeTtsCodec.HOST}")
            val wsKey = Base64.getEncoder().encodeToString(randomBytes(16))
            val req = "GET $pathQuery HTTP/1.1\r\n" +
                "Host: ${EdgeTtsCodec.HOST}\r\n" +
                "Upgrade: websocket\r\n" +
                "Connection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $wsKey\r\n" +
                "Sec-WebSocket-Version: 13\r\n" +
                "Pragma: no-cache\r\n" +
                "Cache-Control: no-cache\r\n" +
                "Origin: ${EdgeTtsCodec.ORIGIN}\r\n" +
                "User-Agent: ${EdgeTtsCodec.USER_AGENT}\r\n\r\n"
            output.write(req.toByteArray(Charsets.US_ASCII))
            output.flush()

            val head = readHttpHead(input)
                ?: return Result(null, voice, 0, "Edge TTS closed the connection during the WebSocket handshake")
            val status = head.lineSequence().firstOrNull()?.trim()?.split(" ")?.getOrNull(1)?.toIntOrNull() ?: 0
            if (status != 101) {
                val detail = head.replace(Regex("\\s+"), " ").trim().take(160)
                return Result(null, voice, status, "Edge TTS handshake failed: HTTP $status ($detail)")
            }

            val ts = stamp(now)
            val rid = UUID.randomUUID().toString().replace("-", "")
            val cfg = EdgeTtsCodec.configMessage(ts)
            val ssml = EdgeTtsCodec.ssmlMessage(ts, rid, text, voice, speed)
            output.write(EdgeTtsCodec.clientFrame(cfg.toByteArray(Charsets.UTF_8), 1, randomBytes(4)))
            output.write(EdgeTtsCodec.clientFrame(ssml.toByteArray(Charsets.UTF_8), 1, randomBytes(4)))
            output.flush()

            val audio = ByteArrayOutputStream()
            val textAll = StringBuilder()
            var fragOpcode = -1
            val fragBuf = ByteArrayOutputStream()
            val deadline = System.currentTimeMillis() + READ_TIMEOUT
            fun handle(opcode: Int, payload: ByteArray): Boolean {
                return when (opcode) {
                    0x1 -> {
                        textAll.append(String(payload, Charsets.UTF_8))
                        EdgeTtsCodec.isTurnEnd(textAll.toString())
                    }
                    0x2 -> {
                        EdgeTtsCodec.audioFromServerPayload(payload)?.let { audio.write(it) }
                        false
                    }
                    0x9 -> {
                        try {
                            output.write(EdgeTtsCodec.clientFrame(payload, 0xA, randomBytes(4)))
                            output.flush()
                        } catch (e: Exception) {}
                        false
                    }
                    0x8 -> true
                    else -> false
                }
            }
            var ended = false
            while (!ended && System.currentTimeMillis() < deadline) {
                val frame = readFrame(input) ?: break
                if (frame.opcode == 0x0) {
                    fragBuf.write(frame.payload)
                    if (frame.fin) {
                        val op = if (fragOpcode >= 0) fragOpcode else 0x1
                        ended = handle(op, fragBuf.toByteArray())
                        fragOpcode = -1
                        fragBuf.reset()
                    }
                } else if (!frame.fin) {
                    fragOpcode = frame.opcode
                    fragBuf.reset()
                    fragBuf.write(frame.payload)
                } else {
                    ended = handle(frame.opcode, frame.payload)
                }
            }
            val bytes = audio.toByteArray()
            if (bytes.size >= 600) return Result(bytes, voice, status)
            return Result(null, voice, status, "Edge TTS sent no audio (HTTP $status, bytes=${bytes.size})")
        } catch (e: Exception) {
            return Result(null, voice, 0, "Edge TTS network error: " + (e.message ?: e.javaClass.simpleName).take(140))
        } finally {
            try { sock?.close() } catch (e: Exception) {}
        }
    }

    private fun readHttpHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var last4 = 0
        while (buf.size() < 8192) {
            val b = input.read()
            if (b < 0) return null
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) return String(buf.toByteArray(), Charsets.ISO_8859_1)
        }
        return null
    }

    private data class Frame(val fin: Boolean, val opcode: Int, val payload: ByteArray)

    private fun readFrame(input: InputStream): Frame? {
        val b0 = input.read()
        if (b0 < 0) return null
        val b1 = input.read()
        if (b1 < 0) return null
        val fin = (b0 and 0x80) != 0
        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        var len = (b1 and 0x7F).toLong()
        if (len == 126L) {
            val a = input.read()
            val b = input.read()
            if (a < 0 || b < 0) return null
            len = ((a shl 8) or b).toLong()
        } else if (len == 127L) {
            var v = 0L
            for (i in 0 until 8) {
                val x = input.read()
                if (x < 0) return null
                v = (v shl 8) or x.toLong()
            }
            len = v
        }
        if (len < 0 || len > 4_000_000L) return null
        val maskKey = if (masked) {
            val m = ByteArray(4)
            var got = 0
            while (got < 4) {
                val r = input.read(m, got, 4 - got)
                if (r < 0) return null
                got += r
            }
            m
        } else null
        val payload = ByteArray(len.toInt())
        var off = 0
        while (off < payload.size) {
            val r = input.read(payload, off, payload.size - off)
            if (r < 0) return null
            off += r
        }
        if (maskKey != null) {
            for (i in payload.indices) payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
        }
        return Frame(fin, opcode, payload)
    }
}
