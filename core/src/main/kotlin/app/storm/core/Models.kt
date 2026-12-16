package app.storm.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Typed views over the raw PocketBase JSON kept in the local store.
 * The store always keeps the whole JSON, so fields this app does not know about survive edits.
 */
object Collections {
    const val PROJECTS = "projects"
    const val FOLDERS = "folders"
    const val TASKS = "tasks"
    const val EVENTS = "events"
    const val FILES = "files"
    const val SUBJECTS = "subjects"
    const val LESSONS = "lessons"

    /** Pull order from SYNC-SPEC.md. */
    val SYNCED = listOf(PROJECTS, FOLDERS, SUBJECTS, LESSONS, TASKS, EVENTS, FILES)

    /**
     * Collections added by a later server migration (1765300000_storm_timetable.js). If the server doesn't have
     * them yet, sync skips them instead of failing, and reports them as missing.
     */
    val OPTIONAL = setOf(SUBJECTS, LESSONS)
}

fun JsonObject.isDeleted(): Boolean = optStr("deleted") != null

data class Project(val id: String, val name: String, val color: String) {
    companion object {
        fun from(j: JsonObject) = Project(j.str("id"), j.str("name"), j.optStr("color") ?: "#3b82f6")
    }
}

data class Folder(val id: String, val path: String) {
    companion object {
        fun from(j: JsonObject) = Folder(j.str("id"), j.str("path"))
    }
}

enum class Priority { low, medium, high }

data class Task(
    val id: String,
    val title: String,
    val notes: String,
    val completed: Boolean,
    val due: Instant?,
    val priority: Priority,
    val project: String?,
    /** Subject id when this task is homework. */
    val subject: String? = null,
    val subtasks: List<Subtask> = emptyList(),
    /** Repeat rule (same shape as events). Ticking a repeating task makes the next one, see [TaskRepeat]. */
    val recurrence: RecurrenceRule? = null,
    /** Time of day it is due (local wall clock). null = just the day. [due] stays the day at local noon either way. */
    val dueTime: LocalTime? = null,
    /** Minutes before [dueTime] to remind. Empty = remind at the due time. Ignored when there is no time. */
    val reminders: List<Int> = emptyList(),
) {
    val repeats: Boolean get() = (recurrence?.frequency ?: Frequency.none) != Frequency.none
    val subtasksDone: Int get() = subtasks.count { it.done }

    /** What to sort by: the exact moment when it has a time, else the day (at noon). */
    val sortKey: Instant? get() = dueAt() ?: due

    /** The moment it is due: the due day at [dueTime], or null when it has no day or no time. */
    fun dueAt(zone: ZoneId = ZoneId.systemDefault()): Instant? {
        val day = due?.atZone(zone)?.toLocalDate() ?: return null
        return dueTime?.let { day.atTime(it).atZone(zone).toInstant() }
    }

    companion object {
        fun from(j: JsonObject) = Task(
            id = j.str("id"),
            title = j.str("title"),
            notes = j.str("notes"),
            completed = j.bool("completed"),
            due = j.date("due"),
            priority = runCatching { Priority.valueOf(j.str("priority")) }.getOrDefault(Priority.medium),
            project = j.optStr("project"),
            subject = j.optStr("subject"),
            subtasks = Subtask.listFrom(j.arr("subtasks")),
            recurrence = RecurrenceRule.from(j.obj("recurrence")),
            dueTime = Lesson.parseTime(j.str("dueTime")),
            reminders = j.arr("reminders")?.mapNotNull { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() } ?: emptyList(),
        )

        /** Spec: due dates are date-only, stored at local noon so they land on the same day nearby. */
        fun dueAtNoon(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Instant =
            day.atTime(LocalTime.NOON).atZone(zone).toInstant()
    }
}

enum class Frequency { none, daily, weekly, monthly }

data class RecurrenceRule(val frequency: Frequency = Frequency.none, val interval: Int = 1, val endDate: Instant? = null) {
    fun toJson(): JsonObject? = if (frequency == Frequency.none) null
    else jsonOf("frequency" to frequency.name, "interval" to interval, "endDate" to endDate?.toString())

    companion object {
        fun from(j: JsonObject?): RecurrenceRule? {
            if (j == null) return null
            val f = runCatching { Frequency.valueOf(j.str("frequency")) }.getOrDefault(Frequency.none)
            return RecurrenceRule(f, maxOf(1, j.int("interval") ?: 1), j.date("endDate"))
        }
    }
}

data class CalendarEvent(
    val id: String,
    val title: String,
    val description: String,
    val start: Instant,
    val end: Instant,
    val allDay: Boolean,
    val recurrence: RecurrenceRule?,
    val reminders: List<Int>,
    val project: String?,
    val timezone: String?,
    /** Skipped occurrence days, "yyyy-MM-dd". */
    val exceptions: Set<String>,
) {
    companion object {
        fun from(j: JsonObject): CalendarEvent? {
            val start = j.date("start") ?: return null
            val end = j.date("end") ?: start
            return CalendarEvent(
                id = j.str("id"),
                title = j.str("title"),
                description = j.str("description"),
                start = start,
                end = end,
                allDay = j.bool("allDay"),
                recurrence = RecurrenceRule.from(j.obj("recurrence")),
                reminders = j.arr("reminders")?.mapNotNull { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() } ?: emptyList(),
                project = j.optStr("project"),
                timezone = j.optStr("timezone"),
                exceptions = j.arr("exceptions")?.mapNotNull { it.asStringOrNull() }?.toSet() ?: emptySet(),
            )
        }
    }
}

data class DriveFile(
    val id: String,
    val name: String,
    val folderPath: String,
    /** Name PocketBase gave the stored file (empty until the upload reached the server). */
    val storedName: String,
    val size: Long?,
    val collectionId: String,
    /** Hex SHA-256 of the bytes (photo and folder backup use it to skip duplicates). Empty when unknown. */
    val sha256: String = "",
    /** When a backed-up photo or video was taken. */
    val takenAt: Instant? = null,
    /** Device that backed it up ("Galaxy S25", "MacBook"); empty for normal uploads. */
    val source: String = "",
    val created: Instant? = null,
) {
    val isImage: Boolean get() = name.substringAfterLast('.', "").lowercase() in DriveKinds.IMAGE
    val isVideo: Boolean get() = name.substringAfterLast('.', "").lowercase() in DriveKinds.VIDEO

    companion object {
        fun from(j: JsonObject) = DriveFile(
            id = j.str("id"),
            name = j.str("name"),
            folderPath = j.optStr("folderPath") ?: "/",
            storedName = j.str("file"),
            size = j.long("size"),
            collectionId = j.str("collectionId"),
            sha256 = j.str("sha256"),
            takenAt = j.date("takenAt"),
            source = j.str("source"),
            created = j.date("created"),
        )
    }
}

object DriveKinds {
    val IMAGE = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif", "dng")
    val VIDEO = setOf("mp4", "mov", "m4v", "3gp", "webm", "mkv")
    /** Extensions PocketBase can make thumbnails of (?thumb=320x320). */
    val THUMBABLE = setOf("jpg", "jpeg", "png", "gif", "webp")
}

/** One checklist item inside a task. Stored as a JSON array in the task's `subtasks` field. */
data class Subtask(val id: String, val title: String, val done: Boolean) {
    fun toJson(): JsonObject = jsonOf("id" to id, "title" to title, "done" to done)

    companion object {
        fun new(title: String) = Subtask(StormId.make(), title, false)

        fun listFrom(a: JsonArray?): List<Subtask> = a?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val title = o.str("title")
            if (title.isBlank()) null else Subtask(o.optStr("id") ?: StormId.make(), title, o.bool("done"))
        } ?: emptyList()

        fun toJson(list: List<Subtask>): JsonArray = JsonArray(list.map { it.toJson() })
    }
}

/** A school subject (timetable). */
data class Subject(val id: String, val name: String, val color: String, val teacher: String, val room: String) {
    companion object {
        fun from(j: JsonObject) = Subject(
            id = j.str("id"), name = j.str("name"), color = j.optStr("color") ?: "#4c57ae",
            teacher = j.str("teacher"), room = j.str("room"),
        )
    }
}

/** One weekly lesson: [weekday] at local wall-clock [start]..[end]. [room] overrides the subject's room. */
data class Lesson(val id: String, val subject: String, val weekday: DayOfWeek, val start: LocalTime, val end: LocalTime, val room: String) {
    companion object {
        fun from(j: JsonObject): Lesson? {
            val day = j.int("weekday")?.takeIf { it in 1..7 } ?: return null
            val start = parseTime(j.str("start")) ?: return null
            val end = parseTime(j.str("end"))?.takeIf { it > start } ?: start.plusMinutes(45)
            return Lesson(j.str("id"), j.str("subject"), DayOfWeek.of(day), start, end, j.str("room"))
        }

        fun parseTime(s: String): LocalTime? = runCatching { LocalTime.parse(s.trim().padStart(5, '0')) }.getOrNull()
        fun formatTime(t: LocalTime): String = "%02d:%02d".format(t.hour, t.minute)
    }
}
