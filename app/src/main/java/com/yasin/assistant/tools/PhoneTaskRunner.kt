package com.yasin.assistant.tools

import android.content.Context
import android.graphics.Rect
import com.yasin.assistant.service.AssistantAccessibilityService
import com.yasin.assistant.util.PhoneTask
import com.yasin.assistant.util.TaskStep
import kotlinx.coroutines.delay

/**
 * 1.20.5: runs PhoneTask steps through the accessibility service, step by step.
 * Every step reports what really happened. A sensitive tap (Send, Schedule, Post, Pay, Call,
 * Delete ...) or the playbook's confirmIndex asks Yasin first; if he says no, it stops.
 * Password/PIN/OTP/card fields are refused, never typed.
 * Returns (ok, result). ok is false for any failed, refused or cancelled step.
 */
class PhoneTaskRunner(
    private val context: Context,
    private val ask: suspend (String, String) -> Boolean
) {
    private val automator = UniversalAutomator(context, ask)

    fun findField(svc: AssistantAccessibilityService, label: String) =
        svc.editables().firstOrNull { n ->
            val hay = ((n.text?.toString().orEmpty()) + " " + (n.contentDescription?.toString().orEmpty()) + " " + (n.hintText?.toString().orEmpty())).lowercase()
            hay.contains(label.lowercase())
        }

    suspend fun run(
        steps: List<TaskStep>,
        confirmIndex: Int = -1,
        stopAtFirstRead: Boolean = false,
        autoConfirmSensitive: Boolean = true
    ): Pair<Boolean, String> {
        val log = StringBuilder()
        for ((i, step) in steps.withIndex()) {
            // 1.20.6: Stop/Cancel is checked before every single step.
            if (com.yasin.assistant.util.RunControl.isStopped()) return false to com.yasin.assistant.util.RunControl.stoppedResult()
            val svc = AssistantAccessibilityService.instance
            if (svc == null) return false to "Error: the accessibility service is not connected, so phone_task cannot run."
            // Playbook plans set autoConfirmSensitive=false and mark ONE confirmIndex (the final
            // sensitive step). Free phone_task steps ask on every sensitive tap.
            val sensitive = i == confirmIndex || (autoConfirmSensitive && ((step.action == "tap" && PhoneTask.isSensitiveTap(step.arg)) || step.action == "long_press"))
            if (sensitive) {
                val ok = try {
                    ask("AETHER · ${step.raw.ifBlank { step.action }}", "Step ${i + 1}/${steps.size}: ${step.raw}")
                } catch (e: Exception) { false }
                if (!ok) return false to "The user cancelled this action at step ${i + 1} (${step.raw})."
            }
            when (step.action) {
                "open" -> {
                    val err = automator.openAppSync(step.arg)
                    if (err != null) return false to err
                    delay(650)
                    log.appendLine("Opened ${step.arg}.")
                }
                "wait" -> delay((step.arg.toLongOrNull() ?: 500L).coerceIn(0L, 15_000L))
                "tap" -> {
                    val r = automator.tapText(step.arg)
                    if (r.startsWith("Error", true)) return false to r
                    log.appendLine(r)
                }
                "field" -> {
                    if (PhoneTask.isSecretLabel(step.arg)) return false to "Refused: password, PIN, OTP and card fields are never typed."
                    val r = automator.typeIntoField(step.arg, step.value)
                    if (r.startsWith("Error", true) || r.startsWith("Refused", true)) return false to r
                    log.appendLine(r)
                }
                "type" -> {
                    val r = automator.typeText(step.arg)
                    if (r.startsWith("Error", true) || r.startsWith("Refused", true)) return false to r
                    log.appendLine(r)
                }
                "search" -> {
                    if (!automator.typeNow(step.arg)) return false to "Error: could not type the search words. Screen: ${brief(svc)}"
                    delay(200)
                    val submitted = automator.submitNow()
                    delay(900)
                    log.appendLine(if (submitted) "Searched '${step.arg}'." else "Typed '${step.arg}' but the search button was not found.")
                }
                "enter" -> {
                    val ok = automator.submitNow()
                    delay(300)
                    if (!ok) return false to "Error: Enter/Search could not be pressed. Screen: ${brief(svc)}"
                }
                "scroll" -> {
                    val up = step.arg.trim().equals("up", true)
                    val ok = svc.swipe(up)
                    delay(350)
                    if (!ok) return false to "Error: could not scroll."
                    log.appendLine("Scrolled ${if (up) "down" else "up"}.")
                }
                "swipe_left", "swipe_right" -> {
                    val ok = svc.swipeHorizontal(step.action == "swipe_left")
                    delay(350)
                    if (!ok) return false to "Error: could not swipe."
                    log.appendLine("Swiped ${if (step.action == "swipe_left") "left" else "right"}.")
                }
                "back", "home", "recents" -> {
                    val code = when (step.action) {
                        "back" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
                        "home" -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
                        else -> android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS
                    }
                    if (!svc.globalAction(code)) return false to "Error: could not press ${step.action}."
                    delay(300)
                    log.appendLine("Pressed ${step.action}.")
                }
                "tap_xy" -> {
                    if (!svc.tap(step.arg.toFloat(), step.value.toFloat())) return false to "Error: could not tap at ${step.arg},${step.value}."
                    delay(300)
                    log.appendLine("Tapped ${step.arg},${step.value}.")
                }
                "long_press" -> {
                    if (!svc.longPressAt(step.arg.toFloat(), step.value.toFloat())) return false to "Error: could not long press at ${step.arg},${step.value}."
                    delay(400)
                    log.appendLine("Long pressed ${step.arg},${step.value}.")
                }
                "read" -> {
                    delay(350)
                    val screen = svc.readScreen().replace("\n", " | ").take(600)
                    if (stopAtFirstRead) {
                        return false to "File picker step reached. Pick the video yourself in the YouTube file picker, then say continue. Screen: $screen"
                    }
                    log.appendLine("Screen: $screen")
                }
                else -> return false to "Error: unknown step '${step.action}'."
            }
            // Stop right away if a banking/payment app came to the front.
            val pkg = try { svc.currentPackage() } catch (e: Throwable) { "" }
            if (pkg.isNotEmpty() && ToolExecutor.isBlockedPackage(pkg)) return false to "Blocked: for safety, the assistant cannot use banking or payment apps."
        }
        val text = log.toString().trim().ifEmpty { "Done." }
        return true to text
    }

    private fun brief(svc: AssistantAccessibilityService): String =
        try { svc.readScreen().replace("\n", " | ").take(220) } catch (e: Throwable) { "(no screen text)" }

    @Suppress("unused")
    private fun center(n: android.view.accessibility.AccessibilityNodeInfo): Pair<Float, Float>? = try {
        val r = Rect(); n.getBoundsInScreen(r)
        if (r.width() > 0 && r.height() > 0) r.centerX().toFloat() to r.centerY().toFloat() else null
    } catch (e: Throwable) { null }
}
