package com.yasin.assistant.util

import com.yasin.assistant.brain.BrainUnavailableException
import com.yasin.assistant.brain.Participant
import com.yasin.assistant.core.ActionGuard
import com.yasin.assistant.core.ExcuseGuard
import com.yasin.assistant.core.OfflineCommands
import com.yasin.assistant.net.AiUnavailableException
import com.yasin.assistant.net.LlmException
import com.yasin.assistant.net.OmniDesk
import com.yasin.assistant.net.VoiceEngine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 1.25.0 — the five real-phone bugs of 1.24.0 + dual neural voice helpers.
 * Pure JVM tests: no phone, no network, no API keys.
 */
class Aether1250Test {

    // ---------- Bug 1: virtual_computer missing from ActionGuard allowlist ----------

    @Test fun actionGuardAllowsVirtualComputer() {
        assertTrue(ActionGuard.allowed("virtual_computer"))
        assertEquals("medium", ActionGuard.risk("virtual_computer"))
        assertTrue(ActionGuard.validate("virtual_computer", mapOf("action" to "status")).ok)
        assertTrue(ActionGuard.validate("virtual_computer", mapOf("action" to "terminal", "command" to "ls", "agent" to "jarvis")).ok)
        assertTrue(ActionGuard.validate("virtual_computer", mapOf("action" to "browser", "url" to "https://example.org", "agent" to "nova")).ok)
        assertTrue(ActionGuard.validate("virtual_computer", mapOf("action" to "screenshot", "agent" to "echo")).ok)
        // Bad action, bad argument, missing action, unknown tool are still rejected.
        assertFalse(ActionGuard.validate("virtual_computer", mapOf("action" to "rm_rf")).ok)
        assertFalse(ActionGuard.validate("virtual_computer", mapOf("action" to "status", "evil" to "x")).ok)
        assertFalse(ActionGuard.validate("virtual_computer", emptyMap<String, Any?>()).ok)
        assertFalse(ActionGuard.allowed("not_a_real_tool"))
        // terminal/browser need the approval card; status/start/stop/read do not.
        assertTrue(com.yasin.assistant.tools.ToolExecutor.computerNeedsConfirm("virtual_computer", JSONObject().put("action", "terminal")))
        assertTrue(com.yasin.assistant.tools.ToolExecutor.computerNeedsConfirm("virtual_computer", JSONObject().put("action", "browser")))
        assertFalse(com.yasin.assistant.tools.ToolExecutor.computerNeedsConfirm("virtual_computer", JSONObject().put("action", "status")))
    }

    // ---------- Bug 2: fabricated account/settings excuse + real Bangla guidance ----------

    @Test fun excuseGuardBlocksInventedAccountExcuse() {
        assertTrue(ExcuseGuard.hasExcuse("আপনার অ্যাকাউন্টে এই টুল অ্যানাবেল নেই।"))
        assertTrue(ExcuseGuard.hasExcuse("This tool is not enabled in your settings."))
        assertTrue(ExcuseGuard.hasExcuse("This feature is not available in your account"))
        assertFalse(ExcuseGuard.hasExcuse("ভার্চুয়াল কম্পিউটার এখনো কোনো সার্ভারে জোড়া নেই। Virtual Computer স্ক্রিনে URL ও টোকেন দাও।"))

        val notConnected = ExcuseGuard.reportFor("virtual_computer", "Error: OMNIDESK is not connected. Set server URL and token in the Virtual Computer screen.")
        assertNotNull(notConnected)
        assertTrue(notConnected!!.contains("URL"))
        assertTrue(notConnected.contains("Virtual Computer"))
        assertTrue(notConnected.contains("ভার্চুয়াল কম্পিউটার"))
        assertTrue(notConnected.contains("টোকেন"))
        assertFalse(notConnected.contains("অ্যানাবেল"))

        val blocked = ExcuseGuard.reportFor("virtual_computer", "Error: Blocked: tool virtual_computer is not in ActionGuard allowlist")
        assertNotNull(blocked)
        assertTrue(blocked!!.contains("ActionGuard") || blocked.contains("অনুমোদিত"))
        assertFalse(blocked.contains("অ্যাকাউন্টে"))
    }

    // ---------- Bug 3: "tomar iccha nijer intelligence use koro" ----------

    @Test fun assistantWritesMessageWhenUserLeavesItToHer() {
        assertTrue(OfflineCommands.wantsAssistantToWrite("tomar iccha nijer intelligence use koro"))
        assertTrue(OfflineCommands.wantsAssistantToWrite("তুমি লিখে দাও"))
        assertTrue(OfflineCommands.wantsAssistantToWrite("write it yourself"))
        assertTrue(OfflineCommands.wantsAssistantToWrite("use your intelligence"))
        assertFalse(OfflineCommands.wantsAssistantToWrite("ki likhbo"))
        assertFalse(OfflineCommands.wantsAssistantToWrite(" কী লিখব? "))
        assertFalse(OfflineCommands.wantsAssistantToWrite("hello"))
        assertFalse(OfflineCommands.wantsAssistantToWrite(""))
        // The manager keeps the saved target and forwards to the model with a strict hint.
        val vm = File(root(), "app/src/main/java/com/yasin/assistant/AppViewModel.kt").readText()
        assertTrue(vm.contains("fun composeMessageHint("))
        assertTrue(vm.contains("NEVER ask him what to write"))
        assertTrue(vm.contains("pendingComposeTarget"))
    }

    // ---------- Bug 4: orchestrator failure -> direct chat fallback + real Bangla cause ----------

    @Test fun modelErrorsShowRealCauseInBangla() {
        val brain = BrainUnavailableException(
            "all_failed",
            listOf(Participant("gemini", "Gemini", "gemini-2.5-flash", false, 120, 0, 0, "quota"))
        )
        val say = ModelErrors.describe(brain, LlmException(429, "{\"error\":\"rate\"}", "HTTP 429"))
        assertTrue(say.contains("Gemini"))
        assertTrue(say.contains("429"))
        assertTrue(say.contains("সরাসরি চ্যাট"))
        assertTrue(say.contains("কোটা"))

        val net = ModelErrors.describe(null, AiUnavailableException(java.net.SocketTimeoutException("timeout")))
        assertTrue(net.contains("সরাসরি চ্যাট"))
        assertTrue(ModelErrors.describe(null, java.net.SocketTimeoutException("timeout")).contains("সময়মতো"))

        val empty = ModelErrors.emptyReply()
        assertTrue(empty.contains("খালি উত্তর"))
        assertTrue(ModelErrors.describe(null, null).isNotBlank())
        assertTrue(ModelErrors.kindBn("no_key").contains("কী"))
        assertFalse(ModelErrors.describe(brain, null).contains("small problem"))
    }

    @Test fun viewModelHasDirectFallbackAndRealErrorPath() {
        val vm = File(root(), "app/src/main/java/com/yasin/assistant/AppViewModel.kt").readText()
        assertTrue(vm.contains("class ModelCallException("))
        assertTrue(vm.contains("private suspend fun legacyDirectChat("))
        assertTrue(vm.contains("AiRouter.chat(prefs, messages, tools)"))
        assertTrue(vm.contains("ModelErrors.describe("))
        assertTrue(vm.contains("ModelErrors.emptyReply()"))
        assertTrue(vm.contains("lastTurnError"))
        // Old live fast path and approval gate stay intact.
        assertTrue(vm.contains("1.24.0 live fast path"))
        assertTrue(vm.contains("private suspend fun askConfirm("))
    }

    // ---------- Bug 5: voice backup path, key log, Bangla-capable models, dual voice ----------

    @Test fun voiceIdentityAndBanglaModelFacts() {
        // 1.26.0: male default is Subhajit (Bangla male); Sawyer (8dEUmyPMdDdK91vboYih) is kept as the old id.
        assertEquals("j5PhP1QJv2DvlhRv3mEv", VoiceIdentity.MALE_ELEVEN_VOICE)
        assertEquals("q4yUdydpWxqfmkQH7gK7", VoiceIdentity.FEMALE_ELEVEN_VOICE)
        assertEquals("female", VoiceIdentity.normalize(null))
        assertEquals("male", VoiceIdentity.normalize("MALE"))
        assertEquals(VoiceIdentity.MALE_ELEVEN_VOICE, VoiceIdentity.voiceIdFor("male", "", ""))
        assertEquals("saved-male", VoiceIdentity.voiceIdFor("male", "", "saved-male"))
        assertEquals(VoiceIdentity.FEMALE_ELEVEN_VOICE, VoiceIdentity.voiceIdFor("female", "", "saved-male"))
        assertEquals("legacy-female", VoiceIdentity.femaleId("legacy-female", ""))
        assertEquals("saved-female", VoiceIdentity.femaleId("legacy-female", "saved-female"))
        assertTrue(VoiceIdentity.label("male", "bn").contains("ছেলে"))
        assertTrue(VoiceIdentity.label("female", "bn").contains("মেয়ে"))
        assertTrue(VoiceIdentity.previewLine("bn", "male").contains("এথার"))

        // Docs (checked 2026-12-29): Bengali is listed for eleven_v3 and the eleven_v4 family only.
        assertEquals("eleven_v3", VoiceEngine.BANGLA_ELEVEN_MODELS.first())
        assertTrue(VoiceEngine.BANGLA_ELEVEN_MODELS.containsAll(listOf("eleven_v3", "eleven_v4_turbo", "eleven_v4")))
        assertTrue(VoiceEngine.BANGLA_ELEVEN_MODELS.indexOf("eleven_multilingual_v2") > 2)
        assertEquals(VoiceEngine.BANGLA_ELEVEN_MODELS, VoiceIdentity.BANGLA_MODELS)

        val log = VoiceIdentity.keyLogLine("gemini", "12ab", "limit")
        assertTrue(log.contains("Gemini"))
        assertTrue(log.contains("…12ab"))
        assertTrue(log.contains("(limit)"))
        assertTrue(VoiceIdentity.keyLogLine("elevenlabs", "9z8y", "quota", 429).contains("HTTP 429"))
    }

    @Test fun voiceCacheIsBoundedAndKeyedByVoiceAndText() {
        val cache = VoiceCache(2)
        val k1 = cache.key("gemini", "m1", "voiceA", "bn", "হ্যালো")
        val k2 = cache.key("gemini", "m1", "voiceB", "bn", "হ্যালো")
        val k3 = cache.key("gemini", "m1", "voiceA", "en", "হ্যালো")
        val k4 = cache.key("gemini", "m1", "voiceA", "bn", "হ্যালো")
        assertEquals(k1, k4)
        assertTrue(k1 != k2 && k2 != k3 && k1 != k3)

        cache.put(k1, VoiceCache.Entry(byteArrayOf(1, 2, 3), "gemini", "m1", "A"))
        val got = cache.get(k1)
        assertNotNull(got)
        assertEquals(3, got!!.bytes.size)
        got.bytes[0] = 99 // caller changes its copy; cache stays intact
        assertEquals(1.toByte(), cache.get(k1)!!.bytes[0])

        cache.put(k2, VoiceCache.Entry(byteArrayOf(4), "gemini", "m1", "B"))
        cache.put(k3, VoiceCache.Entry(byteArrayOf(5), "gemini", "m1", "A"))
        assertEquals(2, cache.size)
        assertNull(cache.get(k1)) // least recently used entry was evicted
        cache.put(k4, VoiceCache.Entry(ByteArray(0), "gemini", "m1", "A")) // empty never stored
        assertEquals(2, cache.size)
    }

    @Test fun voiceLoggingAndCacheAreWiredInViewModel() {
        val vm = File(root(), "app/src/main/java/com/yasin/assistant/AppViewModel.kt").readText()
        assertTrue(vm.contains("VoiceIdentity.keyLogLine("))
        assertTrue(vm.contains("VoiceKeys.tail4(key)"))
        assertTrue(vm.contains("ttsCache.key("))
        assertTrue(vm.contains("ttsCache.put("))
        assertTrue(vm.contains("fun setVoiceIdentity("))
        assertTrue(vm.contains("fun saveVoiceIdFemale("))
        assertTrue(vm.contains("fun saveVoiceIdMale("))
        assertTrue(vm.contains("fun previewVoiceIdentity("))
        // Emergency Android TTS stays off by default.
        val prefs = File(root(), "app/src/main/java/com/yasin/assistant/data/Prefs.kt").readText()
        assertTrue(prefs.contains("localTtsBackup"))
        assertTrue(Regex("localTtsBackup[^\\n]*=\\s*false").containsMatchIn(prefs) || prefs.contains("phoneEmergencyOn = false") || !prefs.contains("localTtsBackup = true"))
        val settings = File(root(), "app/src/main/java/com/yasin/assistant/ui/SettingsScreen.kt").readText()
        assertTrue(settings.contains("Voice A"))
        assertTrue(settings.contains("Voice B"))
        assertTrue(settings.contains("saveVoiceIdMale"))
        assertTrue(settings.contains("previewVoiceIdentity"))
    }

    // ---------- Version + OMNIDESK session helpers ----------

    @Test fun versionIs1250AndOmniDeskSessionHelpersExist() {
        val gradle = File(root(), "app/build.gradle").readText()
        assertTrue(Regex("versionCode\\s+(\\d+)").find(gradle)!!.groupValues[1].toInt() >= 54)
        assertTrue(Regex("versionName\\s+'([^']+)'").find(gradle)!!.groupValues[1].startsWith("1.25.") || Regex("versionName\\s+'([^']+)'").find(gradle)!!.groupValues[1].startsWith("1.26.") || Regex("versionName\\s+'([^']+)'").find(gradle)!!.groupValues[1].startsWith("1.27."))
        assertEquals("ws://localhost:8000/ws/control/s-1?token=a%2Bb", OmniDesk.wsControlUrl("http://localhost:8000", "s-1", "a+b"))
        assertEquals("wss://box.example/ws/control/s+2?token=t", OmniDesk.wsControlUrl("https://box.example/", "s 2", "t"))
        val session = OmniDesk.formatSession(JSONObject().put("id", "abcdefghijklmnop").put("agent", "nova").put("status", "paused"))
        assertTrue(session.contains("abcdefghijkl"))
        assertTrue(session.contains("nova"))
        assertTrue(session.contains("PAUSED"))
        val client = File(root(), "app/src/main/java/com/yasin/assistant/net/OmniDesk.kt").readText()
        for (s in listOf("fun createSession(", "fun listSessions(", "fun getSession(", "fun heartbeatSession(", "fun pauseSession(", "fun resumeSession(", "fun stopSession(", "fun sessionLogs(")) {
            assertTrue("OmniDesk missing $s", client.contains(s))
        }
        assertTrue(client.contains("session_id"))
        val screen = File(root(), "app/src/main/java/com/yasin/assistant/ui/VirtualComputerScreen.kt").readText()
        assertTrue(screen.contains("createSession("))
        assertTrue(screen.contains("pauseSession("))
        assertTrue(screen.contains("resumeSession("))
        assertTrue(screen.contains("stopSession("))
    }

    private fun root(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "app/src/main/java").exists()) dir = dir.parentFile!!
        return dir
    }
}
