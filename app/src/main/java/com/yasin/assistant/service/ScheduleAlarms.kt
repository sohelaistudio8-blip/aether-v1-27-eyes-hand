package com.yasin.assistant.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.yasin.assistant.data.Agent
import com.yasin.assistant.data.ReminderLog

/** One place that arms and cancels agent and reminder alarms (app start, reboot, restore). */
object ScheduleAlarms {

    private fun alarms(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private fun agentIntent(context: Context, a: Agent) = PendingIntent.getBroadcast(
        context,
        a.id.hashCode(),
        Intent(context, AgentAlarmReceiver::class.java)
            .putExtra("agent_id", a.id)
            .putExtra("agent_name", a.name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun reminderIntent(context: Context, id: Int, message: String) = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, ReminderReceiver::class.java)
            .putExtra("message", message)
            .putExtra("id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun armAgents(context: Context, agents: List<Agent>) {
        val am = alarms(context) ?: return
        for (a in agents) {
            try {
                val pi = agentIntent(context, a)
                am.cancel(pi)
                if (a.scheduleMinutes >= 15 && a.enabled) {
                    val interval = a.scheduleMinutes * 60_000L
                    // ELAPSED_REALTIME counts from boot, so the trigger must use elapsedRealtime().
                    am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + interval, interval, pi)
                }
            } catch (e: Exception) {
                android.util.Log.w("AETHER_ALARM", "agent alarm failed: ${e.javaClass.simpleName}")
            }
        }
    }

    fun cancelAgents(context: Context, agents: List<Agent>) {
        val am = alarms(context) ?: return
        for (a in agents) am.cancel(agentIntent(context, a))
    }

    /** Arms only reminders still in the future; past ones are reported as missed at app start. */
    fun armFutureReminders(context: Context) {
        val am = alarms(context) ?: return
        val now = System.currentTimeMillis()
        for (r in ReminderLog.load(context)) {
            if (r.at > now) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, reminderIntent(context, r.id, r.message))
        }
    }

    fun cancelReminders(context: Context) {
        val am = alarms(context) ?: return
        for (r in ReminderLog.load(context)) am.cancel(reminderIntent(context, r.id, r.message))
    }
}
