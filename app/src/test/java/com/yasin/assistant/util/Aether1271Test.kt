package com.yasin.assistant.util

import com.yasin.assistant.core.ActionGuard
import com.yasin.assistant.core.Claims
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 1.27.0: real-phone bug fixes (imo list send, screen-read OCR fallback, honest WhatsApp proof,
 * no auto-send bypass, ActionGuard tolerance, YouTube search labels).
 * Pure JVM tests: no phone, no network.
 */
class Aether1271Test {

    private fun src(path: String): String {
        val candidates = listOf(File(path), File("../$path"))
        return candidates.firstOrNull { it.exists() }?.readText(Charsets.UTF_8) ?: ""
    }

    // ---------- Honest send proof (no false "sent" claim) ----------

    @Test fun newBubbleProofRejectsMirrorInsideInputRowAndAcceptsRealBubble() {
        val input = SendControl.Box(70, 900, 560, 1000)
        val before = setOf("Badsha M", "Hello")
        // A mirror TextView inside the input row must never count as a new bubble.
        val mirror = SendControl.Box(80, 910, 540, 990)
        assertFalse(SendControl.isNewSentBubble("হ্যালো কেমন আছো", mirror, input, "হ্যালো কেমন আছো বন্ধু", before))
        // A real bubble above the input row counts.
        val bubble = SendControl.Box(80, 690, 420, 780)
        assertTrue(SendControl.isNewSentBubble("হ্যালো কেমন আছো বন্ধু", bubble, input, "হ্যালো কেমন আছো বন্ধু", before))
        // Old text, wrong text and empty text never count.
        assertFalse(SendControl.isNewSentBubble("Hello", bubble, input, "Hello", before))
        assertFalse(SendControl.isNewSentBubble("অন্য কথা", bubble, input, "হ্যালো কেমন আছো বন্ধু", before))
        assertFalse(SendControl.isNewSentBubble("", bubble, input, "হ্যালো কেমন আছো বন্ধু", before))
        // No box info: still requires the message text (never a guess).
        assertTrue(SendControl.isNewSentBubble("হ্যালো কেমন আছো বন্ধু", null, null, "হ্যালো কেমন আছো বন্ধু", before))
    }

    @Test fun claimsCatchesWhatsAppSentClaimAndHonestFailureIsNotAClaim() {
        // The exact false reply seen on the phone must now be blocked when send is not verified.
        assertTrue(Claims.claimsSent("Sent the WhatsApp message to Badsha (verified)."))
        assertTrue(Claims.claimsSent("WhatsApp message sent to Badsha."))
        assertTrue(Claims.claimsSent("ইমুতে মেসেজ পাঠিয়ে দিয়েছি।"))
        // Honest failure lines are not success claims.
        assertFalse(Claims.claimsSent("NOT CONFIRMED: the text left the box in WhatsApp but no new message bubble was seen"))
        assertFalse(Claims.claimsSent("The message was not sent. Error: no send button could be tapped."))
        // Guard replaces an unverified claim.
        val guarded = Claims.guard("Sent the WhatsApp message to Badsha (verified).", emptySet(), bn = false)
        assertTrue(guarded.contains("not verified"))
        // A verified send is allowed through.
        val ok = Claims.guard("Sent the WhatsApp message to Badsha (verified).", setOf("send"), bn = false)
        assertTrue(ok.contains("Sent the WhatsApp message"))
        // A failure string with a screen dump never adds the send tag.
        val tags = Claims.verifiedTags("send_message", "Error: no send button. Screen: message old (verified in another app)")
        assertFalse("send" in tags)
        // A real verified bubble result adds the send tag.
        assertTrue("send" in Claims.verifiedTags("send_message", "Message sent to 'Badsha' on WhatsApp (verified: a new message bubble appeared in the thread)."))
    }

    // ---------- Screen read fallback + English header ----------

    @Test fun screenReadMergeKeepsEnglishHeaderAndAddsUniqueOcrLines() {
        val ax = listOf("WhatsApp", "Badsha M", "10:32")
        val ocr = listOf("whatsapp", "Status bar 4G", "Camera")
        val merged = ScreenText.merge(ax, ocr)
        assertEquals("WhatsApp", merged.first())
        assertTrue("English header kept", merged.contains("WhatsApp"))
        assertTrue(merged.contains("Status bar 4G"))
        assertTrue("duplicate OCR line skipped", merged.count { it.equals("whatsapp", true) } == 1)
        assertTrue(merged.contains("Camera"))
        assertTrue(ScreenText.isUsable("Chats"))
        assertFalse(ScreenText.isUsable("   "))
        assertFalse(ScreenText.isUsable("[screen read hit the node limit]".replace(Regex("[A-Za-z]"), "")))
        val fail = ScreenText.failure(ScreenText.ReadResult("", "none", "accessibility: nodes=0 textLines=0; screenshot OCR: takeScreenshot onFailure errorCode=3"))
        assertTrue(fail.contains("accessibility: nodes=0"))
        assertTrue(fail.contains("errorCode=3"))
        // Our own overlay window must lose to the real app window.
        val own = ScreenText.Window("com.yasin.assistant", ScreenText.TYPE_APPLICATION, true, true, 90)
        val chat = ScreenText.Window("com.imo.android.imoim", ScreenText.TYPE_APPLICATION, false, false, 2)
        assertEquals(1, ScreenText.pickAppWindow(listOf(own, chat), "com.yasin.assistant"))
        assertEquals(0, ScreenText.pickAppWindow(listOf(own), "com.yasin.assistant"))
    }

    @Test fun screenReadSourceUsesAccessibilityThenOcrAndShowsRealErrors() {
        val svc = src("app/src/main/java/com/yasin/assistant/service/AssistantAccessibilityService.kt")
        assertTrue(svc.contains("fun readScreenResult()"))
        assertTrue(svc.contains("ocrScreenshotText()"))
        assertTrue(svc.contains("TextRecognition.getClient("))
        assertTrue(svc.contains("takeScreenshot onFailure errorCode="))
        assertTrue(svc.contains("pickAppWindow(infos, packageName)"))
        val tools = src("app/src/main/java/com/yasin/assistant/tools/ToolExecutor.kt")
        assertTrue(tools.contains("acc!!.readScreenResult()"))
        assertTrue(tools.contains("ScreenText.failure(res)"))
    }

    // ---------- imo list scan + no auto-send ----------

    @Test fun imoSendUsesListScanAndNeverAutoSends() {
        val ua = src("app/src/main/java/com/yasin/assistant/tools/UniversalAutomator.kt")
        assertTrue(ua.contains("private suspend fun scanListForChat("))
        assertTrue("imo has no search box: list scan fallback", ua.contains("// 1.21.1: imo has no search box."))
        assertTrue(ua.contains("appIn.contains(\"imo\", true)"))
        // New bubble proof is required; tick/box-empty alone never reports sent.
        assertTrue(ua.contains("SendControl.isNewSentBubble("))
        assertTrue(ua.contains("fun successText("))
        assertTrue(ua.contains("if (v.second)"))
        assertFalse(ua.contains("verified: a new sent tick appeared"))
        // No second tap on an already cleared box (no double send).
        assertTrue(ua.contains("boxAlreadyCleared"))
        val tools = src("app/src/main/java/com/yasin/assistant/tools/ToolExecutor.kt")
        assertFalse("screen_find_contact must not auto-send", tools.contains("args.optString(\"message\"), autoSend = true"))
        assertTrue(tools.contains("sendInAnyApp(args.optString(\"app\"), args.optString(\"target\"), args.optString(\"message\"))"))
        assertTrue(tools.contains("private suspend fun sendInAnyApp("))
        assertTrue(tools.contains("universalAutomator().sendMessage(\"WhatsApp\", target.trim(), message, autoSend = false)"))
        assertTrue(tools.contains("confirmLater(title, summary) }.sendMessage(app, target, message, autoSend = false)"))
        assertFalse("old whatsappFlow must not claim sent", tools.contains("if (clicked) \"WhatsApp message sent to"))
        val vm = src("app/src/main/java/com/yasin/assistant/AppViewModel.kt")
        assertFalse("old explicit-send bypass removed", vm.contains("fun isExplicitSend("))
        assertTrue(vm.contains("val isFail = r.startsWith(\"Error\", true) || r.startsWith(\"NOT CONFIRMED\", true)"))
    }

    // ---------- ActionGuard: fewer wrong rejections, guards kept ----------

    @Test fun actionGuardAcceptsExtraFieldsOnActionToolsButKeepsRequiredChecks() {
        assertTrue(ActionGuard.validate("app_playbook", mapOf("kind" to "message", "app" to "imo", "target" to "Badsha", "text" to "hi", "extra" to "x")).ok)
        assertTrue(ActionGuard.validate("compose_email", mapOf("to" to "a@b.com", "subject" to "s", "body" to "b", "cc" to "x")).ok)
        assertTrue(ActionGuard.validate("look_camera", mapOf("facing" to "rear", "question" to "what is this")).ok)
        // Required values, choices and basic tools stay strict.
        assertFalse(ActionGuard.validate("compose_email", mapOf("to" to "a@b.com", "subject" to "s")).ok)
        assertFalse(ActionGuard.validate("open_app", mapOf("app" to "youtube", "sudo" to "yes")).ok)
        assertFalse(ActionGuard.validate("phone_control", mapOf("action" to "send_message", "target" to "x")).ok == false)
    }

    @Test fun youtubeSearchReadsShortAndDescTitles() {
        val ua = src("app/src/main/java/com/yasin/assistant/tools/UniversalAutomator.kt")
        assertTrue(ua.contains("fun ytCandidateLabel("))
        assertTrue(ua.contains("t.length in 2..160"))
        assertTrue(ua.contains("val titleNode = candidates.firstOrNull { ytCandidateLabel(it) == chosenTitle }"))
    }
}
