package com.yasin.assistant.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.4: ElevenLabs Voice Design bodies, error parsing, voice list and saved voices. */
class VoiceDesignTest1194 {

    @Test
    fun designBodyHasCorrectFieldsAnd20to1000Chars() {
        val body = JSONObject(VoiceDesign.designBody("sweet, slow, young Bengali girl, 18-20, playful"))
        assertEquals("eleven_multilingual_ttv_v2", body.getString("model_id"))
        assertTrue(body.getBoolean("auto_generate_text"))
        assertEquals("sweet, slow, young Bengali girl, 18-20, playful", body.getString("voice_description"))
        assertFalse(body.has("text"))
        // Short prompt is padded to the minimum 20 characters.
        val shortDesc = VoiceDesign.designDescription("মেয়ে")
        assertTrue(shortDesc.length >= 20)
        assertTrue(shortDesc.startsWith("মেয়ে"))
        // Long prompt is capped at 1000 characters.
        assertEquals(1000, VoiceDesign.designDescription("a".repeat(1500)).length)
        assertEquals("", VoiceDesign.designDescription("   "))
    }

    @Test
    fun createBodyHasRequiredFields() {
        val body = JSONObject(VoiceDesign.createBody("", "short", "gen-123"))
        assertEquals("AETHER voice", body.getString("voice_name"))
        assertEquals("gen-123", body.getString("generated_voice_id"))
        assertTrue(body.getString("voice_description").length in 20..1000)
        val body2 = JSONObject(VoiceDesign.createBody("AETHER voice", "a".repeat(2000), "g2"))
        assertEquals(1000, body2.getString("voice_description").length)
    }

    @Test
    fun missingPermissionErrorKeepsRealTextAndBlocksDesign() {
        val raw = "{\"detail\":{\"type\":\"authentication_error\",\"code\":\"unauthorized\",\"message\":\"The API key you used is missing the permission voices_write to execute this operation.\",\"status\":\"missing_permissions\",\"request_id\":\"bcc15d5f\"}}"
        val e = VoiceDesign.parseError(401, raw, write = true)
        assertEquals("missing_permissions", e.code)
        assertTrue(e.blocked)
        assertTrue(e.detail.contains("missing the permission voices_write"))
        val line = VoiceDesign.errorLine(401, e)
        assertTrue(line.startsWith("HTTP 401 — "))
        assertTrue(line.contains("missing_permissions"))
        assertTrue(VoiceDesign.actionBn(e.code).contains("অনুমতি"))
        // Listing voices needs only read: the same error must not block design.
        assertFalse(VoiceDesign.parseError(401, raw, write = false).blocked)
    }

    @Test
    fun invalidKeyAndValidationAndQuotaErrorsAreParsed() {
        val bad = VoiceDesign.parseError(401, "{\"detail\":{\"type\":\"authentication_error\",\"code\":\"unauthorized\",\"message\":\"Invalid API key\",\"status\":\"invalid_api_key\"}}")
        assertEquals("invalid_api_key", bad.code)
        assertFalse(bad.blocked)
        assertEquals("HTTP 401 — Invalid API key [invalid_api_key]", VoiceDesign.errorLine(401, bad))

        val validation = VoiceDesign.parseError(422, "{\"detail\":[{\"loc\":[\"body\",\"voice_description\"],\"msg\":\"ensure this value has at least 20 characters\",\"type\":\"value_error.any_str.min_length\"}]}")
        assertEquals("validation", validation.code)
        assertTrue(validation.detail.contains("voice_description: ensure this value has at least 20 characters"))
        assertTrue(VoiceDesign.errorLine(422, validation).startsWith("HTTP 422 — "))

        val quota = VoiceDesign.parseError(402, "{\"detail\":{\"status\":\"quota_exceeded\",\"message\":\"You have insufficient credits\"}}")
        assertEquals("quota", quota.code)
        assertTrue(VoiceDesign.actionBn(quota.code).contains("402"))
        assertTrue(VoiceDesign.actionBn(quota.code).contains("elevenlabs.io"))
        // 1.19.5: Edge TTS is disabled for security, so the 402 advice names the phone emergency backup.
        assertTrue(VoiceDesign.actionBn(quota.code).contains("ইমার্জেন্সি"))
    }

    @Test
    fun planAndNetworkAndNonJsonErrorsWork() {
        val plan = VoiceDesign.parseError(403, "{\"detail\":{\"status\":\"only_for_creator+\",\"message\":\"Upgrade to a paid plan to use this voice\"}}")
        assertEquals("plan", plan.code)
        assertTrue(plan.blocked)
        assertEquals("network", VoiceDesign.parseError(0, "").code)
        val plain = VoiceDesign.parseError(500, "upstream gateway error")
        assertEquals("server", plain.code)
        assertTrue(plain.detail.contains("upstream gateway error"))
        assertTrue(VoiceDesign.errorLine(0, VoiceDesign.parseError(0, "")).startsWith("Network error — "))
        assertTrue(VoiceDesign.actionBn("unknown").isNotBlank())
    }

    @Test
    fun parsePreviewsAndVoiceId() {
        val json = "{\"previews\":[{\"generated_voice_id\":\"id1\",\"audio_base_64\":\"AAA\"},{\"audio_base_64\":\"BBB\"},{\"generated_voice_id\":\"id2\"}]}"
        val p = VoiceDesign.parsePreviews(json)
        assertEquals(2, p.size)
        assertEquals("id1", p[0].generatedVoiceId)
        assertEquals("AAA", p[0].audioBase64)
        assertTrue(VoiceDesign.parsePreviews("not json").isEmpty())
        assertTrue(VoiceDesign.parsePreviews("{}").isEmpty())
        assertEquals("voice123", VoiceDesign.parseVoiceId("{\"voice_id\":\"voice123\",\"name\":\"AETHER voice\"}"))
        assertNull(VoiceDesign.parseVoiceId("{\"name\":\"x\"}"))
        assertNull(VoiceDesign.parseVoiceId("bad"))
    }

    @Test
    fun parseVoicesListAndSavedFallbackList() {
        val json = "{\"voices\":[" +
            "{\"voice_id\":\"v1\",\"name\":\"Swati\",\"category\":\"premade\"}," +
            "{\"voice_id\":\"v2\",\"category\":\"cloned\"}," +
            "{\"voice_id\":\"v1\",\"name\":\"Duplicate\"}," +
            "{\"name\":\"No id\"}," +
            "\"bad\"" +
            "]}"
        val list = VoiceDesign.parseVoices(json)
        assertEquals(2, list.size)
        assertEquals("v1", list[0].id)
        assertEquals("Swati", list[0].name)
        assertEquals("premade", list[0].category)
        assertEquals("v2", list[1].id)
        assertEquals("v2", list[1].name)
        assertTrue(VoiceDesign.parseVoices("bad json").isEmpty())
        assertTrue(VoiceDesign.parseVoices("{\"voices\":[]}").isEmpty())

        // Yasin's saved voices, Swati S first choice, ids exactly as saved.
        val presets = VoiceDesign.PRESET_VOICES
        assertEquals(4, presets.size)
        assertEquals("q4yUdydpWxqfmkQH7gK7", presets[0].id)
        assertEquals("Swati S", presets[0].name)
        assertEquals("FGY2WhTYpPnrIDTdsKH5", presets[1].id)
        assertEquals("Laura", presets[1].name)
        assertEquals("5WbDBNLwAg4h26Km0GgQ", presets[2].id)
        assertEquals("Arfa", presets[2].name)
        assertEquals("R2uhvdwof9yeSKHWh3sX", presets[3].id)
        assertEquals("Bhumi", presets[3].name)
        for (v in presets) assertNotNull(v.id.ifBlank { null })
        assertTrue(presets.map { it.id }.distinct().size == 4)
    }
}
