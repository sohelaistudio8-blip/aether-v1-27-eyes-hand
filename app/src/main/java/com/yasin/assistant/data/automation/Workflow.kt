package com.yasin.assistant.data.automation

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 1.17: automation model: trigger -> conditions -> actions -> verification -> result.
 * Triggers: manual, scheduled, battery, charging.
 * Actions: open_app, notification, speak, reminder, timer, device_action, run_workflow.
 */
data class Workflow(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val enabled: Boolean = true,
    val triggerType: String = "manual",   // manual, scheduled, battery, charging
    val intervalMinutes: Int = 0,         // scheduled: every N minutes (WorkManager min 15)
    val triggerBatteryBelow: Int = 0,     // battery trigger: fire when level <= this (1..100)
    val conditionBatteryMin: Int = 0,     // 0 = ignore
    val conditionCharging: Int = 0,       // 0 ignore, 1 must charge, 2 must not charge
    val actionType: String = "notification",
    val actionParam: String = "",
    val verifyType: String = "none",      // none, battery_min, charging, app_open
    val verifyParam: String = ""
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("enabled", enabled)
        .put("triggerType", triggerType).put("intervalMinutes", intervalMinutes)
        .put("triggerBatteryBelow", triggerBatteryBelow)
        .put("conditionBatteryMin", conditionBatteryMin).put("conditionCharging", conditionCharging)
        .put("actionType", actionType).put("actionParam", actionParam)
        .put("verifyType", verifyType).put("verifyParam", verifyParam)

    companion object {
        fun fromJson(o: JSONObject) = Workflow(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
            name = o.optString("name", "Workflow"),
            enabled = o.optBoolean("enabled", true),
            triggerType = o.optString("triggerType", "manual"),
            intervalMinutes = o.optInt("intervalMinutes", 0),
            triggerBatteryBelow = o.optInt("triggerBatteryBelow", 0),
            conditionBatteryMin = o.optInt("conditionBatteryMin", 0),
            conditionCharging = o.optInt("conditionCharging", 0),
            actionType = o.optString("actionType", "notification"),
            actionParam = o.optString("actionParam", ""),
            verifyType = o.optString("verifyType", "none"),
            verifyParam = o.optString("verifyParam", "")
        )
    }
}

/** One run in the execution history. */
data class WorkflowRun(
    val id: String,
    val workflowId: String,
    val name: String,
    val at: Long,
    val status: String,          // ok, failed, cancelled, retry
    val reason: String
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("workflowId", workflowId).put("name", name)
        .put("at", at).put("status", status).put("reason", reason)

    companion object {
        fun fromJson(o: JSONObject) = WorkflowRun(
            o.optString("id"), o.optString("workflowId"), o.optString("name"),
            o.optLong("at"), o.optString("status"), o.optString("reason")
        )
    }
}

/** Pure workflow rules (unit tested, no Android classes). */
object WorkflowEval {
    const val MAX_RETRIES = 3
    val TRIGGERS = listOf("manual", "scheduled", "battery", "charging")
    val ACTIONS = listOf("open_app", "notification", "speak", "reminder", "timer", "device_action", "run_workflow")
    val VERIFY = listOf("none", "battery_min", "charging", "app_open")

    /** Retry limit: attempt 0 is the first try. */
    fun canRetry(attempt: Int): Boolean = attempt < MAX_RETRIES

    /** Backoff in seconds for a failed attempt (WorkManager minimum is 10 s). */
    fun retryDelaySeconds(attempt: Int): Long = when (attempt) {
        0 -> 15L
        1 -> 60L
        else -> 180L
    }

    /** True when the trigger itself asks the worker to run now. */
    fun triggerMet(wf: Workflow, battery: Int, charging: Boolean): Boolean = when (wf.triggerType) {
        "manual", "scheduled" -> true
        "battery" -> battery > 0 && wf.triggerBatteryBelow in 1..100 && battery <= wf.triggerBatteryBelow
        "charging" -> charging
        else -> false
    }

    /** Conditions before the action. Returns null when all pass, else a short failure reason. */
    fun conditionFailure(wf: Workflow, battery: Int, charging: Boolean): String? {
        if (wf.conditionBatteryMin in 1..100 && battery in 0..100 && battery < wf.conditionBatteryMin) {
            return "ব্যাটারি ${battery}% — দরকার কমপক্ষে ${wf.conditionBatteryMin}%"
        }
        if (wf.conditionCharging == 1 && !charging) return "চার্জে থাকা দরকার"
        if (wf.conditionCharging == 2 && charging) return "চার্জে না থাকা দরকার"
        if (wf.triggerType == "battery" && wf.conditionBatteryMin == 0 && !triggerMet(wf, battery, charging)) {
            return "ব্যাটারি এখন ${battery}%, ট্রিগারের সীমা ${wf.triggerBatteryBelow}%"
        }
        return null
    }

    /** Verification after the action. Returns null when verified, else a short failure reason. */
    fun verifyFailure(wf: Workflow, battery: Int, charging: Boolean, foregroundPackage: String): String? {
        return when (wf.verifyType) {
            "none" -> null
            "battery_min" -> {
                val need = wf.verifyParam.trim().toIntOrNull() ?: return "ভেরিফাই সেটিং ভুল"
                if (battery in 0..100 && battery >= need) null else "ব্যাটারি ${battery}% — দরকার $need%+"
            }
            "charging" -> if (charging) null else "ফোন চার্জে নেই"
            "app_open" -> {
                val want = wf.verifyParam.trim().lowercase()
                if (want.isNotEmpty() && foregroundPackage.lowercase().contains(want)) null else "অ্যাপ খোলা হয়নি"
            }
            else -> null
        }
    }
}

/** Stores workflows and run history as small JSON files in app private storage. */
class WorkflowStore(context: Context) {
    private val app = context.applicationContext
    private val wfFile = File(app.filesDir, "workflows.json")
    private val histFile = File(app.filesDir, "workflow_history.json")
    private val maxHistory = 50

    @Synchronized
    fun load(): List<Workflow> {
        if (!wfFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(wfFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(Workflow::fromJson) }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    fun saveAll(list: List<Workflow>) {
        try {
            val arr = JSONArray()
            for (w in list) arr.put(w.toJson())
            wfFile.writeText(arr.toString(), Charsets.UTF_8)
        } catch (e: Exception) {}
    }

    @Synchronized
    fun upsert(wf: Workflow): List<Workflow> {
        val cur = load().toMutableList()
        val i = cur.indexOfFirst { it.id == wf.id }
        if (i >= 0) cur[i] = wf else cur.add(wf)
        saveAll(cur)
        return cur
    }

    @Synchronized
    fun delete(id: String): List<Workflow> {
        val cur = load().filter { it.id != id }
        saveAll(cur)
        return cur
    }

    @Synchronized
    fun get(id: String): Workflow? = load().firstOrNull { it.id == id }

    @Synchronized
    fun addRun(run: WorkflowRun) {
        try {
            val arr = if (histFile.exists()) JSONArray(histFile.readText(Charsets.UTF_8)) else JSONArray()
            val kept = ArrayList<JSONObject>()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { kept.add(it) }
            kept.add(run.toJson())
            val out = JSONArray()
            for (o in kept.takeLast(maxHistory)) out.put(o)
            histFile.writeText(out.toString(), Charsets.UTF_8)
        } catch (e: Exception) {}
    }

    fun history(): List<WorkflowRun> {
        if (!histFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(histFile.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(WorkflowRun::fromJson) }
        } catch (e: Exception) { emptyList() }
    }

    @Synchronized
    fun clearHistory() {
        try { histFile.writeText("[]", Charsets.UTF_8) } catch (e: Exception) {}
    }

    // ---- 1.18: last real run time per workflow (for missed-work detection) ----
    private val lastFile = File(app.filesDir, "workflow_last.json")

    @Synchronized
    fun lastRunAt(id: String): Long {
        return try {
            if (!lastFile.exists()) 0L
            else JSONObject(lastFile.readText(Charsets.UTF_8)).optLong(id, 0L)
        } catch (e: Exception) { 0L }
    }

    @Synchronized
    fun setLastRun(id: String, at: Long) {
        try {
            val root = if (lastFile.exists()) try { JSONObject(lastFile.readText(Charsets.UTF_8)) } catch (e: Exception) { JSONObject() } else JSONObject()
            root.put(id, at)
            lastFile.writeText(root.toString(), Charsets.UTF_8)
        } catch (e: Exception) {}
    }
}
