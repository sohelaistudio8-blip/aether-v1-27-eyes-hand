package com.yasin.assistant.util

import com.yasin.assistant.net.SelfHostedVoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 1.27.0 hook tests: the Android client for the self-hosted AETHER Voice Server.
 * Real localhost HTTP calls against a JDK HttpServer (no Android classes, no mock of our client).
 */
class SelfHostedVoiceTest {

    private fun wav(pcmBytes: Int = 4800, sampleRate: Int = 24000): ByteArray {
        val pcm = ByteArray(pcmBytes)
        // one audible sample so the WAV is not pure silence
        pcm[0] = 0x10
        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        bb.putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        bb.put("data".toByteArray()).putInt(pcm.size)
        return bb.array() + pcm
    }

    /**
     * Tiny blocking HTTP/1.1 server on a raw ServerSocket (the Android unit-test classpath has
     * no com.sun.net.httpserver). Handles one request per accepted connection.
     */
    private fun withServer(
        status: Int = 200,
        response: ByteArray = wav(),
        headers: Map<String, String> = emptyMap(),
        handler: (method: String, path: String, auth: String?, body: String) -> Unit = { _, _, _, _ -> },
        block: (baseUrl: String) -> Unit
    ) {
        val server = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        val thread = Thread {
            try {
                while (!server.isClosed) {
                    val sock = server.accept()
                    sock.use { s ->
                        val input = s.getInputStream()
                        val out = s.getOutputStream()
                        val head = ByteArrayOutputStream()
                        var last4 = 0
                        while (true) {
                            val b = input.read()
                            if (b < 0) break
                            head.write(b)
                            last4 = (last4 shl 8) or (b and 0xff)
                            if (last4 == 0x0d0a0d0a) break
                        }
                        val headText = head.toString(Charsets.UTF_8.name())
                        val lines = headText.split("\r\n")
                        val requestLine = lines.firstOrNull().orEmpty().split(" ")
                        val method = requestLine.getOrNull(0).orEmpty()
                        val path = requestLine.getOrNull(1).orEmpty()
                        var contentLength = 0
                        var auth: String? = null
                        for (line in lines.drop(1)) {
                            val idx = line.indexOf(':')
                            if (idx <= 0) continue
                            val k = line.substring(0, idx).trim().lowercase()
                            val v = line.substring(idx + 1).trim()
                            if (k == "content-length") contentLength = v.toIntOrNull() ?: 0
                            if (k == "authorization") auth = v
                        }
                        val bodyBytes = ByteArray(contentLength)
                        var read = 0
                        while (read < contentLength) {
                            val n = input.read(bodyBytes, read, contentLength - read)
                            if (n < 0) break
                            read += n
                        }
                        val body = String(bodyBytes, 0, read, Charsets.UTF_8)
                        handler(method, path, auth, body)
                        val payload = if (status in 200..299) response else "{\"detail\":\"error\"}".toByteArray()
                        val sb = StringBuilder()
                        sb.append("HTTP/1.1 ").append(status).append(" X\r\n")
                        sb.append("Content-Type: audio/wav\r\n")
                        sb.append("Content-Length: ").append(payload.size).append("\r\n")
                        headers.forEach { (k, v) -> sb.append(k).append(": ").append(v).append("\r\n") }
                        sb.append("Connection: close\r\n\r\n")
                        out.write(sb.toString().toByteArray(Charsets.UTF_8))
                        out.write(payload)
                        out.flush()
                    }
                }
            } catch (e: Exception) {
                // socket closed when the test stops the server
            }
        }
        thread.isDaemon = true
        thread.start()
        try {
            block("http://127.0.0.1:${server.localPort}")
        } finally {
            try {
                server.close()
            } catch (e: Exception) {
            }
        }
    }

    @Test
    fun configValidationRequiresHttpsExceptLocalAndLongToken() {
        assertNull(SelfHostedVoice.validateConfig("https://aether.example.org", "12345678"))
        assertNull(SelfHostedVoice.validateConfig("http://127.0.0.1:8000", "12345678"))
        assertNull(SelfHostedVoice.validateConfig("http://10.0.2.2:8000", "12345678"))
        assertEquals("https_required", SelfHostedVoice.validateConfig("http://aether.example.org", "12345678"))
        assertEquals("token_too_short", SelfHostedVoice.validateConfig("https://aether.example.org", "123"))
        assertEquals("url_empty", SelfHostedVoice.validateConfig("", "12345678"))
        assertEquals("url_invalid", SelfHostedVoice.validateConfig("not a url", "12345678"))
        assertFalse(SelfHostedVoice.isLocalHost("8.8.8.8"))
        assertTrue(SelfHostedVoice.isLocalHost("192.168.0.5"))
    }

    @Test
    fun profileAndBodyAreBuiltCorrectly() {
        assertEquals("aether_bengali_female", SelfHostedVoice.profileFor("bn", "female"))
        assertEquals("aether_bengali_male", SelfHostedVoice.profileFor("bn", "male"))
        assertEquals("aether_english_female", SelfHostedVoice.profileFor("en", "female"))
        assertEquals("companion_female", SelfHostedVoice.DEFAULT_PROFILE)
        val body = SelfHostedVoice.buildBody("হ্যালো \"Aether\"\n", "bn", "aether_bengali_female", 0.88f)
        assertTrue(body.contains("\"language\":\"bn\""))
        assertTrue(body.contains("\"profile\":\"aether_bengali_female\""))
        assertTrue(body.contains("\"speed\":0.88"))
        assertTrue(body.contains("\\\"Aether\\\""))
        assertTrue(body.contains("\\n"))
    }

    @Test
    fun realLocalSynthesisSendsTokenAndReturnsWav() {
        var seenAuth: String? = null
        var seenPath = ""
        var seenBody = ""
        withServer(
            status = 200,
            response = wav(2400),
            headers = mapOf(
                "X-Aether-Engine" to "indic_bn",
                "X-Aether-Voice" to "female",
                "X-Aether-Ttfa-Ms" to "320"
            ),
            handler = { method, path, auth, body ->
                assertEquals("POST", method)
                seenPath = path
                seenAuth = auth
                seenBody = body
            }
        ) { base ->
            val r = SelfHostedVoice.synthesize(
                base, "secret-token-12345", "আমি এথার", "bn", "female", 0.9f
            )
            assertTrue("expected ok, got ${r.error}", r.ok)
            assertEquals("", r.error)
            assertEquals(200, r.status)
            assertEquals("indic_bn", r.engine)
            assertEquals("female", r.voice)
            assertEquals(320, r.ttfaMs)
            assertNotNull(r.bytes)
            assertTrue(SelfHostedVoice.isWav(r.bytes!!))
            assertEquals(44 + 2400, r.bytes!!.size)
        }
        assertEquals("/v1/tts", seenPath)
        assertEquals("Bearer secret-token-12345", seenAuth)
        assertTrue(seenBody.contains("\"profile\":\"aether_bengali_female\""))
        assertTrue(seenBody.contains("আমি এথার"))
    }

    @Test
    fun errorStatusesMapToHonestCodesAndNeverLeakToken() {
        val cases = mapOf(
            401 to "key_rejected",
            403 to "key_rejected",
            404 to "model_missing",
            413 to "too_long",
            422 to "bad_request",
            429 to "rate_limited",
            500 to "server",
            503 to "server",
            504 to "server"
        )
        for ((status, code) in cases) {
            withServer(status = status) { base ->
                val r = SelfHostedVoice.synthesize(base, "secret-token-12345", "hello", "en")
                assertFalse(r.ok)
                assertEquals(code, r.error)
                assertEquals(status, r.status)
                assertNull(r.bytes)
                assertFalse(r.error.contains("secret"))
            }
        }
    }

    @Test
    fun nonWavOrEmptyBodyIsRejectedBeforePlayback() {
        withServer(status = 200, response = "not a wav".toByteArray()) { base ->
            val r = SelfHostedVoice.synthesize(base, "secret-token-12345", "hello", "en")
            assertFalse(r.ok)
            assertEquals("bad_audio", r.error)
        }
        withServer(status = 200, response = ByteArray(0)) { base ->
            val r = SelfHostedVoice.synthesize(base, "secret-token-12345", "hello", "en")
            assertFalse(r.ok)
            assertTrue(r.error == "no_audio" || r.error == "bad_audio")
        }
    }

    @Test
    fun badConfigAndUnreachableServerFailSafely() {
        val r = SelfHostedVoice.synthesize("http://example.org", "secret-token-12345", "hello", "en")
        assertEquals("https_required", r.error)
        val r2 = SelfHostedVoice.synthesize("http://127.0.0.1:1", "secret-token-12345", "hello", "en", connectTimeoutMs = 300, readTimeoutMs = 300)
        assertEquals("network", r2.error)
        val r3 = SelfHostedVoice.synthesize("https://aether.example.org", "secret-token-12345", "   ", "en")
        assertEquals("empty_text", r3.error)
    }
}
