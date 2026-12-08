package app.storm.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight

// Colours come from the app icon: indigo tile (#5B6CFF to #2A1B8F) and amber bolt (#FFB020).
// Phone-wallpaper colours are deliberately not used, so Storm looks the same on every phone.
private val DarkColors = darkColorScheme(
    primary = Color(0xFF9AA5FF), onPrimary = Color(0xFF14186B),
    primaryContainer = Color(0xFF353FBF), onPrimaryContainer = Color(0xFFE0E3FF),
    secondary = Color(0xFFFFC857), onSecondary = Color(0xFF3A2A00),
    secondaryContainer = Color(0xFF5A4300), onSecondaryContainer = Color(0xFFFFE2A0),
    tertiary = Color(0xFF7FDBB6), onTertiary = Color(0xFF00382A),
    background = Color(0xFF0E0F1A), onBackground = Color(0xFFE6E7F2),
    surface = Color(0xFF0E0F1A), onSurface = Color(0xFFE6E7F2),
    surfaceVariant = Color(0xFF2A2C42), onSurfaceVariant = Color(0xFFB6B8CF),
    surfaceContainerLowest = Color(0xFF0A0B14), surfaceContainerLow = Color(0xFF131422),
    surfaceContainer = Color(0xFF181A2A), surfaceContainerHigh = Color(0xFF1F2133),
    surfaceContainerHighest = Color(0xFF272A3F),
    outline = Color(0xFF6E7090), outlineVariant = Color(0xFF34364F),
    error = Color(0xFFFF8A80), onError = Color(0xFF4A0A05),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF4450E0), onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E3FF), onPrimaryContainer = Color(0xFF0D1160),
    secondary = Color(0xFFA86B00), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE9B8), onSecondaryContainer = Color(0xFF3A2500),
    tertiary = Color(0xFF00796B), onTertiary = Color.White,
    background = Color(0xFFF8F8FF), onBackground = Color(0xFF1A1B2E),
    surface = Color(0xFFF8F8FF), onSurface = Color(0xFF1A1B2E),
    surfaceVariant = Color(0xFFE3E4F4), onSurfaceVariant = Color(0xFF45475F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF3F3FC),
    surfaceContainer = Color(0xFFEDEDF9), surfaceContainerHigh = Color(0xFFE7E8F6),
    surfaceContainerHighest = Color(0xFFE1E2F2),
    outline = Color(0xFF767891), outlineVariant = Color(0xFFC8CAE0),
    error = Color(0xFFB3261E),
)

private val base = Typography()
private val StormTypography = base.copy(
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

@Composable
fun StormTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = StormTypography,
        content = content,
    )
}

/** Parses Hub's "#3b82f6" project colours. */
fun parseHex(hex: String?): Color? = runCatching {
    val h = hex!!.removePrefix("#")
    Color(("FF" + h.padStart(6, '0')).toLong(16))
}.getOrNull()
