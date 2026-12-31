package com.yasin.assistant.util

import com.yasin.assistant.core.ActionGuard
import com.yasin.assistant.core.ExcuseGuard
import com.yasin.assistant.data.WorkspaceStore
import com.yasin.assistant.net.VoiceEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.20.0: WhatsApp search typing, ActionGuard aliases/confirm rules, YouTube fast path, voice chunks, workspace. */
class Aether1200Test {

    @Test
    fun phoneControlAcceptsAliasFieldsAndStillChecksRequired() {
        // The real failure: phone_control with 'message' (and 'contact') was rejected by name.
        val ok = ActionGuard.validate(
            "phone_control",
            mapOf("action" to "send_message", "app" to "imo", "contact" to "বাচ্ছা", "message" to "হ্যালো")
        )
        assertTrue(ok.ok)
        // Extra names are ignored for chat tools, not rejected.
        val extra = ActionGuard.validate("phone_control", mapOf("action" to "read", "whatever" to "x"))
        assertTrue(extra.ok)
        // Required action still checked, and wrong types/ranges still rejected.
        assertFalse(ActionGuard.validate("phone_control", emptyMap()).ok)
        assertFalse(ActionGuard.validate("phone_control", mapOf("action" to "brightness", "percent" to 150)).ok)
        // Other tools stay strict (old security rule is intact).
        assertFalse(ActionGuard.validate("open_app", mapOf("app" to "youtube", "sudo" to "yes")).ok)
        // Sending still needs a real message body.
        assertFalse(ActionGuard.validate("send_message", mapOf("app" to "imo", "target" to "বাচ্ছা")).ok)
    }

    @Test
    fun confirmationRulesCoverSendPostCallDeleteLock() {
        assertTrue(ActionGuard.needsConfirmation("device_control", mapOf("action" to "lock")))
        assertTrue(ActionGuard.needsConfirmation("device_control", mapOf("action" to "send_sms")))
        assertFalse(ActionGuard.needsConfirmation("device_control", mapOf("action" to "flashlight")))
        assertTrue(ActionGuard.needsConfirmation("workspace", mapOf("action" to "delete")))
        assertFalse(ActionGuard.needsConfirmation("workspace", mapOf("action" to "note")))
        assertTrue(ActionGuard.needsConfirmation("send_whatsapp", mapOf("target" to "x", "message" to "y")))
        assertTrue(ActionGuard.needsConfirmation("make_call", mapOf("number" to "1")))
        // New tools are on the allowlist.
        assertTrue(ActionGuard.allowed("device_control"))
        assertTrue(ActionGuard.allowed("workspace"))
    }

    @Test
    fun shortActionCommandNeverTakesTheNoToolFastPath() {
        // The real YouTube failure sentence.
        assertFalse(LiveFlow.isSimpleChat("YouTube এ যায়া একটা গান ছাড়ো"))
        assertFalse(LiveFlow.isSimpleChat("ইউটিউবে একটা গান ছাড়ো"))
        assertFalse(LiveFlow.isSimpleChat("ইমুতে যায়িয়া বাচ্ছাকে হ্যালো পাঠাও"))
        assertFalse(LiveFlow.isSimpleChat("টর্চ জ্বালাও"))
        // Plain chat still takes the fast prompt.
        assertTrue(LiveFlow.isSimpleChat("হ্যালো"))
        assertTrue(LiveFlow.isSimpleChat("কেমন আছো তুমি?"))
        // The fast prompt now tells the model it can use the tools.
        val p = LiveFlow.shortPrompt("bn")
        assertTrue(p.contains("tools"))
        assertTrue(p.contains("Never claim an action was done"))
    }

    @Test
    fun falsePromiseIsBlockedAndHasNoFakeSuccess() {
        assertTrue(ExcuseGuard.hasExcuse("তোমার সব কাজ একদম গুছিয়ে করে দিচ্ছি"))
        assertTrue(ExcuseGuard.hasExcuse("সবকিছু ঠিক করে দিচ্ছি"))
        assertTrue(ExcuseGuard.hasExcuse("I'll take care of everything"))
        assertFalse(ExcuseGuard.hasExcuse("আমি বুঝেছি, এখন করছি।"))
        // No tool ran, so a promise becomes an honest failure line.
        val g = ExcuseGuard.guard("তোমার সব কাজ একদম গুছিয়ে করে দিচ্ছি", null, emptySet(), false)
        assertTrue(g.contains("English:"))
        assertTrue(g.contains("no tool was run"))
    }

    @Test
    fun voiceTimingAndBargeInRules() {
        assertEquals(850L, VoiceVad.SILENCE_STOP_MS)
        assertEquals(60_000L, VoiceVad.MAX_RECORD_MS)
        // Clear loud speech over AETHER stops it; quiet echo or a short blip does not.
        assertTrue(VoiceVad.isBargeIn(2500.0, 900))
        assertFalse(VoiceVad.isBargeIn(900.0, 1200))
        assertFalse(VoiceVad.isBargeIn(3000.0, 300))
        // 1.25.0: eleven_v3 comes first for Bangla (ElevenLabs docs list Bengali for v3 and v4).
        assertEquals("eleven_v3", VoiceEngine.BANGLA_ELEVEN_MODELS.first())
    }

    @Test
    fun speechChunksSplitBySentenceAndStayBounded() {
        val parts = SpeechChunks.chunk("হ্যালো ইয়াসিন। আমি ভালো আছি, তুমি কেমন আছো?")
        assertTrue(parts.size >= 2)
        assertTrue(parts[0].startsWith("হ্যালো ইয়াসিন"))
        assertTrue(parts.joinToString(" ").contains("কেমন আছো"))
        assertTrue(SpeechChunks.chunk("").isEmpty())
        val long = "শব্দ ".repeat(120)
        val chunks = SpeechChunks.chunk(long)
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.all { it.length <= SpeechChunks.MAX_CHUNK_CHARS + 2 })
        assertTrue(SpeechChunks.chunk("এক। দুই। তিন। চার। পাঁচ। ছয়। সাত। আট। নয়।").size <= SpeechChunks.MAX_CHUNKS)
    }

    @Test
    fun searchTypingVerificationAndWorkspaceHelpers() {
        assertTrue(SearchField.typingLanded("Badsha M", "Badsha M"))
        assertTrue(SearchField.typingLanded("Badsha M", "  badsha   m "))
        assertFalse(SearchField.typingLanded("Badsha M", ""))
        assertFalse(SearchField.typingLanded("Badsha M", "Badsha"))
        assertEquals("jarvis", WorkspaceStore.folderName("Jarvis"))
        assertEquals("editor", WorkspaceStore.folderName("../Editor!"))
        assertEquals("jarvis", WorkspaceStore.folderName(""))
        assertTrue(WorkspaceStore.matches("Ledger December", "income 500 taka", "ledger"))
        assertTrue(WorkspaceStore.matches("Ledger December", "income 500 taka", "500"))
        assertFalse(WorkspaceStore.matches("Ledger December", "income 500 taka", "loan"))
        assertTrue(WorkspaceStore.BUILTIN_FOLDERS.containsAll(listOf("jarvis", "editor", "manager", "munshi")))
    }
}
