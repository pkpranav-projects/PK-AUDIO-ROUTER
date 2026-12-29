package com.pkpranav.pkaudiorouter.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object PkColors {
    val Bg = Color(0xFF0F1B33)
    val Sidebar = Color(0xFF0B1528)
    val Panel = Color(0xFF1B2B4A)
    val Panel2 = Color(0xFF22345A)
    val Rule = Color(0xFF2A3B5C)
    val Ink = Color(0xFFEEF2F7)
    val Silver = Color(0xFFC9D2DE)
    val Muted = Color(0xFF8D9AB0)
    val On = Color(0xFF3DDC97)
    val Error = Color(0xFFFF6B6B)
    val Teal = Color(0xFF22C3D6)
    val Blue = Color(0xFF3D7BFF)
}

private val PkDarkColors = darkColorScheme(
    primary = PkColors.On,
    onPrimary = PkColors.Sidebar,
    secondary = PkColors.Teal,
    onSecondary = PkColors.Sidebar,
    background = PkColors.Bg,
    onBackground = PkColors.Ink,
    surface = PkColors.Panel,
    onSurface = PkColors.Ink,
    surfaceVariant = PkColors.Panel2,
    onSurfaceVariant = PkColors.Silver,
    outline = PkColors.Rule,
    error = PkColors.Error,
    onError = PkColors.Sidebar,
)

@Composable
fun PkAudioRouterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PkDarkColors,
        content = content,
    )
}
