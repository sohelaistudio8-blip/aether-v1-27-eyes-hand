package com.yasin.assistant.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * AETHER orb: a glowing light-blue sphere with layered 3D-style rings that always rotate slowly.
 * It breathes faster when listening or speaking. Drawn on one cheap Canvas (no heavy libraries).
 */
@Composable
fun AetherOrb(modifier: Modifier = Modifier, listening: Boolean = false, speaking: Boolean = false) {
    val active = listening || speaking
    val tr = rememberInfiniteTransition(label = "orb")
    val spin by tr.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(if (active) 5500 else 16000, easing = LinearEasing)),
        label = "spin"
    )
    val pulse by tr.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (active) 900 else 2600, easing = LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "pulse"
    )
    Canvas(modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val base = minOf(w, h) * 0.20f
        val breathe = 1f + 0.06f * pulse + (if (active) 0.05f * sin(spin * PI / 180f * 6.0).toFloat() else 0f)
        val r = base * breathe

        // Outer soft glow.
        drawCircle(
            Brush.radialGradient(
                listOf(AetherCyan.copy(alpha = 0.35f), AetherBlue.copy(alpha = 0.12f), Color.Transparent),
                center = Offset(cx, cy),
                radius = r * 3.4f
            ),
            radius = r * 3.4f,
            center = Offset(cx, cy)
        )

        // Layered rotating rings (ellipses seen in 3D: rotate + squashed scale).
        for (i in 0 until 3) {
            val ringR = r * (1.45f + i * 0.36f)
            val tilt = spin * (if (i % 2 == 0) 1f else -0.75f) + i * 38f
            val squash = 0.24f + 0.26f * (0.5f + 0.5f * sin((spin + i * 55f) * PI / 180f).toFloat())
            val alpha = (0.62f - i * 0.14f)
            rotate(tilt, Offset(cx, cy)) {
                drawOval(
                    brush = Brush.linearGradient(
                        listOf(AetherCyan.copy(alpha = alpha), AetherViolet.copy(alpha = alpha * 0.7f), AetherPink.copy(alpha = alpha * 0.45f)),
                        start = Offset(cx - ringR, cy),
                        end = Offset(cx + ringR, cy)
                    ),
                    topLeft = Offset(cx - ringR, cy - ringR * squash),
                    size = Size(ringR * 2f, ringR * 2f * squash),
                    style = Stroke(width = (3.2f - i * 0.5f) * density)
                )
                // A bright bead on each ring so the motion is easy to see.
                val ang = (spin * 2f + i * 120f) * PI / 180.0
                drawCircle(
                    color = AetherCyan.copy(alpha = 0.85f - i * 0.15f),
                    radius = (3.2f - i * 0.4f) * density,
                    center = Offset(cx + ringR * cos(ang).toFloat(), cy + ringR * squash * sin(ang).toFloat())
                )
            }
        }

        // Glossy 3D sphere: deep blue body, bright top-left highlight, soft inner shadow and energy sparks.
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFEAF6FF), AetherCyan, AetherBlue, Color(0xFF0E2448)),
                center = Offset(cx - r * 0.34f, cy - r * 0.38f),
                radius = r * 1.75f
            ),
            radius = r,
            center = Offset(cx, cy)
        )
        // Gloss highlight (specular spot) for a glassy look.
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.0f)),
                center = Offset(cx - r * 0.36f, cy - r * 0.42f),
                radius = r * 0.55f
            ),
            radius = r * 0.55f,
            center = Offset(cx - r * 0.36f, cy - r * 0.42f)
        )
        // Bottom rim light and thin outline.
        drawArc(
            color = AetherCyan.copy(alpha = 0.55f),
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(cx - r * 0.92f, cy - r * 0.92f),
            size = Size(r * 1.84f, r * 1.84f),
            style = Stroke(width = 2.2f * density)
        )
        drawCircle(color = AetherGray.copy(alpha = 0.35f), radius = r, center = Offset(cx, cy), style = Stroke(width = 1.6f * density))
        // Small energy particles orbiting the sphere.
        for (i in 0 until 7) {
            val ang = (spin * 1.6f + i * 51.4f) * PI / 180.0
            val orbit = r * (1.28f + (i % 3) * 0.16f)
            val px = cx + orbit * cos(ang).toFloat()
            val py = cy + orbit * 0.55f * sin(ang).toFloat()
            drawCircle(AetherCyan.copy(alpha = 0.75f), (1.6f + (i % 2)) * density, Offset(px, py))
        }
    }
}

/** Small live waveform bars. Cheap: one infinite transition, drawn in a Canvas. */
@Composable
fun LiveWaveform(modifier: Modifier = Modifier, active: Boolean = false) {
    val tr = rememberInfiniteTransition(label = "wave")
    val t by tr.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (active) 900 else 2400, easing = LinearEasing)),
        label = "waveT"
    )
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val bars = 17
        val gap = w / bars
        for (i in 0 until bars) {
            val phase = (t * 2f + i * 0.31f) * 2f * PI.toFloat()
            val amp = (0.25f + 0.75f * (0.5f + 0.5f * sin(phase).toFloat())) * (if (active) 1f else 0.45f)
            val bh = h * amp
            val x = i * gap + gap * 0.5f
            drawLine(
                color = (if (i % 3 == 0) AetherPink else AetherCyan).copy(alpha = 0.85f),
                start = Offset(x, h / 2f - bh / 2f),
                end = Offset(x, h / 2f + bh / 2f),
                strokeWidth = gap * 0.32f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        }
    }
}
