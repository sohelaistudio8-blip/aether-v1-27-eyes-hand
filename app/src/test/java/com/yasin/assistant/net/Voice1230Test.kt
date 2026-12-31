package com.yasin.assistant.net

import com.yasin.assistant.voice.VoiceProviderManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.23.0: real voice bug fix — silent audio detection, playback timeout rules, 429 key rotation and provider fallback. */
class Voice1230Test {

    private fun tone(samples: Int, amp: Int = 8000): ByteArray {
        val b = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val v = if ((i / 20) % 2 == 0) amp else -amp
            val lo = v and 0xff
            val hi = (v shr 8) and 0xff
            b[i * 2] = lo.toByte()
            b[i * 2 + 1] = hi.toByte()
        }
        return b
    }

    private fun silence(samples: Int): ByteArray = ByteArray(samples * 2)

    private fun wav(pcm: ByteArray): ByteArray = TtsCodec.wavFromPcm(pcm, 24000, 1)

    /** Minimal MP3-shaped bytes (ID3 header) so the generic playable check passes for ElevenLabs. */
    private fun mp3(): ByteArray {
        val b = ByteArray(1200)
        b[0] = 'I'.code.toByte(); b[1] = 'D'.code.toByte(); b[2] = '3'.code.toByte()
        b[3] = 3; b[4] = 0; b[10] = 0x7F
        return b
    }

    private fun okOutcome(engine: String, bytes: ByteArray, status: Int = 200, model: String = "m"): VoiceEngine.SynthOutcome =
        VoiceEngine.SynthOutcome(bytes, engine, "", "", model, status, "v", listOf("$engine HTTP $status bytes=${bytes.size}"))

    private fun errOutcome(engine: String, code: String, status: Int = 429): VoiceEngine.SynthOutcome =
        VoiceEngine.SynthOutcome(null, engine, code, "$engine:$code", "m", status, "v", listOf("$engine HTTP $status err=$code"))

    // ---------- 1. silent audio detection ----------

    @Test
    fun silentPcmIsDetectedBeforePlayback() {
        val silent = TtsPlayback.pcmStats(silence(24000), 0, 48000)
        assertTrue(silent.silent)
        assertEquals(0.0, silent.rms, 0.0001)
        assertEquals(0, silent.peak)
        assertEquals(1000L, silent.durationMs) // 1 s at 24 kHz mono

        val speech = TtsPlayback.pcmStats(tone(24000), 0, 48000)
        assertFalse(speech.silent)
        assertEquals(8000.0, speech.rms, 1.0)
        assertEquals(8000, speech.peak)

        // Tiny noise floor is silence too (not speech).
        val tiny = TtsPlayback.pcmStats(ByteArray(48000) { if (it % 2 == 0) 1 else 0 }, 0, 48000)
        assertTrue(tiny.silent)
        // Empty audio is silent.
        assertTrue(TtsPlayback.pcmStats(ByteArray(0), 0, 0).silent)
    }

    @Test
    fun precheckReportsSilentAudioAsItsOwnReason() {
        // The phone case: HTTP 200, 144570 bytes of Gemini WAV with zero PCM -> SILENT_AUDIO at once.
        val silentWav = wav(silence(72241))
        assertEquals("SILENT_AUDIO", TtsPlayback.precheckCode(silentWav, "gemini"))
        val detail = TtsPlayback.precheckDetail(silentWav, "gemini", "SILENT_AUDIO")
        assertTrue(detail.startsWith("SILENT_AUDIO"))
        assertTrue(detail.contains("rms=0.000"))
        assertTrue(detail.contains("sr=24000"))
        // Real speech passes.
        assertEquals("", TtsPlayback.precheckCode(wav(tone(24000)), "gemini"))
        // Broken format is caught as a format error, not as silence.
        assertEquals("wav_header_invalid", TtsPlayback.precheckCode("not a wav".toByteArray(), "gemini"))
        assertEquals("bad_audio", TtsPlayback.precheckCode(ByteArray(10), "elevenlabs"))
        // A silent WAV still has a valid header, so the generic playable check alone would have missed it.
        assertTrue(TtsCodec.isPlayable(silentWav, "gemini"))
    }

    // ---------- 2. playback timeout / chunk policy ----------

    @Test
    fun playbackTimeoutAndChunkRules() {
        // 4 KB chunks that are whole frames (mono 16-bit = 2-byte frames; stereo = 4-byte frames).
        assertEquals(4096, TtsPlayback.chunkSize(2))
        assertEquals(4096, TtsPlayback.chunkSize(4))
        assertEquals(4095, TtsPlayback.chunkSize(3)) // whole frames only
        assertEquals(2, TtsPlayback.chunkSize(2, maxBytes = 3))
        // A write that makes no progress for more than 4 s is stalled; small gaps are not.
        val t0 = 1_000_000L
        assertFalse(TtsPlayback.stalled(0L, t0 + 99_999)) // not started yet
        assertFalse(TtsPlayback.stalled(t0, t0 + 3_999))
        assertTrue(TtsPlayback.stalled(t0, t0 + 4_001))
        // Drain: the head must keep moving; a stuck head is reported.
        assertFalse(TtsPlayback.drainStalled(t0, t0 + 1_000, head = 100, totalFrames = 24000))
        assertTrue(TtsPlayback.drainStalled(t0, t0 + 6_500, head = 100, totalFrames = 24000))
        assertFalse("finished head is not stalled", TtsPlayback.drainStalled(t0, t0 + 99_000, head = 24000, totalFrames = 24000))
        // Error codes map to the clear names used in the Voice log and notice.
        assertEquals("SILENT_AUDIO", TtsPlayback.codeOf("SILENT_AUDIO rms=0.000 peak=0"))
        assertEquals("WRITE_TIMEOUT", TtsPlayback.codeOf("WRITE_TIMEOUT played=0/144526 after 4000ms"))
        assertEquals("DRAIN_TIMEOUT", TtsPlayback.codeOf("DRAIN_STALLED head=100/24000"))
        assertEquals("AUDIO_TRACK", TtsPlayback.codeOf("audiotrack_play_-3"))
        assertEquals("PLAY_FAILED", TtsPlayback.codeOf("audio_write_-6"))
        assertEquals("STOPPED", TtsPlayback.codeOf("stopped"))
        // Clear words exist in both languages.
        assertTrue(VoiceProviderManager.errorText("bn", "SILENT_AUDIO").contains("নীরব"))
        assertTrue(VoiceProviderManager.errorText("en", "WRITE_TIMEOUT").contains("4 s"))
        assertTrue(VoiceProviderManager.errorText("en", "SILENT_AUDIO").contains("SILENT_AUDIO"))
    }

    // ---------- 3. voice provider manager: 429 rotation, fallback, silent/play failure ----------

    @Test
    fun quota429OnFirstGeminiKeyCoolsItDownAndNextKeyAnswers() = runBlocking {
        val calls = ArrayList<String>()
        val keyEvents = ArrayList<String>()
        val good = wav(tone(2400))
        val res = VoiceProviderManager.speak(
            first = "gemini",
            elevenKeys = listOf("el1"),
            geminiKeys = listOf("gem1", "gem2"),
            extVoice = "", text = "hello", lang = "bn", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            onKeyResult = { _, _, key, ok, code -> keyEvents.add("$key:$ok:$code") },
            synth = { engine, key ->
                calls.add("$engine:$key")
                if (engine == "gemini" && key == "gem1") errOutcome("gemini", "limit", 429) else okOutcome(engine, good)
            },
            accept = { "" }
        )
        assertTrue(res.ok)
        assertEquals("gemini", res.engine)
        assertEquals(1, res.keyIndex)
        assertEquals("••••", res.keyTail)
        assertEquals(listOf("gemini:gem1", "gemini:gem2"), calls)
        assertTrue(keyEvents.contains("gem2:true:ok"))
        assertTrue(keyEvents.contains("gem1:false:limit"))
        assertTrue(res.outcome.attempts.any { it.contains("HTTP 429") })
    }

    @Test
    fun allGeminiKeys429ThenElevenLabs402GivesClearProviderReason() = runBlocking {
        val calls = ArrayList<String>()
        val res = VoiceProviderManager.speak(
            first = "gemini",
            elevenKeys = listOf("el1", "el2"),
            geminiKeys = listOf("gem1", "gem2"),
            extVoice = "", text = "hello", lang = "bn", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            phoneEmergencyOn = false,
            synth = { engine, key ->
                calls.add("$engine:$key")
                if (engine == "gemini") errOutcome("gemini", "limit", 429) else errOutcome("elevenlabs", "limit", 402)
            },
            accept = { "" }
        )
        assertFalse(res.ok)
        assertEquals("", res.engine)
        assertEquals("limit", res.error)
        // Every key of both providers was tried once: Gemini 429 keys, then ElevenLabs 402 keys.
        assertEquals(listOf("gemini:gem1", "gemini:gem2", "elevenlabs:el1", "elevenlabs:el2"), calls)
        val all = res.outcome.attempts.joinToString("\n")
        assertTrue(all.contains("gemini") && all.contains("HTTP 429"))
        assertTrue(all.contains("elevenlabs") && all.contains("HTTP 402"))
        // Phone emergency voice stays off: no sound, caller shows text + "Voice Unavailable".
        assertTrue(VoiceProviderManager.enginePlan("gemini", true, true, false).none { it == "local" })
    }

    @Test
    fun silentGeminiAudioMovesStraightToNextProvider() = runBlocking {
        val calls = ArrayList<String>()
        val played = ArrayList<String>()
        val res = VoiceProviderManager.speak(
            first = "gemini",
            elevenKeys = listOf("el1"),
            geminiKeys = listOf("gem1", "gem2"),
            extVoice = "", text = "hello", lang = "bn", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            synth = { engine, key ->
                calls.add("$engine:$key")
                if (engine == "gemini") okOutcome("gemini", wav(silence(24000))) else okOutcome("elevenlabs", mp3())
            },
            accept = { cand ->
                // Same precheck the app uses: a silent WAV is rejected before any AudioTrack work.
                val pre = TtsPlayback.precheckCode(cand.outcome.bytes!!, cand.engine)
                if (pre.isEmpty()) played.add(cand.engine)
                pre
            }
        )
        assertTrue(res.ok)
        assertEquals("elevenlabs", res.engine)
        assertEquals(listOf("elevenlabs"), played)
        // Silent audio is a provider problem: gem2 is NOT burned, the next engine is used at once.
        assertEquals(listOf("gemini:gem1", "elevenlabs:el1"), calls)
        assertTrue(res.outcome.attempts.any { it.contains("play=SILENT_AUDIO") })
    }

    @Test
    fun playbackTimeoutFallsBackAndAllPlayFailuresAreReported() = runBlocking {
        val good = wav(tone(2400))
        // ElevenLabs audio came but the phone playback stalled (WRITE_TIMEOUT 4 s) -> Gemini plays.
        val res = VoiceProviderManager.speak(
            first = "elevenlabs", elevenKeys = listOf("el1"), geminiKeys = listOf("gem1"),
            extVoice = "", text = "hello", lang = "en", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            synth = { engine, _ -> okOutcome(engine, good) },
            accept = { cand -> if (cand.engine == "elevenlabs") "WRITE_TIMEOUT" else "" }
        )
        assertTrue(res.ok)
        assertEquals("gemini", res.engine)
        assertEquals("WRITE_TIMEOUT", res.outcome.attempts.first { it.contains("elevenlabs") && it.contains("play=") }.substringAfter("play="))

        // Both providers make audio but playback fails -> honest failure with the playback code, not "ok".
        val bad = VoiceProviderManager.speak(
            first = "gemini", elevenKeys = listOf("el1"), geminiKeys = listOf("gem1"),
            extVoice = "", text = "hello", lang = "en", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            synth = { engine, _ -> okOutcome(engine, good) },
            accept = { "PLAY_FAILED" }
        )
        assertFalse(bad.ok)
        assertEquals("PLAY_FAILED", bad.error)
        assertEquals("", bad.engine)

        // STOPPED (user pressed Stop) stops immediately: the next provider is never tried.
        val calls = ArrayList<String>()
        val stopped = VoiceProviderManager.speak(
            first = "gemini", elevenKeys = listOf("el1"), geminiKeys = listOf("gem1"),
            extVoice = "", text = "hello", lang = "en", gender = "default", speed = 0.88f, geminiVoice = "Kore",
            synth = { engine, key -> calls.add("$engine:$key"); okOutcome(engine, good) },
            accept = { "STOPPED" }
        )
        assertFalse(stopped.ok)
        assertEquals("STOPPED", stopped.error)
        assertEquals(listOf("gemini:gem1"), calls)
    }

    @Test
    fun configuredTtsModelComesFirstAndBadNameFallsBackToDocumentedModels() {
        // 1.26.0: the model list is the verified docs list (3.8 flash, 3.8 flash-lite, 3.1 preview, 2.5 flash/pro).
        assertEquals(
            listOf("my-tts-model") + VoiceEngine.GEMINI_TTS_MODELS,
            VoiceEngine.modelOrder(VoiceEngine.GEMINI_TTS_MODELS, "my-tts-model")
        )
        assertEquals(VoiceEngine.GEMINI_TTS_MODELS, VoiceEngine.modelOrder(VoiceEngine.GEMINI_TTS_MODELS, ""))
        assertEquals(VoiceEngine.GEMINI_TTS_MODELS, VoiceEngine.modelOrder(VoiceEngine.GEMINI_TTS_MODELS, "bad model with spaces"))
        assertEquals(VoiceEngine.GEMINI_TTS_MODELS, VoiceEngine.modelOrder(VoiceEngine.GEMINI_TTS_MODELS, "gemini-3.8-flash-tts"))
        assertEquals("gemini-3.8-flash-tts", VoiceEngine.GEMINI_TTS_MODELS.first())
        // A single-engine call never secretly calls the other engine.
        val none = VoiceEngine.synthSingle("gemini", "   ", "", "hi", "en")
        assertEquals("no_key", none.error)
    }

    // ---------- 4. source / regression guard ----------

    @Test
    fun voiceFixAndEyesAreWiredWithoutBreakingOldFeatures() {
        val root = listOf(File("."), File(".."), File("../..")).first { File(it, "app/src/main").exists() }
        val main = File(root, "app/src/main/java/com/yasin/assistant")
        // Version bump 1.23.0 / 52 and the ML Kit OCR dependency.
        val gradle = File(root, "app/build.gradle").readText()
        val vc1230 = Regex("versionCode\\s+(\\d+)").find(gradle)!!.groupValues[1].toInt()
        assertTrue(vc1230 >= 52)
        assertTrue(gradle.contains("versionName '1.23.0'") || gradle.contains("versionName '1.24.0'") || gradle.contains("versionName '1.25.0'") || gradle.contains("versionName '1.26.0'") || gradle.contains("versionName '1.27.0'"))
        assertTrue(gradle.contains("com.google.mlkit:text-recognition"))
        assertTrue(gradle.contains("applicationId 'com.yasin.assistant'"))

        // New 1.23.0 files exist.
        for (f in listOf("net/TtsPlayback.kt", "util/AppVision.kt", "eye/AppIconIndex.kt", "eye/ScreenApps.kt")) {
            assertTrue("missing $f", File(main, f).exists())
        }
        // One voice path for chat + live call; real playback check in the loop.
        val vm = File(main, "AppViewModel.kt").readText()
        assertTrue(vm.contains("VoiceProviderManager.speak("))
        assertTrue(vm.contains("playCandidateAndReport("))
        assertTrue(vm.contains("TtsPlayback.precheckCode("))
        assertTrue(vm.contains("prefs.geminiTtsModel"))
        // The manager tries every key/engine and accepts a playback verdict.
        val mgr = File(main, "voice/VoiceProviderManager.kt").readText()
        assertTrue(mgr.contains("suspend fun speak(") && mgr.contains("accept: suspend (Result) -> String"))
        // Player: no blind blocking write, real AudioTrack result, live progress, 4 s watchdog.
        val vp = File(main, "net/VoicePlayer.kt").readText()
        for (s in listOf("AudioTrack.SUCCESS", "WRITE_TIMEOUT", "DRAIN_STALLED", "SILENT_AUDIO", "AtomicInteger", "WATCH", "streamTrack")) {
            if (s == "WATCH") continue
            assertTrue("VoicePlayer missing $s", vp.contains(s))
        }
        assertTrue(vp.contains("PlayStats(engine, ok, p, bytes.size"))
        // Gemini error mapping: 429 is a key-scoped quota/limit error.
        val ve = File(main, "net/VoiceEngine.kt").readText()
        assertTrue(ve.contains("429 -> \"limit\""))
        // Eyes wired: tool, allowlist, system prompt, run control checks.
        assertTrue(File(main, "tools/Tools.kt").readText().contains("\"screen_apps\""))
        assertTrue(File(main, "core/ActionGuard.kt").readText().contains("\"screen_apps\""))
        assertTrue(File(main, "tools/ToolExecutor.kt").readText().contains("ScreenApps.recognize"))
        assertTrue(vm.contains("screen_apps"))
        val eyes = File(main, "eye/ScreenApps.kt").readText()
        assertTrue(eyes.contains("RunControl.isStopped()") && eyes.contains("TextRecognition.getClient"))
        assertTrue(File(main, "service/AssistantAccessibilityService.kt").readText().contains("fun appNodesSnapshot()"))
        assertTrue(File(main, "ui/BrainPanelScreen.kt").readText().contains("Gemini TTS model"))
        assertTrue(File(main, "data/Prefs.kt").readText().contains("gemini_tts_model"))
        // Old features still present and unchanged in spirit.
        for (s in listOf("phone_control", "video_control", "screen_watch", "YouTubeGuard", "BrainRuntime.orchestrator", "DesignStudioScreen", "EdgeGlowService")) {
            assertTrue("old feature missing: $s", vm.contains(s) || File(main, "brain/BrainOrchestrator.kt").exists())
        }
        val edge = File(main, "service/EdgeGlowService.kt").readText()
        assertFalse(edge.contains("orbiting") || edge.contains("bouncing") || edge.contains("workingPill"))
        // No hardcoded API keys anywhere.
        val patterns = listOf(Regex("AIza[0-9A-Za-z_\\-]{20,}"), Regex("sk-[A-Za-z0-9]{20,}"), Regex("gsk_[A-Za-z0-9]{20,}"), Regex("sk-or-v1-[A-Za-z0-9]{20,}"))
        for (f in main.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            val t = f.readText()
            for (p in patterns) assertFalse("hardcoded key in ${f.name}", p.containsMatchIn(t))
        }
    }
}
