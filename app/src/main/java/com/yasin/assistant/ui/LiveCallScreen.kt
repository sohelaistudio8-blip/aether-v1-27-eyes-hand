package com.yasin.assistant.ui

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.LivePhase
import com.yasin.assistant.util.CallDirection
import com.yasin.assistant.util.CallFlow
import com.yasin.assistant.util.CallStage
import com.yasin.assistant.util.VoiceRecorder
import kotlinx.coroutines.delay

/**
 * 1.24.0 live voice call. AETHER only, or AETHER plus team agents in one room.
 * Real phone-call shape: outgoing dials ("Calling AETHER…"), incoming rings until Accept / Decline,
 * then connected: listening / thinking / speaking states, call timer, Mute / Speaker / End call.
 * The call visual (CallVisual) is driven by the REAL microphone and speaker levels.
 * Loop: listen, think, speak, then listen again until Yasin ends the call. Yasin can talk over AETHER
 * at any time (barge-in at speech start cancels the playback and his words become the next turn).
 */
@Composable
fun LiveCallScreen(vm: AppViewModel, onExit: () -> Unit) {
    val lang = Texts.resolve(vm.language)
    val curLang by rememberUpdatedState(lang)

    // Our own microphone recording (no Android SpeechRecognizer). Auto-stops on silence,
    // then goes to speech-to-text (Gemini audio, then Whisper).
    var listening by remember { mutableStateOf(false) }
    var level by remember { mutableStateOf(0f) }
    var speakerLevel by remember { mutableStateOf(0f) }
    var muted by remember { mutableStateOf(false) }
    // 1.24.0: which recording owns the shared recorder now ("none" / "listen" / "barge").
    var recMode by remember { mutableStateOf("none") }
    var bargeOnset by remember { mutableStateOf(false) }
    val recorder = remember { VoiceRecorder() }
    val context = LocalContext.current
    val micPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            if (vm.liveCall && vm.callStage == CallStage.RINGING && vm.callDirection == CallDirection.INCOMING) vm.acceptIncomingCall()
            else vm.retryLive()
        } else vm.voiceLogLine("live_permission", "PERMISSION_DENIED", 0, 0.0, "launcher", "user denied RECORD_AUDIO")
    }
    DisposableEffect(Unit) {
        onDispose {
            try { recorder.cancel() } catch (e: Exception) {}
            try { vm.setCallMuted(false) } catch (e: Exception) {}
        }
    }
    // Barge-in re-arm tick: a quiet / short recording during AETHER speech restarts the listener.
    var bargeTick by remember { mutableStateOf(0) }

    // 1.24.0: no recording while ringing / dialing / thinking / stopped; the recorder is cancelled there.
    // 1.26.0: while the native Gemini Live engine owns the call, the old WAV recorder loop is off.
    LaunchedEffect(vm.liveCall, vm.callStage, vm.livePhase, vm.liveNativeActive) {
        if (vm.liveNativeActive) {
            if (recorder.isRunning) { try { recorder.cancel() } catch (e: Exception) {} }
            recMode = "none"
            listening = false
            level = 0f
            return@LaunchedEffect
        }
        if (!vm.liveCall) {
            try { recorder.cancel() } catch (e: Exception) {}
            recMode = "none"
            listening = false
            level = 0f
            return@LaunchedEffect
        }
        if (vm.callStage != CallStage.ACTIVE) {
            if (recorder.isRunning) {
                try { recorder.cancel() } catch (e: Exception) {}
            }
            recMode = "none"
            listening = false
            level = 0f
            return@LaunchedEffect
        }
        if (vm.livePhase != LivePhase.LISTENING && vm.livePhase != LivePhase.SPEAKING) {
            if (recorder.isRunning) {
                try { recorder.cancel() } catch (e: Exception) {}
            }
            recMode = "none"
            listening = false
            level = 0f
        }
    }

    // Listening round: starts when the call is connected, AETHER is listening, not muted, mic free.
    LaunchedEffect(vm.liveCall, vm.callStage, vm.livePhase, vm.listenTick, muted, vm.liveNativeActive) {
        if (vm.liveNativeActive) return@LaunchedEffect
        if (!vm.liveCall || vm.callStage != CallStage.ACTIVE) return@LaunchedEffect
        if (vm.livePhase == LivePhase.LISTENING && !muted && !recorder.isRunning && !com.yasin.assistant.net.VoicePlayer.isPlaying) {
            val granted = try {
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            } catch (e: Exception) { false }
            if (!granted) {
                listening = false
                vm.onLiveRecorderError("PERMISSION_DENIED", -1, "RECORD_AUDIO not granted before recording")
                return@LaunchedEffect
            }
            delay(CallFlow.RECORDER_START_DELAY_MS)
            if (vm.liveCall && vm.callStage == CallStage.ACTIVE && vm.livePhase == LivePhase.LISTENING && !recorder.isRunning && !com.yasin.assistant.net.VoicePlayer.isPlaying) {
                // 1.19.7: make sure call audio mode is alive before every round.
                vm.ensureLiveAudio()
                listening = true
                recMode = "listen"
                level = 0f
                recorder.start(
                    context = context,
                    config = VoiceRecorder.Config(callMode = true, silenceMs = CallFlow.LISTEN_SILENCE_MS),
                    onLog = { line -> vm.voiceEvent(line) },
                    onLevel = { l -> level = l },
                    onDone = { result ->
                        listening = false
                        level = 0f
                        if (recMode == "listen") recMode = "none"
                        vm.voiceLogLine(
                            "recorder_callback", result.callbackStatus, result.pcmBytes, result.peakRms, "onDone",
                            "reason=${result.reason} session=${result.sessionId}"
                        )
                        // Only send audio that finished while the call is still listening (no echo).
                        if (vm.liveCall && vm.livePhase == LivePhase.LISTENING) vm.onLiveRecording(result)
                    }
                )
            }
        }
    }

    // 1.20.0 barge-in listener, 1.24.0: real-time onset. While AETHER speaks the mic is checked;
    // when Yasin really starts talking (BargeDetector in VoiceRecorder) the playback stops at once
    // and the same recording keeps capturing his words as the next turn.
    LaunchedEffect(vm.liveCall, vm.callStage, vm.livePhase, muted, bargeTick, vm.liveNativeActive) {
        if (vm.liveNativeActive) return@LaunchedEffect
        if (!vm.liveCall || vm.callStage != CallStage.ACTIVE) return@LaunchedEffect
        if (vm.livePhase != LivePhase.SPEAKING || muted) return@LaunchedEffect
        if (recorder.isRunning) return@LaunchedEffect
        val granted = try {
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) { false }
        if (!granted) return@LaunchedEffect
        delay(100)
        if (vm.liveCall && vm.callStage == CallStage.ACTIVE && vm.livePhase == LivePhase.SPEAKING && !recorder.isRunning) {
            vm.ensureLiveAudio()
            bargeOnset = false
            recMode = "barge"
            recorder.start(
                context = context,
                config = VoiceRecorder.Config(callMode = true, silenceMs = 320, emptyMs = 60000, maxMs = 60000),
                onLog = { line -> vm.voiceEvent(line) },
                onLevel = { },
                onSpeechStart = {
                    if (vm.liveCall && vm.livePhase == LivePhase.SPEAKING) {
                        bargeOnset = true
                        vm.onBargeInOnset()
                    }
                },
                onDone = { result ->
                    if (recMode == "barge") recMode = "none"
                    if (vm.liveCall && vm.callStage == CallStage.ACTIVE) {
                        when (vm.livePhase) {
                            LivePhase.LISTENING -> {
                                // Onset already stopped AETHER: Yasin's words go on as the next turn.
                                // Otherwise AETHER just finished and this tail recording is echo: drop it.
                                if (bargeOnset) vm.onLiveRecording(result) else vm.bumpListen()
                            }
                            LivePhase.SPEAKING -> {
                                // Legacy path: loud long speech that the onset rule did not fire on.
                                vm.onBargeIn(result)
                                if (vm.liveCall && vm.livePhase == LivePhase.SPEAKING) bargeTick++
                            }
                            else -> {}
                        }
                    }
                }
            )
        }
    }

    // 1.24.0: real speaker level while AETHER speaks (VoicePlayer.liveLevel), for the call waveform.
    LaunchedEffect(vm.liveCall, vm.livePhase) {
        speakerLevel = 0f
        while (vm.livePhase == LivePhase.SPEAKING) {
            speakerLevel = try { com.yasin.assistant.net.VoicePlayer.liveLevel } catch (e: Exception) { 0f }
            delay(70)
        }
        speakerLevel = 0f
    }

    // 1.24.0: call timer counts real connected time from connect (not from opening the screen).
    var timerText by remember { mutableStateOf("00:00") }
    val startedAt = vm.callStartedAt
    LaunchedEffect(vm.liveCall, vm.callStage, startedAt) {
        timerText = "00:00"
        while (vm.liveCall && vm.callStage == CallStage.ACTIVE && startedAt > 0L) {
            timerText = CallFlow.formatTimer(System.currentTimeMillis() - startedAt)
            delay(250)
        }
    }

    // ---- Setup panel (call not started yet) ----
    if (!vm.liveCall) {
        var team by remember { mutableStateOf(false) }
        var incoming by remember { mutableStateOf(false) }
        val selected = remember { mutableStateListOf<String>() }
        Column(
            Modifier
                .fillMaxSize()
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr(lang, "Live call", "লাইভ কল"),
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onExit) { Text(tr(lang, "Close", "বন্ধ")) }
            }
            Text(
                tr(
                    lang,
                    "Talk to AETHER hands free, like a phone call. AETHER listens, thinks and speaks, then listens again. Talk over her at any time and she stops at once. Tap End call to stop.",
                    "ফোন কলে যেভাবে কথা বলেন, সেভাবেই হাত ছাড়া AETHER-এর সাথে কথা বলুন। AETHER শোনে, ভাবে, বলে, তারপর আবার শোনে। মাঝপথে কথা বললে সে সাথে সাথে থেমে যায়। থামাতে End call চাপুন।"
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            ModeRow(tr(lang, "Call AETHER", "AETHER-কে কল"), !team, lang) { team = false }
            ModeRow(tr(lang, "Team call (AETHER + agents)", "টিম কল (AETHER + এজেন্ট)"), team, lang) { team = true }

            Text(
                tr(lang, "Call direction", "কলের ধরন"),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                DirectionChip(
                    label = tr(lang, "Outgoing: I call", "আউটগোয়িং: আমি কল করি"),
                    selected = !incoming,
                    modifier = Modifier.weight(1f)
                ) { incoming = false }
                DirectionChip(
                    label = tr(lang, "Incoming: AETHER calls me", "ইনকামিং: AETHER আমাকে কল করে"),
                    selected = incoming,
                    modifier = Modifier.weight(1f)
                ) { incoming = true }
            }

            if (team) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tr(lang, "Who joins the room:", "রুমে কারা থাকবে:") + " ${selected.size}/${vm.agents.count { it.enabled }}",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        selected.clear()
                        vm.agents.filter { it.enabled }.forEach { selected.add(it.id) }
                    }) { Text(tr(lang, "All", "সবাই")) }
                    TextButton(onClick = { selected.clear() }) { Text(tr(lang, "Clear", "খালি")) }
                }
                if (vm.agents.isEmpty()) {
                    Text(tr(lang, "No agents yet. Add some in the Agents tab.", "এখনো এজেন্ট নেই। এজেন্ট ট্যাবে যোগ করুন।"), style = MaterialTheme.typography.bodySmall)
                } else if (vm.agents.none { it.enabled }) {
                    Text(tr(lang, "All agents are off. Turn one on in the Agents tab first.", "সব এজেন্ট বন্ধ আছে। আগে এজেন্ট ট্যাবে একটা চালু করুন।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else if (selected.isEmpty()) {
                    Text(tr(lang, "Tick at least one agent to start a team call.", "টিম কল শুরু করতে কমপক্ষে একজন এজেন্টে টিক দিন।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                vm.agents.sortedByDescending { it.favorite }.filter { it.enabled }.forEach { a ->
                    val checked = selected.contains(a.id)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = checked, role = Role.Checkbox, onValueChange = { on ->
                                if (on) { if (!selected.contains(a.id)) selected.add(a.id) } else selected.remove(a.id)
                            })
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(a.name)
                            Text(
                                (if (a.favorite) "★ " else "") + a.role,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Text(
                    tr(
                        lang,
                        "In the room, say an agent's name to ask it, or say \"team\" to let everyone answer. Each agent can use every AETHER tool in the call and answers by voice. Outgoing or destructive actions still show a confirmation card for you to tap. Starred agents (★) show first.",
                        "রুমে কোনো এজেন্টের নাম বললে তাকে জিজ্ঞেস করা হবে, আর \"সবাই\" বললে সবাই উত্তর দেবে। প্রতিটি এজেন্ট কলের ভেতরেই AETHER-এর সব টুল ব্যবহার করতে পারে আর গলায় উত্তর দেয়। বার্তা পাঠানো বা ক্ষতিকর কাজের আগে আগের মতোই কনফার্ম কার্ড আসে। তারকা দেওয়া এজেন্ট (★) আগে দেখায়।"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!vm.hasKey) {
                Text(
                    tr(lang, "Add your API key in Settings first.", "আগে সেটিংসে API কী দিন।"),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Button(
                onClick = {
                    val list = if (team) vm.agents.sortedByDescending { it.favorite }.filter { selected.contains(it.id) } else emptyList()
                    vm.startLiveCall(team, list, incoming)
                },
                enabled = vm.hasKey && (!team || selected.isNotEmpty())
            ) { Text(if (incoming) tr(lang, "Ring me", "আমাকে কল করো") else tr(lang, "Start call", "কল শুরু")) }
        }
        return
    }

    // ---- Incoming ring screen (before Accept) ----
    if (vm.callStage == CallStage.RINGING) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr(lang, "Incoming call", "ইনকামিং কল"),
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (vm.liveTeam) {
                    Text(
                        tr(lang, "Team", "টিম") + " · " + (vm.liveAgents.size + 1),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CallVisual(
                        Modifier.fillMaxWidth().height(250.dp),
                        stage = CallStage.RINGING,
                        listening = false,
                        thinking = false,
                        speaking = false,
                        level = 0f
                    )
                    Text("AETHER", color = Color(0xFFEAF2FF), fontWeight = FontWeight.Bold, letterSpacing = 3.sp, fontSize = 22.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (vm.liveTeam) tr(lang, "Team call · AETHER is calling…", "টিম কল · AETHER কল করছে…")
                        else tr(lang, "AETHER is calling…", "AETHER কল করছে…"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        CallFlow.directionLabel(CallDirection.INCOMING, lang == "bn"),
                        style = MaterialTheme.typography.bodySmall,
                        color = AetherGray
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF5A6E))
                            .clickable {
                                vm.declineIncomingCall()
                                onExit()
                            },
                        contentAlignment = Alignment.Center
                    ) { Text("✕", fontSize = 26.sp, color = Color.White) }
                    Spacer(Modifier.height(4.dp))
                    Text(tr(lang, "Decline", "কাটো"), color = AetherGray, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF22C55E))
                            .clickable {
                                val granted = try {
                                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                } catch (e: Exception) { false }
                                if (granted) vm.acceptIncomingCall() else micPerm.launch(Manifest.permission.RECORD_AUDIO)
                            },
                        contentAlignment = Alignment.Center
                    ) { Text("✓", fontSize = 26.sp, color = Color.White) }
                    Spacer(Modifier.height(4.dp))
                    Text(tr(lang, "Accept", "রিসিভ"), color = AetherGray, fontSize = 12.sp)
                }
            }
        }
        return
    }

    // ---- Outgoing dialing screen (brief: "Calling AETHER…") ----
    if (vm.callStage == CallStage.DIALING) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr(lang, "Outgoing call", "আউটগোয়িং কল"),
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CallVisual(
                        Modifier.fillMaxWidth().height(250.dp),
                        stage = CallStage.DIALING,
                        listening = false,
                        thinking = false,
                        speaking = false,
                        level = 0f
                    )
                    Text("AETHER", color = Color(0xFFEAF2FF), fontWeight = FontWeight.Bold, letterSpacing = 3.sp, fontSize = 22.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (vm.liveTeam) tr(lang, "Calling AETHER team…", "AETHER টিমকে কল করা হচ্ছে…")
                        else tr(lang, "Calling AETHER…", "AETHER-কে কল করা হচ্ছে…"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(CallFlow.directionLabel(CallDirection.OUTGOING, lang == "bn"), style = MaterialTheme.typography.bodySmall, color = AetherGray)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF5A6E))
                        .clickable {
                            try { recorder.cancel() } catch (e: Exception) {}
                            vm.endCall()
                            onExit()
                        },
                    contentAlignment = Alignment.Center
                ) { Text("📞", fontSize = 24.sp) }
                Spacer(Modifier.height(4.dp))
                Text(tr(lang, "End call", "কল শেষ"), color = AetherGray, fontSize = 12.sp)
            }
        }
        return
    }

    // ---- Connected call ----
    val bn = lang == "bn"
    val phaseText = when (vm.livePhase) {
        LivePhase.LISTENING -> tr(lang, "Listening…", "শুনছি…")
        LivePhase.THINKING -> tr(lang, "Thinking…", "ভাবছি…")
        LivePhase.SPEAKING -> tr(lang, "Speaking…", "বলছি…")
        else -> tr(lang, "Connecting…", "সংযোগ হচ্ছে…")
    }
    val speakingName = vm.liveSpeaker.ifBlank { "AETHER" }
    val statusText = when (vm.livePhase) {
        LivePhase.LISTENING -> if (muted) tr(lang, "Muted", "মিউট") else tr(lang, "Listening…", "শুনছি…")
        LivePhase.THINKING -> tr(lang, "$speakingName is thinking…", "$speakingName ভাবছেন…")
        LivePhase.SPEAKING -> tr(lang, "$speakingName is speaking…", "$speakingName বলছেন…")
        else -> phaseText
    }
    // Real audio level for the call visual: microphone while listening, real playback while speaking.
    val visualLevel = when {
        vm.livePhase == LivePhase.LISTENING -> if (listening && !muted) level else 0f
        vm.livePhase == LivePhase.SPEAKING -> speakerLevel
        else -> 0f
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (vm.liveTeam) tr(lang, "Team call", "টিম কল") else tr(lang, "Live call", "লাইভ কল"),
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            Text(
                CallFlow.directionLabel(vm.callDirection, bn) + " · " + timerText,
                style = MaterialTheme.typography.labelMedium,
                color = AetherCyan
            )
        }
        // Who is in the room. In a team call tap a member chip to add or remove that agent live.
        if (vm.liveTeam) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val speaking = vm.livePhase == LivePhase.SPEAKING || vm.livePhase == LivePhase.THINKING
                MemberChip(
                    name = "AETHER",
                    active = speaking && vm.liveSpeaker == "AETHER",
                    accent = true,
                    onClick = null
                )
                // Show every enabled agent. Members are bright; tapping one adds or removes it from the call.
                vm.agents.filter { it.enabled || vm.liveAgents.any { m -> m.id == it.id } }
                    .sortedByDescending { it.favorite }
                    .forEach { a ->
                        val inRoom = vm.liveAgents.any { it.id == a.id }
                        MemberChip(
                            name = a.name,
                            active = speaking && vm.liveSpeaker == a.name,
                            accent = inRoom,
                            dimmed = !inRoom,
                            onClick = {
                                val next = if (inRoom) vm.liveAgents.filter { it.id != a.id } else vm.liveAgents + a
                                vm.updateLiveAgents(next)
                            }
                        )
                    }
            }
            if (vm.agents.none { it.enabled }) {
                Text(
                    tr(lang, "No other agent is on. AETHER answers alone.", "অন্য কোনো এজেন্ট চালু নেই। AETHER একা উত্তর দেবে।"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // 1.24.0: the call visual only. Tap it while AETHER speaks to stop her.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .clickable(enabled = vm.livePhase == LivePhase.SPEAKING) { vm.interruptSpeech() },
                    contentAlignment = Alignment.Center
                ) {
                    CallVisual(
                        Modifier.fillMaxWidth().height(240.dp),
                        stage = CallStage.ACTIVE,
                        listening = vm.livePhase == LivePhase.LISTENING,
                        thinking = vm.livePhase == LivePhase.THINKING,
                        speaking = vm.livePhase == LivePhase.SPEAKING,
                        level = visualLevel
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("AETHER", color = Color(0xFF03121F), fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 17.sp)
                        Text(timerText, color = Color(0xFF03121F), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Text(
                    statusText,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center
                )
                // 1.26.0: the real voice engine state (Gemini Live / reconnecting / fallback).
                if (vm.liveEngineLabel.isNotBlank()) {
                    Text(
                        vm.liveEngineLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = AetherGray,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(8.dp))
                // Listening / Thinking / Speaking: the active state is lit; all three always visible.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StateChip(tr(lang, "Listening", "শুনছি"), vm.livePhase == LivePhase.LISTENING && !muted)
                    StateChip(tr(lang, "Thinking", "ভাবছি"), vm.livePhase == LivePhase.THINKING)
                    StateChip(tr(lang, "Speaking", "বলছি"), vm.livePhase == LivePhase.SPEAKING)
                }
                if (vm.livePhase == LivePhase.SPEAKING) {
                    // 1.20.0: tap-to-interrupt button, plus the visual itself stops the voice on tap.
                    TextButton(onClick = { vm.interruptSpeech() }) {
                        Text(tr(lang, "Stop speaking (or just talk)", "থামাও (বা মাঝপথে কথা বলো)"))
                    }
                }
                if (vm.livePhase == LivePhase.ERROR) {
                    Text(
                        vm.liveError.ifBlank { tr(lang, "Microphone problem. Tap Retry.", "মাইক্রোফোনে সমস্যা। Retry চাপুন।") },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                    Text(
                        "code=" + vm.liveErrorCode.ifBlank { "UNKNOWN" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = {
                            val granted = try {
                                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                            } catch (e: Exception) { false }
                            if (granted) vm.retryLive() else micPerm.launch(Manifest.permission.RECORD_AUDIO)
                        }) { Text(tr(lang, "Retry", "আবার চেষ্টা")) }
                        TextButton(onClick = {
                            try { recorder.cancel() } catch (e: Exception) {}
                            vm.endCall()
                            onExit()
                        }) { Text(tr(lang, "Stop", "থামান")) }
                    }
                }
                if (vm.liveVoiceNotice.isNotBlank()) {
                    Text(
                        vm.liveVoiceNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
                if (listening && !muted) {
                    // Light signal bar from the real microphone level.
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .size(width = (30 + 70 * level).dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(AetherCyan)
                    )
                }
            }
        }

        val turns = vm.liveTurns.takeLast(3)
        if (turns.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (turn in turns) {
                    Surface(
                        color = if (turn.speaker == "Yasin") Color(0xFF0F2438) else Color(0xFF141C33),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "${turn.speaker}: ${turn.text}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (turn.speaker == "Yasin") AetherCyan else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            maxLines = 2
                        )
                    }
                }
            }
        }

        // 1.13 (P1): phone control during the call, on/off right here too.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0F2438))
                .clickable { vm.changeCallPhoneControl(!vm.callPhoneControl) }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                tr(lang, "Phone control during call", "কলে থাকতে থাকতে ফোন নিয়ন্ত্রণ"),
                color = if (vm.callPhoneControl) AetherCyan else AetherGray,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            Checkbox(checked = vm.callPhoneControl, onCheckedChange = { vm.changeCallPhoneControl(it) })
        }

        // Dialer-style round buttons: Mute, Speaker and End call.
        Row(horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(if (muted) AetherCyan else Color(0xFF1A2942))
                        .clickable {
                            muted = !muted
                            vm.setCallMuted(muted)
                            if (muted) {
                                try { recorder.cancel() } catch (e: Exception) {}
                                listening = false
                                level = 0f
                                if (recMode == "listen") recMode = "none"
                            } else vm.bumpListen()
                        },
                    contentAlignment = Alignment.Center
                ) { Text("🎙", fontSize = 23.sp) }
                Text(
                    if (muted) tr(lang, "Unmute", "আনমিউট") else tr(lang, "Mute", "মিউট"),
                    color = if (muted) AetherCyan else AetherGray, fontSize = 12.sp
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(if (vm.speakerOn) AetherCyan else Color(0xFF1A2942))
                        .clickable { vm.toggleSpeaker() },
                    contentAlignment = Alignment.Center
                ) { Text("🔊", fontSize = 23.sp) }
                Text(
                    if (vm.speakerOn) tr(lang, "Speaker on", "স্পিকার চালু") else tr(lang, "Speaker off", "স্পিকার বন্ধ"),
                    color = if (vm.speakerOn) AetherCyan else AetherGray, fontSize = 12.sp
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF5A6E))
                        .clickable {
                            try { recorder.cancel() } catch (e: Exception) {}
                            vm.setCallMuted(false)
                            vm.endCall()
                            onExit()
                        },
                    contentAlignment = Alignment.Center
                ) { Text("📞", fontSize = 23.sp) }
                Text(tr(lang, "End call", "কল শেষ"), color = AetherGray, fontSize = 12.sp)
            }
        }
    }
}

/** One member chip in the team call bar. dimmed = not in the room; active = speaking right now. */
@Composable
private fun MemberChip(name: String, active: Boolean, accent: Boolean, dimmed: Boolean = false, onClick: (() -> Unit)?) {
    val bg = when {
        active -> AetherCyan
        accent -> Color(0xFF1A3A5C)
        else -> Color(0xFF101A2C)
    }
    val fg = if (active) Color(0xFF03121F) else if (dimmed) Color(0xFF7F8CA3) else Color(0xFFEAF2FF)
    Surface(
        color = bg,
        shape = RoundedCornerShape(50),
        modifier = Modifier
            .alpha(if (dimmed) 0.75f else 1f)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
    ) {
        Text(
            (if (active) "● " else "") + name + (if (onClick != null) (if (dimmed) " +" else "  ×") else ""),
            color = fg,
            fontSize = 12.sp,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

/** 1.24.0: Listening / Thinking / Speaking state chip on the call screen. */
@Composable
private fun StateChip(label: String, active: Boolean) {
    Surface(
        color = if (active) AetherCyan else Color(0xFF101A2C),
        shape = RoundedCornerShape(50),
        modifier = Modifier.border(1.dp, if (active) AetherCyan else Color(0xFF1E2E4A), RoundedCornerShape(50))
    ) {
        Text(
            label,
            color = if (active) Color(0xFF03121F) else Color(0xFF8FA0BC),
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            maxLines = 1
        )
    }
}

/** 1.24.0: Outgoing / Incoming choice chip in the setup panel. */
@Composable
private fun DirectionChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        color = if (selected) Color(0xFF16324F) else Color(0xFF0E1828),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .border(1.dp, if (selected) AetherCyan else Color(0xFF1E2E4A), RoundedCornerShape(12.dp))
            .clickable { onClick() }
    ) {
        Text(
            label,
            color = if (selected) AetherCyan else Color(0xFFAEBBD0),
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun ModeRow(label: String, selected: Boolean, lang: String, onClick: () -> Unit) {
    GlowCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.RadioButton(selected = selected, onClick = onClick)
            Text(
                label,
                modifier = Modifier
                    .weight(1f)
                    .toggleable(value = selected, role = Role.RadioButton, onValueChange = { onClick() })
            )
        }
    }
}
