package app.storm.watch.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val hm = DateTimeFormatter.ofPattern("HH:mm")
private val dayHeader = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
private val shortDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

fun time(ms: Long, zone: ZoneId): String = hm.format(Instant.ofEpochMilli(ms).atZone(zone))
fun range(start: Long, end: Long, zone: ZoneId) = if (end > start) "${time(start, zone)} – ${time(end, zone)}" else time(start, zone)
fun dayTitle(day: LocalDate): String = dayHeader.format(day).uppercase(Locale.UK)

/** "Overdue", "Today", "Tomorrow", "Fri 12 Dec", or null for no date. */
fun dueLabel(due: Long?, today: LocalDate, zone: ZoneId): String? {
    if (due == null) return null
    val d = Instant.ofEpochMilli(due).atZone(zone).toLocalDate()
    return when {
        d.isBefore(today) -> "Overdue"
        d == today -> "Today"
        d == today.plusDays(1) -> "Tomorrow"
        else -> shortDay.format(d)
    }
}

/** "Now", "In 25 min", "In 2 h", or the start time. */
fun startsIn(start: Long, end: Long, now: Instant, zone: ZoneId): String {
    val n = now.toEpochMilli()
    if (start <= n && end > n) return "NOW · ENDS ${time(end, zone)}"
    val mins = ChronoUnit.MINUTES.between(now, Instant.ofEpochMilli(start))
    return when {
        mins < 1 -> "STARTING"
        mins < 60 -> "IN $mins MIN"
        mins < 180 -> "IN ${mins / 60} H ${mins % 60} MIN"
        else -> "NEXT · ${time(start, zone)}"
    }
}

fun ago(ms: Long, now: Instant): String {
    val mins = ChronoUnit.MINUTES.between(Instant.ofEpochMilli(ms), now)
    return when {
        mins < 1 -> "Synced just now"
        mins < 60 -> "Synced $mins min ago"
        mins < 60 * 24 -> "Synced ${mins / 60} h ago"
        else -> "Synced ${mins / (60 * 24)} d ago"
    }
}
