package app.storm.core

import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

data class TaskHit(val task: Task, val score: Int)

/** [at] is the next occurrence from now (or the last one, if the event is over). */
data class EventHit(val event: CalendarEvent, val at: Instant, val upcoming: Boolean, val score: Int)

data class FileHit(val file: DriveFile, val score: Int)

data class SearchResults(val tasks: List<TaskHit>, val events: List<EventHit>, val files: List<FileHit>) {
    val total: Int get() = tasks.size + events.size + files.size
    fun isEmpty() = total == 0

    companion object {
        val Empty = SearchResults(emptyList(), emptyList(), emptyList())
    }
}

/**
 * Search across tasks, events and Drive files, entirely on the device (works offline).
 * Same rules as the Mac app (Storm/Search/Search.swift): every word of the query must appear somewhere in the
 * item; case and Polish accents don't matter ("zolw" finds "Żółw"). Title matches rank above notes.
 */
object Search {
    const val LIMIT = 30

    fun normalize(s: String): String {
        val lower = s.lowercase().replace('ł', 'l')
        return Normalizer.normalize(lower, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    }

    fun words(query: String): List<String> = normalize(query).split(Regex("\\s+")).filter { it.isNotEmpty() }

    /**
     * Null when some word is missing. Higher is better: title starts with the query > a title word starts with
     * a query word > title contains it > only the other text does.
     */
    fun score(words: List<String>, title: String, vararg other: String): Int? {
        if (words.isEmpty()) return null
        val t = normalize(title)
        val rest = other.joinToString("\n") { normalize(it) }
        var score = 0
        for (w in words) {
            score += when {
                t.startsWith(w) -> 30
                Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(w)).containsMatchIn(t) -> 20
                t.contains(w) -> 10
                rest.contains(w) -> 3
                else -> return null
            }
        }
        if (t == words.joinToString(" ")) score += 50
        return score
    }

    fun run(
        query: String,
        tasks: List<Task>,
        events: List<CalendarEvent>,
        files: List<DriveFile>,
        projects: Map<String, Project> = emptyMap(),
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): SearchResults {
        val words = words(query)
        if (words.isEmpty()) return SearchResults.Empty

        val taskHits = tasks.mapNotNull { t ->
            score(words, t.title, t.notes, t.project?.let { projects[it]?.name } ?: "", t.subtasks.joinToString("\n") { it.title })?.let { TaskHit(t, it) }
        }.sortedWith(compareBy<TaskHit>({ it.task.completed }, { -it.score }, { it.task.due ?: Instant.MAX }))
            .take(LIMIT)

        val eventHits = events.mapNotNull { e ->
            val s = score(words, e.title, e.description, e.project?.let { projects[it]?.name } ?: "") ?: return@mapNotNull null
            val next = Recurrence.expand(listOf(e), now, now.plus(Duration.ofDays(400)), zone).firstOrNull { it.end > now }
            if (next != null) EventHit(e, next.start, true, s)
            else EventHit(e, lastStart(e, now, zone), false, s)
        }.sortedWith(
            compareBy<EventHit>({ !it.upcoming }, { -it.score })
                .thenComparator { a, b -> if (a.upcoming) a.at.compareTo(b.at) else b.at.compareTo(a.at) }
        ).take(LIMIT)

        val fileHits = files.mapNotNull { f ->
            score(words, f.name, f.folderPath)?.let { FileHit(f, it) }
        }.sortedWith(compareBy<FileHit>({ -it.score }, { it.file.name.lowercase() })).take(LIMIT)

        return SearchResults(taskHits, eventHits, fileHits)
    }

    /** Last occurrence before now for a repeating event that's over (looks back a year), else its first start. */
    private fun lastStart(e: CalendarEvent, now: Instant, zone: ZoneId): Instant =
        Recurrence.expand(listOf(e), now.minus(Duration.ofDays(366)), now, zone).lastOrNull()?.start ?: e.start
}
