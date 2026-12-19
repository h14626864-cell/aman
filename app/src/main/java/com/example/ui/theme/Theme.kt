package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.example.model.AppDesignDirection
import com.example.model.AppLanguage
import com.example.model.ThemeMode
import com.example.ui.i18n.LocalAppLanguage

data class LiquidGlassColors(
    val isDark: Boolean,
    val glassFill: Color,
    val glassFillStrong: Color,
    val glassHighlightTop: Color,
    val glassHighlightBottom: Color,
    val glassShadow: Color,
    val subtleText: Color,
    val safe: Color,
    val suspicious: Color,
    val danger: Color,
    val listening: Color
)

val LocalLiquidGlass = staticCompositionLocalOf {
    LiquidGlassColors(
        isDark = true,
        glassFill = Color(0xCC161618),
        glassFillStrong = Color(0xE61C1C1E),
        glassHighlightTop = Color(0x26FFFFFF),
        glassHighlightBottom = Color(0x0AFFFFFF),
        glassShadow = Color(0x88000000),
        subtleText = InkDarkSecondary,
        safe = AmanSafeGreen,
        suspicious = AmanSuspiciousAmber,
        danger = AmanDangerRed,
        listening = Color(0xFFE5E5EA)
    )
}

private val AmanDarkScheme = darkColorScheme(
    primary = AmanCyan,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1C2430),
    onPrimaryContainer = Color(0xFFE5F0FF),
    secondary = AmanSafeGreen,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF142419),
    onSecondaryContainer = Color(0xFFD5F5DD),
    tertiary = AmanSuspiciousAmber,
    onTertiary = Color.Black,
    error = AmanDangerRed,
    onError = Color.White,
    background = DarkBgBase,
    onBackground = InkDarkPrimary,
    surface = DarkBgElevated,
    onSurface = InkDarkPrimary,
    surfaceVariant = DarkObsidianCard,
    onSurfaceVariant = InkDarkSecondary,
    outline = Color(0x24FFFFFF)
)

private val AmanLightScheme = lightColorScheme(
    primary = AmanCyanDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFF),
    onPrimaryContainer = Color(0xFF002D66),
    secondary = Color(0xFF248A3D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD8F5DF),
    onSecondaryContainer = Color(0xFF0A3D17),
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    error = AmanDangerRed,
    onError = Color.White,
    background = LightBgBase,
    onBackground = InkLightPrimary,
    surface = LightBgElevated,
    onSurface = InkLightPrimary,
    surfaceVariant = Color(0xFFE5E5EA),
    onSurfaceVariant = InkLightSecondary,
    outline = Color(0x24000000)
)

/** Material scheme for a flat direction: solid tones, no tinted containers. */
private fun schemeFor(tokens: AmanDirectionTokens): ColorScheme {
    val onError = if (tokens.id == AppDesignDirection.PAPER) Color.White else Color.Black
    return if (tokens.isDark) {
        darkColorScheme(
            primary = tokens.accent,
            onPrimary = tokens.onAccent,
            primaryContainer = tokens.surfaceInset,
            onPrimaryContainer = tokens.ink,
            secondary = tokens.safe,
            onSecondary = tokens.onAccent,
            secondaryContainer = tokens.surfaceInset,
            onSecondaryContainer = tokens.ink,
            tertiary = tokens.suspicious,
            onTertiary = tokens.onAccent,
            error = tokens.danger,
            onError = onError,
            background = tokens.background,
            onBackground = tokens.ink,
            surface = tokens.surface,
            onSurface = tokens.ink,
            surfaceVariant = tokens.surfaceInset,
            onSurfaceVariant = tokens.inkMuted,
            outline = tokens.hairline,
            outlineVariant = tokens.hairline
        )
    } else {
        lightColorScheme(
            primary = tokens.accent,
            onPrimary = tokens.onAccent,
            primaryContainer = tokens.surfaceInset,
            onPrimaryContainer = tokens.ink,
            secondary = tokens.safe,
            onSecondary = tokens.onAccent,
            secondaryContainer = tokens.surfaceInset,
            onSecondaryContainer = tokens.ink,
            tertiary = tokens.suspicious,
            onTertiary = tokens.onAccent,
            error = tokens.danger,
            onError = onError,
            background = tokens.background,
            onBackground = tokens.ink,
            surface = tokens.surface,
            onSurface = tokens.ink,
            surfaceVariant = tokens.surfaceInset,
            onSurfaceVariant = tokens.inkMuted,
            outline = tokens.hairline,
            outlineVariant = tokens.hairline
        )
    }
}

private fun glassFor(tokens: AmanDirectionTokens): LiquidGlassColors = LiquidGlassColors(
    isDark = tokens.isDark,
    glassFill = tokens.surface,
    glassFillStrong = tokens.surfaceStrong,
    glassHighlightTop = if (tokens.flat) Color.Transparent else Color(0x24FFFFFF),
    glassHighlightBottom = Color.Transparent,
    glassShadow = Color.Transparent,
    subtleText = tokens.inkMuted,
    safe = tokens.safe,
    suspicious = tokens.suspicious,
    danger = tokens.danger,
    listening = tokens.listening
)

@Composable
fun AmanTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    language: AppLanguage = AppLanguage.AR,
    direction: AppDesignDirection = AppDesignDirection.CLASSIC,
    content: @Composable () -> Unit
) {
    val tokens = amanTokensFor(direction)
    // A flat direction owns its palette: paper is light whatever the system says, signal and
    // gauge are dark. CLASSIC keeps following the theme mode switch as before.
    val classicIsDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (direction == AppDesignDirection.CLASSIC) {
        if (classicIsDark) AmanDarkScheme else AmanLightScheme
    } else {
        schemeFor(tokens)
    }
    val glass = if (direction == AppDesignDirection.CLASSIC) {
        if (classicIsDark) {
            LiquidGlassColors(
                isDark = true,
                glassFill = Color(0xCC161618),
                glassFillStrong = Color(0xEB1C1C1E),
                glassHighlightTop = Color(0x24FFFFFF),
                glassHighlightBottom = Color(0x08FFFFFF),
                glassShadow = Color(0x99000000),
                subtleText = InkDarkSecondary,
                safe = AmanSafeGreen,
                suspicious = AmanSuspiciousAmber,
                danger = AmanDangerRed,
                listening = Color(0xFFE5E5EA)
            )
        } else {
            LiquidGlassColors(
                isDark = false,
                glassFill = Color(0xD9FFFFFF),
                glassFillStrong = Color(0xF2FFFFFF),
                glassHighlightTop = Color(0xFFFFFFFF),
                glassHighlightBottom = Color(0x18000000),
                glassShadow = Color(0x14000000),
                subtleText = InkLightSecondary,
                safe = Color(0xFF248A3D),
                suspicious = Color(0xFFD97706),
                danger = AmanDangerRed,
                listening = Color(0xFF1C1C1E)
            )
        }
    } else {
        glassFor(tokens)
    }

    val layoutDirection = if (language == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalAppLanguage provides language,
        LocalLayoutDirection provides layoutDirection,
        LocalLiquidGlass provides glass,
        LocalAmanDirection provides tokens
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = amanTypography(language == AppLanguage.AR),
            content = content
        )
    }
}
