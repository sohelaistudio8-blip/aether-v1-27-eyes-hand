package com.yasin.assistant.util

import org.junit.Assert.assertArrayEquals
import com.yasin.assistant.net.EdgeTts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.4: Microsoft Edge read-aloud TTS pure codec tests. */
class EdgeTtsCodecTest1194 {

    @Test
    fun banglaVoicesFemaleFirstThenMale() {
        assertEquals(listOf("bn-BD-NabanitaNeural", "bn-IN-TanishaaNeural"), EdgeTtsCodec.voicesFor("bn", "female"))
        assertEquals(listOf("bn-BD-NabanitaNeural", "bn-IN-TanishaaNeural"), EdgeTtsCodec.voicesFor("bn", "default"))
        assertEquals(listOf("bn-BD-PradeepNeural", "bn-IN-BashkarNeural"), EdgeTtsCodec.voicesFor("bn", "male"))
        assertTrue(EdgeTtsCodec.voicesFor("en", "female").first().startsWith("en-US-"))
    }

    @Test
    fun secMsGecIsUppercaseSha256RoundedToFiveMinutes() {
        val token = "TEST_TOKEN_NOT_A_SECRET"
        val a = EdgeTtsCodec.secMsGec(1_790_000_000_000L, token)
        val b = EdgeTtsCodec.secMsGec(1_790_000_000_000L + 60_000L, token) // same 5-minute window
        val c = EdgeTtsCodec.secMsGec(1_790_000_000_000L + 101_000L, token) // next window
        assertEquals(64, a.length)
        assertEquals(a, a.uppercase())
        assertEquals(a, b)
        assertFalse(a == c)
        assertEquals(a, EdgeTtsCodec.secMsGec(1_790_000_000_000L, token))
    }

    @Test
    fun wsUrlUsesCallerTokenAndNoStoredSecret() {
        val token = "TEST_TOKEN_NOT_A_SECRET"
        val u = EdgeTtsCodec.wsUrl(1_790_000_000_000L, "conn123", token)
        assertTrue(u.startsWith("wss://api.msedgeservices.com/tts/cognitiveservices/websocket/v1?"))
        assertTrue(u.contains("Ocp-Apim-Subscription-Key=$token"))
        assertTrue(u.contains("Sec-MS-GEC=" + EdgeTtsCodec.secMsGec(1_790_000_000_000L, token)))
        assertTrue(u.contains("Sec-MS-GEC-Version=1-143.0.3650.75"))
        assertTrue(u.contains("ConnectionId=conn123"))
        assertFalse(u.contains("speech.platform.bing.com"))
    }

    @Test
    fun edgeTtsIsDisabledAfterTokenRemoval() {
        // Audit D8 security fix: Edge TTS cannot work without a hardcoded token, so it is off.
        assertFalse(EdgeTts.ENABLED)
        val r = EdgeTts.synthesize("হ্যালো", "bn-BD-NabanitaNeural", 0.88f)
        assertNull(r.bytes)
        assertTrue(r.error.contains("disabled", ignoreCase = true))
        val r2 = EdgeTts.synthesize("হ্যালো", "bn-BD-NabanitaNeural", 0.88f, "")
        assertNull(r2.bytes)
    }

    @Test
    fun configAndSsmlFramesMatchTheProtocol() {
        val cfg = EdgeTtsCodec.configMessage("Mon, 21 Dec 2026 03:45:00 GMT")
        assertTrue(cfg.contains("Path:speech.config"))
        assertTrue(cfg.contains("audio-24khz-48kbitrate-mono-mp3"))
        val ssml = EdgeTtsCodec.ssmlMessage("Mon, 21 Dec 2026 03:45:00 GMT", "req1", "হ্যালো <Yasin> & friends", "bn-BD-NabanitaNeural", 0.88f)
        assertTrue(ssml.contains("Path:ssml"))
        assertTrue(ssml.contains("X-RequestId:req1"))
        assertTrue(ssml.contains("xml:lang='bn-BD'"))
        assertTrue(ssml.contains("voice name='bn-BD-NabanitaNeural'"))
        assertTrue(ssml.contains("rate='-12%'"))
        assertTrue(ssml.contains("হ্যালো &lt;Yasin&gt; &amp; friends"))
        assertFalse(ssml.contains("<Yasin>"))
        assertEquals(0, EdgeTtsCodec.ratePct(1.0f))
        assertEquals(-30, EdgeTtsCodec.ratePct(0.5f))
    }

    @Test
    fun clientFrameIsMaskedAndRfc6455Compliant() {
        val payload = "hello".toByteArray(Charsets.UTF_8)
        val mask = byteArrayOf(0x11, 0x22, 0x33, 0x44)
        val frame = EdgeTtsCodec.clientFrame(payload, 1, mask)
        assertEquals(0x81.toByte(), frame[0])            // FIN + text
        assertEquals((0x80 or 5).toByte(), frame[1])     // masked + length 5
        assertArrayEquals(mask, frame.copyOfRange(2, 6))
        val unmasked = EdgeTtsCodec.mask(frame.copyOfRange(6, 11), mask)
        assertArrayEquals(payload, unmasked)
        // Large payload uses 16-bit length.
        val big = ByteArray(300) { 7 }
        val bigFrame = EdgeTtsCodec.clientFrame(big, 1, mask)
        assertEquals((0x80 or 126).toByte(), bigFrame[1])
        assertEquals(300, ((bigFrame[2].toInt() and 0xFF) shl 8) or (bigFrame[3].toInt() and 0xFF))
        assertEquals(2 + 2 + 4 + 300, bigFrame.size)
    }

    @Test
    fun audioFromServerPayloadReadsHeaderAndKeepsOnlyAudio() {
        val header = "Path:audio\r\nContent-Type:audio/mpeg\r\n".toByteArray(Charsets.UTF_8)
        val audio = ByteArray(40) { 0xAB.toByte() }
        val payload = byteArrayOf((header.size shr 8).toByte(), header.size.toByte()) + header + audio
        val got = EdgeTtsCodec.audioFromServerPayload(payload)
        assertNotNull(got)
        assertArrayEquals(audio, got)
        // Non-audio frames and broken headers are ignored.
        val other = "Path:response".toByteArray(Charsets.UTF_8)
        val otherPayload = byteArrayOf((other.size shr 8).toByte(), other.size.toByte()) + other + audio
        assertNull(EdgeTtsCodec.audioFromServerPayload(otherPayload))
        assertNull(EdgeTtsCodec.audioFromServerPayload(byteArrayOf(0, 200.toByte(), 1, 2)))
        assertTrue(EdgeTtsCodec.isTurnEnd("X-RequestId:1\r\nPath:turn.end\r\n\r\n{}"))
        assertFalse(EdgeTtsCodec.isTurnEnd("Path:response"))
    }
}
