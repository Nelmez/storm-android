package app.storm.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import app.storm.core.Priority
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

val shortDayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())
val longDayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())

fun dueLabel(day: LocalDate, today: LocalDate): String = when {
    day == today -> "Today"
    day == today.plusDays(1) -> "Tomorrow"
    day == today.minusDays(1) -> "Yesterday"
    day.isAfter(today) && day.isBefore(today.plusDays(7)) -> day.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()))
    else -> day.format(shortDayFormat)
}

fun humanSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024)
    else -> "%.2f GB".format(bytes / 1024.0 / 1024 / 1024)
}

fun greeting(hour: Int): String = when (hour) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    in 18..22 -> "Good evening"
    else -> "Late night"
}

fun priorityColor(p: Priority, colors: ColorScheme): Color = when (p) {
    Priority.high -> colors.secondary
    Priority.medium -> colors.primary
    Priority.low -> colors.outline
}

/** File groups for colours, labels and the storage bar. */
enum class FileKind(val title: String, val color: Color) {
    Image("Images", Color(0xFFF472B6)),
    Video("Video", Color(0xFFFF7A59)),
    Audio("Audio", Color(0xFF22D3EE)),
    Document("Documents", Color(0xFF60A5FA)),
    Other("Other", Color(0xFFA78BFA));

    companion object {
        fun of(name: String): FileKind = when (extOf(name)) {
            "jpg", "jpeg", "png", "gif", "webp", "heic", "bmp", "svg" -> Image
            "mp4", "mov", "mkv", "webm", "avi" -> Video
            "mp3", "m4a", "wav", "flac", "ogg", "aac" -> Audio
            "pdf", "doc", "docx", "txt", "md", "rtf", "odt", "pages", "xls", "xlsx", "csv", "numbers", "ppt", "pptx", "key" -> Document
            else -> Other
        }
    }
}

fun extOf(name: String) = name.substringAfterLast('.', "").lowercase()

/** Short label shown on a file's tile, coloured by type. */
fun fileBadge(name: String): Pair<String, Color> {
    val ext = extOf(name)
    val color = when (ext) {
        "pdf" -> Color(0xFFFF6B6B)
        "xls", "xlsx", "csv", "numbers" -> Color(0xFF34D399)
        "ppt", "pptx", "key" -> Color(0xFFFFB547)
        "zip", "rar", "7z", "tar", "gz" -> Color(0xFFA78BFA)
        else -> FileKind.of(name).color
    }
    val label = ext.uppercase().take(4).ifEmpty { "FILE" }
    return label to color
}

val folderColors = listOf(
    Color(0xFF8B97FF), Color(0xFFFFB547), Color(0xFF5EE0B0), Color(0xFFF472B6), Color(0xFF60A5FA), Color(0xFFA78BFA),
)

fun folderColor(path: String): Color = folderColors[Math.floorMod(path.lowercase().hashCode(), folderColors.size)]
