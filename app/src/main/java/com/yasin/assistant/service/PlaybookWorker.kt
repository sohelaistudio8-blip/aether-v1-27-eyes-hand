package com.yasin.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.yasin.assistant.MainActivity
import com.yasin.assistant.R
import com.yasin.assistant.tools.PhoneTaskRunner
import com.yasin.assistant.tools.UniversalAutomator
import com.yasin.assistant.util.AppPlaybooks
import com.yasin.assistant.util.PhoneTask
import com.yasin.assistant.util.PlaybookRules
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * 1.20.5: runs one scheduled task at its time.
 * - Shows "AETHER scheduled কাজ শুরু" first.
 * - The final sensitive step (Send / Call / Post / Comment / Reply / Schedule) shows the real
 *   ConfirmBubble and waits at most 2 minutes. No answer = no action. There is no auto-approve.
 * - Password/PIN/OTP/card fields are never typed; banking apps stay blocked.
 * - The final notification says "কাজ শেষ ✅" only for a verified result, else "কাজ আটকেছে".
 */
class PlaybookWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    companion object {
        private const val CHANNEL_ID = "scheduled_playbooks"

        suspend fun askBubble(context: Context, title: String, summary: String): Boolean {
            if (!ConfirmBubble.canShow(context)) return false
            val d = CompletableDeferred<Boolean>()
            val shown = withContext(Dispatchers.Main) {
                try { ConfirmBubble.show(context, title, summary) { ok -> d.complete(ok) } } catch (e: Exception) { false }
            }
            if (!shown) return false
            val ok = try {
                withTimeoutOrNull(PlaybookRules.CONFIRM_TIMEOUT_MS) { d.await() } ?: false
            } catch (e: Exception) { false }
            withContext(Dispatchers.Main) { try { ConfirmBubble.dismiss() } catch (e: Exception) {} }
            return ok
        }

        /** Run one task. Returns (verified ok, honest result text). */
        suspend fun execute(context: Context, kindIn: String, payloadJson: String): Pair<Boolean, String> {
            // 1.20.8: a scheduled task is a new run. An old Stop flag must not block it.
            com.yasin.assistant.util.RunControl.begin()
            val payload = try { JSONObject(payloadJson) } catch (e: Exception) { JSONObject() }
            val kind = kindIn.ifBlank { payload.optString("kind") }
            val ask: suspend (String, String) -> Boolean = { t, s -> askBubble(context, t, s) }
            if (kind == "phone_task") {
                val stepsText = payload.optString("steps")
                val (steps, err) = PhoneTask.parseSafe(stepsText)
                if (steps == null) return false to "Error: ${err ?: "bad steps"}"
                return PhoneTaskRunner(context, ask).run(steps)
            }
            val pb = AppPlaybooks.build(
                kind = kind,
                app = payload.optString("app"),
                target = payload.optString("target"),
                text = payload.optString("text"),
                title = payload.optString("title"),
                description = payload.optString("description"),
                whenText = payload.optString("when_text"),
                query = payload.optString("query")
            )
            if (pb.error.isNotBlank()) return false to "Error: ${pb.error}"
            val automator = UniversalAutomator(context, ask)
            return when (pb.mode) {
                "message" -> {
                    val r = automator.sendMessage(pb.app, pb.target, pb.text, autoSend = false)
                    PlaybookRules.looksLikeSuccess(r) to r
                }
                "call" -> {
                    val ok = ask("AETHER · call", AppPlaybooks.summary(pb))
                    if (!ok) return false to "The user cancelled this action. Call was not started."
                    val r = automator.callInApp(pb.app, pb.target)
                    PlaybookRules.looksLikeSuccess(r) to r
                }
                "youtube_comment" -> {
                    val r = automator.youtubeFlow(pb.query, pb.text, "comment", 10, autoSend = false)
                    PlaybookRules.looksLikeSuccess(r) to r
                }
                "youtube_reply" -> {
                    val r = automator.universalAction("youtube", "reply", pb.query, pb.text, 10, autoSend = false)
                    PlaybookRules.looksLikeSuccess(r) to r
                }
                "plan" -> PhoneTaskRunner(context, ask).run(pb.steps, pb.confirmIndex, stopAtFirstRead = true, autoConfirmSensitive = false)
                else -> false to "Error: unsupported playbook '${pb.kind}'"
            }
        }

        private fun notify(context: Context, id: String, title: String, text: String) {
            try {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "AETHER scheduled কাজ", NotificationManager.IMPORTANCE_DEFAULT)
                )
                val pi = android.app.PendingIntent.getActivity(
                    context, id.hashCode(),
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                val n: Notification = Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(title)
                    .setContentText(text.replace("\n", " ").take(120))
                    .setStyle(Notification.BigTextStyle().bigText(text.take(800)))
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build()
                nm.notify(6000 + (id.hashCode() and 0x3ff), n)
            } catch (e: Exception) {}
        }
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        val id = inputData.getString(PlaybookScheduler.EXTRA_ID) ?: return@withContext Result.success()
        // Claim only when work really starts. Done is NOT written here.
        if (!PlaybookScheduler.claim(app, id)) return@withContext Result.success()
        val task = PlaybookScheduler.get(app, id) ?: return@withContext Result.success()
        notify(app, id, "AETHER scheduled কাজ শুরু", "${task.kind} · ${java.text.SimpleDateFormat("dd MMM, hh:mm a", java.util.Locale.US).format(java.util.Date(task.at))}")
        var wake: PowerManager.WakeLock? = null
        try {
            wake = (app.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aether:playbook")?.apply {
                    setReferenceCounted(false); acquire(5 * 60_000L)
                }
        } catch (e: Exception) {}
        val (ok, result) = try {
            if (com.yasin.assistant.tools.ToolExecutor.isBlockedPackage(app.packageName)) false to "Blocked"
            else execute(app, task.kind, task.payload)
        } catch (e: Exception) {
            false to "Error: ${e.javaClass.simpleName}: ${e.message ?: ""}"
        } finally {
            try { if (wake?.isHeld == true) wake.release() } catch (e: Exception) {}
        }
        PlaybookScheduler.finish(app, id, ok, result)
        val notice = PlaybookRules.resultNotice(ok, result)
        val lines = notice.split("\n", limit = 2)
        notify(app, id, lines[0], lines.getOrElse(1) { result })
        Result.success()
    }
}
