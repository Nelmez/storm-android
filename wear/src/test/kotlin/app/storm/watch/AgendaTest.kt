package app.storm.watch

import app.storm.core.WatchEvent
import app.storm.core.WatchSnapshot
import app.storm.core.WatchTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class AgendaTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private val today = LocalDate.of(2026, 12, 9)
    private val now = LocalDateTime.of(2026, 12, 9, 10, 0).atZone(zone).toInstant()
    private fun at(d: LocalDate, h: Int) = d.atTime(h, 0).atZone(zone).toInstant().toEpochMilli()

    private val snap = WatchSnapshot(
        generatedAt = 0,
        tasks = listOf(
            WatchTask("a", "A", at(today, 12)),
            WatchTask("b", "B", at(today.plusDays(3), 12)),
            WatchTask("c", "C", at(today.minusDays(2), 12)),
        ),
        events = listOf(
            WatchEvent("e1", "Past", at(today, 8), at(today, 9)),
            WatchEvent("e2", "Next", at(today, 11), at(today, 12)),
            WatchEvent("e3", "Tomorrow", at(today.plusDays(1), 9), at(today.plusDays(1), 10)),
        ),
    )

    @Test fun splitsTasksAndFindsNextEvent() {
        val a = WatchState(snap).agenda(now, zone)
        assertEquals(listOf("c", "a"), a.dueToday.map { it.id })
        assertEquals(listOf("b"), a.later.map { it.id })
        assertEquals("e2", a.next?.key)
        assertEquals(listOf("e3"), a.tomorrow.map { it.key })
    }

    @Test fun watchTicksHideTasksUntilThePhoneCatchesUp() {
        val tick = LocalTick(snap.tasks[0], true, now.toEpochMilli())
        val a = WatchState(snap, mapOf("a" to tick)).agenda(now, zone)
        assertEquals(listOf("c"), a.dueToday.map { it.id })
        assertEquals(listOf("a"), a.done.map { it.id })
        assertEquals(1, a.doneToday)
    }

    @Test fun pruneDropsUntickConfirmedByPhoneAndOldTicks() {
        val now = now.toEpochMilli()
        val ticks = mapOf(
            "a" to LocalTick(snap.tasks[0], false, now),               // phone lists it open again -> drop
            "x" to LocalTick(WatchTask("x", "X"), true, now),          // still showing in Done
            "y" to LocalTick(WatchTask("y", "Y"), true, now - WatchStore.KEEP_TICKS_MS - 1), // too old
        )
        val kept = WatchStore.prune(ticks, snap, now)
        assertEquals(setOf("x"), kept.keys)
        assertTrue(kept.getValue("x").completed)
    }
}
