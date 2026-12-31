package com.yasin.assistant.util

/**
 * 1.20.5: named app playbooks. Pure Kotlin (unit tested).
 *
 * message and call use the verified 1.20.1 flows in UniversalAutomator (header check, exact
 * typed text, SendControl send button, bubble/tick verification, honest NOT CONFIRMED).
 * youtube_comment and youtube_reply use the verified 1.20.1 YouTube comment/reply flow.
 * youtube_upload and youtube_schedule are step plans from PhoneTask. They stop at the real
 * video file picker: Yasin picks the file himself, AETHER never guesses a file.
 *
 * The plan is a list of structured steps, NOT a joined string, so a ';' inside Yasin's text
 * is never changed or used as a separator.
 * Confirmation happens at ONE step only: the last sensitive one (confirmIndex).
 */
data class Playbook(
    val kind: String = "",
    val mode: String = "",
    val app: String = "",
    val target: String = "",
    val text: String = "",
    val title: String = "",
    val description: String = "",
    val whenText: String = "",
    val query: String = "",
    val steps: List<TaskStep> = emptyList(),
    val confirmIndex: Int = -1,
    val needsFilePick: Boolean = false,
    val error: String = ""
)

object AppPlaybooks {
    val KINDS = listOf("message", "call", "youtube_upload", "youtube_schedule", "youtube_comment", "youtube_reply")

    private val CHAT_APPS = listOf("whatsapp", "imo", "instagram", "telegram", "messenger", "facebook", "sms")

    fun normalizeKind(kindIn: String): String = kindIn.trim().lowercase().replace(" ", "_").replace("-", "_")

    /** Build one playbook. Check [Playbook.error] before running it. */
    fun build(
        kind: String,
        app: String = "",
        target: String = "",
        text: String = "",
        title: String = "",
        description: String = "",
        whenText: String = "",
        query: String = ""
    ): Playbook {
        val k = normalizeKind(kind)
        val a = app.trim()
        val t = target.trim()
        val tx = text
        val ti = title.trim()
        val de = description
        val wt = whenText.trim()
        val q = query.trim()
        if (k !in KINDS) {
            return Playbook(kind = k, error = "unknown playbook kind '$kind'. Use: ${KINDS.joinToString(", ")}")
        }
        return when (k) {
            "message" -> {
                val chatApp = a.lowercase().ifBlank { "whatsapp" }
                if (a.isBlank()) return Playbook(k, error = "message playbook needs an app (whatsapp, imo, instagram, telegram, messenger, facebook, sms)")
                if (CHAT_APPS.none { chatApp == it || chatApp.contains(it) }) return Playbook(k, error = "app '$a' is not a supported chat app for message")
                if (t.isBlank()) return Playbook(k, error = "message playbook needs a target contact or chat name")
                if (tx.isBlank()) return Playbook(k, error = "message playbook needs the message text")
                if (IntentRouter.looksLikeFakeTarget(t)) return Playbook(k, error = "'$t' reads like a complaint or command, not a contact name")
                Playbook(kind = k, mode = "message", app = chatApp, target = t, text = tx)
            }
            "call" -> {
                val callApp = a.lowercase().ifBlank { "phone" }
                if (t.isBlank()) return Playbook(k, error = "call playbook needs a target contact or number")
                Playbook(kind = k, mode = "call", app = callApp, target = t)
            }
            "youtube_comment" -> {
                if (tx.isBlank()) return Playbook(k, error = "youtube_comment playbook needs the comment text")
                Playbook(kind = k, mode = "youtube_comment", app = "youtube", query = q.ifBlank { t }, text = tx)
            }
            "youtube_reply" -> {
                if (tx.isBlank()) return Playbook(k, error = "youtube_reply playbook needs the reply text")
                Playbook(kind = k, mode = "youtube_reply", app = "youtube", query = q.ifBlank { t }, target = t, text = tx)
            }
            "youtube_upload" -> {
                if (ti.isBlank()) return Playbook(k, error = "youtube_upload playbook needs a video title")
                val steps = listOf(
                    TaskStep("open", "YouTube", raw = "open:YouTube"),
                    TaskStep("wait", "1400", raw = "wait:1400"),
                    TaskStep("tap", "Create", raw = "tap:Create"),
                    TaskStep("wait", "800", raw = "wait:800"),
                    TaskStep("tap", "Upload a video", raw = "tap:Upload a video"),
                    TaskStep("wait", "2500", raw = "wait:2500"),
                    TaskStep("read", raw = "read")
                )
                Playbook(kind = k, mode = "plan", app = "youtube", title = ti, description = de, steps = steps, needsFilePick = true)
            }
            "youtube_schedule" -> {
                if (ti.isBlank()) return Playbook(k, error = "youtube_schedule playbook needs a video title")
                if (wt.isBlank()) return Playbook(k, error = "youtube_schedule playbook needs when_text (date and time)")
                val steps = ArrayList<TaskStep>()
                // Stop at the real file picker first (the read step); Yasin picks the video himself.
                steps.add(TaskStep("open", "YouTube", raw = "open:YouTube"))
                steps.add(TaskStep("wait", "1400", raw = "wait:1400"))
                steps.add(TaskStep("tap", "Create", raw = "tap:Create"))
                steps.add(TaskStep("wait", "800", raw = "wait:800"))
                steps.add(TaskStep("tap", "Upload a video", raw = "tap:Upload a video"))
                steps.add(TaskStep("wait", "2500", raw = "wait:2500"))
                steps.add(TaskStep("read", raw = "read"))
                // After Yasin picked the video: details, then ONE Schedule tap (the final sensitive step).
                steps.add(TaskStep("tap", "Next", raw = "tap:Next"))
                steps.add(TaskStep("wait", "900", raw = "wait:900"))
                steps.add(TaskStep("tap", "Next", raw = "tap:Next"))
                steps.add(TaskStep("wait", "900", raw = "wait:900"))
                steps.add(TaskStep("field", "Title", ti, "field:Title=$ti"))
                steps.add(TaskStep("field", "Description", de, "field:Description=$de"))
                steps.add(TaskStep("wait", "400", raw = "wait:400"))
                val scheduleIndex = steps.size
                steps.add(TaskStep("tap", "Schedule", raw = "tap:Schedule"))
                steps.add(TaskStep("wait", "900", raw = "wait:900"))
                steps.add(TaskStep("read", raw = "read"))
                Playbook(
                    kind = k, mode = "plan", app = "youtube", title = ti, description = de,
                    whenText = wt, steps = steps, confirmIndex = scheduleIndex, needsFilePick = true
                )
            }
            else -> Playbook(kind = k, error = "unknown playbook kind '$k'")
        }
    }

    /** The single sensitive step that must get Yasin's yes before it runs. */
    fun confirmStep(pb: Playbook): TaskStep? =
        if (pb.confirmIndex in pb.steps.indices) pb.steps[pb.confirmIndex] else null

    /** Summary text for the confirmation card. */
    fun summary(pb: Playbook): String = when (pb.mode) {
        "message" -> "${pb.app} → ${pb.target}\n${pb.text}"
        "call" -> "${pb.app} call → ${pb.target}"
        "plan" -> buildString {
            append("YouTube → ${pb.title}")
            if (pb.whenText.isNotBlank()) append("\nwhen: ${pb.whenText}")
            if (pb.description.isNotBlank()) append("\n").append(pb.description.take(300))
            if (pb.needsFilePick) append("\nYou pick the video file yourself in the YouTube picker.")
        }
        else -> "${pb.kind} → ${pb.target}\n${pb.text}"
    }
}
