package com.yasin.assistant.net

import android.content.Context
import com.yasin.assistant.data.AgentStore
import com.yasin.assistant.data.DailyLog
import com.yasin.assistant.data.Prefs
import com.yasin.assistant.tools.ToolExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-contact auto-reply. When a chat notification arrives from a person an agent is assigned
 * to (autoReply = true, contactName matches, app matches), the agent reads the message, writes
 * the reply as Yasin, sends it in the real app by screen control (verified), and logs what it did.
 * Replies are deduplicated so one message is never answered twice.
 */
object AutoReplyHandler {

    private val seen = ConcurrentHashMap<String, Long>()
    private val busy = ConcurrentHashMap<String, Boolean>()
    /** 1.19.7: owned IO scope instead of GlobalScope. */
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun appForPackage(pkg: String): String? = when {
        pkg == "com.whatsapp" || pkg == "com.whatsapp.w4b" -> "whatsapp"
        pkg == "com.facebook.orca" -> "messenger"
        pkg == "org.telegram.messenger" || pkg == "org.telegram.messenger.web" || pkg == "org.telegram.plus" -> "telegram"
        pkg == "com.instagram.android" -> "instagram"
        pkg == "com.zhiliaoapp.musically" || pkg == "com.ss.android.ugc.trill" || pkg == "com.zhiliaoapp.musically.go" -> "tiktok"
        pkg == "com.linkedin.android" -> "linkedin"
        pkg == "com.twitter.android" || pkg == "com.x.android" -> "x"
        pkg == "com.google.android.apps.messaging" || pkg == "com.android.mms" || pkg == "com.vivo.messaging" -> "sms"
        pkg == "com.facebook.katana" -> "facebook"
        else -> null
    }

    fun onNotification(context: Context, pkg: String, title: String, text: String, postedAt: Long) {
        val app = appForPackage(pkg) ?: return
        // Old notifications (for example re-posted after a reboot or listener reconnect) are ignored.
        if (postedAt > 0L && System.currentTimeMillis() - postedAt > 45_000L) return
        if (title.isBlank() || text.isBlank()) return
        ioScope.launch {
            try {
                val agents = AgentStore(context).load().filter { it.autoReply && it.enabled && it.contactName.isNotBlank() }
                if (agents.isEmpty()) return@launch
                val lowTitle = title.lowercase()
                val agent = agents.firstOrNull { a ->
                    val cn = a.contactName.trim().lowercase()
                    cn.isNotEmpty() && (lowTitle == cn || lowTitle.contains(cn)) &&
                        (a.contactApp.isBlank() || a.contactApp.equals(app, true) ||
                            (app == "sms" && a.contactApp.contains("sms", true)) ||
                            (app == "whatsapp" && a.contactApp.contains("whatsapp", true)) ||
                            (app == "instagram" && a.contactApp.contains("insta", true)) ||
                            (app == "messenger" && (a.contactApp.contains("messenger", true) || a.contactApp.contains("facebook", true))) ||
                            (app == "tiktok" && a.contactApp.contains("tiktok", true)))
                } ?: return@launch
                // Skip obvious non-message notifications.
                val lowText = text.lowercase()
                if (lowText.contains("missed call") || lowText.contains("new post") || lowText.contains("liked your")) return@launch
                if (lowText.contains("http") && (lowText.contains("otp") || lowText.contains("pin") || lowText.contains("password"))) {
                    DailyLog.add(context, agent.name, "Saw a possible OTP/password message from $title on $app and did not reply.")
                    return@launch
                }
                val key = agent.id + "|" + title.lowercase() + "|" + text
                synchronized(seen) {
                    val now = System.currentTimeMillis()
                    if (now - (seen[key] ?: 0L) < 10 * 60_000L) return@launch
                    seen[key] = now
                    if (seen.size > 120) seen.entries.removeIf { now - it.value > 30 * 60_000L }
                }
                if (busy[agent.id] == true) return@launch
                busy[agent.id] = true
                try {
                    val prefs = Prefs(context)
                    val sys = "You are \"${agent.name}\" (${agent.role}), replying to ${title} on ${app} AS Yasin, in the chat, by yourself. " +
                        "Yasin does not talk to this person. Follow your instructions closely:\n${agent.instruction}\n" +
                        "Rules: write only the message text to send, short and natural (1-2 sentences unless the instructions need more), " +
                        "in the same language as the person's message. Never mention that you are an AI or an assistant. " +
                        "Never ask for passwords, PINs, OTPs, card numbers or money transfers. If the message is a scam, an OTP request or unclear/unsafe, " +
                        "reply with exactly: SKIP (nothing will be sent). If it is a simple greeting or question you can answer from your instructions, answer it. " +
                        "Do not include quotes, labels or markdown."
                    val msgs = JSONArray()
                    msgs.put(JSONObject().put("role", "system").put("content", sys))
                    msgs.put(JSONObject().put("role", "user").put("content", "New message from ${title} on ${app}:\n${text}\n\nWrite the reply text now."))
                    val reply = try {
                        AiRouter.chat(prefs, msgs, JSONArray())
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.w("AETHER_AUTOREPLY", "AI reply failed: ${e.javaClass.simpleName}: ${e.message}")
                        null
                    }
                    val body = reply?.content?.trim()
                        ?.replace(Regex("^[\"']|[\"']$"), "")
                        ?.replace(Regex("^Yasin\\s*:\\s*", RegexOption.IGNORE_CASE), "")
                        ?.replace("**", "")
                        ?.lines()?.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                    if (body.isEmpty() || body.equals("SKIP", true) || body.length > 600) {
                        DailyLog.add(context, agent.name, "Saw a message from $title on $app, but did not auto-reply (unsafe/unclear).")
                        return@launch
                    }
                    val sender = if (app == "sms") title.ifBlank { agent.contactName } else title.ifBlank { agent.contactName }
                    val ex = ToolExecutor(context) { _, _ -> true }
                    val res = ex.autoSendMessage(app, sender, body)
                    val ok = res.startsWith("Message sent")
                    if (ok) {
                        DailyLog.add(context, agent.name, "Auto-replied to $sender on $app: ${body.take(90)}")
                    } else {
                        // Keep the log short and free of raw error text.
                        DailyLog.add(context, agent.name, "Auto-reply to $sender on $app did not finish; the chat is open for Yasin.")
                    }
                } finally {
                    busy[agent.id] = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.w("AETHER_AUTOREPLY", "auto-reply failed: ${e.javaClass.simpleName}: ${e.message}")
                try { DailyLog.add(context, "Auto-reply", "Error: ${e.javaClass.simpleName}") } catch (x: Throwable) {}
            }
        }
    }
}
