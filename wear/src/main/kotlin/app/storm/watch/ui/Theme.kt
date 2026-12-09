package app.storm.watch.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import app.storm.watch.R

/** Same tokens as the phone app (Theme.kt there): deep indigo surfaces, indigo-violet brand gradient, amber, mint. */
object Storm {
    val bg = Color(0xFF000000) // true black: OLED watch, saves battery
    val card = Color(0xFF161826)
    val cardBorder = Color(0xFF242739)
    val text = Color(0xFFECEDF7)
    val muted = Color(0xFF9A9DB8)
    val faint = Color(0xFF5A5D78)
    val primary = Color(0xFF8B97FF)
    val amber = Color(0xFFFFB547)
    val mint = Color(0xFF5EE0B0)
    val error = Color(0xFFFF6B6B)
    val brandStart = Color(0xFF6D7BFF)
    val brandEnd = Color(0xFF8B5CF6)
    val brand = Brush.linearGradient(listOf(brandStart, brandEnd))
}

val Jakarta = FontFamily(
    Font(R.font.jakarta_regular, FontWeight.Normal),
    Font(R.font.jakarta_medium, FontWeight.Medium),
    Font(R.font.jakarta_semibold, FontWeight.SemiBold),
    Font(R.font.jakarta_bold, FontWeight.Bold),
    Font(R.font.jakarta_extrabold, FontWeight.ExtraBold),
)

object Type {
    private fun s(size: Int, line: Int, w: FontWeight, track: Double = 0.0, color: Color = Storm.text) =
        TextStyle(fontFamily = Jakarta, fontWeight = w, fontSize = size.sp, lineHeight = line.sp, letterSpacing = track.em, color = color)

    val display = s(24, 28, FontWeight.ExtraBold, -0.02)
    val title = s(16, 20, FontWeight.Bold, -0.01)
    val body = s(14, 18, FontWeight.SemiBold)
    val caption = s(12, 15, FontWeight.Medium, color = Storm.muted)
    val label = s(11, 14, FontWeight.ExtraBold, 0.08, Storm.primary)
    val button = s(14, 18, FontWeight.Bold, color = Color.White)
}

@Composable
fun StormWatchTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ColorScheme(
            primary = Storm.primary,
            onPrimary = Color(0xFF0B0D3A),
            background = Storm.bg,
            onBackground = Storm.text,
            onSurface = Storm.text,
            onSurfaceVariant = Storm.muted,
            surfaceContainer = Storm.card,
            error = Storm.error,
        ),
        content = content,
    )
}

fun parseHex(hex: String?): Color? = runCatching {
    Color(("FF" + hex!!.removePrefix("#").padStart(6, '0')).toLong(16))
}.getOrNull()
