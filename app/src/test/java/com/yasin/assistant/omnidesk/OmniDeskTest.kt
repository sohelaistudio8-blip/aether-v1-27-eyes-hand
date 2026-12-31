package com.yasin.assistant.omnidesk

import com.yasin.assistant.net.OmniDesk
import com.yasin.assistant.net.OmniDeskClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * OMNIDESK first milestone — Android side tests.
 * These run on the JVM: pure helpers + the real [OmniDeskClient] against a tiny loopback HTTP server
 * standing in for the FastAPI backend. No phone, no Docker.
 */
class OmniDeskTest {

    // ---------- pure URL / security rules ----------

    @Test fun normalizeAndHost() {
        assertEquals("http://box:8000", OmniDesk.normalizeBase("  box:8000/ "))
        assertEquals("https://a.example", OmniDesk.normalizeBase("https://a.example///"))
        assertEquals("", OmniDesk.normalizeBase("   "))
        assertEquals("box", OmniDesk.hostOf("http://box:8000"))
        assertEquals("a.example", OmniDesk.hostOf("https://a.example/x"))
        assertEquals("", OmniDesk.hostOf("http:// bad url"))
    }

    @Test fun localHostsMayUseHttpAndRemoteMustUseHttps() {
        // Local / private LAN over http is allowed (LOCAL_FIRST).
        for (u in listOf("http://localhost:8000", "http://127.0.0.1:8000", "http://192.168.0.20:8000", "http://10.1.2.3:8000", "http://172.16.0.5:8000", "http://mypc.local:8000")) {
            assertNull("allowed: $u", OmniDesk.validateConnection(u, "tok"))
        }
        // Public hosts over plain http are refused (CLOUD_READY: HTTPS).
        for (u in listOf("http://203.0.113.9:8000", "http://my-vps.example:8000", "http://8.8.8.8")) {
            val err = OmniDesk.validateConnection(u, "tok")
            assertNotNull("rejected: $u", err)
            assertTrue(err!!.contains("HTTPS", ignoreCase = true))
        }
        // Same public hosts over https are fine.
        assertNull(OmniDesk.validateConnection("https://my-vps.example", "tok"))
        assertNull(OmniDesk.validateConnection("https://203.0.113.9", "tok"))
        // Missing pieces and bad schemes.
        assertTrue(OmniDesk.validateConnection("", "tok")!!.contains("URL"))
        assertTrue(OmniDesk.validateConnection("http://localhost:8000", "  ")!!.contains("Token"))
        assertNotNull(OmniDesk.validateConnection("ftp://localhost", "tok"))
        assertNotNull(OmniDesk.validateConnection("http://", "tok"))
    }

    @Test fun webSocketUrlUsesRightSchemeAndEncodesToken() {
        assertEquals("ws://localhost:8000/ws/screen?token=a%2Bb", OmniDesk.wsScreenUrl("http://localhost:8000/", "a+b"))
        assertEquals("wss://box.example/ws/screen?token=t", OmniDesk.wsScreenUrl("https://box.example", "t"))
    }

    // ---------- honest formatting ----------

    @Test fun statusSummaryIsHonest() {
        val stopped = JSONObject()
            .put("computer", JSONObject().put("running", false).put("error", "Xvfb missing"))
            .put("tasks", JSONObject().put("queued", 2).put("running", 0).put("awaiting_approval", 1).put("done", 4).put("failed", 1))
            .put("capabilities", JSONObject().put("shell", true).put("playwright", false).put("require_approval", true))
        val s = OmniDesk.formatStatus(stopped)
        assertTrue(s.contains("STOPPED"))
        assertTrue(s.contains("Xvfb missing"))
        assertTrue(s.contains("queued 2"))
        assertTrue(s.contains("waiting approval 1"))
        assertTrue(s.contains("browser (Playwright): not installed"))

        val running = JSONObject()
            .put("computer", JSONObject().put("running", true).put("display", ":1").put("screen", "1280x800x24"))
            .put("tasks", JSONObject())
            .put("capabilities", JSONObject().put("playwright", true))
        val r = OmniDesk.formatStatus(running)
        assertTrue(r.contains("RUNNING"))
        assertTrue(r.contains("browser (Playwright): ready"))
    }

    @Test fun taskSummaryShowsRealOutputAndErrors() {
        val shellDone = JSONObject().put("id", 7).put("kind", "shell").put("status", "done")
            .put("result", JSONObject().put("exit_code", 0).put("stdout", "hello\n"))
        assertTrue(OmniDesk.formatTask(shellDone).contains("output: hello"))

        val shellFailed = JSONObject().put("id", 8).put("kind", "shell").put("status", "failed").put("error", "Command exited with code 3")
        val f = OmniDesk.formatTask(shellFailed)
        assertTrue(f.contains("FAILED"))
        assertTrue(f.contains("code 3"))

        val awaiting = JSONObject().put("id", 9).put("kind", "browser").put("status", "awaiting_approval")
        assertTrue(OmniDesk.formatTask(awaiting).contains("waiting for your approval"))

        val running = JSONObject().put("id", 10).put("kind", "shell").put("status", "running")
        assertTrue(OmniDesk.formatTask(running).contains("running"))

        val cancelled = JSONObject().put("id", 11).put("kind", "shell").put("status", "cancelled")
        assertTrue(OmniDesk.formatTask(cancelled).contains("Nothing ran"))

        val browser = JSONObject().put("id", 12).put("kind", "browser").put("status", "done").put(
            "result", JSONObject()
                .put("actions", JSONArray().put(JSONObject().put("action", "open").put("url", "https://example.com").put("title", "Example")).put(JSONObject().put("action", "text").put("text", "Domain in use")))
                .put("screenshot", "screenshots/browser-12.jpg")
        )
        val b = OmniDesk.formatTask(browser)
        assertTrue(b.contains("Opened https://example.com (title: Example)"))
        assertTrue(b.contains("Domain in use"))
        assertTrue(b.contains("screenshots/browser-12.jpg"))

        val list = OmniDesk.formatTaskList(JSONArray().put(JSONObject().put("id", 1).put("kind", "shell").put("status", "done")).put(JSONObject().put("id", 2).put("kind", "browser").put("status", "failed").put("error", "boom")))
        assertTrue(list.contains("#1 shell — done"))
        assertTrue(list.contains("#2 browser — failed (boom)"))
        assertEquals("No tasks on the virtual computer yet.", OmniDesk.formatTaskList(JSONArray()))
    }

    // ---------- real HTTP client against a loopback mock backend ----------

    private class MiniBackend(private val token: String) {
        val server = ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))
        val requests = CopyOnWriteArrayList<String>()
        val authSeen = CopyOnWriteArrayList<String>()
        @Volatile var screenshotCalls = 0
        val port: Int get() = server.localPort
        private val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (e: Exception) { break }
                try {
                    val inp = sock.getInputStream()
                    val out = sock.getOutputStream()
                    val head = StringBuilder()
                    while (!head.endsWith("\r\n\r\n")) {
                        val c = inp.read()
                        if (c < 0) break
                        head.append(c.toChar())
                    }
                    val lines = head.toString().split("\r\n")
                    val first = lines.firstOrNull() ?: ""
                    val parts = first.split(" ")
                    val method = parts.getOrElse(0) { "" }
                    val path = parts.getOrElse(1) { "/" }
                    var contentLen = 0
                    var auth = ""
                    for (l in lines.drop(1)) {
                        val i = l.indexOf(':')
                        if (i > 0) {
                            val k = l.substring(0, i).trim().lowercase()
                            val v = l.substring(i + 1).trim()
                            if (k == "content-length") contentLen = v.toIntOrNull() ?: 0
                            if (k == "authorization") auth = v
                        }
                    }
                    val body = ByteArray(contentLen)
                    var read = 0
                    while (read < contentLen) {
                        val n = inp.read(body, read, contentLen - read)
                        if (n < 0) break
                        read += n
                    }
                    val bodyText = body.toString(Charsets.UTF_8)
                    requests.add("$method $path")
                    authSeen.add(auth)
                    val good = auth == "Bearer $token"
                    val (code, ctype, respBytes) = when {
                        path == "/api/computer/screenshot" && good -> {
                            screenshotCalls += 1
                            Triple(200, "image/jpeg", byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte()))
                        }
                        !good -> Triple(401, "application/json", """{"detail":"Missing or wrong OMNIDESK token"}""".toByteArray())
                        method == "GET" && path == "/api/status" -> Triple(200, "application/json", """{"version":"1.0.0","computer":{"running":true,"display":":1","screen":"1280x800x24"},"tasks":{"queued":0,"running":1,"awaith_approval":0,"done":2,"failed":0},"capabilities":{"shell":true,"playwright":true,"require_approval":true}}""".toByteArray())
                        method == "POST" && path == "/api/computer/start" -> Triple(200, "application/json", """{"computer":{"running":true,"display":":1}}""".toByteArray())
                        method == "POST" && path == "/api/computer/stop" -> Triple(200, "application/json", """{"computer":{"running":false}}""".toByteArray())
                        method == "POST" && path == "/api/tasks" -> Triple(201, "application/json", """{"task":{"id":42,"kind":"shell","status":"queued","approved":true,"payload":${JSONObject(bodyText).getJSONObject("payload")}}}""".toByteArray())
                        method == "GET" && path == "/api/tasks/42" -> Triple(200, "application/json", """{"task":{"id":42,"kind":"shell","status":"done","result":{"exit_code":0,"stdout":"hi-from-computer"}}}""".toByteArray())
                        method == "GET" && path.startsWith("/api/tasks?limit=") -> Triple(200, "application/json", """{"tasks":[{"id":42,"kind":"shell","status":"done"}]}""".toByteArray())
                        method == "POST" && path == "/api/tasks/42/approve" -> Triple(200, "application/json", """{"task":{"id":42,"status":"queued","approved":true}}""".toByteArray())
                        method == "POST" && path == "/api/tasks/43/cancel" -> Triple(200, "application/json", """{"task":{"id":43,"status":"cancelled"}}""".toByteArray())
                        else -> Triple(404, "application/json", """{"detail":"not found"}""".toByteArray())
                    }
                    val header = "HTTP/1.1 $code X\r\nContent-Type: $ctype\r\nContent-Length: ${respBytes.size}\r\nConnection: close\r\n\r\n"
                    out.write(header.toByteArray())
                    out.write(respBytes)
                    out.flush()
                } catch (e: Exception) {
                    // close and continue
                } finally {
                    try { sock.close() } catch (e: Exception) {}
                }
            }
        }

        fun close() {
            try { server.close() } catch (e: Exception) {}
        }
    }

    @Test fun clientTalksToBackendWithTokenAndParsesResults() {
        val token = "secret-token-xyz"
        val be = MiniBackend(token)
        try {
            val c = OmniDeskClient("http://127.0.0.1:${be.port}", token)

            val st = c.status()
            assertTrue(st.ok)
            val summary = OmniDesk.formatStatus(st.json()!!)
            assertTrue(summary.contains("RUNNING"))
            assertTrue(summary.contains("running 1"))

            assertTrue(c.startComputer().ok)
            val stopped = c.stopComputer()
            assertTrue(stopped.ok)
            assertEquals(false, stopped.json()!!.getJSONObject("computer").getBoolean("running"))

            // Screenshot: raw JPEG bytes come back.
            val jpg = c.screenshot()
            assertNotNull(jpg)
            assertEquals(0xFF.toByte(), jpg!![0])
            assertEquals(0xD8.toByte(), jpg[1])
            assertTrue(be.screenshotCalls >= 1)

            // Sensitive task goes with approved=true and the real command in the payload.
            val created = c.createTask("shell", JSONObject().put("command", "echo hi-from-computer"), approved = true)
            assertTrue(created.ok)
            val task = created.json()!!.getJSONObject("task")
            assertEquals(42, task.getInt("id"))
            assertTrue(task.getJSONObject("payload").getString("command").contains("hi-from-computer"))
            assertEquals("Bearer $token", be.authSeen.last())

            val done = c.getTask(42)
            assertTrue(OmniDesk.formatTask(done.json()!!.getJSONObject("task")).contains("hi-from-computer"))

            val list = c.listTasks(5)
            assertTrue(OmniDesk.formatTaskList(list.json()!!.getJSONArray("tasks")).contains("#42 shell — done"))

            assertTrue(c.cancelTask(43).json()!!.getJSONObject("task").getString("status") == "cancelled")

            // Every request carried the Bearer token and no URL is baked into the client.
            assertTrue(be.requests.contains("POST /api/computer/start"))
            assertTrue(be.requests.contains("POST /api/tasks"))
            assertTrue(be.requests.contains("GET /api/computer/screenshot"))
            assertTrue(be.authSeen.all { it == "Bearer $token" })
        } finally {
            be.close()
        }
    }

    @Test fun wrongTokenAndUnreachableServerGiveHonestErrors() {
        val be = MiniBackend("right-token")
        try {
            val bad = OmniDeskClient("http://127.0.0.1:${be.port}", "wrong-token")
            val r = bad.status()
            assertFalse(r.ok)
            assertEquals(401, r.code)
            val e = r.errorText()
            assertTrue(e.contains("401"))
            assertTrue(e.contains("token", ignoreCase = true))
            // Screenshot failure is null, never fake bytes.
            assertNull(bad.screenshot())
            // A non-JSON body on error must not crash.
            assertTrue(bad.getTask(42).errorText().contains("401"))
        } finally {
            be.close()
        }
        // Closed port: network error text, not a fake success.
        val dead = OmniDeskClient("http://127.0.0.1:${be.port}", "right-token")
        val r = dead.status()
        assertFalse(r.ok)
        assertEquals(-1, r.code)
        assertTrue(r.errorText().isNotBlank())
    }

    @Test fun clientRejectsTamperedJpegAndEmptyResponses() {
        // getBytes checks the JPEG magic: any text/HTML error page is rejected.
        val be = MiniBackend("t")
        try {
            val c = OmniDeskClient("http://127.0.0.1:${be.port}", "t")
            assertNull(c.getBytes("/api/status")) // JSON is not a JPEG
            assertNull(c.getBytes("/api/missing"))
        } finally {
            be.close()
        }
    }

    // ---------- wiring guards (source checks, no Android runtime needed) ----------

    private fun src(rel: String): String {
        val candidates = listOf(File("src/main/java/com/yasin/assistant/$rel"), File("app/src/main/java/com/yasin/assistant/$rel"))
        return candidates.first { it.exists() }.readText()
    }

    @Test fun screenToolApprovalAndNavigationAreWired() {
        val tools = src("tools/Tools.kt")
        assertTrue(tools.contains("\"virtual_computer\""))
        assertTrue(tools.contains("AETHER OMNIDESK"))

        val exec = src("tools/ToolExecutor.kt")
        assertTrue(exec.contains("computerNeedsConfirm"))
        assertTrue(exec.contains("act == \"terminal\" || act == \"browser\""))
        assertTrue(exec.contains("\"virtual_computer\" -> virtualComputer(args)"))
        assertTrue(exec.contains("Virtual Computer → Terminal"))
        // The tool must read URL/token from prefs and never hardcode them.
        assertTrue(exec.contains("prefs.omniDeskUrl"))
        assertTrue(exec.contains("prefs.omniDeskToken"))
        assertTrue(exec.contains("not connected"))

        val vm = src("AppViewModel.kt")
        assertTrue(vm.contains("approveComputerAction"))
        assertTrue(vm.contains("askConfirm("))
        assertTrue(vm.contains("prefs.omniDeskUrl"))
        assertTrue(vm.contains("prefs.omniDeskToken"))

        val prefs = src("data/Prefs.kt")
        assertTrue(prefs.contains("omnidesk_url"))
        assertTrue(prefs.contains("omnidesk_token"))

        val main = src("MainActivity.kt")
        assertTrue(main.contains("showVirtual"))
        assertTrue(main.contains("VirtualComputerScreen(vm)"))
        assertTrue(main.contains("onOpenVirtual = { showVirtual = true }"))

        val agents = src("ui/AgentsScreen.kt")
        assertTrue(agents.contains("onOpenVirtual: () -> Unit = {}"))
        assertTrue(agents.contains("Open Virtual Computer"))

        val settings = src("ui/SettingsScreen.kt")
        assertTrue(settings.contains("onOpenVirtual: () -> Unit = {}"))

        val screen = src("ui/VirtualComputerScreen.kt")
        assertTrue(screen.contains("approveComputerAction"))
        assertTrue(screen.contains("c.screenshot()"))
        assertTrue(screen.contains("Start Computer"))
        assertTrue(screen.contains("Stop Computer"))
        assertTrue(screen.contains("formatTask"))
        assertTrue(screen.contains("OutlinedTextField"))
    }

    @Test fun noHardcodedIpOrUrlInOmniDeskAndroidCode() {
        val ip = Regex("\\b\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\b")
        for (rel in listOf("net/OmniDesk.kt", "ui/VirtualComputerScreen.kt", "tools/ToolExecutor.kt", "AppViewModel.kt")) {
            val text = src(rel)
            // Strip comments for ToolExecutor/AppViewModel? Keep it strict for the new OMNIDESK files.
            if (rel == "net/OmniDesk.kt" || rel == "ui/VirtualComputerScreen.kt") {
                assertFalse("hardcoded IP in $rel", ip.containsMatchIn(text))
            }
            // No hardcoded backend host names in the new client/screen.
            if (rel == "net/OmniDesk.kt" || rel == "ui/VirtualComputerScreen.kt") {
                assertFalse("hardcoded example.com in $rel", text.contains("example.com"))
                assertFalse("hardcoded freebuff site in $rel", text.contains("freebuff.site"))
            }
        }
    }
}
