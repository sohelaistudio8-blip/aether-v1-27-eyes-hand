package com.yasin.assistant.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.design.DesignConfig
import com.yasin.assistant.design.DesignPresets
import com.yasin.assistant.design.DesignSanitizer

private val ST_BG = Color(0xFF081326)
private val ST_PANEL = Color(0xFF0F2038)
private val ST_FG = Color(0xFFF4F7FF)
private val ST_MUT = Color(0xFF9FB0CC)
private val ST_GOLD = Color(0xFFF5C26B)

private data class TabItem(val key: String, val en: String, val bn: String)

private val TABS = listOf(
    TabItem("presets", "Presets", "প্রিসেট"),
    TabItem("colors", "Colors", "রঙ"),
    TabItem("sun", "Sun", "সূর্য"),
    TabItem("layout", "Layout", "লেআউট"),
    TabItem("labels", "Labels", "লেবেল"),
    TabItem("ai", "AI Design", "AI ডিজাইন"),
    TabItem("data", "Save/Data", "সেভ/ডেটা")
)

/** 1.21.0 Design Studio. Edits a draft; Save applies it (undo keeps the previous design). */
@Composable
fun DesignStudioScreen(vm: AppViewModel, onClose: () -> Unit) {
    val lang = Languages.resolve(vm.language)
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var draft by remember { mutableStateOf(vm.design) }
    var tab by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    var aiPrompt by remember { mutableStateOf("") }

    fun note(en: String, bn: String) { message = tr(lang, en, bn) }
    fun edit(n: DesignConfig) { draft = n; message = "" }

    var pickFor by remember { mutableStateOf("logo") }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val s = uri.toString()
            draft = when (pickFor) {
                "bgimg" -> draft.copy(bgimg = s)
                "sunimg" -> draft.copy(sunimg = s)
                "logo" -> draft.copy(logo = s)
                else -> draft.copy(avatar = s)
            }
            note("Image picked. Press Save to keep it.", "ছবি নেওয়া হয়েছে। রাখতে Save চাপো।")
        }
    }
    fun pick(which: String) { pickFor = which; try { pickImage.launch(arrayOf("image/*")) } catch (e: Exception) { note("Image picker could not open.", "ছবি পিকার খুলতে পারিনি।") } }

    BackHandler { onClose() }
    Column(Modifier.fillMaxSize().background(ST_BG)) {
        // Top bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🎨", fontSize = 20.sp)
            Spacer(Modifier.width(8.dp))
            Text(
                tr(lang, "Design Studio", "ডিজাইন স্টুডিও"),
                color = ST_GOLD, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = {
                draft = vm.design.copy(); message = ""
            }, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_MUT)) { Text(tr(lang, "Discard", "বাতিল")) }
            Spacer(Modifier.width(6.dp))
            Button(onClick = {
                vm.applyDesign(draft)
                note("Design saved.", "ডিজাইন সেভ হয়েছে।")
            }, colors = ButtonDefaults.buttonColors(containerColor = ST_GOLD, contentColor = ST_BG)) {
                Text(tr(lang, "Save", "সেভ"), fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(6.dp))
            OutlinedButton(onClick = onClose, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Close", "বন্ধ")) }
        }
        // Undo / Reset row
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                if (vm.undoDesign()) { draft = vm.design; note("Undone: previous design loaded.", "আনডু: আগের ডিজাইন এসেছে।") }
                else note("Nothing to undo.", "আনডু করার কিছু নেই।")
            }, enabled = vm.canUndoDesign(), colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Undo", "আনডু")) }
            OutlinedButton(onClick = { draft = DesignConfig(); note("Default design loaded. Press Save.", "ডিফল্ট ডিজাইন এসেছে। Save চাপো।") },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Reset", "রিসেট")) }
            Text(message, color = ST_GOLD, fontSize = 12.sp, maxLines = 2, modifier = Modifier.weight(1f))
        }
        // Tabs
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TABS.forEachIndexed { i, t ->
                val sel = tab == i
                Box(
                    Modifier.background(if (sel) ST_GOLD else ST_PANEL, RoundedCornerShape(12.dp))
                        .border(1.dp, if (sel) ST_GOLD else Color(0xFF2A3E5E), RoundedCornerShape(12.dp))
                        .clickable { tab = i; message = "" }.padding(horizontal = 12.dp, vertical = 7.dp)
                ) { Text(tr(lang, t.en, t.bn), color = if (sel) ST_BG else ST_FG, fontSize = 13.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal) }
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (TABS[tab].key) {
                "presets" -> {
                    Text(tr(lang, "12 preset themes. Tap one, then Save.", "১২টি প্রিসেট থিম। একটা বেছে Save চাপো।"), color = ST_MUT, fontSize = 13.sp)
                    for (p in DesignPresets.all) {
                        val sel = draft == p.config
                        Row(
                            Modifier.fillMaxWidth().background(ST_PANEL, RoundedCornerShape(14.dp))
                                .border(if (sel) 2.dp else 1.dp, if (sel) ST_GOLD else Color(0xFF2A3E5E), RoundedCornerShape(14.dp))
                                .clickable { edit(p.config) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.width(34.dp).height(34.dp).background(designColor(p.config.bg, ST_BG), RoundedCornerShape(10.dp)).border(2.dp, designColor(p.config.sunc, ST_GOLD), RoundedCornerShape(10.dp)))
                            Spacer(Modifier.width(10.dp))
                            Text(tr(lang, p.nameEn, p.nameBn), color = ST_FG, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            Text(if (sel) "✓" else "", color = ST_GOLD)
                        }
                    }
                    OutlinedButton(onClick = { draft = vm.design.copy(order = DesignConfig.DEFAULT_ORDER.shuffled()) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Shuffle section order", "সেকশনের ক্রম ওলটপালট")) }
                }
                "colors" -> {
                    ColorRow("Background", "ব্যাকগ্রাউন্ড", draft.bg) { edit(draft.copy(bg = it)) }
                    ColorRow("Sun glow", "সূর্যের আভা", draft.glow) { edit(draft.copy(glow = it)) }
                    ColorRow("Panel", "প্যানেল", draft.panel) { edit(draft.copy(panel = it)) }
                    ColorRow("Text", "লেখা", draft.fg) { edit(draft.copy(fg = it)) }
                    ColorRow("Muted text", "হালকা লেখা", draft.mut) { edit(draft.copy(mut = it)) }
                    ColorRow("Cyan accent", "সায়ান রঙ", draft.cy) { edit(draft.copy(cy = it)) }
                    ColorRow("Gold accent", "সোনালি রঙ", draft.gold) { edit(draft.copy(gold = it)) }
                    ColorRow("Brand", "ব্র্যান্ড রঙ", draft.brandc) { edit(draft.copy(brandc = it)) }
                    ColorRow("Stars", "তারা", draft.starc) { edit(draft.copy(starc = it)) }
                    ToggleRow("Solid cards", "ঠোস কার্ড", draft.solid) { edit(draft.copy(solid = it)) }
                }
                "sun" -> {
                    ToggleRow("Live sun scene (off = art look)", "লাইভ সূর্য (বন্ধ = আর্ট লুক)", draft.scene == "sun") { edit(draft.copy(scene = if (it) "sun" else "art")) }
                    ColorRow("Sun color", "সূর্যের রঙ", draft.sunc) { edit(draft.copy(sunc = it)) }
                    ColorRow("Orbit color", "অরবিটের রঙ", draft.orbitc) { edit(draft.copy(orbitc = it)) }
                    ColorRow("Planet color", "গ্রহের রঙ", draft.planetc) { edit(draft.copy(planetc = it)) }
                    SliderRow("Sun size", "সূর্যের আকার", draft.sun, 0.5f, 1.6f) { edit(draft.copy(sun = it)) }
                    SliderRow("Sun glow", "সূর্যের আভা", draft.sunglow, 0f, 1f) { edit(draft.copy(sunglow = it)) }
                    SliderRow("Speed", "গতি", draft.speed, 0.2f, 3f) { edit(draft.copy(speed = it)) }
                    SliderRow("Orbit tilt", "অরবিটের হেলা", draft.tilt, 0f, 45f) { edit(draft.copy(tilt = it)) }
                    ToggleRow("Rays", "কিরণ", draft.rays) { edit(draft.copy(rays = it)) }
                    ToggleRow("Planets", "গ্রহ", draft.planets) { edit(draft.copy(planets = it)) }
                    ToggleRow("Satellite on orbit", "অরবিটে উপগ্রহ", draft.sat) { edit(draft.copy(sat = it)) }
                    ToggleRow("Sun label", "সূর্যের লেবেল", draft.sunlabel) { edit(draft.copy(sunlabel = it)) }
                    ToggleRow("Orbit node labels", "অরবিট নোডের লেবেল", !draft.nolabels) { edit(draft.copy(nolabels = !it)) }
                    OutlinedButton(onClick = { pick("sunimg") }, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Pick custom sun image", "সূর্যের কাস্টম ছবি")) }
                    if (draft.sunimg.isNotBlank()) Text(tr(lang, "Custom sun image set. Tap to clear.", "কাস্টম সূর্যের ছবি আছে। মুছতে ট্যাপ করো।"), color = ST_GOLD, fontSize = 12.sp, modifier = Modifier.clickable { edit(draft.copy(sunimg = "")) })
                }
                "layout" -> {
                    Text(tr(lang, "Heading font", "শিরোনামের ফন্ট"), color = ST_FG, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (fk in listOf("hind", "system", "serif", "mono", "cursive")) {
                            val sel = draft.hfont == fk
                            Box(Modifier.background(if (sel) ST_GOLD else ST_PANEL, RoundedCornerShape(10.dp)).clickable { edit(draft.copy(hfont = fk)) }.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(fk, color = if (sel) ST_BG else ST_FG, fontSize = 12.sp)
                            }
                        }
                    }
                    Text(tr(lang, "Body font", "লেখার ফন্ট"), color = ST_FG, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (fk in listOf("system", "hind", "serif", "mono", "cursive")) {
                            val sel = draft.bfont == fk
                            Box(Modifier.background(if (sel) ST_GOLD else ST_PANEL, RoundedCornerShape(10.dp)).clickable { edit(draft.copy(bfont = fk)) }.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(fk, color = if (sel) ST_BG else ST_FG, fontSize = 12.sp)
                            }
                        }
                    }
                    SliderRow("Heading size", "শিরোনামের আকার", draft.hs, 16f, 48f, int = true) { edit(draft.copy(hs = it)) }
                    SliderRow("Text size", "লেখার আকার", draft.fs, 10f, 24f, int = true) { edit(draft.copy(fs = it)) }
                    SliderRow("Card corners", "কার্ডের কোণা", draft.card.toFloat(), 0f, 40f, int = true) { edit(draft.copy(card = it.toInt())) }
                    SliderRow("Card opacity", "কার্ডের অস্বচ্ছতা", draft.op, 0.3f, 1f) { edit(draft.copy(op = it)) }
                    SliderRow("Page corners", "পেজের কোণা", draft.rad.toFloat(), 0f, 40f, int = true) { edit(draft.copy(rad = it.toInt())) }
                    SliderRow("Border width", "বর্ডারের মোটা", draft.bw, 0f, 6f) { edit(draft.copy(bw = it)) }
                    SliderRow("Card glow", "কার্ডের আভা", draft.cglow, 0f, 1f) { edit(draft.copy(cglow = it)) }
                    SliderRow("Button corners", "বাটনের কোণা", draft.br.toFloat(), 0f, 12f, int = true) { edit(draft.copy(br = it.toInt())) }
                    SliderRow("Section gap", "সেকশনের ফাঁক", draft.gap.toFloat(), 0f, 32f, int = true) { edit(draft.copy(gap = it.toInt())) }
                    ToggleRow("Center text", "লেখা মাঝখানে", draft.center) { edit(draft.copy(center = it)) }
                    ToggleRow("Hide bottom nav bar", "নিচের নেভ বার লুকাও", draft.nonav) { edit(draft.copy(nonav = it)) }
                    ToggleRow("Hide all labels (icons only)", "সব লেবেল লুকাও", draft.nolabels) { edit(draft.copy(nolabels = it)) }
                    ToggleRow("Stars", "তারা", draft.stars) { edit(draft.copy(stars = it)) }
                    SliderRow("Star size", "তারার আকার", draft.starsSize, 0.5f, 2.5f) { edit(draft.copy(starsSize = it)) }
                    ToggleRow("Twinkle", "তারার ঝিকিমিকি", draft.twinkle) { edit(draft.copy(twinkle = it)) }
                    ToggleRow("Shooting star", "ছুটন্ত তারা", draft.shoot) { edit(draft.copy(shoot = it)) }
                    SliderRow("Dim", "অন্ধকার ভাব", draft.dim, 0f, 0.8f) { edit(draft.copy(dim = it)) }
                    OutlinedButton(onClick = { pick("bgimg") }, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Pick background image", "ব্যাকগ্রাউন্ড ছবি")) }
                    if (draft.bgimg.isNotBlank()) Text(tr(lang, "Background image set. Tap to clear.", "ব্যাকগ্রাউন্ড ছবি আছে। মুছতে ট্যাপ করো।"), color = ST_GOLD, fontSize = 12.sp, modifier = Modifier.clickable { edit(draft.copy(bgimg = "")) })
                    OutlinedButton(onClick = { pick("logo") }, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Pick logo image", "লোগো ছবি")) }
                    if (draft.logo.isNotBlank()) Text(tr(lang, "Logo set. Tap to clear.", "লোগো আছে। মুছতে ট্যাপ করো।"), color = ST_GOLD, fontSize = 12.sp, modifier = Modifier.clickable { edit(draft.copy(logo = "")) })
                    OutlinedButton(onClick = { pick("avatar") }, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Pick avatar image", "অ্যাভাটার ছবি")) }
                    if (draft.avatar.isNotBlank()) Text(tr(lang, "Avatar set. Tap to clear.", "অ্যাভাটার আছে। মুছতে ট্যাপ করো।"), color = ST_GOLD, fontSize = 12.sp, modifier = Modifier.clickable { edit(draft.copy(avatar = "")) })
                    Spacer(Modifier.height(4.dp))
                    Text(tr(lang, "Sections (tap to hide/show; use order buttons to move)", "সেকশন (লুকাতে ট্যাপ; সরাতে তীর চাপো)"), color = ST_MUT, fontSize = 12.sp)
                    val secNames = mapOf("head" to ("Header" to "হেডার"), "hello" to ("Greeting" to "শুভেচ্ছা"), "talk" to ("Transcript" to "ট্রান্সক্রিপ্ট"), "sun" to ("Sun" to "সূর্য"), "status" to ("Voice bar" to "ভয়েস বার"), "tasksec" to ("Today Tasks" to "আজকের কাজ"), "news" to ("Headlines" to "শিরোনাম"))
                    for ((k, nm) in secNames) {
                        val off = draft.hide[k] == true
                        Row(Modifier.fillMaxWidth().background(ST_PANEL, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(tr(lang, nm.first, nm.second), color = if (off) ST_MUT else ST_FG, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = {
                                val cur = draft.order.ifEmpty { DesignConfig.DEFAULT_ORDER }.toMutableList()
                                val i = cur.indexOf(k)
                                if (i > 0) { val t = cur[i]; cur[i] = cur[i - 1]; cur[i - 1] = t; edit(draft.copy(order = cur)) }
                            }, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text("↑") }
                            Spacer(Modifier.width(4.dp))
                            OutlinedButton(onClick = {
                                val cur = draft.order.ifEmpty { DesignConfig.DEFAULT_ORDER }.toMutableList()
                                val i = cur.indexOf(k)
                                if (i >= 0 && i < cur.size - 1) { val t = cur[i]; cur[i] = cur[i + 1]; cur[i + 1] = t; edit(draft.copy(order = cur)) }
                            }, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text("↓") }
                            Spacer(Modifier.width(6.dp))
                            Switch(checked = !off, onCheckedChange = { edit(draft.copy(hide = draft.hide + (k to !it))) })
                        }
                    }
                }
                "labels" -> {
                    Text(tr(lang, "Edit any label. Empty = default.", "যেকোনো লেবেল বদলাও। খালি = ডিফল্ট।"), color = ST_MUT, fontSize = 12.sp)
                    val names = listOf(
                        "title" to ("App title" to "অ্যাপের নাম"), "greeting" to ("Greeting" to "শুভেচ্ছা"),
                        "tagline" to ("Tagline" to "ট্যাগলাইন"), "transcript" to ("Transcript header" to "ট্রান্সক্রিপ্ট শিরোনাম"),
                        "talkBtn" to ("Talk button" to "টক বাটন"), "orbitMemory" to ("Memory node" to "মেমরি নোড"),
                        "orbitSoul" to ("Soul node" to "সোল নোড"), "orbitChat" to ("Chat node" to "চ্যাট নোড"),
                        "orbitSettings" to ("Settings node" to "সেটিংস নোড"), "listening" to ("Listening text" to "শোনার লেখা"),
                        "status" to ("Idle status" to "অপেক্ষার লেখা"), "mute" to ("Mute button" to "মিউট বাটন"),
                        "stop" to ("Stop button" to "থামাও বাটন"), "todayTitle" to ("Tasks title" to "কাজের শিরোনাম"),
                        "todayEmpty" to ("No tasks text" to "কাজ নেই লেখা"), "headlinesTitle" to ("Headlines title" to "শিরোনাম শিরোনাম"),
                        "headlinesEmpty" to ("No headlines text" to "শিরোনাম নেই লেখা")
                    )
                    for ((k, nm) in names) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(tr(lang, nm.first, nm.second), color = ST_FG, fontSize = 12.sp, modifier = Modifier.width(120.dp))
                            OutlinedTextField(
                                value = draft.text[k].orEmpty(), onValueChange = { v -> edit(draft.copy(text = if (v.isBlank()) draft.text - k else draft.text + (k to v.take(80)))) },
                                singleLine = true, modifier = Modifier.weight(1f),
                                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ST_FG, unfocusedTextColor = ST_FG, focusedBorderColor = ST_GOLD, unfocusedBorderColor = Color(0xFF2A3E5E), cursorColor = ST_GOLD)
                            )
                        }
                    }
                    OutlinedButton(onClick = { edit(draft.copy(text = emptyMap())) }, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Clear all custom labels", "সব কাস্টম লেবেল মুছুন")) }
                }
                "ai" -> {
                    Text(
                        tr(lang, "Describe the design you want. AETHER uses your own AI key from Settings. No key or no internet = simple Bangla error, old design stays.", "যে ডিজাইন চাও লেখো। Settings-এর নিজের AI key ব্যবহার হবে। key/ইন্টারনেট না থাকলে বাংলা এরর, পুরনো ডিজাইন অটুট।"),
                        color = ST_MUT, fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = aiPrompt, onValueChange = { aiPrompt = it },
                        label = { Text(tr(lang, "e.g. deep violet night, big golden sun, fast orbit, no stars", "যেমন: গাঢ় বেগুনি রাত, বড় সোনালি সূর্য, দ্রুত অরবিট, তারা নেই")) },
                        modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4,
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ST_FG, unfocusedTextColor = ST_FG, focusedBorderColor = ST_GOLD, unfocusedBorderColor = Color(0xFF2A3E5E), cursorColor = ST_GOLD)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            vm.designFromAi(aiPrompt)
                            note("AI design started. The result will load in the studio.", "AI ডিজাইন শুরু হয়েছে। ফল স্টুডিওতে আসবে।")
                        }, enabled = !vm.designBusy, colors = ButtonDefaults.buttonColors(containerColor = ST_GOLD, contentColor = ST_BG)) {
                            Text(if (vm.designBusy) tr(lang, "Designing…", "বানাচ্ছি…") else tr(lang, "Generate design", "ডিজাইন বানাও"), fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = { draft = vm.design }, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Load AI result", "AI ফল আনো")) }
                    }
                    if (vm.designAiStatus.isNotBlank()) Text(vm.designAiStatus, color = ST_GOLD, fontSize = 12.sp)
                    if (vm.designBusy) Text(tr(lang, "Please wait up to 40 seconds…", "সর্বোচ্চ ৪০ সেকেন্ড অপেক্ষা করো…"), color = ST_MUT, fontSize = 12.sp)
                }
                "data" -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            try {
                                clipboard.setText(AnnotatedString(DesignSanitizer.toJson(draft)))
                                note("Design JSON copied. Paste it anywhere to keep a backup.", "ডিজাইন JSON কপি হয়েছে। ব্যাকআপ রাখতে যেকোনো জায়গায় পেস্ট করো।")
                            } catch (e: Exception) { note("Could not copy.", "কপি করা যায়নি।") }
                        }, colors = ButtonDefaults.buttonColors(containerColor = ST_GOLD, contentColor = ST_BG)) { Text(tr(lang, "Export (copy JSON)", "এক্সপোর্ট (JSON কপি)")) }
                        OutlinedButton(onClick = {
                            try { importText = clipboard.getText()?.text.orEmpty(); if (importText.isBlank()) note("Clipboard is empty.", "ক্লিপবোর্ড খালি।") }
                            catch (e: Exception) { note("Could not read clipboard.", "ক্লিপবোর্ড পড়া যায়নি।") }
                        }, colors = ButtonDefaults.outlinedButtonColors(contentColor = ST_FG)) { Text(tr(lang, "Paste from clipboard", "ক্লিপবোর্ড থেকে পেস্ট")) }
                    }
                    OutlinedTextField(
                        value = importText, onValueChange = { importText = it },
                        label = { Text(tr(lang, "Paste design JSON here", "এখানে ডিজাইন JSON পেস্ট করো")) },
                        modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 7,
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ST_FG, unfocusedTextColor = ST_FG, focusedBorderColor = ST_GOLD, unfocusedBorderColor = Color(0xFF2A3E5E), cursorColor = ST_GOLD)
                    )
                    Button(onClick = {
                        val r = DesignSanitizer.applyJson(importText, draft)
                        when {
                            r.error != null -> note("Import failed: ${r.error}. Old design stays.", "ইমপোর্ট ব্যর্থ: ${r.error}। পুরনো ডিজাইন অটুট।")
                            r.changedKeys == 0 -> note("No valid design fields in that JSON. Old design stays.", "JSON-এ বৈধ ডিজাইন নেই। পুরনো ডিজাইন অটুট।")
                            else -> { draft = r.config; note("Imported (${r.changedKeys} settings). Press Save.", "ইমপোর্ট হয়েছে (${r.changedKeys}টি সেটিং)। Save চাপো।") }
                        }
                    }, colors = ButtonDefaults.buttonColors(containerColor = ST_GOLD, contentColor = ST_BG)) { Text(tr(lang, "Import into studio", "স্টুডিওতে ইমপোর্ট")) }
                    Text(
                        tr(lang, "Custom CSS is not supported on the phone. Everything else (colors, fonts, sun, orbit, stars, layout, labels, sections) is saved in this design.", "কাস্টম CSS ফোনে সমর্থিত নয়। বাকি সব (রঙ, ফন্ট, সূর্য, অরবিট, তারা, লেআউট, লেবেল, সেকশন) এই ডিজাইনে সেভ হয়।"),
                        color = ST_MUT, fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ColorRow(en: String, bn: String, value: String, onValue: (String) -> Unit) {
    val lang = Languages.resolve("bn")
    var text by remember(value) { mutableStateOf(value) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(tr(lang, en, bn), color = ST_FG, fontSize = 13.sp, modifier = Modifier.width(120.dp))
        Box(Modifier.width(26.dp).height(26.dp).background(designColor(text, ST_PANEL), RoundedCornerShape(8.dp)).border(1.dp, ST_MUT, RoundedCornerShape(8.dp)))
        Spacer(Modifier.width(8.dp))
        OutlinedTextField(
            value = text, onValueChange = { v ->
                text = v.take(9)
                val t = text.trim()
                if (Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$").matches(t)) onValue(t.uppercase())
            },
            singleLine = true, modifier = Modifier.weight(1f),
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = ST_FG, unfocusedTextColor = ST_FG, focusedBorderColor = ST_GOLD, unfocusedBorderColor = Color(0xFF2A3E5E), cursorColor = ST_GOLD)
        )
    }
}

@Composable
private fun SliderRow(en: String, bn: String, value: Float, min: Float, max: Float, int: Boolean = false, onChange: (Float) -> Unit) {
    val lang = Languages.resolve("bn")
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Text(tr(lang, en, bn), color = ST_FG, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(if (int) value.toInt().toString() else String.format("%.2f", value), color = ST_GOLD, fontSize = 12.sp)
        }
        Slider(value = value.coerceIn(min, max), onValueChange = { onChange(if (int) it.roundToInt().toFloat() else (it * 100).roundToInt() / 100f) }, valueRange = min..max)
    }
}

@Composable
private fun ToggleRow(en: String, bn: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val lang = Languages.resolve("bn")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(tr(lang, en, bn), color = ST_FG, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}
