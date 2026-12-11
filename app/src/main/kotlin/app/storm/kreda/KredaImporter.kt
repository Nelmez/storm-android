package app.storm.kreda

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import app.storm.core.Collections
import app.storm.core.KredaImport
import app.storm.core.KredaLesson
import app.storm.core.jsonOf
import app.storm.core.plus
import kotlinx.serialization.json.JsonObject
import app.storm.data.Repository
import app.storm.ui.SubjectColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** What the timetable shows about the Kreda import on this phone. */
data class KredaState(
    val installed: Boolean = false,
    val enabled: Boolean = false,
    val allowed: Boolean = false,
    val lastImport: Instant? = null,
    /** When Kreda itself last downloaded the plan from eduVULCAN. */
    val kredaFetched: Instant? = null,
    val message: String? = null,
)

/**
 * Copies the lesson plan from Kreda (the eduVULCAN client on this phone) into Storm's weekly timetable. The
 * imported lessons then sync to the Mac like any others. Kreda shares its cached plan through a content provider
 * guarded by the runtime permission [PERMISSION], so the user approves it once.
 */
class KredaImporter(private val context: Context, private val repo: Repository) {
    private val prefs = context.getSharedPreferences("kreda", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<KredaState> = _state
    private val lock = Mutex()

    private fun read() = KredaState(
        installed = installed(),
        enabled = prefs.getBoolean("enabled", false),
        allowed = allowed(),
        lastImport = prefs.getLong("lastImport", 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        kredaFetched = prefs.getLong("kredaFetched", 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        message = prefs.getString("message", null),
    )

    fun refreshState() { _state.value = read() }

    /** A Kreda that shares its plan (1.3.0+): its provider is visible, or at least the app is. */
    private fun installed(): Boolean {
        val pm = context.packageManager
        if (runCatching { pm.resolveContentProvider(AUTHORITY, 0) }.getOrNull() != null) return true
        return permissionDefined()
    }

    /** Kreda 1.3.0+ defines the permission; older Kreda (or none) doesn't, and then there's nothing to ask for. */
    fun permissionDefined(): Boolean = runCatching { context.packageManager.getPermissionInfo(PERMISSION, 0) }.isSuccess
    fun allowed() = ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Turn the import on. [replaceManual]: the lessons typed in by hand are removed at the first import. */
    fun enable(replaceManual: Boolean) {
        prefs.edit().putBoolean("enabled", true).putBoolean("replaceManual", replaceManual).putLong("lastImport", 0).apply()
        refreshState()
    }

    /** Stops importing. What was imported stays and can be edited like any other lesson. */
    fun disable() {
        prefs.edit().putBoolean("enabled", false).remove("message").apply()
        refreshState()
    }

    /** Keeps the timetable current while Storm is running. The background sync also calls [importIfDue]. */
    fun start(scope: CoroutineScope) {
        scope.launch {
            while (isActive) {
                runCatching { importIfDue() }
                delay(15 * 60_000L)
            }
        }
    }

    suspend fun importIfDue() {
        val last = prefs.getLong("lastImport", 0)
        if (System.currentTimeMillis() - last < 30 * 60_000L) return
        importNow()
    }

    /** Reads Kreda's plan and writes the differences. Returns a short status for the screen. */
    suspend fun importNow(): String? = lock.withLock {
        if (!prefs.getBoolean("enabled", false)) return null
        val message = when {
            !installed() -> "Needs Kreda 1.3.0 or newer on this phone"
            !allowed() -> "Allow Storm to read Kreda's plan"
            else -> runCatching { apply() }.getOrElse { "Couldn't read Kreda's plan: ${it.message}" }
        }
        prefs.edit().putString("message", message).apply()
        refreshState()
        message
    }

    private suspend fun apply(): String {
        val (lessons, fetched) = withContext(Dispatchers.IO) { query() }
        if (lessons.isEmpty()) return "Kreda has no plan saved yet. Open Plan in Kreda once, then try again."
        val plan = KredaImport.plan(
            lessons, repo.subjects.first(), repo.lessons.first(), SubjectColors,
            replaceManual = prefs.getBoolean("replaceManual", false),
        )
        // An imported record you deleted earlier keeps its id, so it comes back through an update.
        suspend fun put(collection: String, list: List<Pair<String, JsonObject>>) {
            val known = repo.allIds(collection)
            list.forEach { (id, f) ->
                if (id in known) repo.update(collection, id, f + jsonOf("deleted" to "")) else repo.create(collection, f, id = id)
            }
        }
        put(Collections.SUBJECTS, plan.createSubjects)
        plan.updateSubjects.forEach { (id, f) -> repo.update(Collections.SUBJECTS, id, f) }
        put(Collections.LESSONS, plan.createLessons)
        plan.updateLessons.forEach { (id, f) -> repo.update(Collections.LESSONS, id, f) }
        plan.deleteLessons.forEach { repo.delete(Collections.LESSONS, it) }
        prefs.edit().putLong("lastImport", System.currentTimeMillis()).putBoolean("replaceManual", false)
            .putLong("kredaFetched", fetched).apply()
        val changed = plan.createLessons.size + plan.updateLessons.size + plan.deleteLessons.size
        return if (changed == 0) "Up to date with Kreda" else "Updated $changed lesson(s) from Kreda"
    }

    private fun query(): Pair<List<KredaLesson>, Long> {
        val out = mutableListOf<KredaLesson>()
        var fetched = 0L
        context.contentResolver.query(LESSONS_URI, null, null, null, null)?.use { c ->
            fun col(name: String) = c.getColumnIndexOrThrow(name)
            val date = col("date"); val pos = col("position"); val start = col("start"); val end = col("end")
            val subject = col("subject"); val room = col("room"); val teacher = col("teacher"); val status = col("status")
            val fetchedCol = c.getColumnIndex("fetched")
            while (c.moveToNext()) {
                val l = runCatching {
                    KredaLesson(
                        date = LocalDate.parse(c.getString(date)),
                        position = c.getInt(pos),
                        start = LocalTime.parse(c.getString(start)),
                        end = LocalTime.parse(c.getString(end)),
                        subject = c.getString(subject).orEmpty().ifBlank { return@runCatching null },
                        room = c.getString(room).orEmpty(),
                        teacher = c.getString(teacher).orEmpty(),
                        status = c.getString(status).orEmpty(),
                    )
                }.getOrNull() ?: continue
                out += l
                if (fetchedCol >= 0) fetched = maxOf(fetched, c.getLong(fetchedCol))
            }
        } ?: error("Kreda didn't answer")
        return out to fetched
    }

    companion object {
        const val KREDA_PACKAGE = "app.kreda"
        const val PERMISSION = "app.kreda.permission.READ_TIMETABLE"
        const val AUTHORITY = "app.kreda.timetable"
        val LESSONS_URI: Uri = Uri.parse("content://$AUTHORITY/lessons")
    }
}
