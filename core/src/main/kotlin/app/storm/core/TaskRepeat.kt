package app.storm.core

import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Repeating tasks (SYNC-SPEC.md "Repeating tasks"; same rules as the Mac app's TaskRepeat.swift).
 *
 * A repeating task is one ordinary task with a `recurrence` rule. Ticking it off keeps the done one as
 * history (its rule is cleared, so un-ticking and re-ticking can't spawn twice) and creates the next task
 * with the rule, the same title, notes, priority, project, subject and steps (all unticked).
 * The next due day steps from the old due day by the interval, skipping days already in the past, so a
 * daily task you forgot for a week comes back tomorrow rather than seven times.
 */
object TaskRepeat {

    fun nextDue(due: LocalDate, rule: RecurrenceRule, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): LocalDate? {
        val unit = when (rule.frequency) {
            Frequency.none -> return null
            Frequency.daily -> ChronoUnit.DAYS
            Frequency.weekly -> ChronoUnit.WEEKS
            Frequency.monthly -> ChronoUnit.MONTHS
        }
        val interval = maxOf(1, rule.interval).toLong()
        // Always from the first due day (n × interval), so 31 Jan monthly → 28 Feb → 31 Mar.
        var n = 1L
        var next = due.plus(n * interval, unit)
        while (next.isBefore(today) && n < 10_000) { n++; next = due.plus(n * interval, unit) }
        val end = rule.endDate?.atZone(zone)?.toLocalDate()
        return if (end != null && next.isAfter(end)) null else next
    }

    /** Fields for the task that follows [task] once it is ticked off, or null when the series has ended. */
    fun nextTask(task: Task, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): JsonObject? {
        val rule = task.recurrence ?: return null
        val from = task.due?.atZone(zone)?.toLocalDate() ?: today
        val next = nextDue(from, rule, today, zone) ?: return null
        return jsonOf(
            "title" to task.title, "notes" to task.notes, "completed" to false, "priority" to task.priority.name,
            "due" to Task.dueAtNoon(next, zone), "project" to (task.project ?: ""), "subject" to (task.subject ?: ""),
            "subtasks" to Subtask.toJson(task.subtasks.map { it.copy(done = false) }),
            "recurrence" to rule.toJson(),
            "dueTime" to (task.dueTime?.let { Lesson.formatTime(it) } ?: ""),
            "reminders" to task.reminders,
        )
    }

    /** Short label: "Daily", "Every 2 weeks", "Monthly". */
    fun label(rule: RecurrenceRule?): String? {
        if (rule == null || rule.frequency == Frequency.none) return null
        val i = maxOf(1, rule.interval)
        val (one, many) = when (rule.frequency) {
            Frequency.daily -> "Daily" to "days"
            Frequency.weekly -> "Weekly" to "weeks"
            Frequency.monthly -> "Monthly" to "months"
            Frequency.none -> return null
        }
        return if (i == 1) one else "Every $i $many"
    }
}
