package app.storm.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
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

    /** Pull order from SYNC-SPEC.md. */
    val SYNCED = listOf(PROJECTS, FOLDERS, TASKS, EVENTS, FILES)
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
) {
    companion object {
        fun from(j: JsonObject) = Task(
            id = j.str("id"),
            title = j.str("title"),
            notes = j.str("notes"),
            completed = j.bool("completed"),
            due = j.date("due"),
            priority = runCatching { Priority.valueOf(j.str("priority")) }.getOrDefault(Priority.medium),
            project = j.optStr("project"),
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
