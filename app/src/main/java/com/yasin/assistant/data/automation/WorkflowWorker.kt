package com.yasin.assistant.data.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.yasin.assistant.R
import com.yasin.assistant.service.CallAnnouncer
import com.yasin.assistant.tools.ToolExecutor
import com.yasin.assistant.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

/**
 * 1.17: runs one workflow: conditions -> action -> verification -> result (history).
 * Failure reasons are written in Bangla for the Automation list.
 */
class WorkflowWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString("workflowId") ?: return@withContext Result.failure()
        val attempt = inputData.getInt("attempt", 0)
        val store = WorkflowStore(applicationContext)
        val wf = store.get(id) ?: return@withContext Result.failure()
        if (!wf.enabled) return@withContext Result.success()
        val (battery, charging) = batteryState(applicationContext)
        val runId = UUID.randomUUID().toString().take(8)
        val now = System.currentTimeMillis()

        // Trigger gate for battery/charging workflows (also used by the 15-minute periodic check).
        if (!WorkflowEval.triggerMet(wf, battery, charging)) {
            return@withContext Result.success()
        }
        val condFail = WorkflowEval.conditionFailure(wf, battery, charging)
        if (condFail != null) {
            store.addRun(WorkflowRun(runId, wf.id, wf.name, now, "failed", "শর্ত মেলেনি: $condFail"))
            return@withContext Result.success()
        }

        val actionResult = runAction(applicationContext, wf, 0)
        if (actionResult.first == false) {
            val reason = actionResult.second.ifBlank { "কাজটা করা যায়নি" }
            if (WorkflowEval.canRetry(attempt)) {
                store.addRun(WorkflowRun(runId, wf.id, wf.name, now, "retry", "$reason — আবার চেষ্টা হবে (${attempt + 1}/${WorkflowEval.MAX_RETRIES})"))
                return@withContext Result.retry()
            }
            store.addRun(WorkflowRun(runId, wf.id, wf.name, now, "failed", "$reason — ${WorkflowEval.MAX_RETRIES} বার চেষ্টার পরও হয়নি"))
            return@withContext Result.failure()
        }

        // Verification after the action.
        val (b2, c2) = batteryState(applicationContext)
        val fg = com.yasin.assistant.service.AssistantAccessibilityService.instance?.currentPackage().orEmpty()
        val verifyFail = WorkflowEval.verifyFailure(wf, b2, c2, fg)
        if (verifyFail != null) {
            if (WorkflowEval.canRetry(attempt)) {
                store.addRun(WorkflowRun(runId, wf.id, wf.name, now, "retry", "যাচাই হয়নি: $verifyFail — আবার চেষ্টা হবে"))
                return@withContext Result.retry()
            }
            store.addRun(WorkflowRun(runId, wf.id, wf.name, now, "failed", "যাচাই হয়নি: $verifyFail"))
            return@withContext Result.failure()
        }
        store.addRun(WorkflowRun(runId, wf.id, wf.name, now, "ok", actionResult.second.ifBlank { "হয়েছে" }))
        store.setLastRun(wf.id, now)
        Result.success()
    }

    /** Runs the action. Returns (success, detail). depth > 0 blocks nested run_workflow chains. */
    private suspend fun runAction(context: Context, wf: Workflow, depth: Int): Pair<Boolean, String> {
        val executor = ToolExecutor(context) { _, _ -> false }
        val lang = try { Prefs(context).language } catch (e: Exception) { "bn" }
        val langResolved = com.yasin.assistant.ui.Texts.resolve(lang)
        return try {
            when (wf.actionType) {
                "open_app" -> {
                    val p = wf.actionParam.trim()
                    if (p.isEmpty()) return false to "অ্যাপের নাম দেওয়া নেই"
                    val r = executor.execute("open_app", JSONObject().put("app", p))
                    (!r.startsWith("Error", true)) to r
                }
                "notification" -> {
                    val text = wf.actionParam.trim().ifEmpty { wf.name }
                    showNotification(context, "AETHER অটোমেশন", text, wf.id.hashCode())
                    true to "নোটিফিকেশন দেখানো হয়েছে"
                }
                "speak" -> {
                    val text = wf.actionParam.trim()
                    if (text.isEmpty()) return false to "বলার লেখা দেওয়া নেই"
                    CallAnnouncer.speak(context, text, langResolved)
                    true to "বলা হয়েছে"
                }
                "reminder", "timer" -> {
                    val minutes = wf.actionParam.trim().toIntOrNull() ?: return false to "মিনিটের সংখ্যা ঠিক নেই"
                    val msg = if (wf.actionType == "timer") "টাইমার শেষ: ${wf.name}" else wf.name
                    val r = executor.execute("set_reminder", JSONObject().put("message", msg).put("minutes", minutes))
                    (!r.startsWith("Error", true)) to r
                }
                "device_action" -> {
                    val o = try { JSONObject(wf.actionParam) } catch (e: Exception) { return false to "ডিভাইস অ্যাকশনের তথ্য ঠিক নেই" }
                    val tool = o.optString("tool")
                    val args = o.optJSONObject("args") ?: JSONObject()
                    if (tool.isBlank()) return false to "টুলের নাম দেওয়া নেই"
                    val r = executor.execute(tool, args)
                    (!r.startsWith("Error", true) && !r.startsWith("Blocked", true) && !r.contains("যাবে না")) to r
                }
                "run_workflow" -> {
                    if (depth >= 1) return false to "একটার ভিতর আরেকটা ওয়ার্কফ্লো চালানো যাবে না"
                    val target = WorkflowStore(context).get(wf.actionParam.trim())
                        ?: return false to "ওয়ার্কফ্লো পাওয়া যায়নি"
                    if (!target.enabled) return false to "ওয়ার্কফ্লোটি বন্ধ আছে"
                    if (target.actionType == "run_workflow") return false to "শুধু সরাসরি কাজের ওয়ার্কফ্লো চালানো যায়"
                    runAction(context, target, depth + 1)
                }
                else -> false to "অজানা অ্যাকশন"
            }
        } catch (e: Exception) {
            false to "সমস্যা: ${e.javaClass.simpleName}"
        }
    }

    private fun showNotification(context: Context, title: String, text: String, id: Int) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("automations", "AETHER Automations", NotificationManager.IMPORTANCE_HIGH))
        val notif = Notification.Builder(context, "automations")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        try { nm.notify(id, notif) } catch (e: Exception) {}
    }

    companion object {
        /** Real battery level (0..100, 0 = unknown) and charging state from the system. */
        fun batteryState(context: Context): Pair<Int, Boolean> {
            var level = 0
            var charging = false
            try {
                val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                val cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                if (cap in 0..100) level = cap
                charging = bm.isCharging
            } catch (e: Exception) {}
            try {
                val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                if (i != null) {
                    val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (l >= 0 && s > 0) level = l * 100 / s
                    val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL ||
                        i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                }
            } catch (e: Exception) {}
            return level to charging
        }
    }
}
