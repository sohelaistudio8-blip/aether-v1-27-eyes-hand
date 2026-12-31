package com.yasin.assistant.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * All settings live in EncryptedSharedPreferences. The file is encrypted with a key
 * that is kept in the Android Keystore and cannot be read outside the app.
 * API keys are never hardcoded and are only sent to the endpoint the user chooses.
 */
class Prefs(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val sp = EncryptedSharedPreferences.create(
        context,
        "yasin_secure_prefs",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    private val defaultProvider = Providers.byId("openrouter")

    var apiKey: String
        get() {
            val legacy = sp.getString("api_key", "") ?: ""
            if (legacy.isNotBlank()) return legacy
            return keysFor(providerId).firstOrNull().orEmpty()
        }
        set(v) { sp.edit().putString("api_key", v).commit() }

    // ---- AETHER OMNIDESK (Virtual Computer): user-entered backend URL + token, encrypted on device. ----
    var omniDeskUrl: String
        get() = sp.getString("omnidesk_url", "") ?: ""
        set(v) { sp.edit().putString("omnidesk_url", v.trim()).apply() }

    var omniDeskToken: String
        get() = sp.getString("omnidesk_token", "") ?: ""
        set(v) { sp.edit().putString("omnidesk_token", v.trim()).commit() }

    var providerId: String
        get() = sp.getString("provider_id", defaultProvider.id) ?: defaultProvider.id
        set(v) { sp.edit().putString("provider_id", v).apply() }

    var baseUrl: String
        get() = sp.getString("base_url", defaultProvider.baseUrl) ?: defaultProvider.baseUrl
        set(v) { sp.edit().putString("base_url", v).apply() }

    var model: String
        get() = sp.getString("model", defaultProvider.defaultModel) ?: defaultProvider.defaultModel
        set(v) { sp.edit().putString("model", v).apply() }

    /** "system", "bn", "en", "hi", "ur", "ar", "es", "fr", "id", "zh" or "ru". */
    var language: String
        get() = sp.getString("language", "system") ?: "system"
        set(v) { sp.edit().putString("language", v).apply() }

    var speakReplies: Boolean
        get() = sp.getBoolean("speak_replies", true)
        set(v) { sp.edit().putBoolean("speak_replies", v).apply() }

    /** Glowing border around the screen while AETHER runs a phone action. */
    var edgeGlow: Boolean
        get() = sp.getBoolean("edge_glow", true)
        set(v) { sp.edit().putBoolean("edge_glow", v).apply() }

    /** 1.19: learn-while-chatting tips during normal chat (can be turned off). */
    var teachEnabled: Boolean
        get() = sp.getBoolean("teach_enabled", true)
        set(v) { sp.edit().putBoolean("teach_enabled", v).apply() }

    /** 1.13: let AETHER control the phone and talk at the same time during a live call. */
    var callPhoneControl: Boolean
        get() = sp.getBoolean("call_phone_control", true)
        set(v) { sp.edit().putBoolean("call_phone_control", v).apply() }

    /** First-run welcome and setup finished or skipped. */
    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) { sp.edit().putBoolean("onboarded", v).apply() }

    /** "friendly", "cute", "girlfriend" or "custom". */
    var persona: String
        get() = sp.getString("persona", "friendly") ?: "friendly"
        set(v) { sp.edit().putString("persona", v).apply() }

    var personaCustom: String
        get() = sp.getString("persona_custom", "") ?: ""
        set(v) { sp.edit().putString("persona_custom", v).apply() }

    /** "elevenlabs" (default) or "gemini". Phone TTS is never used. */
    var voiceProvider: String
        get() = (sp.getString("voice_provider", "elevenlabs") ?: "elevenlabs").let { if (it == "phone") "elevenlabs" else it }
        set(v) { sp.edit().putString("voice_provider", v).apply() }

    /** Speaking speed 0.7 to 1.2. 0.88 is slow and natural. */
    var voiceSpeed: Float
        get() = sp.getFloat("voice_speed", 0.88f).coerceIn(0.7f, 1.2f)
        set(v) { sp.edit().putFloat("voice_speed", v.coerceIn(0.7f, 1.2f)).apply() }

    /** ElevenLabs voice id. Empty = Laura (FGY2WhTYpPnrIDTdsKH5). */
    var voiceModel: String
        get() = sp.getString("voice_model", "eleven_multilingual_v2") ?: "eleven_multilingual_v2"
        set(v) { sp.edit().putString("voice_model", v.trim().ifBlank { "eleven_multilingual_v2" }).apply() }

    var voiceKey: String
        get() = sp.getString("voice_key", "") ?: ""
        set(v) { sp.edit().putString("voice_key", v).commit() }

    var voiceId: String
        get() = sp.getString("voice_id", "") ?: ""
        set(v) { sp.edit().putString("voice_id", v).commit() }

    /** 1.19.4: true when the saved ElevenLabs key cannot use Voice Design (plan or key permission). */
    var voiceDesignBlocked: Boolean
        get() = sp.getBoolean("voice_design_blocked", false)
        set(v) { sp.edit().putBoolean("voice_design_blocked", v).apply() }

    /** 1.15: Gemini TTS voice name (per engine voice), stored next to the ElevenLabs voice id. */
    var geminiVoice: String
        get() = sp.getString("gemini_voice", "Kore") ?: "Kore"
        set(v) { sp.edit().putString("gemini_voice", v.trim().ifBlank { "Kore" }).commit() }

    /**
     * 1.23.0: Gemini TTS model. Default is the documented real TTS model (the one that returned
     * HTTP 200 on the phone); the user can change it. Blank or malformed falls back to the default.
     */
    var geminiTtsModel: String
        get() = sp.getString("gemini_tts_model", "").orEmpty().trim().ifBlank { "gemini-3.8-flash-tts" }
        set(v) { sp.edit().putString("gemini_tts_model", v.trim().ifBlank { "gemini-3.8-flash-tts" }).apply() }

    /**
     * 1.25.0: permanent dual neural voice identity. "female" (Voice B, Swati S) or "male"
     * (Voice A, Sawyer). Each identity keeps its own ElevenLabs Voice ID; a saved ID always wins.
     */
    var voiceIdentity: String
        get() = sp.getString("voice_identity", "").orEmpty().trim().ifBlank {
            when (voiceGender) { "male" -> "male"; else -> "female" }
        }
        set(v) { sp.edit().putString("voice_identity", if (v.trim().lowercase() == "male") "male" else "female").apply() }

    /** Saved ElevenLabs Voice ID for Voice B (female). Empty = default Swati S. */
    var voiceIdFemale: String
        get() = sp.getString("voice_id_female", "") ?: ""
        set(v) { sp.edit().putString("voice_id_female", v.trim()).commit() }

    /** Saved ElevenLabs Voice ID for Voice A (male). Empty = default Sawyer. */
    var voiceIdMale: String
        get() = sp.getString("voice_id_male", "") ?: ""
        set(v) { sp.edit().putString("voice_id_male", v.trim()).commit() }

    /** "default", "male" or "female". */
    var voiceGender: String
        get() = sp.getString("voice_gender", "default") ?: "default"
        set(v) { sp.edit().putString("voice_gender", v).apply() }

    // ---- Voice wake by name ----
    var wakeEnabled: Boolean
        get() = sp.getBoolean("wake_enabled", false)
        set(v) { sp.edit().putBoolean("wake_enabled", v).apply() }

    /** Average pitch in Hz from the enrollment. 0 = not enrolled. */
    var voicePitch: Float
        get() = sp.getFloat("voice_pitch", 0f)
        set(v) { sp.edit().putFloat("voice_pitch", v).apply() }

    var wakePassphrase: String
        get() = sp.getString("wake_passphrase", "ইয়াসিন") ?: "ইয়াসিন"
        set(v) { sp.edit().putString("wake_passphrase", v).apply() }

    // ---- AETHER starts conversations ----
    var proactive: Boolean
        get() = sp.getBoolean("proactive", false)
        set(v) { sp.edit().putBoolean("proactive", v).apply() }

    var proactiveMinutes: Int
        get() = sp.getInt("proactive_minutes", 90)
        set(v) { sp.edit().putInt("proactive_minutes", v).apply() }

    // ---- Telegram updates (optional) ----
    var telegramEnabled: Boolean
        get() = sp.getBoolean("telegram_enabled", false)
        set(v) { sp.edit().putBoolean("telegram_enabled", v).apply() }

    var telegramToken: String
        get() = sp.getString("telegram_token", "") ?: ""
        set(v) { sp.edit().putString("telegram_token", v).apply() }

    var telegramChatId: String
        get() = sp.getString("telegram_chat_id", "") ?: ""
        set(v) { sp.edit().putString("telegram_chat_id", v).apply() }

    // ---- Business: payment details and daily report ----

    /** Experimental CapCut screen automation. Off by default. */
    var capcutEnabled: Boolean
        get() = sp.getBoolean("capcut_enabled", false)
        set(v) { sp.edit().putBoolean("capcut_enabled", v).apply() }

    /** Save each video analysis report as a text file in Downloads/AETHER. */
    var videoSaveNotes: Boolean
        get() = sp.getBoolean("video_save_notes", true)
        set(v) { sp.edit().putBoolean("video_save_notes", v).apply() }

    /** Plain text payment details Yasin shares with clients (bKash/Nagad/bank/PayPal/Stripe link). */
    var paymentDetails: String
        get() = sp.getString("payment_details", "") ?: ""
        set(v) { sp.edit().putString("payment_details", v).apply() }

    var dailyReportEnabled: Boolean
        get() = sp.getBoolean("daily_report_enabled", true)
        set(v) { sp.edit().putBoolean("daily_report_enabled", v).apply() }

    var dailyReportHour: Int
        get() = sp.getInt("daily_report_hour", 21).coerceIn(0, 23)
        set(v) { sp.edit().putInt("daily_report_hour", v.coerceIn(0, 23)).apply() }

    var dailyReportMinute: Int
        get() = sp.getInt("daily_report_minute", 0).coerceIn(0, 59)
        set(v) { sp.edit().putInt("daily_report_minute", v.coerceIn(0, 59)).apply() }

    // ---- Voice per persona/agent (phone voice name, gender, external voice id) ----

    /** Keys: "aether", "persona:<id>", "agent:<id>". Values: JSON {voiceName, gender, extId}. */
    var voiceProfilesJson: String
        get() = sp.getString("voice_profiles", "") ?: ""
        set(v) { sp.edit().putString("voice_profiles", v).apply() }

    /** Starred personas, comma separated. */
    var personaFavorites: String
        get() = sp.getString("persona_favorites", "") ?: ""
        set(v) { sp.edit().putString("persona_favorites", v).apply() }

    // ---- 1.7: screen watch consent, call help, Termux ----

    /** Yasin's consent to send a screenshot to the AI provider when he asks for screen watch. Off by default. */
    var screenWatchConsent: Boolean
        get() = sp.getBoolean("screen_watch", false)
        set(v) { sp.edit().putBoolean("screen_watch", v).apply() }

    /** Read out the caller name by voice when a call rings. */
    var announceCaller: Boolean
        get() = sp.getBoolean("announce_caller", true)
        set(v) { sp.edit().putBoolean("announce_caller", v).apply() }

    /** Send an automatic SMS after a missed call. Off by default. */
    var missedCallSms: Boolean
        get() = sp.getBoolean("missed_call_sms", false)
        set(v) { sp.edit().putBoolean("missed_call_sms", v).apply() }

    var missedCallSmsText: String
        get() = sp.getString("missed_call_sms_text", "I'll call you back.") ?: "I'll call you back."
        set(v) { sp.edit().putString("missed_call_sms_text", v).apply() }

    /** Optional Termux help. Off by default. */
    var termuxEnabled: Boolean
        get() = sp.getBoolean("termux_enabled", false)
        set(v) { sp.edit().putBoolean("termux_enabled", v).apply() }

    /** Raw encrypted preferences, used only by the local backup and restore. */
    fun raw() = sp

    fun clearKey() { sp.edit().remove("api_key").apply() }

    /**
     * 1.14: an old version stored a Gemini key (starts with AIza) in the voice slot and in the
     * ElevenLabs slot when Gemini TTS was saved. Move it to the Gemini slot so it is used correctly.
     */
    fun fixVoiceKeys() {
        try {
            val vk = voiceKey.trim()
            if (!vk.startsWith("AIza")) return
            if (keyFor("gemini").isBlank()) saveKeyFor("gemini", vk)
            voiceKey = ""
            val own = sp.getString("api_key_elevenlabs", "") ?: ""
            if (own.trim() == vk) sp.edit().remove("api_key_elevenlabs").apply()
        } catch (e: Exception) {
            // never break startup because of key cleanup
        }
    }

    // ---- Per-provider keys (for fallback and "Test key") ----
    // 1.22.0: several keys per provider (at least 5). Keys stay in the encrypted prefs; the old
    // single-key slots are migrated into the list automatically so no saved key is ever lost.

    /** All saved keys for one provider in rotation order. Legacy single slots are merged in. */
    fun keysFor(id: String): List<String> {
        val stored = com.yasin.assistant.brain.KeyStoreCodec.parseList(sp.getString("api_keys_" + id, ""))
        val legacy = ArrayList<String>()
        sp.getString("api_key_" + id, "")?.let { legacy.add(it) }
        if (providerId == id) sp.getString("api_key", "")?.let { legacy.add(it) }
        if (id == "elevenlabs") sp.getString("voice_key", "")?.let { legacy.add(it) }
        var merged = stored
        for (l in legacy) merged = com.yasin.assistant.brain.KeyStoreCodec.merge(merged, l)
        if (merged != stored && merged.isNotEmpty()) {
            // First read after an upgrade: save the migrated list once.
            sp.edit().putString("api_keys_" + id, com.yasin.assistant.brain.KeyStoreCodec.toJson(merged)).apply()
        }
        return merged
    }

    /** Saved key for one provider id (the latest saved one, else the first). */
    fun keyFor(id: String): String {
        val list = keysFor(id)
        val own = sp.getString("api_key_" + id, "")?.trim().orEmpty()
        if (own.isNotBlank() && own in list) return own
        if (providerId == id) {
            val active = sp.getString("api_key", "")?.trim().orEmpty()
            if (active.isNotBlank() && active in list) return active
        }
        return list.firstOrNull().orEmpty()
    }

    /** Adds a key to the provider's pool (no duplicate). Existing keys keep working. */
    fun saveKeyFor(id: String, key: String) {
        val k = key.trim()
        if (k.isEmpty()) return
        val merged = com.yasin.assistant.brain.KeyStoreCodec.withKey(keysFor(id), k)
        // commit() writes to disk now, so the key is really saved even if the app closes next second.
        sp.edit()
            .putString("api_keys_" + id, com.yasin.assistant.brain.KeyStoreCodec.toJson(merged))
            .putString("api_key_" + id, k).commit()
        if (id == "elevenlabs") sp.edit().putString("voice_key", k).apply()
        if (providerId == id) apiKey = k
    }

    /** Removes one key from the pool by position. Returns the remaining keys. */
    fun removeKeyAt(id: String, index: Int): List<String> {
        val list = keysFor(id)
        if (index < 0 || index >= list.size) return list
        val removed = list[index]
        val left = com.yasin.assistant.brain.KeyStoreCodec.withoutAt(list, index)
        val e = sp.edit().putString("api_keys_" + id, com.yasin.assistant.brain.KeyStoreCodec.toJson(left))
        if ((sp.getString("api_key_" + id, "") ?: "") == removed) {
            if (left.isNotEmpty()) e.putString("api_key_" + id, left.first()) else e.remove("api_key_" + id)
        }
        if (id == "elevenlabs" && (sp.getString("voice_key", "") ?: "") == removed) {
            if (left.isNotEmpty()) e.putString("voice_key", left.first()) else e.remove("voice_key")
        }
        if (providerId == id && (sp.getString("api_key", "") ?: "") == removed) {
            if (left.isNotEmpty()) e.putString("api_key", left.first()) else e.remove("api_key")
        }
        e.commit()
        return left
    }

    /** 1.15: remove every saved key of one provider (clear button). */
    fun clearKeyFor(id: String) {
        val e = sp.edit().remove("api_keys_" + id).remove("api_key_" + id).remove("key_state_" + id)
        if (id == "elevenlabs") e.remove("voice_key")
        if (providerId == id) e.remove("api_key")
        e.commit()
    }

    /** 1.15: remove the saved ElevenLabs key from both voice slots. */
    fun clearElevenKey() {
        clearKeyFor("elevenlabs")
        sp.edit().remove("voice_key").remove("api_key_elevenlabs").commit()
    }

    // ---- 1.22.0: Multi-Brain settings ----

    /** "single", "team" or "auto". */
    var brainMode: String
        get() = sp.getString("brain_mode", "single") ?: "single"
        set(v) { sp.edit().putString("brain_mode", v).apply() }

    /** Provider chosen in Single Brain mode. Empty = the main provider. */
    var brainSelectedProvider: String
        get() = sp.getString("brain_selected_provider", "") ?: ""
        set(v) { sp.edit().putString("brain_selected_provider", v).apply() }

    /** Model chosen in Single Brain mode. Empty = the provider's saved model. */
    var brainSelectedModel: String
        get() = sp.getString("brain_selected_model", "") ?: ""
        set(v) { sp.edit().putString("brain_selected_model", v).apply() }

    var brainJudgeProvider: String
        get() = sp.getString("brain_judge_provider", "gemini") ?: "gemini"
        set(v) { sp.edit().putString("brain_judge_provider", v).apply() }

    var brainJudgeModel: String
        get() = sp.getString("brain_judge_model", "") ?: ""
        set(v) { sp.edit().putString("brain_judge_model", v).apply() }

    /** Timeout per brain in AI Team mode (seconds), clamped to 10-60. */
    var brainTimeoutSec: Int
        get() = sp.getInt("brain_timeout_sec", 25).coerceIn(10, 60)
        set(v) { sp.edit().putInt("brain_timeout_sec", v.coerceIn(10, 60)).apply() }

    var brainStream: Boolean
        get() = sp.getBoolean("brain_stream", true)
        set(v) { sp.edit().putBoolean("brain_stream", v).apply() }

    fun brainProviderEnabled(id: String): Boolean = sp.getBoolean("brain_enabled_" + id, true)

    fun setBrainProviderEnabled(id: String, on: Boolean) {
        sp.edit().putBoolean("brain_enabled_" + id, on).apply()
    }

    /** Saved key cooldown/health state for one provider (no key values inside). */
    fun keyStatesFor(id: String): String? = sp.getString("key_state_" + id, null)

    fun saveKeyStatesFor(id: String, json: String) {
        sp.edit().putString("key_state_" + id, json).apply()
    }

    /** Editable model name for one provider. */
    fun modelFor(id: String): String {
        val m = sp.getString("model_" + id, "") ?: ""
        if (m.isNotBlank()) return m.trim()
        if (id == providerId && model.isNotBlank()) return model.trim()
        return Providers.defaultOf(id)
    }

    fun saveModelFor(id: String, model: String) {
        val m = model.trim()
        if (m.isEmpty()) return
        sp.edit().putString("model_" + id, m).apply()
        if (providerId == id) this.model = m
    }

    /**
     * 1.27.0 hook: self-hosted AETHER Voice Server (open-weight TTS). OFF by default.
     * The 1.26.0 voice path does not use these values yet; they exist so the server client
     * can be switched on later without changing the current engine by accident.
     */
    var aetherVoiceServerEnabled: Boolean
        get() = sp.getBoolean("aether_voice_server_enabled", false)
        set(v) { sp.edit().putBoolean("aether_voice_server_enabled", v).apply() }

    /** Base URL of the self-hosted voice server, for example https://user-space.hf.space */
    var aetherVoiceServerUrl: String
        get() = sp.getString("aether_voice_server_url", "") ?: ""
        set(v) { sp.edit().putString("aether_voice_server_url", v.trim()).commit() }

    /** Bearer token for the voice server. Stored with commit() like other voice keys; never logged. */
    var aetherVoiceServerToken: String
        get() = sp.getString("aether_voice_server_token", "") ?: ""
        set(v) { sp.edit().putString("aether_voice_server_token", v.trim()).commit() }

    /** Optional voice profile override. Empty = pick by language and gender (companion_female). */
    var aetherVoiceServerProfile: String
        get() = sp.getString("aether_voice_server_profile", "") ?: ""
        set(v) { sp.edit().putString("aether_voice_server_profile", v.trim()).apply() }

    /**
     * 1.27.0: AETHER backend (Cloudflare Worker in aether-backend/) base URL and app token.
     * When both are set, Gemini Live gets a short-lived ephemeral token from the backend instead
     * of using the Gemini key directly in the app. Empty = off (old raw-key Live path stays).
     */
    var aetherBackendUrl: String
        get() = sp.getString("aether_backend_url", "") ?: ""
        set(v) { sp.edit().putString("aether_backend_url", v.trim()).commit() }

    /** App token for the AETHER backend (sent as Bearer). Stored encrypted; never logged. */
    var aetherBackendToken: String
        get() = sp.getString("aether_backend_token", "") ?: ""
        set(v) { sp.edit().putString("aether_backend_token", v.trim()).commit() }

    /** 1.17: approved local phone voice used only when both online voice engines fail. 1.20.1: OFF by default. */
    var localTtsBackup: Boolean
        get() = sp.getBoolean("local_tts_backup", com.yasin.assistant.util.VoicePolicy.LOCAL_BACKUP_DEFAULT)
        set(v) { sp.edit().putBoolean("local_tts_backup", v).apply() }

    /** Base URL for one provider, keeping a custom URL for the active custom provider. */
    fun baseUrlFor(id: String): String {
        if (id == providerId && baseUrl.isNotBlank()) return baseUrl
        return Providers.byId(id).baseUrl
    }
}
