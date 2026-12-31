package com.yasin.assistant.net

import com.yasin.assistant.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * AETHER OMNIDESK client (first milestone: one Jarvis virtual computer).
 *
 * No URL or token is hardcoded: both come from the user's Virtual Computer settings (encrypted prefs).
 * Uses the JDK's HttpURLConnection only, so no new library is added to the APK.
 * LOCAL_FIRST_CLOUD_READY: loopback / private-LAN addresses may use http; any public host must use https.
 */
object OmniDesk {

    const val POLL_INTERVAL_MS = 900L

    /** Trims the URL, adds http:// when the scheme is missing, removes trailing slashes. */
    fun normalizeBase(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
        while (s.endsWith("/")) s = s.dropLast(1)
        return s
    }

    /** Host part of a URL, lower-case, without brackets/port. Empty when the URL is not valid. */
    fun hostOf(base: String): String {
        val u = try { URI(normalizeBase(base)) } catch (e: Exception) { return "" }
        val h = u.host ?: return ""
        return h.lowercase(Locale.US)
    }

    /** True for loopback and private LAN hosts where plain http stays on the local network. */
    fun isLocalHost(host: String): Boolean {
        val h = host.trim().lowercase(Locale.US).trim('[', ']')
        if (h.isEmpty()) return false
        if (h == "localhost" || h == "::1") return true
        val parts = h.split(".")
        if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
            val a = parts[0].toInt()
            val b = parts[1].toInt()
            if (a == 127) return true
            if (a == 10) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
        }
        return h.endsWith(".local")
    }

    /**
     * Validates the connection settings before any request is made.
     * Returns an error message, or null when the settings are usable.
     */
    fun validateConnection(baseRaw: String, token: String): String? {
        val base = normalizeBase(baseRaw)
        if (base.isEmpty()) return "Server URL is empty. Enter the OMNIDESK backend URL (for example http://your-server:8000 on the local network, or https://your-domain.example)."
        if (token.trim().isEmpty()) return "Token is empty. Enter the OMNIDESK_TOKEN you set on the backend."
        val uri = try { URI(base) } catch (e: Exception) { return "Server URL is not valid." }
        val scheme = (uri.scheme ?: "").lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") return "Server URL must start with http:// (local only) or https://."
        val host = uri.host ?: return "Server URL has no host."
        if (!isLocalHost(host) && scheme != "https") {
            return "Remote servers must use HTTPS. Use https://$host or connect through a local/VPN address. Plain http is accepted only for localhost / private LAN."
        }
        return null
    }

    /** WebSocket URL for the live JPEG stream (needs the token as query). */
    fun wsScreenUrl(baseRaw: String, token: String): String {
        val base = normalizeBase(baseRaw).replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        return "$base/ws/screen?token=" + URLEncoder.encode(token.trim(), "UTF-8")
    }

    /** 1.25.0: WebSocket URL for the session-scoped live control channel (status + commands). */
    fun wsControlUrl(baseRaw: String, sessionId: String, token: String): String {
        val base = normalizeBase(baseRaw).replaceFirst("https://", "wss://").replaceFirst("http://", "ws://")
        return "$base/ws/control/" + URLEncoder.encode(sessionId.trim(), "UTF-8") + "?token=" + URLEncoder.encode(token.trim(), "UTF-8")
    }

    /** One-line honest session summary from a session object. */
    fun formatSession(s: JSONObject): String {
        val id = s.optString("id", "").take(12)
        val agent = s.optString("agent", "jarvis")
        val status = s.optString("status", "unknown")
        return "Session ${id.ifBlank { "?" }} · agent: $agent · ${status.uppercase(Locale.US)}"
    }

    /** One-line honest summary of GET /api/status. */
    fun formatStatus(status: JSONObject): String {
        val comp = status.optJSONObject("computer") ?: JSONObject()
        val running = comp.optBoolean("running", false)
        val tasks = status.optJSONObject("tasks") ?: JSONObject()
        val caps = status.optJSONObject("capabilities") ?: JSONObject()
        val sb = StringBuilder()
        sb.append(if (running) "Virtual computer: RUNNING" else "Virtual computer: STOPPED")
        if (running) {
            sb.append(" (display ").append(comp.optString("display", ":1"))
            sb.append(", ").append(comp.optString("screen", "1280x800")).append(")")
        }
        sb.append(". Tasks: queued ").append(tasks.optInt("queued", 0))
        sb.append(", running ").append(tasks.optInt("running", 0))
        sb.append(", waiting approval ").append(tasks.optInt("awaiting_approval", 0))
        sb.append(", done ").append(tasks.optInt("done", 0))
        sb.append(", failed ").append(tasks.optInt("failed", 0)).append(".")
        val err = comp.optString("error", "")
        if (!running && err.isNotBlank()) sb.append(" Start error: ").append(err)
        sb.append(" Shell: ").append(if (caps.optBoolean("shell", false)) "on" else "off")
        sb.append(", browser (Playwright): ").append(if (caps.optBoolean("playwright", false)) "ready" else "not installed")
        sb.append(", approval required: ").append(if (caps.optBoolean("require_approval", true)) "yes" else "no").append(".")
        return sb.toString()
    }

    /** Honest summary of a task object (GET /api/tasks/{id}). */
    fun formatTask(task: JSONObject): String {
        val id = task.optInt("id", 0)
        val kind = task.optString("kind", "task")
        val status = task.optString("status", "unknown")
        val err = task.optString("error", "")
        val result = task.optJSONObject("result")
        val head = "Task #$id ($kind): ${status.uppercase(Locale.US)}"
        return when (status) {
            "done" -> {
                val sb = StringBuilder("$head — ")
                when (kind) {
                    "shell" -> {
                        val out = result?.optString("stdout", "").orEmpty().trim()
                        sb.append("exit code ").append(result?.optInt("exit_code", 0) ?: 0)
                        if (out.isNotEmpty()) sb.append(", output: ").append(out.take(1500)) else sb.append(", no output")
                    }
                    "browser" -> {
                        val acts = result?.optJSONArray("actions")
                        sb.append(browserSummary(acts))
                        val shot = result?.optString("screenshot", "").orEmpty()
                        if (shot.isNotBlank()) sb.append(" Screenshot saved on the computer: ").append(shot).append(".")
                    }
                    "screenshot" -> {
                        val path = result?.optString("path", "").orEmpty()
                        sb.append("saved on the computer: ").append(path)
                        sb.append(" (").append(result?.optInt("bytes", 0) ?: 0).append(" bytes).")
                    }
                    "file.delete" -> sb.append("deleted ").append(result?.optString("deleted", "").orEmpty()).append(".")
                    else -> sb.append(result?.toString()?.take(800) ?: "done")
                }
                sb.toString()
            }
            "failed" -> "$head — error: ${err.ifBlank { "unknown error" }}"
            "awaiting_approval" -> "$head — waiting for your approval."
            "queued" -> "$head — queued on the virtual computer."
            "running" -> "$head — running on the virtual computer."
            "cancelled" -> "$head — cancelled. Nothing ran."
            else -> "$head${if (err.isNotBlank()) " — $err" else ""}"
        }
    }

    private fun browserSummary(acts: JSONArray?): String {
        if (acts == null || acts.length() == 0) return "browser actions finished (no details)."
        val sb = StringBuilder()
        for (i in 0 until acts.length()) {
            val a = acts.optJSONObject(i) ?: continue
            when (val name = a.optString("action")) {
                "open" -> sb.append("Opened ").append(a.optString("url")).append(" (title: ").append(a.optString("title", "?")).append("). ")
                "text" -> sb.append("Page text: ").append(a.optString("text", "").trim().take(1500)).append(" ")
                "title" -> sb.append("Title: ").append(a.optString("title", "")).append(". ")
                "click" -> sb.append("Clicked ").append(a.optString("selector")).append(". ")
                "fill" -> sb.append("Filled ").append(a.optString("selector")).append(". ")
                "press" -> sb.append("Pressed ").append(a.optString("key")).append(". ")
                "wait" -> sb.append("Waited ").append(a.optInt("ms", 0)).append(" ms. ")
                "screenshot" -> sb.append("Took screenshot. ")
                "close" -> sb.append("Closed browser. ")
                else -> sb.append(name).append(" done. ")
            }
        }
        return sb.toString().trim().ifEmpty { "browser actions finished." }
    }

    fun formatTaskList(arr: JSONArray): String {
        if (arr.length() == 0) return "No tasks on the virtual computer yet."
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            if (i > 0) sb.append("\n")
            sb.append("#").append(t.optInt("id", 0)).append(" ")
                .append(t.optString("kind", "?")).append(" — ")
                .append(t.optString("status", "?"))
            val err = t.optString("error", "")
            if (err.isNotBlank()) sb.append(" (").append(err.take(120)).append(")")
        }
        return sb.toString()
    }
}

/** Thin blocking HTTP client. Always call from a background dispatcher (Dispatchers.IO). */
class OmniDeskClient(val baseUrl: String, val token: String) {

    data class Resp(val code: Int, val body: String) {
        val ok: Boolean get() = code in 200..299
        fun json(): JSONObject? = try { if (body.isBlank()) null else JSONObject(body) } catch (e: Exception) { null }
        /** Human-readable error (never empty, never fakes success). */
        fun errorText(): String {
            if (code == -1) return body.ifBlank { "network error" }
            val detail = try { JSONObject(body).optString("detail", "") } catch (e: Exception) { "" }
            return when (code) {
                401 -> "unauthorized (401): the token is missing or wrong"
                403 -> detail.ifBlank { "forbidden (403): HTTPS is required for remote connections" }
                else -> if (detail.isNotBlank()) "$code: $detail" else "HTTP $code: ${body.take(200)}"
            }
        }
    }

    private fun open(method: String, path: String, body: JSONObject? = null, timeoutMs: Int = 15_000): HttpURLConnection {
        val url = URL(baseUrl.trimEnd('/') + path)
        val c = url.openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.instanceFollowRedirects = false
        c.setRequestProperty("Authorization", "Bearer ${token.trim()}")
        c.setRequestProperty("Accept", "application/json")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val bytes = body.toString().toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
        }
        return c
    }

    fun request(method: String, path: String, body: JSONObject? = null, timeoutMs: Int = 15_000): Resp {
        var c: HttpURLConnection? = null
        return try {
            c = open(method, path, body, timeoutMs)
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            Resp(code, text)
        } catch (e: Exception) {
            Resp(-1, e.message ?: e.javaClass.simpleName)
        } finally {
            try { c?.disconnect() } catch (e: Exception) {}
        }
    }

    /** GET binary (JPEG screenshot). Returns null on any error. */
    fun getBytes(path: String, timeoutMs: Int = 10_000): ByteArray? {
        var c: HttpURLConnection? = null
        return try {
            c = open("GET", path, null, timeoutMs)
            if (c.responseCode !in 200..299) return null
            c.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 8 * 1024 * 1024) return null
                }
                val data = out.toByteArray()
                if (data.size >= 2 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte()) data else null
            }
        } catch (e: Exception) {
            null
        } finally {
            try { c?.disconnect() } catch (e: Exception) {}
        }
    }

    fun status(): Resp = request("GET", "/api/status")
    fun startComputer(): Resp = request("POST", "/api/computer/start")
    fun stopComputer(): Resp = request("POST", "/api/computer/stop")
    fun screenshot(): ByteArray? = getBytes("/api/computer/screenshot")

    fun createTask(kind: String, payload: JSONObject, approved: Boolean, agent: String = "jarvis", sessionId: String = ""): Resp {
        val body = JSONObject().put("kind", kind).put("payload", payload).put("approved", approved).put("agent", agent)
        if (sessionId.isNotBlank()) body.put("session_id", sessionId.trim())
        return request("POST", "/api/tasks", body)
    }

    // ---------- 1.25.0 live sessions (create / select / status / pause / resume / stop / logs) ----------
    fun createSession(agent: String = "jarvis"): Resp =
        request("POST", "/api/sessions", JSONObject().put("agent", agent))
    fun listSessions(activeOnly: Boolean = false): Resp =
        request("GET", "/api/sessions?active_only=$activeOnly")
    fun getSession(id: String): Resp = request("GET", "/api/sessions/${URLEncoder.encode(id.trim(), "UTF-8")}")
    fun heartbeatSession(id: String): Resp =
        request("POST", "/api/sessions/${URLEncoder.encode(id.trim(), "UTF-8")}/heartbeat")
    fun pauseSession(id: String): Resp =
        request("POST", "/api/sessions/${URLEncoder.encode(id.trim(), "UTF-8")}/pause")
    fun resumeSession(id: String): Resp =
        request("POST", "/api/sessions/${URLEncoder.encode(id.trim(), "UTF-8")}/resume")
    fun stopSession(id: String): Resp =
        request("POST", "/api/sessions/${URLEncoder.encode(id.trim(), "UTF-8")}/stop")
    fun sessionLogs(id: String): Resp =
        request("GET", "/api/sessions/${URLEncoder.encode(id.trim(), "UTF-8")}/logs")

    fun listTasks(limit: Int = 10): Resp = request("GET", "/api/tasks?limit=$limit")
    fun getTask(id: Int): Resp = request("GET", "/api/tasks/$id")
    fun approveTask(id: Int, approved: Boolean): Resp =
        request("POST", "/api/tasks/$id/approve", JSONObject().put("approved", approved))
    fun cancelTask(id: Int): Resp = request("POST", "/api/tasks/$id/cancel")

    companion object {
        /** Builds a client from saved settings, or null when the connection is not configured yet. */
        fun fromPrefs(prefs: Prefs): OmniDeskClient? {
            val base = OmniDesk.normalizeBase(prefs.omniDeskUrl)
            val token = prefs.omniDeskToken.trim()
            if (base.isEmpty() || token.isEmpty()) return null
            if (OmniDesk.validateConnection(base, token) != null) return null
            return OmniDeskClient(base, token)
        }
    }
}
