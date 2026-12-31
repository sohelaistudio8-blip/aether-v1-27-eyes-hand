package com.yasin.assistant.util

import com.yasin.assistant.core.Claims
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.19.7 focused tests (JVM only, mock PCM / mock approvals; never a device test):
 * - adaptive VAD with an ambient mic floor above 700 must still detect speech end and end a long round
 * - max-duration round with speech ends normally (OK), not cancelled
 * - source order respects call mode
 * - approval binding: one-time, bound to exact action, expires after TTL
 * - voice mode ownership is call-aware (pure state check, no Android AudioManager)
 */
class VoiceFixes1197Test {

    @Test
    fun ambientFloorAbove700StillDetectsSpeechEnd() {
        val state = VoiceVad.State()
        // Real phone log: ambient floor 900..1500 with nothing said.
        var act = VoiceVad.Action.CONTINUE
        for (t in 100..1200 step 100) {
            val ambient = 900.0 + ((t / 100) % 6) * 120.0 // 900..1500
            act = VoiceVad.step(state, VoiceVad.Input(rms = ambient, nowMs = t.toLong(), startedMs = 0, stopRequested = false))
            assertEquals("ambient below adaptive threshold must not count as speech at t=$t", VoiceVad.Action.CONTINUE, act)
        }
        assertFalse("ambient alone must not set hadSpeech", state.hadSpeech)
        assertTrue("noise floor must have adapted upward: ${state.noiseFloor}", state.noiseFloor > 700.0)
        assertTrue("threshold must sit above the ambient floor: ${state.threshold}", state.threshold > 1500.0)

        // Yasin speaks loudly at 2000..2600 ms.
        act = VoiceVad.step(state, VoiceVad.Input(rms = 5000.0, nowMs = 2000, startedMs = 0, stopRequested = false))
        assertEquals(VoiceVad.Action.CONTINUE, act)
        assertTrue(state.hadSpeech)
        // Back to ambient (about 1400): quiet timer runs and the round stops with STOP_SILENCE.
        for (t in 2100..3400 step 100) {
            act = VoiceVad.step(state, VoiceVad.Input(rms = 1400.0, nowMs = t.toLong(), startedMs = 0, stopRequested = false))
            if (act != VoiceVad.Action.CONTINUE) break
        }
        assertEquals(VoiceVad.Action.STOP_SILENCE, act)
        assertTrue(state.peakRms >= 5000.0)
    }

    @Test
    fun ambientOnlyRoundEndsWithNoSpeechNotEmptyLoop() {
        val state = VoiceVad.State()
        var act = VoiceVad.Action.CONTINUE
        for (t in 100..3000 step 100) {
            act = VoiceVad.step(state, VoiceVad.Input(rms = 1300.0, nowMs = t.toLong(), startedMs = 0, stopRequested = false))
            if (act != VoiceVad.Action.CONTINUE) break
        }
        assertEquals(VoiceVad.Action.STOP_NO_SPEECH, act)
        assertFalse(state.hadSpeech)
    }

    @Test
    fun maxDurationWithSpeechEndsAsOkRoundNotCancelled() {
        val state = VoiceVad.State()
        var act = VoiceVad.Action.CONTINUE
        // Loud speech at 4000 against seed floor 4000 is capped by INITIAL_FLOOR_CAP -> threshold stays below.
        // 1.20.0: the recording limit is now 60 seconds.
        for (t in 100..62000 step 100) {
            act = VoiceVad.step(state, VoiceVad.Input(rms = 4000.0, nowMs = t.toLong(), startedMs = 0, stopRequested = false))
            if (act != VoiceVad.Action.CONTINUE) break
        }
        assertEquals(VoiceVad.Action.STOP_MAX, act)
        assertTrue(state.hadSpeech)
        // STOP_MAX maps to OK in the recorder (speech is kept and sent to transcription).
        assertTrue(state.threshold > 0.0)
    }

    @Test
    fun speechThresholdNeverDropsBelow700() {
        assertEquals(700.0, VoiceVad.speechThreshold(0.0), 0.001)
        assertEquals(700.0, VoiceVad.speechThreshold(-1.0), 0.001)
        // Ambient 1400 -> 1400*1.8 + 250 = 2770, well above the real phone ambient floor.
        assertEquals(2770.0, VoiceVad.speechThreshold(1400.0), 0.001)
        assertTrue(VoiceVad.speechThreshold(1400.0) > 1481.0)
        // Never lowered below 700 even if noiseFloor would ask for less.
        assertEquals(700.0, VoiceVad.speechThreshold(100.0), 0.001)
    }

    @Test
    fun noiseFloorIsFrozenWhileSpeechIsActive() {
        val state = VoiceVad.State()
        VoiceVad.step(state, VoiceVad.Input(rms = 1000.0, nowMs = 100, startedMs = 0, stopRequested = false))
        val before = state.noiseFloor
        VoiceVad.step(state, VoiceVad.Input(rms = 5000.0, nowMs = 200, startedMs = 0, stopRequested = false))
        assertTrue(state.inSpeech)
        assertEquals(before, state.noiseFloor, 0.0001)
    }

    @Test
    fun sourceOrderRespectsCallMode() {
        assertEquals(
            listOf(VoicePolicy.SOURCE_MIC, VoicePolicy.SOURCE_VOICE_COMMUNICATION),
            VoicePolicy.sourceOrder(callMode = true)
        )
        assertEquals(listOf(VoicePolicy.SOURCE_MIC), VoicePolicy.sourceOrder(callMode = false))
    }

    @Test
    fun approvalGrantIsOneTimeBoundToExactAction() {
        val now = 1_000_000L
        val args = "{\"app\":\"whatsapp\",\"target\":\"Mizan\",\"message\":\"hello\"}"
        val summary = "WhatsApp → Mizan\nhello"
        val g = ApprovalBinding.newGrant("universal_message", args, summary, now)
        assertTrue(ApprovalBinding.isValid(g, now + 1000, "universal_message", args, summary))

        // Different message text or recipient is a different action and must be refused.
        assertFalse(ApprovalBinding.isValid(g, now + 1000, "universal_message", args, "WhatsApp → Mizan\nhello!"))
        assertFalse(ApprovalBinding.isValid(g, now + 1000, "universal_message", "{\"target\":\"Other\"}", summary))
        assertFalse(ApprovalBinding.isValid(g, now + 1000, "send_sms", args, summary))

        // One-time: the first consume succeeds, the second is refused.
        assertTrue(ApprovalBinding.consumeIfValid(g, now + 1000, "universal_message", args, summary))
        assertFalse(ApprovalBinding.consumeIfValid(g, now + 1000, "universal_message", args, summary))
        assertTrue(g.used)
    }

    @Test
    fun approvalGrantExpiresAfterTtl() {
        val now = 2_000_000L
        val args = "{}"
        val summary = "Call → 01700000000"
        val g = ApprovalBinding.newGrant("make_call", args, summary, now)
        assertTrue(ApprovalBinding.isValid(g, now + ApprovalBinding.TTL_MS, "make_call", args, summary))
        assertFalse(ApprovalBinding.isValid(g, now + ApprovalBinding.TTL_MS + 1, "make_call", args, summary))
        assertFalse(ApprovalBinding.consumeIfValid(g, now + ApprovalBinding.TTL_MS + 1, "make_call", args, summary))
        assertEquals(120_000L, ApprovalBinding.TTL_MS)
    }

    @Test
    fun approvalHashDoesNotDependOnKeyOrderOnlyOnExactText() {
        val h1 = ApprovalBinding.actionHash("universal_message", "{\"a\":1,\"b\":2}", "summary")
        val h2 = ApprovalBinding.actionHash("universal_message", "{\"a\":1,\"b\":2}", "summary")
        val h3 = ApprovalBinding.actionHash("universal_message", "{\"b\":2,\"a\":1}", "summary")
        assertEquals(h1, h2)
        assertFalse(h1 == h3)
        assertTrue(h1.length == 64)
    }

    @Test
    fun cancelAndSilenceStillAreNotLastErrors() {
        assertTrue(VoicePolicy.isExpectedCode("CANCELLED"))
        assertTrue(VoicePolicy.isExpectedCode("NO_SPEECH"))
        assertFalse(VoicePolicy.isExpectedCode("PLAY_FAILED"))
        assertFalse(VoicePolicy.isExpectedCode("STALE_OR_CHANGED"))
    }

    @Test
    fun sendSummaryShowsFullMessageRecipientAndAttachment() {
        val longMsg = "a".repeat(900)
        val args = JSONObject()
            .put("app", "whatsapp")
            .put("target", "Mizan")
            .put("account", "personal")
            .put("message", longMsg)
            .put("attachment", "photo.jpg")
        val s = com.yasin.assistant.tools.ToolExecutor.summary("universal_message", args)
        assertTrue(s.contains("whatsapp → Mizan"))
        assertTrue(s.contains("account: personal"))
        assertTrue(s.contains(longMsg)) // no 400-char cut
        assertTrue(s.contains("attachment: photo.jpg"))
    }

    @Test
    fun claimsGuardStillBlocksUnverifiedSend() {
        val blocked = Claims.guard("মেসেজটা পাঠিয়ে দিয়েছি", emptySet(), bn = true)
        assertFalse(blocked.contains("পাঠিয়ে দিয়েছি"))
        val allowed = Claims.guard("মেসেজটা পাঠিয়ে দিয়েছি", setOf("send"), bn = true)
        assertTrue(allowed.contains("পাঠিয়ে দিয়েছি"))
    }
}
