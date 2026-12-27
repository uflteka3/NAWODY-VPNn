package com.nawody.vpn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val NawodyTeal = Color(0xFF0F7C8C)
val NawodyGreen = Color(0xFF1E8E5A)
val NawodyInk = Color(0xFF17242B)
val NawodyMuted = Color(0xFF5F6E76)

private val NawodyColors = lightColorScheme(
    primary = NawodyTeal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5EEF1),
    onPrimaryContainer = Color(0xFF06363D),
    secondaryContainer = Color(0xFFD5EEF1),
    onSecondaryContainer = Color(0xFF06363D),
    background = Color(0xFFF4F6F7),
    onBackground = NawodyInk,
    surface = Color.White,
    onSurface = NawodyInk,
    onSurfaceVariant = NawodyMuted,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White
)

@Composable
fun NawodyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NawodyColors, content = content)
}
