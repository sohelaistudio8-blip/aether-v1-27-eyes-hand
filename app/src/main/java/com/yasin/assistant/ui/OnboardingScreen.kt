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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.util.isAccessibilityEnabled

/**
 * First launch: AETHER speaks a welcome and guides Yasin step by step.
 * Every step has an action button, a status line and a Skip button.
 */
@Composable
fun OnboardingScreen(vm: AppViewModel) {
    val lang = Texts.resolve(vm.language)
    val t = Texts.get(lang)
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var showDialog by remember { mutableStateOf(false) }
    var localTick by remember { mutableIntStateOf(0) }
    val resumeTick = rememberResumeTick()
    val key = resumeTick + localTick
    val pkg = context.packageName
    val total = 7

    val overlayOn = remember(key) { Settings.canDrawOverlays(context) }
    val accOn = remember(key) { isAccessibilityEnabled(context) }
    val micOn = remember(key) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val batteryOn = remember(key) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(pkg)
    }
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localTick++ }
    // 1.20.0: Full power permissions (notifications, camera/flashlight, location, contacts, SMS, calendar).
    val fullPowerPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { localTick++ }
    val fullPowerOn = remember(key) {
        val wanted = listOf(
            Manifest.permission.CAMERA,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_CALENDAR
        )
        wanted.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    }

    fun open(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            // settings page missing on this phone
        }
    }

    val steps = listOf(
        tr(
            lang,
            "Hi Yasin, I am AETHER, your personal assistant. I stay on your phone and I can work with your apps. Let me set up four things quickly. Tap Next, or Skip if you want to do it later.",
            "হাই ইয়াসিন, আমি AETHER, আপনার ব্যক্তিগত সহকারী। আমি আপনার ফোনেই থাকি আর আপনার অ্যাপে কাজ করতে পারি। কয়েকটা জিনিস দ্রুত সেট করে নিই। Next চাপুন, বা পরে করতে চাইলে স্কিপ করুন।"
        ),
        tr(
            lang,
            "Step one. I need an AI provider key. Pick a free provider like OpenRouter, Groq or Gemini, paste your key, and test the connection.",
            "ধাপ এক। আমার একটা AI প্রোভাইডারের কী লাগবে। OpenRouter, Groq বা Gemini-র মতো ফ্রি প্রোভাইডার বাছুন, কী পেস্ট করুন, তারপর সংযোগ পরীক্ষা করুন।"
        ),
        tr(
            lang,
            "Step two. Allow me to show the floating button over other apps. This also powers the glowing edge while I work.",
            "ধাপ দুই। অন্য অ্যাপের ওপরে ফ্লোটিং বাটন দেখানোর অনুমতি দিন। কাজ করার সময় স্ক্রিনের আলোর বর্ডারও এটাই চালায়।"
        ),
        tr(
            lang,
            "Step three. Turn on Accessibility for AETHER. With it I can read the screen, tap buttons and type. I never touch password fields or banking apps.",
            "ধাপ তিন। AETHER-এর অ্যাক্সেসিবিলিটি চালু করুন। এটা দিয়ে আমি স্ক্রিন পড়ি, বাটনে ট্যাপ করি আর লিখি। পাসওয়ার্ড বা ব্যাংকিং অ্যাপে আমি কখনো যাই না।"
        ),
        tr(
            lang,
            "Step four. Allow the microphone so you can talk to me. For voice replies, add an ElevenLabs or Gemini voice key in Settings.",
            "ধাপ চার। মাইক্রোফোনের অনুমতি দিন যাতে আপনি আমার সাথে কথা বলতে পারেন। ভয়েসে উত্তর শুনতে আপনার ভাষার TTS ভয়েস লাগবে।"
        ),
        tr(
            lang,
            "Full power. Allow notifications, camera (torch and photos), location, contacts, SMS and calendar so I can use every device control for you. Without them only those few controls stay off; the rest keeps working. Do Not Disturb needs its own access in the settings page. Android still cannot bypass the lock screen, read banking secure screens, or read PIN or OTP. Tap Allow full power, then Next.",
            "ফুল পাওয়ার। নোটিফিকেশন, ক্যামেরা (টর্চ ও ছবি), লোকেশন, কনট্যাক্ট, এসএমএস আর ক্যালেন্ডারের অনুমতি দিন যাতে আমি ফোনের সব কন্ট্রোল আপনার জন্য করতে পারি। এগুলো না দিলে শুধু ওই কয়েকটা কন্ট্রোল বন্ধ থাকবে, বাকিসব কাজ করবে। Do Not Disturb-এর জন্য সেটিংসের আলাদা অনুমতি লাগে। Android কখনো লক স্ক্রিন বাইপাস, ব্যাংকিং সিকিউর স্ক্রিন বা PIN/OTP পড়তে পারে না। Allow full power চাপুন, তারপর Next।"
        ),
        tr(
            lang,
            "Last thing. Turn off battery optimization for AETHER. On Vivo phones also allow autostart in i Manager, or Android may stop me in the background. You are ready to go.",
            "শেষ কাজ। AETHER-এর ব্যাটারি অপটিমাইজেশন বন্ধ করুন। Vivo ফোনে i Manager-এ অটোস্টার্টও চালু করুন, নাহলে Android আমাকে বন্ধ করে দিতে পারে। এখন সব তৈরি।"
        )
    )

    LaunchedEffect(step) {
        vm.speakGuide(steps.getOrElse(step) { "" })
    }

    fun finish() {
        vm.completeOnboarding()
    }

    val infinite = rememberInfiniteTransition(label = "orb")
    val ringScale by infinite.animateFloat(
        1f, 1.45f,
        infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "orbScale"
    )
    val ringAlpha by infinite.animateFloat(
        0.6f, 0f,
        infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "orbAlpha"
    )

    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "AETHER",
                fontWeight = FontWeight.Bold,
                letterSpacing = 4.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { finish() }) {
                Text(tr(lang, "Skip", "স্কিপ"))
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(170.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(120.dp)
                            .scale(ringScale)
                            .alpha(ringAlpha)
                            .border(2.dp, AetherCyan, CircleShape)
                    )
                    AetherLogo(120.dp)
                }
                Spacer(Modifier.height(24.dp))
                Text(
                    steps.getOrElse(step) { "" },
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                Spacer(Modifier.height(16.dp))

                // Status + action for the current step.
                when (step) {
                    1 -> {
                        Text(
                            if (vm.hasKey) tr(lang, "API key saved", "API কী সেভ আছে") else tr(lang, "No key yet", "এখনো কী নেই"),
                            color = if (vm.hasKey) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { showDialog = true }) { Text(tr(lang, "Set API key", "API কী দিন")) }
                    }
                    2 -> {
                        StatusLine(overlayOn, lang)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg")))
                        }) { Text(tr(lang, "Allow overlay", "ওভারলে অনুমতি দিন")) }
                    }
                    3 -> {
                        StatusLine(accOn, lang)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                            Text(tr(lang, "Open Accessibility", "অ্যাক্সেসিবিলিটি খুলুন"))
                        }
                    }
                    4 -> {
                        StatusLine(micOn, lang)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { micPerm.launch(Manifest.permission.RECORD_AUDIO) }) {
                            Text(tr(lang, "Allow microphone", "মাইক্রোফোন দিন"))
                        }
                    }
                    5 -> {
                        Text(
                            if (fullPowerOn) tr(lang, "Full power permissions given", "ফুল পাওয়ার অনুমতি দেওয়া আছে") else tr(lang, "Some full power permissions are still off", "কিছু ফুল পাওয়ার অনুমতি এখনো বন্ধ"),
                            color = if (fullPowerOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            val wanted = ArrayList<String>()
                            wanted.add(Manifest.permission.CAMERA)
                            wanted.add(Manifest.permission.ACCESS_FINE_LOCATION)
                            wanted.add(Manifest.permission.ACCESS_COARSE_LOCATION)
                            wanted.add(Manifest.permission.READ_CONTACTS)
                            wanted.add(Manifest.permission.SEND_SMS)
                            wanted.add(Manifest.permission.READ_CALENDAR)
                            wanted.add(Manifest.permission.WRITE_CALENDAR)
                            if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
                            fullPowerPerm.launch(wanted.toTypedArray())
                        }) { Text(tr(lang, "Allow full power", "Allow full power")) }
                        TextButton(onClick = {
                            open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                        }) { Text(tr(lang, "Do Not Disturb access", "Do Not Disturb অনুমতি")) }
                    }
                    6 -> {
                        StatusLine(batteryOn, lang)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = {
                            try {
                                open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg")))
                            } catch (e: Exception) {
                                open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                        }) { Text(tr(lang, "Turn off battery optimization", "ব্যাটারি অপটিমাইজেশন বন্ধ করুন")) }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${step + 1} / $total",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (step > 0) {
                TextButton(onClick = { step-- }) { Text(tr(lang, "Back", "পেছনে")) }
                Spacer(Modifier.height(0.dp))
            }
            Button(onClick = {
                if (step < total - 1) step++ else finish()
            }) {
                Text(if (step < total - 1) tr(lang, "Next", "পরের ধাপ") else tr(lang, "Start", "শুরু করুন"))
            }
        }
    }

    if (showDialog) {
        ApiKeyDialog(vm, t, lang, onClose = { showDialog = false })
    }
}

@Composable
private fun StatusLine(on: Boolean, lang: String) {
    Text(
        if (on) tr(lang, "Done", "হয়ে গেছে") else tr(lang, "Not yet", "এখনো হয়নি"),
        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium
    )
}
