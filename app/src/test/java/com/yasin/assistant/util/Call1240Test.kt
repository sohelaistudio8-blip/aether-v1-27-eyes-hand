package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.24.0: live call stages, incoming/outgoing, barge-in detector, context window, faster call rules. */
class Call1240Test {

    @Test
    fun outgoingAndIncomingStages() {
        assertEquals(CallStage.ACTIVE, CallFlow.afterDial(CallStage.DIALING))
        // Dialing never jumps from an incoming ring; accept is the only way out of RINGING.
        assertEquals(CallStage.RINGING, CallFlow.afterDial(CallStage.RINGING))
        assertEquals(CallStage.ACTIVE, CallFlow.afterAccept(CallStage.RINGING))
        assertEquals(CallStage.DIALING, CallFlow.afterAccept(CallStage.DIALING))
        assertEquals(CallStage.IDLE, CallFlow.afterDecline())
        assertTrue(CallFlow.isCall(CallStage.DIALING))
        assertTrue(CallFlow.isCall(CallStage.RINGING))
        assertTrue(CallFlow.isCall(CallStage.ACTIVE))
        assertFalse(CallFlow.isCall(CallStage.IDLE))
    }

    @Test
    fun recordingOnlyInConnectedListeningCall() {
        assertTrue(CallFlow.canRecord(CallStage.ACTIVE, listening = true, muted = false, recorderRunning = false))
        assertFalse("ringing must not record", CallFlow.canRecord(CallStage.RINGING, true, false, false))
        assertFalse("dialing must not record", CallFlow.canRecord(CallStage.DIALING, true, false, false))
        assertFalse("idle must not record", CallFlow.canRecord(CallStage.IDLE, true, false, false))
        assertFalse(CallFlow.canRecord(CallStage.ACTIVE, false, false, false))
        assertFalse(CallFlow.canRecord(CallStage.ACTIVE, true, true, false))
        assertFalse(CallFlow.canRecord(CallStage.ACTIVE, true, false, true))
    }

    @Test
    fun timerAndLabels() {
        assertEquals("00:00", CallFlow.formatTimer(0))
        assertEquals("00:00", CallFlow.formatTimer(999))
        assertEquals("00:00", CallFlow.formatTimer(-5000))
        assertEquals("00:01", CallFlow.formatTimer(1000))
        assertEquals("01:01", CallFlow.formatTimer(61_000))
        assertEquals("59:59", CallFlow.formatTimer(3_599_000))
        assertEquals("100:00", CallFlow.formatTimer(6_000_000))
        assertTrue(CallFlow.stageLabel(CallStage.DIALING, CallDirection.OUTGOING, false).contains("Calling"))
        assertTrue(CallFlow.stageLabel(CallStage.RINGING, CallDirection.INCOMING, true).contains("কল"))
        assertTrue(CallFlow.stageLabel(CallStage.ACTIVE, CallDirection.OUTGOING, false).contains("Connected"))
        assertTrue(CallFlow.directionLabel(CallDirection.INCOMING, false).contains("Incoming"))
        assertTrue(CallFlow.directionLabel(CallDirection.OUTGOING, true).contains("আউটগোয়িং"))
    }

    @Test
    fun contextWindowKeepsNewestCompleteTurns() {
        val list = ArrayList<Pair<String, String>>()
        for (i in 0 until 60) list.add((if (i % 2 == 0) "user" else "assistant") to "message number $i")
        val kept = CallFlow.trimContext(list, 40, 14000)
        assertEquals(40, kept.size)
        assertEquals("user", kept.first().first)
        assertEquals("message number 20", kept.first().second)
        assertEquals("message number 59", kept.last().second)
        // Odd list: the cut moves to the next user message, so the window never starts with an orphan reply.
        val odd = list.drop(1)
        val keptOdd = CallFlow.trimContext(odd, 40, 14000)
        assertEquals("user", keptOdd.first().first)
        // Short history is untouched.
        val short = list.take(4)
        assertEquals(short, CallFlow.trimContext(short))
        // Character bound: huge messages are dropped from the front, newest 2 kept.
        val big = ArrayList<Pair<String, String>>()
        for (i in 0 until 10) big.add((if (i % 2 == 0) "user" else "assistant") to ("x".repeat(5000) + i))
        val keptBig = CallFlow.trimContext(big, 40, 14000)
        assertTrue(keptBig.size <= 3)
        assertTrue(keptBig.last().second.endsWith("9"))
        assertTrue(keptBig.size >= 2)
        assertEquals(2, CallFlow.trimContext(listOf("user" to "a".repeat(30000), "assistant" to "b".repeat(30000)), 40, 1000).size)
        assertTrue(CallFlow.trimContext(emptyList()).isEmpty())
    }

    @Test
    fun liveCallIsFasterThanChat() {
        assertTrue(CallFlow.LIVE_PROVIDER_TIMEOUT_MS < CallFlow.LIVE_MODEL_TIMEOUT_MS)
        assertTrue(CallFlow.LIVE_MODEL_TIMEOUT_MS < FlowPolicy.timeoutMs("model"))
        assertTrue(CallFlow.LISTEN_SILENCE_MS < VoiceVad.SILENCE_STOP_MS)
        assertTrue(CallFlow.RECORDER_START_DELAY_MS < 180)
        assertTrue(CallFlow.BARGE_ONSET_MS in 150..500)
        assertTrue(CallFlow.CONTEXT_MAX_MESSAGES > 24)
    }

    @Test
    fun bargeDetectorIgnoresEchoAndShortBlipsAndFiresOnce() {
        // Threshold 700, factor 2.2 => 1540 RMS needed.
        val start = 10_000L
        // Echo level (1100) never triggers even for a long time.
        val echo = BargeDetector()
        var fired = false
        for (t in 0..200) fired = fired || echo.feed(1100.0, start + t * 20L, start)
        assertFalse(fired)
        assertFalse(echo.isTriggered)
        // Very loud speech inside the grace window is ignored.
        val grace = BargeDetector()
        fired = false
        for (t in 0..20) fired = fired || grace.feed(5000.0, start + t * 20L, start)
        assertFalse("grace window must ignore the first syllables", fired)
        // A short loud blip after the grace window does not trigger.
        val blip = BargeDetector()
        fired = false
        for (t in 20..30) fired = fired || blip.feed(4000.0, start + t * 20L, start)
        assertFalse(fired)
        // Sustained loud speech triggers exactly once.
        val real = BargeDetector()
        var firstAt = -1L
        var count = 0
        for (t in 15..80) {
            val now = start + t * 20L
            if (real.feed(4000.0, now, start)) {
                count++
                if (firstAt < 0) firstAt = now
            }
        }
        assertEquals(1, count)
        // First loud frame after the grace window is at 300 ms; onset comes BARGE_ONSET_MS later.
        assertTrue("onset must come within one frame of grace end + onset", firstAt - (start + CallFlow.BARGE_GRACE_MS) <= CallFlow.BARGE_ONSET_MS + 40)
        assertTrue(real.isTriggered)
        // A quiet gap resets the sustained timer.
        val gap = BargeDetector()
        fired = false
        for (t in 20..25) fired = fired || gap.feed(3000.0, start + t * 20L, start)
        fired = fired || gap.feed(100.0, start + 26 * 20L, start)
        for (t in 27..33) fired = fired || gap.feed(3000.0, start + t * 20L, start)
        assertFalse(fired)
        // Dynamic floor: a loud room raises the needed level so room noise never triggers.
        val noisy = BargeDetector()
        fired = false
        for (t in 20..100) fired = fired || noisy.feed(2000.0, start + t * 20L, start, 1500.0)
        assertFalse(fired)
        // NaN / negative values are safe.
        val safe = BargeDetector()
        assertFalse(safe.feed(Double.NaN, start + 5000, start))
        assertFalse(safe.feed(-5.0, start + 5020, start))
        safe.reset()
        assertFalse(safe.isTriggered)
    }

    @Test
    fun legacyBargeRuleStillWorks() {
        assertFalse(VoiceVad.isBargeIn(1200.0, 1000))
        assertFalse(VoiceVad.isBargeIn(2000.0, 300))
        assertTrue(VoiceVad.isBargeIn(2000.0, 800))
    }

    @Test
    fun callAndOrchestratorAreWiredWithoutBreakingOldFeatures() {
        val root = listOf(File("."), File(".."), File("../..")).first { File(it, "app/src/main").exists() }
        val main = File(root, "app/src/main/java/com/yasin/assistant")
        val gradle = File(root, "app/build.gradle").readText()
        val vc = Regex("versionCode\\s+(\\d+)").find(gradle)!!.groupValues[1].toInt()
        val vn = Regex("versionName\\s+'([^']+)'").find(gradle)!!.groupValues[1]
        assertTrue(vc >= 53)
        assertTrue(vn == "1.24.0" || vn == "1.25.0" || vn == "1.26.0" || vn == "1.27.0")

        for (f in listOf(
            "util/CallFlow.kt", "ui/CallVisual.kt", "orchestrator/AgentCore.kt",
            "data/AgentActivityStore.kt", "util/VoiceAudioSession.kt", "data/Prefs.kt"
        )) assertTrue("missing $f", File(main, f).exists())

        val vm = File(main, "AppViewModel.kt").readText()
        for (s in listOf(
            "fun onBargeInOnset()", "fun connectLive()", "fun acceptIncomingCall()", "fun declineIncomingCall()",
            "fun toggleSpeaker()", "fun setCallMuted(", "CallFlow.afterAccept", "CallFlow.DIAL_MS",
            "liveHistoryJson()", "CallFlow.trimContext", "LIVE_MODEL_TIMEOUT_MS", "liveTimeout",
            "isCancelled = { currentSpeech !== item }", "fun runPlan(", "runPlan(plan, notifyTelegram)",
            "AgentPlanner.plan(t)", "AgentPlanner.plan(text)", "agentForRole", "stepInstruction",
            "AgentVerifier.verify", "activityStart(", "activityFinish(", "AgentActivityLog",
            "AgentActivityStore.save", "com.yasin.assistant.util.CallStage.RINGING",
            "com.yasin.assistant.util.CallStage.DIALING", "showFinal", "speakFinal = false",
            "selected: List<Agent>, incoming: Boolean = false"
        )) assertTrue("AppViewModel missing $s", vm.contains(s))
        // The old selectable live flow and helpers stay.
        assertTrue(vm.contains("VoiceProviderManager.speak("))
        assertTrue(vm.contains("VoiceRecorder.Result") || vm.contains("onLiveRecording(result"))
        // Approval card path is unchanged: every tool still goes through askConfirm.
        assertTrue(vm.contains("private suspend fun askConfirm("))
        assertTrue(vm.contains("ApprovalBinding.newGrant("))
        assertTrue(vm.contains("runTool("))
        // live call no longer retries twice with a 600 ms sleep: the live branch returns early.
        assertTrue(vm.contains("1.24.0 live fast path"))
        // Voice priority unchanged: emergency phone voice only when the switch is on.
        assertTrue(vm.contains("prefs.localTtsBackup"))
        assertTrue(vm.contains("phoneEmergencyOn = false"))

        val screen = File(main, "ui/LiveCallScreen.kt").readText()
        for (s in listOf(
            "CallStage.RINGING", "CallStage.DIALING", "CallVisual(",
            "vm.acceptIncomingCall()", "vm.declineIncomingCall()", "vm.toggleSpeaker()", "vm.setCallMuted(",
            "End call", "onSpeechStart", "vm.onBargeInOnset()", "speakerLevel", "CallFlow.formatTimer",
            "StateChip(", "Incoming call", "Outgoing call"
        )) assertTrue("LiveCallScreen missing $s", screen.contains(s))
        assertFalse("old decorative orb must not be on the call screen", screen.contains("AetherOrb("))
        assertFalse("fake waveform must not be on the call screen", screen.contains("LiveWaveform("))
        assertFalse(screen.contains("workingPill"))

        val visual = File(main, "ui/CallVisual.kt").readText()
        for (s in listOf("fun CallVisual(", "listening: Boolean", "thinking: Boolean", "speaking: Boolean", "level: Float", "Canvas(")) {
            assertTrue("CallVisual missing $s", visual.contains(s))
        }
        val visualCode = visual.lines().filterNot {
            val t = it.trimStart()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }.joinToString("\n")
        assertFalse(visualCode.contains("orbiting") || visualCode.contains("bouncing"))

        val rec = File(main, "util/VoiceRecorder.kt").readText()
        assertTrue(rec.contains("onSpeechStart"))
        assertTrue(rec.contains("BargeDetector()"))
        assertTrue(rec.contains("barge.feed(rms, now, started, state.threshold)"))

        val vp = File(main, "net/VoicePlayer.kt").readText()
        for (s in listOf("liveLevel", "activeWake", "STOPPED", "Visualizer", "pcmChunkLevel", "WRITE_TIMEOUT", "SILENT_AUDIO")) {
            assertTrue("VoicePlayer missing $s", vp.contains(s))
        }
        val vas = File(main, "util/VoiceAudioSession.kt").readText()
        assertTrue(vas.contains("fun setSpeaker(") && vas.contains("fun setMicMute("))
        val vpm = File(main, "voice/VoiceProviderManager.kt").readText()
        assertTrue(vpm.contains("isCancelled: () -> Boolean") && vpm.contains("cancelled before play"))
        assertTrue(vpm.contains("fun enginePlan(") && vpm.contains("if (phoneEmergencyOn) out.add(LOCAL)"))

        val agents = File(main, "ui/AgentsScreen.kt").readText()
        assertTrue(agents.contains("AgentActivityCard(") && agents.contains("Agent activity"))
        assertTrue(agents.contains("Recent"))
        // Main navigation and old screens stay.
        val act = File(main, "MainActivity.kt").readText()
        assertTrue(act.contains("LiveCallScreen(vm)") && act.contains("AgentsScreen(vm"))
        // Edge glow elsewhere untouched and still without the 1.20.5 extras.
        val edge = File(main, "service/EdgeGlowService.kt").readText()
        assertFalse(edge.contains("orbiting") || edge.contains("bouncing") || edge.contains("workingPill"))
        // No hardcoded API keys anywhere.
        val patterns = listOf(Regex("AIza[0-9A-Za-z_\\-]{20,}"), Regex("sk-[A-Za-z0-9]{20,}"), Regex("gsk_[A-Za-z0-9]{20,}"), Regex("sk-or-v1-[A-Za-z0-9]{20,}"))
        for (f in main.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            val t = f.readText()
            for (p in patterns) assertFalse("hardcoded key in ${f.name}", p.containsMatchIn(t))
        }
    }
}
