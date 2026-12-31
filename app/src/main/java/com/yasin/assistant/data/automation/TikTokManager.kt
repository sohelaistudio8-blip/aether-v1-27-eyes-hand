package com.yasin.assistant.data.automation

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.yasin.assistant.service.ReminderReceiver
import com.yasin.assistant.service.TaskForegroundService
import com.yasin.assistant.tools.ToolExecutor
import org.json.JSONObject
import java.util.UUID

/**
 * 1.19 background TikTok manager: reads visible comments or starts a post flow while AETHER is not in front.
 * It runs through WorkManager, starts the 1.18 foreground task service, and checks the real screen state.
 * If the screen is off or the phone is locked it says so in Bangla instead of failing silently.
 * Nothing is posted silently: the post flow stops at the final Post step and reports where it reached.
 */
class TikTokWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val action = inputData.getString("action") ?: ACTION_READ_COMMENTS
        val caption = inputData.getString("caption").orEmpty()
        val store = WorkflowStore(applicationContext)
        val runId = UUID.randomUUID().toString().take(8)
        val label = if (action == ACTION_POST) "TikTok পোস্ট শুরু" else "TikTok কমেন্ট পড়া"

        fun record(status: String, reason: String) {
            try {
                store.addRun(WorkflowRun(runId, "tiktok_manager", label, System.currentTimeMillis(), status, reason.take(900)))
            } catch (e: Exception) {}
        }

        // 1. Real screen state: screen on AND phone unlocked. No silent failure.
        val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val km = applicationContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val screenOn = pm?.isInteractive == true
        val locked = km?.isKeyguardLocked == true
        if (!screenOn || locked) {
            val msg = if (!screenOn) "স্ক্রিন বন্ধ আছে। ফোনের স্ক্রিন জ্বালিয়ে আনলক করুন, তারপর আবার চালান।"
            else "ফোন লক আছে। ফোন আনলক করুন, তারপর আবার চালান।"
            record("failed", msg)
            try { ReminderReceiver.show(applicationContext, "TikTok ম্যানেজার: $msg", 1191) } catch (e: Exception) {}
            return Result.success()
        }

        // 1.19.1: report honestly when Android refuses the foreground service (background start limit).
        val fgOk = try { TaskForegroundService.start(applicationContext) } catch (e: Exception) { false }
        var status = "failed"
        var reason = ""
        try {
            val ex = ToolExecutor(applicationContext) { _, _ -> false }
            fun ctrl(actionName: String, app: String = "TikTok", query: String = "", text: String = ""): String =
                kotlinx.coroutines.runBlocking {
                    ex.execute(
                        "phone_control",
                        JSONObject().put("action", actionName).put("app", app).put("query", query).put("text", text)
                    )
                }
            if (action == ACTION_POST) {
                val out = ArrayList<String>()
                out.add("open: " + ctrl("open").take(160))
                out.add("create: " + ctrl("tap", query = "+").take(120))
                out.add("upload: " + ctrl("tap", query = "Upload").take(160))
                if (caption.isNotBlank()) out.add("caption: " + ctrl("type", text = caption).take(120))
                out.add("screen: " + ctrl("read").take(700))
                val bad = out.any { it.contains("Error", true) || it.contains("FAILED", true) }
                val text = "পোস্ট ফ্লো এখানে থেমেছে (শেষ পোস্ট বাটন নিজে চাপতে হবে):\n" + out.joinToString("\n")
                reason = text
                status = if (bad) "failed" else "ok"
            } else {
                // 1.19.3: read only the real TikTok app window. Open TikTok if needed and re-check the foreground package;
                // never read the notification shade / quick settings.
                fun fg(): String = try { com.yasin.assistant.service.AssistantAccessibilityService.instance?.currentPackage().orEmpty() } catch (e: Exception) { "" }
                val open = ctrl("open")
                val waitEnd = System.currentTimeMillis() + 4200
                while (System.currentTimeMillis() < waitEnd && !com.yasin.assistant.util.TikTokWindow.canReadTikTok(fg())) {
                    try { Thread.sleep(160) } catch (e: Exception) { break }
                }
                val pkg = fg()
                if (!com.yasin.assistant.util.TikTokWindow.canReadTikTok(pkg)) {
                    reason = if (open.startsWith("Error", true)) "TikTok খোলা যায়নি: " + open.take(200)
                        else com.yasin.assistant.util.TikTokWindow.notTikTokMessage(pkg)
                    status = "failed"
                } else {
                    val read = ctrl("read")
                    val afterPkg = fg()
                    if (!com.yasin.assistant.util.TikTokWindow.canReadTikTok(afterPkg)) {
                        reason = com.yasin.assistant.util.TikTokWindow.notTikTokMessage(afterPkg)
                        status = "failed"
                    } else {
                        reason = "TikTok কমেন্ট/স্ক্রিন পড়া:\n" + read
                        status = if (read.startsWith("Error", true)) "failed" else "ok"
                    }
                }
            }
        } catch (e: Exception) {
            reason = "Error: ${e.javaClass.simpleName}: ${e.message.orEmpty().take(120)}"
        } finally {
            try { TaskForegroundService.stop(applicationContext) } catch (e: Exception) {}
        }
        if (!fgOk) reason = "নোট: Android ব্যাকগ্রাউন্ড থেকে ফোরগ্রাউন্ড সার্ভিস চালু করতে দেয়নি, তাই কাজটি ফোরগ্রাউন্ড সার্ভিস ছাড়া হয়েছে।\n" + reason
        record(status, reason)
        return Result.success()
    }

    companion object {
        const val ACTION_READ_COMMENTS = "read_comments"
        const val ACTION_POST = "post"
    }
}

object TikTokManager {
    /** Queue one background TikTok job. WorkManager runs it even when AETHER is not in front. */
    fun enqueue(context: Context, action: String, caption: String = "") {
        try {
            val data = Data.Builder().putString("action", action).putString("caption", caption).build()
            val req = OneTimeWorkRequestBuilder<TikTokWorker>().setInputData(data).addTag("aether_tiktok").build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork("aether_tiktok_$action", ExistingWorkPolicy.REPLACE, req)
        } catch (e: Exception) {}
    }

    fun history(context: Context): List<WorkflowRun> =
        try { WorkflowStore(context).history().filter { it.workflowId == "tiktok_manager" }.takeLast(8).reversed() } catch (e: Exception) { emptyList() }
}
