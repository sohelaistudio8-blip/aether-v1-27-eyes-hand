package com.yasin.assistant.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.R
import com.yasin.assistant.UiMessage
import com.yasin.assistant.util.VoiceRecorder
import androidx.compose.ui.graphics.ImageBitmap

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: AppViewModel, onOpenLive: () -> Unit) {
    val lang = Texts.resolve(vm.language)
    val t = Texts.get(lang)
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var showAttach by remember { mutableStateOf(false) }
    // 1.19: chat list dialog (Room history: saved chats, switch, delete, new chat).
    var showChats by remember { mutableStateOf(false) }
    val curT by rememberUpdatedState(t)
    val curLang by rememberUpdatedState(lang)
    val recorder = remember { VoiceRecorder() }
    DisposableEffect(Unit) { onDispose { try { recorder.cancel() } catch (e: Exception) {} } }

    // Our own recording (no Android SpeechRecognizer): auto-stops on silence, then speech-to-text.
    fun startListening() {
        if (recorder.isRunning) return
        // 1.19.6: wake listening must not hold the microphone while chat records.
        try { com.yasin.assistant.service.WakeService.stop(context) } catch (e: Exception) {}
        listening = true
        recorder.start(
            context = context,
            config = VoiceRecorder.Config(callMode = false),
            onLog = { line -> vm.voiceEvent(line) },
            onLevel = { },
            onDone = { result ->
                listening = false
                vm.voiceEvent(
                    com.yasin.assistant.util.VoiceSessionLog.line(
                        result.sessionId, "chat_record_done", result.reason, result.pcmBytes, result.peakRms, "onDone",
                        "source=${result.sourceName} durationMs=${result.durationMs} errCode=${result.errorCode}"
                    )
                )
                vm.onChatAudio(if (result.ok) result.wav else null)
            }
        )
    }

    val micPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startListening() else vm.showNotice(if (lang == "bn") "মাইক্রোফোনের অনুমতি দিন।" else t.micNeeded)
    }

    // Attach: pick an image or a video. AETHER looks at the picture or the video frames + sound.
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.analyzeImage(uri)
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.analyzeVideo(uri)
    }

    fun onMic() {
        if (recorder.isRunning) {
            try { recorder.stop() } catch (e: Exception) {}
            return
        }
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) startListening() else micPerm.launch(Manifest.permission.RECORD_AUDIO)
    }

    LaunchedEffect(vm.quickVoice) {
        if (vm.quickVoice) {
            vm.consumeQuickVoice()
            onMic()
        }
    }

    // Draft text from a tapped follow-up notification lands in the box; the user still presses send.
    LaunchedEffect(vm.draftText) {
        vm.consumeDraft()?.let { input = it }
    }

    // Keep the newest item in view without a heavy animated scroll on long chats.
    val listSize = vm.messages.size + (if (vm.mediaThumb != null) 1 else 0) + (if (vm.chatImage != null) 1 else 0) + 1
    LaunchedEffect(vm.messages.size, vm.mediaThumb != null, vm.chatImage != null, vm.statusLine, vm.busy) {
        if (listSize > 0) {
            try { listState.scrollToItem((listSize - 1).coerceAtLeast(0)) } catch (e: Exception) {}
        }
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
                            t.appTitle,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.primary
                ),
                actions = {
                    if (vm.messages.isNotEmpty()) {
                        IconButton(onClick = { vm.clearChat() }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = tr(lang, "New chat", "নতুন চ্যাট"),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onOpenLive) {
                        Icon(
                            Icons.Filled.Call,
                            contentDescription = tr(lang, "Live call", "লাইভ কল"),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
        ) {
            // 1.19: current chat title, new chat and chat list (saved in Room on this phone).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val curTitle = vm.chatList.firstOrNull { it.id == vm.activeChatId }?.title
                    ?: tr(curLang, "New chat", "নতুন চ্যাট")
                Text(
                    curTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { vm.newChat() }, enabled = !vm.busy) {
                    Text(tr(curLang, "New chat", "নতুন চ্যাট"))
                }
                TextButton(onClick = { showChats = true }, enabled = !vm.busy) {
                    Text(tr(curLang, "Chat list", "চ্যাট তালিকা"))
                }
            }
            if (showChats) {
                Dialog(onDismissRequest = { showChats = false }) {
                    Surface(shape = RoundedCornerShape(22.dp), color = Color(0xFF0A1020), modifier = Modifier.fillMaxWidth()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 480.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                tr(curLang, "Saved chats", "সেভ করা চ্যাট"),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (vm.chatList.isEmpty()) {
                                Text(
                                    tr(curLang, "No saved chats yet. Send a message to start one.", "এখনো কোনো সেভ করা চ্যাট নেই। শুরু করতে একটি মেসেজ পাঠান।"),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            vm.chatList.forEach { c ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        (c.title.ifBlank { tr(curLang, "Chat", "চ্যাট") }) + if (c.id == vm.activeChatId) " ✓" else "",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 2
                                    )
                                    TextButton(onClick = { vm.switchChat(c.id); showChats = false }) {
                                        Text(tr(curLang, "Open", "খুলুন"))
                                    }
                                    TextButton(onClick = { vm.deleteChat(c.id) }) {
                                        Text(tr(curLang, "Delete", "মুছুন"), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { showChats = false }) {
                                    Text(tr(curLang, "Close", "বন্ধ"))
                                }
                            }
                        }
                    }
                }
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (vm.messages.isEmpty() && vm.mediaThumb == null) {
                    item(key = "empty") {
                        Text(
                            t.emptyHint,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp, start = 24.dp, end = 24.dp),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                itemsIndexed(vm.messages, key = { _, m -> m.id }) { _, m ->
                    MessageBubble(m) {
                        try {
                            clipboard.setText(AnnotatedString(m.text))
                            vm.showNotice(tr(curLang, "Copied", "কপি হয়েছে"))
                        } catch (e: Exception) {}
                    }
                }
                val thumb = vm.mediaThumb
                if (thumb != null) {
                    item(key = "thumb") {
                        val imm = remember(thumb) { thumb.asImageBitmap() }
                        ThumbBubble(imm, vm.mediaLabel)
                    }
                }
                val gen = vm.chatImage
                if (gen != null) {
                    item(key = "genimg") {
                        val imm = remember(gen) { gen.asImageBitmap() }
                        ThumbBubble(imm, vm.chatImageLabel)
                    }
                }
                item(key = "working") {
                    when {
                        vm.statusLine.isNotEmpty() -> WorkingRow(vm.statusLine + "…")
                        vm.busy -> ThinkingRow(t.thinking)
                    }
                }
            }

            // 1.18: one-tap permission banner, shown only when the real state is off.
            BlockerBanner(vm)

            // Input bar. Only the small mic and stop buttons animate, so the list does not recompose.
            val barShape = RoundedCornerShape(28.dp)
            val barBrush = Brush.linearGradient(
                listOf(
                    AetherCyan.copy(alpha = 0.45f),
                    AetherViolet.copy(alpha = 0.35f),
                    AetherPink.copy(alpha = 0.30f)
                )
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .clip(barShape)
                    .background(Color(0xFF0A1020).copy(alpha = 0.9f))
                    .border(BorderStroke(1.5.dp, barBrush), barShape)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Attach button: image and video.
                val attachRotation by animateFloatAsState(if (showAttach) 45f else 0f, tween(180), label = "attachRot")
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    IconButton(
                        onClick = { showAttach = true },
                        enabled = !vm.busy && !vm.videoBusy,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_attach),
                            contentDescription = tr(lang, "Attach image or video", "ছবি বা ভিডিও দিন"),
                            tint = if (vm.busy || vm.videoBusy) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(24.dp)
                                .rotate(attachRotation)
                        )
                    }
                }
                val micInteraction = remember { MutableInteractionSource() }
                val micPressed by micInteraction.collectIsPressedAsState()
                val micScale by animateFloatAsState(if (micPressed) 0.85f else 1f, tween(120), label = "micScale")
                Box(
                    Modifier.size(44.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (listening) ListeningRing()
                    IconButton(
                        onClick = { onMic() },
                        enabled = !vm.busy,
                        interactionSource = micInteraction,
                        modifier = Modifier
                            .size(40.dp)
                            .scale(micScale)
                            .background(
                                if (listening) AetherCyan else AetherCyan.copy(alpha = 0.14f),
                                CircleShape
                            )
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_mic),
                            contentDescription = t.voicePrompt,
                            tint = if (listening) Color(0xFF04121C)
                            else if (vm.busy) MaterialTheme.colorScheme.outline
                            else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { if (!listening) input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(if (listening) t.listening else t.inputHint) },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    )
                )
                Spacer(Modifier.width(4.dp))
                val sendInteraction = remember { MutableInteractionSource() }
                val sendPressed by sendInteraction.collectIsPressedAsState()
                val sendScale by animateFloatAsState(if (sendPressed) 0.85f else 1f, tween(120), label = "sendScale")
                val sendEnabled = vm.busy || input.isNotBlank()
                val sendBrush = if (vm.busy) {
                    Brush.linearGradient(listOf(AetherPink, AetherViolet))
                } else {
                    Brush.linearGradient(listOf(AetherCyan, AetherViolet))
                }
                IconButton(
                    onClick = {
                        if (vm.busy) {
                            vm.stop()
                        } else {
                            vm.send(input)
                            input = ""
                        }
                    },
                    enabled = sendEnabled,
                    interactionSource = sendInteraction,
                    modifier = Modifier
                        .size(44.dp)
                        .scale(sendScale)
                        .alpha(if (sendEnabled) 1f else 0.35f)
                        .background(sendBrush, CircleShape)
                ) {
                    if (vm.busy) {
                        StopIcon(t.stop)
                    } else {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = t.send,
                            tint = Color(0xFF04121C)
                        )
                    }
                }
            }
        }
    }

    if (showAttach) {
        AttachDialog(
            lang = lang,
            onDismiss = { showAttach = false },
            onImage = {
                showAttach = false
                try { imagePicker.launch(arrayOf("image/*")) } catch (e: Exception) { vm.showNotice(tr(lang, "No file picker found.", "ফাইল বাছার অ্যাপ পাওয়া যায়নি।")) }
            },
            onVideo = {
                showAttach = false
                try { videoPicker.launch(arrayOf("video/*")) } catch (e: Exception) { vm.showNotice(tr(lang, "No file picker found.", "ফাইল বাছার অ্যাপ পাওয়া যায়নি।")) }
            }
        )
    }
}

@Composable
private fun AttachDialog(lang: String, onDismiss: () -> Unit, onImage: () -> Unit, onVideo: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF0A1020),
            border = BorderStroke(1.dp, Brush.linearGradient(listOf(AetherCyan.copy(alpha = 0.6f), AetherViolet.copy(alpha = 0.5f)))),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr(lang, "Send image or video", "ছবি বা ভিডিও দিন"),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    tr(lang, "AETHER looks at the picture, or at the frames and sound of the video.", "AETHER ছবিটা দেখে, বা ভিডিওর ছবি আর শব্দ শোনে।"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                AttachChoice("🖼", tr(lang, "Image", "ছবি"), tr(lang, "Photo or screenshot", "ছবি বা স্ক্রিনশট"), onImage)
                AttachChoice("🎬", tr(lang, "Video", "ভিডিও"), tr(lang, "Clip from the phone (frames and sound)", "ফোনের ভিডিও (ছবি আর শব্দ)"), onVideo)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(tr(lang, "Cancel", "বাতিল")) }
                }
            }
        }
    }
}

@Composable
private fun AttachChoice(emoji: String, title: String, sub: String, onClick: () -> Unit) {
    Surface(
        color = Color(0xFF141C33),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ThumbBubble(bitmap: ImageBitmap, label: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Column(horizontalAlignment = Alignment.End) {
            Image(
                bitmap = bitmap,
                contentDescription = label,
                modifier = Modifier
                    .widthIn(max = 170.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, AetherCyan.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            )
            if (label.isNotBlank()) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ListeningRing() {
    val infinite = rememberInfiniteTransition(label = "ring")
    val scale by infinite.animateFloat(
        1f, 1.45f,
        infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "ringScale"
    )
    val alpha by infinite.animateFloat(
        0.75f, 0f,
        infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "ringAlpha"
    )
    Box(
        Modifier
            .size(38.dp)
            .scale(scale)
            .alpha(alpha)
            .border(2.dp, AetherCyan, CircleShape)
    )
}

@Composable
private fun StopIcon(desc: String) {
    val infinite = rememberInfiniteTransition(label = "stop")
    val pulse by infinite.animateFloat(
        0.55f, 1f,
        infiniteRepeatable(tween(500), RepeatMode.Reverse),
        label = "stopPulse"
    )
    Icon(
        Icons.Filled.Close,
        contentDescription = desc,
        tint = Color(0xFF04121C),
        modifier = Modifier.alpha(pulse)
    )
}

@Composable
private fun PulseDot(color: Color = AetherCyan) {
    val infinite = rememberInfiniteTransition(label = "dot")
    val alpha by infinite.animateFloat(
        0.35f, 1f,
        infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "dotAlpha"
    )
    Box(
        Modifier
            .size(9.dp)
            .alpha(alpha)
            .background(color, CircleShape)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(m: UiMessage, onCopy: () -> Unit) {
    when (m.role) {
        "status" -> Box(
            Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                m.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        "user" -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Box(
                Modifier
                    .widthIn(max = 300.dp)
                    .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                    .background(Brush.linearGradient(listOf(AetherCyan, AetherViolet)))
                    .combinedClickable(onClick = {}, onLongClick = onCopy)
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) {
                Text(m.text, color = Color(0xFF04121C))
            }
        }
        else -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start
        ) {
            Column {
                Box(
                    Modifier
                        .widthIn(max = 320.dp)
                        .clip(RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp))
                        .background(Color(0xFF101A30))
                        .border(
                            BorderStroke(
                                1.dp,
                                Brush.linearGradient(
                                    listOf(AetherCyan.copy(alpha = 0.45f), AetherBlue.copy(alpha = 0.35f))
                                )
                            ),
                            RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
                        )
                        .combinedClickable(onClick = {}, onLongClick = onCopy)
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Text(m.text, color = MaterialTheme.colorScheme.onSurface)
                }
                // Small reply icons under the message: copy.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp, top = 2.dp)) {
                    Text(
                        "⧉",
                        color = AetherCyan.copy(alpha = 0.85f),
                        fontSize = 13.sp,
                        modifier = Modifier.clickable { onCopy() }.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ThinkingRow(text: String) {
    val transition = rememberInfiniteTransition(label = "think")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 8.dp, top = 2.dp)
    ) {
        repeat(3) { i ->
            val a by transition.animateFloat(
                0.25f, 1f,
                infiniteRepeatable(tween(600, delayMillis = i * 160), RepeatMode.Reverse),
                label = "thinkDot$i"
            )
            Box(
                Modifier
                    .padding(end = 4.dp)
                    .size(7.dp)
                    .alpha(a)
                    .background(AetherCyan, CircleShape)
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WorkingRow(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 8.dp, top = 2.dp)
    ) {
        PulseDot(AetherPink)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
}

/** 1.18: one-tap banner when a needed permission is really off right now. Re-reads the real state. */
@Composable
private fun BlockerBanner(vm: AppViewModel) {
    val kind = vm.blockerKind
    if (kind.isEmpty()) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val lang = Texts.resolve(vm.language)
    var tick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val on = androidx.compose.runtime.remember(kind, tick) { com.yasin.assistant.util.PermGuide.isOn(context, kind) }
    androidx.compose.runtime.LaunchedEffect(kind, tick, on) { if (on) vm.clearBlocker() }
    if (on) return
    Surface(
        color = Color(0xFF101A2E),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    com.yasin.assistant.util.PermGuide.bannerBn(kind),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    com.yasin.assistant.util.PermGuide.bannerEn(kind),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            androidx.compose.material3.TextButton(onClick = {
                com.yasin.assistant.util.PermGuide.openSettings(context, kind)
                tick++
            }) { Text(tr(lang, "Turn on", "চালু করুন")) }
        }
    }
}
