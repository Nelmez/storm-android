package app.storm.data

import app.storm.core.CalendarEvent
import app.storm.core.Collections
import app.storm.core.DriveFile
import app.storm.core.Folder
import app.storm.core.Project
import app.storm.core.Task
import app.storm.core.isDeleted
import app.storm.sync.SyncController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject

/** What the screens read and write. Reads come only from the local database (local-first). */
class Repository(private val dao: StormDao, private val sync: SyncController) {

    private fun live(collection: String): Flow<List<JsonObject>> =
        dao.observe(collection).map { rows -> rows.map { RoomLocalStore.parse(it.json) }.filterNot { it.isDeleted() } }

    val projects: Flow<List<Project>> = live(Collections.PROJECTS).map { l -> l.map(Project::from).sortedBy { it.name.lowercase() } }
    val tasks: Flow<List<Task>> = live(Collections.TASKS).map { l -> l.map(Task::from) }
    val events: Flow<List<CalendarEvent>> = live(Collections.EVENTS).map { l -> l.mapNotNull(CalendarEvent::from) }
    val folders: Flow<List<Folder>> = live(Collections.FOLDERS).map { l -> l.map(Folder::from) }
    val files: Flow<List<DriveFile>> = live(Collections.FILES).map { l -> l.map(DriveFile::from) }

    /** Ids of records with unsent changes, so the UI can mark them "waiting to sync". */
    val pendingIds: Flow<Set<String>> = dao.observeOutbox().map { ops -> ops.map { it.recordId }.toSet() }
    val pendingCount: Flow<Int> = dao.observeOutbox().map { it.size }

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

    suspend fun delete(collection: String, id: String) {
        sync.engine.delete(collection, id)
        sync.requestSync()
    }
}
