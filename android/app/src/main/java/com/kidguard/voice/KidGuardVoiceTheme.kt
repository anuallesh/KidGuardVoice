package com.kidguard.voice

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object KidGuardColors {
    val Navy = Color(0xFF1B2A4A)
    val NavyDeep = Color(0xFF121D34)
    val Teal = Color(0xFF0E7C7B)
    val TealSoft = Color(0xFFE6F4F4)
    val Coral = Color(0xFFF4845F)
    val CoralSoft = Color(0xFFFEF0EB)
    val OffWhite = Color(0xFFF5F7FA)
    val SurfaceWhite = Color(0xFFFFFFFF)
    val TextMuted = Color(0xFF4A5A75)
    val BorderSubtle = Color(0xFFDCE3ED)
    val Danger = Color(0xFFC53030)
}

private val KidGuardColorScheme = lightColorScheme(
    primary = KidGuardColors.Teal,
    onPrimary = Color.White,
    secondary = KidGuardColors.Coral,
    onSecondary = Color.White,
    tertiary = KidGuardColors.Navy,
    background = KidGuardColors.OffWhite,
    onBackground = KidGuardColors.Navy,
    surface = KidGuardColors.SurfaceWhite,
    onSurface = KidGuardColors.Navy,
    outline = KidGuardColors.BorderSubtle,
    error = KidGuardColors.Danger
)

private val KidGuardTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
)

@Composable
fun KidGuardVoiceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KidGuardColorScheme,
        typography = KidGuardTypography,
        content = content
    )
}
