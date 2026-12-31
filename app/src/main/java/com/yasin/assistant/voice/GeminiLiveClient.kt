package com.yasin.assistant.voice

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.Base64
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 1.26.0: Gemini Live API WebSocket client. Minimal RFC 6455 client over TLS (SSLSocket), no new
 * Android dependency. Uses [GeminiLiveProtocol] for JSON and [WsFrame] for framing.
 *
 * What it does:
 * - opens wss://generativelanguage.googleapis.com/ws/...BidiGenerateContent?key=... (or, when
 *   a relay config is given, the AETHER backend relay WebSocket with the app token header;
 *   the real Gemini key then stays on the server)
 * - sends the setup message, waits for setupComplete
 * - streams microphone PCM to the server and delivers 24 kHz PCM audio from the server
 * - reports interrupted/turnComplete/transcripts/tool calls
 * - classifies handshake and server errors with [VoiceErrors] (429 quota vs rate limit, 404 model,
 *   401/403 key) so the caller does not retry a dead path
 */
class GeminiLiveClient(
    private val key: String,
    private val ephemeral: Boolean = false,
    private val relay: Relay? = null
) {

    /** 1.28.0: target of the AETHER backend WebSocket relay. App token goes in a header, never a log. */
    data class Relay(
        val host: String,
        val port: Int,
        val pathAndQuery: String,
        val secure: Boolean,
        val appToken: String
    )

    /** True when [key] is a short-lived ephemeral token from the AETHER backend (not a raw API key). */
    val usesEphemeralToken: Boolean get() = ephemeral

    interface Listener {
        fun onSetupComplete()
        fun onAudio(pcm: ByteArray, sampleRate: Int)
        fun onInterrupted()
        fun onTurnComplete()
        fun onInputText(text: String)
        fun onOutputText(text: String)
        fun onToolCall(id: String, name: String, argsJson: String)
        fun onGoAway()
        /** Real classified error code (VoiceErrors.*) and a short detail without secrets. */
        fun onError(code: String, detail: String)
        fun onClosed(closeCode: Int, reason: String)
    }

    data class ConnectFailure(val code: String, val http: Int, val detail: String)

    @Volatile private var sock: java.net.Socket? = null
    @Volatile private var input: InputStream? = null
    @Volatile private var output: OutputStream? = null
    private val writeLock = Any()
    private val random = SecureRandom()
    @Volatile private var closed = false
    @Volatile var model: String = ""
        private set
    @Volatile var closeCode: Int = 0
        private set

    /**
     * Synchronous handshake + setup send. Returns null when the WebSocket is open and setup was
     * sent (the server still answers with setupComplete through [Listener]), or the real failure.
     */
    fun connect(model: String, systemPrompt: String, voiceName: String, tools: org.json.JSONArray?, listener: Listener): ConnectFailure? {
        this.model = model
        if (relay == null && key.isBlank()) return ConnectFailure(VoiceErrors.KEY_REJECTED, 0, "no key")
        var s: java.net.Socket? = null
        try {
            val host = relay?.host ?: GeminiLiveProtocol.HOST
            val port = relay?.port ?: 443
            val secure = relay?.secure ?: true
            val raw: java.net.Socket
            if (secure) {
                val ssl = SSLSocketFactory.getDefault().createSocket() as SSLSocket
                ssl.connect(InetSocketAddress(host, port), 9000)
                ssl.soTimeout = 0
                val params = ssl.sslParameters
                params.endpointIdentificationAlgorithm = "HTTPS"
                try { params.serverNames = listOf(SNIHostName(host)) } catch (e: Exception) {}
                ssl.sslParameters = params
                ssl.startHandshake()
                raw = ssl
            } else {
                val plain = java.net.Socket()
                plain.connect(InetSocketAddress(host, port), 9000)
                plain.soTimeout = 0
                raw = plain
            }
            s = raw
            val inp = BufferedInputStream(raw.getInputStream())
            val out = raw.getOutputStream()
            val wsKey = Base64.getEncoder().encodeToString(ByteArray(16).also { random.nextBytes(it) })
            val pathQuery = when {
                relay != null -> relay.pathAndQuery
                ephemeral -> GeminiLiveProtocol.wsUrlForToken(key).removePrefix("wss://${GeminiLiveProtocol.HOST}")
                else -> GeminiLiveProtocol.wsUrl(key).removePrefix("wss://${GeminiLiveProtocol.HOST}")
            }
            val hostHeader = if (relay != null && ((secure && port != 443) || (!secure && port != 80))) "$host:$port" else host
            val origin = if (relay != null) (if (secure) "https://$host" else "http://$host") else GeminiLiveProtocol.WS_ORIGIN
            val authLine = if (relay != null) "Authorization: Bearer ${relay.appToken}\r\n" else ""
            val req = "GET $pathQuery HTTP/1.1\r\n" +
                "Host: $hostHeader\r\n" +
                "Upgrade: websocket\r\n" +
                "Connection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $wsKey\r\n" +
                "Sec-WebSocket-Version: 13\r\n" +
                "Origin: $origin\r\n" +
                authLine +
                "User-Agent: AETHER/1.28\r\n\r\n"
            out.write(req.toByteArray(Charsets.US_ASCII))
            out.flush()
            val head = readHttpHead(inp)
            if (head == null) {
                try { raw.close() } catch (e: Exception) {}
                return ConnectFailure(VoiceErrors.NETWORK, 0, "connection closed during handshake")
            }
            val status = head.lineSequence().firstOrNull()?.trim()?.split(" ")?.getOrNull(1)?.toIntOrNull() ?: 0
            if (status != 101) {
                val retryAfter = headerValue(head, "retry-after").let { VoiceErrors.parseRetryAfter(it) }
                val body = try {
                    val buf = ByteArray(900)
                    raw.soTimeout = 1200
                    val n = try { inp.read(buf) } catch (e: Exception) { -1 }
                    if (n > 0) String(buf, 0, n, Charsets.UTF_8) else ""
                } catch (e: Exception) { "" }
                try { raw.close() } catch (e: Exception) {}
                val c = VoiceErrors.classifyHttp("gemini_live", status, body, retryAfter)
                val detail = "HTTP $status " + body.replace(Regex("\\s+"), " ").trim().take(240)
                return ConnectFailure(c.code.ifBlank { VoiceErrors.NETWORK }, status, detail)
            }
            sock = raw
            input = inp
            output = out
            val setup = GeminiLiveProtocol.setupMessage(
                model = model,
                systemInstruction = systemPrompt,
                voiceName = voiceName,
                toolDeclarations = GeminiLiveProtocol.functionDeclarations(tools)
            )
            sendTextInternal(setup)
            Thread({ readLoop(listener) }, "aether-live-reader").apply { isDaemon = true; start() }
            return null
        } catch (e: java.net.SocketTimeoutException) {
            try { s?.close() } catch (x: Exception) {}
            return ConnectFailure(VoiceErrors.TIMEOUT, 0, "handshake timeout")
        } catch (e: Exception) {
            try { s?.close() } catch (x: Exception) {}
            return ConnectFailure(VoiceErrors.NETWORK, 0, (e.message ?: e.javaClass.simpleName).take(160))
        }
    }

    private fun headerValue(head: String, name: String): String? =
        head.lineSequence().firstOrNull { it.trim().lowercase().startsWith("$name:") }
            ?.substringAfter(":")?.trim()

    private fun readHttpHead(inp: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var last4 = 0
        while (buf.size() < 8192) {
            val b = inp.read()
            if (b < 0) return null
            buf.write(b)
            last4 = ((last4 shl 8) or b) and 0xFFFFFFFF.toInt()
            if (last4 == 0x0D0A0D0A) return String(buf.toByteArray(), Charsets.US_ASCII)
        }
        return null
    }

    private fun sendTextInternal(text: String): Boolean {
        val out = output ?: return false
        return try {
            synchronized(writeLock) {
                val mask = ByteArray(4).also { random.nextBytes(it) }
                out.write(WsFrame.encodeClient(WsFrame.OP_TEXT, text.toByteArray(Charsets.UTF_8), mask))
                out.flush()
            }
            true
        } catch (e: Exception) { false }
    }

    /** Send one microphone chunk (PCM16 16 kHz mono). */
    fun sendAudio(pcm: ByteArray): Boolean {
        if (pcm.isEmpty() || closed) return false
        return sendTextInternal(GeminiLiveProtocol.audioMessage(pcm))
    }

    fun sendAudioStreamEnd() { if (!closed) sendTextInternal(GeminiLiveProtocol.audioStreamEndMessage()) }

    fun sendText(text: String): Boolean = if (closed) false else sendTextInternal(GeminiLiveProtocol.clientTextMessage(text))

    fun sendToolResponse(calls: List<Triple<String, String, String>>): Boolean =
        if (closed) false else sendTextInternal(GeminiLiveProtocol.toolResponseMessage(calls))

    /** Close the socket and stop the reader. Safe to call more than once. */
    fun close(code: Int = 1000, reason: String = "bye") {
        if (closed) return
        closed = true
        try {
            val out = output
            if (out != null) synchronized(writeLock) {
                val mask = ByteArray(4).also { random.nextBytes(it) }
                out.write(WsFrame.encodeClient(WsFrame.OP_CLOSE, WsFrame.closePayload(code, reason), mask))
                out.flush()
            }
        } catch (e: Exception) {}
        try { sock?.close() } catch (e: Exception) {}
    }

    private fun readLoop(listener: Listener) {
        val inp = input
        if (inp == null) { listener.onClosed(0, "no input"); return }
        val frag = ByteArrayOutputStream()
        var fragOpcode = -1
        while (!closed) {
            val frame: WsFrame.Frame = try {
                readFrame(inp) ?: break
            } catch (e: Exception) {
                if (!closed) break else return
            }
            when (frame.opcode) {
                WsFrame.OP_PING -> {
                    try {
                        val out = output
                        if (out != null) synchronized(writeLock) {
                            val mask = ByteArray(4).also { random.nextBytes(it) }
                            out.write(WsFrame.encodeClient(WsFrame.OP_PONG, frame.payload, mask))
                            out.flush()
                        }
                    } catch (e: Exception) {}
                }
                WsFrame.OP_PONG -> {}
                WsFrame.OP_CLOSE -> {
                    val (code, reason) = WsFrame.parseClose(frame.payload)
                    closeCode = code
                    val wasClosed = closed
                    closed = true
                    try { sock?.close() } catch (e: Exception) {}
                    if (!wasClosed) listener.onClosed(code, reason)
                    return
                }
                WsFrame.OP_TEXT, WsFrame.OP_BINARY, WsFrame.OP_CONT -> {
                    val isCont = frame.opcode == WsFrame.OP_CONT
                    if (!frame.fin) {
                        if (!isCont) { frag.reset(); fragOpcode = frame.opcode }
                        frag.write(frame.payload)
                    } else {
                        val full = if (isCont && fragOpcode >= 0) {
                            frag.write(frame.payload)
                            val b = frag.toByteArray()
                            frag.reset(); fragOpcode = -1
                            b
                        } else frame.payload
                        val text = String(full, Charsets.UTF_8)
                        if (text.isNotBlank()) handleMessage(text, listener)
                    }
                }
                else -> {}
            }
        }
        if (!closed) {
            closed = true
            listener.onClosed(0, "connection closed")
        }
    }

    private fun handleMessage(text: String, listener: Listener) {
        for (ev in GeminiLiveProtocol.parseServer(text)) {
            when (ev.kind) {
                GeminiLiveProtocol.Kind.SETUP_COMPLETE -> listener.onSetupComplete()
                GeminiLiveProtocol.Kind.AUDIO -> ev.audio?.let { listener.onAudio(it, ev.sampleRate) }
                GeminiLiveProtocol.Kind.INTERRUPTED -> listener.onInterrupted()
                GeminiLiveProtocol.Kind.TURN_COMPLETE -> listener.onTurnComplete()
                GeminiLiveProtocol.Kind.INPUT_TEXT -> listener.onInputText(ev.text)
                GeminiLiveProtocol.Kind.OUTPUT_TEXT -> listener.onOutputText(ev.text)
                GeminiLiveProtocol.Kind.TOOL_CALL -> listener.onToolCall(ev.callId, ev.callName, ev.callArgs)
                GeminiLiveProtocol.Kind.GO_AWAY -> listener.onGoAway()
                GeminiLiveProtocol.Kind.ERROR -> {
                    val c = VoiceErrors.classifyHttp("gemini_live", ev.code, ev.message)
                    listener.onError(c.code.ifBlank { VoiceErrors.SERVER }, "${ev.status} HTTP ${ev.code} ${ev.message.take(200)}".trim())
                }
                else -> {}
            }
        }
    }

    /** Read exactly one frame from the stream. Returns null on clean EOF. */
    private fun readFrame(inp: InputStream): WsFrame.Frame? {
        val h = ByteArray(2)
        if (!readFully(inp, h, 2)) return null
        val b0 = h[0].toInt() and 0xFF
        val b1 = h[1].toInt() and 0xFF
        val fin = (b0 and 0x80) != 0
        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        var len: Long = (b1 and 0x7F).toLong()
        if (len == 126L) {
            val e = ByteArray(2)
            if (!readFully(inp, e, 2)) return null
            len = (((e[0].toInt() and 0xFF) shl 8) or (e[1].toInt() and 0xFF)).toLong()
        } else if (len == 127L) {
            val e = ByteArray(8)
            if (!readFully(inp, e, 8)) return null
            var v = 0L
            for (i in 0 until 8) v = (v shl 8) or (e[i].toLong() and 0xFF)
            len = v
        }
        if (len < 0 || len > 16L * 1024 * 1024) return null
        val mask = if (masked) ByteArray(4).also { if (!readFully(inp, it, 4)) return null } else null
        val payload = ByteArray(len.toInt())
        if (payload.isNotEmpty() && !readFully(inp, payload, payload.size)) return null
        val body = if (mask != null) WsFrame.mask(payload, mask) else payload
        return WsFrame.Frame(fin, opcode, body)
    }

    private fun readFully(inp: InputStream, buf: ByteArray, n: Int): Boolean {
        var off = 0
        while (off < n) {
            val r = try { inp.read(buf, off, n - off) } catch (e: Exception) { -1 }
            if (r <= 0) return false
            off += r
        }
        return true
    }
}
