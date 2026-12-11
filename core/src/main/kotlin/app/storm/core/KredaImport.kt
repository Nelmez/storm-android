package app.storm.core

import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** One dated lesson as Kreda (the eduVULCAN client on the phone) reports it. */
data class KredaLesson(
    val date: LocalDate,
    val position: Int,
    val start: LocalTime,
    val end: LocalTime,
    val subject: String,
    val room: String,
    val teacher: String,
    /** "normal", "changed" (substitution) or "cancelled". */
    val status: String,
)

/**
 * Turns Kreda's dated plan into Storm's weekly timetable.
 *
 * Imported records get ids starting with "kreda" (made from the weekday + lesson number, or the subject name), so
 * every import updates the same records and both apps can tell imported lessons apart without a schema change.
 * The Mac has the same id rule (KredaImport.isImported).
 */
object KredaImport {
    const val PREFIX = "kreda"

    /** How many recent dates of each weekday decide that day's plan. */
    private const val RECENT = 3

    fun isImported(id: String) = id.startsWith(PREFIX)

    fun lessonId(day: DayOfWeek, position: Int) = PREFIX + hash("lesson|${day.value}|$position")
    fun subjectId(name: String) = PREFIX + hash("subject|${name.trim().lowercase()}")

    private fun hash(s: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        return (0 until 10).map { alphabet[(bytes[it].toInt() and 0xff) % alphabet.length] }.joinToString("")
    }

    /** A lesson of the weekly template, before it gets ids. */
    data class Slot(val day: DayOfWeek, val position: Int, val start: LocalTime, val end: LocalTime, val subject: String, val room: String, val teacher: String)

    /**
     * The usual week: for each weekday, the last [RECENT] dates that had lessons. A lesson number keeps the subject it
     * had most often there (planned lessons only: substitutions are one-offs, a cancelled lesson still shows what was
     * planned), and is dropped when it appears in fewer than half of those dates.
     */
    fun template(lessons: List<KredaLesson>): List<Slot> {
        val out = mutableListOf<Slot>()
        for ((day, ofDay) in lessons.groupBy { it.date.dayOfWeek }) {
            val dates = ofDay.map { it.date }.distinct().sortedDescending().take(RECENT).toSet()
            val recent = ofDay.filter { it.date in dates }
            for ((position, atPos) in recent.groupBy { it.position }) {
                val planned = atPos.filter { it.status != "changed" }
                if (planned.map { it.date }.distinct().size * 2 < dates.size) continue
                val subject = planned.groupBy { it.subject }
                    .maxWith(compareBy<Map.Entry<String, List<KredaLesson>>>({ it.value.size }, { e -> e.value.maxOf { it.date } })).key
                val latest = planned.filter { it.subject == subject }.maxBy { it.date }
                out += Slot(day, position, latest.start, latest.end, subject, latest.room, latest.teacher)
            }
        }
        return out.sortedWith(compareBy({ it.day }, { it.start }))
    }

    /** What to write so Storm's timetable matches Kreda's. */
    data class Plan(
        val createSubjects: List<Pair<String, JsonObject>>,
        val updateSubjects: List<Pair<String, JsonObject>>,
        val createLessons: List<Pair<String, JsonObject>>,
        val updateLessons: List<Pair<String, JsonObject>>,
        val deleteLessons: List<String>,
    ) {
        val isEmpty get() = createSubjects.isEmpty() && updateSubjects.isEmpty() && createLessons.isEmpty() && updateLessons.isEmpty() && deleteLessons.isEmpty()
    }

    /**
     * Compares the template with what Storm has. Subjects you made yourself are reused when the name matches, and
     * their colour is never changed. Imported lessons that Kreda no longer has are deleted, but only on weekdays Kreda
     * has data for (a holiday week leaves the plan alone). With [replaceManual], lessons you typed in are deleted too.
     */
    fun plan(
        kreda: List<KredaLesson>,
        subjects: List<Subject>,
        lessons: List<Lesson>,
        colors: List<String>,
        replaceManual: Boolean = false,
    ): Plan {
        val slots = template(kreda)
        if (slots.isEmpty()) return Plan(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        val byName = subjects.associateBy { it.name.trim().lowercase() }
        val createSubjects = mutableListOf<Pair<String, JsonObject>>()
        val updateSubjects = mutableListOf<Pair<String, JsonObject>>()
        val subjectIds = mutableMapOf<String, String>()
        var colorIndex = subjects.size
        for ((name, ofSubject) in slots.groupBy { it.subject }) {
            val teacher = ofSubject.groupingBy { it.teacher }.eachCount().filterKeys { it.isNotBlank() }.maxByOrNull { it.value }?.key ?: ""
            val room = ofSubject.groupingBy { it.room }.eachCount().filterKeys { it.isNotBlank() }.maxByOrNull { it.value }?.key ?: ""
            val existing = byName[name.trim().lowercase()]
            if (existing == null) {
                val id = subjectId(name)
                subjectIds[name] = id
                createSubjects += id to jsonOf("name" to name, "color" to colors[colorIndex++ % colors.size], "teacher" to teacher, "room" to room)
            } else {
                subjectIds[name] = existing.id
                val changes = buildMap<String, Any?> {
                    if (existing.teacher.isBlank() && teacher.isNotBlank()) put("teacher", teacher)
                    if (existing.room.isBlank() && room.isNotBlank()) put("room", room)
                }
                if (changes.isNotEmpty()) updateSubjects += existing.id to jsonOf(*changes.toList().toTypedArray())
            }
        }

        val current = lessons.associateBy { it.id }
        val createLessons = mutableListOf<Pair<String, JsonObject>>()
        val updateLessons = mutableListOf<Pair<String, JsonObject>>()
        val wanted = mutableSetOf<String>()
        for (s in slots) {
            val id = lessonId(s.day, s.position)
            wanted += id
            val subjectId = subjectIds.getValue(s.subject)
            val fields = jsonOf(
                "subject" to subjectId, "weekday" to s.day.value,
                "start" to Lesson.formatTime(s.start), "end" to Lesson.formatTime(s.end), "room" to s.room,
            )
            val old = current[id]
            when {
                old == null -> createLessons += id to fields
                old.subject != subjectId || old.start != s.start || old.end != s.end || old.room != s.room || old.weekday != s.day ->
                    updateLessons += id to fields
            }
        }
        val days = slots.map { it.day }.toSet()
        val deleteLessons = lessons.filter { l ->
            l.id !in wanted && (if (isImported(l.id)) l.weekday in days else replaceManual)
        }.map { it.id }
        return Plan(createSubjects, updateSubjects, createLessons, updateLessons, deleteLessons)
    }
}
