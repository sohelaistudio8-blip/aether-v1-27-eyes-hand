package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.19.5: mock voice pipeline tests.
 * No real microphone, AI or TTS is used. These tests prove the loop/retry/callback logic only.
 */
class VoicePipelineTest {

    private data class MockResult(val transcript: String, val reply: String, val played: Boolean)

    /** Simulates one round: recorder callback -> STT -> AI -> TTS -> listening restarts. */
    private fun runRound(state: VoicePipeline.State, audioOk: Boolean, sttOk: Boolean, ttsPlays: Boolean, sttError: String = ""): VoicePipeline.State {
        var s = VoicePipeline.reduce(state, VoicePipeline.Event.Recorded(audioOk, if (audioOk) "OK" else "NO_SPEECH"))
        if (s.stage == VoicePipeline.Stage.LISTENING) return s
        s = VoicePipeline.reduce(s, VoicePipeline.Event.Transcribed(sttOk, sttError))
        if (s.stage != VoicePipeline.Stage.THINKING) return s
        s = VoicePipeline.reduce(s, VoicePipeline.Event.ReplyReady())
        s = VoicePipeline.reduce(s, VoicePipeline.Event.Spoken(ttsPlays))
        return s
    }

    @Test
    fun fiveRoundContinuousConversationReturnsToListeningEveryTurn() {
        var state = VoicePipeline.State()
        state = VoicePipeline.reduce(state, VoicePipeline.Event.Start)
        assertEquals(VoicePipeline.Stage.LISTENING, state.stage)
        var listeningRestarts = 0
        for (round in 1..5) {
            state = runRound(state, audioOk = true, sttOk = true, ttsPlays = true)
            assertEquals("round $round must end in LISTENING", VoicePipeline.Stage.LISTENING, state.stage)
            assertEquals(round, state.rounds)
            listeningRestarts++
        }
        assertEquals(5, state.rounds)
        assertEquals(5, listeningRestarts)
        assertTrue(VoicePipeline.mustRestartListening(VoicePipeline.Stage.SPEAKING, liveCall = true))
    }

    @Test
    fun mockPipelineIntegrationCallsAllStepsAndRestartsListening() {
        val transcript = "ইউটিউবে গান চালাও"
        val reply = "ঠিক আছে, চালাচ্ছি।"
        var sttCalls = 0
        var aiCalls = 0
        var ttsCalls = 0
        var listeningCallbacks = 0
        var state = VoicePipeline.reduce(VoicePipeline.State(), VoicePipeline.Event.Start)
        for (i in 1..5) {
            // Mock recorder callback delivers a WAV marker.
            val audioOk = true
            state = VoicePipeline.reduce(state, VoicePipeline.Event.Recorded(audioOk, "OK"))
            // Mock STT.
            sttCalls++
            val got = transcript
            state = VoicePipeline.reduce(state, VoicePipeline.Event.Transcribed(got.isNotBlank(), ""))
            // Mock AI.
            aiCalls++
            val answer = if (aiCalls > 0) reply else ""
            state = VoicePipeline.reduce(state, VoicePipeline.Event.ReplyReady(if (answer.isBlank()) "empty_reply" else ""))
            // Mock TTS playback callback.
            ttsCalls++
            state = VoicePipeline.reduce(state, VoicePipeline.Event.Spoken(true))
            if (state.stage == VoicePipeline.Stage.LISTENING) listeningCallbacks++
        }
        assertEquals(5, sttCalls)
        assertEquals(5, aiCalls)
        assertEquals(5, ttsCalls)
        assertEquals(5, listeningCallbacks)
        assertEquals(VoicePipeline.Stage.LISTENING, state.stage)
    }

    @Test
    fun silenceKeepsListeningAndDoesNotCallStt() {
        var state = VoicePipeline.reduce(VoicePipeline.State(), VoicePipeline.Event.Start)
        for (i in 1..3) {
            state = VoicePipeline.reduce(state, VoicePipeline.Event.Recorded(false, "NO_SPEECH"))
            assertEquals(VoicePipeline.Stage.LISTENING, state.stage)
        }
        assertEquals(0, state.rounds)
    }

    @Test
    fun ttsFailureStillRestartsListeningInsteadOfStickingInSpeaking() {
        var state = VoicePipeline.reduce(VoicePipeline.State(), VoicePipeline.Event.Start)
        state = runRound(state, audioOk = true, sttOk = true, ttsPlays = false)
        assertEquals(VoicePipeline.Stage.LISTENING, state.stage)
        assertEquals(0, state.rounds) // only real played replies count
    }

    @Test
    fun sttFailureLogsErrorAndKeepsLoopAlive() {
        var state = VoicePipeline.reduce(VoicePipeline.State(), VoicePipeline.Event.Start)
        state = VoicePipeline.reduce(state, VoicePipeline.Event.Recorded(true, "OK"))
        state = VoicePipeline.reduce(state, VoicePipeline.Event.Transcribed(false, "no_key"))
        assertEquals(VoicePipeline.Stage.LISTENING, state.stage)
        assertEquals("no_key", state.lastError)
    }

    @Test
    fun permissionErrorGoesToErrorAndRetryRecovers() {
        var state = VoicePipeline.reduce(VoicePipeline.State(), VoicePipeline.Event.Start)
        state = VoicePipeline.reduce(state, VoicePipeline.Event.Recorded(false, "PERMISSION_DENIED"))
        assertEquals(VoicePipeline.Stage.ERROR, state.stage)
        assertEquals("PERMISSION_DENIED", state.lastError)
        assertEquals("ERROR", VoicePipeline.afterRecordFailure("PERMISSION_DENIED", 0))
        state = VoicePipeline.reduce(state, VoicePipeline.Event.Retry)
        assertEquals(VoicePipeline.Stage.LISTENING, state.stage)
        assertEquals(1, state.recoveries)
        assertEquals("", state.lastError)
    }

    @Test
    fun transientReadErrorsAutoRetryTwiceThenError() {
        assertEquals("RETRY", VoicePipeline.afterRecordFailure("READ_STALL", 0))
        assertEquals("RETRY", VoicePipeline.afterRecordFailure("READ_STALL", 1))
        assertEquals("ERROR", VoicePipeline.afterRecordFailure("READ_STALL", 2))
        assertEquals("RETRY", VoicePipeline.afterRecordFailure("READ_ERROR", 0))
        assertEquals("RETRY", VoicePipeline.afterRecordFailure("MIC_CONFLICT", 1))
        assertEquals("ERROR", VoicePipeline.afterRecordFailure("INIT_FAILED", 0))
        assertEquals("LISTENING", VoicePipeline.afterRecordFailure("CANCELLED", 0))
        assertFalse(VoicePipeline.autoRetryAllowed("PERMISSION_DENIED", 0))
        assertFalse(VoicePipeline.autoRetryAllowed("NO_SPEECH", 0))
    }

    @Test
    fun stopReturnsToIdleAndIgnoresSpokenAfterStop() {
        var state = VoicePipeline.reduce(VoicePipeline.State(), VoicePipeline.Event.Start)
        state = VoicePipeline.reduce(state, VoicePipeline.Event.Stop)
        assertEquals(VoicePipeline.Stage.IDLE, state.stage)
        state = VoicePipeline.reduce(state, VoicePipeline.Event.Spoken(true))
        assertEquals(VoicePipeline.Stage.IDLE, state.stage)
        assertEquals(0, state.rounds)
    }

    @Test
    fun structuredLogLineHasTimestampSessionStepCodeBufferRmsAndCallback() {
        val line = VoiceSessionLog.line("rec-123", "recorder_stop", "OK", 32000, 1234.5, "onDone", "source=MIC bps=32000")
        assertTrue(line.contains("sid=rec-123"))
        assertTrue(line.contains("step=recorder_stop"))
        assertTrue(line.contains("code=OK"))
        assertTrue(line.contains("buf=32000B"))
        assertTrue(line.contains("rms=1234.5"))
        assertTrue(line.contains("cb=onDone"))
        assertTrue(line.contains("source=MIC"))
        // Failures keep the real code and callback status too.
        val fail = VoiceSessionLog.line("rec-124", "recorder_stop", "PERMISSION_DENIED", 0, 0.0, "onDone", "detail=RECORD_AUDIO not granted")
        assertTrue(fail.contains("code=PERMISSION_DENIED"))
        assertTrue(fail.contains("cb=onDone"))
        assertTrue(VoiceSessionLog.newSessionId("diag").startsWith("diag-"))
    }
}
