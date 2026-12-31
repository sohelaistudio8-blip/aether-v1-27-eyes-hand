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

/** When a scheduled agent is due, show a notification. Tapping it opens AETHER and runs the agent. */
class AgentAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("agent_id") ?: return
        val name = intent.getStringExtra("agent_name") ?: "Agent"
        try {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel("agents", "Agents", NotificationManager.IMPORTANCE_DEFAULT)
            )
            val pi = PendingIntent.getActivity(
                context,
                id.hashCode(),
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra("run_agent_id", id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif: Notification = Notification.Builder(context, "agents")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("AETHER · $name")
                .setContentText("Scheduled agent is due. Tap to run it.")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(id.hashCode(), notif)
        } catch (e: Exception) {
            // ignore
        }
    }
}
