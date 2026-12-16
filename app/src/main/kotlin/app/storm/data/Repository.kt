package app.storm.data

import app.storm.core.CalendarEvent
import app.storm.core.Collections
import app.storm.core.DriveFile
import app.storm.core.Folder
import app.storm.core.Lesson
import app.storm.core.Subject
import app.storm.core.Project
import app.storm.core.Task
import app.storm.core.TaskRepeat
import app.storm.core.jsonOf
import java.time.LocalDate
import app.storm.core.isDeleted
import app.storm.sync.SyncController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import app.storm.core.str
import kotlinx.serialization.json.JsonObject

/** What the screens read and write. Reads come only from the local database (local-first). */
class Repository(private val dao: StormDao, private val sync: SyncController, scope: CoroutineScope) {

    private fun live(collection: String): Flow<List<JsonObject>> =
        dao.observe(collection).map { rows -> rows.map { RoomLocalStore.parse(it.json) }.filterNot { it.isDeleted() } }

    val projects: Flow<List<Project>> = live(Collections.PROJECTS).map { l -> l.map(Project::from).sortedBy { it.name.lowercase() } }
    val tasks: Flow<List<Task>> = live(Collections.TASKS).map { l -> l.map(Task::from) }
    val events: Flow<List<CalendarEvent>> = live(Collections.EVENTS).map { l -> l.mapNotNull(CalendarEvent::from) }
    val folders: Flow<List<Folder>> = live(Collections.FOLDERS).map { l -> l.map(Folder::from) }
    val files: Flow<List<DriveFile>> = live(Collections.FILES).map { l -> l.map(DriveFile::from) }
    val subjects: Flow<List<Subject>> = live(Collections.SUBJECTS).map { l -> l.map(Subject::from).sortedBy { it.name.lowercase() } }
    val lessons: Flow<List<Lesson>> = live(Collections.LESSONS).map { l -> l.mapNotNull(Lesson::from) }

    /** Ids of records with unsent changes, so the UI can mark them "waiting to sync". */
    val pendingIds: Flow<Set<String>> = dao.observeOutbox().map { ops -> ops.map { it.recordId }.toSet() }
    val pendingCount: Flow<Int> = dao.observeOutbox().map { it.size }

    // Hot copies for the screens: kept up to date in the background, so switching tabs shows data on the
    // first frame instead of re-querying and flashing an empty list. Other code keeps using the cold flows above.
    val tasksState: StateFlow<List<Task>> = tasks.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val eventsState: StateFlow<List<CalendarEvent>> = events.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val projectsState: StateFlow<List<Project>> = projects.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val foldersState: StateFlow<List<Folder>> = folders.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val filesState: StateFlow<List<DriveFile>> = files.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val subjectsState: StateFlow<List<Subject>> = subjects.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val lessonsState: StateFlow<List<Lesson>> = lessons.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val pendingIdsState: StateFlow<Set<String>> = pendingIds.stateIn(scope, SharingStarted.Eagerly, emptySet())
    val pendingCountState: StateFlow<Int> = pendingCount.stateIn(scope, SharingStarted.Eagerly, 0)

    /** Every id in [collection], deleted ones included (a deleted record's id can't be created again). */
    suspend fun allIds(collection: String): Set<String> =
        dao.observe(collection).first().map { RoomLocalStore.parse(it.json).str("id") }.toSet()

    suspend fun create(collection: String, fields: JsonObject, filePath: String? = null, id: String? = null): String {
        val newId = if (id == null) sync.engine.create(collection, fields, filePath)
        else sync.engine.create(collection, fields, filePath, id)
        sync.requestSync()
        return newId
    }

    suspend fun update(collection: String, id: String, changes: JsonObject) {
        if (changes.isEmpty()) return
        sync.engine.update(collection, id, changes)
        sync.requestSync()
    }

    /**
     * Ticks a task on or off. Every tick goes through here (list, widget, notification, watch) so a
     * repeating task always makes its next one: the done task loses its rule and the next is created.
     */
    suspend fun setTaskDone(id: String, done: Boolean) {
        val task = tasks.first().firstOrNull { it.id == id }
        val next = if (done && task != null && !task.completed && task.repeats) TaskRepeat.nextTask(task, LocalDate.now()) else null
        if (task != null && done && task.repeats) {
            update(Collections.TASKS, id, jsonOf("completed" to true, "recurrence" to null))
        } else {
            update(Collections.TASKS, id, jsonOf("completed" to done))
        }
        if (next != null) create(Collections.TASKS, next)
    }

    suspend fun delete(collection: String, id: String) {
        sync.engine.delete(collection, id)
        sync.requestSync()
    }
}
