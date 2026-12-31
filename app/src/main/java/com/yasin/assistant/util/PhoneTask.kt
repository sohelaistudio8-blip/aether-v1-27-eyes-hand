package com.yasin.assistant.util

/**
 * 1.20.5: phone_task step grammar. Pure Kotlin so the parser is unit tested on a computer.
 *
 * Steps are separated by a newline or by a semicolon that starts a real action.
 * A semicolon inside typed user text (for example "type:Hi; how are you") is kept as text.
 * Actions: open, wait, tap, field, type, scroll, back, home, recents, read, tap_xy,
 * long_press, search, swipe_left, swipe_right, enter. Maximum 30 steps.
 */
data class TaskStep(val action: String, val arg: String = "", val value: String = "", val raw: String = "")

object PhoneTask {
    const val MAX_STEPS = 30

    val ACTIONS: Set<String> = setOf(
        "open", "wait", "tap", "field", "type", "scroll", "back", "home", "recents",
        "read", "tap_xy", "long_press", "search", "swipe_left", "swipe_right", "enter"
    )

    /** Labels that are never typed into: passwords, PIN, OTP and card fields. */
    private val SECRET_HINTS = listOf(
        "password", "passwd", "passcode", "pin", "otp", "cvv", "cvc", "card number", "card no",
        "পিন", "পাসওয়ার্ড", "কার্ড নম্বর", "ওটিপি"
    )

    /** Tap targets that send, post, pay, delete, call or publish. They need a yes first. */
    private val SENSITIVE_TAPS = listOf(
        "send", "পাঠাও", "পাঠান", "post", "পোস্ট", "pay", "কিনুন", "buy", "order", "book",
        "confirm", "নিশ্চিত", "delete", "মুছুন", "call", "কল", "upload", "publish",
        "schedule", "শিডিউল", "comment", "কমেন্ট", "reply", "উত্তর", "subscribe", "follow"
    )

    fun isSecretLabel(label: String): Boolean {
        val l = label.trim().lowercase()
        if (l.isEmpty()) return false
        return SECRET_HINTS.any { l.contains(it) }
    }

    fun isSensitiveTap(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.isEmpty()) return false
        return SENSITIVE_TAPS.any { t == it || t.contains(it) }
    }

    private fun headOf(s: String): String =
        s.trimStart().takeWhile { it.isLetter() || it == '_' }.lowercase()

    private fun startsWithAction(segment: String): Boolean {
        val s = segment.trimStart()
        if (s.isEmpty()) return false
        return headOf(s) in ACTIONS
    }

    /**
     * Split on newlines. On a semicolon: for type/field (free user text) split only when the next
     * part begins with a real action, so "type:Hi; how are you" keeps its semicolon; for every
     * other step split at once, so an unknown action like "explode:now" is reported, not hidden.
     */
    private fun splitSteps(input: String): List<String> {
        val out = ArrayList<String>()
        for (line in input.split('\n')) {
            val sb = StringBuilder()
            var i = 0
            while (i < line.length) {
                val c = line[i]
                if (c == ';') {
                    val rest = line.substring(i + 1)
                    val freeText = headOf(sb.toString()) in setOf("type", "field")
                    val split = rest.isBlank() || if (freeText) startsWithAction(rest) else true
                    if (split) {
                        if (sb.toString().trim().isNotEmpty()) out.add(sb.toString().trim())
                        sb.setLength(0)
                        i++
                        continue
                    }
                }
                sb.append(c)
                i++
            }
            if (sb.toString().trim().isNotEmpty()) out.add(sb.toString().trim())
        }
        return out
    }

    /** Parsed steps or null when a step is invalid. [error] says which step is wrong. */
    fun parseSafe(input: String): Pair<List<TaskStep>?, String?> {
        val raw = splitSteps(input)
        if (raw.isEmpty()) return null to "steps is empty"
        if (raw.size > MAX_STEPS) return null to "too many steps (${raw.size}); the limit is $MAX_STEPS"
        val steps = ArrayList<TaskStep>()
        for ((index, r) in raw.withIndex()) {
            val at = index + 1
            val colon = r.indexOf(':')
            val head = (if (colon >= 0) r.substring(0, colon) else r.substringBefore(' ')).trim().lowercase()
            if (head !in ACTIONS) return null to "step $at is not a known action: '$r'"
            val rest = if (colon >= 0) r.substring(colon + 1).trim() else r.substring(head.length).trim()
            if (head == "field") {
                val eq = rest.indexOf('=')
                if (eq <= 0) return null to "step $at must be field:Label=value"
                val label = rest.substring(0, eq).trim()
                val value = rest.substring(eq + 1)
                if (label.isEmpty()) return null to "step $at has an empty field label"
                steps.add(TaskStep("field", label, value, r))
                continue
            }
            if (head == "tap_xy" || head == "long_press") {
                val parts = rest.split(',').map { it.trim() }
                if (parts.size < 2 || parts[0].toFloatOrNull() == null || parts[1].toFloatOrNull() == null) {
                    return null to "step $at must be $head:x,y"
                }
                steps.add(TaskStep(head, parts[0], parts[1], r))
                continue
            }
            if (head == "wait") {
                if (rest.toLongOrNull() == null) return null to "step $at must be wait:milliseconds"
            }
            if (head in setOf("open", "tap", "type", "search") && rest.isEmpty()) {
                return null to "step $at ($head) needs a value"
            }
            steps.add(TaskStep(head, rest, "", r))
        }
        return steps to null
    }

    fun parse(input: String): List<TaskStep> {
        val (steps, error) = parseSafe(input)
        if (steps == null) throw IllegalArgumentException(error ?: "bad steps")
        return steps
    }
}
