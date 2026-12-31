package com.yasin.assistant.util

/**
 * Pure key rules for the two voice engines (no Android classes, so the unit test runs on a computer).
 * - Gemini keys start with "AIza". An ElevenLabs key never does.
 * - Each engine has its own slot. A key is saved, then read back to prove it was really written.
 */
object VoiceKeys {
    const val SLOT_ELEVEN = "api_key_elevenlabs"
    const val SLOT_GEMINI = "api_key_gemini"
    const val SLOT_VOICE_LEGACY = "voice_key"

    fun clean(key: String): String = key.trim().replace("\n", "").replace("\r", "").replace(" ", "")

    fun isGeminiKey(key: String): Boolean = clean(key).startsWith("AIza")

    /** Last 4 characters of a key, safe to show on screen. */
    fun tail4(key: String): String {
        val k = clean(key)
        return if (k.length >= 4) k.takeLast(4) else ""
    }

    /** ElevenLabs key: the voice slot when it is a real ElevenLabs key, else the saved ElevenLabs slot. */
    fun pickEleven(voiceKey: String, savedEleven: String): String {
        val v = clean(voiceKey)
        if (v.isNotEmpty() && !isGeminiKey(v)) return v
        val s = clean(savedEleven)
        return if (s.isNotEmpty() && !isGeminiKey(s)) s else ""
    }

    /** Gemini key: the saved Gemini slot, or an old Gemini key that was left in the voice slot. */
    fun pickGemini(savedGemini: String, voiceKey: String): String {
        val g = clean(savedGemini)
        if (g.isNotEmpty()) return g
        val v = clean(voiceKey)
        return if (isGeminiKey(v)) v else ""
    }

    /** Save one key into its slot and read it back. Returns "ok", "key_empty" or "key_not_saved". */
    fun saveRoundTrip(store: MutableMap<String, String>, slot: String, key: String): String {
        val k = clean(key)
        if (k.isEmpty()) return "key_empty"
        store[slot] = k
        return if (store[slot] == k) "ok" else "key_not_saved"
    }

    fun read(store: Map<String, String>, slot: String): String = store[slot] ?: ""

    fun clear(store: MutableMap<String, String>, slot: String) { store.remove(slot) }
}
