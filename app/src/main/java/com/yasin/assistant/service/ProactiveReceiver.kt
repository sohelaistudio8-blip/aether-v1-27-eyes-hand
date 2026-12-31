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
import java.util.Calendar

/** Periodic check-in and phone events (charger plugged in). Tapping the notification opens AETHER and speaks the line. */
class ProactiveReceiver : BroadcastReceiver() {

    companion object {
        const val CHANNEL_ID = "proactive"
        const val EXTRA_LINE = "proactive_line"
        private const val NOTIF_ID = 5501

        fun morningLine(bn: Boolean): String =
            if (bn) "শুভ সকাল ইয়াসিন! আজকের দিনটা ভালো কাটুক। আমি এখানেই আছি, কিছু লাগলে বলো।"
            else "Good morning Yasin! Have a great day. I am here if you need anything."

        fun afternoonLine(bn: Boolean): String =
            if (bn) "শুভ অপরাহ্ন ইয়াসিন! খেয়াল রাখো, পানি খেয়ে নিও। কী করতে হবে বলো।"
            else "Good afternoon Yasin! Take a quick break and drink some water. What can I do for you?"

        fun eveningLine(bn: Boolean): String =
            if (bn) "সন্ধ্যা হয়ে গেল ইয়াসিন। দিনটা কেমন গেল? কিছু দরকার হলে বলো।"
            else "It is evening, Yasin. How was your day? Tell me if you need anything."

        fun nightLine(bn: Boolean): String =
            if (bn) "রাত হয়ে গেছে ইয়াসিন। আজকের কাজ শেষ করলে একটু বিশ্রাম নাও। আমি পাশেই আছি।"
            else "It is late, Yasin. Take some rest when your work is done. I am right here."

        fun chargerLine(bn: Boolean): String =
            if (bn) "চার্জার লাগানোর খবর পেলাম। ফোন চার্জ হচ্ছে, ভালো ব্যাপার।"
            else "I see the charger is plugged in. Your phone is charging now."

        fun lineForNow(context: Context, bn: Boolean): String {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            return when {
                hour in 5..11 -> morningLine(bn)
                hour in 12..16 -> afternoonLine(bn)
                hour in 17..20 -> eveningLine(bn)
                else -> nightLine(bn)
            }
        }

        fun notify(context: Context, title: String, line: String) {
            try {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "AETHER check-ins", NotificationManager.IMPORTANCE_DEFAULT))
                val pi = PendingIntent.getActivity(
                    context,
                    NOTIF_ID,
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(EXTRA_LINE, line),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notif: Notification = Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(title)
                    .setContentText(line)
                    .setStyle(Notification.BigTextStyle().bigText(line))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build()
                nm.notify(NOTIF_ID, notif)
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pref = com.yasin.assistant.data.Prefs(context)
        val lang = com.yasin.assistant.ui.Texts.resolve(pref.language)
        val bn = lang == "bn"
        val line = if (intent.action == Intent.ACTION_POWER_CONNECTED) chargerLine(bn) else lineForNow(context, bn)
        notify(context, "AETHER", line)
    }
}
