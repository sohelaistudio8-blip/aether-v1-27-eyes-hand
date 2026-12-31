package com.yasin.assistant.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.net.OmniDesk
import com.yasin.assistant.net.OmniDeskClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * AETHER OMNIDESK — first milestone: one Jarvis virtual computer.
 * Dashboard: connection settings (URL + token, stored encrypted on the phone), start/stop,
 * live screen (JPEG frames from GET /api/computer/screenshot), task status, command box.
 * Terminal and browser commands show the existing approval card before they run.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VirtualComputerScreen(vm: AppViewModel, onBack: () -> Unit) {
    val lang = Texts.resolve(vm.language)
    val scope = rememberCoroutineScope()

    var url by remember { mutableStateOf(vm.omniDeskUrl) }
    var token by remember { mutableStateOf(vm.omniDeskToken) }
    var connected by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Not connected. Enter the server URL and token, then tap Connect.") }
    var running by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf(true) }
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var screenNote by remember { mutableStateOf("") }
    var tasks by remember { mutableStateOf(listOf<JSONObject>()) }
    var command by remember { mutableStateOf("") }
    var commandResult by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    // 1.25.0 live session: created on connect, heartbeated while connected, tasks belong to it.
    var sessionId by remember { mutableStateOf("") }
    var sessionStatus by remember { mutableStateOf("") }

    // Uses the values currently typed on this screen (already validated and saved on Connect).
    fun makeClient(): OmniDeskClient? {
        val err = OmniDesk.validateConnection(url, token)
        if (err != null) return null
        return OmniDeskClient(OmniDesk.normalizeBase(url), token.trim())
    }

    suspend fun syncSession(c: OmniDeskClient) {
        if (sessionId.isBlank()) {
            val r = withContext(Dispatchers.IO) { c.createSession("jarvis") }
            val s = r.json()?.optJSONObject("session")
            if (r.ok && s != null) {
                sessionId = s.optString("id", "")
                sessionStatus = s.optString("status", "running")
            } else {
                sessionStatus = "Session could not be created: ${r.errorText()}"
            }
            return
        }
        val r = withContext(Dispatchers.IO) { c.heartbeatSession(sessionId) }
        val s = r.json()?.optJSONObject("session")
        if (r.ok && s != null) {
            sessionStatus = s.optString("status", sessionStatus)
        } else if (r.code == 404 || r.code == 409) {
            // Reconnection: an ended session is never shown as live; a new one is made on the next pull.
            sessionStatus = "Session ended (${r.errorText()}). A new session will be created on the next refresh."
            sessionId = ""
        } else {
            sessionStatus = "Session check failed: ${r.errorText()}"
        }
    }

    suspend fun pullStatus(c: OmniDeskClient) {
        val r = withContext(Dispatchers.IO) { c.status() }
        val j = r.json()
        if (r.ok && j != null) {
            statusText = OmniDesk.formatStatus(j)
            running = j.optJSONObject("computer")?.optBoolean("running", false) ?: false
            connected = true
            syncSession(c)
            val t = withContext(Dispatchers.IO) { c.listTasks(10) }
            val arr: JSONArray? = t.json()?.optJSONArray("tasks")
            if (t.ok && arr != null) {
                val list = ArrayList<JSONObject>()
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(it) }
                tasks = list
            }
        } else {
            connected = false
            running = false
            statusText = "Cannot reach the virtual computer backend: ${r.errorText()}"
        }
    }

    suspend fun applyComputerAction(start: Boolean) {
        val c = makeClient()
        if (c == null) {
            statusText = "Not connected: " + (OmniDesk.validateConnection(url, token) ?: "missing settings")
            return
        }
        busy = true
        val r = withContext(Dispatchers.IO) { if (start) c.startComputer() else c.stopComputer() }
        val j = r.json()
        if (r.ok && j != null) {
            statusText = if (start) "Start requested." else "Stop requested."
            pullStatus(c)
        } else {
            statusText = (if (start) "Start failed: " else "Stop failed: ") + r.errorText()
            pullStatus(c)
        }
        busy = false
    }

    // Poll status + tasks while connected.
    LaunchedEffect(connected, tick) {
        if (!connected) return@LaunchedEffect
        while (connected) {
            val c = makeClient() ?: break
            pullStatus(c)
            delay(4000)
        }
    }

    // Live screen: JPEG frames from the backend. Stops automatically when the screen is left.
    LaunchedEffect(connected, running, live) {
        if (!live) return@LaunchedEffect
        while (connected) {
            if (running) {
                val c = makeClient()
                if (c != null) {
                    val bytes = withContext(Dispatchers.IO) { c.screenshot() }
                    if (bytes != null) {
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) {
                            shot = bmp
                            screenNote = ""
                        } else {
                            screenNote = "Frame received but could not be decoded (${bytes.size} bytes)."
                        }
                    } else {
                        screenNote = "No frame: the computer may be stopped, starting, or the connection dropped."
                    }
                }
            } else {
                shot = null
                screenNote = "Virtual computer is stopped. Tap Start Computer to see the live screen."
            }
            delay(1200)
        }
    }

    fun sendCommand() {
        val cmd = command.trim()
        if (cmd.isEmpty()) return
        scope.launch {
            busy = true
            commandResult = ""
            // Sensitive action: the existing approval card is shown first. Nothing runs without a yes.
            val ok = vm.approveComputerAction("terminal", "Virtual Computer → Terminal\n$cmd")
            if (!ok) {
                commandResult = "Cancelled or expired. Nothing was sent to the virtual computer."
                busy = false
                return@launch
            }
            val c = makeClient()
            if (c == null) {
                commandResult = "Not connected: " + (OmniDesk.validateConnection(url, token) ?: "missing settings")
                busy = false
                return@launch
            }
            val created = withContext(Dispatchers.IO) {
                c.createTask("shell", JSONObject().put("command", cmd), approved = true, sessionId = sessionId)
            }
            val task = created.json()?.optJSONObject("task")
            if (!created.ok || task == null) {
                commandResult = "Could not send the command: ${created.errorText()}"
                busy = false
                return@launch
            }
            val id = task.optInt("id", 0)
            commandResult = "Task #$id sent. Waiting for the result..."
            var finalTask: JSONObject = task
            var waited = 0
            while (waited < 40_000) {
                delay(900)
                waited += 900
                val r = withContext(Dispatchers.IO) { c.getTask(id) }
                val t = r.json()?.optJSONObject("task") ?: continue
                finalTask = t
                val st = t.optString("status")
                if (st != "queued" && st != "running" && st != "awaiting_approval") break
            }
            commandResult = OmniDesk.formatTask(finalTask)
            command = ""
            val c2 = makeClient()
            if (c2 != null) pullStatus(c2)
            busy = false
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        tr(lang, "Virtual Computer", "ভার্চুয়াল কম্পিউটার"),
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(tr(lang, "Back", "ফিরুন")) }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---------- connection settings ----------
            GlowCard {
                Text(
                    tr(lang, "Connection (OMNIDESK backend)", "সংযোগ (OMNIDESK ব্যাকএন্ড)"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    tr(
                        lang,
                        "Server URL and token are stored only on this phone. Local network addresses may use http; public servers must use https.",
                        "সার্ভার URL আর টোকেন শুধু এই ফোনে সেভ থাকে। লোকাল নেটওয়ার্কে http চলবে; পাবলিক সার্ভারে অবশ্যই https লাগবে।"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text(tr(lang, "Server URL", "সার্ভার URL")) },
                    placeholder = { Text("http://your-server:8000") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = token, onValueChange = { token = it },
                    label = { Text(tr(lang, "Token", "টোকেন")) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = {
                        val err = OmniDesk.validateConnection(url, token)
                        if (err != null) {
                            connected = false
                            statusText = err
                        } else {
                            vm.omniDeskUrl = OmniDesk.normalizeBase(url)
                            vm.omniDeskToken = token.trim()
                            url = OmniDesk.normalizeBase(url)
                            busy = true
                            scope.launch {
                                val c = makeClient()
                                if (c != null) pullStatus(c) else connected = false
                                busy = false
                            }
                        }
                    }, enabled = !busy) {
                        Text(tr(lang, "Save & Connect", "সেভ ও সংযোগ"))
                    }
                    TextButton(onClick = {
                        scope.launch {
                            val c = makeClient()
                            if (c != null) pullStatus(c)
                        }
                    }) { Text(tr(lang, "Refresh", "রিফ্রেশ")) }
                }
                Spacer(Modifier.height(6.dp))
                Text(statusText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // ---------- computer control ----------
            GlowCard {
                Text(
                    tr(lang, "Computer", "কম্পিউটার"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    if (running) tr(lang, "State: running on the backend container. Tasks keep running there even when AETHER is closed.", "অবস্থা: ব্যাকএন্ড কন্টেইনারে চলছে। AETHER বন্ধ থাকলেও কাজ ওখানে চলতে থাকে।")
                    else tr(lang, "State: stopped. Start it to open the XFCE desktop (Xvfb + x11vnc + noVNC).", "অবস্থা: বন্ধ। XFCE ডেস্কটপ (Xvfb + x11vnc + noVNC) চালু করতে Start চাপুন।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { scope.launch { applyComputerAction(true) } }, enabled = !busy && connected) {
                        Text(tr(lang, "Start Computer", "কম্পিউটার চালু"))
                    }
                    TextButton(onClick = { scope.launch { applyComputerAction(false) } }, enabled = !busy && connected) {
                        Text(tr(lang, "Stop Computer", "বন্ধ করুন"), color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (sessionId.isBlank()) tr(lang, "Session: not started yet (connect first).", "সেশন: এখনো শুরু হয়নি (আগে সংযোগ করুন)।")
                    else "Session ${sessionId.take(12)} · ${sessionStatus.uppercase()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                // 1.25.0 session control: pause/resume/stop are relayed to the real backend session.
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = connected && sessionId.isNotBlank(), onClick = {
                        scope.launch {
                            val c = makeClient() ?: return@launch
                            val r = withContext(Dispatchers.IO) { c.pauseSession(sessionId) }
                            val s = r.json()?.optJSONObject("session")
                            sessionStatus = if (r.ok && s != null) s.optString("status", "paused") else "Pause failed: ${r.errorText()}"
                        }
                    }) { Text(tr(lang, "Pause session", "সেশন থামান")) }
                    TextButton(enabled = connected && sessionId.isNotBlank(), onClick = {
                        scope.launch {
                            val c = makeClient() ?: return@launch
                            val r = withContext(Dispatchers.IO) { c.resumeSession(sessionId) }
                            val s = r.json()?.optJSONObject("session")
                            sessionStatus = if (r.ok && s != null) s.optString("status", "running") else "Resume failed: ${r.errorText()}"
                        }
                    }) { Text(tr(lang, "Resume", "চালু করুন")) }
                    TextButton(enabled = connected && sessionId.isNotBlank(), onClick = {
                        scope.launch {
                            val c = makeClient() ?: return@launch
                            val r = withContext(Dispatchers.IO) { c.stopSession(sessionId) }
                            val s = r.json()?.optJSONObject("session")
                            sessionStatus = if (r.ok && s != null) s.optString("status", "stopped") else "Stop failed: ${r.errorText()}"
                            sessionId = ""
                        }
                    }) { Text(tr(lang, "Stop session", "সেশন বন্ধ"), color = MaterialTheme.colorScheme.error) }
                }
            }

            // ---------- live screen ----------
            GlowCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        tr(lang, "Live screen", "লাইভ স্ক্রিন"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(lang, "Live", "লাইভ"), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = live, onCheckedChange = { live = it })
                    }
                }
                val bmp = shot
                if (bmp != null && live) {
                    Surface(color = Color(0xFF000000), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Virtual computer screen",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)
                        )
                    }
                } else {
                    Text(
                        screenNote.ifBlank { tr(lang, "No screen yet. Connect and start the computer.", "এখনো কোনো স্ক্রিন নেই। সংযোগ করে কম্পিউটার চালু করুন।") },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (screenNote.isNotBlank() && bmp != null) {
                    Text(screenNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // ---------- command box ----------
            GlowCard {
                Text(
                    tr(lang, "Send a command", "কমান্ড পাঠান"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    tr(
                        lang,
                        "Runs as a real shell command inside the computer's /workspace. The approval card is shown first; the real output or error comes back here.",
                        "কম্পিউটারের /workspace-এ আসল শেল কমান্ড হিসেবে চলে। আগে approval card দেখানো হয়; আসল আউটপুট বা এরর এখানে ফেরত আসে।"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = command, onValueChange = { command = it },
                    label = { Text(tr(lang, "Terminal command", "টার্মিনাল কমান্ড")) },
                    placeholder = { Text("ls -la") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { sendCommand() }, enabled = !busy && connected && command.isNotBlank()) {
                        Text(tr(lang, "Send", "পাঠান"))
                    }
                }
                if (commandResult.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(commandResult, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // ---------- task status ----------
            GlowCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        tr(lang, "Task status", "কাজের অবস্থা"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(onClick = {
                        tick += 1
                        scope.launch {
                            val c = makeClient()
                            if (c != null) pullStatus(c)
                        }
                    }) { Text(tr(lang, "Refresh", "রিফ্রেশ")) }
                }
                if (tasks.isEmpty()) {
                    Text(
                        tr(lang, "No tasks yet. Chat/voice commands sent to the virtual computer also appear here.", "এখনো কোনো কাজ নেই। চ্যাট/ভয়েস থেকে পাঠানো কমান্ডও এখানে দেখা যাবে।"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    tasks.forEach { t ->
                        val status = t.optString("status", "?")
                        val err = t.optString("error", "")
                        Surface(color = Color(0xFF141C33), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Column(Modifier.padding(10.dp)) {
                                Text(
                                    "#${t.optInt("id", 0)} · ${t.optString("kind", "?")} · ${status.uppercase()}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                )
                                if (err.isNotBlank()) {
                                    Text(err.take(300), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                val st = OmniDesk.formatTask(t)
                                if (status == "done") {
                                    Text(st.take(400), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            Text(
                tr(
                    lang,
                    "OMNIDESK 1.25.0: one Jarvis virtual computer with live sessions (create, status, pause, resume, stop, logs) and isolated workspaces/browser contexts for the 8 agents. Every agent shares this one computer; an isolated workspace is not a separate machine. Separate computers per agent are a later stage.",
                    "OMNIDESK ১.২৫.০: Jarvis-এর একটাই ভার্চুয়াল কম্পিউটার, লাইভ সেশনসহ (তৈরি, অবস্থা, থামানো, চালু, বন্ধ, লগ) আর ৮ এজেন্টের আলাদা ওয়ার্কস্পেস ও ব্রাউজার কনটেক্সট। সব এজেন্ট এই একটাই কম্পিউটার শেয়ার করে; আলাদা ওয়ার্কস্পেস মানে আলাদা মেশিন নয়। এজেন্টপ্রতি আলাদা কম্পিউটার পরের ধাপে আসবে।"
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
