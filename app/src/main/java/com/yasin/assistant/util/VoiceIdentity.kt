package com.yasin.assistant.util

import com.yasin.assistant.net.VoiceEngine
import com.yasin.assistant.voice.VoiceProviderManager

/**
 * 1.25.0: two permanent selectable neural voice identities (Voice A male, Voice B female).
 *
 * - Female (Voice B): Swati S, q4yUdydpWxqfmkQH7gK7 (chosen by Yasin earlier, kept).
 * - Male (Voice A): Subhajit, Grounded Bengali Storyteller, j5PhP1QJv2DvlhRv3mEv. Verified 2026-12-29
 *   in the ElevenLabs voice library: Bangla, male, young, pleasant, verified in 20 languages
 *   including Bangla; the #1 most used Bangla voice in the library. It replaces Sawyer
 *   (8dEUmyPMdDdK91vboYih, an ElevenLabs Default voice): the official docs say all Default voices
 *   expire on 31 Dec 2026 and Sawyer is not a Bangla voice. Both IDs can be changed in Settings;
 *   a saved ID always wins.
 *
 * Model facts taken from the official ElevenLabs docs (checked 2026-12-29):
 * - eleven_v3 (70+ languages) and the eleven_v4 family (90+ languages) list Bengali (bn).
 * - eleven_multilingual_v2 (29 languages) and eleven_flash_v2_5 do NOT list Bengali.
 * That is why Bangla now tries the Bangla-capable models first.
 *
 * A real Bangla listening test needs the user's ElevenLabs key on the phone; without it this is
 * reported as BLOCKED BY MISSING CREDENTIALS.
 */
object VoiceIdentity {
    const val FEMALE = "female"
    const val MALE = "male"

    const val FEMALE_ELEVEN_VOICE = VoiceEngine.DEFAULT_ELEVEN_VOICE
    const val MALE_ELEVEN_VOICE = VoiceEngine.MALE_ELEVEN_VOICE
    const val MALE_VOICE_NAME = "Subhajit - Grounded Bengali Storyteller"
    /** Old 1.25.0 male default (ElevenLabs Default voice, expires 31 Dec 2026). */
    const val MALE_ELEVEN_VOICE_OLD = VoiceEngine.MALE_ELEVEN_VOICE_OLD

    /** Bangla-capable first (docs verified), then the older multilingual models as last resort. */
    val BANGLA_MODELS: List<String> = listOf("eleven_v3", "eleven_v4_turbo", "eleven_v4") + VoiceEngine.ELEVEN_MODELS

    fun normalize(id: String?): String = if ((id ?: "").trim().lowercase() == MALE) MALE else FEMALE

    fun label(id: String?, lang: String): String {
        val bn = lang == "bn"
        return if (normalize(id) == MALE) {
            if (bn) "ভয়েস A — ছেলে (Warm, confident)" else "Voice A — Male (warm, confident)"
        } else {
            if (bn) "ভয়েস B — মেয়ে (Swati S)" else "Voice B — Female (Swati S)"
        }
    }

    /** The voice ID for an identity: saved user ID first, else the documented default. */
    fun voiceIdFor(identity: String?, savedFemale: String, savedMale: String): String {
        val f = savedFemale.trim()
        val m = savedMale.trim()
        return if (normalize(identity) == MALE) m.ifEmpty { MALE_ELEVEN_VOICE } else f.ifEmpty { FEMALE_ELEVEN_VOICE }
    }

    /** Legacy single voiceId setting is kept as the female override; a saved custom ID wins for female. */
    fun femaleId(legacyVoiceId: String, savedFemale: String): String =
        savedFemale.trim().ifEmpty { legacyVoiceId.trim() }.ifEmpty { FEMALE_ELEVEN_VOICE }

    fun previewLine(lang: String, identity: String?): String =
        if (normalize(identity) == MALE) {
            if (lang == "bn") "হ্যালো ইয়াসিন, আমি এথার। তোমার সাথে কথা বলতে ভালো লাগছে।"
            else "Hello Yasin, I am Aether. It is good to talk with you."
        } else {
            if (lang == "bn") "হ্যালো ইয়াসিন, আমি এথার। তোমার সাথে কথা বলতে ভালো লাগছে।"
            else "Hello Yasin, I am Aether. It is good to talk with you."
        }

    /** Clear label for the Voice log: which key (last 4 only) got which error. */
    fun keyLogLine(engine: String, keyTail: String, code: String, http: Int = 0): String {
        val en = if (engine == "gemini") "Gemini" else if (engine == "elevenlabs") "ElevenLabs" else engine
        val status = if (http > 0) " HTTP $http" else ""
        return "key | $en key=…$keyTail$status | ${VoiceProviderManager.errorText("en", code)} ($code)"
    }
}
