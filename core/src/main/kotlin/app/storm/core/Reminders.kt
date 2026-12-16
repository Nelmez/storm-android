package app.storm.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * How this device reminds you. Kept per device (phone and Mac each have their own), not synced.
 * Same defaults and rules as the Mac app (Storm/Calendar/Reminders.swift).
 */
data class ReminderPrefs(
    /** Minutes before a timed event, for events that have no reminder of their own. null = only events with their own reminder. */
    val eventMinutes: Int? = 10,
    /** Time of day for "due today" task reminders and all-day events. null = off. */
    val dailyAt: LocalTime? = LocalTime.of(8, 0),
    /** Master switch for this device. */
    val enabled: Boolean = true,
)

data class PlannedReminder(
    /** Stable id: the same reminder gets the same key on every reschedule. */
    val key: String,
    val at: Instant,
    val kind: Kind,
    /** Task id or event id. */
    val targetId: String,
    val title: String,
    val text: String,
) {
    enum class Kind { EVENT, TASK }
}

/**
 * Works out which notifications this device should show over the next few days, from its own copy of the data.
 * Nothing here talks to the server, so reminders still fire when the Mac is closed or offline.
 *
 * Rules:
 * - Timed events: each of the event's own reminders (minutes before start); if it has none, [ReminderPrefs.eventMinutes].
 * - All-day events: on the day, at [ReminderPrefs.dailyAt].
 * - Open tasks with a due date: on the due day, at [ReminderPrefs.dailyAt].
 * - Open tasks with a due time: each of the task's own reminders (minutes before, none = at the due time), instead of
 *   the daily one, so a timed task alerts once at its time rather than also at 08:00.
 * - Nothing in the past is scheduled (no burst of stale alerts after the phone was off).
 */
object ReminderPlanner {
    const val HORIZON_DAYS = 7L
    /** Android allows 500 alarms per app; stay well below. */
    const val MAX = 150

    private val time = DateTimeFormatter.ofPattern("HH:mm")

    fun plan(
        tasks: List<Task>,
        events: List<CalendarEvent>,
        prefs: ReminderPrefs,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
        horizonDays: Long = HORIZON_DAYS,
    ): List<PlannedReminder> {
        if (!prefs.enabled) return emptyList()
        val horizon = now.plus(Duration.ofDays(horizonDays))
        val out = mutableListOf<PlannedReminder>()
        fun add(r: PlannedReminder) { if (r.at.isAfter(now) && !r.at.isAfter(horizon)) out += r }

        // A reminder can be up to a day (or more) before its event, so look a bit past the horizon.
        val maxLead = events.flatMap { it.reminders }.maxOrNull()?.toLong()?.coerceAtLeast(0) ?: 0L
        val occurrences = Recurrence.expand(events, now.minus(Duration.ofDays(1)), horizon.plus(Duration.ofMinutes(maxLead + 1440)), zone)
        for (occ in occurrences) {
            val e = occ.event
            val title = e.title.ifBlank { "Event" }
            if (e.allDay) {
                val at = prefs.dailyAt ?: if (e.reminders.isNotEmpty()) LocalTime.of(8, 0) else continue
                val day = LocalDate.ofInstant(occ.start, zone)
                add(PlannedReminder("e:${occ.key}:day", day.atTime(at).atZone(zone).toInstant(), PlannedReminder.Kind.EVENT, e.id, title, "All day today"))
                continue
            }
            val leads = e.reminders.filter { it >= 0 }.toSet().ifEmpty { setOfNotNull(prefs.eventMinutes) }
            for (m in leads) {
                val startText = time.format(occ.start.atZone(zone))
                val text = when (m) {
                    0 -> "Starting now · $startText"
                    else -> "In ${describe(m)} · $startText"
                }
                add(PlannedReminder("e:${occ.key}:$m", occ.start.minus(Duration.ofMinutes(m.toLong())), PlannedReminder.Kind.EVENT, e.id, title, text))
            }
        }

        val at = prefs.dailyAt
        for (t in tasks) {
            if (t.completed) continue
            val dueAt = t.dueAt(zone) ?: continue
            val title = t.title.ifBlank { "Task" }
            val clock = time.format(dueAt.atZone(zone))
            for (m in t.reminders.filter { it >= 0 }.toSet().ifEmpty { setOf(0) }) {
                val text = if (m == 0) "Due now · $clock" else "Due in ${describe(m)} · $clock"
                add(PlannedReminder("t:${t.id}:${dueAt.toEpochMilli()}:$m", dueAt.minus(Duration.ofMinutes(m.toLong())), PlannedReminder.Kind.TASK, t.id,
                    title, if (t.priority == Priority.high) "$text · high priority" else text))
            }
        }
        if (at != null) {
            for (t in tasks) {
                if (t.completed || t.dueTime != null) continue
                val due = t.due ?: continue
                val day = LocalDate.ofInstant(due, zone)
                add(PlannedReminder("t:${t.id}:$day", day.atTime(at).atZone(zone).toInstant(), PlannedReminder.Kind.TASK, t.id,
                    t.title.ifBlank { "Task" }, if (t.priority == Priority.high) "Due today · high priority" else "Due today"))
            }
        }
        return out.sortedBy { it.at }.distinctBy { it.key }.take(MAX)
    }

    fun describe(minutes: Int): String = when {
        minutes % 1440 == 0 -> if (minutes == 1440) "1 day" else "${minutes / 1440} days"
        minutes % 60 == 0 -> if (minutes == 60) "1 hour" else "${minutes / 60} hours"
        else -> "$minutes min"
    }
}
