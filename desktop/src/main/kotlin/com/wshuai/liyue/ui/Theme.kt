package com.wshuai.liyue.ui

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

// The Android app's dark palette, with type and corners sized for a desktop window.

val Muted = Color(0xFFA9ADB9)
val Bar = Color(0xFF15171C)
val Raised = Color(0xFF1F2128)
val Danger = Color(0xFFFF6B6B)

private val Colors = darkColorScheme(
    primary = Color(0xFFCFBCFF), onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B), onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFFCFBCFF), onSecondary = Color(0xFF381E72),
    secondaryContainer = Color(0xFF3A3549), onSecondaryContainer = Color(0xFFF0F2F7),
    background = Color(0xFF0D0E12), onBackground = Color(0xFFF0F2F7),
    surface = Color(0xFF0D0E12), onSurface = Color(0xFFF0F2F7),
    surfaceVariant = Raised, onSurfaceVariant = Muted,
    surfaceContainerLowest = Color(0xFF0D0E12), surfaceContainerLow = Bar, surfaceContainer = Color(0xFF191B21),
    surfaceContainerHigh = Raised, surfaceContainerHighest = Color(0xFF282A33),
    outline = Color(0xFF868A97), outlineVariant = Color(0xFF2C2E38), error = Danger,
)

private val Type = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 14.5.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = Colors, typography = Type,
    shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(20.dp),
    ), content = content,
)
