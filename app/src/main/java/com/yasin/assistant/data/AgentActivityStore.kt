package com.yasin.assistant.data

import android.content.Context
import com.yasin.assistant.orchestrator.ActivityStatus
import com.yasin.assistant.orchestrator.AgentActivityItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 1.24.0: keeps the last agent activity entries (max 40) in the app's private files. */
object AgentActivityStore {
    private const val MAX = 40

    private fun file(context: Context): File = File(context.filesDir, "agent_activity.json")

    fun load(context: Context): List<AgentActivityItem> {
        return try {
            val f = file(context)
            if (!f.exists()) return emptyList()
            val arr = JSONArray(f.readText())
            val out = ArrayList<AgentActivityItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    AgentActivityItem(
                        id = o.optLong("id", 0L),
                        agentId = o.optString("agentId", ""),
                        agentName = o.optString("agentName", ""),
                        task = o.optString("task", ""),
                        status = ActivityStatus.parse(o.optString("status", "done")),
                        detail = o.optString("detail", ""),
                        at = o.optLong("at", 0L),
                        updatedAt = o.optLong("updatedAt", 0L),
                        verified = o.optBoolean("verified", false)
                    )
                )
            }
            out.takeLast(MAX)
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, items: List<AgentActivityItem>) {
        try {
            val arr = JSONArray()
            for (it in items.takeLast(MAX)) {
                arr.put(
                    JSONObject()
                        .put("id", it.id).put("agentId", it.agentId).put("agentName", it.agentName)
                        .put("task", it.task).put("status", it.status.id).put("detail", it.detail)
                        .put("at", it.at).put("updatedAt", it.updatedAt).put("verified", it.verified)
                )
            }
            val f = file(context)
            val tmp = File(context.filesDir, "agent_activity.json.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(f)) {
                f.writeText(arr.toString())
                tmp.delete()
            }
        } catch (e: Exception) {
            // The activity monitor must never break a chat or a call.
        }
    }
}
