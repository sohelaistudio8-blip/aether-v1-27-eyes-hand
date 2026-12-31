package com.yasin.assistant.data.automation

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * 1.17: schedules workflows with WorkManager (Android background limits respected:
 * periodic work minimum is 15 minutes, retries use WorkManager backoff).
 */
object AutomationScheduler {

    private fun wm(context: Context) = WorkManager.getInstance(context.applicationContext)
    private fun uniqueName(id: String) = "aether_wf_$id"

    /** Re-apply schedules after add/edit/delete/boot. */
    fun rescheduleAll(context: Context) {
        try {
            val store = WorkflowStore(context)
            val wm = wm(context)
            val existing = store.load()
            for (wf in existing) {
                wm.cancelUniqueWork(uniqueName(wf.id))
                if (!wf.enabled) continue
                when (wf.triggerType) {
                    "scheduled" -> {
                        val minutes = maxOf(15, wf.intervalMinutes).toLong()
                        val req = PeriodicWorkRequestBuilder<WorkflowWorker>(minutes, TimeUnit.MINUTES)
                            .setInputData(Data.Builder().putString("workflowId", wf.id).putInt("attempt", 0).build())
                            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                            .addTag("aether_wf_${wf.id}")
                            .build()
                        wm.enqueueUniquePeriodicWork(uniqueName(wf.id), ExistingPeriodicWorkPolicy.UPDATE, req)
                    }
                    "battery", "charging" -> {
                        // Checked every 15 minutes (the Android minimum). Conditions checked inside the worker.
                        val req = PeriodicWorkRequestBuilder<WorkflowWorker>(15, TimeUnit.MINUTES)
                            .setInputData(Data.Builder().putString("workflowId", wf.id).putInt("attempt", 0).build())
                            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                            .addTag("aether_wf_${wf.id}")
                            .build()
                        wm.enqueueUniquePeriodicWork(uniqueName(wf.id), ExistingPeriodicWorkPolicy.UPDATE, req)
                    }
                    else -> { /* manual: nothing scheduled */ }
                }
            }
            // Cancel periodic work for workflows that were deleted.
            // (Their old unique names stay cancelled only when delete() calls cancelWorkflow.)
        } catch (e: Exception) {}
    }

    /** Run now (manual button or "run approved workflow" action). */
    fun runNow(context: Context, id: String) {
        try {
            val req = OneTimeWorkRequestBuilder<WorkflowWorker>()
                .setInputData(Data.Builder().putString("workflowId", id).putInt("attempt", 0).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag("aether_wf_$id")
                .build()
            wm(context).enqueueUniqueWork("aether_wf_run_${id}_${System.currentTimeMillis()}", ExistingWorkPolicy.REPLACE, req)
        } catch (e: Exception) {}
    }

    /** Cancel scheduled work and any queued run. */
    fun cancelWorkflow(context: Context, id: String, record: Boolean = true) {
        try {
            wm(context).cancelUniqueWork(uniqueName(id))
            wm(context).cancelAllWorkByTag("aether_wf_$id")
            if (record) {
                val wf = WorkflowStore(context).get(id)
                WorkflowStore(context).addRun(
                    WorkflowRun(
                        id = java.util.UUID.randomUUID().toString().take(8),
                        workflowId = id, name = wf?.name ?: id, at = System.currentTimeMillis(),
                        status = "cancelled", reason = "ইউজার বাতিল করেছেন"
                    )
                )
            }
        } catch (e: Exception) {}
    }
}
