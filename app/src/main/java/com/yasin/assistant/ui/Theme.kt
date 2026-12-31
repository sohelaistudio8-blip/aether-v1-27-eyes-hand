package com.yasin.assistant.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// 1.12 palette: BLUE + BLACK ONLY (deep space black, light blue, azure, soft gray-blue). No blue-green, no warm accent.
val AetherBg = Color(0xFF04070F)
val AetherCyan = Color(0xFF7CC4FF)      // light blue (main accent)
val AetherBlue = Color(0xFF3E8BFF)      // stronger blue
val AetherViolet = Color(0xFF9DB7E8)    // soft gray-blue (gradient partner)
val AetherPink = Color(0xFF6FB6FF)      // azure accent (kept name for old code; still blue)
val AetherGray = Color(0xFFB8C4D9)
val AetherSurface = Color(0xFF0B1220)

// 1.21.0 Design Studio: the active design for background/stars. Defaults keep the old look.
val LocalDesign = compositionLocalOf { com.yasin.assistant.design.DesignConfig() }

// 1.20.5 design tokens (glass + gradient, no blur: light on a 4 GB phone like Vivo Y03t).
val AetherGlassTop = Color(0xCC13223B)
val AetherGlassBottom = Color(0xB30A1426)
val AetherHairline = Color(0x667CC4FF)
val AetherGradientStart = Color(0xFF7CC4FF)
val AetherGradientMid = Color(0xFF3E8BFF)
val AetherGradientEnd = Color(0xFF6FA8FF)

val AetherShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

val AetherTypography = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 28.sp, letterSpacing = 0.2.sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = 0.2.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp)
)

/** Dark futuristic light-blue and gray theme with a warm accent. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = AetherCyan,
        onPrimary = Color(0xFF03121F),
        primaryContainer = Color(0xFF16324F),
        onPrimaryContainer = Color(0xFFD6ECFF),
        secondary = AetherViolet,
        onSecondary = Color(0xFF0B1526),
        secondaryContainer = Color(0xFF1B2940),
        onSecondaryContainer = Color(0xFFDCE6F7),
        tertiary = AetherPink,
        onTertiary = Color(0xFF2A1600),
        tertiaryContainer = Color(0xFF4A2E12),
        onTertiaryContainer = Color(0xFFFFE2C2),
        background = AetherBg,
        onBackground = Color(0xFFEAF2FF),
        surface = AetherSurface,
        onSurface = Color(0xFFEAF2FF),
        surfaceVariant = Color(0xFF141E33),
        onSurfaceVariant = AetherGray,
        outline = Color(0xFF33415C),
        error = Color(0xFFFF8A9B),
        errorContainer = Color(0xFF4A1020),
        onErrorContainer = Color(0xFFFFD0DA)
    )
    // Every Text, Switch label and RadioButton text uses the light onBackground colour by default.
    // 1.20.5: shapes and typography are wired into every MaterialTheme screen.
    CompositionLocalProvider(LocalContentColor provides colors.onBackground) {
        MaterialTheme(colorScheme = colors, shapes = AetherShapes, typography = AetherTypography, content = content)
    }
}

/** Cheap always-moving star layer. Only drawn when the screen is visible. */
@Composable
private fun LiveStars(cfg: com.yasin.assistant.design.DesignConfig) {
    val owner = LocalLifecycleOwner.current
    if (owner.lifecycle.currentState == Lifecycle.State.RESUMED) {
        val tr = rememberInfiniteTransition(label = "stars")
        val t by tr.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(42000, easing = LinearEasing), RepeatMode.Restart),
            label = "starT"
        )
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Deep space: two slow drifting blue nebula clouds (radial gradients, no blur cost).
            val nebX = w * (0.28f + 0.06f * sin(t * 2.0 * PI).toFloat())
            val nebY = h * (0.30f + 0.04f * cos(t * 2.0 * PI).toFloat())
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFF1A4FA8).copy(alpha = 0.32f), Color(0xFF0E2A6B).copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(nebX, nebY), radius = w * 0.85f
                ),
                radius = w * 0.85f, center = Offset(nebX, nebY)
            )
            val neb2X = w * (0.72f + 0.05f * cos(t * 2.0 * PI).toFloat())
            val neb2Y = h * (0.68f + 0.04f * sin(t * 2.0 * PI).toFloat())
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFF2B6BE0).copy(alpha = 0.22f), Color(0xFF0B1C44).copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(neb2X, neb2Y), radius = w * 0.75f
                ),
                radius = w * 0.75f, center = Offset(neb2X, neb2Y)
            )
            // Starfield with depth: 3 layers, far stars slow and dim, near stars faster and bright.
            // 1.21.0: count/size/colour/twinkle/shooting star come from the Design Studio config.
            val starCol = designColor(cfg.starc, Color(0xFFDDF0FF))
            val count = if (cfg.stars) 42 else 0
            for (i in 0 until count) {
                val layer = i % 3
                val seed = i * 37.13f
                val sx = ((seed * 13.7f) % 1f).let { if (it < 0) it + 1f else it }
                val sp = when (layer) { 0 -> 0.25f; 1 -> 0.5f; else -> 0.9f } * cfg.speed.coerceIn(0.2f, 3f)
                val y = ((seed * 3.1f % 1f + 1f) % 1f - t * sp) % 1f
                val yy = if (y < 0f) y + 1f else y
                val x = (sx + 0.025f * sin((t + i * 0.1f) * 2.0 * PI).toFloat()) * w
                val r = (0.9f + layer * 0.7f) * density * cfg.starsSize.coerceIn(0.5f, 2.5f)
                val blink = if (cfg.twinkle) 0.3f + 0.55f * (0.5f + 0.5f * sin((t * 6f + i) * 2.0 * PI).toFloat()) else 0.75f
                val col = if (layer == 2) starCol else starCol.copy(alpha = 0.75f)
                drawCircle(col.copy(alpha = (blink * (0.35f + layer * 0.2f)).coerceAtMost(0.95f)), r, Offset(x, yy * h))
            }
            // One cheap shooting star, only when enabled in the design.
            if (cfg.shoot) {
                val p = (t * 9f) % 1f
                val headX = w * (0.1f + 0.8f * p)
                val headY = h * (0.12f + 0.28f * p)
                val tailX = headX - w * 0.10f
                val tailY = headY - h * 0.045f
                drawLine(
                    Brush.linearGradient(listOf(Color.Transparent, starCol.copy(alpha = (0.85f * sin(p * PI).toFloat()).coerceIn(0f, 0.85f))), start = Offset(tailX, tailY), end = Offset(headX, headY)),
                    start = Offset(tailX, tailY), end = Offset(headX, headY), strokeWidth = 1.6f * density
                )
            }
            // One thin blue orbit arc for a live, futuristic feel.
            drawArc(
                color = AetherBlue.copy(alpha = 0.16f),
                startAngle = t * 360f,
                sweepAngle = 85f,
                useCenter = false,
                topLeft = Offset(w * 0.12f, h * 0.12f),
                size = Size(w * 0.76f, w * 0.76f),
                style = Stroke(width = 1.5f * density)
            )
        }
    }
}

/** Full-screen dark gradient with soft glow spots and a light animated star layer. */
@Composable
fun AetherBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val cfg = LocalDesign.current
    val topBg = designColor(cfg.bg, Color(0xFF07142A))
    val bgCtx = androidx.compose.ui.platform.LocalContext.current
    val bgBitmap = remember(cfg.bgimg) {
        if (cfg.bgimg.isBlank()) null else com.yasin.assistant.design.DesignStore.loadBitmap(bgCtx, cfg.bgimg, 900)
    }
    Box(
        modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(topBg, Color(0xFF03060C))
                )
            )
    ) {
        if (bgBitmap != null) {
            androidx.compose.foundation.Image(
                bitmap = bgBitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = cfg.dim.coerceIn(0f, 0.8f))))
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(AetherBlue.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(0f, 0f),
                        radius = 950f
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(AetherBlue.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(1080f, 2200f),
                        radius = 1100f
                    )
                )
        )
        if (cfg.stars) LiveStars(cfg)
        content()
    }
}

/**
 * 1.20.5: glass card. Soft glass gradient + hairline border, NO blur (cheap on low-RAM phones).
 */
@Composable
fun PremiumCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    corners: Int = 22,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(corners.dp)
    val base = modifier
        .clip(shape)
        .background(Brush.verticalGradient(listOf(AetherGlassTop, AetherGlassBottom)))
        .border(1.dp, Brush.linearGradient(listOf(AetherHairline, Color(0x337CC4FF))), shape)
    val clickable = if (onClick != null) base.clickable { onClick() } else base
    Column(modifier = clickable.padding(contentPadding), content = content)
}

/** 1.20.5: gradient button with press-scale feedback. Light: one animated scale value. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: String = "",
    enabled: Boolean = true
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, tween(90), label = "pressScale")
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.5f }
            .clip(shape)
            .background(Brush.linearGradient(listOf(AetherGradientStart, AetherGradientMid, AetherGradientEnd)))
            .border(1.dp, Color(0x66FFFFFF), shape)
            .pointerInput(enabled) {
                detectTapGestures(
                    onPress = {
                        if (enabled) { pressed = true; try { awaitRelease() } finally { pressed = false } }
                    },
                    onTap = { if (enabled) onClick() }
                )
            }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (leading.isBlank()) text else "$leading  $text",
            color = Color(0xFF04121C),
            style = MaterialTheme.typography.labelLarge,
            fontSize = 15.sp,
            textAlign = TextAlign.Center
        )
    }
}

/** 1.20.5: fade + rise entrance animation. One short tween per element, no continuous work. */
@Composable
fun Modifier.aetherEntrance(delayMs: Int = 0): Modifier {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (delayMs > 0) delay(delayMs.toLong())
        shown = true
    }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(380), label = "entAlpha")
    val rise by animateFloatAsState(if (shown) 0f else 18f, tween(380), label = "entRise")
    return this.graphicsLayer {
        this.alpha = alpha
        translationY = rise * density
    }
}
