package com.yasin.assistant.orchestrator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.24.0: central planner, four core agents, honest verification and the activity log. */
class Jarvis1240Test {

    // ---------- planner: one role ----------

    @Test
    fun writingAndContentGoToEditor() {
        for (t in listOf(
            "Write a Facebook post about my new shop",
            "make a video script for YouTube",
            "আমার দোকানের জন্য একটা পোস্ট লেখ",
            "ইনস্টাগ্রামের জন্য ক্যাপশন লিখে দাও",
            "বসকে একটা ইমেইল ড্রাফট কর"
        )) {
            val p = AgentPlanner.plan(t)
            assertEquals("EDITOR for: $t", CoreAgent.EDITOR, p.primary)
            assertEquals(1, p.steps.size)
        }
    }

    @Test
    fun plansTasksAndClientsGoToManager() {
        for (t in listOf(
            "Plan my week and set a reminder for Friday",
            "কালকের মিটিং এর রিমাইন্ডার সেট কর",
            "নতুন ক্লায়েন্টের জন্য প্রজেক্ট প্ল্যান বানাও",
            "make a task list for the project"
        )) {
            val p = AgentPlanner.plan(t)
            assertEquals("MANAGER for: $t", CoreAgent.MANAGER, p.primary)
        }
    }

    @Test
    fun accountsDocumentsAndInfoGoToMunshi() {
        for (t in listOf(
            "এই মাসের হিসাব দেখাও",
            "Make an invoice for 5000 taka",
            "summarize this pdf document",
            "please research the best phone under 20000 and give a summary",
            "খাতায় আজকের খরচ যোগ কর"
        )) {
            val p = AgentPlanner.plan(t)
            assertEquals("MUNSHI for: $t", CoreAgent.MUNSHI, p.primary)
        }
    }

    @Test
    fun generalTalkAndPhoneActionsStayWithJarvis() {
        for (t in listOf(
            "কেমন আছো",
            "open YouTube and play a song",
            "call Rahim now",
            "আজ তুমি কী করেছ",
            ""
        )) {
            val p = AgentPlanner.plan(t)
            assertEquals("JARVIS for: $t", CoreAgent.JARVIS, p.primary)
            assertEquals(1, p.steps.size)
            assertFalse(p.multi)
        }
    }

    @Test
    fun primaryRoleIsChosenByStrongestMatchNotFirstWord() {
        // "ক্লায়েন্ট" is a MANAGER word but the request is clearly a writing job (ইমেইল + লেখ).
        val p = AgentPlanner.plan("ক্লায়েন্টকে একটা ইমেইল লেখ")
        assertEquals(CoreAgent.EDITOR, p.primary)
        assertFalse(p.multi)
    }

    // ---------- planner: multi-step ----------

    @Test
    fun multiStepPlanFollowsTheRequestOrder() {
        val p = AgentPlanner.plan("একটা পোস্ট লিখে হিসাবের খাতায় যোগ কর")
        assertTrue(p.multi)
        assertEquals(listOf(CoreAgent.EDITOR, CoreAgent.MUNSHI), p.steps.map { it.agent })
        assertTrue(p.sequence.contains("EDITOR → MUNSHI"))
        for (s in p.steps) assertTrue(s.task.isNotBlank())

        val q = AgentPlanner.plan("Write a caption for the product then add the bill to the ledger")
        assertTrue(q.multi)
        assertEquals(listOf(CoreAgent.EDITOR, CoreAgent.MUNSHI), q.steps.map { it.agent })

        val r = AgentPlanner.plan("Plan the project then write the announcement email")
        assertTrue(r.multi)
        assertEquals(listOf(CoreAgent.MANAGER, CoreAgent.EDITOR), r.steps.map { it.agent })
    }

    @Test
    fun multiStepPlanIsBoundedAndDeduped() {
        val p = AgentPlanner.plan("plan the project then write a post then check the invoice then do more")
        assertTrue(p.steps.size <= AgentPlanner.MAX_STEPS)
        assertEquals(p.steps.size, p.steps.map { it.agent }.distinct().size)
        // No connector and only weak mentions -> one step, not a fake plan.
        val single = AgentPlanner.plan("ক্লায়েন্টকে একটা ধন্যবাদ জানাও")
        assertEquals(1, single.steps.size)
        // A question with role words still makes a short sane plan (never empty).
        for (t in listOf("plan?", "invoice?", "write?", "   ", "12345")) {
            val x = AgentPlanner.plan(t)
            assertTrue("empty plan for $t", x.steps.isNotEmpty())
        }
    }

    @Test
    fun coreAgentsUseTheExistingBuiltinIds() {
        assertEquals("jarvis", CoreAgent.JARVIS.id)
        assertEquals("editor", CoreAgent.EDITOR.id)
        assertEquals("manager", CoreAgent.MANAGER.id)
        assertEquals("munshi", CoreAgent.MUNSHI.id)
        assertEquals(4, CoreAgent.values().size)
        assertEquals(CoreAgent.MUNSHI, CoreAgent.byId("munshi"))
        assertEquals(CoreAgent.EDITOR, CoreAgent.byName("Editor"))
        assertEquals(CoreAgent.JARVIS, CoreAgent.byName("জার্ভিস"))
        assertEquals(null, CoreAgent.byId("social"))
        assertTrue(CoreAgent.values().all { it.instruction.length > 40 && it.roleLine.isNotBlank() })
    }

    // ---------- verifier ----------

    @Test
    fun claimDetectionUnderstandsBanglaAndEnglish() {
        assertTrue(AgentVerifier.claimsCompleted("I sent the message to Rahim."))
        assertTrue(AgentVerifier.claimsCompleted("আমি মেসেজ পাঠিয়ে দিয়েছি।"))
        assertTrue(AgentVerifier.claimsCompleted("পোস্ট করেছি, দেখো।"))
        assertTrue(AgentVerifier.claimsCompleted("Invoice created and emailed."))
        // Not claims: negative, future, ability, question, plain reply.
        assertFalse(AgentVerifier.claimsCompleted("আমি পাঠাইনি।"))
        assertFalse(AgentVerifier.claimsCompleted("আমি মেসেজ পাঠিয়ে দেব।"))
        assertFalse(AgentVerifier.claimsCompleted("আমি এখনো পাঠাই নি।"))
        assertFalse(AgentVerifier.claimsCompleted("I can send it if you want."))
        assertFalse(AgentVerifier.claimsCompleted("I will post it tomorrow."))
        assertFalse(AgentVerifier.claimsCompleted("The message was not sent."))
        assertFalse(AgentVerifier.claimsCompleted("পাঠিয়েছি?"))
        assertFalse(AgentVerifier.claimsCompleted("Did I send it?"))
        assertFalse(AgentVerifier.claimsCompleted("উত্তর হলো ৫।"))
        assertFalse(AgentVerifier.claimsCompleted(""))
        // "জানাতে" contains না inside the word: it must not count as negation of a real claim.
        assertTrue(AgentVerifier.claimsCompleted("আমি মেসেজ পাঠিয়ে দিয়েছি, তোমাকে জানাতে চাই।"))
    }

    @Test
    fun verificationIsHonest() {
        // Plain answer, no action claimed.
        val plain = AgentVerifier.verify("উত্তর হলো ৫।", toolRan = false, toolFailed = false, verifiedTools = emptySet())
        assertEquals(AgentVerifier.Status.DONE, plain.status)
        assertFalse(plain.verified)
        // Claims an action with no tool at all -> UNVERIFIED (not DONE).
        val claimOnly = AgentVerifier.verify("I sent the message.", false, false, emptySet())
        assertEquals(AgentVerifier.Status.UNVERIFIED, claimOnly.status)
        assertFalse(claimOnly.verified)
        assertTrue(claimOnly.note.contains("no verified tool"))
        // Claims an action and a verified tool ran -> DONE + verified.
        val ok = AgentVerifier.verify("Message sent to Rahim (verified).", true, false, setOf("universal_message"))
        assertEquals(AgentVerifier.Status.DONE, ok.status)
        assertTrue(ok.verified)
        // Claims success after a tool failed -> FAILED.
        val bad = AgentVerifier.verify("আমি মেসেজ পাঠিয়ে দিয়েছি।", true, true, setOf("universal_message"))
        assertEquals(AgentVerifier.Status.FAILED, bad.status)
        assertFalse(bad.verified)
        // A tool ran but nothing was verified (empty verified set) -> a claim is still UNVERIFIED.
        val ranOnly = AgentVerifier.verify("I posted it.", true, false, emptySet())
        assertEquals(AgentVerifier.Status.UNVERIFIED, ranOnly.status)
        // Empty reply / stopped.
        assertEquals(AgentVerifier.Status.FAILED, AgentVerifier.verify(null, false, false, emptySet()).status)
        assertEquals(AgentVerifier.Status.FAILED, AgentVerifier.verify("  ", true, false, setOf("x")).status)
        assertEquals(AgentVerifier.Status.STOPPED, AgentVerifier.verify("done", true, false, setOf("x"), stopped = true).status)
        // Bangla notes exist for the UI.
        assertTrue(bad.noteBn.isNotBlank() && claimOnly.noteBn.isNotBlank())
    }

    // ---------- activity log ----------

    @Test
    fun activityLogTracksRunningDoneAndFailed() {
        var now = 1000L
        val log = AgentActivityLog(capacity = 4, clock = { now })
        val a = log.start("jarvis", "JARVIS", "plan my day")
        now = 1100
        val b = log.start("editor", "EDITOR", "write a post")
        assertEquals(2, log.running().size)
        assertTrue(log.finish(a, ActivityStatus.DONE, "verified", verified = true))
        now = 1200
        assertTrue(log.finish(b, ActivityStatus.UNVERIFIED, "no proof"))
        assertTrue(log.running().isEmpty())
        val items = log.items()
        assertEquals(listOf("editor", "jarvis"), items.map { it.agentId })
        assertEquals(ActivityStatus.DONE, items[1].status)
        assertTrue(items[1].verified)
        assertEquals(ActivityStatus.UNVERIFIED, items[0].status)
        assertFalse(items[0].verified)
        assertEquals("editor", log.latestFor("editor")?.agentId)
        // Unknown id is ignored.
        assertFalse(log.finish(9999, ActivityStatus.FAILED))
        // Capacity hides the oldest item; ids stay unique.
        val c = log.start("manager", "MANAGER", "task")
        now = 1300
        val d = log.start("munshi", "MUNSHI", "hisab")
        now = 1400
        val e = log.start("editor", "EDITOR", "caption")
        assertTrue(log.items().size <= 4)
        assertTrue(log.items().map { it.id }.toSet().size == log.items().size)
        assertTrue(log.items().first().id == e)
        assertTrue(log.items().none { it.id == a })
        assertEquals(ActivityStatus.RUNNING, ActivityStatus.parse("Running"))
        assertEquals(ActivityStatus.DONE, ActivityStatus.parse("bogus"))
        assertTrue(log.finish(c, ActivityStatus.FAILED, "boom") || log.items().none { it.id == c })
        assertTrue(log.finish(d, ActivityStatus.STOPPED, "stopped"))
    }

    @Test
    fun activityLogRestoreMarksDeadRunsStopped() {
        val log = AgentActivityLog()
        log.restore(listOf(
            AgentActivityItem(1, "jarvis", "JARVIS", "a", ActivityStatus.DONE, at = 10, updatedAt = 10, verified = true),
            AgentActivityItem(2, "editor", "EDITOR", "b", ActivityStatus.RUNNING, at = 20, updatedAt = 20)
        ))
        val items = log.items()
        assertEquals(2, items.size)
        assertEquals(ActivityStatus.STOPPED, items.first { it.id == 2L }.status)
        assertTrue(items.first { it.id == 2L }.detail.contains("Interrupted"))
        assertEquals(ActivityStatus.DONE, items.first { it.id == 1L }.status)
        assertTrue(log.running().isEmpty())
        // New ids continue after restored ones (no collision).
        val id = log.start("munshi", "MUNSHI", "c")
        assertTrue(id > 2L)
    }

    @Test
    fun plannerIsDeterministic() {
        val a = AgentPlanner.plan("Plan the week then write a post about it")
        val b = AgentPlanner.plan("Plan the week then write a post about it")
        assertEquals(a.sequence, b.sequence)
        assertEquals(a.steps.map { it.agent }, b.steps.map { it.agent })
        // Long request is cut in the step task, never empty.
        val long = AgentPlanner.plan("write " + "x".repeat(3000))
        assertTrue(long.steps[0].task.length <= 420)
    }
}
