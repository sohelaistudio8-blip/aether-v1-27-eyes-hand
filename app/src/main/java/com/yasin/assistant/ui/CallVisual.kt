package com.yasin.assistant.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import com.yasin.assistant.util.CallStage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * 1.24.0: the live call visual, used ONLY on the call screen.
 * One cheap Canvas, no orb, no orbiting dots, no bouncing dots.
 * - DIALING / RINGING: calm breathing rings.
 * - LISTENING: bars + ring driven by the REAL microphone level (VoiceRecorder.onLevel).
 * - THINKING: thin rotating scanner arc.
 * - SPEAKING: bars + ring driven by the REAL speaker level (VoicePlayer.liveLevel); when the level
 *   is not available (for example MP3 without Visualizer) the bars keep a soft pulse so the screen
 *   still shows that AETHER is talking.
 */
@Composable
fun CallVisual(
    modifier: Modifier = Modifier,
    stage: CallStage,
    listening: Boolean,
    thinking: Boolean,
    speaking: Boolean,
    level: Float
) {
    val active = listening || thinking || speaking
    val transition = rememberInfiniteTransition(label = "callVisual")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(if (thinking) 1500 else 2200, easing = LinearEasing),
            RepeatMode.Restart
        ),
        label = "phase"
    )
    val breath by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (active) 1100 else 2400, easing = LinearEasing), RepeatMode.Reverse),
        label = "breath"
    )
    val lv = level.coerceIn(0f, 1f)

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val base = minOf(w, h) * 0.23f
        val ang = phase * 2f * PI.toFloat()

        // Soft glow behind the core; grows with the real level.
        val glowR = base * (1.9f + 0.5f * lv + 0.12f * breath)
        drawCircle(
            Brush.radialGradient(
                listOf(AetherCyan.copy(alpha = 0.32f + 0.18f * lv), AetherBlue.copy(alpha = 0.10f), Color.Transparent),
                center = Offset(cx, cy),
                radius = glowR
            ),
            radius = glowR,
            center = Offset(cx, cy)
        )

        // Outer calm ring (breathing). Two rings only while dialing / ringing.
        val ringR = base * (1.45f + 0.06f * breath + 0.22f * lv)
        drawCircle(
            color = AetherCyan.copy(alpha = 0.55f),
            radius = ringR,
            center = Offset(cx, cy),
            style = Stroke(width = 3.2f * density)
        )
        if (stage != CallStage.ACTIVE || (!listening && !thinking && !speaking)) {
            // Ringing / dialing: a second soft ring breathes outward, like a phone call waiting.
            val r2 = ringR * (1.12f + 0.18f * breath)
            drawCircle(
                color = AetherCyan.copy(alpha = 0.22f * (1f - breath * 0.6f)),
                radius = r2,
                center = Offset(cx, cy),
                style = Stroke(width = 2f * density)
            )
        }

        // THINKING: thin scanner arc turning around the core.
        if (thinking) {
            rotate(phase * 360f, Offset(cx, cy)) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(Color.Transparent, AetherCyan, AetherViolet, Color.Transparent),
                        center = Offset(cx, cy)
                    ),
                    startAngle = 0f,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(cx - ringR * 0.86f, cy - ringR * 0.86f),
                    size = Size(ringR * 1.72f, ringR * 1.72f),
                    style = Stroke(width = 4f * density, cap = StrokeCap.Round)
                )
            }
            // Inner scan line, like a read head.
            val sweep = ang * 1.5f
            val sx = cx + ringR * 0.62f * kotlin.math.cos(sweep)
            val sy = cy + ringR * 0.62f * kotlin.math.sin(sweep)
            drawCircle(color = Color.White.copy(alpha = 0.85f), radius = 3.4f * density, center = Offset(sx, sy))
        }

        // Core sphere: calm glassy circle, brighter with the real level.
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    Color(0xFFEAF6FF).copy(alpha = 0.92f),
                    AetherCyan.copy(alpha = 0.85f + 0.1f * lv),
                    AetherBlue,
                    Color(0xFF0E2448)
                ),
                center = Offset(cx - base * 0.32f, cy - base * 0.36f),
                radius = base * (1.65f + 0.25f * lv)
            ),
            radius = base * (1f + 0.06f * lv + 0.03f * breath),
            center = Offset(cx, cy)
        )
        // Inner core pulse (speaking / listening loudness).
        if (active) {
            drawCircle(
                color = Color.White.copy(alpha = 0.10f + 0.22f * lv),
                radius = base * (0.55f + 0.25f * lv),
                center = Offset(cx, cy)
            )
        }

        // LISTENING / SPEAKING: waveform bars across the lower part, driven by the real level.
        if (listening || speaking) {
            val bars = 25
            val span = w * 0.78f
            val gap = span / bars
            val baseY = cy + base * 1.78f
            // With no level yet (synthesizing / MP3 level unavailable) keep a soft visible pulse.
            val floor = if (speaking) 0.16f + 0.06f * sin(ang * 2f) else 0.05f
            val amp = maxOf(lv, floor)
            for (i in 0 until bars) {
                val u = i / (bars - 1f)
                val envelope = 0.35f + 0.65f * sin(u * PI.toFloat())
                val wobble = 0.55f + 0.45f * abs(sin(ang * 2f + i * 0.55f))
                val bh = (4f + (base * 1.15f) * amp * envelope * wobble) * density * 0.75f
                val x = cx - span / 2f + i * gap + gap * 0.5f
                drawLine(
                    color = (if (i % 4 == 0) AetherViolet else AetherCyan).copy(alpha = 0.85f),
                    start = Offset(x, baseY - bh / 2f),
                    end = Offset(x, baseY + bh / 2f),
                    strokeWidth = gap * 0.42f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
