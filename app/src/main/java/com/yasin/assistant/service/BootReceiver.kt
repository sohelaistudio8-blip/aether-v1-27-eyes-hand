package com.yasin.assistant.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.yasin.assistant.data.AgentStore
import com.yasin.assistant.data.DailyReport
import com.yasin.assistant.data.Prefs
import com.yasin.assistant.data.ReminderLog
import com.yasin.assistant.data.automation.AutomationScheduler

/**
 * 1.19.7: restores alarms and schedules that Android drops after a reboot or an app update:
 * pending reminders, the daily report, client follow-ups and workflow WorkManager jobs.
 * Nothing is posted or sent from here; it only re-arms the existing schedules.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val tag = "AETHER_BOOT"
        try {
            val prefs = Prefs(context)
            // Daily report
            if (prefs.dailyReportEnabled) {
                try { DailyReport.schedule(context, prefs.dailyReportHour, prefs.dailyReportMinute) } catch (e: Exception) {
                    Log.w(tag, "daily report reschedule failed: ${e.javaClass.simpleName}")
                }
            }
            // Pending reminders (one-shot alarms)
            try {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                val now = System.currentTimeMillis()
                for (r in ReminderLog.load(context)) {
                    if (am == null) break
                    val pi = PendingIntent.getBroadcast(
                        context, r.id,
                        Intent(context, ReminderReceiver::class.java)
                            .putExtra("message", r.message)
                            .putExtra("id", r.id),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    // Past-due reminders fire shortly after boot; future ones keep their real time.
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(r.at, now + 5_000L), pi)
                }
            } catch (e: Exception) {
                Log.w(tag, "reminder reschedule failed: ${e.javaClass.simpleName}")
            }
            // Client follow-ups
            try { ClientFollowupReceiver.scheduleAll(context) } catch (e: Exception) {
                Log.w(tag, "follow-up reschedule failed: ${e.javaClass.simpleName}")
            }
            // Scheduled agents
            try { ScheduleAlarms.armAgents(context, AgentStore(context).load()) } catch (e: Exception) {
                Log.w(tag, "agent reschedule failed: ${e.javaClass.simpleName}")
            }
            // Automation workflows (WorkManager)
            try { AutomationScheduler.rescheduleAll(context) } catch (e: Exception) {
                Log.w(tag, "workflow reschedule failed: ${e.javaClass.simpleName}")
            }
            Log.i(tag, "boot reschedule done")
        } catch (e: Throwable) {
            Log.w(tag, "boot reschedule error: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
