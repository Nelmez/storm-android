package app.storm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class WatchSnapshotTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant()
    private fun task(id: String, due: String?, p: Priority = Priority.medium, done: Boolean = false) =
        Task(id, "Task $id", "", done, due?.let(::at), p, "p1")

    @Test fun openTasksSortedByDueThenPriorityAndDoneLeftOut() {
        val tasks = listOf(
            task("nodue", null, Priority.high),
            task("later", "2026-12-12T12:00"),
            task("todayLow", "2026-12-09T12:00", Priority.low),
            task("todayHigh", "2026-12-09T12:00", Priority.high),
            task("done", "2026-12-01T12:00", done = true),
        )
        val s = WatchSync.build(tasks, emptyList(), listOf(Project("p1", "School", "#6D7BFF")), at("2026-12-09T10:00"), zone, 7, true)
        assertEquals(listOf("todayHigh", "todayLow", "later", "nodue"), s.tasks.map { it.id })
        assertEquals("School", s.tasks.first().project)
        assertEquals("#6D7BFF", s.tasks.first().color)
    }

    @Test fun eventsCoverTodayAndTheWeekWithRepeatsExpanded() {
        val daily = CalendarEvent("e1", "Standup", "", at("2026-12-01T09:00"), at("2026-12-01T09:15"), false,
            RecurrenceRule(Frequency.daily, 1), emptyList(), null, null, emptySet())
        val s = WatchSync.build(emptyList(), listOf(daily), emptyList(), at("2026-12-09T10:00"), zone, 7, true)
        assertEquals(7, s.events.size)
        assertEquals(at("2026-12-09T09:00").toEpochMilli(), s.events.first().start)
        assertTrue(s.events.zipWithNext().all { (a, b) -> a.start < b.start })
    }

    @Test fun roundTrips() {
        val s = WatchSnapshot(1, 7, true, listOf(WatchTask("a", "A", 5)), listOf(WatchEvent("k", "E", 1, 2)))
        assertEquals(s, WatchSync.decode(WatchSync.encode(s)))
    }
}
