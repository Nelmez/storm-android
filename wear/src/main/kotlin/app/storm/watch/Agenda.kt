package app.storm.watch

import app.storm.core.WatchEvent
import app.storm.core.WatchTask
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What every watch surface (app, tile, complication) shows, worked out from the snapshot plus local ticks. */
data class Agenda(
    val today: LocalDate,
    /** Today's timed events, including ones already over (the UI dims them). */
    val events: List<WatchEvent>,
    val allDay: List<WatchEvent>,
    val tomorrow: List<WatchEvent>,
    /** Open tasks due today or earlier. */
    val dueToday: List<WatchTask>,
    /** Other open tasks (later or no date). */
    val later: List<WatchTask>,
    /** Ticked on the watch in the last hours; can be unticked. */
    val done: List<WatchTask>,
    /** The event happening now, or the next one today. */
    val next: WatchEvent?,
    /** Today's tasks finished on the watch, for the ring complication. */
    val doneToday: Int,
)

fun WatchState.agenda(now: Instant, zone: ZoneId): Agenda {
    val snap = snapshot
    val today = LocalDate.ofInstant(now, zone)
    val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val tomorrowEnd = today.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()
    val nowMs = now.toEpochMilli()

    val events = snap?.events.orEmpty()
    val todays = events.filter { it.start < dayEnd && it.end > dayStart }
    val timed = todays.filterNot { it.allDay }
    val allDay = todays.filter { it.allDay }
    val tomorrow = events.filter { it.start in dayEnd until tomorrowEnd }

    val doneIds = ticks.values.filter { it.completed }.map { it.task.id }.toSet()
    val snapIds = snap?.tasks.orEmpty().map { it.id }.toSet()
    val reopened = ticks.values.filter { !it.completed && it.task.id !in snapIds }.map { it.task }
    val open = (snap?.tasks.orEmpty().filterNot { it.id in doneIds } + reopened)
        .sortedWith(compareBy<WatchTask>({ it.due == null }, { it.due }, { rank(it.priority) }, { it.title.lowercase() }))
    val (due, later) = open.partition { it.due != null && it.due!! < dayEnd }
    val done = ticks.values.filter { it.completed }.sortedByDescending { it.at }.map { it.task }
    val doneToday = ticks.values.count { it.completed && it.at >= dayStart && (it.task.due ?: Long.MAX_VALUE) < dayEnd }

    return Agenda(
        today = today, events = timed, allDay = allDay, tomorrow = tomorrow,
        dueToday = due, later = later, done = done,
        next = timed.firstOrNull { it.end > nowMs },
        doneToday = doneToday,
    )
}

private fun rank(p: String) = when (p) { "high" -> 0; "low" -> 2; else -> 1 }
