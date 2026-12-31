package com.yasin.assistant.util

/**
 * 1.18: pure rules for work that was missed while the phone was off or the task service was killed.
 */
object MissedSchedule {

    data class PendingReminder(val id: Int, val at: Long, val message: String)
    data class Scheduled(val id: String, val name: String, val intervalMinutes: Int, val lastRunAt: Long)

    /**
     * Reminders whose time has already passed by more than graceMs and were never fired.
     * Returns them oldest first. Never returns a reminder in the future.
     */
    fun dueReminders(list: List<PendingReminder>, now: Long, graceMs: Long = 90_000L): List<PendingReminder> =
        list.filter { it.message.isNotBlank() && it.at > 0 && it.at + graceMs <= now }.sortedBy { it.at }

    /**
     * Scheduled workflows that should have run at least once between lastRunAt and now
     * but have no recorded run. A workflow with no lastRunAt is checked against its own
     * interval before the first run is expected, so a new workflow is not marked missed.
     */
    fun missedWorkflows(list: List<Scheduled>, now: Long, graceMs: Long = 120_000L): List<Pair<String, Long>> {
        val out = ArrayList<Pair<String, Long>>()
        for (s in list) {
            val interval = s.intervalMinutes.coerceAtLeast(15) * 60_000L
            if (s.lastRunAt <= 0) continue
            val expected = s.lastRunAt + interval
            // Missed when more than one whole period + grace has passed since the last run.
            if (now >= expected + graceMs && now - s.lastRunAt >= interval * 2) {
                out.add(s.id to expected)
            }
        }
        return out
    }
}
