package com.streambox.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

object SbColors {
    val Background = Color(0xFF050814)
    val Surface = Color(0xFF0C1324)
    val SurfaceHigh = Color(0xFF152038)
    val BorderSubtle = Color(0xFF213152)

    // Aurora Borealis spectrum
    val AuroraMint = Color(0xFF00F5A0)
    val AuroraCyan = Color(0xFF00D9F5)
    val AuroraViolet = Color(0xFF8B5CF6)
    val AuroraMagenta = Color(0xFFF43F8E)

    val Accent = Color(0xFF00E5B0)
    val OnAccent = Color(0xFF031514)
    val AccentSoft = Color(0x2E00E5B0)
    val Text = Color(0xFFEAF2FA)
    val TextDim = Color(0xFF93A4BE)
    val Live = Color(0xFFF43F8E)
    val Gold = Color(0xFFFFCA4B)
    val Success = Color(0xFF00F5A0)
}

object SbBrushes {
    val AuroraRibbon = Brush.horizontalGradient(
        listOf(SbColors.AuroraMint, SbColors.AuroraCyan, SbColors.AuroraViolet),
    )
    val AuroraSpectrum = Brush.linearGradient(
        listOf(SbColors.AuroraMint, SbColors.AuroraCyan, SbColors.AuroraViolet, SbColors.AuroraMagenta),
    )
    val AuroraVertical = Brush.verticalGradient(
        listOf(SbColors.AuroraMint, SbColors.AuroraCyan, SbColors.AuroraViolet),
    )
    val AuroraGlassBorder = Brush.linearGradient(
        listOf(
            SbColors.AuroraMint.copy(alpha = 0.38f),
            SbColors.AuroraCyan.copy(alpha = 0.22f),
            SbColors.AuroraViolet.copy(alpha = 0.32f),
        ),
    )
    val LivePill = Brush.horizontalGradient(
        listOf(SbColors.AuroraMagenta, Color(0xFFFF6B6B)),
    )
}

private val colors = darkColorScheme(
    primary = SbColors.Accent,
    onPrimary = SbColors.OnAccent,
    primaryContainer = Color(0xFF0A3A38),
    onPrimaryContainer = Color(0xFFA6FBE6),
    secondary = SbColors.AuroraCyan,
    onSecondary = SbColors.OnAccent,
    secondaryContainer = SbColors.SurfaceHigh,
    onSecondaryContainer = SbColors.Text,
    tertiary = SbColors.AuroraViolet,
    onTertiary = Color.White,
    background = SbColors.Background,
    onBackground = SbColors.Text,
    surface = SbColors.Surface,
    onSurface = SbColors.Text,
    surfaceVariant = SbColors.SurfaceHigh,
    onSurfaceVariant = SbColors.TextDim,
    inverseSurface = SbColors.Text,
    inverseOnSurface = SbColors.Background,
    error = Color(0xFFFF6B81),
    onError = Color(0xFF1F0309),
    border = SbColors.AuroraCyan,
    borderVariant = SbColors.BorderSubtle,
)

@Composable
fun StreamBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalContentColor provides SbColors.Text) {
            content()
        }
    }
}
