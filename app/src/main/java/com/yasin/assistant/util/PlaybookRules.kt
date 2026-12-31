package com.yasin.assistant.util

import org.json.JSONObject

/**
 * 1.20.5: scheduled task state rules (pure Kotlin, unit tested).
 *
 * A task runs at most once. "running" is set when work STARTS; "done"/"failed" and the
 * done flag are set only after a real result is known. If the process dies while running,
 * the same work retries after the stale window, so a task is never lost silently.
 * A cancelled task never runs again.
 */
data class ScheduledTask(
    val id: String,
    val kind: String,
    val payload: String,
    val at: Long,
    val status: String = "scheduled",
    val result: String = "",
    val attempts: Int = 0,
    val claimedAt: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind).put("payload", payload).put("at", at)
        .put("status", status).put("result", result).put("attempts", attempts).put("claimedAt", claimedAt)

    companion object {
        fun fromJson(o: JSONObject): ScheduledTask = ScheduledTask(
            id = o.optString("id"),
            kind = o.optString("kind"),
            payload = o.optString("payload", "{}"),
            at = o.optLong("at", 0L),
            status = o.optString("status", "scheduled"),
            result = o.optString("result", ""),
            attempts = o.optInt("attempts", 0),
            claimedAt = o.optLong("claimedAt", 0L)
        )
    }
}

object PlaybookRules {
    const val CONFIRM_TIMEOUT_MS = 120_000L
    const val STALE_RUNNING_MS = 10 * 60_000L
    const val MAX_ATTEMPTS = 3

    fun dueAt(now: Long, delayMinutes: Int): Long = now + delayMinutes.coerceAtLeast(1) * 60_000L

    /** Claim is allowed only for a fresh task or a stale "running" task (process kill recovery). */
    fun canClaim(t: ScheduledTask?, now: Long): Boolean {
        if (t == null) return false
        if (t.status == "cancelled" || t.status == "done" || t.status == "failed") return false
        if (t.attempts >= MAX_ATTEMPTS) return false
        if (t.status == "scheduled") return true
        if (t.status == "running") return now - t.claimedAt > STALE_RUNNING_MS
        return false
    }

    fun claimed(t: ScheduledTask, now: Long): ScheduledTask =
        t.copy(status = "running", attempts = t.attempts + 1, claimedAt = now)

    /** The done flag is set here, after the result is known. Never before the work starts. */
    fun finished(t: ScheduledTask, ok: Boolean, result: String): ScheduledTask =
        t.copy(status = if (ok) "done" else "failed", result = result.take(400))

    fun cancelled(t: ScheduledTask): ScheduledTask = t.copy(status = "cancelled", result = "Cancelled by Yasin")

    /** Honest result check: only a non-error result counts as done. */
    fun looksLikeSuccess(result: String): Boolean {
        val r = result.trim()
        if (r.isEmpty()) return false
        val bad = listOf("Error", "Blocked", "NOT CONFIRMED", "The user cancelled", "Refused", "FAILED", "failed at")
        return bad.none { r.startsWith(it, true) || r.contains(it) }
    }

    /** One-line notification text. Never claims success when the result is a failure. */
    fun resultNotice(ok: Boolean, result: String): String =
        if (ok) "কাজ শেষ ✅\n" + result.replace("\n", " ").take(160)
        else "কাজ আটকেছে ⚠\n" + result.replace("\n", " ").take(160)
}
