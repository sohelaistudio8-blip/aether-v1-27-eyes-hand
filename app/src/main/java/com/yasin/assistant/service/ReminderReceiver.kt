package com.yasin.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yasin.assistant.R

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val message = intent.getStringExtra("message") ?: return
        val id = intent.getIntExtra("id", 1001)
        // 1.18: this reminder really fired now, so it is no longer pending.
        try { com.yasin.assistant.data.ReminderLog.remove(context, id) } catch (e: Exception) {}
        show(context, message, id)
    }

    companion object {
        /** Posts the reminder notification. Also used for missed reminders found on app start. */
        fun show(context: Context, message: String, id: Int) {
            try {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(
                    NotificationChannel("reminders", context.getString(R.string.reminder_title), NotificationManager.IMPORTANCE_HIGH)
                )
                val notif = Notification.Builder(context, "reminders")
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(context.getString(R.string.reminder_title))
                    .setContentText(message)
                    .setStyle(Notification.BigTextStyle().bigText(message))
                    .setAutoCancel(true)
                    .build()
                nm.notify(id, notif)
            } catch (e: Exception) {}
        }
    }
}
