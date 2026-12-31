package com.yasin.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yasin.assistant.MainActivity
import com.yasin.assistant.R
import com.yasin.assistant.data.ClientStore
import com.yasin.assistant.data.DailyReport
import com.yasin.assistant.data.Prefs
import com.yasin.assistant.ui.Texts
import org.json.JSONObject
import java.io.File

/** Evening daily report: builds the summary from local data, shows a notification, and schedules the next one. */
class DailyReportReceiver : BroadcastReceiver() {

    companion object {
        const val EXTRA_REPORT = "daily_report"
        private const val NOTIF_ID = 5502
    }

    override fun onReceive(context: Context, intent: Intent) {
        try {
            val prefs = Prefs(context)
            if (prefs.dailyReportEnabled) {
                val lang = Texts.resolve(prefs.language)
                val report = DailyReport.build(context, lang)
                notify(context, lang, report)
                DailyReport.schedule(context, prefs.dailyReportHour, prefs.dailyReportMinute)
            }
        } catch (e: Exception) {
            // never crash in a receiver
        }
    }

    private fun notify(context: Context, lang: String, report: String) {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel("daily", "Daily report", NotificationManager.IMPORTANCE_DEFAULT))
            val pi = PendingIntent.getActivity(
                context, NOTIF_ID,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_REPORT, report),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val title = if (lang == "bn") "AETHER · আজকের রিপোর্ট" else "AETHER · Daily report"
            val notif: Notification = Notification.Builder(context, "daily")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(report.lines().firstOrNull { it.isNotBlank() } ?: title)
                .setStyle(Notification.BigTextStyle().bigText(report.take(1500)))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIF_ID, notif)
        } catch (e: Exception) {
            // ignore notification errors
        }
    }
}

/** Follow-up reminder for one client. Tapping it opens AETHER chat with the draft message ready. */
class ClientFollowupReceiver : BroadcastReceiver() {

    companion object {
        const val EXTRA_CLIENT_ID = "client_followup_id"
        private const val ACTION = "com.yasin.assistant.CLIENT_FOLLOWUP"

        /** (Re)schedules follow-up alarms for saved clients. */
        fun scheduleAll(context: Context) {
            try {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager ?: return
                val store = ClientStore(context)
                val now = System.currentTimeMillis()
                for (c in store.load()) {
                    val pi = pending(context, c.id)
                    try { am.cancel(pi) } catch (e: Exception) {}
                    if (c.status == "paid" || c.followUpDate.isBlank()) continue
                    var at = ClientStore.timeOf(c.followUpDate, 9, 0)
                    if (at <= 0) continue
                    if (at <= now) {
                        // Date is today or already past: remind at 9:00 the next day, not again and again.
                        val cal = java.util.Calendar.getInstance()
                        cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
                        cal.set(java.util.Calendar.HOUR_OF_DAY, 9)
                        cal.set(java.util.Calendar.MINUTE, 0)
                        cal.set(java.util.Calendar.SECOND, 0)
                        cal.set(java.util.Calendar.MILLISECOND, 0)
                        at = cal.timeInMillis
                    }
                    try {
                        am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, at, pi)
                    } catch (e: Exception) {
                        // ignore one bad alarm
                    }
                }
            } catch (e: Exception) {
                // ignore
            }
        }

        private fun pending(context: Context, clientId: String): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                clientId.hashCode(),
                Intent(context, ClientFollowupReceiver::class.java)
                    .setAction(ACTION)
                    .putExtra(EXTRA_CLIENT_ID, clientId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
    }

    override fun onReceive(context: Context, intent: Intent) {
        try {
            val id = intent.getStringExtra(EXTRA_CLIENT_ID) ?: return
            val store = ClientStore(context)
            val client = store.byId(id) ?: return
            if (client.status == "paid") return
            val prefs = Prefs(context)
            val lang = Texts.resolve(prefs.language)
            val draft = store.draftFor(client, lang == "bn")
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel("client_followup", "Client follow-ups", NotificationManager.IMPORTANCE_DEFAULT))
            val pi = PendingIntent.getActivity(
                context, id.hashCode() + 7000,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(EXTRA_CLIENT_ID, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val title = (if (lang == "bn") "ফলো-আপ: " else "Follow-up: ") + client.name
            val notif: Notification = Notification.Builder(context, "client_followup")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(draft)
                .setStyle(Notification.BigTextStyle().bigText(draft))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(id.hashCode() + 7000, notif)
            // keep the alarm loop alive for the next follow-up date
            scheduleAll(context)
        } catch (e: Exception) {
            // ignore
        }
    }
}
