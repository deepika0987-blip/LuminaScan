package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Immutable
data class OcrSemanticColors(
    val verifiedText: Color,
    val verifiedContainer: Color,
    val lowConfidenceText: Color,
    val lowConfidenceContainer: Color,
    val errorText: Color,
    val errorContainer: Color,
    val unreadableText: Color,
    val unreadableContainer: Color,
    val voiceHighlight: Color
)

private val LightOcrColors = OcrSemanticColors(
    verifiedText = Color(0xFF065F46),
    verifiedContainer = VerifiedGreenBgLight,
    lowConfidenceText = Color(0xFF92400E),
    lowConfidenceContainer = LowConfidenceAmberBgLight,
    errorText = Color(0xFF991B1B),
    errorContainer = ErrorCrimsonBgLight,
    unreadableText = Color(0xFF334155),
    unreadableContainer = UnreadableSlateBgLight,
    voiceHighlight = VoiceActiveBlue
)

private val DarkOcrColors = OcrSemanticColors(
    verifiedText = Color(0xFF6EE7B7),
    verifiedContainer = VerifiedGreenBgDark,
    lowConfidenceText = Color(0xFFFCD34D),
    lowConfidenceContainer = LowConfidenceAmberBgDark,
    errorText = Color(0xFFFCA5A5),
    errorContainer = ErrorCrimsonBgDark,
    unreadableText = Color(0xFFCBD5E1),
    unreadableContainer = UnreadableSlateBgDark,
    voiceHighlight = CobaltBright
)

val LocalOcrColors = staticCompositionLocalOf { LightOcrColors }

private val DarkColorScheme = darkColorScheme(
    primary = CobaltBright,
    onPrimary = InkSlate950,
    primaryContainer = CobaltContainerDark,
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = TealBright,
    onSecondary = InkSlate950,
    secondaryContainer = TealContainerDark,
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = LowConfidenceAmber,
    background = InkSlate950,
    onBackground = Color(0xFFF1F5F9),
    surface = InkSlate900,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = InkSlate800,
    onSurfaceVariant = InkSlate300,
    outline = InkSlate700,
    error = ErrorCrimson
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1D4ED8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEFF6FF),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = TealAccent,
    onSecondary = Color.White,
    secondaryContainer = TealContainerLight,
    onSecondaryContainer = Color(0xFF042F2E),
    tertiary = LowConfidenceAmber,
    background = Color.White,
    onBackground = InkSlate900,
    surface = Color.White,
    onSurface = InkSlate900,
    surfaceVariant = Color(0xFFF5F7FA),
    onSurfaceVariant = InkSlate700,
    outline = Color(0xFFD5DCE4),
    error = ErrorCrimson
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

@Composable
fun LuminaScanTheme(
    darkTheme: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val ocrColors = if (darkTheme) DarkOcrColors else LightOcrColors

    CompositionLocalProvider(LocalOcrColors provides ocrColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content
        )
    }
}
