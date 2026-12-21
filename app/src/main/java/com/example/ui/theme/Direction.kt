package com.example.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.AppDesignDirection

/**
 * Visual directions for Aman.
 *
 * The app's look used to be hard-coded: translucent smoked glass, blurred tint layers,
 * gradient fills and 20-24dp rounded corners everywhere. That is the "AI app" look Hamza
 * rejected. A direction is a small set of tokens (palette, corner caps, hairline treatment,
 * flat vs glass) that every surface component reads, so the whole app changes shape at once
 * instead of each screen carrying its own styling.
 *
 * CLASSIC keeps the original glass look so nothing changes until a direction is picked.
 * MEASURE, PAPER and SIGNAL are flat: solid fills, sharp or nearly sharp corners, no blur,
 * no gloss, no gradients.
 */
data class AmanDirectionTokens(
    val id: AppDesignDirection,
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceStrong: Color,
    val surfaceInset: Color,
    val ink: Color,
    val inkMuted: Color,
    val hairline: Color,
    val accent: Color,
    val onAccent: Color,
    val safe: Color,
    val suspicious: Color,
    val danger: Color,
    val listening: Color,
    /** Cap applied to every corner radius a caller asks for. */
    val radiusCap: Dp,
    val cardRadius: Dp,
    val controlRadius: Dp,
    val pillRadius: Dp,
    val hairlineWidth: Dp,
    /** True = solid fills only: no blur, no gradient, no specular rim. */
    val flat: Boolean,
    val circleControls: Boolean,
    /** Solid accent band along the leading edge of call cards, like a signage stripe. */
    val edgeBand: Boolean,
    val bandWidth: Dp,
    /** Cards keep a hairline outline; SIGNAL drops it and relies on tone difference. */
    val outlined: Boolean
) {
    /** Radius a component actually uses: the caller's wish, capped by the direction. */
    fun radius(requested: Dp): Dp = if (requested > radiusCap) radiusCap else requested
}

private val ClassicTokens = AmanDirectionTokens(
    id = AppDesignDirection.CLASSIC,
    isDark = true,
    background = DarkBgBase,
    surface = Color(0xFF161618),
    surfaceStrong = Color(0xFF1C1C1E),
    surfaceInset = DarkKeySurface,
    ink = InkDarkPrimary,
    inkMuted = InkDarkSecondary,
    hairline = Color(0x24FFFFFF),
    accent = AmanCyan,
    onAccent = Color.White,
    safe = AmanSafeGreen,
    suspicious = AmanSuspiciousAmber,
    danger = AmanDangerRed,
    listening = Color(0xFFE5E5EA),
    radiusCap = 999.dp,
    cardRadius = 20.dp,
    controlRadius = 999.dp,
    pillRadius = 999.dp,
    hairlineWidth = 0.65.dp,
    flat = false,
    circleControls = true,
    edgeBand = false,
    bandWidth = 0.dp,
    outlined = true
)

/** «مقياس» — a measuring instrument: near-black, hairline rules, square corners. */
private val MeasureTokens = AmanDirectionTokens(
    id = AppDesignDirection.MEASURE,
    isDark = true,
    background = Color(0xFF08090A),
    surface = Color(0xFF121316),
    surfaceStrong = Color(0xFF17181C),
    surfaceInset = Color(0xFF1B1D21),
    ink = Color(0xFFF2F3F5),
    inkMuted = Color(0xFF8A8F98),
    hairline = Color(0xFF2A2D33),
    accent = Color(0xFFE8EBEF),
    onAccent = Color(0xFF08090A),
    safe = Color(0xFF3ED27A),
    suspicious = Color(0xFFF2B03C),
    danger = Color(0xFFF2453D),
    listening = Color(0xFFB9BFC9),
    radiusCap = 0.dp,
    cardRadius = 0.dp,
    controlRadius = 0.dp,
    pillRadius = 0.dp,
    hairlineWidth = 1.dp,
    flat = true,
    circleControls = false,
    edgeBand = false,
    bandWidth = 0.dp,
    outlined = true
)

/** «ورق» — printed paper: warm off-white, black ink, thin rules, 2dp corners. */
private val PaperTokens = AmanDirectionTokens(
    id = AppDesignDirection.PAPER,
    isDark = false,
    background = Color(0xFFF2EFE7),
    surface = Color(0xFFFFFFFF),
    surfaceStrong = Color(0xFFFFFFFF),
    surfaceInset = Color(0xFFE8E3D6),
    ink = Color(0xFF14120D),
    inkMuted = Color(0xFF6B6659),
    hairline = Color(0xFFD8D2C2),
    // Green is the app's own colour now: printed paper with a deep green ink for actions.
    accent = Color(0xFF1B6B3A),
    onAccent = Color(0xFFF7F5EE),
    safe = Color(0xFF1F7A46),
    suspicious = Color(0xFFB4761B),
    danger = Color(0xFFB3352C),
    listening = Color(0xFF14120D),
    radiusCap = 2.dp,
    cardRadius = 2.dp,
    controlRadius = 2.dp,
    pillRadius = 2.dp,
    hairlineWidth = 1.dp,
    flat = true,
    circleControls = false,
    edgeBand = false,
    bandWidth = 0.dp,
    outlined = true
)

/** «إشارة» — signage: solid tone blocks, no outlines, hazard accent, solid edge bands. */
private val SignalTokens = AmanDirectionTokens(
    id = AppDesignDirection.SIGNAL,
    isDark = true,
    background = Color(0xFF121212),
    surface = Color(0xFF1D1D1D),
    surfaceStrong = Color(0xFF262626),
    surfaceInset = Color(0xFF2B2B2B),
    ink = Color(0xFFFFFFFF),
    inkMuted = Color(0xFFA6A6A6),
    hairline = Color(0xFF333333),
    accent = Color(0xFFFFD400),
    onAccent = Color(0xFF000000),
    safe = Color(0xFF22C55E),
    suspicious = Color(0xFFFFB000),
    danger = Color(0xFFFF3B30),
    listening = Color(0xFFFFD400),
    radiusCap = 0.dp,
    cardRadius = 0.dp,
    controlRadius = 0.dp,
    pillRadius = 0.dp,
    hairlineWidth = 0.dp,
    flat = true,
    circleControls = false,
    edgeBand = true,
    bandWidth = 6.dp,
    outlined = false
)

fun amanTokensFor(direction: AppDesignDirection): AmanDirectionTokens = when (direction) {
    AppDesignDirection.CLASSIC -> ClassicTokens
    AppDesignDirection.MEASURE -> MeasureTokens
    AppDesignDirection.PAPER -> PaperTokens
    AppDesignDirection.SIGNAL -> SignalTokens
}

val LocalAmanDirection = staticCompositionLocalOf { ClassicTokens }
