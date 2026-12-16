package app.storm.widget

import app.storm.core.CalendarEvent
import app.storm.core.Forecast
import app.storm.core.Lesson
import app.storm.core.Subject
import app.storm.core.Timetable
import app.storm.core.Project
import app.storm.core.Task
import app.storm.core.WeatherHour
import app.storm.ui.forEvent
import app.storm.ui.occurrencesBetween
import app.storm.ui.onDay
import app.storm.ui.timeFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One line in the agenda widget. [color] is ARGB. */
data class AgendaItem(
    val id: String,
    val isTask: Boolean,
    val title: String,
    val detail: String,
    val color: Int,
    val overdue: Boolean = false,
    val weather: WeatherHour? = null,
) {
    /** Lazy list ids must be Longs and stable across updates. */
    val stableId: Long get() = (if (isTask) "t" else "e").plus(id).plus(detail).hashCode().toLong()
}

data class AgendaData(
    val weekday: String,
    val date: String,
    val now: WeatherHour?,
    val events: List<AgendaItem>,
    val tasks: List<AgendaItem>,
    /** First thing tomorrow, shown when today is empty. */
    val tomorrow: AgendaItem?,
    val doneToday: Int,
    /** Lessons not over yet today (the one on now included), and the one on now or next. */
    val lessonsLeft: Int = 0,
    val nextLesson: AgendaItem? = null,
) {
    /** What the widget says when no events or tasks are left; "All done" only once school is over too. */
    val emptyHeadline: String get() {
        val lessons = if (lessonsLeft == 1) "1 lesson" else "$lessonsLeft lessons"
        return when {
            lessonsLeft > 0 && doneToday > 0 -> "Tasks done, $lessons to go"
            lessonsLeft > 0 -> "$lessons left today"
            doneToday > 0 -> "All done for today"
            else -> "Nothing left today"
        }
    }
}

/** Builds what the widget shows from the same data the Today screen uses. */
fun buildAgenda(
    tasks: List<Task>,
    events: List<CalendarEvent>,
    projects: List<Project>,
    forecast: Forecast?,
    now: LocalDateTime,
    zone: ZoneId,
    fallbackColor: Int = 0xFF6D7BFF.toInt(),
    subjects: List<Subject> = emptyList(),
    lessons: List<Lesson> = emptyList(),
): AgendaData {
    val today = now.toLocalDate()
    val nowI = now.atZone(zone).toInstant()
    val colorOf = projects.associate { it.id to parseArgb(it.color) }
    fun color(project: String?) = project?.let { colorOf[it] } ?: fallbackColor

    val occ = occurrencesBetween(events, today, today.plusDays(2), zone)
    val todays = occ.onDay(today, zone).filter { it.event.allDay || it.end > nowI }
        .sortedWith(compareBy({ !it.event.allDay }, { it.start }))
    val eventItems = todays.map { o ->
        val detail = if (o.event.allDay) "All day" else {
            val s = o.start.atZone(zone).toLocalTime().format(timeFormat)
            val e = o.end.atZone(zone).toLocalTime().format(timeFormat)
            if (o.start <= nowI) "Now · until $e" else "$s – $e"
        }
        AgendaItem(o.event.id, false, o.event.title, detail, color(o.event.project), weather = if (o.event.allDay) null else forecast.forEvent(o.start, false, zone))
    }

    fun day(t: Task) = t.due?.atZone(zone)?.toLocalDate()
    val open = tasks.filter { !it.completed && day(it)?.let { d -> !d.isAfter(today) } == true }
        .sortedWith(compareBy<Task>({ day(it) == today }, { it.dueTime == null }, { it.dueTime }, { -it.priority.ordinal }, { it.title.lowercase() }))
    val taskItems = open.map { t ->
        val overdue = day(t)!!.isBefore(today)
        AgendaItem(t.id, true, t.title, if (overdue) "Overdue" else t.dueTime?.let { "Today · ${it.format(timeFormat)}" } ?: "Today", color(t.project), overdue = overdue)
    }
    val doneToday = tasks.count { it.completed && day(it) == today }

    val tomorrow = occ.onDay(today.plusDays(1), zone).sortedWith(compareBy({ it.event.allDay }, { it.start })).firstOrNull()?.let { o ->
        AgendaItem(o.event.id, false, o.event.title,
            "Tomorrow · " + if (o.event.allDay) "all day" else o.start.atZone(zone).toLocalTime().format(timeFormat), color(o.event.project))
    }

    val lessonsLeft = Timetable.lessonsLeft(lessons, now)
    val nextLesson = Timetable.nowOrNext(lessons, now)?.let { (l, isNow) ->
        val subject = subjects.firstOrNull { it.id == l.subject }
        val room = l.room.ifBlank { subject?.room.orEmpty() }.let { if (it.isBlank()) "" else " · $it" }
        val time = if (isNow) "Now · until ${l.end.format(timeFormat)}" else "${l.start.format(timeFormat)} – ${l.end.format(timeFormat)}"
        AgendaItem(l.id, false, subject?.name?.takeIf { it.isNotBlank() } ?: "Lesson", time + room,
            subject?.let { parseArgb(it.color) } ?: fallbackColor)
    }

    return AgendaData(
        weekday = today.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())),
        date = today.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())),
        now = forecast?.now(nowI),
        events = eventItems,
        tasks = taskItems,
        tomorrow = tomorrow,
        doneToday = doneToday,
        lessonsLeft = lessonsLeft.size,
        nextLesson = nextLesson,
    )
}

private fun parseArgb(hex: String): Int? = runCatching {
    (0xFF000000 or hex.removePrefix("#").padStart(6, '0').toLong(16)).toInt()
}.getOrNull()
