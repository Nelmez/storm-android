package app.storm.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.platform.LocalContext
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

// Storm's look: Material 3, no gradients, system font. Colours come from ThemeColors.kt (accent themes)
// or the wallpaper (Android 12+); secondary is always amber (attention) and tertiary mint (done).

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
fun StormTheme(
    dark: Boolean = isSystemInDarkTheme(),
    accent: AccentTheme = AccentTheme.Indigo,
    wallpaper: Boolean = false,
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    var scheme = when {
        wallpaper && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context).darkSemantic() else dynamicLightColorScheme(context).lightSemantic()
        else -> accentScheme(accent, dark)
    }
    if (dark && pureBlack) scheme = scheme.copy(
        background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black, surfaceDim = Color.Black,
    )
    MaterialTheme(colorScheme = scheme, typography = StormTypography, shapes = StormShapes) {
        // Text without an explicit colour follows the theme (Material's default content colour is black).
        CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
    }
}

/** Theme from the user's choice in Settings. */
@Composable
fun StormTheme(prefs: app.storm.data.ThemePrefs, content: @Composable () -> Unit) {
    val dark = when (prefs.mode) {
        app.storm.data.ThemeMode.Light -> false
        app.storm.data.ThemeMode.Dark -> true
        app.storm.data.ThemeMode.System -> isSystemInDarkTheme()
    }
    val accent = AccentTheme.entries.firstOrNull { it.name == prefs.accent } ?: AccentTheme.Indigo
    StormTheme(dark, accent, prefs.wallpaper, prefs.pureBlack, content)
}

val wallpaperColorsSupported: Boolean get() = Build.VERSION.SDK_INT >= 31

/** Parses Hub's "#3b82f6" project colours. */
fun parseHex(hex: String?): Color? = runCatching {
    val h = hex!!.removePrefix("#")
    Color(("FF" + h.padStart(6, '0')).toLong(16))
}.getOrNull()
