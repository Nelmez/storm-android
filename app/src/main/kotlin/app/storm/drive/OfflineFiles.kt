package app.storm.drive

import android.content.Context
import app.storm.core.DriveFile
import app.storm.core.DrivePlans
import app.storm.data.Repository
import app.storm.sync.SyncController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class OfflinePins(val files: Set<String> = emptySet(), val folders: Set<String> = emptySet())

/**
 * "Keep on this phone": pinned files (or every file in a pinned folder) are downloaded to
 * filesDir/offline/<recordId>/<storedName>, which Android never clears on its own, unlike the download cache.
 * Pins are per phone and not synced. Downloads happen whenever the file list changes or a sync round succeeds,
 * so a file pinned while the Mac is unreachable arrives as soon as it is.
 */
class OfflineFiles(
    private val context: Context,
    private val repo: Repository,
    private val sync: SyncController,
) {
    private val prefs = context.getSharedPreferences("storm-offline", Context.MODE_PRIVATE)
    private val root = File(context.filesDir, "offline")

    private val _pins = MutableStateFlow(read())
    val pins: StateFlow<OfflinePins> = _pins

    /** Record ids being downloaded right now, for a spinner in the file list. */
    private val _downloading = MutableStateFlow<Set<String>>(emptySet())
    val downloading: StateFlow<Set<String>> = _downloading

    /** Bumped after each reconcile so the UI re-checks which files are on the phone. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision

    /** Set by DriveFiles: a not-yet-uploaded local copy, which counts as being on the phone already. */
    var pendingCopy: (String) -> File? = { null }

    private fun read() = OfflinePins(
        prefs.getStringSet("files", emptySet())!!.toSet(),
        prefs.getStringSet("folders", emptySet())!!.toSet(),
    )

    private fun write(p: OfflinePins) {
        prefs.edit().putStringSet("files", p.files).putStringSet("folders", p.folders).apply()
        _pins.value = p
    }

    fun isPinned(file: DriveFile) = DrivePlans.isPinned(file, _pins.value.files, _pins.value.folders)
    fun isFolderPinned(path: String) = _pins.value.folders.any { DrivePlans.isInside(path, it) }

    fun setFilePinned(id: String, pinned: Boolean) =
        write(_pins.value.let { it.copy(files = if (pinned) it.files + id else it.files - id) })

    fun setFolderPinned(path: String, pinned: Boolean) = write(
        _pins.value.let { p ->
            // Unpinning a folder also unpins any parent that covered it, so the files really go.
            if (pinned) p.copy(folders = p.folders + path)
            else p.copy(folders = p.folders.filterNot { DrivePlans.isInside(path, it) || DrivePlans.isInside(it, path) }.toSet())
        },
    )

    /** The kept copy of [file], if it is downloaded. */
    fun copyOf(file: DriveFile): File? {
        if (file.storedName.isEmpty()) return null
        return File(File(root, file.id), safeName(file.storedName)).takeIf { it.exists() }
    }

    fun forget(id: String) { File(root, id).deleteRecursively() }

    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(
                repo.filesState,
                pins,
                sync.state.map { it.lastSuccess }.distinctUntilChanged(),
            ) { files, p, _ -> files to p }
                .conflate() // a long download finishes before the next check starts
                .collect { (files, p) -> reconcile(files, p) }
        }
    }

    private suspend fun reconcile(files: List<DriveFile>, p: OfflinePins) = withContext(Dispatchers.IO) {
        val wanted = DrivePlans.wantedOffline(files, p.files, p.folders)
        // Drop copies that are no longer pinned, or were replaced by a newer upload.
        root.listFiles()?.forEach { dir ->
            val stored = wanted[dir.name]
            if (stored == null || dir.listFiles()?.none { it.name == safeName(stored) } != false) dir.deleteRecursively()
        }
        val api = sync.api()
        for (f in files) {
            val stored = wanted[f.id] ?: continue
            val target = File(File(root, f.id), safeName(stored))
            if (target.exists()) continue
            // Bytes already on the phone (our own upload, or an earlier open): copy instead of downloading.
            val local = pendingCopy(f.id) ?: File(File(File(context.cacheDir, "drive"), f.id), safeName(stored)).takeIf { it.exists() }
            if (local != null) {
                target.parentFile!!.mkdirs()
                local.copyTo(target, overwrite = true)
                continue
            }
            if (api == null || f.collectionId.isEmpty()) continue
            _downloading.value = _downloading.value + f.id
            try {
                api.download(api.fileUrl(f.collectionId, f.id, stored), target)
            } catch (_: IOException) {
                break // Mac not reachable: try again after the next successful sync.
            } catch (_: Exception) {
                // Refused (file gone on the server): skip it, keep going.
            } finally {
                _downloading.value = _downloading.value - f.id
            }
        }
        _revision.value++
    }

    companion object {
        fun safeName(name: String) = name.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifEmpty { "file" }
    }
}
