package app.storm.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RecurrenceTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private fun at(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant()
    private fun event(start: String, end: String, rule: RecurrenceRule?, exceptions: Set<String> = emptySet()) =
        CalendarEvent("e", "E", "", at(start), at(end), false, rule, emptyList(), null, "Europe/Warsaw", exceptions)
    private fun days(occ: List<Occurrence>) = occ.map { it.start.atZone(zone).toLocalDateTime().toString() }

    @Test fun monthlyFromJan31StepsFromTheFirstStart() {
        val e = event("2027-01-31T09:00", "2027-01-31T10:00", RecurrenceRule(Frequency.monthly, 1))
        val occ = Recurrence.expand(listOf(e), at("2027-01-01T00:00"), at("2027-04-30T23:59"), zone)
        assertEquals(listOf("2027-01-31T09:00", "2027-02-28T09:00", "2027-03-31T09:00", "2027-04-30T09:00"), days(occ))
    }

    @Test fun weeklyKeepsWallClockAcrossDst() {
        // Poland moves to summer time on 28 March 2027.
        val e = event("2027-03-22T09:00", "2027-03-22T10:00", RecurrenceRule(Frequency.weekly, 1))
        val occ = Recurrence.expand(listOf(e), at("2027-03-20T00:00"), at("2027-04-06T00:00"), zone)
        assertEquals(listOf("2027-03-22T09:00", "2027-03-29T09:00", "2027-04-05T09:00"), days(occ))
    }

    @Test fun exceptionsAndEndDateAreRespected() {
        val rule = RecurrenceRule(Frequency.daily, 2, endDate = at("2027-01-09T23:59"))
        val e = event("2027-01-01T08:00", "2027-01-01T08:30", rule, exceptions = setOf("2027-01-05"))
        val occ = Recurrence.expand(listOf(e), at("2027-01-01T00:00"), at("2027-02-01T00:00"), zone)
        assertEquals(listOf("2027-01-01T08:00", "2027-01-03T08:00", "2027-01-07T08:00", "2027-01-09T08:00"), days(occ))
    }

    @Test fun jumpsAheadForOldEvents() {
        val e = event("2020-01-06T12:00", "2020-01-06T13:00", RecurrenceRule(Frequency.weekly, 1))
        val occ = Recurrence.expand(listOf(e), at("2027-01-01T00:00"), at("2027-01-14T00:00"), zone)
        assertEquals(listOf("2027-01-04T12:00", "2027-01-11T12:00"), days(occ))
    }

    @Test fun singleEventOverlappingTheWindowIsShown() {
        val e = event("2027-01-01T23:00", "2027-01-02T01:00", null)
        assertEquals(1, Recurrence.expand(listOf(e), at("2027-01-02T00:00"), at("2027-01-03T00:00"), zone).size)
    }
}
