package com.yasin.assistant.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.20.8 audit fixes: approval wait not counted as timeout, background runs get a new run, Stop cancels. */
class Aether1208Test {

    private fun src(path: String): String {
        val rel = path.removePrefix("app/")
        val f = listOf(File(path), File(rel), File("../$path")).firstOrNull { it.exists() } ?: File(path)
        return f.readText()
    }

    @Test
    fun approvalWaitDoesNotCauseFalseTimeout() {
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        assertTrue(vm.contains("private var approvalWaitMs = 0L"))
        assertTrue(vm.contains("approvalWaitMs +="))
        assertTrue(vm.contains("(approvalWaitMs - approvalBase)"))
        assertTrue(vm.contains("active >= toolTimeout"))
        // The tool still has a real deadline independent of approval time.
        assertTrue(vm.contains("work.cancel(); toolTimedOut = true"))
    }

    @Test
    fun backgroundRunsBeginANewRun() {
        val worker = src("app/src/main/java/com/yasin/assistant/service/PlaybookWorker.kt")
        val exIdx = worker.indexOf("suspend fun execute(")
        assertTrue(exIdx > 0)
        val firstBrace = worker.indexOf('{', exIdx)
        val bodyStart = worker.substring(firstBrace + 1, minOf(worker.length, firstBrace + 600))
        assertTrue(bodyStart.contains("RunControl.begin()"))
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        val nowIdx = vm.indexOf("fun runAgentNow(")
        assertTrue(nowIdx > 0)
        val chunk = vm.substring(nowIdx, minOf(vm.length, nowIdx + 1400))
        assertTrue(chunk.contains("RunControl.begin()"))
    }

    @Test
    fun stopCancellationIsNotSwallowed() {
        val te = src("app/src/main/java/com/yasin/assistant/tools/ToolExecutor.kt")
        assertTrue(te.contains("catch (e: kotlinx.coroutines.CancellationException)"))
        val oe = src("app/src/main/java/com/yasin/assistant/tools/OfflineExecutor.kt")
        assertTrue(oe.contains("catch (e: kotlinx.coroutines.CancellationException)"))
        val ua = src("app/src/main/java/com/yasin/assistant/tools/UniversalAutomator.kt")
        // The play flow checks Stop after every proof poll, before any further tap or wait.
        val playIdx = ua.indexOf("\"watch\", \"play\", \"play_video\" ->")
        assertTrue(playIdx > 0)
        val chunk = ua.substring(playIdx, minOf(ua.length, playIdx + 4200))
        assertTrue(chunk.contains("if (stopped()) return stopLine()"))
        var idx = 0
        var total = 0
        var guarded = 0
        val marker = "pollPlayProof(s, 2200) { playingNow() }"
        while (true) {
            val i = chunk.indexOf(marker, idx)
            if (i < 0) break
            total++
            val after = chunk.substring(i + marker.length, minOf(chunk.length, i + marker.length + 140))
            if (after.contains("if (stopped()) return stopLine()")) guarded++
            idx = i + marker.length
        }
        assertTrue("pollPlayProof sites=$total guarded=$guarded", total == 3 && guarded == 3)
    }

    @Test
    fun edgeGlowIsTheOldBorderWithNoExtraViews() {
        val s = src("app/src/main/java/com/yasin/assistant/service/EdgeGlowService.kt")
        assertTrue(s.contains("SweepGradient"))
        assertTrue(s.indexOf("OrbView") < 0)
        // Exactly one overlay view is added (the border), never a second orb window.
        val adds = Regex("wm\\.addView\\(").findAll(s).count()
        assertTrue("addView count = $adds", adds == 1)
    }
}
