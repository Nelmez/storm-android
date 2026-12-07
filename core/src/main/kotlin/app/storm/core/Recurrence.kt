package app.storm.core

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class Occurrence(val event: CalendarEvent, val start: Instant, val end: Instant) {
    val key: String get() = "${event.id}_${start.epochSecond}"
}

/**
 * Same rules as the Mac app (Storm/Calendar/Recurrence.swift, SYNC-SPEC.md "Events and recurrence"):
 * occurrence n = first start + n × interval × unit, added from the first start each time in the
 * device's zone, so 31 Jan monthly → 28 Feb → 31 Mar and 09:00 stays 09:00 across DST.
 */
object Recurrence {
    private val dayKeyFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun expand(
        events: List<CalendarEvent>,
        rangeStart: Instant,
        rangeEnd: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Occurrence> {
        val out = mutableListOf<Occurrence>()
        for (event in events) {
            val duration = maxOf(0L, event.end.toEpochMilli() - event.start.toEpochMilli())
            val rule = event.recurrence ?: RecurrenceRule()
            val interval = maxOf(1, rule.interval)

            val unit = when (rule.frequency) {
                Frequency.none -> {
                    if (!event.start.isAfter(rangeEnd) && !event.end.isBefore(rangeStart)) {
                        out += Occurrence(event, event.start, event.end)
                    }
                    continue
                }
                Frequency.daily -> ChronoUnit.DAYS
                Frequency.weekly -> ChronoUnit.WEEKS
                Frequency.monthly -> ChronoUnit.MONTHS
            }

            val base = event.start.atZone(zone)
            // Jump close to the window instead of walking from the first occurrence.
            var step = 0L
            if (event.start.isBefore(rangeStart)) {
                val n = unit.between(base, rangeStart.atZone(zone))
                step = maxOf(0L, n / interval - 1)
            }

            var count = 0
            while (count < 1000) {
                val s = base.plus(step * interval, unit).toInstant()
                if (rule.endDate != null && s.isAfter(rule.endDate)) break
                if (s.isAfter(rangeEnd)) break
                val e = s.plusMillis(duration)
                if (!e.isBefore(rangeStart) && dayKey(s, zone) !in event.exceptions) {
                    out += Occurrence(event, s, e)
                    count++
                }
                step++
            }
        }
        return out.sortedBy { it.start }
    }

    /** "yyyy-MM-dd" of an instant in [zone]; the key used by `exceptions`. */
    fun dayKey(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        dayKeyFormat.format(ZonedDateTime.ofInstant(instant, zone))
}
