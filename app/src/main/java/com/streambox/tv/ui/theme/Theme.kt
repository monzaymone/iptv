package com.streambox.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

object SbColors {
    val Background = Color(0xFF0B0F17)
    val Surface = Color(0xFF141A26)
    val SurfaceHigh = Color(0xFF1E2636)
    val Accent = Color(0xFF3D7BFF)
    val AccentSoft = Color(0x333D7BFF)
    val Text = Color(0xFFE6EAF2)
    val TextDim = Color(0xFF9AA4B8)
    val Live = Color(0xFFFF4D5E)
    val Gold = Color(0xFFFFC542)
    val Success = Color(0xFF3DDC97)
}

private val colors = darkColorScheme(
    primary = SbColors.Accent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1F4FC4),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFF8AB4FF),
    onSecondary = Color(0xFF0B0F17),
    secondaryContainer = SbColors.SurfaceHigh,
    onSecondaryContainer = SbColors.Text,
    background = SbColors.Background,
    onBackground = SbColors.Text,
    surface = SbColors.Surface,
    onSurface = SbColors.Text,
    surfaceVariant = SbColors.SurfaceHigh,
    onSurfaceVariant = SbColors.TextDim,
    inverseSurface = Color(0xFFE6EAF2),
    inverseOnSurface = Color(0xFF0B0F17),
    error = Color(0xFFFF6B6B),
    onError = Color.White,
    border = Color(0xFF8AB4FF),
    borderVariant = Color(0xFF2A3346),
)

@Composable
fun StreamBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalContentColor provides SbColors.Text) {
            content()
        }
    }
}
