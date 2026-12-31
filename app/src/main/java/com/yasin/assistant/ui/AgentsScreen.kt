package com.yasin.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.window.Dialog
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.data.Agent
import com.yasin.assistant.data.Client
import com.yasin.assistant.data.DailyEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentsScreen(vm: AppViewModel, onOpenChat: () -> Unit, onOpenVirtual: () -> Unit = {}) {
    val lang = Texts.resolve(vm.language)
    var edit by remember { mutableStateOf<Agent?>(null) }
    var creating by remember { mutableStateOf(false) }
    var runTarget by remember { mutableStateOf<Agent?>(null) }
    var memAgent by remember { mutableStateOf<Agent?>(null) }
    var voiceAgent by remember { mutableStateOf<Agent?>(null) }
    var activityAgent by remember { mutableStateOf<Agent?>(null) }
    var viewSuggestion by remember { mutableStateOf<Agent?>(null) }
    var section by remember { mutableStateOf(0) }
    var clientEdit by remember { mutableStateOf<Client?>(null) }
    var clientNew by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AetherLogo(28.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            tr(lang, "Agents", "এজেন্ট টিম"),
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (section == 0) {
                    Button(onClick = { section = 0 }) { Text(tr(lang, "Agents", "এজেন্ট")) }
                    TextButton(onClick = { section = 1 }) { Text(tr(lang, "Clients", "ক্লায়েন্ট")) }
                } else {
                    TextButton(onClick = { section = 0 }) { Text(tr(lang, "Agents", "এজেন্ট")) }
                    Button(onClick = { section = 1 }) { Text(tr(lang, "Clients", "ক্লায়েন্ট")) }
                }
            }
            if (section == 0) {
                // 1.24.0: central orchestrator monitor — who is working, what finished, what failed.
                AgentActivityCard(vm, lang)
                // OMNIDESK (first milestone): entry to the Virtual Computer dashboard; old navigation untouched.
                Appear(0) {
                    GlowCard {
                        Text(
                            tr(lang, "Virtual Computer (OMNIDESK)", "ভার্চুয়াল কম্পিউটার (OMNIDESK)"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            tr(
                                lang,
                                "One real Jarvis virtual computer: live screen, tasks, terminal and browser. Terminal and browser actions still ask your approval first; tasks keep running on the backend when the app is closed.",
                                "Jarvis-এর একটা আসল ভার্চুয়াল কম্পিউটার: লাইভ স্ক্রিন, কাজ, টার্মিনাল আর ব্রাউজার। টার্মিনাল ও ব্রাউজারের কাজ আগের মতোই আপনার অনুমতি নেবে; অ্যাপ বন্ধ থাকলেও কাজ ব্যাকএন্ডে চলতে থাকে।"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = onOpenVirtual) {
                            Text(tr(lang, "Open Virtual Computer", "ভার্চুয়াল কম্পিউটার খুলুন"))
                        }
                    }
                }
                Appear(0) {
                    GlowCard {
                        Text(
                            tr(lang, "Agent team", "এজেন্ট টিম"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            tr(
                                lang,
                                "Run an agent now, or ask AETHER in chat: \"Create an agent that does ...\". AETHER designs it and asks your approval to save it.",
                                "এখনই কোনো এজেন্ট চালান, অথবা চ্যাটে AETHER-কে বলুন: \"এমন একটা এজেন্ট বানাও যে ...\"। AETHER সেটা সাজিয়ে আপনার অনুমতি নিয়ে সেভ করবে।"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = { creating = true }) {
                            Text(tr(lang, "New agent", "নতুন এজেন্ট"))
                        }
                    }
                }
                val waiting = vm.suggestions.toList()
                if (waiting.isNotEmpty()) {
                    Appear(1) {
                        GlowCard {
                            Text(
                                tr(lang, "Instruction updates waiting for your yes", "নির্দেশনা আপডেট আপনার সিদ্ধান্তের অপেক্ষায়"),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                tr(lang, "An agent suggested a change to its own instructions after a task. Nothing changes until you accept. Accept applies it; Reject keeps the current instructions.", "কোনো কাজের পর একটি এজেন্ট তার নিজের নির্দেশনা বদলানোর প্রস্তাব দিয়েছে। আপনি মেনে না নিলে কিছুই বদলায় না। Accept নিলে প্রস্তাবটি বসে; Reject নিলে আগের নির্দেশনা থাকে।"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            waiting.forEach { s ->
                                val a = vm.agents.firstOrNull { it.id == s.agentId }
                                if (a != null) {
                                    Surface(color = Color(0xFF141C33), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(a.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                            Text(tr(lang, "Reason: ", "কারণ: ") + s.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                                TextButton(onClick = { viewSuggestion = a }) { Text(tr(lang, "View", "দেখুন")) }
                                                Button(onClick = { vm.acceptSuggestion(a.id) }) { Text(tr(lang, "Accept", "মেনে নিন")) }
                                                TextButton(onClick = { vm.rejectSuggestion(a.id) }) { Text(tr(lang, "Reject", "বাতিল করুন"), color = MaterialTheme.colorScheme.error) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                // Starred agents show first; the rest keep their order.
                val list = vm.agents.sortedByDescending { it.favorite }
                list.forEachIndexed { index, agent ->
                    Appear(index + 2) {
                        AgentCard(
                            vm = vm,
                            agent = agent,
                            lang = lang,
                            hasSuggestion = vm.suggestions.any { it.agentId == agent.id },
                            onRun = { runTarget = agent },
                            onEdit = { edit = agent },
                            onMemory = { memAgent = agent },
                            onVoice = { voiceAgent = agent },
                            onActivity = { activityAgent = agent },
                            onFavorite = { vm.saveAgent(agent.copy(favorite = !agent.favorite)) },
                            onDelete = { vm.deleteAgent(agent.id) }
                        )
                    }
                }
                // 1.19: lessons store: learned skills/corrections, on/off for tips, remove and reset.
                Appear(list.size + 3) {
                    GlowCard {
                        Text(
                            tr(lang, "Lessons AETHER remembers", "AETHER যে শিক্ষা মনে রাখে"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            tr(
                                lang,
                                "Skills and corrections saved on this phone. In chat say \"ei jinis mone rakho\", or approve the confirmation card. The next replies and agent runs read them. Nothing changes your instructions without your yes.",
                                "এই ফোনে সেভ করা স্কিল ও সংশোধন। চ্যাটে \"ei jinis mone rakho\" বলুন, অথবা কনফার্ম কার্ড মেনে নিন। পরের উত্তর ও এজেন্ট কাজ এগুলো পড়ে। আপনার সম্মতি ছাড়া নির্দেশনা বদলায় না।"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                tr(lang, "Learn-while-chatting tips", "চ্যাটের সাথে সাথে নতুন জিনিস শেখানো"),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(checked = vm.teachEnabled, onCheckedChange = { vm.toggleTeaching(it) })
                        }
                        val ls = vm.lessons
                        if (ls.isEmpty()) {
                            Text(
                                tr(lang, "No lessons saved yet.", "এখনো কোনো শিক্ষা সেভ হয়নি।"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        ls.forEach { l ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    com.yasin.assistant.util.LessonRules.describe(
                                        com.yasin.assistant.util.LessonRules.Lesson(l.id, l.agentId, l.text, l.source, l.at)
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { vm.deleteLesson(l.id) }) {
                                    Text(tr(lang, "Remove", "মুছুন"), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        if (ls.isNotEmpty()) {
                            TextButton(onClick = { vm.clearLessons() }) {
                                Text(tr(lang, "Reset all lessons", "সব শিক্ষা রিসেট করুন"), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            } else {
                Appear(0) {
                    GlowCard {
                        Text(
                            tr(lang, "Clients", "ক্লায়েন্ট"),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            tr(
                                lang,
                                "Every client with platform, status, notes and next follow-up date. Follow-ups post a notification when due; tap it to open the draft message. The Client Manager agent runs the full pipeline from first message to paid.",
                                "প্রতিটি ক্লায়েন্টের প্ল্যাটফর্ম, অবস্থা, নোট আর পরের ফলো-আপ তারিখ। সময় হলে ফলো-আপের নোটিফিকেশন আসে; ট্যাপ করলে ড্রাফট মেসেজ খুলে যায়। Client Manager এজেন্ট প্রথম মেসেজ থেকে পেমেন্ট পর্যন্ত পুরো ধাপ চালায়।"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { clientNew = true }) { Text(tr(lang, "New client", "নতুন ক্লায়েন্ট")) }
                            TextButton(onClick = {
                                runTarget = vm.agents.firstOrNull { it.id == "client_manager" } ?: vm.agents.firstOrNull()
                            }) { Text(tr(lang, "Run Client Manager", "Client Manager চালান")) }
                        }
                    }
                }
                val cl = vm.clients.toList()
                if (cl.isEmpty()) {
                    Appear(1) {
                        Text(
                            tr(lang, "No clients yet. Add one by hand, or tell AETHER: \"new client Rahim, WhatsApp, needs a logo\".", "এখনো কোনো ক্লায়েন্ট নেই। হাতে যোগ করুন, অথবা AETHER-কে বলুন: \"নতুন ক্লায়েন্ট রহিম, WhatsApp, লোগো লাগবে\"।"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                cl.forEachIndexed { index, c ->
                    Appear(index + 1) {
                        ClientCard(
                            client = c,
                            lang = lang,
                            onEdit = { clientEdit = c },
                            onDraft = {
                                vm.openClientDraft(c.id)
                                onOpenChat()
                            }
                        )
                    }
                }
            }
        }
    }

    if (clientNew) {
        ClientEditDialog(
            base = null,
            lang = lang,
            onDismiss = { clientNew = false },
            onSave = { vm.saveClient(it); clientNew = false },
            onDelete = null
        )
    }
    clientEdit?.let { c ->
        ClientEditDialog(
            base = c,
            lang = lang,
            onDismiss = { clientEdit = null },
            onSave = { vm.saveClient(it); clientEdit = null },
            onDelete = {
                vm.deleteClient(c.id)
                clientEdit = null
            }
        )
    }

    if (creating) {
        AgentEditDialog(
            base = null,
            lang = lang,
            recent = emptyList(),
            onDismiss = { creating = false },
            onSave = { vm.saveAgent(it); creating = false }
        )
    }
    edit?.let { a ->
        AgentEditDialog(
            base = a,
            lang = lang,
            recent = vm.agentActivity(a),
            onDismiss = { edit = null },
            onSave = { vm.saveAgent(it); edit = null },
            onReset = if (a.builtin) ({
                vm.resetAgentToDefault(a.id)
                edit = null
            }) else null
        )
    }
    voiceAgent?.let { a ->
        VoicePickerDialog(vm, lang, tr(lang, "${a.name} voice", "${a.name}-এর ভয়েস"), vm.agentVoiceKey(a.id)) { voiceAgent = null }
    }
    viewSuggestion?.let { a ->
        val s = vm.suggestions.firstOrNull { it.agentId == a.id }
        if (s != null) {
            SuggestionDialog(
                agent = a,
                lang = lang,
                reason = s.reason,
                suggested = s.text,
                onAccept = { vm.acceptSuggestion(a.id); viewSuggestion = null },
                onReject = { vm.rejectSuggestion(a.id); viewSuggestion = null },
                onDismiss = { viewSuggestion = null }
            )
        }
    }
    runTarget?.let { a ->
        RunAgentDialog(
            agent = a,
            lang = lang,
            onDismiss = { runTarget = null },
            onStart = { task ->
                runTarget = null
                vm.runAgentNow(a, task)
                onOpenChat()
            }
        )
    }
    memAgent?.let { a ->
        MemoryDialog(agent = a, lang = lang, notes = vm.memoryOf(a.id), onReset = { vm.resetMemory(a.id) }, onDismiss = { memAgent = null })
    }
    activityAgent?.let { a ->
        AgentActivityDialog(agent = a, lang = lang, entries = vm.agentActivity(a), tasks = vm.tasksForAgent(a.id, a.name), onDismiss = { activityAgent = null })
    }
}

/** Real logged work of one agent from the last 3 days, plus the lessons it saved. */
@Composable
private fun AgentActivityDialog(agent: Agent, lang: String, entries: List<DailyEntry>, tasks: List<com.yasin.assistant.data.history.AgentTaskEntity> = emptyList(), onDismiss: () -> Unit) {
    val fmt = remember { SimpleDateFormat("d MMM, HH:mm", Locale.ENGLISH) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF0A1020), modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    tr(lang, "${agent.name} activity", "${agent.name}-এর কাজের লগ"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    tr(lang, "Real work this agent logged on this phone in the last 3 days. Newest is at the bottom.", "গত ৩ দিনে এই ফোনে এই এজেন্ট যে আসল কাজ লগ করেছে। নতুনটা নিচে।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (entries.isEmpty()) {
                    Text(
                        tr(lang, "No logged work yet. Tap Run on the agent card, or wait for its schedule.", "এখনো কোনো কাজের লগ নেই। এজেন্ট কার্ডে Run চাপুন, বা সময়সূচির জন্য অপেক্ষা করুন।"),
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    entries.reversed().forEach { e ->
                        Surface(color = Color(0xFF141C33), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp)) {
                                Text(fmt.format(Date(e.at)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(e.summary, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                // 1.19: saved agent tasks from Room (kept after a restart).
                if (tasks.isNotEmpty()) {
                    Text(
                        tr(lang, "Saved runs on this phone", "এই ফোনে সেভ করা কাজ"),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    tasks.take(8).forEach { t ->
                        Surface(color = Color(0xFF141C33), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp)) {
                                Text(fmt.format(Date(t.at)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(t.summary, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(onClick = onDismiss) { Text(tr(lang, "Close", "বন্ধ")) }
                }
            }
        }
    }
}

@Composable
private fun MemoryDialog(agent: Agent, lang: String, notes: List<String>, onReset: () -> Unit, onDismiss: () -> Unit) {
    var current by remember { mutableStateOf(notes) }
    var confirmReset by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF0A1020), modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(tr(lang, "${agent.name} memory", "${agent.name}-এর স্মৃতি"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                Text(
                    tr(lang, "Short lessons this agent saved during past runs. The next run reads them first.", "আগের কাজ থেকে এই এজেন্ট যে ছোট শিক্ষা সেভ করেছে। পরেরবার কাজ শুরুর আগে এগুলো পড়ে।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (current.isEmpty()) {
                    Text(tr(lang, "No notes yet.", "এখনো কোনো নোট নেই।"), style = MaterialTheme.typography.bodyMedium)
                } else {
                    current.forEachIndexed { i, n -> Text("${i + 1}. $n", style = MaterialTheme.typography.bodySmall) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (current.isNotEmpty()) {
                        TextButton(onClick = {
                            if (confirmReset) { onReset(); current = emptyList(); confirmReset = false } else confirmReset = true
                        }) {
                            Text(
                                if (confirmReset) tr(lang, "Tap again to reset", "মুছতে আবার চাপুন") else tr(lang, "Reset memory", "স্মৃতি মুছুন"),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    Button(onClick = onDismiss) { Text(tr(lang, "Close", "বন্ধ")) }
                }
            }
        }
    }
}

@Composable
private fun SuggestionDialog(
    agent: Agent,
    lang: String,
    reason: String,
    suggested: String,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF0A1020), modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    tr(lang, "${agent.name}: suggested instructions", "${agent.name}: প্রস্তাবিত নির্দেশনা"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(tr(lang, "Reason", "কারণ"), style = MaterialTheme.typography.titleSmall)
                Text(reason, style = MaterialTheme.typography.bodySmall)
                Text(tr(lang, "Suggested new instructions", "প্রস্তাবিত নতুন নির্দেশনা"), style = MaterialTheme.typography.titleSmall)
                Surface(color = Color(0xFF141C33), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(suggested, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                }
                Text(tr(lang, "Current instructions (replaced if you accept)", "এখনকার নির্দেশনা (মেনে নিলে বদলে যাবে)"), style = MaterialTheme.typography.titleSmall)
                Text(agent.instruction, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(tr(lang, "Close", "বন্ধ")) }
                    TextButton(onClick = onReject) { Text(tr(lang, "Reject", "বাতিল করুন"), color = MaterialTheme.colorScheme.error) }
                    Button(onClick = onAccept) { Text(tr(lang, "Accept", "মেনে নিন")) }
                }
            }
        }
    }
}

@Composable
private fun AgentCard(
    vm: AppViewModel,
    agent: Agent,
    lang: String,
    hasSuggestion: Boolean,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onMemory: () -> Unit,
    onVoice: () -> Unit,
    onActivity: () -> Unit,
    onFavorite: () -> Unit,
    onDelete: () -> Unit
) {
    GlowCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (agent.favorite) "★ " + agent.name else agent.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            if (hasSuggestion) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        tr(lang, "Update ready", "আপডেট অপেক্ষায়"),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            if (!agent.enabled) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        tr(lang, "Off", "বন্ধ"),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            if (agent.builtin) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        tr(lang, "Built-in", "বিল্ট-ইন"),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Text(agent.role, style = MaterialTheme.typography.bodyMedium)
        if (agent.preferredApp.isNotBlank()) {
            Text(
                tr(lang, "App: ", "অ্যাপ: ") + agent.preferredApp,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Text(
            agent.instruction,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3
        )
        Text(
            if (agent.scheduleMinutes > 0) tr(lang, "Scheduled: every ${agent.scheduleMinutes} min", "সময়সূচি: প্রতি ${agent.scheduleMinutes} মিনিটে")
            else tr(lang, "On demand", "দরকারে চালান"),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.secondary
        )
        Text(
            tr(lang, "Voice: ", "ভয়েস: ") + voiceSummary(vm, lang, vm.agentVoiceKey(agent.id)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (agent.autoReply && agent.contactName.isNotBlank()) {
            Text(
                tr(lang, "Auto-reply ON for ${agent.contactName}", "অটো-রিপ্লাই চালু: ${agent.contactName}") + (if (agent.contactApp.isNotBlank()) " (${agent.contactApp})" else ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onRun, enabled = agent.enabled) { Text(tr(lang, "Run", "চালান")) }
            TextButton(onClick = onEdit) { Text(tr(lang, "Edit", "বদলান")) }
            TextButton(onClick = onMemory) { Text(tr(lang, "Lessons", "শিক্ষা")) }
            TextButton(onClick = onVoice) { Text(tr(lang, "Voice", "ভয়েস")) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onActivity) { Text(tr(lang, "Activity", "কাজের লগ")) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onFavorite) {
                Text(if (agent.favorite) tr(lang, "★ Starred", "★ তারকা") else tr(lang, "☆ Star", "☆ তারকা দিন"))
            }
            if (!agent.builtin) {
                TextButton(onClick = onDelete) {
                    Text(tr(lang, "Delete", "মুছুন"), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun AgentEditDialog(base: Agent?, lang: String, recent: List<DailyEntry> = emptyList(), onDismiss: () -> Unit, onSave: (Agent) -> Unit, onReset: (() -> Unit)? = null) {
    var name by remember { mutableStateOf(base?.name ?: "") }
    var role by remember { mutableStateOf(base?.role ?: "") }
    var instruction by remember { mutableStateOf(base?.instruction ?: "") }
    var schedule by remember { mutableStateOf((base?.scheduleMinutes ?: 0).let { if (it > 0) it.toString() else "" }) }
    var contactName by remember { mutableStateOf(base?.contactName ?: "") }
    var contactApp by remember { mutableStateOf(base?.contactApp ?: "") }
    var autoReply by remember { mutableStateOf(base?.autoReply ?: false) }
    var preferredApp by remember { mutableStateOf(base?.preferredApp ?: "") }
    var enabled by remember { mutableStateOf(base?.enabled ?: true) }
    var confirmReset by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("d MMM, HH:mm", Locale.ENGLISH) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF0A1020), modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    if (base == null) tr(lang, "New agent", "নতুন এজেন্ট") else tr(lang, "Edit agent", "এজেন্ট বদলান"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                if (base == null) {
                    Text(tr(lang, "Start from a template (you can edit everything before saving):", "টেমপ্লেট থেকে শুরু করুন (সেভের আগে সব বদলাতে পারবেন):"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            val m = com.yasin.assistant.data.AgentStore.templateMarketing(tr(lang, "Marketing", "মার্কেটিং"))
                            name = m.name; role = m.role; instruction = m.instruction
                        }) { Text(tr(lang, "Marketing template", "মার্কেটিং টেমপ্লেট")) }
                        TextButton(onClick = {
                            val c = com.yasin.assistant.data.AgentStore.templateCoding(tr(lang, "Coder", "কোডার"))
                            name = c.name; role = c.role; instruction = c.instruction
                        }) { Text(tr(lang, "Coding template", "কোডিং টেমপ্লেট")) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            val w = com.yasin.assistant.data.AgentStore.templateWeb(tr(lang, "Web Builder", "ওয়েব বিল্ডার"))
                            name = w.name; role = w.role; instruction = w.instruction
                        }) { Text(tr(lang, "Website template", "ওয়েবসাইট টেমপ্লেট")) }
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(tr(lang, "Name", "নাম")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = role, onValueChange = { role = it }, label = { Text(tr(lang, "Role (purpose in a few words)", "ভূমিকা (কাজের উদ্দেশ্য কয়েক শব্দে)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr(lang, "Agent on", "এজেন্ট চালু"), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    androidx.compose.material3.Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Text(
                    tr(lang, "Off keeps the agent saved, but its schedule and auto-reply do not run. You can turn it on again any time.", "বন্ধ রাখলে এজেন্ট সেভ থাকে, কিন্তু তার সময়সূচি আর অটো-রিপ্লাই চলে না। যেকোনো সময় আবার চালু করতে পারেন।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(value = preferredApp, onValueChange = { preferredApp = it }, label = { Text(tr(lang, "App for this agent (tiktok, whatsapp, gmail...)", "এই এজেন্টের অ্যাপ (tiktok, whatsapp, gmail...)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(
                    tr(lang, "The agent opens this app first for its work. A TikTok agent opens TikTok, not another app. Empty means any app.", "এজেন্ট তার কাজের জন্য আগে এই অ্যাপটা খোলে। TikTok এজেন্ট TikTok খোলে, অন্য অ্যাপ নয়। খালি রাখলে যেকোনো অ্যাপ।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("tiktok", "whatsapp", "messenger", "instagram").forEach { appName ->
                        TextButton(onClick = { preferredApp = appName }) { Text(appName, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("facebook", "youtube", "gmail", "linkedin").forEach { appName ->
                        TextButton(onClick = { preferredApp = appName }) { Text(appName, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                OutlinedTextField(value = instruction, onValueChange = { instruction = it }, label = { Text(tr(lang, "Instructions (what it does and how it talks)", "নির্দেশনা (কী করে আর কীভাবে কথা বলে)")) }, minLines = 3, modifier = Modifier.fillMaxWidth())
                if (base != null) {
                    Text(tr(lang, "Logged activity (last 3 days)", "কাজের লগ (গত ৩ দিন)"), style = MaterialTheme.typography.titleSmall)
                    if (recent.isEmpty()) {
                        Text(tr(lang, "No logged work yet.", "এখনো কোনো কাজের লগ নেই।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            recent.reversed().take(5).forEach { e ->
                                Text(
                                    "• " + fmt.format(Date(e.at)) + " — " + e.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(tr(lang, "The full log is under Activity on the agent card.", "পুরো লগ এজেন্ট কার্ডের Activity-তে আছে।"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    tr(
                        lang,
                        "Per-contact auto-reply: when this person sends a message, the agent reads it and replies as you in the assigned app, by itself, and logs what it did. Needs notification access (Settings > Phone setup > Notification access).",
                        "নির্দিষ্ট ব্যক্তির অটো-রিপ্লাই: এই মানুষটি মেসেজ পাঠালে এজেন্ট নিজেই সেটি পড়ে আপনার হয়ে নির্ধারিত অ্যাপে উত্তর দেয় আর কী করল তা লগ করে। নোটিফিকেশন অ্যাক্সেস লাগে (সেটিংস > ফোন সেটআপ > নোটিফিকেশন অ্যাক্সেস)।"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(value = contactName, onValueChange = { contactName = it }, label = { Text(tr(lang, "Auto-reply contact name (exact chat name)", "অটো-রিপ্লাই কন্টাক্টের নাম (চ্যাটে যেভাবে দেখায়)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = contactApp, onValueChange = { contactApp = it }, label = { Text(tr(lang, "Auto-reply app (tiktok, whatsapp, messenger...)", "অটো-রিপ্লাই অ্যাপ (tiktok, whatsapp, messenger...)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("whatsapp", "messenger", "tiktok", "sms").forEach { appName ->
                        TextButton(onClick = { contactApp = appName }) { Text(appName, style = MaterialTheme.typography.labelSmall) }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr(lang, "Auto-reply on", "অটো-রিপ্লাই চালু"), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    androidx.compose.material3.Switch(checked = autoReply, onCheckedChange = { autoReply = it })
                }
                if (autoReply && (contactName.isBlank() || contactApp.isBlank())) {
                    Text(
                        tr(lang, "Fill both the contact name and the app, or auto-reply stays off after saving.", "কন্টাক্টের নাম আর অ্যাপ দুটোই দিন, না হলে সেভের পর অটো-রিপ্লাই বন্ধ থাকবে।"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedTextField(
                    value = schedule,
                    onValueChange = { schedule = it.filter { c -> c.isDigit() }.take(4) },
                    label = { Text(tr(lang, "Every N minutes (empty = on demand, min 15)", "প্রতি N মিনিটে (খালি = দরকারে, কমপক্ষে ১৫)")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                if (onReset != null) {
                    Text(
                        tr(lang, "Reset to default restores the original name, role and instructions, and clears this agent's lessons and any waiting suggestion.", "রিসেট করলে আগের নাম, ভূমিকা আর নির্দেশনা ফিরে আসে, আর এই এজেন্টের শিক্ষা ও অপেক্ষমাণ প্রস্তাব মুছে যায়।"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = {
                        if (confirmReset) onReset() else confirmReset = true
                    }) {
                        Text(
                            if (confirmReset) tr(lang, "Tap again to reset this agent", "এই এজেন্ট রিসেট করতে আবার চাপুন") else tr(lang, "Reset to default", "ডিফল্টে ফিরিয়ে নিন"),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(tr(lang, "Cancel", "বাতিল")) }
                    Spacer(Modifier.height(0.dp))
                    Button(
                        onClick = {
                            val mins = schedule.toIntOrNull() ?: 0
                            onSave(
                                Agent(
                                    id = base?.id ?: Agent.newId(),
                                    name = name.trim().ifEmpty { "Agent" },
                                    role = role.trim().ifEmpty { "Helper" },
                                    instruction = instruction.trim(),
                                    scheduleMinutes = if (mins >= 15) mins else 0,
                                    builtin = base?.builtin ?: false,
                                    favorite = base?.favorite ?: false,
                                    contactName = contactName.trim(),
                                    contactApp = contactApp.trim(),
                                    autoReply = autoReply && contactName.isNotBlank() && contactApp.isNotBlank(),
                                    preferredApp = preferredApp.trim(),
                                    enabled = enabled
                                )
                            )
                        },
                        enabled = instruction.isNotBlank() && name.isNotBlank()
                    ) { Text(tr(lang, "Save", "সেভ")) }
                }
            }
        }
    }
}

@Composable
private fun RunAgentDialog(agent: Agent, lang: String, onDismiss: () -> Unit, onStart: (String) -> Unit) {
    var task by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF0A1020), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr(lang, "Run ${agent.name}", "${agent.name}-কে চালান"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(agent.role, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = task,
                    onValueChange = { task = it },
                    label = { Text(tr(lang, "Task (optional)", "কাজ (ইচ্ছা হলে)")) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(tr(lang, "Cancel", "বাতিল")) }
                    Button(onClick = { onStart(task) }) { Text(tr(lang, "Start", "শুরু")) }
                }
            }
        }
    }
}

@Composable
private fun ClientCard(client: Client, lang: String, onEdit: () -> Unit, onDraft: () -> Unit) {
    GlowCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                client.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    client.status,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
        if (client.platform.isNotBlank()) {
            Text(tr(lang, "Platform: ", "প্ল্যাটফর্ম: ") + client.platform, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (client.followUpDate.isNotBlank()) {
            Text(tr(lang, "Next follow-up: ", "পরের ফলো-আপ: ") + client.followUpDate, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        }
        if (client.notes.isNotBlank()) {
            Text(client.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDraft) { Text(tr(lang, "Draft message", "ড্রাফট মেসেজ")) }
            TextButton(onClick = onEdit) { Text(tr(lang, "Edit", "বদলান")) }
        }
    }
}

@Composable
private fun ClientEditDialog(
    base: Client?,
    lang: String,
    onDismiss: () -> Unit,
    onSave: (Client) -> Unit,
    onDelete: (() -> Unit)?
) {
    var name by remember { mutableStateOf(base?.name ?: "") }
    var platform by remember { mutableStateOf(base?.platform ?: "") }
    var status by remember { mutableStateOf(base?.status ?: "new") }
    var notes by remember { mutableStateOf(base?.notes ?: "") }
    var followUp by remember { mutableStateOf(base?.followUpDate ?: "") }
    var badDate by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF0A1020), modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    if (base == null) tr(lang, "New client", "নতুন ক্লায়েন্ট") else tr(lang, "Edit client", "ক্লায়েন্ট বদলান"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(tr(lang, "Name", "নাম")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = platform, onValueChange = { platform = it }, label = { Text(tr(lang, "Platform (WhatsApp, Fiverr, Facebook...)", "প্ল্যাটফর্ম (WhatsApp, Fiverr, Facebook...)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr(lang, "Status", "অবস্থা"), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = {
                        val i = Client.statuses.indexOf(status)
                        status = Client.statuses[(i + 1) % Client.statuses.size]
                    }) { Text(status) }
                }
                Text(tr(lang, "Tap the status to change it: new, quoted, working, delivered, paid.", "অবস্থা বদলাতে ট্যাপ করুন: new, quoted, working, delivered, paid।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text(tr(lang, "Notes", "নোট")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = followUp,
                    onValueChange = { followUp = it.trim(); badDate = false },
                    label = { Text(tr(lang, "Next follow-up date YYYY-MM-DD (optional)", "পরের ফলো-আপ তারিখ YYYY-MM-DD (ইচ্ছা হলে)")) },
                    placeholder = { Text("2026-12-20") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (badDate) Text(tr(lang, "Use the date format YYYY-MM-DD, or leave it empty.", "তারিখ YYYY-MM-DD ফরম্যাটে দিন, বা খালি রাখুন।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (onDelete != null) {
                        TextButton(onClick = onDelete) { Text(tr(lang, "Delete", "মুছুন"), color = MaterialTheme.colorScheme.error) }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(tr(lang, "Cancel", "বাতিল")) }
                    Button(
                        onClick = {
                            val f = followUp.trim()
                            if (f.isNotEmpty() && !Regex("\\d{4}-\\d{2}-\\d{2}").matches(f)) {
                                badDate = true
                            } else {
                                onSave(
                                    Client(
                                        id = base?.id ?: Client.newId(),
                                        name = name.trim(),
                                        platform = platform.trim(),
                                        status = status,
                                        notes = notes.trim(),
                                        followUpDate = f
                                    )
                                )
                            }
                        },
                        enabled = name.isNotBlank()
                    ) { Text(tr(lang, "Save", "সেভ")) }
                }
            }
        }
    }
}


/** 1.24.0: agent activity monitor. Shows the four core agents' live state and the recent honest feed. */
@Composable
private fun AgentActivityCard(vm: AppViewModel, lang: String) {
    val bn = lang == "bn"
    val feed = vm.agentFeed
    val running = feed.filter { it.status == com.yasin.assistant.orchestrator.ActivityStatus.RUNNING }
    GlowCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr(lang, "Agent activity", "এজেন্ট অ্যাক্টিভিটি"),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (running.isEmpty()) tr(lang, "All idle", "সবাই অপেক্ষায়") else tr(lang, "Working: ", "কাজ করছে: ") + running.joinToString(", ") { it.agentName },
                style = MaterialTheme.typography.labelSmall,
                color = if (running.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else AetherCyan
            )
        }
        if (vm.planSummary.isNotBlank()) {
            Text(
                (if (bn) "শেষ পরিকল্পনা: " else "Last plan: ") + vm.planSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        // The four core agents with their latest state.
        for (a in com.yasin.assistant.orchestrator.CoreAgent.values()) {
            val now = feed.firstOrNull { it.agentId == a.id && it.status == com.yasin.assistant.orchestrator.ActivityStatus.RUNNING }
            val last = now ?: feed.firstOrNull { it.agentId == a.id }
            val st = last?.status
            val stText = when (st) {
                com.yasin.assistant.orchestrator.ActivityStatus.RUNNING -> tr(lang, "Working", "কাজ করছে")
                com.yasin.assistant.orchestrator.ActivityStatus.DONE -> tr(lang, "Done", "শেষ")
                com.yasin.assistant.orchestrator.ActivityStatus.UNVERIFIED -> tr(lang, "Unverified", "যাচাই হয়নি")
                com.yasin.assistant.orchestrator.ActivityStatus.FAILED -> tr(lang, "Failed", "ব্যর্থ")
                com.yasin.assistant.orchestrator.ActivityStatus.STOPPED -> tr(lang, "Stopped", "থামানো")
                null -> tr(lang, "Idle", "অপেক্ষায়")
            }
            val stColor = when (st) {
                com.yasin.assistant.orchestrator.ActivityStatus.RUNNING -> AetherCyan
                com.yasin.assistant.orchestrator.ActivityStatus.DONE -> Color(0xFF4ADE80)
                com.yasin.assistant.orchestrator.ActivityStatus.UNVERIFIED -> Color(0xFFFBBF24)
                com.yasin.assistant.orchestrator.ActivityStatus.FAILED -> Color(0xFFFF6B7A)
                else -> AetherGray
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (a == com.yasin.assistant.orchestrator.CoreAgent.JARVIS) "★ " else "") + a.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFEAF2FF),
                    modifier = Modifier.width(84.dp)
                )
                Text(
                    stText,
                    style = MaterialTheme.typography.labelSmall,
                    color = stColor,
                    modifier = Modifier.width(if (bn) 82.dp else 74.dp)
                )
                Text(
                    last?.task?.take(60)?.ifBlank { a.roleLine } ?: (if (bn) a.roleLine else a.roleLine),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (feed.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                tr(lang, "Recent", "সাম্প্রতিক"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            val fmt = remember { java.text.SimpleDateFormat("HH:mm", java.util.Locale.US) }
            for (item in feed.take(12)) {
                val stText = when (item.status) {
                    com.yasin.assistant.orchestrator.ActivityStatus.RUNNING -> tr(lang, "Working", "কাজ করছে")
                    com.yasin.assistant.orchestrator.ActivityStatus.DONE -> if (item.verified) tr(lang, "Done ✓", "শেষ ✓") else tr(lang, "Done", "শেষ")
                    com.yasin.assistant.orchestrator.ActivityStatus.UNVERIFIED -> tr(lang, "Unverified", "যাচাই হয়নি")
                    com.yasin.assistant.orchestrator.ActivityStatus.FAILED -> tr(lang, "Failed", "ব্যর্থ")
                    com.yasin.assistant.orchestrator.ActivityStatus.STOPPED -> tr(lang, "Stopped", "থামানো")
                }
                Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(
                        fmt.format(java.util.Date(item.at)) + " · " + item.agentName + " · " + stText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.status == com.yasin.assistant.orchestrator.ActivityStatus.FAILED) Color(0xFFFF6B7A) else Color(0xFFB8C4D9)
                    )
                    Text(
                        item.task.ifBlank { "—" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                    if (item.detail.isNotBlank()) {
                        Text(
                            item.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = AetherGray,
                            maxLines = 1
                        )
                    }
                }
            }
        } else {
            Text(
                tr(lang, "No agent work yet. Send a request in chat or start a live call.", "এখনো এজেন্টের কোনো কাজ নেই। চ্যাটে অনুরোধ পাঠান বা লাইভ কল শুরু করুন।"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
