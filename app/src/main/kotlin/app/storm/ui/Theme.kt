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

// Storm's look: Material 3 tonal colours built from the icon's indigo, with no gradients.
// secondary = amber (attention: high priority, waiting), tertiary = mint (done, synced).
// Same on every phone (no wallpaper colours), system font so it feels native on the Galaxy.

private val DarkColors = darkColorScheme(
    primary = Color(0xFFBAC3FF), onPrimary = Color(0xFF1E2A7A),
    primaryContainer = Color(0xFF38439A), onPrimaryContainer = Color(0xFFDEE0FF),
    secondary = Color(0xFFF2BE6B), onSecondary = Color(0xFF432C00),
    secondaryContainer = Color(0xFF5F4100), onSecondaryContainer = Color(0xFFFFDDB0),
    tertiary = Color(0xFF7BD8B1), onTertiary = Color(0xFF003828),
    tertiaryContainer = Color(0xFF00513B), onTertiaryContainer = Color(0xFF97F5CC),
    background = Color(0xFF121318), onBackground = Color(0xFFE4E1E9),
    surface = Color(0xFF121318), onSurface = Color(0xFFE4E1E9),
    surfaceVariant = Color(0xFF46464F), onSurfaceVariant = Color(0xFFC6C5D0),
    surfaceContainerLowest = Color(0xFF0D0E13), surfaceContainerLow = Color(0xFF1A1B21),
    surfaceContainer = Color(0xFF1F1F25), surfaceContainerHigh = Color(0xFF292A2F),
    surfaceContainerHighest = Color(0xFF34343A),
    outline = Color(0xFF90909A), outlineVariant = Color(0xFF46464F),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Color(0xFFE4E1E9), inverseOnSurface = Color(0xFF303036), inversePrimary = Color(0xFF515CB3),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF4C57AE), onPrimary = Color.White,
    primaryContainer = Color(0xFFDEE0FF), onPrimaryContainer = Color(0xFF00105C),
    secondary = Color(0xFF7E5700), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDDB0), onSecondaryContainer = Color(0xFF281800),
    tertiary = Color(0xFF006C4F), onTertiary = Color.White,
    tertiaryContainer = Color(0xFF97F5CC), onTertiaryContainer = Color(0xFF002116),
    background = Color(0xFFFBF8FF), onBackground = Color(0xFF1B1B21),
    surface = Color(0xFFFBF8FF), onSurface = Color(0xFF1B1B21),
    surfaceVariant = Color(0xFFE3E1EC), onSurfaceVariant = Color(0xFF46464F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF5F2FA),
    surfaceContainer = Color(0xFFEFEDF4), surfaceContainerHigh = Color(0xFFE9E7EF),
    surfaceContainerHighest = Color(0xFFE4E1E9),
    outline = Color(0xFF767680), outlineVariant = Color(0xFFC6C5D0),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    inverseSurface = Color(0xFF303036), inverseOnSurface = Color(0xFFF2EFF7), inversePrimary = Color(0xFFBAC3FF),
)

// Material 3 type scale in the system font, with slightly heavier headings.
private val base = Typography()
private val StormTypography = base.copy(
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Medium),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Medium),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Medium),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Medium),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Medium),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.Medium),
    bodyLarge = base.bodyLarge.copy(letterSpacing = 0.15.sp),
)

private val StormShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun StormTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark) DarkColors else LightColors
    MaterialTheme(colorScheme = scheme, typography = StormTypography, shapes = StormShapes) {
        // Text without an explicit colour follows the theme (Material's default content colour is black).
        CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
    }
}

/** Parses Hub's "#3b82f6" project colours. */
fun parseHex(hex: String?): Color? = runCatching {
    val h = hex!!.removePrefix("#")
    Color(("FF" + h.padStart(6, '0')).toLong(16))
}.getOrNull()
