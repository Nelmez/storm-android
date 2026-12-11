package app.storm.core

import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class TimetableTest {
    private fun lesson(id: String, subject: String, day: DayOfWeek, start: String, end: String) =
        Lesson(id, subject, day, LocalTime.parse(start), LocalTime.parse(end), "")

    private val lessons = listOf(
        lesson("a", "maths", DayOfWeek.MONDAY, "09:00", "09:45"),
        lesson("b", "polish", DayOfWeek.MONDAY, "08:00", "08:45"),
        lesson("c", "maths", DayOfWeek.THURSDAY, "10:00", "10:45"),
    )
    private val monday = LocalDate.of(2026, 12, 7)

    @Test fun lessonsOnDaySorted() {
        assertEquals(listOf("b", "a"), Timetable.lessonsOn(lessons, monday).map { it.id })
        assertEquals(emptyList<Lesson>(), Timetable.lessonsOn(lessons, monday.plusDays(1)))
    }

    @Test fun nextLessonDaySkipsToday() {
        assertEquals(monday.plusDays(3), Timetable.nextLessonDay(lessons, "maths", monday))
        assertEquals(monday.plusDays(7), Timetable.nextLessonDay(lessons, "maths", monday.plusDays(3)))
        assertEquals(monday.plusDays(7), Timetable.nextLessonDay(lessons, "polish", monday))
        assertNull(Timetable.nextLessonDay(lessons, "art", monday))
    }

    @Test fun nowOrNext() {
        val (on, now) = Timetable.nowOrNext(lessons, LocalDateTime.of(monday, LocalTime.of(8, 30)))!!
        assertEquals("b" to true, on.id to now)
        val (next, isNow) = Timetable.nowOrNext(lessons, LocalDateTime.of(monday, LocalTime.of(8, 50)))!!
        assertEquals("a" to false, next.id to isNow)
        assertNull(Timetable.nowOrNext(lessons, LocalDateTime.of(monday, LocalTime.of(10, 0))))
    }

    @Test fun lessonsLeftCountsTheOneOnNow() {
        fun left(h: Int, m: Int) = Timetable.lessonsLeft(lessons, LocalDateTime.of(monday, LocalTime.of(h, m))).map { it.id }
        assertEquals(listOf("b", "a"), left(7, 0))
        assertEquals(listOf("b", "a"), left(8, 30))
        assertEquals(listOf("a"), left(8, 45))
        assertEquals(emptyList<String>(), left(9, 45))
        assertEquals(emptyList<String>(), Timetable.lessonsLeft(lessons, LocalDateTime.of(monday.plusDays(1), LocalTime.of(7, 0))).map { it.id })
    }

    @Test fun lessonJsonRoundTrip() {
        val l = Lesson.from(jsonOf("id" to "x", "subject" to "s", "weekday" to 3, "start" to "8:05", "end" to "08:50", "room" to "12"))!!
        assertEquals(DayOfWeek.WEDNESDAY, l.weekday)
        assertEquals("08:05", Lesson.formatTime(l.start))
        assertNull(Lesson.from(jsonOf("id" to "x", "weekday" to 0, "start" to "08:00")))
        // End missing or before start: 45-minute lesson.
        assertEquals(LocalTime.of(8, 45), Lesson.from(jsonOf("id" to "x", "weekday" to 1, "start" to "08:00", "end" to ""))!!.end)
    }

    @Test fun subtasksParseAndSkipJunk() {
        val task = Task.from(jsonOf(
            "id" to "t", "title" to "Essay", "subject" to "polish",
            "subtasks" to JsonArray(listOf(
                jsonOf("id" to "1", "title" to "Outline", "done" to true),
                jsonOf("id" to "2", "title" to "Draft", "done" to false),
                jsonOf("id" to "3", "title" to "  "),
                "junk".toJson(),
            )),
        ))
        assertEquals("polish", task.subject)
        assertEquals(listOf("Outline", "Draft"), task.subtasks.map { it.title })
        assertEquals(1, task.subtasksDone)
        assertEquals(task.subtasks, Subtask.listFrom(Subtask.toJson(task.subtasks)))
        assertEquals(emptyList<Subtask>(), Task.from(jsonOf("id" to "t", "title" to "x")).subtasks)
    }

    @Test fun homeworkDue() {
        val zone = ZoneId.of("Europe/Warsaw")
        val hw = Task.from(jsonOf("id" to "h", "title" to "Ex 4", "subject" to "maths", "completed" to false,
            "due" to Task.dueAtNoon(monday.plusDays(3), zone)))
        assertEquals(listOf("h"), Timetable.homeworkDue(listOf(hw), "maths", monday.plusDays(3), zone).map { it.id })
        assertEquals(emptyList<Task>(), Timetable.homeworkDue(listOf(hw), "maths", monday, zone))
    }
}
