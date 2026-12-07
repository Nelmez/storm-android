package app.storm.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val StormBlue = Color(0xFF3B82F6)

@Composable
fun StormTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = StormBlue)
        else -> lightColorScheme(primary = StormBlue)
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/** Parses Hub's "#3b82f6" project colours. */
fun parseHex(hex: String?): Color? = runCatching {
    val h = hex!!.removePrefix("#")
    Color(("FF" + h.padStart(6, '0')).toLong(16))
}.getOrNull()
