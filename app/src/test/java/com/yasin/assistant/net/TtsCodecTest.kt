package com.yasin.assistant.net

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** Computer-only tests for TTS parsing: ElevenLabs MP3 sanity and Gemini base64 PCM/WAV -> WAV. */
class TtsCodecTest {

    private fun fakePcm(samples: Int): ByteArray {
        val b = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val v = ((i % 200) - 100) * 60
            b[i * 2] = (v and 0xff).toByte()
            b[i * 2 + 1] = ((v shr 8) and 0xff).toByte()
        }
        return b
    }

    private fun geminiJson(audio: ByteArray, mime: String): String {
        val part = JSONObject().put(
            "inlineData",
            JSONObject().put("mimeType", mime).put("data", Base64.getEncoder().encodeToString(audio))
        )
        val content = JSONObject().put("parts", org.json.JSONArray().put(part))
        val candidate = JSONObject().put("content", content)
        return JSONObject().put("candidates", org.json.JSONArray().put(candidate)).toString()
    }

    @Test
    fun geminiBodyUsesTheDocumentedRequestShape() {
        // 1.20.7: the real TTS shape: speechConfig.voiceConfig.prebuiltVoiceConfig.voiceName.
        val body = JSONObject(TtsCodec.geminiBody("হ্যালো", "Kore"))
        val gen = body.getJSONObject("generationConfig")
        assertEquals("AUDIO", gen.getJSONArray("responseModalities").getString(0))
        val vc = gen.getJSONObject("speechConfig").getJSONObject("voiceConfig")
        assertEquals("Kore", vc.getJSONObject("prebuiltVoiceConfig").getString("voiceName"))
        assertFalse(vc.has("voice"))
        val part = body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0)
        val text = part.getString("text")
        assertEquals("হ্যালো", text)
        assertFalse(part.has("speech_metadata"))
    }

    @Test
    fun gemini38TtsUsesTheDocumentedInteractionsBody() {
        // 1.26.0: the 3.8 TTS models live on /v1beta/interactions (docs checked 2026-12-29).
        val body = JSONObject(com.yasin.assistant.voice.GeminiTtsApi.interactionsBody("gemini-3.8-flash-tts", "হ্যালো", "Kore"))
        assertEquals("gemini-3.8-flash-tts", body.getString("model"))
        assertEquals("user_input", body.getJSONArray("input").getJSONObject(0).getString("type"))
        assertEquals("audio", body.getJSONObject("response_format").getString("type"))
        assertEquals("Kore", body.getJSONObject("generation_config").getJSONObject("speech_config").getString("voice"))
        assertFalse(body.has("contents"))
    }

    @Test
    fun geminiModelIsTheDocumentedTtsModel() {
        assertEquals("gemini-3.8-flash-tts", TtsCodec.GEMINI_TTS_MODEL)
        assertEquals("gemini-3.8-flash-tts", VoiceEngine.GEMINI_TTS_MODELS.first())
        assertTrue(VoiceEngine.GEMINI_TTS_MODELS.contains("gemini-2.5-flash-preview-tts"))
        // The invented 1.20.x id that caused HTTP 404 is gone for good.
        assertFalse(VoiceEngine.GEMINI_TTS_MODELS.contains("gemini-2.5-flash-tts"))
    }

    @Test
    fun elevenModelOrderStartsWithTheBriefOrder() {
        assertEquals(listOf("eleven_multilingual_v2", "eleven_turbo_v2_5", "eleven_flash_v2_5"), VoiceEngine.ELEVEN_MODELS.take(3))
        assertEquals("eleven_v3", VoiceEngine.BANGLA_ELEVEN_MODELS.first())
        assertTrue(VoiceEngine.BANGLA_ELEVEN_MODELS.contains("eleven_v4_turbo"))
        assertTrue(VoiceEngine.BANGLA_ELEVEN_MODELS.contains("eleven_v4"))
    }

    @Test
    fun banglaTriesARealBengaliCapableModelFirst() {
        // 1.25.0: ElevenLabs docs list Bengali for eleven_v3, eleven_v4_turbo and eleven_v4.
        assertEquals("eleven_v3", VoiceEngine.BANGLA_ELEVEN_MODELS.first())
        assertTrue(VoiceEngine.BANGLA_ELEVEN_MODELS.contains("eleven_v3"))
        assertTrue(VoiceEngine.BANGLA_ELEVEN_MODELS.contains("eleven_v4_turbo"))
        assertTrue(VoiceEngine.BANGLA_ELEVEN_MODELS.indexOf("eleven_multilingual_v2") > 2)
    }

    @Test
    fun chunkAfterAudioIsNotCountedAsAudio() {
        val pcm = fakePcm(2400)
        val tail = "LIST".toByteArray() + byteArrayOf(4, 0, 0, 0) + "INFO".toByteArray()
        val fixed = TtsCodec.fixWavSizes(TtsCodec.wavFromPcm(pcm, 24000, 1) + tail)!!
        assertEquals(pcm.size, TtsCodec.parseWav(fixed)!!.pcmSize)
    }

    @Test
    fun geminiBase64PcmIsWrappedInValidWav() {
        val pcm = fakePcm(2400)
        val json = geminiJson(pcm, "audio/L16;codec=pcm;rate=24000")
        val wav = TtsCodec.parseGeminiAudio(json)
        assertNotNull(wav)
        wav!!
        assertTrue(TtsCodec.isRiffWav(wav))
        // 44-byte WAV header at 24000 Hz / 16 bit / 1 channel.
        assertEquals(44 + pcm.size, wav.size)
        val info = TtsCodec.parseWav(wav)
        assertNotNull(info)
        assertEquals(24000, info!!.sampleRate)
        assertEquals(1, info.channels)
        assertEquals(16, info.bits)
        assertEquals(pcm.size, info.pcmSize)
        assertArrayEquals(pcm, wav.copyOfRange(info.pcmOffset, info.pcmOffset + info.pcmSize))
        assertTrue(TtsCodec.isPlayable(wav, "gemini"))
    }

    @Test
    fun geminiBase64CompleteWavIsKeptWithFixedSizes() {
        val pcm = fakePcm(1600)
        val good = TtsCodec.wavFromPcm(pcm, 24000, 1)
        // Simulate a response whose RIFF and data size fields are zero (plays silently in some players).
        val zeroed = good.copyOf()
        for (i in 4 until 8) zeroed[i] = 0
        for (i in 40 until 44) zeroed[i] = 0
        val fixed = TtsCodec.parseGeminiAudio(geminiJson(zeroed, "audio/wav"))
        assertNotNull(fixed)
        assertEquals(good.size, fixed!!.size)
        val info = TtsCodec.parseWav(fixed)
        assertNotNull(info)
        assertEquals(pcm.size, info!!.pcmSize)
        assertEquals(24000, info.sampleRate)
    }

    @Test
    fun geminiReplyWithoutAudioGivesNull() {
        assertNull(TtsCodec.parseGeminiAudio("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"hi\"}]}}]}"))
        assertNull(TtsCodec.parseGeminiAudio("not json"))
        assertNull(TtsCodec.parseGeminiAudio("{\"error\":{\"code\":400}}"))
    }

    @Test
    fun elevenMp3BytesAreAccepted() {
        val id3 = ByteArray(1000)
        id3[0] = 'I'.code.toByte(); id3[1] = 'D'.code.toByte(); id3[2] = '3'.code.toByte()
        assertTrue(TtsCodec.isPlayable(id3, "elevenlabs"))
        val frame = ByteArray(1000)
        frame[0] = 0xFF.toByte(); frame[1] = 0xFB.toByte()
        assertTrue(TtsCodec.isPlayable(frame, "elevenlabs"))
    }

    @Test
    fun elevenErrorPageAndEmptyAudioAreRejected() {
        val html = "<html><body>{\"detail\":\"invalid_api_key\"}</body></html>".toByteArray()
        assertFalse(TtsCodec.isPlayable(html, "elevenlabs"))
        assertFalse(TtsCodec.isPlayable(ByteArray(0), "elevenlabs"))
        assertFalse(TtsCodec.isPlayable(ByteArray(100) { 0xFF.toByte() }, "elevenlabs"))
        // JSON error body returned with a 200 must not reach the player as "audio".
        val jsonErr = "{\"error\":\"quota_exceeded\"}".toByteArray()
        assertFalse(TtsCodec.isPlayable(jsonErr, "elevenlabs"))
        // WAV sanity for Gemini.
        assertFalse(TtsCodec.isPlayable("RIFF".toByteArray(), "gemini"))
        assertFalse(TtsCodec.isPlayable(TtsCodec.wavFromPcm(ByteArray(40), 24000, 1), "gemini"))
    }
}
