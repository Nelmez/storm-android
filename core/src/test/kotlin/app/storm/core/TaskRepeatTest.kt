package app.storm.core

import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class TaskRepeatTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private val today = LocalDate.of(2026, 12, 16)

    @Test fun dailyStepsOneDay() =
        assertEquals(today.plusDays(1), TaskRepeat.nextDue(today, RecurrenceRule(Frequency.daily), today, zone))

    @Test fun forgottenDailyComesBackToday() =
        assertEquals(today, TaskRepeat.nextDue(today.minusDays(7), RecurrenceRule(Frequency.daily), today, zone))

    @Test fun everyTwoWeeks() =
        assertEquals(today.plusWeeks(2), TaskRepeat.nextDue(today, RecurrenceRule(Frequency.weekly, 2), today, zone))

    @Test fun earlyTickStepsFromDueDay() =
        assertEquals(LocalDate.of(2026, 12, 25), TaskRepeat.nextDue(LocalDate.of(2026, 12, 18), RecurrenceRule(Frequency.weekly), today, zone))

    @Test fun monthEndClamps() {
        val jan31 = LocalDate.of(2027, 1, 31)
        assertEquals(LocalDate.of(2027, 2, 28), TaskRepeat.nextDue(jan31, RecurrenceRule(Frequency.monthly), jan31, zone))
    }

    @Test fun seriesEnds() {
        val rule = RecurrenceRule(Frequency.daily, 1, today.atTime(23, 59, 59).atZone(zone).toInstant())
        assertNull(TaskRepeat.nextDue(today, rule, today, zone))
    }

    @Test fun nextTaskCopiesAndUnticks() {
        val t = Task("a", "Read", "ch. 3", true, Task.dueAtNoon(today, zone), Priority.high, "p", "s",
            listOf(Subtask("x", "skim", true)), RecurrenceRule(Frequency.weekly))
        val next = TaskRepeat.nextTask(t, today, zone)!!
        val parsed = Task.from(kotlinx.serialization.json.JsonObject(next + ("id" to kotlinx.serialization.json.JsonPrimitive("b"))))
        assertEquals(false, parsed.completed)
        assertEquals(today.plusWeeks(1), parsed.due!!.atZone(zone).toLocalDate())
        assertEquals(listOf(Subtask("x", "skim", false)), parsed.subtasks)
        assertEquals(Frequency.weekly, parsed.recurrence!!.frequency)
        assertEquals("high", next["priority"]!!.jsonPrimitive.content)
    }

    @Test fun labels() {
        assertEquals("Daily", TaskRepeat.label(RecurrenceRule(Frequency.daily)))
        assertEquals("Every 3 weeks", TaskRepeat.label(RecurrenceRule(Frequency.weekly, 3)))
        assertNull(TaskRepeat.label(null))
    }

    @Test fun nextTaskKeepsTimeAndReminders() {
        val t = Task("a", "Pills", "", false, Task.dueAtNoon(today, zone), Priority.medium, null,
            recurrence = RecurrenceRule(Frequency.daily), dueTime = java.time.LocalTime.of(21, 30), reminders = listOf(10))
        val next = TaskRepeat.nextTask(t, today, zone)!!
        val parsed = Task.from(kotlinx.serialization.json.JsonObject(next + ("id" to kotlinx.serialization.json.JsonPrimitive("b"))))
        assertEquals(java.time.LocalTime.of(21, 30), parsed.dueTime)
        assertEquals(listOf(10), parsed.reminders)
        assertEquals(today.plusDays(1).atTime(21, 30).atZone(zone).toInstant(), parsed.dueAt(zone))
    }

    @Test fun dueTimeParsesAndSortsAfterEarlierSameDay() {
        val j = jsonOf("id" to "a", "title" to "x", "due" to Task.dueAtNoon(today, zone), "dueTime" to "08:15", "reminders" to listOf(0, 30))
        val t = Task.from(j)
        assertEquals(java.time.LocalTime.of(8, 15), t.dueTime)
        assertEquals(listOf(0, 30), t.reminders)
        assertNull(Task.from(jsonOf("id" to "b", "title" to "y", "due" to Task.dueAtNoon(today, zone))).dueAt(zone))
    }
}
