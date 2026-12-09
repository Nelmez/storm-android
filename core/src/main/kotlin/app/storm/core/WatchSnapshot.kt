package app.storm.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the phone sends to the watch over the Wearable Data Layer. The watch never talks to the server:
 * the phone publishes this whenever its local database changes, and the watch sends back task ticks.
 * All times are epoch milliseconds; the watch formats them in its own zone.
 */
@Serializable
data class WatchTask(
    val id: String,
    val title: String,
    val due: Long? = null,
    val priority: String = "medium",
    val project: String? = null,
    val color: String? = null,
)

@Serializable
data class WatchEvent(
    /** Occurrence key (event id + start), unique even for repeating events. */
    val key: String,
    val title: String,
    val start: Long,
    val end: Long,
    val allDay: Boolean = false,
    val color: String? = null,
)

@Serializable
data class WatchSnapshot(
    val generatedAt: Long,
    /** The phone app's versionCode, so the watch can say when it is older than the phone. */
    val phoneVersion: Int = 0,
    val signedIn: Boolean = true,
    /** Open tasks only, most urgent first. */
    val tasks: List<WatchTask> = emptyList(),
    /** Event occurrences from the start of today for [WatchSync.EVENT_DAYS] days, sorted by start. */
    val events: List<WatchEvent> = emptyList(),
)

object WatchSync {
    /** Data item the phone writes. */
    const val SNAPSHOT_PATH = "/storm/snapshot"
    /** Data items the watch writes, one per task: /storm/toggle/<taskId> with "completed" and "at". */
    const val TOGGLE_PREFIX = "/storm/toggle/"
    /** Message the watch sends to ask the phone to sync with the server and publish again. */
    const val REFRESH_PATH = "/storm/refresh"

    const val MAX_TASKS = 80
    const val EVENT_DAYS = 7L
    const val MAX_EVENTS = 80
    private const val MAX_TITLE = 120

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    fun encode(s: WatchSnapshot): ByteArray = json.encodeToString(WatchSnapshot.serializer(), s).toByteArray()
    fun decode(bytes: ByteArray): WatchSnapshot? =
        runCatching { json.decodeFromString(WatchSnapshot.serializer(), bytes.decodeToString()) }.getOrNull()

    private val priorityRank = mapOf(Priority.high to 0, Priority.medium to 1, Priority.low to 2)

    fun build(
        tasks: List<Task>,
        events: List<CalendarEvent>,
        projects: List<Project>,
        now: Instant,
        zone: ZoneId,
        phoneVersion: Int,
        signedIn: Boolean,
    ): WatchSnapshot {
        val byId = projects.associateBy { it.id }
        val open = tasks.filterNot { it.completed }
            .sortedWith(compareBy<Task>({ it.due == null }, { it.due }, { priorityRank[it.priority] }, { it.title.lowercase() }))
            .take(MAX_TASKS)
            .map { t ->
                val p = t.project?.let(byId::get)
                WatchTask(t.id, t.title.take(MAX_TITLE), t.due?.toEpochMilli(), t.priority.name, p?.name, p?.color)
            }
        val dayStart = LocalDate.ofInstant(now, zone).atStartOfDay(zone).toInstant()
        val rangeEnd = dayStart.atZone(zone).plusDays(EVENT_DAYS).toInstant()
        val occ = Recurrence.expand(events, dayStart, rangeEnd, zone)
            .filter { it.start.isBefore(rangeEnd) }
            .take(MAX_EVENTS)
            .map { o ->
                val p = o.event.project?.let(byId::get)
                WatchEvent(o.key, o.event.title.take(MAX_TITLE), o.start.toEpochMilli(), o.end.toEpochMilli(), o.event.allDay, p?.color)
            }
        return WatchSnapshot(now.toEpochMilli(), phoneVersion, signedIn, open, occ)
    }
}
