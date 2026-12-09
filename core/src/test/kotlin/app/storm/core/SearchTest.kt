package app.storm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class SearchTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private val now = Instant.parse("2026-12-09T12:00:00Z")

    private fun task(id: String, title: String, notes: String = "", done: Boolean = false) =
        Task(id, title, notes, done, null, Priority.medium, null)

    private fun event(id: String, title: String, start: String, rule: RecurrenceRule? = null) = CalendarEvent(
        id, title, "", Instant.parse(start), Instant.parse(start).plusSeconds(3600), false, rule, emptyList(), null, null, emptySet(),
    )

    private fun file(id: String, name: String, folder: String = "/") = DriveFile(id, name, folder, "", 10, "files")

    @Test fun ignoresCaseAndPolishAccents() {
        assertEquals("zolw lodz", Search.normalize("Żółw Łódź"))
        val r = Search.run("zolw", listOf(task("1", "Kupić żółwia")), emptyList(), emptyList(), now = now, zone = zone)
        assertEquals(1, r.tasks.size)
    }

    @Test fun everyWordMustMatch() {
        val w = Search.words("math homework")
        assertTrue(Search.score(w, "Math homework p. 42") != null)
        assertTrue(Search.score(w, "Math", "homework in notes") != null)
        assertNull(Search.score(w, "Math test"))
    }

    @Test fun titleBeatsNotesAndOpenBeatsDone() {
        val r = Search.run(
            "piano",
            listOf(task("a", "Groceries", "after piano"), task("b", "Piano practice"), task("c", "Piano exam", done = true)),
            emptyList(), emptyList(), now = now, zone = zone,
        )
        assertEquals(listOf("b", "a", "c"), r.tasks.map { it.task.id })
    }

    @Test fun eventsShowNextOccurrenceUpcomingFirst() {
        val weekly = RecurrenceRule(Frequency.weekly)
        val r = Search.run(
            "piano", emptyList(),
            listOf(event("old", "Piano recital", "2026-06-01T16:00:00Z"), event("w", "Piano lesson", "2026-11-06T17:30:00Z", weekly)),
            emptyList(), now = now, zone = zone,
        )
        assertEquals(listOf("w", "old"), r.events.map { it.event.id })
        assertTrue(r.events[0].upcoming)
        assertEquals(Instant.parse("2026-12-11T17:30:00Z"), r.events[0].at)
        assertTrue(!r.events[1].upcoming)
    }

    @Test fun filesMatchNameOrFolder() {
        val r = Search.run("biology", emptyList(), emptyList(),
            listOf(file("1", "notes.pdf", "/School/Biology"), file("2", "Biology.docx"), file("3", "cat.jpg")), now = now, zone = zone)
        assertEquals(listOf("2", "1"), r.files.map { it.file.id })
    }

    @Test fun blankQueryFindsNothing() {
        assertTrue(Search.run("   ", listOf(task("1", "x")), emptyList(), emptyList(), now = now, zone = zone).isEmpty())
    }
}
