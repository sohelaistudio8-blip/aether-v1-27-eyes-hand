package com.yasin.assistant.util

import com.yasin.assistant.net.VoiceEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.19.5: TTS fallback order, male/female switch, recorder source order and diagnostic labels. */
class VoicePolicyTest {

    @Test
    fun defaultChainIsElevenLabsThenGeminiThenEmergencyPhone() {
        val chain = VoicePolicy.chain(
            preferGemini = false, hasElevenKey = true, hasGeminiKey = true, localBackupOn = true
        )
        assertEquals(
            listOf(VoicePolicy.Engine.ELEVENLABS, VoicePolicy.Engine.GEMINI, VoicePolicy.Engine.PHONE),
            chain
        )
        // Edge TTS is disabled and must never appear in the real plan.
        assertFalse(chain.contains(VoicePolicy.Engine.EDGE))
        assertFalse(VoicePolicy.EDGE_ENABLED)
    }

    @Test
    fun geminiFirstOnlyWhenUserChoseGemini() {
        val chain = VoicePolicy.chain(
            preferGemini = true, hasElevenKey = true, hasGeminiKey = true, localBackupOn = true
        )
        assertEquals(
            listOf(VoicePolicy.Engine.GEMINI, VoicePolicy.Engine.ELEVENLABS, VoicePolicy.Engine.PHONE),
            chain
        )
    }

    @Test
    fun phoneBackupOffMeansNoRoboticFallback() {
        val chain = VoicePolicy.chain(
            preferGemini = false, hasElevenKey = true, hasGeminiKey = true, localBackupOn = false
        )
        assertEquals(listOf(VoicePolicy.Engine.ELEVENLABS, VoicePolicy.Engine.GEMINI), chain)
        assertFalse(chain.contains(VoicePolicy.Engine.PHONE))

        // No keys and backup off -> no engine at all; the app shows the text reply and says voice unavailable.
        val none = VoicePolicy.chain(
            preferGemini = false, hasElevenKey = false, hasGeminiKey = false, localBackupOn = false
        )
        assertTrue(none.isEmpty())
        assertTrue(VoicePolicy.unavailableNotice("en").contains("unavailable", ignoreCase = true))
        assertTrue(VoicePolicy.unavailableNotice("bn").isNotBlank())
        assertTrue(VoicePolicy.emergencyNotice("en").contains("emergency", ignoreCase = true))
    }

    @Test
    fun edgeTtsIsNotInTheChainEvenWhenBothPremiumKeysAreMissing() {
        val chain = VoicePolicy.chain(
            preferGemini = false, hasElevenKey = false, hasGeminiKey = false, localBackupOn = true
        )
        assertEquals(listOf(VoicePolicy.Engine.PHONE), chain)
        assertTrue(VoicePolicy.edgeDisabledNotice().contains("disabled", ignoreCase = true))
        // Only an explicit test flag can add Edge, and the shipped default is false.
        val testOnly = VoicePolicy.chain(
            preferGemini = false, hasElevenKey = true, hasGeminiKey = false, localBackupOn = false, edgeEnabled = true
        )
        assertEquals(listOf(VoicePolicy.Engine.ELEVENLABS, VoicePolicy.Engine.EDGE), testOnly)
    }

    @Test
    fun firstWorkingStopsAtFirstSuccessAndSkipsPhoneWhenPremiumWorks() {
        val plan = VoicePolicy.chain(preferGemini = false, hasElevenKey = true, hasGeminiKey = true, localBackupOn = true)
        val tried = ArrayList<VoicePolicy.Engine>()
        val result = VoicePolicy.firstWorking(plan) { engine ->
            tried.add(engine)
            when (engine) {
                VoicePolicy.Engine.ELEVENLABS -> VoicePolicy.EngineAttempt(engine, false, http = 402, error = "credits exhausted")
                VoicePolicy.Engine.GEMINI -> VoicePolicy.EngineAttempt(engine, true, http = 200, bytes = 5000)
                else -> VoicePolicy.EngineAttempt(engine, true, http = 0, bytes = 1)
            }
        }
        assertNotNull(result)
        assertEquals(VoicePolicy.Engine.GEMINI, result!!.engine)
        assertEquals(listOf(VoicePolicy.Engine.ELEVENLABS, VoicePolicy.Engine.GEMINI), tried)
        assertFalse(tried.contains(VoicePolicy.Engine.PHONE))
    }

    @Test
    fun firstWorkingFallsToPhoneOnlyWhenEnabledAndAllPremiumFail() {
        val plan = VoicePolicy.chain(preferGemini = false, hasElevenKey = true, hasGeminiKey = true, localBackupOn = true)
        val result = VoicePolicy.firstWorking(plan) { engine ->
            if (engine == VoicePolicy.Engine.PHONE) VoicePolicy.EngineAttempt(engine, true)
            else VoicePolicy.EngineAttempt(engine, false, http = 402)
        }
        assertEquals(VoicePolicy.Engine.PHONE, result?.engine)
        assertTrue(VoicePolicy.isRobotic(VoicePolicy.Engine.PHONE))
        assertTrue(VoicePolicy.isPremium(VoicePolicy.Engine.ELEVENLABS))
        assertTrue(VoicePolicy.isPremium(VoicePolicy.Engine.GEMINI))
    }

    @Test
    fun maleFemaleSwitchChangesDefaultVoicesButKeepsCustomVoice() {
        // Default is Swati S (female). Male switch picks the male voice.
        assertEquals(VoiceEngine.DEFAULT_ELEVEN_VOICE, VoicePolicy.resolveElevenVoice("default", ""))
        assertEquals(VoiceEngine.MALE_ELEVEN_VOICE, VoicePolicy.resolveElevenVoice("male", VoiceEngine.DEFAULT_ELEVEN_VOICE))
        assertEquals(VoiceEngine.MALE_ELEVEN_VOICE, VoicePolicy.resolveElevenVoice("male", ""))
        // Switching back to female returns to Swati S.
        assertEquals(VoiceEngine.DEFAULT_ELEVEN_VOICE, VoicePolicy.resolveElevenVoice("female", VoiceEngine.MALE_ELEVEN_VOICE))
        // A real custom saved voice id is kept.
        assertEquals("customVoice123", VoicePolicy.resolveElevenVoice("male", "customVoice123"))
        // Gemini default voice changes with gender too.
        assertEquals("Puck", VoicePolicy.resolveGeminiVoice("male", "Kore"))
        assertEquals("Kore", VoicePolicy.resolveGeminiVoice("female", "Kore"))
        assertEquals("Kore", VoicePolicy.resolveGeminiVoice("default", ""))
    }

    @Test
    fun recorderSourceOrderUsesMicFirstInCallModeToo() {
        // 1.19.6: VOICE_COMMUNICATION was near silent on the Vivo Y03t (peakRms 3.6 vs 3229.8 on MIC).
        assertEquals(
            listOf(VoicePolicy.SOURCE_MIC, VoicePolicy.SOURCE_VOICE_COMMUNICATION),
            VoicePolicy.sourceOrder(callMode = true)
        )
        // 1.19.7: room mode stays on MIC only; call mode adds the VOICE_COMMUNICATION fallback.
        assertEquals(
            listOf(VoicePolicy.SOURCE_MIC),
            VoicePolicy.sourceOrder(callMode = false)
        )
        assertEquals("VOICE_COMMUNICATION", VoicePolicy.sourceName(VoicePolicy.SOURCE_VOICE_COMMUNICATION))
        assertEquals("MIC", VoicePolicy.sourceName(VoicePolicy.SOURCE_MIC))
        assertTrue(VoicePolicy.shouldFallbackSource(VoicePolicy.SOURCE_VOICE_COMMUNICATION, initialized = false))
        assertFalse(VoicePolicy.shouldFallbackSource(VoicePolicy.SOURCE_MIC, initialized = false))
        assertFalse(VoicePolicy.shouldFallbackSource(VoicePolicy.SOURCE_VOICE_COMMUNICATION, initialized = true))
    }

    @Test
    fun futureNaturalBengaliFemaleVoiceSlotExistsButIsNotEnabled() {
        val providers = VoicePolicy.naturalProviders()
        assertTrue(providers.first().id == "elevenlabs_swati_s" && providers.first().natural)
        val future = providers.firstOrNull { it.id == VoicePolicy.FUTURE_NATURAL_BN_FEMALE.id }
        assertNotNull(future)
        assertTrue(future!!.natural)
        assertFalse(future.enabled)
        assertTrue(VoicePolicy.auditionChecklist().size >= 4)
    }

    @Test
    fun voiceDiagnosticsSeparateMockFromDeviceAndStartNotTested() {
        val mock = VoiceDiagnostics.mockChecks()
        assertEquals(10, mock.size)
        assertTrue(mock.all { it.source == VoiceDiagnostics.SOURCE_MOCK })
        val device = VoiceDiagnostics.initialDeviceChecks()
        assertTrue(device.isNotEmpty())
        assertTrue(device.all { it.source == VoiceDiagnostics.SOURCE_DEVICE })
        assertTrue(device.all { it.status == VoiceDiagnostics.NOT_TESTED })
        assertEquals(10, VoiceDiagnostics.testDefs().size)
        assertEquals(9, VoiceDiagnostics.preflightDefs().size)
        // A mock PASS must never be labelled as an on-device result.
        assertTrue(mock.none { it.status == VoiceDiagnostics.PASS && it.source == VoiceDiagnostics.SOURCE_DEVICE })
    }
}
