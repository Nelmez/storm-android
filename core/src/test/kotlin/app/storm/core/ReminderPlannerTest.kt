package app.storm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class ReminderPlannerTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant()
    private fun local(r: PlannedReminder) = r.at.atZone(zone).toLocalDateTime().toString()
    private fun event(id: String, start: String, reminders: List<Int> = emptyList(), allDay: Boolean = false, rule: RecurrenceRule? = null) =
        CalendarEvent(id, "Event $id", "", at(start), at(start).plusSeconds(3600), allDay, rule, reminders, null, "Europe/Warsaw", emptySet())
    private fun task(id: String, due: String?, completed: Boolean = false) =
        Task(id, "Task $id", "", completed, due?.let { at(it) }, Priority.medium, null)

    private val now = at("2027-01-11T07:00")

    @Test fun eventWithoutOwnReminderUsesDefault() {
        val plan = ReminderPlanner.plan(emptyList(), listOf(event("a", "2027-01-11T14:00")), ReminderPrefs(), now, zone)
        assertEquals(listOf("2027-01-11T13:50"), plan.map(::local))
        assertEquals("In 10 min · 14:00", plan[0].text)
    }

    @Test fun eventsOwnRemindersReplaceTheDefault() {
        val plan = ReminderPlanner.plan(emptyList(), listOf(event("a", "2027-01-12T14:00", listOf(60, 1440))), ReminderPrefs(), now, zone)
        assertEquals(listOf("2027-01-11T14:00", "2027-01-12T13:00"), plan.map(::local))
    }

    @Test fun defaultOffKeepsOnlyOwnReminders() {
        val prefs = ReminderPrefs(eventMinutes = null)
        val plan = ReminderPlanner.plan(emptyList(), listOf(event("a", "2027-01-11T14:00"), event("b", "2027-01-11T15:00", listOf(30))), prefs, now, zone)
        assertEquals(listOf("b"), plan.map { it.targetId })
    }

    @Test fun pastRemindersAreSkipped() {
        val plan = ReminderPlanner.plan(listOf(task("t", "2027-01-10T12:00")), listOf(event("a", "2027-01-11T07:05")), ReminderPrefs(), now, zone)
        assertTrue(plan.isEmpty())
    }

    @Test fun tasksDueGetAMorningReminderOnTheirDay() {
        val tasks = listOf(task("t1", "2027-01-11T12:00"), task("t2", "2027-01-13T12:00"), task("done", "2027-01-11T12:00", completed = true), task("none", null))
        val plan = ReminderPlanner.plan(tasks, emptyList(), ReminderPrefs(dailyAt = LocalTime.of(8, 30)), now, zone)
        assertEquals(listOf("t1" to "2027-01-11T08:30", "t2" to "2027-01-13T08:30"), plan.map { it.targetId to local(it) })
        assertTrue(plan.all { it.kind == PlannedReminder.Kind.TASK })
    }

    @Test fun allDayEventsUseTheMorningTime() {
        val plan = ReminderPlanner.plan(emptyList(), listOf(event("a", "2027-01-12T00:00", allDay = true)), ReminderPrefs(), now, zone)
        assertEquals(listOf("2027-01-12T08:00"), plan.map(::local))
    }

    @Test fun repeatingEventsGetOneReminderPerOccurrenceWithinAWeek() {
        val e = event("a", "2027-01-01T09:00", rule = RecurrenceRule(Frequency.daily, 1))
        val plan = ReminderPlanner.plan(emptyList(), listOf(e), ReminderPrefs(), now, zone)
        assertEquals(7, plan.size)
        assertEquals("2027-01-11T08:50", local(plan.first()))
        assertEquals(plan.size, plan.map { it.key }.toSet().size)
    }

    @Test fun disabledPlansNothing() {
        val plan = ReminderPlanner.plan(listOf(task("t", "2027-01-11T12:00")), listOf(event("a", "2027-01-11T14:00")), ReminderPrefs(enabled = false), now, zone)
        assertTrue(plan.isEmpty())
    }

    private fun timed(id: String, day: String, time: String, reminders: List<Int> = emptyList()) =
        Task(id, "Task $id", "", false, at("${day}T12:00"), Priority.medium, null, dueTime = LocalTime.parse(time), reminders = reminders)

    @Test fun timedTaskRemindsAtItsTimeInsteadOfTheMorning() {
        val plan = ReminderPlanner.plan(listOf(timed("t", "2027-01-11", "15:30")), emptyList(), ReminderPrefs(), now, zone)
        assertEquals(listOf("2027-01-11T15:30"), plan.map(::local))
        assertEquals("Due now · 15:30", plan[0].text)
        assertEquals(PlannedReminder.Kind.TASK, plan[0].kind)
    }

    @Test fun timedTaskUsesItsOwnLeadTimes() {
        val plan = ReminderPlanner.plan(listOf(timed("t", "2027-01-12", "09:00", listOf(60, 1440))), emptyList(), ReminderPrefs(), now, zone)
        assertEquals(listOf("2027-01-11T09:00", "2027-01-12T08:00"), plan.map(::local))
        assertEquals("Due in 1 hour · 09:00", plan[1].text)
    }

    @Test fun timedTaskStillRemindsWhenTheMorningReminderIsOff() {
        val plan = ReminderPlanner.plan(listOf(timed("t", "2027-01-11", "15:30")), emptyList(), ReminderPrefs(dailyAt = null), now, zone)
        assertEquals(1, plan.size)
    }
}
