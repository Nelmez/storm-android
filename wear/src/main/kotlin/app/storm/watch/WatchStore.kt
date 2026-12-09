package app.storm.watch

import android.content.Context
import app.storm.core.WatchSnapshot
import app.storm.core.WatchSync
import app.storm.core.WatchTask
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A tick made on the watch. Kept until the phone's data agrees, so the list never jumps back. */
data class LocalTick(val task: WatchTask, val completed: Boolean, val at: Long)

data class WatchState(val snapshot: WatchSnapshot? = null, val ticks: Map<String, LocalTick> = emptyMap())

/** The watch's only storage: the last snapshot from the phone (a file) plus local ticks (a small JSON file). */
object WatchStore {
    private val _state = MutableStateFlow(WatchState())
    val state: StateFlow<WatchState> = _state
    private var loaded = false

    /** Ticks stay visible in "Done" this long. */
    const val KEEP_TICKS_MS = 12 * 60 * 60 * 1000L

    @Synchronized
    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val dir = context.applicationContext.filesDir
        val snap = File(dir, SNAPSHOT_FILE).takeIf { it.exists() }?.readBytes()?.let(WatchSync::decode)
        val ticks = runCatching { File(dir, TICKS_FILE).takeIf { it.exists() }?.readText()?.let(::parseTicks) }.getOrNull()
        _state.value = WatchState(snap, ticks ?: emptyMap())
    }

    /** Stores a snapshot from the phone. Returns false when it is older than the one we have. */
    @Synchronized
    fun saveSnapshot(context: Context, bytes: ByteArray): Boolean {
        init(context)
        val snap = WatchSync.decode(bytes) ?: return false
        val current = _state.value.snapshot
        if (current != null && current.generatedAt > snap.generatedAt) return false
        val dir = context.applicationContext.filesDir
        File(dir, "$SNAPSHOT_FILE.tmp").apply { writeBytes(bytes); renameTo(File(dir, SNAPSHOT_FILE)) }
        val ticks = prune(_state.value.ticks, snap, System.currentTimeMillis())
        _state.value = WatchState(snap, ticks)
        writeTicks(context, ticks)
        return true
    }

    @Synchronized
    fun tick(context: Context, task: WatchTask, completed: Boolean) {
        init(context)
        val ticks = _state.value.ticks + (task.id to LocalTick(task, completed, System.currentTimeMillis()))
        _state.value = _state.value.copy(ticks = ticks)
        writeTicks(context, ticks)
    }

    /** Drops ticks the phone has caught up with, and old ones. */
    fun prune(ticks: Map<String, LocalTick>, snap: WatchSnapshot, now: Long): Map<String, LocalTick> {
        val open = snap.tasks.map { it.id }.toSet()
        return ticks.filterValues { t ->
            val age = now - t.at
            when {
                age > KEEP_TICKS_MS -> false
                // Unticked on the watch and the phone lists it as open again: done.
                !t.completed && t.task.id in open -> false
                else -> true
            }
        }
    }

    private fun writeTicks(context: Context, ticks: Map<String, LocalTick>) {
        val arr = JSONArray()
        ticks.values.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.task.id); put("title", t.task.title); put("due", t.task.due ?: JSONObject.NULL)
                put("priority", t.task.priority); put("project", t.task.project ?: JSONObject.NULL)
                put("color", t.task.color ?: JSONObject.NULL); put("completed", t.completed); put("at", t.at)
            })
        }
        File(context.applicationContext.filesDir, TICKS_FILE).writeText(arr.toString())
    }

    private fun parseTicks(text: String): Map<String, LocalTick> {
        val arr = JSONArray(text)
        return (0 until arr.length()).associate { i ->
            val o = arr.getJSONObject(i)
            val task = WatchTask(
                id = o.getString("id"), title = o.getString("title"),
                due = if (o.isNull("due")) null else o.getLong("due"),
                priority = o.optString("priority", "medium"),
                project = if (o.isNull("project")) null else o.getString("project"),
                color = if (o.isNull("color")) null else o.getString("color"),
            )
            task.id to LocalTick(task, o.getBoolean("completed"), o.getLong("at"))
        }
    }

    private const val SNAPSHOT_FILE = "snapshot.json"
    private const val TICKS_FILE = "ticks.json"
}
