package com.yasin.assistant.data

import android.content.Context
import com.yasin.assistant.core.ActionGuard
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 1.17: record for every action the assistant tries (allowed, rejected, cancelled, run, failed).
 * Kept on the phone only (private app file, last 60 records). Shown in Settings > Activity.
 */
data class ActionRecord(
    val id: String,
    val at: Long,
    val tool: String,
    val intent: String,
    val risk: String,
    val permissions: String,
    val params: String,
    val status: String,          // ok, error, rejected, cancelled
    val result: String,
    val error: String,
    val confirmRequired: Boolean
)

object ActionLog {
    private const val FILE = "action_log.json"
    private const val MAX = 60

    private fun file(context: Context) = File(context.filesDir, FILE)

    @Synchronized
    fun add(context: Context, record: ActionRecord) {
        try {
            val arr = readArray(context)
            arr.put(JSONObject().apply {
                put("id", record.id)
                put("at", record.at)
                put("tool", record.tool)
                put("intent", record.intent)
                put("risk", record.risk)
                put("permissions", record.permissions)
                put("params", record.params)
                put("status", record.status)
                put("result", record.result.take(600))
                put("error", record.error.take(300))
                put("confirm", record.confirmRequired)
            })
            val kept = ArrayList<JSONObject>()
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { kept.add(it) }
            val out = JSONArray()
            for (o in kept.takeLast(MAX)) out.put(o)
            file(context).writeText(out.toString(), Charsets.UTF_8)
        } catch (e: Exception) {
            // the log must never break an action
        }
    }

    fun load(context: Context): List<ActionRecord> {
        val out = ArrayList<ActionRecord>()
        try {
            val arr = readArray(context)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    ActionRecord(
                        id = o.optString("id"), at = o.optLong("at"), tool = o.optString("tool"),
                        intent = o.optString("intent"), risk = o.optString("risk"), permissions = o.optString("permissions"),
                        params = o.optString("params"), status = o.optString("status"), result = o.optString("result"),
                        error = o.optString("error"), confirmRequired = o.optBoolean("confirm")
                    )
                )
            }
        } catch (e: Exception) {
        }
        return out
    }

    @Synchronized
    fun clear(context: Context) {
        try { file(context).writeText("[]", Charsets.UTF_8) } catch (e: Exception) {}
    }

    private fun readArray(context: Context): JSONArray {
        val f = file(context)
        if (!f.exists()) return JSONArray()
        return try { JSONArray(f.readText(Charsets.UTF_8)) } catch (e: Exception) { JSONArray() }
    }

    /** Build one record from a tool attempt. The id is a short unique code. */
    fun compose(
        tool: String,
        argsJson: String,
        status: String,
        result: String,
        error: String,
        confirmRequired: Boolean,
        intent: String = ""
    ): ActionRecord {
        val spec = ActionGuard.specs[tool]
        return ActionRecord(
            id = UUID.randomUUID().toString().take(8),
            at = System.currentTimeMillis(),
            tool = tool,
            intent = intent.ifBlank { tool },
            risk = spec?.risk ?: "high",
            permissions = spec?.permissions?.joinToString(",").orEmpty(),
            params = argsJson.take(400),
            status = status,
            result = result,
            error = error,
            confirmRequired = confirmRequired
        )
    }

    /** Short Bangla list for the Settings > Activity view. */
    fun describe(context: Context): String {
        val list = load(context).takeLast(25).reversed()
        if (list.isEmpty()) return "এখনো কোনো কাজের রেকর্ড নেই।"
        val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.US)
        val sb = StringBuilder()
        for (r in list) {
            val statusBn = when (r.status) {
                "ok" -> "হয়েছে"
                "error" -> "সমস্যা"
                "rejected" -> "আটকে দিয়েছি"
                "cancelled" -> "বাতিল"
                else -> r.status
            }
            sb.append(fmt.format(Date(r.at))).append(" · ").append(r.tool).append(" · ").append(statusBn)
            if (r.confirmRequired) sb.append(" · অনুমতি নিয়ে")
            sb.append(" · ").append(ActionGuard.riskBn(r.risk))
            sb.append('\n')
            if (r.error.isNotBlank()) sb.append("   কারণ: ").append(r.error.take(140)).append('\n')
            else if (r.result.isNotBlank()) sb.append("   ফল: ").append(r.result.replace("\n", " ").take(140)).append('\n')
        }
        return sb.toString().trim()
    }
}
