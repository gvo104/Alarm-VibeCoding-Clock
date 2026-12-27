package com.jover.alarm.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object JoverLayout {
    val page = 12.dp
    val inset = 20.dp
    val gap = 14.dp
    val maxWidth = 540.dp
    val touch = 48.dp
}

private val JoverColors = darkColorScheme(
    primary = Color(0xFFFF5035),
    onPrimary = Color.Black,
    secondary = Color(0xFFF9F7F3),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF2A2A2C),
    onSecondaryContainer = Color(0xFFF9F7F3),
    background = Color.Black,
    onBackground = Color(0xFFF8F6F2),
    surface = Color(0xFF19191A),
    onSurface = Color(0xFFF8F6F2),
    onSurfaceVariant = Color(0xFFB7B7BB),
    outline = Color(0xFFA0A0A3),
    outlineVariant = Color(0xFF606063),
    surfaceVariant = Color(0xFF363638),
    surfaceContainer = Color(0xFF202021),
    surfaceContainerHigh = Color(0xFF29292B),
    surfaceTint = Color.Transparent,
)

private val JoverType = Typography(
    headlineLarge = TextStyle(
        fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp,
    ),
    headlineMedium = TextStyle(
        fontSize = 35.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp, fontFeatureSettings = "tnum",
    ),
    titleLarge = TextStyle(fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 18.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
)

private val JoverShapes = Shapes(large = RoundedCornerShape(18.dp))

@Composable
fun JoverTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = JoverColors, typography = JoverType, shapes = JoverShapes, content = content)
}
