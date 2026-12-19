package com.example.ui.components

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.RiskLevel
import com.example.ui.theme.LocalAmanDirection
import com.example.ui.theme.LocalLiquidGlass

/**
 * App backdrop. CLASSIC keeps the original OLED black with an optional ambient verdict tint.
 * A flat direction paints one solid colour and nothing else: no gradient, no glow, no tint wash.
 */
@Composable
fun LiquidAuroraBackground(
    modifier: Modifier = Modifier,
    accentOverride: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val glass = LocalLiquidGlass.current
    val tokens = LocalAmanDirection.current
    val animatedOverride by animateColorAsState(
        targetValue = accentOverride ?: Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "ambient_tint"
    )

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = if (tokens.flat) tokens.background else if (glass.isDark) Color(0xFF000000) else Color(0xFFF2F2F7))

            if (!tokens.flat && animatedOverride.alpha > 0.01f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to animatedOverride.copy(alpha = if (glass.isDark) 0.14f else 0.10f),
                            0.35f to animatedOverride.copy(alpha = if (glass.isDark) 0.04f else 0.03f),
                            1.0f to Color.Transparent
                        )
                    )
                )
            }
        }
        content()
    }
}

/**
 * The one surface every screen draws on.
 *
 * CLASSIC: smoked translucent glass with a GPU blur wash and a specular hairline rim.
 * Flat directions: one solid fill, a capped corner radius and (except SIGNAL) a single
 * hairline outline. No gradient, no blur, no gloss, no shadow.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    accentTint: Color? = null,
    strong: Boolean = false,
    elevation: Dp = 0.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val glass = LocalLiquidGlass.current
    val tokens = LocalAmanDirection.current
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier

    if (tokens.flat) {
        val shape: Shape = RoundedCornerShape(tokens.radius(cornerRadius))
        val fill = when {
            accentTint != null -> blend(tokens.surface, accentTint, if (tokens.isDark) 0.14f else 0.10f)
            strong -> tokens.surfaceStrong
            else -> tokens.surface
        }
        val outline = when {
            !tokens.outlined -> null
            accentTint != null -> accentTint.copy(alpha = 0.55f)
            else -> tokens.hairline
        }
        Box(
            modifier = modifier
                .clip(shape)
                .background(fill)
                .then(
                    if (outline != null) {
                        Modifier.border(width = tokens.hairlineWidth, color = outline, shape = shape)
                    } else {
                        Modifier
                    }
                )
                .then(clickMod)
        ) {
            content()
        }
        return
    }

    val shape: Shape = RoundedCornerShape(cornerRadius)

    val baseTop = if (glass.isDark) {
        if (strong) Color(0xEB1E1E20) else Color(0xD6161618)
    } else {
        if (strong) Color(0xF5FFFFFF) else Color(0xE0FFFFFF)
    }
    val baseBottom = if (glass.isDark) {
        if (strong) Color(0xF2151517) else Color(0xE0111113)
    } else {
        Color(0xD6F7F7FA)
    }

    val subtleTint = accentTint?.copy(alpha = if (glass.isDark) 0.08f else 0.06f) ?: Color.Transparent

    val borderBrush = Brush.verticalGradient(
        colors = listOf(
            if (glass.isDark) Color.White.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.85f),
            if (glass.isDark) Color.White.copy(alpha = 0.04f) else Color.Black.copy(alpha = 0.06f)
        )
    )

    Box(
        modifier = modifier
            .clip(shape)
            .then(clickMod)
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(listOf(baseTop, baseBottom)))
        )

        if (subtleTint.alpha > 0f) {
            val tintMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier
                    .matchParentSize()
                    .blur(radius = 22.dp, edgeTreatment = BlurredEdgeTreatment.Rectangle)
                    .background(subtleTint)
            } else {
                Modifier
                    .matchParentSize()
                    .background(Brush.verticalGradient(listOf(subtleTint, Color.Transparent)))
            }
            Box(modifier = tintMod)
        }

        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.White.copy(alpha = if (glass.isDark) 0.05f else 0.35f),
                            0.35f to Color.Transparent
                        )
                    )
                )
                .border(width = 0.65.dp, brush = borderBrush, shape = shape)
        )

        content()
    }
}

/** Solid mix of [base] and [overlay] at [amount], so flat surfaces tint without transparency. */
private fun blend(base: Color, overlay: Color, amount: Float): Color = Color(
    red = base.red + (overlay.red - base.red) * amount,
    green = base.green + (overlay.green - base.green) * amount,
    blue = base.blue + (overlay.blue - base.blue) * amount,
    alpha = 1f
)

@Composable
fun LiquidGlassPill(
    modifier: Modifier = Modifier,
    accentTint: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalAmanDirection.current
    LiquidGlassCard(
        modifier = modifier,
        cornerRadius = if (tokens.flat) tokens.pillRadius else 999.dp,
        accentTint = accentTint,
        strong = true,
        onClick = onClick,
        content = content
    )
}

/**
 * Control button. CLASSIC is a circle; flat directions are squares or near-squares so the
 * keypad and the in-call controls read as a grid of blocks instead of floating bubbles.
 */
@Composable
fun LiquidGlassCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    accentTint: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val glass = LocalLiquidGlass.current
    val tokens = LocalAmanDirection.current

    if (tokens.flat) {
        val shape: Shape = if (tokens.circleControls) CircleShape else RoundedCornerShape(tokens.controlRadius)
        val fill = when {
            accentTint != null -> blend(tokens.surfaceInset, accentTint, 0.22f)
            else -> tokens.surfaceInset
        }
        val border = when {
            !tokens.outlined -> null
            accentTint != null -> accentTint.copy(alpha = 0.6f)
            else -> tokens.hairline
        }
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(fill)
                .then(
                    if (border != null) {
                        Modifier.border(width = tokens.hairlineWidth, color = border, shape = shape)
                    } else {
                        Modifier
                    }
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
            content = content
        )
        return
    }

    val fillColor = when {
        accentTint != null -> accentTint.copy(alpha = if (glass.isDark) 0.18f else 0.14f)
        glass.isDark -> Color(0xFF1E1E20)
        else -> Color(0xFFE5E5EA)
    }
    val borderColor = if (glass.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(fillColor)
            .border(width = 0.6.dp, color = borderColor, shape = CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
fun riskColorFor(level: RiskLevel): Color {
    val glass = LocalLiquidGlass.current
    return when (level) {
        RiskLevel.LISTENING -> glass.listening
        RiskLevel.SAFE -> glass.safe
        RiskLevel.SUSPICIOUS -> glass.suspicious
        RiskLevel.DANGER -> glass.danger
    }
}

/**
 * Acoustic level bars. Flat directions draw square bars; CLASSIC keeps the rounded caps.
 */
@Composable
fun LiveWaveformVisualizer(
    amplitudes: List<Float>,
    color: Color,
    modifier: Modifier = Modifier
) {
    val tokens = LocalAmanDirection.current
    Canvas(modifier = modifier) {
        if (amplitudes.isEmpty()) return@Canvas
        val count = amplitudes.size
        val gap = 3.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2.dp.toPx())
        val centerY = size.height / 2f

        for (i in 0 until count) {
            val amp = amplitudes[i].coerceIn(0.10f, 1f)
            val barH = (size.height * amp).coerceAtLeast(4.dp.toPx())
            val x = i * (barWidth + gap)
            val top = centerY - barH / 2f
            val radius = if (tokens.flat) 0f else barWidth / 2f
            drawRoundRect(
                color = color.copy(alpha = 0.45f + 0.55f * amp),
                topLeft = Offset(x, top),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(radius, radius)
            )
        }
    }
}

/**
 * Clean minimal circular progress ring.
 */
@Composable
fun WarmupProgressRing(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 3.dp,
    centerContent: @Composable BoxScope.() -> Unit = {}
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "warmup_ring"
    )
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize().padding(strokeWidth / 2)) {
            val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = color.copy(alpha = 0.16f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = stroke
            )
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 360f * animatedProgress,
                useCenter = false,
                style = stroke
            )
        }
        centerContent()
    }
}
