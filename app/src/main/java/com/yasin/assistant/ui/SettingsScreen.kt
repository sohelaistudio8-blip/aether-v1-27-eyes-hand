package com.yasin.assistant.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.data.DeviceScanner
import com.yasin.assistant.data.Providers
import com.yasin.assistant.service.OverlayService
import com.yasin.assistant.service.WakeService
import com.yasin.assistant.util.VoicePrint
import com.yasin.assistant.util.isAccessibilityEnabled
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, onOpenVirtual: () -> Unit = {}) {
    val lang = Texts.resolve(vm.language)
    val t = Texts.get(lang)
    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }
    var showVoiceDiag by remember { mutableStateOf(false) }
    // 1.22.0: full-screen Multi-Brain model selector panel.
    var showBrainPanel by remember { mutableStateOf(false) }
    var voiceEdit by remember { mutableStateOf<Pair<String, String>?>(null) }
    var localTick by remember { mutableIntStateOf(0) }
    val resumeTick = rememberResumeTick()
    val key = resumeTick + localTick
    val scope = rememberCoroutineScope()

    LaunchedEffect(resumeTick) {
        if (resumeTick > 0) vm.rescanDevice()
    }

    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localTick++ }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localTick++ }
    val callPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localTick++ }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localTick++ }
    val contactsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localTick++ }
    val phoneStatePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localTick++ }
    val callLogPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localTick++ }
    val smsPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localTick++ }

    val pkg = context.packageName
    val accOn = remember(key) { isAccessibilityEnabled(context) }
    val overlayOn = remember(key) { Settings.canDrawOverlays(context) }
    val micOn = remember(key) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val notifOn = remember(key) {
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val callOn = remember(key) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    }
    val camOn = remember(key) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    val contactsOn = remember(key) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }
    val phoneStateOn = remember(key) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
    }
    val callLogOn = remember(key) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
    }
    val smsOn = remember(key) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
    }
    val batteryOn = remember(key) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(pkg)
    }
    val floatOn = remember(key) { OverlayService.running }
    val notifListenerOn = remember(key) {
        try {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            flat.contains(context.packageName)
        } catch (e: Exception) { false }
    }
    val writeSettingsOn = remember(key) {
        try { Settings.System.canWrite(context) } catch (e: Exception) { false }
    }

    fun open(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            // some phones do not have this settings page
        }
    }

    if (showBrainPanel) {
        BrainPanelScreen(vm) { showBrainPanel = false }
        return
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AetherLogo(30.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            t.settings,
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
            if (showVoiceDiag) VoiceDiagnosticScreen(vm) { showVoiceDiag = false }
            // OMNIDESK (first milestone): Virtual Computer dashboard.
            Appear(0) {
                GlowCard {
                    Text(tr(lang, "Virtual Computer (OMNIDESK)", "ভার্চুয়াল কম্পিউটার (OMNIDESK)"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(
                        tr(lang, "Server URL, token, start/stop, live screen, task status and commands for Jarvis's virtual computer.", "Jarvis-এর ভার্চুয়াল কম্পিউটারের সার্ভার URL, টোকেন, শুরু/বন্ধ, লাইভ স্ক্রিন, কাজের অবস্থা আর কমান্ড।"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = onOpenVirtual) { Text(tr(lang, "Open Virtual Computer", "ভার্চুয়াল কম্পিউটার খুলুন")) }
                }
            }
            // ----- API key -----
            Appear(0) {
                GlowCard {
                    Text(t.apiTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(
                        Providers.byId(vm.providerId).name + "  ·  " + vm.model,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        if (vm.hasKey) t.keySaved else t.noKeyShort,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (vm.hasKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { showDialog = true }) { Text(t.setApiKey) }
                        TextButton(onClick = { showBrainPanel = true }) { Text(tr(lang, "Multi-Brain panel", "মাল্টি-ব্রেইন প্যানেল")) }
                    }
                    Text(
                        tr(lang, "Active brain: ", "সক্রিয় ব্রেইন: ") + vm.activeBrainLabel(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    BiHint(
                        "আপনার মূল AI কী। AETHER এটা দিয়ে উত্তর দেয় আর ফোনের কাজ চালায়। কী এই ফোনেই থাকে।",
                        "Your main AI key. AETHER uses it to answer and to run phone actions. The key stays on this phone."
                    )
                }
            }

            // ----- Model names and keys for each provider (fallback + Test key) -----
            Appear(1) {
                ProvidersCard(vm, lang)
            }

            // ----- Device profile -----
            Appear(1) {
                GlowCard {
                    Text(tr(lang, "Device profile", "ডিভাইস প্রোফাইল"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    BiHint(
                        "এই ফোন সম্পর্কে AETHER যা জানে: মডেল, RAM, স্টোরেজ আর কোন অ্যাপ ইনস্টল আছে। Scan again দিলে নতুন করে দেখে।",
                        "What AETHER knows about this phone: model, RAM, storage and which apps are installed. Scan again refreshes it."
                    )
                    val p = vm.profile
                    if (p == null) {
                        Text(tr(lang, "Scanning the phone…", "ফোন স্ক্যান হচ্ছে…"), style = MaterialTheme.typography.bodySmall)
                    } else {
                        val installed = p.apps.filter { it.installed }.joinToString(", ") { it.label }.ifEmpty { "—" }
                        val missing = p.apps.filter { !it.installed }.joinToString(", ") { it.label }.ifEmpty { "—" }
                        Text("${p.manufacturer} ${p.model} · Android ${p.androidRelease} (API ${p.apiLevel}) · ${p.oemSkin}", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "RAM ${p.ramMb / 1024} GB · ${tr(lang, "free", "খালি")} ${p.freeStorageMb / 1024} GB · ${p.screenW}×${p.screenH}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "${tr(lang, "Speech", "স্পিচ")}: ${if (p.speechAvailable) t.on else t.off} · TTS: " +
                                p.ttsLanguages.take(5).joinToString(", ").ifEmpty { "—" },
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "Overlay: ${if (overlayOn) t.on else t.off} · Accessibility: ${if (accOn) t.on else t.off} · ${tr(lang, "Browser", "ব্রাউজার")}: ${p.browser.ifBlank { "—" }}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(tr(lang, "Installed", "ইনস্টল আছে") + ": " + installed, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(tr(lang, "Not installed", "ইনস্টল নেই") + ": " + missing, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val tips = DeviceScanner.tips(p, lang)
                        for (tip in tips) {
                            Text("• $tip", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = { vm.rescanDevice() }) {
                        Text(tr(lang, "Scan again", "আবার স্ক্যান করুন"))
                    }
                }
            }

            // ----- Language -----
            Appear(2) {
                GlowCard {
                    Text(t.languageTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    BiHint(
                        "AETHER আর অ্যাপ কোন ভাষায় কথা বলবে। ডিফল্টে ফোনের ভাষা অনুসরণ করে।",
                        "The language AETHER and the app use. System follows the phone language."
                    )
                    LangRow(t.langSystem, vm.language == "system") { vm.changeLanguage("system") }
                    for (opt in Languages.options) {
                        LangRow(opt.nativeName, vm.language == opt.code) { vm.changeLanguage(opt.code) }
                    }
                }
            }

            // ----- Persona -----
            Appear(3) {
                GlowCard {
                    Text(tr(lang, "AETHER persona", "AETHER-এর ব্যক্তিত্ব"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    BiHint(
                        "AETHER কেমন ব্যবহার করবে: বন্ধুসুলভ (উষ্ণ বন্ধু), কিউট (নরম আর দুষ্টু), গার্লফ্রেন্ড স্টাইল (কাছের আর যত্নশীল), নিজের মতো (আপনার লেখা নির্দেশনা)।",
                        "How AETHER behaves: Friendly (warm friend), Cute (soft and playful), Girlfriend-style (close and caring), Custom (your own words)."
                    )
                    val personaDefs = listOf(
                        Triple("friendly", tr(lang, "Friendly", "বন্ধুসুলভ"), tr(lang, "Friendly", "বন্ধুসুলভ")),
                        Triple("cute", tr(lang, "Cute", "কিউট"), tr(lang, "Cute", "কিউট")),
                        Triple("girlfriend", tr(lang, "Girlfriend-style", "গার্লফ্রেন্ড স্টাইল"), tr(lang, "Girlfriend-style", "গার্লফ্রেন্ড স্টাইল")),
                        Triple("custom", tr(lang, "Custom", "নিজের মতো"), tr(lang, "Custom", "নিজের মতো"))
                    ).sortedByDescending { if (vm.isPersonaFavorite(it.first)) 1 else 0 }
                    personaDefs.forEach { pd ->
                        val fav = vm.isPersonaFavorite(pd.first)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                                PersonaRow(pd.second, vm.persona == pd.first) { vm.selectPersona(pd.first) }
                            }
                            TextButton(onClick = { vm.togglePersonaFavorite(pd.first) }) {
                                Text(
                                    if (fav) "★" else "☆",
                                    color = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }
                    BiHint(
                        "তারকা দিলে পার্সোনা আগে দেখায় আর ★ চিহ্ন থাকে। বদলাতে তারায় চাপুন।",
                        "A starred persona shows first and gets a ★ mark. Tap the star to change it."
                    )
                    if (vm.persona == "custom") {
                        OutlinedTextField(
                            value = vm.personaCustom,
                            onValueChange = { vm.changePersonaCustom(it) },
                            label = { Text(tr(lang, "Write AETHER's instructions", "AETHER-এর নির্দেশনা লিখুন")) },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        BiHint(
                            "নিজের মতো পার্সোনা বাছলে AETHER এই লেখা অনুযায়ী ব্যবহার করবে।",
                            "When Custom is chosen, AETHER follows these words."
                        )
                    }
                }
            }

            // ----- Voice -----
            Appear(4) {
                GlowCard {
                    Text(t.voiceTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(t.speakReplies, modifier = Modifier.weight(1f))
                        ASwitch(checked = vm.speakReplies, onCheckedChange = { vm.changeSpeakReplies(it) })
                    }
                    BiHint(
                        "চালু থাকলে AETHER-এর লেখা উত্তর আর লাইভ কল গলায় শুনবেন। বন্ধ থাকলে শুধু লেখা আসে।",
                        "When on, AETHER replies are read aloud and live calls speak. When off, replies are text only."
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tr(lang, "Phone control during call", "কলে থাকতে থাকতে ফোন নিয়ন্ত্রণ"), modifier = Modifier.weight(1f))
                        ASwitch(checked = vm.callPhoneControl, onCheckedChange = { vm.changeCallPhoneControl(it) })
                    }
                    BiHint(
                        "চালু থাকলে লাইভ কলে কথা বলতে বলতে AETHER আপনাকে ফোনও চালিয়ে দেখাতে পারে। বন্ধ থাকলে কল শুধু কথা বলে।",
                        "When on, AETHER can control the phone for you during a live call. When off, the call only talks."
                    )
                    Text(
                        tr(
                            lang,
                            "AETHER speaks in this order: ElevenLabs Swati S (primary), then Gemini TTS, then the phone's own TTS ONLY as an emergency backup when the switch below is on. Microsoft Edge TTS is disabled for security. If the premium voices fail and the phone backup is off, AETHER shows the text reply and says the voice is unavailable. It never switches to the robotic voice silently.",
                            "AETHER এই ক্রমে বলে: ElevenLabs Swati S (প্রধান), তারপর Gemini TTS, শেষে ফোনের নিজের TTS শুধু ইমার্জেন্সি ব্যাকআপ হিসেবে (নিচের সুইচ চালু থাকলে)। Microsoft Edge TTS নিরাপত্তার জন্য বন্ধ। প্রিমিয়াম গলা কাজ না করলে আর ফোন ব্যাকআপ বন্ধ থাকলে AETHER লেখা উত্তর দেখায় আর বলে গলা পাওয়া যাচ্ছে না। চুপচাপ রোবটিক গলায় বদলায় না।"
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(tr(lang, "Voice gender", "ভয়েসের গলার ধরন"), style = MaterialTheme.typography.titleSmall)
                    BiHint(
                        "স্বাভাবিক = মিষ্টি মেয়ের গলা (Swati S)। মেয়ের গলা বা ছেলের গলাও বাছতে পারেন।",
                        "Default is the sweet female voice (Swati S). You can also pick female or male."
                    )
                    PersonaRow(tr(lang, "Default", "স্বাভাবিক"), vm.voiceGender == "default") { vm.changeVoiceGender("default") }
                    PersonaRow(tr(lang, "Female", "মেয়ের গলা"), vm.voiceGender == "female") { vm.changeVoiceGender("female") }
                    PersonaRow(tr(lang, "Male", "ছেলের গলা"), vm.voiceGender == "male") { vm.changeVoiceGender("male") }
                    Spacer(Modifier.height(8.dp))
                    Text(tr(lang, "Voice for AETHER and each persona", "AETHER আর প্রতিটি পার্সোনার ভয়েস"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        tr(lang, "Choose the online voice id for AETHER and a different one for each persona (an ElevenLabs voice id, or leave empty for the default Laura voice). Used in chat, live call and team call.", "AETHER-এর জন্য অনলাইন ভয়েস আইডি বাছুন, আর প্রতিটি পার্সোনার জন্য আলাদা আইডি দিন (ElevenLabs ভয়েস আইডি, বা খালি রাখলে ডিফল্ট Laura ভয়েস)। চ্যাট, লাইভ কল আর টিম কলে কাজ করে।"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    BiHint(
                        "প্রতিটি সারিতে Voice চেপে সেই পার্সোনার আলাদা গলা বাছুন। খালি রাখলে ডিফল্ট গলা বসে।",
                        "Tap Voice on a row to pick a separate voice for that persona. Empty uses the default voice."
                    )
                    val voiceVer = vm.voiceProfilesVersion
                    val voiceRows = listOf(
                        vm.aetherVoiceKey() to tr(lang, "AETHER (all personas)", "AETHER (সব পার্সোনা)"),
                        vm.personaVoiceKey("friendly") to tr(lang, "Friendly", "বন্ধুসুলভ"),
                        vm.personaVoiceKey("cute") to tr(lang, "Cute", "কিউট"),
                        vm.personaVoiceKey("girlfriend") to tr(lang, "Girlfriend-style", "গার্লফ্রেন্ড স্টাইল"),
                        vm.personaVoiceKey("custom") to tr(lang, "Custom", "নিজের মতো")
                    )
                    voiceRows.forEach { (keyId, label) ->
                        val summary = remember(keyId, voiceVer, vm.language, vm.persona) { voiceSummary(vm, lang, keyId) }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { voiceEdit = keyId to label }) { Text(tr(lang, "Voice", "ভয়েস")) }
                        }
                    }
                }
            }

            // ----- Voice engine (optional external voice) -----
            Appear(5) {
                VoiceEngineCard(vm, lang)
                VoiceBackendCard(vm, lang)
            }

            // ----- Phone setup -----
            Appear(6) {
                GlowCard {
                    Text(t.setupTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(t.vivoNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    PermRow(
                        t.permAccessibility, accOn, t, t.openBtn,
                        hintBn = "AETHER-কে স্ক্রিন পড়তে আর বাটনে চাপতে দেয়। ফোরগ্রাউন্ড সার্ভিসে চলে, চালু থাকলে নিজেই সক্রিয় থাকে।",
                        hintEn = "Lets AETHER read the screen and tap buttons for you. It runs in a foreground service and stays on by itself."
                    ) {
                        open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    if (!accOn) {
                        Text(
                            tr(lang, "Short steps: tap Open, find Downloaded apps > AETHER, turn it on, then come back. The state above is read fresh from the phone.", "ছোট ধাপ: Open চাপুন, Downloaded apps > AETHER খুঁজে চালু করুন, তারপর ফিরে আসুন। উপরের অবস্থাটা ফোন থেকে নতুন করে পড়া হয়।"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    PermRow(
                        t.permOverlay, overlayOn, t, t.allowBtn,
                        hintBn = "অন্য অ্যাপের ওপরে ফ্লোটিং বাটন, সাইড গ্লো আর ছোট অনুমোদনের বাবল দেখাতে দেয়।",
                        hintEn = "Lets the floating button, side glow and small approval bubble show on top of other apps."
                    ) {
                        open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg")))
                    }
                    Text(
                        tr(lang, "Overlay lets the floating button, the side glow and the small approval bubble stay on top of other apps.", "ওভারলে দিলে ফ্লোটিং বাটন, সাইড গ্লো আর ছোট অনুমোদনের বাবল অন্য অ্যাপের ওপরে থাকতে পারে।"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    PermRow(
                        tr(lang, "Notification access (auto-reply agents)", "নোটিফিকেশন অ্যাক্সেস (অটো-রিপ্লাই এজেন্ট)"),
                        notifListenerOn, t, t.openBtn,
                        hintBn = "শুধু নির্দিষ্ট ব্যক্তির অটো-রিপ্লাই এজেন্টের জন্য দরকার, যাতে নতুন মেসেজ দেখে নিজেই উত্তর দিতে পারে।",
                        hintEn = "Needed only for per-contact auto-reply agents to see new messages and answer by themselves."
                    ) { open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                    Text(
                        tr(lang, "Needed only for per-contact auto-reply agents to see new messages and answer by themselves.", "শুধু নির্দিষ্ট ব্যক্তির অটো-রিপ্লাই এজেন্টের জন্য দরকার, যাতে নতুন মেসেজ দেখে নিজেই উত্তর দিতে পারে।"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    PermRow(
                        tr(lang, "Brightness control (change screen brightness)", "ব্রাইটনেস নিয়ন্ত্রণ (স্ক্রিনের উজ্জ্বলতা বদলানো)"),
                        writeSettingsOn, t, t.allowBtn,
                        hintBn = "আপনি বললে AETHER স্ক্রিনের উজ্জ্বলতা বদলাতে পারবে। ফোনের অন্য কোনো সেটিংস বদলায় না।",
                        hintEn = "Lets AETHER change screen brightness when you ask. Nothing else in the phone settings is changed."
                    ) { open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$pkg"))) }
                    Text(
                        tr(lang, "Lets AETHER change screen brightness when you ask. Nothing else in the phone settings is changed.", "আপনি বললে AETHER স্ক্রিনের উজ্জ্বলতা বদলাতে পারবে। ফোনের অন্য কোনো সেটিংস বদলায় না।"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    // Router self-test: checks the active AI model and fallbacks right now.
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr(lang, "AI connection self-test", "AI সংযোগ সেলফ-টেস্ট"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { vm.runRouterSelfTest() }) { Text(tr(lang, "Run test", "পরীক্ষা")) }
                    }
                    BiHint(
                        "এখনই AI মডেল আর ফলব্যাক পরীক্ষা করে দেখে কোনটা কাজ করছে।",
                        "Checks the active AI model and fallbacks right now and says which one works."
                    )
                    if (vm.routerTestResult.isNotBlank()) {
                        val r = vm.routerTestResult
                        Text(
                            when {
                                r == "running" -> tr(lang, "Testing…", "পরীক্ষা হচ্ছে…")
                                r.startsWith("ok:") -> tr(lang, "Working with model: ", "কাজ করছে, মডেল: ") + r.removePrefix("ok:")
                                else -> tr(lang, "Test failed: ", "পরীক্ষা ব্যর্থ: ") + testResultText(lang, r)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (r.startsWith("ok:")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // Voice self-test: really makes speech, plays it, and reports the truth.
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr(lang, "Voice self-test", "গলার ভয়েস পরীক্ষা"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(enabled = vm.ttsTestResult != "running", onClick = { vm.runTtsSelfTest() }) {
                            Text(if (vm.ttsTestResult == "running") tr(lang, "Testing…", "পরীক্ষা হচ্ছে…") else tr(lang, "Run test", "পরীক্ষা"))
                        }
                    }
                    BiHint(
                        "এখনই একটা ছোট বাংলা বাক্য গলায় বানিয়ে শোনায়। শব্দ না এলে সত্যিটাই এখানে লেখে।",
                        "Makes a short Bangla line with the voice and plays it now. It says honestly if no sound comes."
                    )
                    if (vm.ttsTestResult.isNotBlank()) {
                        val r = vm.ttsTestResult
                        val ok = r.startsWith("ok:")
                        val msg = when {
                            r == "running" -> tr(lang, "Testing the voice now…", "এখন গলা পরীক্ষা হচ্ছে…")
                            r == "ok:elevenlabs" -> tr(lang, "Voice works: ElevenLabs played the line.", "গলা কাজ করছে: ElevenLabs বাক্যটা শোনাল।")
                            r == "ok:gemini" -> tr(lang, "Voice works: Gemini TTS played the line.", "গলা কাজ করছে: Gemini TTS বাক্যটা শোনাল।")
                            r == "ok:edge" -> tr(lang, "Microsoft Edge TTS is disabled in this build.", "এই বিল্ডে Microsoft Edge TTS বন্ধ আছে।")
                            r == "ok:local" -> tr(lang, "Voice works with the EMERGENCY phone TTS backup. Premium voice failed; the reason is in the Voice log.", "ইমার্জেন্সি ফোনের TTS ব্যাকআপ দিয়ে শব্দ হয়েছে। প্রিমিয়াম গলা কাজ করেনি; কারণ ভয়েস লগে আছে।")
                            r == "key_empty" -> tr(lang, "No ElevenLabs or Gemini key is saved and no sound came out. Add a key above; the phone backup is the only other option.", "ElevenLabs বা Gemini কী সেভ নেই আর কোনো শব্দও আসেনি। উপরে কী দিন; অন্যভাবে শুধু ফোনের ব্যাকআপ আছে।")
                            else -> tr(lang, "No sound came out (ElevenLabs, Gemini, phone TTS emergency backup). The real error is shown below and in the Voice log.", "কোনো শব্দ আসেনি (ElevenLabs, Gemini, ফোনের ইমার্জেন্সি TTS ব্যাকআপ)। আসল কারণ নিচে আর ভয়েস লগে আছে।")
                        }
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (vm.ttsTestDetail.isNotBlank()) {
                            Text(
                                vm.ttsTestDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    // 1.16: one button runs the full voice chain and says the real reason after each step.
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr(lang, "Fix voice (full check)", "ভয়েস ঠিক করো"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(enabled = !vm.voiceFixRunning, onClick = { vm.runVoiceFix() }) {
                            Text(if (vm.voiceFixRunning) tr(lang, "Checking…", "দেখছি…") else tr(lang, "Fix voice", "ভয়েস ঠিক করো"))
                        }
                    }
                    BiHint(
                        "কী সেভ আছে, সার্ভার কী নেয়, অডিও আসে কি না আর ফোনে বাজে কি না — পুরো ধাপ একসাথে দেখে, যেটা আগে সত্যিই শব্দ দেয় সেটাই সক্রিয় গলা করে।",
                        "Checks key saved, key accepted, audio received and audio played in one go, and makes the first engine that really plays the active voice."
                    )
                    if (vm.voiceFixLines.isNotEmpty()) {
                        vm.voiceFixLines.forEach { line ->
                            Text(
                                line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    // 1.17: approved local phone voice fallback (OFF by default since 1.20.1), used only after both online voices fail.
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr(lang, "Phone voice backup", "ফোনের গলায় ব্যাকআপ"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        ASwitch(checked = vm.localTtsBackupOn, onCheckedChange = { vm.setLocalTtsBackup(it) })
                    }
                    BiHint(
                        "ডিফল্টভাবে বন্ধ। চালু করলে ElevenLabs Swati S আর Gemini TTS কাজ না করলে ফোনের নিজের গলা শুধু ইমার্জেন্সি ব্যাকআপ হিসেবে চেষ্টা হবে। বন্ধ থাকলে AETHER লেখা উত্তর দেখাবে আর \"Voice Unavailable\" লিখবে।",
                        "Off by default. When you turn it on and ElevenLabs Swati S and Gemini TTS both fail, AETHER tries the phone's own voice as an emergency backup. When it is off, AETHER shows the text reply and says Voice Unavailable."
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr(lang, "Voice diagnostics (10 tests + voice log)", "ভয়েস ডায়াগনস্টিক (১০ পরীক্ষা + ভয়েস লগ)"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { showVoiceDiag = true }) { Text(tr(lang, "Open", "খুলুন")) }
                    }
                    BiHint(
                        "ফোনে ১০টি ভয়েস পরীক্ষা চালায় (মাইক PCM, STT, TTS, অডিও ফোকাস, নেটওয়ার্ক) আর আসল কারণ লগ করে। ফোনে চালানোর আগে ফল NOT TESTED থাকে।",
                        "Runs the 10 voice tests on this phone (mic PCM, STT, TTS, audio focus, network) and logs the real cause. Results stay NOT TESTED until you run them on the phone."
                    )
                    if (vm.voiceLogText.isNotBlank()) {
                        Text(
                            tr(lang, "Voice log (last attempts: engine, model, HTTP, bytes, play yes/no, error)", "গলার ভয়েস লগ (শেষ চেষ্টা: ইঞ্জিন, মডেল, HTTP, বাইট, শব্দ হয়েছে কি না, কারণ)"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            vm.voiceLogText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // Phone guard scan runs fully on the phone.
                    var guardBusy by remember { mutableStateOf(false) }
                    var guardText by remember { mutableStateOf("") }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(lang, "Phone guard scan", "ফোন গার্ড স্ক্যান"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(enabled = !guardBusy, onClick = {
                            guardBusy = true
                            scope.launch {
                                guardText = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    try { com.yasin.assistant.tools.ToolExecutor(context).phoneGuardScan() } catch (e: Exception) { "Error" }
                                }
                                guardBusy = false
                            }
                        }) { Text(if (guardBusy) tr(lang, "Scanning…", "স্ক্যান হচ্ছে…") else tr(lang, "Scan", "স্ক্যান")) }
                    }
                    BiHint(
                        "ফোনে ঝুঁকির অনুমতি, ওভারলে অ্যাপ আর ব্যাটারি অবস্থা দেখে। পুরোটা ফোনেই চলে।",
                        "Checks risky app permissions, overlay apps and battery state. Runs fully on the phone."
                    )
                    if (guardText.isNotBlank()) {
                        Text(guardText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // 1.18: keep alive on Funtouch OS. Android cannot change these from code; open the real pages once.
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr(lang, "Keep running in background", "ব্যাকগ্রাউন্ডে চলতে দাও"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            try { com.yasin.assistant.util.OemKeepAlive.openBest(context) } catch (e: Exception) {}
                        }) { Text(tr(lang, "Open settings", "সেটিংস খুলুন")) }
                    }
                    BiHint(
                        com.yasin.assistant.util.OemKeepAlive.manualSteps("bn"),
                        com.yasin.assistant.util.OemKeepAlive.manualSteps("en")
                    )
                    CentersSection(vm, lang)
                    PermRow(
                        t.permMic, micOn, t, t.allowBtn,
                        hintBn = "ভয়েসে কথা বললে আপনার গলা রেকর্ড করে অনলাইন স্পিচ-টু-টেক্সটে পাঠাতে দেয়।",
                        hintEn = "Lets AETHER record your voice when you talk and send it to online speech-to-text."
                    ) {
                        micPerm.launch(Manifest.permission.RECORD_AUDIO)
                    }
                    PermRow(
                        t.permNotif, notifOn, t, t.allowBtn,
                        hintBn = "AETHER-এর নোটিফিকেশন দেখাতে দেয় (সক্রিয় থাকার নোটিশ, দৈনিক রিপোর্ট, এজেন্টের খবর)।",
                        hintEn = "Lets AETHER show its notifications (active notice, daily report, agent news)."
                    ) {
                        if (Build.VERSION.SDK_INT >= 33) {
                            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))
                        }
                    }
                    PermRow(
                        t.permCall, callOn, t, t.allowBtn,
                        hintBn = "আপনি বললে AETHER নিজে কল করতে পারবে (আগে অনুমোদনের কার্ড আসে)।",
                        hintEn = "Lets AETHER make calls for you when you ask (an approval card comes first)."
                    ) {
                        callPerm.launch(Manifest.permission.CALL_PHONE)
                    }
                    PermRow(
                        tr(lang, "Camera (look at photos)", "ক্যামেরা (ছবি দেখা)"), camOn, t, t.allowBtn,
                        hintBn = "ছবি তোলে AI-কে দেখাতে দেয়, যখন আপনি বলে \"ক্যামেরায় কী আছে দেখো\"।",
                        hintEn = "Lets AETHER take a photo and let the AI look at it when you ask."
                    ) {
                        camPerm.launch(Manifest.permission.CAMERA)
                    }
                    PermRow(
                        tr(lang, "Contacts (call/SMS by name)", "কন্টাক্ট (নাম ধরে কল/SMS)"), contactsOn, t, t.allowBtn,
                        hintBn = "নাম ধরে কল বা SMS পাঠাতে আসল নম্বর খুঁজতে দেয়। নম্বর বানায় না।",
                        hintEn = "Lets AETHER find the real number for a contact name. It never invents a number."
                    ) {
                        contactsPerm.launch(Manifest.permission.READ_CONTACTS)
                    }
                    PermRow(
                        tr(lang, "Phone state (announce caller)", "ফোন স্টেট (কলারের নাম বলা)"), phoneStateOn, t, t.allowBtn,
                        hintBn = "কল এলে বুঝতে দেয়, যাতে AETHER কলারের নাম গলায় বলতে পারে।",
                        hintEn = "Lets AETHER notice an incoming call so it can say who is calling."
                    ) {
                        phoneStatePerm.launch(Manifest.permission.READ_PHONE_STATE)
                    }
                    PermRow(
                        tr(lang, "Call log (read caller number)", "কল লগ (কলারের নম্বর পড়া)"), callLogOn, t, t.allowBtn,
                        hintBn = "কলারের নম্বর পড়ে মিসড কলে স্বয়ংক্রিয় SMS পাঠাতে দেয়।",
                        hintEn = "Lets AETHER read the caller's number so the missed-call auto-SMS can reach them."
                    ) {
                        callLogPerm.launch(Manifest.permission.READ_CALL_LOG)
                    }
                    PermRow(
                        tr(lang, "SMS (missed-call auto-SMS)", "SMS (মিসড কলে স্বয়ংক্রিয় SMS)"), smsOn, t, t.allowBtn,
                        hintBn = "মিসড কলে নিজে থেকে একটা SMS পাঠাতে দেয়। SMS চার্জ লাগতে পারে।",
                        hintEn = "Lets AETHER send one SMS after a missed call. SMS charges may apply."
                    ) {
                        smsPerm.launch(Manifest.permission.SEND_SMS)
                    }
                    PermRow(
                        t.permBattery, batteryOn, t, t.openBtn,
                        hintBn = "ফোনের ব্যাটারি সেভার AETHER-কে বন্ধ না করলে ব্যাকগ্রাউন্ডের কাজ আর কল চলতে থাকে।",
                        hintEn = "Stops the phone battery saver from closing AETHER, so background work and calls keep running."
                    ) {
                        try {
                            open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg")))
                        } catch (e: Exception) {
                            open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }
                    PermRow(
                        t.permAutoStart, false, t, t.openBtn,
                        hintBn = "ফোন রিস্টার্ট হলে AETHER নিজে থেকে চালু হতে দেয়। Vivo ফোনে অ্যাপ সেটিংস থেকে চালু করতে হয়।",
                        hintEn = "Lets AETHER start by itself after a phone restart. On Vivo phones this is in the app settings."
                    ) {
                        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
                    }
                }
            }

            // ----- Floating button -----
            Appear(7) {
                GlowCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.floatingTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            Text(t.floatingDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            BiHint(
                                "চালু থাকলে অন্য অ্যাপের ওপর একটা ছোট ভাসমান বাটন থাকে; চাপলে AETHER খোলে। ওভারলে অনুমতি লাগে।",
                                "When on, a small floating button stays over other apps; tap it to open AETHER. Needs overlay permission."
                            )
                        }
                        ASwitch(
                            checked = floatOn,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    if (Settings.canDrawOverlays(context)) {
                                        ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))
                                    } else {
                                        open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg")))
                                    }
                                } else {
                                    context.stopService(Intent(context, OverlayService::class.java))
                                }
                                localTick++
                            }
                        )
                    }
                }
            }

            // ----- Edge glow -----
            Appear(8) {
                GlowCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.edgeGlowTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            Text(t.edgeGlowDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            BiHint(
                                "AETHER কোন কাজ চালানোর সময় স্ক্রিনের কিনারায় নীল আলো দেখায়, বুঝতে পারেন কাজ চলছে।",
                                "Shows a blue glow at the screen edge while AETHER runs a task, so you know it is working."
                            )
                        }
                        ASwitch(
                            checked = vm.edgeGlow,
                            onCheckedChange = { vm.changeEdgeGlow(it) }
                        )
                    }
                }
            }
            // ----- Voice wake by name -----
            Appear(9) {
                WakeCard(vm, lang, micOn, context) {
                    micPerm.launch(Manifest.permission.RECORD_AUDIO)
                }
            }

            // ----- AETHER starts conversations -----
            Appear(10) {
                ProactiveCard(vm, lang)
            }

            // ----- Telegram updates -----
            Appear(11) {
                TelegramCard(vm, lang)
            }

            // ----- Business: payment details -----
            Appear(12) {
                PaymentCard(vm, lang)
            }

            // ----- Daily report -----
            Appear(13) {
                DailyReportCard(vm, lang)
            }

            // ----- Backup and restore -----
            Appear(14) {
                BackupCard(vm, lang)
            }

            // ----- Video tools -----
            Appear(15) {
                VideoCard(vm, lang)
            }

            // ----- 1.7: screen watch, call help, Termux -----
            Appear(16) {
                ExtrasCard(vm, lang)
            }

            // ----- 1.8: privacy note -----
            Appear(17) {
                PrivacyCard(lang)
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (showDialog) {
        ApiKeyDialog(vm, t, lang, onClose = { showDialog = false })
    }
    voiceEdit?.let { (keyId, label) ->
        VoicePickerDialog(vm, lang, label, keyId) { voiceEdit = null }
    }
}

@Composable
private fun WakeCard(vm: AppViewModel, lang: String, micOn: Boolean, context: Context, onNeedMic: () -> Unit) {
    val scope = rememberCoroutineScope()
    var showEnroll by remember { mutableStateOf(false) }

    GlowCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(lang, "Voice wake by name", "নাম ধরে ভয়েসে ডাকা"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(
                    tr(lang, "Say \"AETHER\" plus your passphrase and AETHER opens and answers by voice. Only when the phone is unlocked and the screen is on. It listens all the time, so it uses battery. Voice matching is rough, not security.", "\"AETHER\" আর আপনার পাসফ্রেজ একসাথে বললে AETHER খুলে গলায় উত্তর দেবে। শুধু ফোন আনলক থাকলে আর স্ক্রিন জ্বললে। সবসময় শোনে, তাই ব্যাটারি বেশি লাগে। গল মেলানো মোটামুটি, নিরাপত্তার জন্য নয়।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ASwitch(
                checked = vm.wakeEnabled,
                onCheckedChange = { on ->
                    if (on) {
                        if (!micOn) {
                            onNeedMic()
                        } else {
                            vm.changeWakeOn(true)
                            try { ContextCompat.startForegroundService(context, Intent(context, WakeService::class.java)) } catch (e: Exception) {}
                        }
                    } else {
                        vm.changeWakeOn(false)
                        try { context.stopService(Intent(context, WakeService::class.java)) } catch (e: Exception) {}
                    }
                }
            )
        }
        BiHint(
            "চালু থাকলে স্ক্রিন জ্বলে আর ফোন আনলক থাকা অবস্থায় \"AETHER\" আর পাসফ্রেজ শুনে উত্তর দেয়। সবসময় শোনে, তাই ব্যাটারি বেশি লাগে।",
            "When on, it listens while the screen is on and unlocked, and answers when you say AETHER plus your passphrase. Always listening uses more battery."
        )
        Text(
            if (vm.wakePitch > 0f) tr(lang, "Voice profile: enrolled (~${vm.wakePitch.toInt()} Hz)", "ভয়েস প্রোফাইল: তৈরি (~${vm.wakePitch.toInt()} Hz)")
            else tr(lang, "Voice profile: not enrolled", "ভয়েস প্রোফাইল: এখনো তৈরি হয়নি"),
            style = MaterialTheme.typography.bodySmall,
            color = if (vm.wakePitch > 0f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { showEnroll = true }) { Text(if (vm.wakePitch > 0f) tr(lang, "Re-enroll voice", "আবার গল তৈরি করুন") else tr(lang, "Enroll voice", "গল তৈরি করুন")) }
            if (vm.wakePitch > 0f) {
                TextButton(onClick = { vm.changeWakePitch(0f) }) { Text(tr(lang, "Reset", "মুছুন")) }
            }
        }
        OutlinedTextField(
            value = vm.wakePassphrase,
            onValueChange = { vm.changeWakePhrase(it) },
            label = { Text(tr(lang, "Passphrase (say after AETHER)", "পাসফ্রেজ (AETHER-এর সাথে বলুন)")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        BiHint(
            "AETHER-এর পরে যে শব্দ বলবেন সেটাই পাসফ্রেজ। শুধু আপনিই জানুন।",
            "This is the word you say after AETHER to wake it. Keep it to yourself."
        )
    }

    if (showEnroll) {
        var samples by remember { mutableStateOf(listOf<Float>()) }
        var busy by remember { mutableStateOf(false) }
        var note by remember { mutableStateOf("") }
        Dialog(onDismissRequest = { showEnroll = false }) {
            Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF0A1020), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr(lang, "Enroll your voice", "আপনার গল তৈরি করুন"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    Text(
                        tr(lang, "Say a full sentence in a normal voice, for example: \"আমি ইয়াসিন, আমার সহকারী AETHER\". Record it 3 times. It only saves a rough pitch number on this phone.", "স্বাভাবিক গলায় একটা পুরো বাক্য বলুন, যেমন: \"আমি ইয়াসিন, আমার সহকারী AETHER\"। ৩ বার রেকর্ড করুন। শুধু একটা আনুমানিক পিচ সংখ্যা এই ফোনে সেভ হয়।"),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(tr(lang, "Samples: ${samples.size} / 3", "নমুনা: ${samples.size} / ৩"), style = MaterialTheme.typography.bodyMedium)
                    if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                if (!micOn) { note = tr(lang, "Microphone permission is needed.", "মাইক্রোফোনের অনুমতি দরকার।"); return@Button }
                                busy = true
                                note = ""
                                scope.launch {
                                    delay(150)
                                    val p = VoicePrint.capturePitch(1800)
                                    busy = false
                                    if (p > 0f) samples = samples + p
                                    else note = tr(lang, "No voice was heard. Try again, a little louder.", "গল শোনা যায়নি। একটু জোরে আবার বলুন।")
                                }
                            },
                            enabled = !busy && samples.size < 3
                        ) { Text(if (busy) tr(lang, "Recording…", "রেকর্ড হচ্ছে…") else tr(lang, "Record", "রেকর্ড")) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showEnroll = false }) { Text(tr(lang, "Close", "বন্ধ")) }
                        Button(
                            onClick = {
                                if (samples.isNotEmpty()) vm.changeWakePitch(samples.average().toFloat())
                                showEnroll = false
                            },
                            enabled = samples.size >= 3
                        ) { Text(tr(lang, "Save profile", "প্রোফাইল সেভ")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProactiveCard(vm: AppViewModel, lang: String) {
    var minutes by remember { mutableStateOf(vm.proactiveMinutes.toString()) }
    GlowCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(lang, "AETHER starts conversations", "AETHER নিজেই কথা শুরু করবে"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(
                    tr(lang, "Greets you at different times of day, checks in on a timer, and comments when the charger is plugged in. In the background it shows a notification; tap it and AETHER speaks the line.", "দিনের বিভিন্ন সময় শুভেচ্ছা জানায়, সময়ে সময়ে খোঁজ নেয়, আর চার্জার লাগালে মন্তব্য করে। ব্যাকগ্রাউন্ডে নোটিফিকেশন দেয়; ট্যাপ করলে AETHER কথাটা বলে।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ASwitch(
                checked = vm.proactive,
                onCheckedChange = { on -> vm.setProactive(on, minutes.toIntOrNull() ?: vm.proactiveMinutes) }
            )
        }
        BiHint(
            "চালু থাকলে AETHER দিনের বিভিন্ন সময়ে নিজে থেকে শুভেচ্ছা বা খোঁজ নেয় আর নোটিফিকেশন দেয়।",
            "When on, AETHER greets you or checks in by itself and shows a notification."
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = minutes,
                onValueChange = { minutes = it.filter { c -> c.isDigit() }.take(4) },
                label = { Text(tr(lang, "Check-in every N minutes (min 15)", "প্রতি N মিনিটে খোঁজ (কমপক্ষে ১৫)")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { vm.setProactive(vm.proactive, minutes.toIntOrNull() ?: vm.proactiveMinutes) }) {
                Text(tr(lang, "Save", "সেভ"))
            }
        }
    }
}

@Composable
private fun TelegramCard(vm: AppViewModel, lang: String) {
    var enabled by remember { mutableStateOf(vm.telegramEnabled) }
    var token by remember { mutableStateOf("") }
    var chatId by remember { mutableStateOf(vm.telegramChatId) }
    var saved by remember { mutableStateOf(false) }
    GlowCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(lang, "Telegram updates (optional)", "টেলিগ্রাম আপডেট (ইচ্ছা হলে)"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(
                    tr(lang, "When a scheduled agent finishes, AETHER sends the result to your Telegram chat. Off by default. Make a bot with @BotFather, paste the bot token and your chat id here.", "সময়সূচি দেওয়া এজেন্টের কাজ শেষ হলে AETHER ফলাফল আপনার টেলিগ্রাম চ্যাটে পাঠায়। ডিফল্টে বন্ধ। @BotFather দিয়ে বট বানিয়ে বট টোকেন আর আপনার চ্যাট আইডি এখানে দিন।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ASwitch(checked = enabled, onCheckedChange = { enabled = it; saved = false })
        }
        BiHint(
            "চালু থাকলে সময়সূচি দেওয়া এজেন্টের কাজ শেষ হলে ফলাফল আপনার টেলিগ্রাম চ্যাটে যায়। বট টোকেন আর চ্যাট আইডি লাগে।",
            "When on, finished scheduled agent work is sent to your Telegram chat. Needs a bot token and your chat id."
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it; saved = false },
            label = { Text(tr(lang, "Bot token", "বট টোকেন")) },
            placeholder = { Text(if (vm.telegramKeySaved) "••••••••" else "") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = chatId,
            onValueChange = { chatId = it; saved = false },
            label = { Text(tr(lang, "Chat id", "চ্যাট আইডি")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (vm.telegramKeySaved) tr(lang, "Token saved", "টোকেন সেভ আছে") else tr(lang, "No token yet", "এখনো টোকেন নেই"),
                style = MaterialTheme.typography.bodySmall,
                color = if (vm.telegramKeySaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                vm.saveTelegram(enabled, token, chatId)
                token = ""
                saved = true
            }) { Text(tr(lang, "Save Telegram", "টেলিগ্রাম সেভ")) }
        }
        if (saved) Text(tr(lang, "Saved", "সেভ হয়েছে"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
}

/** 1.28.0: optional AETHER backend (Cloudflare Worker) WebSocket relay for Gemini Live. */
@Composable
private fun VoiceBackendCard(vm: AppViewModel, lang: String) {
    var url by remember { mutableStateOf(vm.voiceBackendUrl()) }
    var token by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    GlowCard {
        Text(
            tr(lang, "Gemini Live backend (relay)", "Gemini Live ব্যাকএন্ড (রিলে)"),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            tr(
                lang,
                "Optional. When the backend URL and app token are saved, Gemini Live connects through AETHER's own Cloudflare Worker (wss://<backend>/v1/live/ws). The real Gemini API key stays on the server, not in the app. If the backend or Gemini fails, the call continues with Gemini TTS, ElevenLabs, and the phone voice (only if its switch is on).",
                "ইচ্ছা হলে। ব্যাকএন্ড URL আর অ্যাপ টোকেন সেভ থাকলে Gemini Live অ্যাপের নিজের Cloudflare Worker দিয়ে (wss://<backend>/v1/live/ws) যুক্ত হয়। আসল Gemini API কী তখন সার্ভারেই থাকে, অ্যাপে নয়। ব্যাকএন্ড বা Gemini কাজ না করলে কল আগের মতো Gemini TTS, ElevenLabs, আর সুইচ থাকলে ফোনের গলায় চলতে থাকে।"
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = url,
            onValueChange = { url = it; saved = false },
            label = { Text(tr(lang, "Backend URL", "ব্যাকএন্ড URL")) },
            placeholder = { Text("https://aether-backend.xxxxx.workers.dev") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it; saved = false },
            label = { Text(tr(lang, "App token (AETHER_BACKEND_TOKEN)", "অ্যাপ টোকেন (AETHER_BACKEND_TOKEN)")) },
            placeholder = { Text(if (vm.voiceBackendTokenSaved()) "••••••••" else "") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (vm.voiceBackendTokenSaved()) tr(lang, "Backend token saved", "ব্যাকএন্ড টোকেন সেভ আছে") else tr(lang, "No backend token yet", "এখনো ব্যাকএন্ড টোকেন নেই"),
                style = MaterialTheme.typography.bodySmall,
                color = if (vm.voiceBackendTokenSaved()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                vm.saveVoiceBackend(url, token)
                token = ""
                saved = true
            }) { Text(tr(lang, "Save backend", "ব্যাকএন্ড সেভ")) }
        }
        if (saved) Text(tr(lang, "Saved", "সেভ হয়েছে"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        BiHint(
            "URL আর অ্যাপ টোকেন দুটোই থাকলে কল Gemini Live রিলে দিয়ে যাবে, আসল কী সার্ভারেই থাকবে। না থাকলে আগের নিয়মেই চলবে।",
            "With both the URL and app token saved, calls use the Gemini Live relay and the real key stays on the server. Without them, the old path runs."
        )
    }
}

@Composable
private fun VoiceEngineCard(vm: AppViewModel, lang: String) {
    val ver = vm.keysVersion
    var provider by remember { mutableStateOf(if (vm.voiceProvider == "gemini") "gemini" else "elevenlabs") }
    var key by remember { mutableStateOf("") }
    var voiceId by remember { mutableStateOf(vm.voiceId) }
    var saved by remember { mutableStateOf("") }
    var tail by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testMsg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val elevenSaved = remember(ver) { vm.providerKeySaved("elevenlabs") || vm.voiceKeySaved }
    val geminiSaved = remember(ver) { vm.providerKeySaved("gemini") }
    val speed = vm.voiceSpeed
    var myVoices by remember { mutableStateOf<List<com.yasin.assistant.util.VoiceDesign.VoiceInfo>>(emptyList()) }
    var voicesBusy by remember { mutableStateOf(false) }
    var voicesMsg by remember { mutableStateOf("") }
    var voicesErr by remember { mutableStateOf("") }
    var voicesCode by remember { mutableStateOf("") }
    var designError by remember { mutableStateOf("") }
    var designErrorBn by remember { mutableStateOf("") }

    GlowCard {
        Text(tr(lang, "Voice engine", "ভয়েস ইঞ্জিন"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            tr(
                lang,
                "Order: ElevenLabs Swati S (primary), then Gemini TTS, then the phone's own TTS only as an emergency backup (switch above). Microsoft Edge TTS is disabled because it required a hardcoded token (removed for security).",
                "ধাপ: ElevenLabs Swati S (প্রধান), তারপর Gemini TTS, শেষে ফোনের নিজের TTS শুধু ইমার্জেন্সি ব্যাকআপ (উপরের সুইচ)। Microsoft Edge TTS বন্ধ, কারণ তাতে হার্ডকোড টোকেন লাগত (নিরাপত্তার জন্য সরানো হয়েছে)।"
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        PersonaRow("ElevenLabs", provider == "elevenlabs") { provider = "elevenlabs"; saved = ""; testMsg = "" }
        PersonaRow("Gemini TTS", provider == "gemini") { provider = "gemini"; saved = ""; testMsg = "" }
        BiHint(
            "ElevenLabs: স্বাভাবিক গলা, ElevenLabs কী লাগে। Gemini TTS: আপনার Gemini কী দিয়ে গলা বানায়।",
            "ElevenLabs: natural voices, needs an ElevenLabs key. Gemini TTS: makes speech with your Gemini key."
        )
        Text(
            tr(lang, "Active voice now: ", "এখন সক্রিয় গলা: ") + vm.activeVoiceLabel(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
        // 1.25.0: two permanent neural voice identities (Voice A male / Voice B female) with
        // their own saved ElevenLabs Voice IDs, a preview button and language-aware defaults.
        Text(tr(lang, "Voice identity", "ভয়েস পরিচয়"), style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PersonaRow(tr(lang, "Voice A — Male", "ভয়েস A — ছেলে"), vm.voiceIdentitySel == "male") { vm.setVoiceIdentity("male") }
            PersonaRow(tr(lang, "Voice B — Female", "ভয়েস B — মেয়ে"), vm.voiceIdentitySel == "female") { vm.setVoiceIdentity("female") }
        }
        var femaleId by remember { mutableStateOf(vm.voiceIdFemale.ifBlank { vm.voiceId }) }
        var maleId by remember { mutableStateOf(vm.voiceIdMale) }
        OutlinedTextField(
            value = femaleId, onValueChange = { femaleId = it },
            label = { Text(tr(lang, "Voice B (female) ID — empty = Swati S", "ভয়েস B (মেয়ে) আইডি — খালি = Swati S")) },
            placeholder = { Text(com.yasin.assistant.util.VoiceIdentity.FEMALE_ELEVEN_VOICE) },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = maleId, onValueChange = { maleId = it },
            label = { Text(tr(lang, "Voice A (male) ID — empty = Subhajit", "ভয়েস A (ছেলে) আইডি — খালি = Subhajit")) },
            placeholder = { Text(com.yasin.assistant.util.VoiceIdentity.MALE_ELEVEN_VOICE) },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                vm.saveVoiceIdFemale(femaleId); vm.saveVoiceIdMale(maleId)
                voiceId = femaleId.trim(); saved = "ok"
            }) { Text(tr(lang, "Save voice IDs", "ভয়েস আইডি সেভ")) }
            TextButton(onClick = { vm.previewVoiceIdentity("female") }) { Text(tr(lang, "Preview B", "B শোনাও")) }
            TextButton(onClick = { vm.previewVoiceIdentity("male") }) { Text(tr(lang, "Preview A", "A শোনাও")) }
        }
        BiHint(
            "ভয়েস A (ছেলে) ডিফল্ট Subhajit (j5PhP1QJv2DvlhRv3mEv) — ElevenLabs ভয়েস লাইব্রেরিতে বাংলা ছেলের ভয়েস, ২০টি ভাষায় যাচাই করা। পুরনো Sawyer (8dEUmyPMdDdK91vboYih) একটি Default voice যা ৩১ ডিসে. ২০২৬-এ বন্ধ হবে, তাই বদলানো হয়েছে। ভয়েস B (মেয়ে) ডিফল্ট Swati S (q4yUdydpWxqfmkQH7gK7)। নিজের পছন্দের আইডি বসালে সেটাই চলবে।",
            "Voice A (male) defaults to Subhajit (j5PhP1QJv2DvlhRv3mEv), a Bangla male voice in the ElevenLabs voice library verified in 20 languages. The old Sawyer (8dEUmyPMdDdK91vboYih) is a Default voice that expires on 31 Dec 2026, so it was replaced. Voice B (female) defaults to Swati S (q4yUdydpWxqfmkQH7gK7). A saved ID replaces the default."
        )

        OutlinedTextField(
            value = key,
            onValueChange = { key = it; saved = ""; testMsg = "" },
            label = { Text(if (provider == "elevenlabs") tr(lang, "ElevenLabs API key", "ElevenLabs API কী") else tr(lang, "Gemini API key", "Gemini API কী")) },
            placeholder = { Text(if ((provider == "elevenlabs" && elevenSaved) || (provider == "gemini" && geminiSaved)) "••••••••" else "") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        if (provider == "elevenlabs") {
            Text(tr(lang, "Voice presets", "ভয়েস প্রিসেট"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BiHint(
                "এক চাপে গলা বাছুন: Swati মিষ্টি (ডিফল্ট মেয়ের গলা), Swati, Laura, বা ছেলের গলা।",
                "Pick a voice with one tap: Swati sweet (default female), Swati, Laura, or Male."
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { voiceId = "q4yUdydpWxqfmkQH7gK7"; saved = "" }) { Text(tr(lang, "Swati sweet", "Swati মিষ্টি"), style = MaterialTheme.typography.labelSmall) }
                TextButton(onClick = { voiceId = "nUarI71Lei0IFt1ybDm1"; saved = "" }) { Text("Swati", style = MaterialTheme.typography.labelSmall) }
                TextButton(onClick = { voiceId = "FGY2WhTYpPnrIDTdsKH5"; saved = "" }) { Text("Laura", style = MaterialTheme.typography.labelSmall) }
                TextButton(onClick = { voiceId = com.yasin.assistant.util.VoiceIdentity.MALE_ELEVEN_VOICE; saved = "" }) { Text(tr(lang, "Male", "ছেলের গলা"), style = MaterialTheme.typography.labelSmall) }
            }
            OutlinedTextField(
                value = voiceId,
                onValueChange = { voiceId = it; saved = "" },
                label = { Text(tr(lang, "Voice ID (empty = Swati S)", "ভয়েস আইডি (খালি = Swati S)")) },
                placeholder = { Text("q4yUdydpWxqfmkQH7gK7") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                tr(lang, "Bangla tries eleven_v3, eleven_v4_turbo and eleven_v4 first (the ElevenLabs docs list Bengali for these; multilingual v2 does not list Bengali). If one fails or hits 429, the next model, the next key and then Gemini TTS are tried.", "বাংলায় আগে eleven_v3, eleven_v4_turbo আর eleven_v4 চেষ্টা হয় (ElevenLabs-এর ডকুমেন্টেশনে এগুলোর তালিকায় বাংলা আছে; multilingual v2-তে বাংলা নেই)। একটা ব্যর্থ হলে বা 429 এলে পরের মডেল, পরের কী, তারপর Gemini TTS চেষ্টা হয়।"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(tr(lang, "Saved voices (work now; no Voice Design needed)", "সেভ করা গলা (এখনই কাজ করে; Voice Design লাগে না)"), style = MaterialTheme.typography.titleSmall)
            BiHint(
                "Swati S প্রথম পছন্দ। যেকোনো একটায় চাপলে সাথে সাথে AETHER-এর গলা হয়ে যায়।",
                "Swati S is the first choice. Tap any one and it becomes AETHER's voice right away."
            )
            com.yasin.assistant.util.VoiceDesign.PRESET_VOICES.forEach { v ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        v.name + "  (" + v.id.take(8) + "…)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        vm.useElevenVoice(v.id)
                        voiceId = v.id
                        provider = "elevenlabs"
                        saved = "ok"
                        tail = ""
                        designError = ""
                        designErrorBn = ""
                    }) {
                        Text(
                            if (voiceId == v.id) tr(lang, "In use", "চালু আছে") else tr(lang, "Use", "বাছুন"),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !voicesBusy, onClick = {
                    voicesBusy = true
                    voicesMsg = ""
                    voicesErr = ""
                    voicesCode = ""
                    scope.launch {
                        val out = vm.loadElevenVoices()
                        myVoices = out.voices
                        if (out.errorCode.isNotBlank()) {
                            voicesErr = out.errorText
                            voicesCode = out.errorCode
                        } else {
                            voicesMsg = tr(lang, "Loaded ${out.voices.size} voice(s) from your ElevenLabs account.", "আপনার ElevenLabs অ্যাকাউন্ট থেকে ${out.voices.size}টি গলা এসেছে।")
                        }
                        voicesBusy = false
                    }
                }) { Text(if (voicesBusy) tr(lang, "Loading…", "আনছি…") else tr(lang, "Load my ElevenLabs voices", "আমার ElevenLabs গলা আনুন")) }
            }
            if (voicesMsg.isNotEmpty()) Text(voicesMsg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            if (voicesErr.isNotEmpty()) {
                Text(tr(lang, "Could not load the voice list. Real error:", "গলার তালিকা আনা যায়নি। আসল কারণ:"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Text(voicesErr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Text(com.yasin.assistant.util.VoiceDesign.actionBn(voicesCode), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (myVoices.isNotEmpty()) {
                myVoices.forEach { v ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            v.name + "  (" + v.id.take(8) + "…)" + (if (v.category.isNotBlank()) " · " + v.category else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            vm.useElevenVoice(v.id)
                            voiceId = v.id
                            provider = "elevenlabs"
                            saved = "ok"
                            tail = ""
                        }) {
                            Text(
                                if (voiceId == v.id) tr(lang, "In use", "চালু আছে") else tr(lang, "Use", "বাছুন"),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    provider == "elevenlabs" && elevenSaved -> tr(lang, "Key saved", "কী সেভ আছে")
                    provider == "gemini" && geminiSaved -> tr(lang, "Key saved", "কী সেভ আছে")
                    else -> tr(lang, "No key yet", "এখনো কী নেই")
                },
                style = MaterialTheme.typography.bodySmall,
                color = if ((provider == "elevenlabs" && elevenSaved) || (provider == "gemini" && geminiSaved)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                enabled = !testing,
                onClick = {
                    testing = true
                    testMsg = ""
                    scope.launch {
                        val code = vm.testProviderKey(if (provider == "elevenlabs") "elevenlabs" else "gemini_tts", key)
                        testMsg = testResultText(lang, code)
                        testing = false
                    }
                }
            ) { Text(if (testing) tr(lang, "Testing…", "দেখা হচ্ছে…") else tr(lang, "Test key", "কী পরীক্ষা")) }
            Button(onClick = {
                val r = vm.saveVoiceEngine(provider, key, voiceId)
                val already = if (provider == "elevenlabs") elevenSaved else geminiSaved
                saved = if (r == "key_empty" && already) "ok" else r
                tail = vm.keyTail(provider)
                if (saved == "ok" || saved == "key_not_saved") key = ""
            }) { Text(tr(lang, "Save voice", "ভয়েস সেভ")) }
            TextButton(onClick = {
                vm.clearVoiceKey(provider)
                saved = ""
                tail = ""
                key = ""
                testMsg = ""
            }) { Text(tr(lang, "Clear key", "কী মুছুন")) }
        }
        if (saved == "key_empty") {
            Text(tr(lang, "Key is empty. Paste the key first.", "কী খালি। আগে কী বসান।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } else if (saved == "key_not_saved") {
            Text(tr(lang, "The key was not saved. Try again.", "কী সেভ হয়নি। আবার চেষ্টা করুন।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } else if (saved == "wrong_key") {
            Text(tr(lang, "That is a Gemini key. Put the ElevenLabs key in the ElevenLabs field.", "এটা Gemini কী। ElevenLabs ঘরে ElevenLabs কী দিন।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } else if (saved == "ok") {
            Text(
                tr(lang, "Saved", "সেভ হয়েছে") + (if (tail.isNotBlank()) tr(lang, " (last 4: ", " (শেষ ৪: ") + tail + ")" else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (testMsg.isNotEmpty()) {
            Text(testMsg, style = MaterialTheme.typography.bodySmall, color = if (testMsg == testResultText(lang, "ok")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(6.dp))
        Text(tr(lang, "Voice speed", "ভয়েসের গতি"), style = MaterialTheme.typography.titleSmall)
        Text(
            tr(lang, "Speed ${"%.2f".format(speed)}. 0.88 is slow and natural. 1.00 is normal. Applies to chat, live call and team call.", "গতি ${"%.2f".format(speed)}। ০.৮৮ ধীর আর স্বাভাবিক। ১.০০ সাধারণ। চ্যাট, লাইভ কল আর টিম কলে কাজ করে।"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(
            value = speed,
            onValueChange = { vm.changeVoiceSpeed(it) },
            valueRange = 0.7f..1.2f,
            steps = 9
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { vm.changeVoiceSpeed(0.85f) }) { Text(tr(lang, "Slow (0.85)", "ধীর (০.৮৫)")) }
            TextButton(onClick = { vm.changeVoiceSpeed(0.88f) }) { Text(tr(lang, "Natural (0.88)", "স্বাভাবিক (০.৮৮)")) }
            TextButton(onClick = { vm.changeVoiceSpeed(1.0f) }) { Text(tr(lang, "Normal (1.0)", "সাধারণ (১.০)")) }
        }

        Spacer(Modifier.height(6.dp))
        Text(tr(lang, "Create your own voice (ElevenLabs Voice Design)", "নিজের ভয়েস বানান (ElevenLabs Voice Design)"), style = MaterialTheme.typography.titleSmall)
        if (vm.voiceDesignBlocked) {
            Text(
                tr(lang, "Voice Design is not available for this key or plan. Pick a saved voice above instead; it works right now.", "এই কী বা প্ল্যানে Voice Design নেই। উপরে সেভ করা গলা বাছুন; ওটা এখনই কাজ করবে।"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = { vm.clearVoiceDesignBlock(); designError = ""; designErrorBn = "" }) {
                Text(tr(lang, "Try Voice Design again", "আবার Voice Design চেষ্টা করুন"))
            }
        } else {
            Text(
                tr(lang, "Write how AETHER should sound, for example: sweet, slow, young Bengali girl, 18-20, playful. The description must be 20-1000 characters (shorter text gets a clear suffix automatically). Needs an ElevenLabs key that allows voices-write and Voice Design; if not, the real error is shown and you can pick a saved voice above.", "AETHER-এর গলা কেমন হবে লিখুন, যেমন: sweet, slow, young Bengali girl, 18-20, playful। বর্ণনা ২০ থেকে ১০০০ অক্ষরের হতে হবে (ছোট হলে নিজে থেকেই বাড়িয়ে নেয়)। ElevenLabs কী-তে voices-write আর Voice Design থাকা লাগে; না থাকলে আসল কারণ দেখাবে আর উপরে থেকে সেভ করা গলা বাছতে পারবেন।"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            var designText by remember { mutableStateOf("") }
            var designBusy by remember { mutableStateOf(false) }
            var designMsg by remember { mutableStateOf("") }
            OutlinedTextField(
                value = designText,
                onValueChange = { designText = it; designMsg = ""; designError = ""; designErrorBn = "" },
                label = { Text(tr(lang, "Voice description (20-1000 characters)", "ভয়েসের বর্ণনা (২০-১০০০ অক্ষর)")) },
                placeholder = { Text("sweet, slow, young Bengali girl, 18-20, playful") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (designMsg.isNotEmpty()) {
                    Text(designMsg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                } else Spacer(Modifier.weight(1f))
                Button(
                    enabled = !designBusy,
                    onClick = {
                        if (designText.isBlank()) { designMsg = tr(lang, "Write a short description first.", "আগে ছোট বর্ণনা লিখুন।"); return@Button }
                        designBusy = true
                        designMsg = tr(lang, "Creating voice…", "ভয়েস বানানো হচ্ছে…")
                        designError = ""
                        designErrorBn = ""
                        scope.launch {
                            val out = vm.designVoicesDetailed(designText)
                            if (out.errorCode.isNotBlank()) {
                                designMsg = ""
                                designErrorBn = com.yasin.assistant.util.VoiceDesign.actionBn(out.errorCode)
                                designError = out.errorText
                            } else if (out.previews.isEmpty()) {
                                designMsg = ""
                                designError = tr(lang, "ElevenLabs sent no previews.", "ElevenLabs কোনো প্রিভিউ দেয়নি।")
                            } else {
                                val savedOut = vm.saveDesignedVoiceDetailed("AETHER voice", designText, out.previews.first().generatedVoiceId)
                                if (savedOut.voiceId != null) {
                                    voiceId = savedOut.voiceId!!
                                    provider = "elevenlabs"
                                    designMsg = tr(lang, "Voice created and saved as AETHER's voice.", "ভয়েস তৈরি আর AETHER-এর ভয়েস হিসেবে সেভ হয়েছে।")
                                } else {
                                    designMsg = ""
                                    designErrorBn = com.yasin.assistant.util.VoiceDesign.actionBn(savedOut.errorCode)
                                    designError = savedOut.errorText
                                }
                            }
                            designBusy = false
                        }
                    }
                ) { Text(if (designBusy) tr(lang, "Creating…", "বানানো হচ্ছে…") else tr(lang, "Create voice", "ভয়েস বানান")) }
            }
            if (designErrorBn.isNotEmpty()) {
                Text(designErrorBn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (designError.isNotEmpty()) {
                Text(designError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** Gemini, Groq and OpenAI keys and model names, with a Test key button each. */
@Composable
private fun ProvidersCard(vm: AppViewModel, lang: String) {
    val ver = vm.keysVersion
    val scope = rememberCoroutineScope()
    GlowCard {
        Text(tr(lang, "AI models and keys", "AI মডেল আর কী"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        BiHint(
            "অতিরিক্ত কী (Gemini, Groq, OpenAI)। মূল প্রোভাইডার ব্যর্থ হলে AETHER এগুলো চেষ্টা করে। Test key দিয়ে আগে কী পরীক্ষা করে নিন।",
            "Extra keys (Gemini, Groq, OpenAI). AETHER tries them when the main provider fails. Test key checks a key first."
        )
        Text(
            tr(lang, "AETHER tries your main provider first, then Gemini, Groq and OpenAI when their keys are saved. You can edit the model names here. A wrong model name is replaced automatically with a working one.", "AETHER আগে আপনার মূল প্রোভাইডার চেষ্টা করে, তারপর Gemini, Groq আর OpenAI (কী সেভ থাকলে)। এখানে মডেলের নাম বদলাতে পারেন। মডেলের নাম ভুল হলে নিজে থেকেই কাজ করা নাম বসে যায়।"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ProviderEditRow(vm, lang, "gemini", "Google Gemini", vm.geminiModel, ver, scope)
        Spacer(Modifier.height(6.dp))
        ProviderEditRow(vm, lang, "groq", "Groq", vm.groqModel, ver, scope)
        Spacer(Modifier.height(6.dp))
        ProviderEditRow(vm, lang, "openai", "OpenAI", vm.openaiModel, ver, scope)
    }
}

@Composable
private fun ProviderEditRow(
    vm: AppViewModel,
    lang: String,
    id: String,
    title: String,
    modelValue: String,
    ver: Int,
    scope: kotlinx.coroutines.CoroutineScope
) {
    val savedKey = remember(ver, id) { vm.providerKeySaved(id) }
    var key by remember(id) { mutableStateOf("") }
    var modelName by remember(id, ver) { mutableStateOf(modelValue) }
    var msg by remember(id) { mutableStateOf("") }
    var testing by remember(id) { mutableStateOf(false) }
    var testCode by remember(id) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = modelName,
            onValueChange = { modelName = it; msg = "" },
            label = { Text(tr(lang, "Model name", "মডেলের নাম")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = key,
            onValueChange = { key = it; msg = ""; testCode = "" },
            label = { Text(tr(lang, "API key", "API কী")) },
            placeholder = { Text(if (savedKey) "••••••••" else tr(lang, "Paste key", "কী বসান")) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                enabled = !testing,
                onClick = {
                    testing = true
                    testCode = ""
                    msg = ""
                    scope.launch {
                        val code = vm.testProviderKey(id, key)
                        testCode = code
                        testing = false
                    }
                }
            ) { Text(if (testing) tr(lang, "Testing…", "দেখা হচ্ছে…") else tr(lang, "Test key", "কী পরীক্ষা")) }
            Button(onClick = {
                val okModel = vm.saveProviderModel(id, modelName)
                val code = if (key.isNotBlank()) vm.saveProviderKey(id, key) else if (savedKey) "ok" else "key_empty"
                msg = when {
                    !okModel -> "model_empty"
                    code == "key_empty" -> "key_empty"
                    else -> "ok"
                }
                if (msg == "ok") { key = ""; testCode = "" }
            }) { Text(tr(lang, "Save", "সেভ")) }
        }
        if (msg == "ok") Text(tr(lang, "Saved", "সেভ হয়েছে"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        else if (msg == "key_empty") Text(tr(lang, "Key is empty. Paste the key first.", "কী খালি। আগে কী বসান।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        else if (msg == "model_empty") Text(tr(lang, "Model name is empty.", "মডেলের নাম খালি।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (testCode.isNotEmpty()) {
            Text(
                testResultText(lang, testCode),
                style = MaterialTheme.typography.bodySmall,
                color = if (testCode == "ok") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun ExtrasCard(vm: AppViewModel, lang: String) {
    var smsText by remember { mutableStateOf(vm.missedCallSmsText) }
    GlowCard {
        Text(tr(lang, "Screen watch (screenshot consent)", "স্ক্রিন ওয়াচ (স্ক্রিনশটের সম্মতি)"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(lang, "Allow screen watch", "স্ক্রিন ওয়াচ চালু রাখুন"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    tr(lang, "When on, AETHER can take one screenshot of the current screen only when you ask (for example \"what is on my screen?\" or \"what is this video about?\") and send it to your AI provider's vision model to read. Screenshots may contain private information. Off by default; turn it on only if you agree. It needs the accessibility service and Android 11 or newer.", "চালু থাকলে আপনি বললেই AETHER বর্তমান স্ক্রিনের একটি স্ক্রিনশট নিয়ে (যেমন \"আমার স্ক্রিনে কী আছে?\" বা \"এই ভিডিওটা কী নিয়ে?\") আপনার AI প্রোভাইডারের ভিশন মডেলকে পাঠিয়ে পড়ে নেয়। স্ক্রিনশটে ব্যক্তিগত তথ্য থাকতে পারে। ডিফল্টে বন্ধ; আপনি রাজি হলে তবেই চালু করুন। accessibility সার্ভিস আর Android 11 বা নতুন লাগে।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ASwitch(checked = vm.screenWatchConsent, onCheckedChange = { vm.changeScreenWatchConsent(it) })
        }
        BiHint(
            "চালু থাকলে আপনি বললেই AETHER স্ক্রিনের এক ছবি তুলে AI-কে দেখায়। ছবিতে ব্যক্তিগত তথ্য থাকতে পারে, তাই ডিফল্টে বন্ধ।",
            "When on, AETHER takes one screenshot when you ask and shows it to the AI. It can hold private data, so it is off by default."
        )
        Spacer(Modifier.height(8.dp))
        Text(tr(lang, "Incoming call help", "ইনকামিং কলে সাহায্য"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            tr(lang, "Honest limit: Android blocks every app from speaking into call audio, so AETHER cannot answer a call or talk for you inside a call. It can read out who is calling, send an automatic text after a missed call if you turn that on, and save call notes.", "সৎ সীমা: Android কোনো অ্যাপকে কলে কথা বলতে দেয় না, তাই AETHER আপনার হয়ে কল ধরতে বা কলে কথা বলতে পারে না। তবে কে কল করছে তা গলায় বলতে পারে, চাইলে মিসড কলে স্বয়ংক্রিয় মেসেজ পাঠাতে পারে, আর কল নোট রাখতে পারে।"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(lang, "Announce caller by voice", "কলারের নাম গলায় বলা"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    tr(lang, "When a call rings, AETHER says who is calling. Needs phone state permission (and call log + contacts for the name and number). May be delayed or blocked by Vivo battery settings, and does not run during a call.", "কল এলে AETHER বলে কে কল করছে। ফোন স্টেট অনুমতি লাগে (নাম আর নম্বরের জন্য কল লগ ও কন্টাক্ট)। Vivo-র ব্যাটারি সেটিংসে দেরি হতে বা বন্ধ থাকতে পারে, আর কল চলাকালীন কাজ করে না।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ASwitch(checked = vm.announceCaller, onCheckedChange = { vm.changeAnnounceCaller(it) })
        }
        BiHint(
            "কল এলে AETHER গলায় বলে কে কল করছে। Android কলে কথা বলতে দেয় না, তাই কল ধরা বা কলে কথা বলা যায় না।",
            "When a call rings, AETHER says who is calling. Android does not let an app talk inside a call, so it cannot answer or speak in the call."
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(lang, "Missed call auto-SMS", "মিসড কলে স্বয়ংক্রিয় SMS"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    tr(lang, "Off by default. When on, AETHER automatically sends one SMS to a caller after a missed call. It needs SMS and phone state permissions and may cost SMS charges.", "ডিফল্টে বন্ধ। চালু থাকলে মিসড কলের পর কলারকে AETHER নিজে থেকে একটি SMS পাঠায়। SMS আর ফোন স্টেট অনুমতি লাগে, আর SMS চার্জ লাগতে পারে।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ASwitch(checked = vm.missedCallSms, onCheckedChange = { vm.changeMissedCallSms(it) })
        }
        BiHint(
            "চালু থাকলে মিসড কলের পর AETHER কলারকে নিজে থেকে একটা SMS পাঠায়। SMS চার্জ লাগতে পারে।",
            "When on, AETHER sends one SMS to the caller after a missed call. SMS charges may apply."
        )
        if (vm.missedCallSms) {
            OutlinedTextField(
                value = smsText,
                onValueChange = { smsText = it; vm.changeMissedCallSmsText(it) },
                label = { Text(tr(lang, "Auto-SMS text", "স্বয়ংক্রিয় SMS লেখা")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            BiHint(
                "মিসড কলে এই লেখাটাই SMS হয়ে যায়।",
                "This is the exact text sent as the missed-call SMS."
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(tr(lang, "Termux (optional)", "Termux (ইচ্ছা হলে)"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(lang, "Allow Termux commands", "Termux কমান্ডের অনুমতি"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    tr(lang, "Off by default. When on and Termux is installed, AETHER can ask to run one simple shell command on your phone in Termux. The exact command always shows on the confirmation card first. AETHER cannot read Termux output by itself; you see it in Termux. Free; Termux must be installed.", "ডিফল্টে বন্ধ। চালু থাকলে আর Termux ইনস্টল থাকলে AETHER আপনার ফোনে Termux-এ একটি সহজ শেল কমান্ড চালানোর অনুমতি চাইতে পারে। ঠিক কোন কমান্ড চলবে তা আগে নিশ্চিতকরণ কার্ডে দেখায়। AETHER নিজে Termux-এর ফলাফল পড়তে পারে না; ফল আপনি Termux-এ দেখেন। ফ্রি; Termux ইনস্টল থাকতে হবে।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ASwitch(checked = vm.termuxEnabled, onCheckedChange = { vm.changeTermuxEnabled(it) })
        }
        BiHint(
            "চালু থাকলে আর Termux ইনস্টল থাকলে AETHER একটি সহজ কমান্ড চালানোর অনুমতি চাইতে পারে; কমান্ড আগে কার্ডে দেখায়।",
            "When on and Termux is installed, AETHER may ask to run one simple command; the exact command shows on the card first."
        )
    }
}

@Composable
private fun PrivacyCard(lang: String) {
    GlowCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AetherLogo(36.dp)
            Spacer(Modifier.width(10.dp))
            Text(tr(lang, "Privacy", "গোপনীয়তা"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        Text(tr(lang, "What stays on this phone", "যা এই ফোনেই থাকে"), style = MaterialTheme.typography.titleSmall)
        Text(
            tr(lang, "Chats, agents, clients, invoices, call notes, reminders and settings stay on this phone. A backup goes to Downloads/AETHER only when you make one.", "চ্যাট, এজেন্ট, ক্লায়েন্ট, ইনভয়েস, কল নোট, রিমাইন্ডার আর সেটিংস এই ফোনেই থাকে। আপনি ব্যাকআপ বানালে তবেই সেটি Downloads/AETHER-এ যায়।"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Text(tr(lang, "What goes to your AI provider", "যা আপনার AI প্রোভাইডারে যায়"), style = MaterialTheme.typography.titleSmall)
        Text(
            tr(lang, "Your messages, and photos, videos or screenshots you ask AETHER to look at, go to the AI provider you chose (for example OpenRouter, OpenAI or Anthropic) to get an answer. A voice key you save sends text to that voice service to make speech. Nothing else is uploaded, and there are no ads or analytics.", "আপনার মেসেজ, আর AETHER-কে দেখতে বলা ছবি, ভিডিও বা স্ক্রিনশট আপনার বেছে নেওয়া AI প্রোভাইডারে (যেমন OpenRouter, OpenAI বা Anthropic) উত্তর পাওয়ার জন্য যায়। ভয়েস কী সেভ করলে কথা বানানোর জন্য লেখা সেই ভয়েস সার্ভিসে যায়। এর বাইরে কিছু আপলোড হয় না, বিজ্ঞাপন বা অ্যানালিটিক্স নেই।"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Text(tr(lang, "Your control", "আপনার নিয়ন্ত্রণ"), style = MaterialTheme.typography.titleSmall)
        Text(
            tr(lang, "Actions on other apps need your yes on the confirmation card. Screen watch, missed-call SMS and Termux are off until you turn them on. Clear app storage in Android settings to delete all data on the phone. The full privacy policy is in PRIVACY.md in the app project.", "অন্য অ্যাপে কাজের জন্য নিশ্চিতকরণ কার্ডে আপনার হ্যাঁ লাগে। স্ক্রিন ওয়াচ, মিসড কলের SMS আর Termux আপনি চালু না করা পর্যন্ত বন্ধ থাকে। ফোনের সব তথ্য মুছতে Android সেটিংস থেকে অ্যাপের স্টোরেজ পরিষ্কার করুন। পুরো গোপনীয়তা নীতি অ্যাপ প্রজেক্টের PRIVACY.md ফাইলে আছে।"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PaymentCard(vm: AppViewModel, lang: String) {
    var text by remember { mutableStateOf(vm.paymentDetails) }
    var saved by remember { mutableStateOf(false) }
    GlowCard {
        Text(tr(lang, "Payment details (for clients)", "পেমেন্টের তথ্য (ক্লায়েন্টের জন্য)"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            tr(lang, "Your bKash / Nagad / bank / PayPal / Stripe link, in plain text. The agent can share these or put them on an invoice, only after your yes. Stored encrypted on this phone. Never write card numbers, PINs or OTPs here.", "আপনার bKash / Nagad / ব্যাংক / PayPal / Stripe লিংক, সাধারণ লেখায়। এজেন্ট আপনার হ্যাঁ পাওয়ার পরেই এগুলো শেয়ার করে বা ইনভয়েসে বসায়। এই ফোনে এনক্রিপ্ট করে রাখা হয়। এখানে কখনো কার্ড নম্বর, PIN বা OTP লিখবেন না।"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; saved = false },
            label = { Text(tr(lang, "Payment details", "পেমেন্টের তথ্য")) },
            placeholder = { Text(tr(lang, "bKash: 01XXXXXXXXX (Personal)\nNagad: ...\nPayPal: ...", "bKash: 01XXXXXXXXX (পার্সোনাল)\nNagad: ...\nPayPal: ...")) },
            minLines = 3,
            modifier = Modifier.fillMaxWidth()
        )
        BiHint(
            "এই তথ্য এনক্রিপ্ট করে এই ফোনে রাখা হয়। এজেন্ট আপনার হ্যাঁ পাওয়ার পরেই ক্লায়েন্টকে দেয় বা ইনভয়েসে বসায়।",
            "These details are stored encrypted on this phone. The agent shares them or puts them on an invoice only after your yes."
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (vm.paymentDetails.isNotBlank()) tr(lang, "Saved", "সেভ আছে") else tr(lang, "Not set yet", "এখনো দেওয়া হয়নি"),
                style = MaterialTheme.typography.bodySmall,
                color = if (vm.paymentDetails.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = { vm.savePaymentDetails(text); saved = true }) { Text(tr(lang, "Save", "সেভ")) }
        }
        if (saved) Text(tr(lang, "Saved", "সেভ হয়েছে"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun DailyReportCard(vm: AppViewModel, lang: String) {
    var enabled by remember { mutableStateOf(vm.dailyReportEnabled) }
    var hour by remember { mutableStateOf(vm.dailyReportHour.toString()) }
    var minute by remember { mutableStateOf(vm.dailyReportMinute.toString()) }
    var note by remember { mutableStateOf("") }
    GlowCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(lang, "Daily report", "দৈনিক রিপোর্ট"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(
                    tr(lang, "Every evening AETHER summarizes what agents did today, what is pending, and what needs your yes. It shows a notification; tap it and AETHER reads it aloud if voice replies are on.", "প্রতি সন্ধ্যায় AETHER আজ এজেন্টরা কী করেছে, কী বাকি আছে আর কোনটাতে আপনার হ্যাঁ দরকার তার সারাংশ দেয়। নোটিফিকেশন দেয়; ট্যাপ করলে ভয়েস উত্তর চালু থাকলে AETHER পড়ে শোনায়।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            ASwitch(checked = enabled, onCheckedChange = { enabled = it; note = "" })
        }
        BiHint(
            "চালু থাকলে প্রতি সন্ধ্যায় AETHER আজ এজেন্টরা কী করেছে তার সারাংশ নোটিফিকেশনে দেয়।",
            "When on, every evening AETHER sends a notification with what agents did today."
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = hour,
                onValueChange = { hour = it.filter { c -> c.isDigit() }.take(2); note = "" },
                label = { Text(tr(lang, "Hour (0-23)", "ঘণ্টা (০-২৩)")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = minute,
                onValueChange = { minute = it.filter { c -> c.isDigit() }.take(2); note = "" },
                label = { Text(tr(lang, "Minute", "মিনিট")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                tr(lang, "Default: 21:00 (9 PM)", "ডিফল্ট: ২১:০০ (রাত ৯টা)"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                val h = hour.toIntOrNull()
                val m = minute.toIntOrNull()
                if (h == null || h !in 0..23 || m == null || m !in 0..59) {
                    note = tr(lang, "Use hour 0-23 and minute 0-59.", "ঘণ্টা ০-২৩ আর মিনিট ০-৫৯ দিন।")
                } else {
                    vm.setDailyReport(enabled, h, m)
                    note = tr(lang, "Saved", "সেভ হয়েছে")
                }
            }) { Text(tr(lang, "Save", "সেভ")) }
        }
        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun BackupCard(vm: AppViewModel, lang: String) {
    val scope = rememberCoroutineScope()
    var includeKeys by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !working) {
            working = true
            scope.launch {
                status = vm.restoreBackup(uri)
                working = false
            }
        }
    }
    GlowCard {
        Text(tr(lang, "Backup and restore", "ব্যাকআপ আর রিস্টোর"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            tr(lang, "One file in Downloads/AETHER with settings, agents, agent memory, clients and chat. Nothing is uploaded to any cloud. Restore replaces app data after your yes.", "Settings, এজেন্ট, এজেন্টের স্মৃতি, ক্লায়েন্ট আর চ্যাট এক ফাইলে Downloads/AETHER-এ থাকে। কোনো ক্লাউডে যায় না। আপনার হ্যাঁ দিলে রিস্টোর পুরোনো ডেটা বদলে দেয়।"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = includeKeys, onCheckedChange = { includeKeys = it })
            Text(tr(lang, "Include API, voice and Telegram keys (off is safer)", "API, ভয়েস আর টেলিগ্রাম কী রাখুন (বন্ধ থাকলে বেশি নিরাপদ)"), style = MaterialTheme.typography.bodySmall)
        }
        BiHint(
            "ব্যাকআপ ফাইলে আপনার গোপন কীও রাখবে কি না। বন্ধ রাখলে ফাইলটি বেশি নিরাপদ।",
            "Whether the backup file also holds your secret keys. Off is safer."
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                enabled = !working,
                onClick = {
                    working = true
                    scope.launch {
                        status = vm.exportBackup(includeKeys)
                        working = false
                    }
                }
            ) { Text(tr(lang, "Export backup", "ব্যাকআপ নিন")) }
            TextButton(enabled = !working, onClick = { restorePicker.launch(arrayOf("*/*")) }) {
                Text(tr(lang, "Restore from file", "ফাইল থেকে রিস্টোর"))
            }
        }
        if (working) Text(tr(lang, "Working…", "চলছে…"), style = MaterialTheme.typography.bodySmall)
        if (status.isNotEmpty()) {
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = if (status.startsWith("Error")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
            TextButton(onClick = { status = "" }) { Text(tr(lang, "Clear", "মুছুন")) }
        }
    }
}

@Composable
private fun VideoCard(vm: AppViewModel, lang: String) {
    GlowCard {
        Text(tr(lang, "Video tools", "ভিডিও টুলস"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(lang, "Save video notes to Downloads", "ভিডিও নোট Downloads-এ সেভ করুন"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    tr(lang, "Each video analysis is also saved as a text file in Downloads/AETHER.", "প্রতিটি ভিডিও বিশ্লেষণ Downloads/AETHER-এ একটা টেক্সট ফাইল হিসেবেও সেভ হয়।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                BiHint(
                    "চালু থাকলে প্রতিটি ভিডিও বিশ্লেষণ Downloads/AETHER-এ টেক্সট ফাইল হিসেবে জমা থাকে।",
                    "When on, every video analysis is kept as a text file in Downloads/AETHER."
                )
            }
            ASwitch(checked = vm.videoSaveNotes, onCheckedChange = { vm.changeVideoSaveNotes(it) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(lang, "CapCut editing (experimental)", "CapCut এডিটিং (পরীক্ষামূলক)"), style = MaterialTheme.typography.bodyMedium)
                Text(
                    tr(lang, "Lets AETHER try simple CapCut steps by reading the screen: import, trim, add text, add music, export. Off by default. It is slow, depends on CapCut's screen layout, and can break when CapCut updates. It always asks on the confirmation card before a destructive edit or export.", "AETHER স্ক্রিন পড়ে CapCut-এর সহজ ধাপ চেষ্টা করে: ভিডিও আনা, ট্রিম, লেখা যোগ, গান যোগ, এক্সপোর্ট। ডিফল্টে বন্ধ। ধীর, CapCut-এর স্ক্রিনের ওপর নির্ভর করে, আর CapCut আপডেট হলে ভেঙে যেতে পারে। প্রজেক্ট বদলানো বা এক্সপোর্টের আগে সবসময় নিশ্চিতকরণ কার্ডে জিজ্ঞেস করে।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                BiHint(
                    "চালু থাকলে AETHER CapCut-এ নতুন প্রজেক্ট, অটো ক্যাপশন, ট্রিম, লেখা, গান আর এক্সপোর্টের ধাপ চেষ্টা করে। বন্ধ থাকলে করে না।",
                    "When on, AETHER tries CapCut steps: new project, auto captions, trim, text, music and export. When off, it does not."
                )
            }
            ASwitch(checked = vm.capcutEnabled, onCheckedChange = { vm.changeCapcut(it) })
        }
    }
}

@Composable
private fun PersonaRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

@Composable
private fun LangRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

/** Two short lines under a setting: Bangla first, then English. */
@Composable
private fun BiHint(bn: String, en: String) {
    Column(Modifier.fillMaxWidth().padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(bn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(en, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PermRow(
    title: String,
    ok: Boolean,
    t: Texts,
    action: String,
    hintBn: String = "",
    hintEn: String = "",
    onClick: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (ok) t.on else t.off,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                )
            }
            if (!ok) {
                TextButton(onClick = onClick) { Text(action) }
            }
        }
        if (hintBn.isNotBlank() || hintEn.isNotBlank()) BiHint(hintBn, hintEn)
    }
}
