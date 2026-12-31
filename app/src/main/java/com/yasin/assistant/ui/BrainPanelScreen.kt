package com.yasin.assistant.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.brain.BrainFacts
import com.yasin.assistant.brain.BrainMode
import com.yasin.assistant.brain.Brains
import com.yasin.assistant.brain.CircuitState
import kotlinx.coroutines.launch

private val BP_BG = Color(0xFF07142A)
private val BP_PANEL = Color(0xFF0C1628)
private val BP_FG = Color(0xFFEAF2FF)
private val BP_MUT = Color(0xFF9FB0CC)
private val BP_CYAN = Color(0xFF4FE3E0)
private val BP_GOLD = Color(0xFFF5C26B)
private val BP_RED = Color(0xFFFF7A8A)

private fun keyTailText(k: String): String = if (k.length <= 4) "••••" else "••••${k.takeLast(4)}"

@Composable
private fun BpHintLang(lang: String, bn: String, en: String) {
    Text(tr(lang, en, bn), style = MaterialTheme.typography.bodySmall, color = BP_MUT)
}

@Composable
private fun BpRadioRow(label: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = BP_FG)
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = BP_MUT)
        }
    }
}

/** 1.22.0: model selector panel — Single Brain, AI Team, Auto Intelligence, provider status, keys. */
@Composable
fun BrainPanelScreen(vm: AppViewModel, onClose: () -> Unit) {
    val lang = Languages.resolve(vm.language)
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val rev = vm.keysVersion + vm.brainTick + tick
    BackHandler { onClose() }

    fun t(en: String, bn: String): String = tr(lang, en, bn)

    Column(Modifier.fillMaxSize().background(BP_BG)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("🧠", fontSize = 20.sp)
            Spacer(Modifier.width(8.dp))
            Text(
                t("Multi-Brain AI", "মাল্টি-ব্রেইন এআই"),
                color = BP_GOLD, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onClose,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = BP_MUT)
            ) { Text(t("Back", "ফিরে যাও")) }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ----- Active brain + last reply telemetry -----
            GlowCard {
                Text(t("Active brain", "সক্রিয় ব্রেইন"), style = MaterialTheme.typography.titleMedium, color = BP_CYAN)
                Text(vm.activeBrainLabel(), style = MaterialTheme.typography.bodyMedium, color = BP_FG)
                val info = remember(rev) { vm.lastBrainInfo }
                if (info.isNotBlank()) {
                    Text(t("Last reply: ", "শেষ উত্তর: ") + info, style = MaterialTheme.typography.bodySmall, color = BP_MUT)
                }
                val parts = remember(rev) { vm.lastBrainParticipants }
                if (parts.isNotEmpty()) {
                    Text(
                        parts.joinToString(" · ") { p ->
                            val mark = if (p.ok) "✓" else "✗"
                            "${BrainFacts.name(p.providerId)} $mark ${p.model}" +
                                (if (p.latencyMs > 0) " ${p.latencyMs}ms" else "") +
                                (if (p.error.isNotBlank()) " (${p.error})" else "")
                        },
                        style = MaterialTheme.typography.bodySmall, color = BP_MUT
                    )
                }
                TextButton(onClick = { vm.resetBrainHealth(); tick++ }) {
                    Text(t("Reset cooldowns and health", "কুলডাউন আর হেলথ রিসেট"))
                }
            }

            // ----- Mode -----
            GlowCard {
                Text(t("Operating mode", "চালানোর মোড"), style = MaterialTheme.typography.titleMedium, color = BP_CYAN)
                BpHintLang(lang, "একটা মডেল, চারটা মডেলের টিম, বা কাজ বুঝে নিজে বেছে নেওয়া — যেকোনোটা বাছুন।", "One model, a team of four models, or automatic choice by task type.")
                BpRadioRow(
                    t("Single Brain", "সিঙ্গেল ব্রেইন"),
                    t("Only the model you pick answers. Fastest. Active model is shown.", "আপনি যে মডেল বাছবেন শুধু সেটাই উত্তর দেয়। সবচেয়ে দ্রুত। সক্রিয় মডেল দেখা যায়।"),
                    vm.brainMode == BrainMode.SINGLE.id
                ) { vm.changeBrainMode(BrainMode.SINGLE.id) }
                BpRadioRow(
                    t("AI Team (4 models + Judge)", "এআই টিম (৪ মডেল + জজ)"),
                    t("All four brains answer at the same time. A judge compares and writes one answer. Which models joined is shown under the reply.", "চারটা ব্রেইন একসাথে উত্তর দেয়। জজ মিলিয়ে একটা উত্তর লেখে। কোন মডেল অংশ নিয়েছে তা উত্তরের নিচে দেখা যায়।"),
                    vm.brainMode == BrainMode.TEAM.id
                ) { vm.changeBrainMode(BrainMode.TEAM.id) }
                BpRadioRow(
                    t("Auto Intelligence", "অটো ইন্টেলিজেন্স"),
                    t("Task type picks the brain: simple chat → fast model, reasoning → reasoning model, coding → coding model, multi-step → team.", "কাজের ধরন বুঝে ব্রেইন বাছে: সহজ কথা → দ্রুত মডেল, যুক্তি → রিজনিং মডেল, কোড → কোডিং মডেল, বহু ধাপ → টিম।"),
                    vm.brainMode == BrainMode.AUTO.id
                ) { vm.changeBrainMode(BrainMode.AUTO.id) }
                if (vm.brainMode == BrainMode.TEAM.id) {
                    Spacer(Modifier.height(4.dp))
                    Text(t("Timeout per brain: ", "প্রতি ব্রেইনের সময়সীমা: ") + "${vm.brainTimeoutSec}s", style = MaterialTheme.typography.bodySmall, color = BP_MUT)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (s in listOf(15, 20, 25, 30, 40)) {
                            TextButton(onClick = { vm.changeBrainTimeout(s) }) {
                                Text("${s}s", color = if (vm.brainTimeoutSec == s) BP_GOLD else BP_MUT, fontWeight = if (vm.brainTimeoutSec == s) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                    Text(t("Judge model", "জজ মডেল"), style = MaterialTheme.typography.bodySmall, color = BP_MUT)
                    for (id in Brains.ids) {
                        BpRadioRow(
                            BrainFacts.name(id),
                            if (id == "gemini") t("Default judge", "ডিফল্ট জজ") else "",
                            vm.brainJudgeProvider == id
                        ) { vm.changeJudgeProvider(id) }
                    }
                    BpHintLang(lang, "জজ ব্যর্থ হলে পরের ব্রেইন চেষ্টা হবে; সব জজ না পারলে সবচেয়ে ভালো উত্তরটা বেছে নেওয়া হবে আর সেটা উত্তরে লেখা থাকবে।", "If the judge fails, the next brain is tried; if no judge works, the best answer is picked and the reply says so.")
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("Streaming replies", "উত্তর স্ট্রিমিং"), style = MaterialTheme.typography.bodySmall, color = BP_FG)
                        Text(t("Text appears while it arrives (Single and Auto).", "উত্তর আসতে আসতেই লেখা দেখা যায় (সিঙ্গেল আর অটো)।"), style = MaterialTheme.typography.bodySmall, color = BP_MUT)
                    }
                    ASwitch(checked = vm.brainStream, onCheckedChange = { vm.changeBrainStream(it) })
                }
            }

            // ----- Four brains -----
            for (id in Brains.ids) {
                val spec = Brains.byId(id)
                GlowCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(spec.name, style = MaterialTheme.typography.titleMedium, color = BP_GOLD)
                            Text(
                                if (id == "zai") "glm-4.7-flash" else if (id == "groq") "openai/gpt-oss-120b" else if (id == "gemini") t("general purpose", "সাধারণ কাজ") else t("free models from live list", "ফ্রি মডেল লাইভ তালিকা থেকে"),
                                style = MaterialTheme.typography.bodySmall, color = BP_MUT
                            )
                        }
                        ASwitch(checked = vm.brainProviderEnabled(id), onCheckedChange = { vm.setBrainEnabled(id, it) })
                    }
                    val status = remember(rev) { vm.providerHealthOf(id) }
                    val stateText = when (status.state) {
                        CircuitState.CLOSED -> t("Available", "চালু আছে")
                        CircuitState.HALF_OPEN -> t("Testing again", "আবার পরীক্ষা হচ্ছে")
                        CircuitState.OPEN -> t("Paused (too many failures)", "বিরতি (বারবার ব্যর্থ)")
                    }
                    val stateColor = if (status.state == CircuitState.CLOSED) BP_CYAN else BP_RED
                    Text(
                        t("Status: ", "অবস্থা: ") + stateText +
                            (if (status.latencyMs > 0) " · ${status.latencyMs}ms" else "") +
                            (if (status.calls > 0) " · ✓${status.calls} ✗${status.errors}" else "") +
                            (if (status.openUntil > System.currentTimeMillis()) " · ${(status.openUntil - System.currentTimeMillis()) / 1000}s" else ""),
                        style = MaterialTheme.typography.bodySmall, color = stateColor
                    )
                    if (status.tokensIn + status.tokensOut > 0) {
                        Text(
                            t("Tokens used: ", "ব্যবহৃত টোকেন: ") + "${status.tokensIn} in / ${status.tokensOut} out",
                            style = MaterialTheme.typography.bodySmall, color = BP_MUT
                        )
                    }
                    BpRadioRow(
                        t("Use in Single Brain", "সিঙ্গেল ব্রেইনে ব্যবহার"),
                        vm.modelForProvider(id),
                        vm.brainProvider == id
                    ) { vm.changeBrainProvider(id) }

                    var modelText by remember(id, vm.brainTick) { mutableStateOf(vm.modelForProvider(id)) }
                    var modelMsg by remember(id) { mutableStateOf("") }
                    OutlinedTextField(
                        value = modelText,
                        onValueChange = { modelText = it; modelMsg = "" },
                        label = { Text(t("Model name (editable)", "মডেলের নাম (বদলানো যায়)")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = {
                            modelMsg = if (vm.saveProviderModel(id, modelText)) "ok" else "empty"
                            tick++
                        }) { Text(t("Save model", "মডেল সেভ")) }
                        if (id == "openrouter") {
                            TextButton(
                                enabled = !vm.openRouterModelsBusy,
                                onClick = { vm.loadOpenRouterFreeModels() }
                            ) { Text(if (vm.openRouterModelsBusy) t("Loading…", "আনছি…") else t("Load free models", "ফ্রি মডেল আনুন")) }
                        }
                    }
                    if (modelMsg == "ok") Text(t("Model saved.", "মডেল সেভ হয়েছে।"), style = MaterialTheme.typography.bodySmall, color = BP_CYAN)
                    if (modelMsg == "empty") Text(t("Model name is empty.", "মডেলের নাম খালি।"), style = MaterialTheme.typography.bodySmall, color = BP_RED)
                    if (id == "openrouter") {
                        val st = vm.openRouterModelsStatus
                        if (st.startsWith("error:")) {
                            Text(t("Could not load the free model list: ", "ফ্রি মডেলের তালিকা আনা যায়নি: ") + st.removePrefix("error:"), style = MaterialTheme.typography.bodySmall, color = BP_RED)
                        }
                        val free = vm.openRouterFreeModels
                        if (free.isNotEmpty()) {
                            Text(t("Free models (price 0 from OpenRouter's live list): tap to use", "ফ্রি মডেল (OpenRouter-এর লাইভ তালিকায় দাম ০): চাপলে বসবে"), style = MaterialTheme.typography.bodySmall, color = BP_MUT)
                            Column(Modifier.fillMaxWidth().height(160.dp).verticalScroll(rememberScrollState())) {
                                for (m in free.take(40)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            m.id, style = MaterialTheme.typography.bodySmall,
                                            color = if (modelText == m.id) BP_GOLD else BP_FG,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = {
                                            modelText = m.id
                                            vm.saveProviderModel(id, m.id)
                                            modelMsg = "ok"
                                            tick++
                                        }) { Text(t("Use", "বাছুন"), style = MaterialTheme.typography.labelSmall) }
                                    }
                                }
                            }
                        }
                    }

                    // ----- Keys for this provider -----
                    KeyPoolEditor(vm, lang, id, rev) { tick++ }
                }
            }

            // ----- Voice keys (ElevenLabs) + voice order -----
            GlowCard {
                Text(t("Voice engine priority", "ভয়েস ইঞ্জিনের ক্রম"), style = MaterialTheme.typography.titleMedium, color = BP_CYAN)
                BpHintLang(lang, "কোন গলা আগে চেষ্টা হবে। দুটোই ব্যর্থ হলে ফোনের নিজের গলা শুধু ইমার্জেন্সি সুইচ চালু থাকলে।", "Which voice is tried first. If both fail, the phone's own voice is used only when the emergency switch is on.")
                BpRadioRow(
                    t("ElevenLabs → Gemini → Android TTS", "ElevenLabs → Gemini → Android TTS"),
                    t("Best natural Bangla voice first", "সবচেয়ে স্বাভাবিক বাংলা গলা আগে"),
                    vm.voiceProvider != "gemini"
                ) { vm.changeVoicePriority("elevenlabs") }
                BpRadioRow(
                    t("Gemini → ElevenLabs → Android TTS", "Gemini → ElevenLabs → Android TTS"),
                    t("Uses your Gemini key first", "আগে আপনার Gemini কী ব্যবহার করে"),
                    vm.voiceProvider == "gemini"
                ) { vm.changeVoicePriority("gemini") }
                Text(
                    t("Voice errors: wrong key, quota finished, server timeout and no internet are shown with clear words in Voice log and test results.", "ভয়েসের ত্রুটি: কী ভুল, কোটা শেষ, সার্ভার টাইমআউট আর ইন্টারনেট নেই — স্পষ্ট কথায় ভয়েস লগে আর পরীক্ষার ফলাফলে দেখা যায়।"),
                    style = MaterialTheme.typography.bodySmall, color = BP_MUT
                )
                Text(
                    t("Active voice now: ", "এখন সক্রিয় গলা: ") + vm.activeVoiceLabel(),
                    style = MaterialTheme.typography.bodySmall, color = BP_CYAN
                )
                // 1.23.0: TTS models are configurable; defaults are the documented real models.
                var gModel by remember { mutableStateOf(vm.geminiTtsModelName()) }
                var eModel by remember { mutableStateOf(vm.elevenTtsModelName()) }
                Text(t("Gemini TTS model", "Gemini TTS মডেল"), style = MaterialTheme.typography.bodySmall, color = BP_MUT)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = gModel, onValueChange = { gModel = it }, singleLine = true,
                        label = { Text("gemini-2.5-flash-preview-tts") }, modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { vm.setGeminiTtsModelName(gModel.ifBlank { "gemini-2.5-flash-preview-tts" }); tick++ }) {
                        Text(t("Save", "সেভ"))
                    }
                }
                Text(t("ElevenLabs TTS model", "ElevenLabs TTS মডেল"), style = MaterialTheme.typography.bodySmall, color = BP_MUT)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = eModel, onValueChange = { eModel = it }, singleLine = true,
                        label = { Text("eleven_multilingual_v2") }, modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { vm.setElevenTtsModelName(eModel.ifBlank { "eleven_multilingual_v2" }); tick++ }) {
                        Text(t("Save", "সেভ"))
                    }
                }
                BpHintLang(lang, "ডিফল্ট মডেলগুলো আসল API-তে কাজ করে। ভুল নাম দিলে অ্যাপ নিজে থেকেই ডকুমেন্টেড মডেলে ফিরে যায়।", "Defaults are real API models. A wrong name falls back to the documented models automatically.")
            }
            GlowCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("ElevenLabs", style = MaterialTheme.typography.titleMedium, color = BP_GOLD, modifier = Modifier.weight(1f))
                }
                BpHintLang(lang, "ElevenLabs-এও একাধিক কী রাখা যায়। একটা শেষ/ভুল হলে পরেরটা নিজেই কাজ ধরবে।", "ElevenLabs also accepts several keys. If one is wrong or out of quota, the next one works by itself.")
                KeyPoolEditor(vm, lang, "elevenlabs", rev) { tick++ }
            }
            Text(
                t("Keys are stored only on this phone in encrypted storage (Android Keystore). They are never written in the app code or logs. A client-only app cannot fully stop key extraction; for that, a secure backend is the future step.", "কী শুধু এই ফোনে এনক্রিপ্ট করে রাখা হয় (Android Keystore)। অ্যাপের কোডে বা লগে কখনো লেখা হয় না। শুধু ক্লায়েন্ট অ্যাপে কী সম্পূর্ণ লুকানো যায় না; তার জন্য ভবিষ্যতে নিরাপদ ব্যাকএন্ড লাগবে।"),
                style = MaterialTheme.typography.bodySmall, color = BP_MUT
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun KeyPoolEditor(vm: AppViewModel, lang: String, providerId: String, rev: Int, onChange: () -> Unit) {
    val scope = rememberCoroutineScope()
    fun t(en: String, bn: String): String = tr(lang, en, bn)
    val keys = remember(rev, providerId) { vm.keysForProvider(providerId) }
    val states = remember(rev, providerId) { vm.keyStatesForProvider(providerId) }
    var newKey by remember(providerId) { mutableStateOf("") }
    var msg by remember(providerId) { mutableStateOf("") }
    var clearArmed by remember(providerId) { mutableStateOf(false) }
    val testResults = remember(providerId) { mutableStateMapOf<Int, String>() }
    var testingAll by remember(providerId) { mutableStateOf(false) }
    val now = System.currentTimeMillis()

    if (keys.isEmpty()) {
        Text(t("No key saved yet.", "এখনো কোনো কী সেভ নেই।"), style = MaterialTheme.typography.bodySmall, color = BP_MUT)
    } else {
        Text(
            t("Keys: ", "কী: ") + "${keys.size} · " + t("a failed key cools down alone and the next key is used", "একটা কী ব্যর্থ হলে শুধু সেটা থামে, পরেরটা চলে"),
            style = MaterialTheme.typography.bodySmall, color = BP_MUT
        )
        keys.forEachIndexed { i, key ->
            val slot = states.getOrNull(i)
            val coolLeft = ((slot?.cooldownUntil ?: 0L) - now) / 1000
            val stateText = when {
                slot == null -> ""
                coolLeft > 0 -> t("cooling ${coolLeft}s (${slot.lastCode})", "বিরতি ${coolLeft}s (${slot.lastCode})")
                slot.lastCode == "ok" -> t("working", "চলছে")
                slot.lastCode.isNotBlank() && slot.lastCode != "ok" -> slot.lastCode
                else -> t("ready", "প্রস্তুত")
            }
            Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "#${i + 1}  ${keyTailText(key)}  · $stateText" +
                            (if ((slot?.calls ?: 0) > 0) " · ${slot!!.calls}x" else "") +
                            (if ((slot?.tokens ?: 0L) > 0) " · ${slot!!.tokens} tok" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (coolLeft > 0) BP_RED else BP_FG,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        enabled = !testingAll,
                        onClick = {
                            testResults[i] = "…"
                            scope.launch {
                                val code = vm.testProviderKey(providerId, key)
                                testResults[i] = code
                            }
                        }
                    ) { Text(t("Test", "পরীক্ষা"), style = MaterialTheme.typography.labelSmall) }
                    TextButton(onClick = {
                        vm.removeProviderKeyAt(providerId, i)
                        testResults.clear()
                        msg = t("Key removed.", "কী মুছে ফেলা হয়েছে।")
                        onChange()
                    }) { Text(t("Remove", "মুছুন"), style = MaterialTheme.typography.labelSmall, color = BP_RED) }
                }
                testResults[i]?.let { code ->
                    if (code != "…") {
                        Text(
                            testResultText(lang, code),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (code == "ok") BP_CYAN else BP_RED
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                enabled = !testingAll,
                onClick = {
                    testingAll = true
                    scope.launch {
                        for ((i, key) in keys.withIndex()) {
                            testResults[i] = "…"
                            testResults[i] = vm.testProviderKey(providerId, key)
                        }
                        testingAll = false
                    }
                }
            ) { Text(if (testingAll) t("Testing all…", "সব পরীক্ষা হচ্ছে…") else t("Test all keys", "সব কী পরীক্ষা")) }
            TextButton(onClick = {
                if (!clearArmed) { clearArmed = true; msg = t("Tap again to remove all keys.", "সব কী মুছতে আবার চাপুন।") }
                else {
                    vm.clearProviderKeys(providerId)
                    clearArmed = false
                    testResults.clear()
                    msg = t("All keys removed.", "সব কী মুছে ফেলা হয়েছে।")
                    onChange()
                }
            }) { Text(t("Clear all", "সব মুছুন"), color = BP_RED, style = MaterialTheme.typography.labelSmall) }
        }
    }
    OutlinedTextField(
        value = newKey,
        onValueChange = { newKey = it; msg = "" },
        label = { Text(t("Add another key (up to 5 or more)", "আরেকটা কী যোগ করুন (৫টা বা বেশি")) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth()
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = {
            val r = vm.addProviderKey(providerId, newKey)
            msg = when (r) {
                "ok" -> t("Key added.", "কী যোগ হয়েছে।")
                "key_empty" -> t("Key is empty. Paste a key first.", "কী খালি। আগে কী বসান।")
                "wrong_key" -> t("That is a Gemini key. Put it under Gemini.", "এটা Gemini কী। Gemini-র ঘরে দিন।")
                else -> t("The key was not saved. Try again.", "কী সেভ হয়নি। আবার চেষ্টা করুন।")
            }
            if (r == "ok") { newKey = ""; onChange() }
        }) { Text(t("Add key", "কী যোগ")) }
        TextButton(
            enabled = newKey.isNotBlank(),
            onClick = {
                testResults[-1] = "…"
                scope.launch {
                    val code = vm.testProviderKey(providerId, newKey)
                    testResults[-1] = code
                }
            }
        ) { Text(t("Test this key", "এই কী পরীক্ষা")) }
    }
    testResults[-1]?.let { code ->
        if (code != "…") {
            Text(testResultText(lang, code), style = MaterialTheme.typography.bodySmall, color = if (code == "ok") BP_CYAN else BP_RED)
        }
    }
    if (msg.isNotBlank()) Text(msg, style = MaterialTheme.typography.bodySmall, color = BP_CYAN)
}
