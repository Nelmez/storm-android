package app.storm.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Weekly school timetable helpers, shared by the phone screens and tests (the Mac has the same rules). */
object Timetable {
    /** Lessons on [day], earliest first. */
    fun lessonsOn(lessons: List<Lesson>, day: LocalDate): List<Lesson> =
        lessons.filter { it.weekday == day.dayOfWeek }.sortedWith(compareBy({ it.start }, { it.end }))

    /** The next day strictly after [after] that has a lesson of [subjectId], or null if it has none. */
    fun nextLessonDay(lessons: List<Lesson>, subjectId: String, after: LocalDate): LocalDate? {
        val days = lessons.filter { it.subject == subjectId }.map { it.weekday }.toSet()
        if (days.isEmpty()) return null
        return (1..7L).map { after.plusDays(it) }.first { it.dayOfWeek in days }
    }

    /** The lesson happening at [now], or else the next one later today. Second value: true when it's on now. */
    fun nowOrNext(lessons: List<Lesson>, now: LocalDateTime): Pair<Lesson, Boolean>? {
        val today = lessonsOn(lessons, now.toLocalDate())
        val t = now.toLocalTime()
        today.firstOrNull { it.start <= t && t < it.end }?.let { return it to true }
        return today.firstOrNull { it.start > t }?.let { it to false }
    }

    /** Today's lessons that haven't ended yet at [now] (the one on now included), earliest first. */
    fun lessonsLeft(lessons: List<Lesson>, now: LocalDateTime): List<Lesson> {
        val t = now.toLocalTime()
        return lessonsOn(lessons, now.toLocalDate()).filter { it.end > t }
    }

    /** Open homework for [subjectId] due on [day]. */
    fun homeworkDue(tasks: List<Task>, subjectId: String, day: LocalDate, zone: ZoneId): List<Task> =
        tasks.filter { it.subject == subjectId && !it.completed && it.due?.atZone(zone)?.toLocalDate() == day }

    /** Days Monday..Friday, plus Saturday/Sunday only when they have lessons. */
    fun schoolDays(lessons: List<Lesson>): List<java.time.DayOfWeek> {
        val used = lessons.map { it.weekday }.toSet()
        return java.time.DayOfWeek.entries.filter { it.value <= 5 || it in used }
    }
}
