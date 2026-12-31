package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.20.5: phone_task grammar, app playbooks, scheduled-task rules and manifest permissions. */
class Aether1205Test {

    // ---- PhoneTask grammar ----

    @Test
    fun phoneTaskParsesAllActions() {
        val steps = PhoneTask.parse(
            "open:YouTube; wait:800; tap:Search; search:sad song; tap_xy:100,200; long_press:50,60; " +
                "field:Title=My title; click:no" .replace("click:no", "read") + "\nback; swipe_left; enter"
        )
        assertEquals(
            listOf("open", "wait", "tap", "search", "tap_xy", "long_press", "field", "read", "back", "swipe_left", "enter"),
            steps.map { it.action }
        )
        assertEquals("YouTube", steps[0].arg)
        assertEquals("100", steps[4].arg)
        assertEquals("200", steps[4].value)
        assertEquals("Title", steps[6].arg)
        assertEquals("My title", steps[6].value)
    }

    @Test
    fun phoneTaskKeepsSemicolonInsideTypedText() {
        val steps = PhoneTask.parse("type:Hi; how are you; wait:100")
        assertEquals(2, steps.size)
        assertEquals("type", steps[0].action)
        assertEquals("Hi; how are you", steps[0].arg)
        assertEquals("wait", steps[1].action)
    }

    @Test
    fun phoneTaskRejectsUnknownActionAndOverLimit() {
        val (bad, err) = PhoneTask.parseSafe("open:YouTube; explode:now")
        assertNull(bad)
        assertNotNull(err)
        val many = (1..31).joinToString(";") { "wait:10" }
        val (over, err2) = PhoneTask.parseSafe(many)
        assertNull(over)
        assertTrue(err2!!.contains("30"))
    }

    @Test
    fun phoneTaskBlocksSecretFieldsAndMarksSensitiveTaps() {
        assertTrue(PhoneTask.isSecretLabel("Password"))
        assertTrue(PhoneTask.isSecretLabel("Card number"))
        assertTrue(PhoneTask.isSecretLabel("পিন"))
        assertFalse(PhoneTask.isSecretLabel("Message"))
        assertTrue(PhoneTask.isSensitiveTap("Send"))
        assertTrue(PhoneTask.isSensitiveTap("Schedule"))
        assertFalse(PhoneTask.isSensitiveTap("Next"))
    }

    // ---- App playbooks ----

    @Test
    fun schedulePlaybookHasExactlyOneScheduleTapAndOneConfirmStep() {
        val pb = AppPlaybooks.build("youtube_schedule", title = "My video", description = "desc", whenText = "2026-12-28 18:00")
        assertEquals("", pb.error)
        val scheduleTaps = pb.steps.withIndex().filter { it.value.action == "tap" && it.value.arg.equals("Schedule", true) }
        assertEquals(1, scheduleTaps.size)
        assertEquals(scheduleTaps[0].index, pb.confirmIndex)
        assertEquals("Schedule", AppPlaybooks.confirmStep(pb)?.arg)
        // No other publishing/send step before the confirmed one (opening the upload picker is fine).
        val finalWords = setOf("schedule", "post", "send", "publish", "comment", "reply", "upload")
        for ((i, s) in pb.steps.withIndex()) {
            if (i == pb.confirmIndex) continue
            if (s.action == "tap") assertFalse("unexpected final action before confirm: ${s.arg}", s.arg.trim().lowercase() in finalWords)
        }
        assertTrue(pb.needsFilePick)
        assertTrue(pb.steps.any { it.action == "read" && it.raw == "read" })
    }

    @Test
    fun messagePlaybookDoesNotChangeSemicolonsOrText() {
        val pb = AppPlaybooks.build("message", app = "whatsapp", target = "Badsha", text = "Hi; there = ok")
        assertEquals("", pb.error)
        assertEquals("message", pb.mode)
        assertEquals("Hi; there = ok", pb.text)
        assertTrue(pb.steps.isEmpty())
    }

    @Test
    fun playbookRejectsFakeTargetAndMissingFields() {
        val fake = AppPlaybooks.build("message", app = "whatsapp", target = "to msg to pathate parco nh", text = "hi")
        assertTrue(fake.error.contains("complaint"))
        assertTrue(AppPlaybooks.build("youtube_schedule", title = "x").error.contains("when_text"))
        assertTrue(AppPlaybooks.build("youtube_comment", text = "").error.contains("comment"))
        assertTrue(AppPlaybooks.build("dance", target = "x").error.contains("unknown"))
    }

    @Test
    fun commentAndReplyUseVerifiedYoutubeModes() {
        val c = AppPlaybooks.build("youtube_comment", query = "sad song", text = "nice")
        assertEquals("youtube_comment", c.mode)
        assertEquals("sad song", c.query)
        val r = AppPlaybooks.build("youtube_reply", target = "sad song", text = "thanks")
        assertEquals("youtube_reply", r.mode)
        assertEquals("sad song", r.query)
        val call = AppPlaybooks.build("call", target = "+8801700000000")
        assertEquals("call", call.mode)
    }

    // ---- Scheduled task rules ----

    @Test
    fun claimDoesNotMarkDoneAndDoneIsSetOnlyAfterResult() {
        val now = 1_000_000L
        val t = ScheduledTask(id = "a1", kind = "message", payload = "{}", at = PlaybookRules.dueAt(now, 5))
        assertEquals(now + 300_000L, t.at)
        assertTrue(PlaybookRules.canClaim(t, now))
        val running = PlaybookRules.claimed(t, now)
        assertEquals("running", running.status)
        assertEquals(1, running.attempts)
        // While it is running, a second path (alarm + worker) cannot claim it.
        assertFalse(PlaybookRules.canClaim(running, now + 5_000L))
        // After a process kill, the stale task can be claimed again.
        assertTrue(PlaybookRules.canClaim(running, now + PlaybookRules.STALE_RUNNING_MS + 1))
        val done = PlaybookRules.finished(running, ok = true, result = "Sent and verified")
        assertEquals("done", done.status)
        assertFalse(PlaybookRules.canClaim(done, now + 100_000_000L))
        val failed = PlaybookRules.finished(running, ok = false, result = "Error: not found")
        assertFalse(PlaybookRules.canClaim(failed, now))
    }

    @Test
    fun cancelledTaskNeverRunsAndAttemptsAreCapped() {
        val now = 1_000_000L
        val t = ScheduledTask(id = "a2", kind = "plan", payload = "{}", at = now, status = "scheduled")
        val c = PlaybookRules.cancelled(t)
        assertEquals("cancelled", c.status)
        assertFalse(PlaybookRules.canClaim(c, now))
        val maxed = t.copy(status = "running", attempts = PlaybookRules.MAX_ATTEMPTS, claimedAt = 0L)
        assertFalse(PlaybookRules.canClaim(maxed, now + PlaybookRules.STALE_RUNNING_MS + 1))
    }

    @Test
    fun resultNoticeNeverClaimsFalseSuccess() {
        assertTrue(PlaybookRules.looksLikeSuccess("Sent and verified in WhatsApp"))
        assertFalse(PlaybookRules.looksLikeSuccess("Error: contact not found"))
        assertFalse(PlaybookRules.looksLikeSuccess("NOT CONFIRMED: bubble not seen"))
        assertFalse(PlaybookRules.looksLikeSuccess("The user cancelled this action"))
        assertTrue(PlaybookRules.resultNotice(true, "ok").contains("কাজ শেষ"))
        assertTrue(PlaybookRules.resultNotice(false, "Error: x").contains("কাজ আটকেছে"))
    }

    @Test
    fun taskJsonRoundTripKeepsState() {
        val t = ScheduledTask(id = "x9", kind = "call", payload = "{\"target\":\"A\"}", at = 123L, status = "running", attempts = 2, claimedAt = 99L)
        val back = ScheduledTask.fromJson(t.toJson())
        assertEquals(t.copy(result = back.result), back)
        assertEquals("running", back.status)
        assertEquals(2, back.attempts)
    }

    // ---- Manifest permissions (real gap in 1.20.1) ----

    @Test
    fun manifestHasAll1205Permissions() {
        val f = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).firstOrNull { it.exists() }
        assertNotNull("AndroidManifest.xml not found from test working dir", f)
        val text = f!!.readText()
        val needed = listOf(
            "android.permission.FLASHLIGHT",
            "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.ACCESS_WIFI_STATE",
            "android.permission.CHANGE_WIFI_STATE",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.ACCESS_NOTIFICATION_POLICY",
            "android.permission.PACKAGE_USAGE_STATS",
            "android.permission.WRITE_CONTACTS",
            "android.permission.READ_SMS",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VIDEO",
            "android.permission.READ_MEDIA_AUDIO",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            ".service.PlaybookAlarmReceiver"
        )
        for (p in needed) assertTrue("missing in manifest: $p", text.contains(p))
    }
}
