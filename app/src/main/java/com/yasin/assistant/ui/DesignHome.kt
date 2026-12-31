package com.yasin.assistant.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yasin.assistant.AppViewModel
import com.yasin.assistant.design.DesignConfig
import com.yasin.assistant.ui.tr
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Safe hex parser. Anything invalid falls back to [fallback]. */
fun designColor(hex: String, fallback: Color): Color = try {
    val h = hex.trim().removePrefix("#")
    when (h.length) {
        6 -> Color(0xFF000000L or h.toLong(16))
        8 -> Color(h.toLong(16))
        else -> fallback
    }
} catch (e: Exception) { fallback }

fun designFontFamily(key: String, heading: Boolean): FontFamily = when (key) {
    "serif", "notoSerifBn", "tiro" -> FontFamily.Serif
    "mono", "serifMono" -> FontFamily.Monospace
    "cursive", "casual" -> FontFamily.Cursive
    "sans", "hind", "baloo", "condensed", "medium", "light" -> if (heading) FontFamily.SansSerif else FontFamily.SansSerif
    else -> FontFamily.Default
}

/** Label helper: custom text from Design Studio, else the two-language default. */
private fun label(cfg: DesignConfig, key: String, lang: String, en: String, bn: String): String {
    val custom = cfg.text[key]
    if (!custom.isNullOrBlank()) return custom
    return tr(lang, en, bn)
}

/**
 * 1.21.0 design home: dark blue / gold sun orbit. All colors, sizes, spacing, sections and labels
 * come from [DesignConfig]. Light: one slow angle animation, no blur.
 */
@Composable
fun DesignHome(
    vm: AppViewModel,
    cfg: DesignConfig,
    onOpenLive: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenAgents: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDesign: () -> Unit,
    onOpenWalkie: () -> Unit
) {
    val lang = Languages.resolve(vm.language)
    val bg = designColor(cfg.bg, Color(0xFF07142A))
    val panel = designColor(cfg.panel, Color(0xFF0C1B33))
    val fg = designColor(cfg.fg, Color(0xFFF4F7FF))
    val mut = designColor(cfg.mut, Color(0xFF93A4C4))
    val gold = designColor(cfg.gold, Color(0xFFF5C26B))
    val cy = designColor(cfg.cy, Color(0xFF5CC8FF))
    val brand = designColor(cfg.brandc, gold)
    val glow = designColor(cfg.glow, gold)
    val sunc = designColor(cfg.sunc, gold)
    val orbitc = designColor(cfg.orbitc, gold)
    val planetc = designColor(cfg.planetc, cy)
    val hFont = designFontFamily(cfg.hfont, true)
    val bFont = designFontFamily(cfg.bfont, false)
    val cardShape = RoundedCornerShape(cfg.card.dp)
    val gap = cfg.gap.dp
    val bodySize = cfg.fs.coerceIn(10f, 24f).sp
    val headSize = cfg.hs.coerceIn(16f, 48f).sp
    val align = if (cfg.center) Alignment.CenterHorizontally else Alignment.Start
    val scroll = rememberScrollState()

    fun cardModifier(): Modifier {
        val base = Modifier.fillMaxWidth().clip(cardShape)
        val bgMod = if (cfg.solid) base.background(panel.copy(alpha = cfg.op.coerceIn(0.3f, 1f)))
        else base.background(Brush.verticalGradient(listOf(panel.copy(alpha = cfg.op.coerceIn(0.3f, 1f)), bg.copy(alpha = (cfg.op * 0.92f).coerceIn(0.25f, 1f)))))
        val borderMod = if (cfg.bw > 0.01f) bgMod.border(cfg.bw.dp, glow.copy(alpha = (0.25f + cfg.cglow * 0.6f).coerceIn(0.1f, 0.95f)), cardShape) else bgMod
        return borderMod
    }

    fun hidden(key: String): Boolean = cfg.hide[key] == true

    // Header row (always available so Chat/Agents/Settings/Design never disappear).
    @Composable
    fun Header() {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                val ctx = LocalContext.current
                val logoBmp = remember(cfg.logo) { if (cfg.logo.isBlank()) null else com.yasin.assistant.design.DesignStore.loadBitmap(ctx, cfg.logo, 160) }
                Box(
                    Modifier.size(30.dp).clip(CircleShape).background(Brush.radialGradient(listOf(gold, brand.copy(alpha = 0.35f))))
                        .border(1.dp, gold.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (logoBmp != null) Image(logoBmp.asImageBitmap(), null, Modifier.size(30.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    else Text("A", color = bg, fontWeight = FontWeight.Bold, fontFamily = hFont, fontSize = 15.sp)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    label(cfg, "title", lang, "AETHER", "AETHER"),
                    color = fg, fontFamily = hFont, fontWeight = FontWeight.Bold, fontSize = 18.sp
                )
            }
            Text("🧠", fontSize = 18.sp, modifier = Modifier.clickable { onOpenAgents() }.padding(6.dp))
            Text("🎨", fontSize = 18.sp, modifier = Modifier.clickable { onOpenDesign() }.padding(6.dp))
            Text("⚙", fontSize = 18.sp, modifier = Modifier.clickable { onOpenSettings() }.padding(6.dp))
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = align,
        verticalArrangement = Arrangement.spacedBy(gap)
    ) {
        Header()
        for (sec in (cfg.order.ifEmpty { DesignConfig.DEFAULT_ORDER })) {
            if (hidden(sec)) continue
            when (sec) {
                "head" -> { /* header is always drawn above */ }
                "hello" -> {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = align) {
                        val ctx = LocalContext.current
                        val avatarBmp = remember(cfg.avatar) { if (cfg.avatar.isBlank()) null else com.yasin.assistant.design.DesignStore.loadBitmap(ctx, cfg.avatar, 160) }
                        if (avatarBmp != null) {
                            Image(avatarBmp.asImageBitmap(), null, Modifier.size(44.dp).clip(CircleShape).border(1.5.dp, gold, CircleShape), contentScale = ContentScale.Crop)
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(
                            label(cfg, "greeting", lang, "Good evening, Yasin", "শুভ সন্ধ্যা, Yasin"),
                            color = fg, fontFamily = hFont, fontWeight = FontWeight.Bold,
                            fontSize = cfg.hs.coerceIn(18f, 40f).sp, textAlign = if (cfg.center) TextAlign.Center else TextAlign.Start
                        )
                        Text(
                            label(cfg, "tagline", lang, "Your assistant, alive on your phone", "তোমার সহকারী, তোমার ফোনেই জীবন্ত"),
                            color = mut, fontFamily = bFont, fontSize = cfg.fs.coerceIn(11f, 16f).sp
                        )
                    }
                }
                "talk" -> {
                    val lastLine = vm.statusLine.ifBlank {
                        vm.messages.lastOrNull { it.text.isNotBlank() }?.text?.lineSequence()?.firstOrNull()?.take(140).orEmpty()
                    }
                    Column(
                        cardModifier().clickable { onOpenChat() }.padding(14.dp),
                        horizontalAlignment = align
                    ) {
                        Text(
                            label(cfg, "transcript", lang, "TRANSCRIPT", "ট্রান্সক্রিপ্ট"),
                            color = gold, fontFamily = hFont, fontWeight = FontWeight.SemiBold, fontSize = 11.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            lastLine.ifBlank { label(cfg, "talkBtn", lang, "Tap to talk to AETHER", "কথা বলতে ট্যাপ করো") },
                            color = fg, fontFamily = bFont, fontSize = bodySize,
                            maxLines = 3, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                "sun" -> {
                    BoxWithConstraints(
                        Modifier.fillMaxWidth().height((if (cfg.hs > 34f) 250.dp else 220.dp)).clip(RoundedCornerShape(cfg.rad.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val w = maxWidth
                        val h = maxHeight
                        val density = LocalDensity.current
                        val owner = LocalLifecycleOwner.current
                        // One slow angle animation only while the screen is visible.
                        var angle by remember { mutableStateOf(0f) }
                        if (owner.lifecycle.currentState == Lifecycle.State.RESUMED) {
                            val tr = rememberInfiniteTransition(label = "sunOrbit")
                            val t by tr.animateFloat(
                                initialValue = 0f,
                                targetValue = 1f,
                                animationSpec = infiniteRepeatable(tween((36000 / cfg.speed.coerceIn(0.2f, 3f)).toInt().coerceAtLeast(6000), easing = LinearEasing), RepeatMode.Restart),
                                label = "sunAngle"
                            )
                            angle = t * 360f
                        }
                        Canvas(Modifier.fillMaxSize()) {
                            val cw = size.width
                            val ch = size.height
                            val cx = cw / 2f
                            val cy = ch / 2f
                            val baseR = min(cw, ch) * 0.16f * cfg.sun.coerceIn(0.5f, 1.6f)
                            // soft glow (one radial gradient)
                            if (cfg.sunglow > 0.01f) {
                                drawCircle(
                                    Brush.radialGradient(
                                        listOf(sunc.copy(alpha = (0.42f * cfg.sunglow).coerceIn(0f, 0.6f)), sunc.copy(alpha = 0.10f * cfg.sunglow), Color.Transparent),
                                        center = Offset(cx, cy), radius = baseR * 3.1f
                                    ),
                                    radius = baseR * 3.1f, center = Offset(cx, cy)
                                )
                            }
                            // rays
                            if (cfg.rays) {
                                rotate(angle * 0.25f, Offset(cx, cy)) {
                                    for (i in 0 until 12) {
                                        val a = (i * 30.0) * PI / 180.0
                                        val r1 = baseR * 1.35f
                                        val r2 = baseR * (if (i % 2 == 0) 1.85f else 1.62f)
                                        drawLine(
                                            sunc.copy(alpha = 0.38f),
                                            Offset(cx + cos(a).toFloat() * r1, cy + sin(a).toFloat() * r1),
                                            Offset(cx + cos(a).toFloat() * r2, cy + sin(a).toFloat() * r2),
                                            strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round
                                        )
                                    }
                                }
                            }
                            // sun body
                            drawCircle(
                                Brush.radialGradient(
                                    listOf(Color.White.copy(alpha = 0.85f), sunc, sunc.copy(alpha = 0.72f)),
                                    center = Offset(cx - baseR * 0.25f, cy - baseR * 0.28f), radius = baseR * 1.8f
                                ),
                                radius = baseR, center = Offset(cx, cy)
                            )
                            // orbit ring
                            rotate(cfg.tilt.coerceIn(0f, 45f), Offset(cx, cy)) {
                                val rx = cw * 0.36f
                                val ry = cw * 0.19f
                                drawOval(
                                    color = orbitc.copy(alpha = 0.55f), topLeft = Offset(cx - rx, cy - ry),
                                    size = Size(rx * 2f, ry * 2f), style = Stroke(width = 1.4.dp.toPx())
                                )
                                if (cfg.planets) {
                                    val pa = ((angle * 0.5 + 140) * PI / 180.0)
                                    val px = cx + cos(pa).toFloat() * rx
                                    val py = cy + sin(pa).toFloat() * ry
                                    drawCircle(planetc, 3.5.dp.toPx(), Offset(px, py))
                                }
                                if (cfg.sat) {
                                    val sa = ((angle * 0.7 + 300) * PI / 180.0)
                                    val sx = cx + cos(sa).toFloat() * rx
                                    val sy = cy + sin(sa).toFloat() * ry
                                    drawCircle(Color(0xFFEAF2FF), 2.0.dp.toPx(), Offset(sx, sy))
                                    drawLine(Color(0xFFEAF2FF).copy(alpha = 0.7f), Offset(sx - 6.dp.toPx(), sy - 2.dp.toPx()), Offset(sx + 6.dp.toPx(), sy + 2.dp.toPx()), 1.dp.toPx())
                                }
                            }
                        }
                        val sctx = LocalContext.current
                        val sunBmp = remember(cfg.sunimg) { if (cfg.sunimg.isBlank()) null else com.yasin.assistant.design.DesignStore.loadBitmap(sctx, cfg.sunimg, 360) }
                        if (sunBmp != null) {
                            Image(
                                sunBmp.asImageBitmap(), null,
                                Modifier.size((150 * cfg.sun.coerceIn(0.5f, 1.6f)).dp).clip(CircleShape).align(Alignment.Center),
                                contentScale = ContentScale.Crop
                            )
                        }
                        // orbit nodes (Memory / Soul / Chat / Settings) placed around the ring.
                        if (!cfg.nolabels) {
                            val nodes = listOf(
                                Triple(label(cfg, "orbitMemory", lang, "Memory", "মেমরি"), onOpenChat, 200f),
                                Triple(label(cfg, "orbitSoul", lang, "Soul", "সোল"), onOpenAgents, 285f),
                                Triple(label(cfg, "orbitChat", lang, "Chat", "চ্যাট"), onOpenChat, 340f),
                                Triple(label(cfg, "orbitSettings", lang, "Settings", "সেটিংস"), onOpenSettings, 55f)
                            )
                            val tiltRad = cfg.tilt.coerceIn(0f, 45f) * PI / 180.0
                            for ((name, click, deg) in nodes) {
                                val a = (deg + angle * 0.06) * PI / 180.0
                                val rx = with(density) { (w.toPx() * 0.36f) }
                                val ry = with(density) { (w.toPx() * 0.19f) }
                                val ox = cos(a) * rx
                                val oy = sin(a) * ry
                                val tx = ox * cos(tiltRad) - oy * sin(tiltRad)
                                val ty = ox * sin(tiltRad) + oy * cos(tiltRad)
                                val chipW = with(density) { 74.dp.toPx() }
                                val chipH = with(density) { 26.dp.toPx() }
                                Box(
                                    Modifier.offset { IntOffset(((w.toPx() / 2f) + tx - chipW / 2f).roundToInt(), ((h.toPx() / 2f) + ty - chipH / 2f).roundToInt()) }
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(panel.copy(alpha = 0.92f))
                                        .border(1.dp, orbitc.copy(alpha = 0.75f), RoundedCornerShape(13.dp))
                                        .clickable { click() }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(name, color = fg, fontFamily = bFont, fontSize = 11.sp, maxLines = 1)
                                }
                            }
                        }
                        if (cfg.sunlabel && !cfg.nolabels) {
                            Text(
                                label(cfg, "talkBtn", lang, "Tap to Talk", "কথা বলতে ট্যাপ করো"),
                                color = fg, fontFamily = bFont, fontSize = cfg.fs.coerceIn(11f, 15f).sp,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).clickable { onOpenLive() }
                            )
                        }
                    }
                }
                "status" -> {
                    val listening = vm.liveCall && (vm.livePhase == com.yasin.assistant.LivePhase.LISTENING || vm.livePhase == com.yasin.assistant.LivePhase.THINKING)
                    val speaking = vm.liveCall && vm.livePhase == com.yasin.assistant.LivePhase.SPEAKING
                    val muted = vm.voiceMuted
                    Column(cardModifier().padding(12.dp), horizontalAlignment = align) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(if (listening || speaking || vm.busy) brand else mut))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (listening) label(cfg, "listening", lang, "Listening…", "শুনছি…")
                                else if (speaking) tr(lang, "Speaking…", "বলছি…")
                                else if (vm.busy) tr(lang, "Working…", "কাজ করছি…")
                                else label(cfg, "status", lang, "AETHER is awake", "AETHER জেগে আছে"),
                                color = fg, fontFamily = bFont, fontSize = bodySize, modifier = Modifier.weight(1f)
                            )
                        }
                        if (cfg.lh) {
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    Modifier.weight(1f).clip(RoundedCornerShape(cfg.br.dp)).background(panel.copy(alpha = 0.9f))
                                        .border(1.dp, mut.copy(alpha = 0.5f), RoundedCornerShape(cfg.br.dp))
                                        .clickable { if (!vm.voiceMuted) { vm.voiceMuted = true; vm.stopSpeaking() } else vm.voiceMuted = false }
                                        .padding(vertical = 9.dp), contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (muted) tr(lang, "Unmute", "আনমিউট") else label(cfg, "mute", lang, "Mute", "মিউট"),
                                        color = fg, fontFamily = bFont, fontSize = bodySize
                                    )
                                }
                                Box(
                                    Modifier.weight(1f).clip(RoundedCornerShape(cfg.br.dp)).background(brand.copy(alpha = 0.22f))
                                        .border(1.dp, brand.copy(alpha = 0.8f), RoundedCornerShape(cfg.br.dp))
                                        .clickable { vm.stop(); vm.stopSpeaking(); try { if (vm.liveCall) vm.stopSpeaking() } catch (e: Exception) {} }
                                        .padding(vertical = 9.dp), contentAlignment = Alignment.Center
                                ) {
                                    Text(label(cfg, "stop", lang, "Stop", "থামাও"), color = fg, fontFamily = bFont, fontSize = bodySize)
                                }
                            }
                        }
                    }
                }
                "tasksec" -> {
                    Column(cardModifier().padding(14.dp), horizontalAlignment = align) {
                        Text(
                            label(cfg, "todayTitle", lang, "Today Tasks", "আজকের কাজ"),
                            color = gold, fontFamily = hFont, fontWeight = FontWeight.SemiBold, fontSize = 13.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        val tasks = vm.agents.take(3).map { it.name }
                        if (tasks.isEmpty()) {
                            Text(label(cfg, "todayEmpty", lang, "No tasks yet", "এখনো কোনো কাজ নেই"), color = mut, fontFamily = bFont, fontSize = bodySize)
                        } else {
                            for (t in tasks) Text("• $t", color = fg, fontFamily = bFont, fontSize = bodySize)
                        }
                    }
                }
                "news" -> {
                    Column(cardModifier().padding(14.dp), horizontalAlignment = align) {
                        Text(
                            label(cfg, "headlinesTitle", lang, "Headlines", "শিরোনাম"),
                            color = gold, fontFamily = hFont, fontWeight = FontWeight.SemiBold, fontSize = 13.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        val line = vm.messages.lastOrNull { it.text.isNotBlank() }?.text?.lineSequence()?.firstOrNull()?.take(120)
                        Text(
                            line ?: label(cfg, "headlinesEmpty", lang, "No headlines yet", "এখনো কোনো শিরোনাম নেই"),
                            color = if (line == null) mut else fg, fontFamily = bFont, fontSize = bodySize,
                            maxLines = 3, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        // Voice and walkie shortcuts stay reachable.
        if (!hidden("status")) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(cfg.br.dp + 6.dp))
                        .background(Brush.linearGradient(listOf(gold, brand, glow)))
                        .clickable { onOpenLive() }.padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) { Text(tr(lang, "🎙  Voice", "🎙  ভয়েস"), color = bg, fontFamily = hFont, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(cfg.br.dp + 6.dp))
                        .background(panel.copy(alpha = 0.92f)).border(1.dp, glow.copy(alpha = 0.6f), RoundedCornerShape(cfg.br.dp + 6.dp))
                        .clickable { onOpenWalkie() }.padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) { Text(tr(lang, "📻  Walkie", "📻  ওয়াকি"), color = fg, fontFamily = bFont, fontSize = 14.sp) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
