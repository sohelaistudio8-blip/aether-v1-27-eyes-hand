package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.sin

/** 1.19.5: mock-audio tests for the VAD, silence detection and PCM rate rules. No device needed. */
class VoiceVadTest {

    private fun tone(amplitude: Double, samples: Int, freq: Double = 440.0): ShortArray =
        ShortArray(samples) { i -> (amplitude * sin(2.0 * PI * freq * i / 16000.0)).toInt().toShort() }

    private fun toPcm(samples: ShortArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (s in samples) {
            val v = s.toInt()
            out.write(v and 0xff)
            out.write((v shr 8) and 0xff)
        }
        return out.toByteArray()
    }

    @Test
    fun silenceHasZeroRmsAndToneHasExpectedRms() {
        val silent = ShortArray(1600)
        assertEquals(0.0, VoiceVad.rms(silent, 1600), 0.0001)
        val loud = tone(3000.0, 1600)
        val rms = VoiceVad.rms(loud, 1600)
        assertTrue("tone rms should be well above speech threshold: $rms", rms > 1500.0)
        assertTrue(VoiceVad.isSpeech(rms))
        assertFalse(VoiceVad.isSpeech(100.0))
    }

    @Test
    fun rmsOfMockPcmMatchesSampleRms() {
        val pcm = toPcm(tone(2500.0, 800))
        val rms = VoiceVad.rmsOfPcm16(pcm)
        assertTrue(rms > 1200.0)
        assertEquals(1600, pcm.size) // 800 samples * 2 bytes -> 100 ms at 16 kHz mono 16-bit
        assertEquals(1.0, VoiceVad.level(6000.0).toDouble(), 0.0001)
        assertEquals(0.0, VoiceVad.level(0.0).toDouble(), 0.0001)
    }

    @Test
    fun stepStopsOnSilenceOnlyAfterSpeech() {
        val state = VoiceVad.State()
        // 500 ms of silence before any speech: must continue listening, not stop.
        var act = VoiceVad.step(state, VoiceVad.Input(rms = 50.0, nowMs = 500, startedMs = 0, stopRequested = false, emptyMs = 2600))
        assertEquals(VoiceVad.Action.CONTINUE, act)
        // Speech at 700 ms.
        act = VoiceVad.step(state, VoiceVad.Input(rms = 2000.0, nowMs = 700, startedMs = 0, stopRequested = false))
        assertEquals(VoiceVad.Action.CONTINUE, act)
        assertTrue(state.hadSpeech)
        // 1.2 s after the last loud frame -> stop with speech kept.
        act = VoiceVad.step(state, VoiceVad.Input(rms = 20.0, nowMs = 1950, startedMs = 0, stopRequested = false))
        assertEquals(VoiceVad.Action.STOP_SILENCE, act)
        assertTrue(state.peakRms >= 2000.0)
    }

    @Test
    fun noSpeechTimesOutWithoutHanging() {
        val state = VoiceVad.State()
        var act = VoiceVad.Action.CONTINUE
        for (t in 100..3000 step 100) {
            act = VoiceVad.step(state, VoiceVad.Input(rms = 10.0, nowMs = t.toLong(), startedMs = 0, stopRequested = false))
            if (act != VoiceVad.Action.CONTINUE) break
        }
        assertEquals(VoiceVad.Action.STOP_NO_SPEECH, act)
        assertFalse(state.hadSpeech)
    }

    @Test
    fun maxDurationAndStopRequestAreHonoured() {
        // 1.20.0: the recording limit is now 60 seconds.
        val state = VoiceVad.State()
        var act = VoiceVad.Action.CONTINUE
        for (t in 100..62000 step 100) {
            act = VoiceVad.step(state, VoiceVad.Input(rms = 2500.0, nowMs = t.toLong(), startedMs = 0, stopRequested = false))
            if (act != VoiceVad.Action.CONTINUE) break
        }
        assertEquals(VoiceVad.Action.STOP_MAX, act)
        val stop = VoiceVad.step(state, VoiceVad.Input(rms = 2500.0, nowMs = 200, startedMs = 0, stopRequested = true))
        assertEquals(VoiceVad.Action.STOP_REQUESTED, stop)
    }

    @Test
    fun bytesPerSecondProvesRealPcmRate() {
        // 16 kHz * 16 bit * 1 channel = 32000 bytes per second.
        assertEquals(32000.0, VoiceVad.bytesPerSecond(32000, 1000), 0.01)
        assertEquals(0.0, VoiceVad.bytesPerSecond(32000, 0), 0.01)
        // A silent 1 s read still delivers the right number of bytes; RMS proves whether sound exists.
        val pcm = toPcm(ShortArray(16000))
        assertEquals(32000, pcm.size)
        assertEquals(0.0, VoiceVad.rmsOfPcm16(pcm), 0.0001)
        // Stalled recorder: no bytes -> 0 bytes per second -> diagnostic fails honestly.
        assertEquals(0.0, VoiceVad.bytesPerSecond(0, 1000), 0.0001)
    }
}
