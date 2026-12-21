package com.jover.alarm.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val JoverColors = darkColorScheme(
    primary = Color(0xFFFF5338),
    onPrimary = Color.Black,
    background = Color.Black,
    onBackground = Color(0xFFF8F6F2),
    surface = Color(0xFF19191B),
    onSurface = Color(0xFFF8F6F2),
    onSurfaceVariant = Color(0xFFB7B7BB),
    outlineVariant = Color(0xFF454548),
)

@Composable
fun JoverTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = JoverColors, content = content)
}
