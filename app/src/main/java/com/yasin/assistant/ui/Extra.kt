package com.yasin.assistant.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/** Label for newer screens: Bangla is complete, English is the fallback, and 8 more languages use [Translations] where a label exists. */
fun tr(lang: String, en: String, bn: String): String = when (lang) {
    "bn" -> bn
    "en" -> en
    else -> Translations.lookup(lang, en) ?: en
}

/** Counts how often the screen comes back to the front, so permission states refresh. */
@Composable
fun rememberResumeTick(): Int {
    val owner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}

/** Fades and slides a section in, one after another. */
@Composable
fun Appear(index: Int, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(index * 70L)
        shown = true
    }
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(tween(280)) + slideInVertically(tween(320)) { it / 4 }
    ) { content() }
}

/** Dark card with a thin glowing gradient border. */
@Composable
fun GlowCard(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF0C1628).copy(alpha = 0.90f),
            contentColor = Color(0xFFEAF2FF)
        ),
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(AetherCyan.copy(alpha = 0.55f), AetherViolet.copy(alpha = 0.30f), AetherPink.copy(alpha = 0.30f))
            )
        )
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            content()
        }
    }
}

/** Switch with clear light colours in both on and off state on the dark theme. */
@Composable
fun ASwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color(0xFF04121C),
            checkedTrackColor = AetherCyan,
            checkedBorderColor = AetherCyan,
            uncheckedThumbColor = Color(0xFFD7E2F7),
            uncheckedTrackColor = Color(0xFF2A3A5C),
            uncheckedBorderColor = Color(0xFF7F93B8),
            disabledUncheckedThumbColor = Color(0xFF8A97AD),
            disabledUncheckedTrackColor = Color(0xFF1A2438),
            disabledUncheckedBorderColor = Color(0xFF3A4763)
        )
    )
}

/** Simple words for the "Test key" result code. Never raw JSON or HTTP codes. */
fun testResultText(lang: String, code: String): String = when (code) {
    "ok" -> tr(lang, "Key works.", "কী ঠিক আছে।")
    "key_empty" -> tr(lang, "Key is empty. Paste the key first.", "কী খালি। আগে কী বসান।")
    "bad_key" -> tr(lang, "Key is wrong. Check it and paste again.", "কী ভুল। দেখে আবার বসান।")
    "model_missing" -> tr(lang, "Model name is wrong. Fix the model name.", "মডেলের নাম ভুল। মডেলের নাম ঠিক করুন।")
    "model_empty" -> tr(lang, "Model name is empty.", "মডেলের নাম খালি।")
    "limit" -> tr(lang, "Limit reached. Try again later.", "সীমা শেষ। কিছু পরে চেষ্টা করুন।")
    "server" -> tr(lang, "The service is busy now. Try again.", "সার্ভিস এখন ব্যস্ত। আবার চেষ্টা করুন।")
    "timeout" -> tr(lang, "The server did not answer in time (timeout). Try again.", "সার্ভার সময়মতো উত্তর দেয়নি (টাইমআউট)। আবার চেষ্টা করুন।")
    "bad_url" -> tr(lang, "Base URL is wrong.", "ঠিকানা (URL) ভুল।")
    "bad_request" -> tr(lang, "The server refused the request. Check the model name.", "সার্ভার অনুরোধ নেয়নি। মডেলের নাম দেখুন।")
    "key_not_allowed_tts" -> tr(lang, "This key is not allowed to make speech. Use another key.", "এই কী দিয়ে গলা বানানোর অনুমতি নেই। অন্য কী দিন।")
    "network" -> tr(lang, "No internet or the server could not be reached. Check the connection and try again.", "ইন্টারনেট নেই বা সার্ভারে পৌঁছানো যায়নি। সংযোগ দেখে আবার চেষ্টা করুন।")
    else -> tr(lang, "No internet or the server could not be reached. Check the connection and try again.", "ইন্টারনেট নেই বা সার্ভারে পৌঁছানো যায়নি। সংযোগ দেখে আবার চেষ্টা করুন।")
}
