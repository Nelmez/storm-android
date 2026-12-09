package app.storm.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.storm.R

// Storm's look: near-black indigo surfaces, one bright indigo-violet accent taken from the app icon,
// amber (the icon's bolt) for "attention", mint for "done". Same on every phone (no wallpaper colours).

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8B97FF), onPrimary = Color(0xFF0B0D3A),
    primaryContainer = Color(0xFF262B66), onPrimaryContainer = Color(0xFFDCE0FF),
    secondary = Color(0xFFFFB547), onSecondary = Color(0xFF3A2400),
    secondaryContainer = Color(0xFF3D2C0C), onSecondaryContainer = Color(0xFFFFDDA6),
    tertiary = Color(0xFF5EE0B0), onTertiary = Color(0xFF00382A),
    tertiaryContainer = Color(0xFF0F3A2E), onTertiaryContainer = Color(0xFFB4F5DC),
    background = Color(0xFF0B0C14), onBackground = Color(0xFFECEDF7),
    surface = Color(0xFF0B0C14), onSurface = Color(0xFFECEDF7),
    surfaceVariant = Color(0xFF1C1F30), onSurfaceVariant = Color(0xFF9A9DB8),
    surfaceContainerLowest = Color(0xFF08090F), surfaceContainerLow = Color(0xFF12131D),
    surfaceContainer = Color(0xFF161826), surfaceContainerHigh = Color(0xFF1C1F30),
    surfaceContainerHighest = Color(0xFF24273B),
    outline = Color(0xFF5A5D78), outlineVariant = Color(0xFF242739),
    error = Color(0xFFFF6B6B), onError = Color(0xFF3D0707),
    errorContainer = Color(0xFF3A1214), onErrorContainer = Color(0xFFFFC9C9),
    inverseSurface = Color(0xFFECEDF7), inverseOnSurface = Color(0xFF161826),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF4F5BEF), onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E6FF), onPrimaryContainer = Color(0xFF11166B),
    secondary = Color(0xFFD98300), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFEDCC), onSecondaryContainer = Color(0xFF3A2400),
    tertiary = Color(0xFF12A57A), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD3F6E9), onTertiaryContainer = Color(0xFF00382A),
    background = Color(0xFFF5F5FA), onBackground = Color(0xFF14151F),
    surface = Color(0xFFF5F5FA), onSurface = Color(0xFF14151F),
    surfaceVariant = Color(0xFFEDEDF6), onSurfaceVariant = Color(0xFF666983),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFF0F0F8),
    surfaceContainerHighest = Color(0xFFE8E8F3),
    outline = Color(0xFFA9ABC2), outlineVariant = Color(0xFFE6E6F0),
    error = Color(0xFFE5484D), onError = Color.White,
    errorContainer = Color(0xFFFFE3E3), onErrorContainer = Color(0xFF5C0B0E),
)

/** Extra colours Material doesn't have a slot for. */
@Immutable
data class StormExtras(
    val brand: Brush,
    val brandStart: Color,
    val brandEnd: Color,
    val heroText: Color,
    val dark: Boolean,
)

private val brandStart = Color(0xFF6D7BFF)
private val brandEnd = Color(0xFF8B5CF6)
private fun extras(dark: Boolean) = StormExtras(
    brand = Brush.linearGradient(listOf(brandStart, brandEnd)),
    brandStart = brandStart, brandEnd = brandEnd, heroText = Color.White, dark = dark,
)

val LocalStorm = staticCompositionLocalOf { extras(true) }

val Jakarta = FontFamily(
    Font(R.font.jakarta_regular, FontWeight.Normal),
    Font(R.font.jakarta_medium, FontWeight.Medium),
    Font(R.font.jakarta_semibold, FontWeight.SemiBold),
    Font(R.font.jakarta_bold, FontWeight.Bold),
    Font(R.font.jakarta_extrabold, FontWeight.ExtraBold),
)

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
    fontFamily = Jakarta, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.em,
)

private val StormTypography = Typography(
    displayLarge = style(48, 54, FontWeight.ExtraBold, -0.03),
    displayMedium = style(40, 46, FontWeight.ExtraBold, -0.03),
    displaySmall = style(34, 40, FontWeight.ExtraBold, -0.025),
    headlineLarge = style(30, 36, FontWeight.ExtraBold, -0.025),
    headlineMedium = style(26, 32, FontWeight.ExtraBold, -0.02),
    headlineSmall = style(22, 28, FontWeight.Bold, -0.015),
    titleLarge = style(19, 25, FontWeight.Bold, -0.01),
    titleMedium = style(16, 22, FontWeight.SemiBold, -0.005),
    titleSmall = style(14, 20, FontWeight.SemiBold),
    bodyLarge = style(16, 23, FontWeight.Medium),
    bodyMedium = style(14, 20, FontWeight.Medium),
    bodySmall = style(12, 17, FontWeight.Medium),
    labelLarge = style(14, 20, FontWeight.SemiBold),
    labelMedium = style(12, 16, FontWeight.SemiBold, 0.01),
    labelSmall = style(11, 14, FontWeight.Bold, 0.06),
)

private val StormShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun StormTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark) DarkColors else LightColors
    CompositionLocalProvider(LocalStorm provides extras(dark)) {
        MaterialTheme(colorScheme = scheme, typography = StormTypography, shapes = StormShapes) {
            // Text without an explicit colour follows the theme (Material's default content colour is black).
            CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}

/** Parses Hub's "#3b82f6" project colours. */
fun parseHex(hex: String?): Color? = runCatching {
    val h = hex!!.removePrefix("#")
    Color(("FF" + h.padStart(6, '0')).toLong(16))
}.getOrNull()
