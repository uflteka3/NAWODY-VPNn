package com.nawody.vpn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val NawodyColors = darkColorScheme(
    primary = Color(0xFF91A7FF),
    secondary = Color(0xFF80CBC4),
    background = Color(0xFF090D16),
    surface = Color(0xFF151D2B),
    surfaceVariant = Color(0xFF202B3D)
)

@Composable
fun NawodyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NawodyColors, content = content)
}
