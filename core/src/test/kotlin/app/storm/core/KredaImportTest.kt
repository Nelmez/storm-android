package app.storm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class KredaImportTest {
    private val mon = LocalDate.of(2026, 11, 23) // a Monday
    private val colors = listOf("#111111", "#222222")

    private fun k(date: LocalDate, pos: Int, subject: String, status: String = "normal", room: String = "12", teacher: String = "Jan Kowalski") =
        KredaLesson(date, pos, LocalTime.of(7 + pos, 0), LocalTime.of(7 + pos, 45), subject, room, teacher, status)

    /** Three Mondays of maths at 1 and polish at 2; one substitution and one cancellation along the way. */
    private val weeks = listOf(
        k(mon, 1, "Matematyka"), k(mon, 2, "Język polski"),
        k(mon.plusWeeks(1), 1, "Fizyka", status = "changed"), k(mon.plusWeeks(1), 2, "Język polski"),
        k(mon.plusWeeks(2), 1, "Matematyka", status = "cancelled"), k(mon.plusWeeks(2), 2, "Język polski"),
    )

    @Test fun templateIgnoresSubstitutionsAndKeepsCancelledPlan() {
        val t = KredaImport.template(weeks)
        assertEquals(listOf("Matematyka", "Język polski"), t.map { it.subject })
        assertTrue(t.all { it.day == DayOfWeek.MONDAY })
    }

    @Test fun oneOffExtraLessonIsDropped() {
        val t = KredaImport.template(weeks + k(mon.plusWeeks(2), 3, "Wycieczka"))
        assertEquals(2, t.size)
    }

    @Test fun firstImportCreatesSubjectsAndLessons() {
        val p = KredaImport.plan(weeks, emptyList(), emptyList(), colors)
        assertEquals(2, p.createSubjects.size)
        assertEquals(2, p.createLessons.size)
        assertTrue(p.createLessons.all { KredaImport.isImported(it.first) && it.first.length == 15 })
        assertEquals("Jan Kowalski", p.createSubjects.first().second.str("teacher"))
    }

    @Test fun secondImportChangesNothingAndReusesOwnSubjects() {
        val mine = Subject("mymaths00000000", "matematyka", "#abcdef", "", "")
        val first = KredaImport.plan(weeks, listOf(mine), emptyList(), colors)
        assertEquals(1, first.createSubjects.size) // only polish; maths is reused
        assertEquals(listOf("mymaths00000000"), first.updateSubjects.map { it.first }) // teacher filled in
        val subjects = listOf(mine.copy(teacher = "Jan Kowalski", room = "12")) +
            first.createSubjects.map { (id, f) -> Subject.from(f + jsonOf("id" to id)) }
        val lessons = first.createLessons.map { (id, f) -> Lesson.from(f + jsonOf("id" to id))!! }
        assertTrue(KredaImport.plan(weeks, subjects, lessons, colors).isEmpty)
    }

    @Test fun manualLessonsStayUnlessReplacing() {
        val manual = Lesson("manual000000000", "x", DayOfWeek.MONDAY, LocalTime.of(15, 0), LocalTime.of(16, 0), "")
        val stale = Lesson(KredaImport.lessonId(DayOfWeek.MONDAY, 7), "x", DayOfWeek.MONDAY, LocalTime.of(14, 0), LocalTime.of(14, 45), "")
        val friday = Lesson(KredaImport.lessonId(DayOfWeek.FRIDAY, 1), "x", DayOfWeek.FRIDAY, LocalTime.of(8, 0), LocalTime.of(8, 45), "")
        assertEquals(listOf(stale.id), KredaImport.plan(weeks, emptyList(), listOf(manual, stale, friday), colors).deleteLessons)
        assertEquals(listOf(manual.id, stale.id), KredaImport.plan(weeks, emptyList(), listOf(manual, stale, friday), colors, replaceManual = true).deleteLessons)
    }

    @Test fun nothingFromKredaChangesNothing() {
        val l = Lesson(KredaImport.lessonId(DayOfWeek.MONDAY, 1), "x", DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(8, 45), "")
        assertTrue(KredaImport.plan(emptyList(), emptyList(), listOf(l), colors, replaceManual = true).isEmpty)
    }
}
