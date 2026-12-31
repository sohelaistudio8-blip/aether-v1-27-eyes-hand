package com.yasin.assistant

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import com.yasin.assistant.service.ClientFollowupReceiver
import com.yasin.assistant.service.DailyReportReceiver
import com.yasin.assistant.service.ProactiveReceiver
import com.yasin.assistant.service.WakeService
import com.yasin.assistant.ui.AetherBackground
import com.yasin.assistant.ui.AetherCyan
import com.yasin.assistant.ui.AgentsScreen
import com.yasin.assistant.ui.AppTheme
import com.yasin.assistant.ui.ChatScreen
import com.yasin.assistant.ui.ConfirmOverlay
import com.yasin.assistant.ui.DesignStudioScreen
import com.yasin.assistant.ui.HomeScreen
import com.yasin.assistant.ui.Languages
import com.yasin.assistant.ui.LiveCallScreen
import com.yasin.assistant.ui.OnboardingScreen
import com.yasin.assistant.ui.SettingsScreen
import com.yasin.assistant.ui.tr

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()
    private var quickTick by mutableStateOf(0)
    private var pendingAgentId by mutableStateOf<String?>(null)
    private var pendingProactiveLine by mutableStateOf<String?>(null)
    private var pendingReportLine by mutableStateOf<String?>(null)
    private var pendingFollowupId by mutableStateOf<String?>(null)
    private var pendingVideoUri by mutableStateOf<Uri?>(null)
    private var pendingMediaIsImage by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            val resolved = Languages.resolve(vm.language)
            val dir = if (Languages.isRtl(resolved)) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(LocalLayoutDirection provides dir) {
                AppTheme {
                    androidx.compose.runtime.CompositionLocalProvider(com.yasin.assistant.ui.LocalDesign provides vm.design) {
                    AetherBackground {
                        var tab by rememberSaveable { mutableIntStateOf(0) }
                        var showLive by rememberSaveable { mutableStateOf(false) }
                        var showDesign by rememberSaveable { mutableStateOf(false) }
                        var showVirtual by rememberSaveable { mutableStateOf(false) }

                        LaunchedEffect(quickTick) {
                            if (quickTick > 0) {
                                tab = 1
                                showLive = false
                            }
                        }
                        LaunchedEffect(pendingAgentId) {
                            val id = pendingAgentId ?: return@LaunchedEffect
                            pendingAgentId = null
                            tab = 0
                            showLive = false
                            vm.agentById(id)?.let { vm.runAgentNow(it, "", scheduled = true) }
                        }
                        LaunchedEffect(pendingProactiveLine) {
                            val line = pendingProactiveLine ?: return@LaunchedEffect
                            pendingProactiveLine = null
                            tab = 0
                            showLive = false
                            vm.sayProactive(line)
                        }
                        LaunchedEffect(pendingReportLine) {
                            val line = pendingReportLine ?: return@LaunchedEffect
                            pendingReportLine = null
                            tab = 0
                            showLive = false
                            vm.sayProactive(line)
                        }
                        LaunchedEffect(pendingFollowupId) {
                            val id = pendingFollowupId ?: return@LaunchedEffect
                            pendingFollowupId = null
                            vm.openClientDraft(id)
                            tab = 0
                            showLive = false
                        }
                        LaunchedEffect(pendingVideoUri) {
                            val u = pendingVideoUri ?: return@LaunchedEffect
                            pendingVideoUri = null
                            tab = 0
                            showLive = false
                            if (pendingMediaIsImage) vm.analyzeImage(u) else vm.analyzeVideo(u)
                        }

                        Box(Modifier.fillMaxSize()) {
                        if (!vm.onboarded) {
                            OnboardingScreen(vm)
                        } else if (showLive) {
                            LiveCallScreen(vm) { showLive = false }
                        } else if (showDesign) {
                            DesignStudioScreen(vm) { showDesign = false }
                        } else if (showVirtual) {
                            com.yasin.assistant.ui.VirtualComputerScreen(vm) { showVirtual = false }
                        } else {
                            Column(Modifier.fillMaxSize()) {
                                AnimatedContent(
                                    targetState = tab,
                                    modifier = Modifier.weight(1f),
                                    transitionSpec = {
                                        (slideInHorizontally(tween(260)) { it / 4 } + fadeIn(tween(220))) togetherWith
                                            fadeOut(tween(160))
                                    },
                                    label = "tab"
                                ) { tb ->
                                    when (tb) {
                                        1 -> ChatScreen(vm, onOpenLive = { showLive = true })
                                        2 -> AgentsScreen(vm, onOpenChat = { tab = 1 }, onOpenVirtual = { showVirtual = true })
                                        3 -> SettingsScreen(vm, onOpenVirtual = { showVirtual = true })
                                        else -> HomeScreen(
                                            vm,
                                            onOpenLive = { showLive = true },
                                            onOpenChat = { tab = 1 },
                                            onOpenAgents = { tab = 2 },
                                            onOpenSettings = { tab = 3 },
                                            onOpenWalkie = {
                                                // Walkie-talkie: starts the hands-free call at once; it keeps listening.
                                                vm.startLiveCall(false, emptyList())
                                                showLive = true
                                            },
                                            onOpenDesign = { showDesign = true }
                                        )
                                    }
                                }
                                if (!vm.design.nonav) NavigationBar(containerColor = Color(0xFF070D1B)) {
                                    NavigationBarItem(
                                        selected = tab == 0,
                                        onClick = { tab = 0 },
                                        icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                                        label = { Text(tr(resolved, "Home", "হোম")) },
                                        colors = navColors()
                                    )
                                    NavigationBarItem(
                                        selected = tab == 1,
                                        onClick = { tab = 1 },
                                        icon = { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null) },
                                        label = { Text(tr(resolved, "Chat", "চ্যাট")) },
                                        colors = navColors()
                                    )
                                    NavigationBarItem(
                                        selected = false,
                                        onClick = {
                                            // Voice tab opens the hands-free live call at once.
                                            vm.startLiveCall(false, emptyList())
                                            showLive = true
                                        },
                                        icon = { Icon(Icons.Filled.Call, contentDescription = null) },
                                        label = { Text(tr(resolved, "Voice", "ভয়েস")) },
                                        colors = navColors()
                                    )
                                    NavigationBarItem(
                                        selected = tab == 2,
                                        onClick = { tab = 2 },
                                        icon = { Icon(Icons.Filled.Face, contentDescription = null) },
                                        label = { Text(tr(resolved, "Tasks", "কাজ")) },
                                        colors = navColors()
                                    )
                                    NavigationBarItem(
                                        selected = tab == 3,
                                        onClick = { tab = 3 },
                                        icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                                        label = { Text(tr(resolved, "Profile", "প্রোফাইল")) },
                                        colors = navColors()
                                    )
                                }
                            }
                        }
                        // The confirmation card floats above every tab, so any action asks first.
                        ConfirmOverlay(vm)
                        }
                    }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // The wake listener stands down while AETHER is open on screen.
        try {
            if (vm.wakeEnabled) stopService(Intent(this, WakeService::class.java))
        } catch (e: Exception) {
        }
    }

    override fun onStop() {
        super.onStop()
        // Wake listener runs in the background only when the switch is on and no call is active.
        if (vm.wakeEnabled && !vm.liveCall) {
            try {
                ContextCompat.startForegroundService(this, Intent(this, WakeService::class.java))
            } catch (e: Exception) {
                // Android may refuse a background start; the next app open restarts it on leave.
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun navColors() = NavigationBarItemDefaults.colors(
        selectedIconColor = Color(0xFF03121F),
        selectedTextColor = AetherCyan,
        indicatorColor = AetherCyan,
        unselectedIconColor = Color(0xFFB8C4D9),
        unselectedTextColor = Color(0xFFB8C4D9)
    )

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra("quick_voice", false) == true) {
            intent.removeExtra("quick_voice")
            vm.requestQuickVoice()
            quickTick++
        }
        // 1.18: foreground service was restarted by Android after a kill; resume the saved task.
        if (intent.getBooleanExtra("resume_task", false) == true) {
            intent.removeExtra("resume_task")
            vm.resumeInterruptedTask()
        }
        val line = intent.getStringExtra(ProactiveReceiver.EXTRA_LINE)
        if (line != null) {
            intent.removeExtra(ProactiveReceiver.EXTRA_LINE)
            pendingProactiveLine = line
        }
        val report = intent.getStringExtra(DailyReportReceiver.EXTRA_REPORT)
        if (report != null) {
            intent.removeExtra(DailyReportReceiver.EXTRA_REPORT)
            pendingReportLine = report
        }
        val followId = intent.getStringExtra(ClientFollowupReceiver.EXTRA_CLIENT_ID)
        if (followId != null) {
            intent.removeExtra(ClientFollowupReceiver.EXTRA_CLIENT_ID)
            pendingFollowupId = followId
        }
        // A video shared to AETHER from another app (Gallery, Files, etc.).
        if (intent.action == Intent.ACTION_SEND) {
            val uri: Uri? = if (android.os.Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            val mime = intent.type.orEmpty()
            intent.removeExtra(Intent.EXTRA_STREAM)
            intent.action = null
            if (uri != null) {
                pendingMediaIsImage = mime.startsWith("image/")
                pendingVideoUri = uri
            }
        }
        val agentId = intent.getStringExtra("run_agent_id")
        if (agentId != null) {
            intent.removeExtra("run_agent_id")
            pendingAgentId = agentId
        }
    }

    /** 1.19: free chat bitmaps when Android asks for memory; screenshots and caches are bounded too. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        try { vm.trimMemory() } catch (e: Exception) {}
    }
}
