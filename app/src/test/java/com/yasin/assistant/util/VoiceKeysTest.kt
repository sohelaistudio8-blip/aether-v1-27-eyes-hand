package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Key save/read round trip and slot rules (same logic the app uses for the voice keys). */
class VoiceKeysTest {

    @Test
    fun saveAndReadRoundTrip() {
        val store = mutableMapOf<String, String>()
        assertEquals("ok", VoiceKeys.saveRoundTrip(store, VoiceKeys.SLOT_ELEVEN, "  sk_live_abcd1234 \n"))
        assertEquals("sk_live_abcd1234", VoiceKeys.read(store, VoiceKeys.SLOT_ELEVEN))
        assertEquals("1234", VoiceKeys.tail4(VoiceKeys.read(store, VoiceKeys.SLOT_ELEVEN)))

        assertEquals("ok", VoiceKeys.saveRoundTrip(store, VoiceKeys.SLOT_GEMINI, "AIzaSyTestKey9876"))
        assertEquals("AIzaSyTestKey9876", VoiceKeys.read(store, VoiceKeys.SLOT_GEMINI))
        assertEquals("9876", VoiceKeys.tail4(VoiceKeys.read(store, VoiceKeys.SLOT_GEMINI)))
    }

    @Test
    fun emptyKeyIsNotSaved() {
        val store = mutableMapOf<String, String>()
        assertEquals("key_empty", VoiceKeys.saveRoundTrip(store, VoiceKeys.SLOT_ELEVEN, "   "))
        assertTrue(store.isEmpty())
    }

    @Test
    fun clearRemovesOnlyItsOwnSlot() {
        val store = mutableMapOf<String, String>()
        VoiceKeys.saveRoundTrip(store, VoiceKeys.SLOT_ELEVEN, "sk_live_abcd1234")
        VoiceKeys.saveRoundTrip(store, VoiceKeys.SLOT_GEMINI, "AIzaSyTestKey9876")
        VoiceKeys.clear(store, VoiceKeys.SLOT_ELEVEN)
        assertEquals("", VoiceKeys.read(store, VoiceKeys.SLOT_ELEVEN))
        assertEquals("AIzaSyTestKey9876", VoiceKeys.read(store, VoiceKeys.SLOT_GEMINI))
    }

    @Test
    fun geminiKeyNeverBecomesTheElevenLabsKey() {
        assertTrue(VoiceKeys.isGeminiKey("AIzaSyTestKey9876"))
        assertFalse(VoiceKeys.isGeminiKey("sk_live_abcd1234"))
        // Old bug: a Gemini key left in the voice slot. It must be ignored for ElevenLabs and used for Gemini.
        assertEquals("", VoiceKeys.pickEleven("AIzaSyTestKey9876", ""))
        assertEquals("AIzaSyTestKey9876", VoiceKeys.pickGemini("", "AIzaSyTestKey9876"))
        // A real ElevenLabs key is picked for ElevenLabs, never for Gemini.
        assertEquals("sk_live_abcd1234", VoiceKeys.pickEleven("sk_live_abcd1234", ""))
        assertEquals("", VoiceKeys.pickGemini("", "sk_live_abcd1234"))
        // Saved slots win when the legacy voice slot holds the other engine's key.
        assertEquals("sk_live_abcd1234", VoiceKeys.pickEleven("AIzaSyTestKey9876", "sk_live_abcd1234"))
        assertEquals("AIzaSyTestKey9876", VoiceKeys.pickGemini("AIzaSyTestKey9876", "sk_live_abcd1234"))
    }
}
