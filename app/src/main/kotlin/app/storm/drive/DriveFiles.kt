package app.storm.drive

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import app.storm.core.Collections
import app.storm.core.DriveFile
import app.storm.core.StormId
import app.storm.core.SyncEngine
import app.storm.core.jsonOf
import app.storm.data.Repository
import app.storm.sync.SyncController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Drive bytes on the phone (SYNC-SPEC.md "Files"):
 *  - new uploads are copied to filesDir/pending-uploads/<recordId>/<name> so they survive restarts and offline days;
 *  - downloads are cached in cacheDir/drive/<recordId>/<storedName> (Android may clear this when space runs low).
 */
class DriveFiles(
    private val context: Context,
    private val repo: Repository,
    private val sync: SyncController,
    val offline: OfflineFiles,
) {
    private val pendingRoot = File(context.filesDir, "pending-uploads")
    private val cacheRoot = File(context.cacheDir, "drive")

    init {
        offline.pendingCopy = { id -> File(pendingRoot, id).listFiles()?.firstOrNull() }
    }

    /** Copies a picked or shared file into Storm and queues the upload. */
    suspend fun import(uri: Uri, folderPath: String): String = withContext(Dispatchers.IO) {
        val name = displayName(uri) ?: "file"
        val id = StormId.make()
        val target = File(File(pendingRoot, id), safeName(name))
        target.parentFile!!.mkdirs()
        context.contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
        repo.create(
            Collections.FILES,
            jsonOf("name" to name, "folderPath" to folderPath, "size" to target.length()),
            filePath = target.path,
            id = id,
        )
    }

    /** A local copy of the file, downloading it first if needed. */
    suspend fun localCopy(file: DriveFile): File = withContext(Dispatchers.IO) {
        File(pendingRoot, file.id).listFiles()?.firstOrNull()?.let { return@withContext it }
        offline.copyOf(file)?.let { return@withContext it }
        val cached = File(File(cacheRoot, file.id), safeName(file.storedName.ifEmpty { file.name }))
        if (cached.exists()) return@withContext cached
        val api = sync.api() ?: error("Sign in to download files")
        if (file.storedName.isEmpty() || file.collectionId.isEmpty()) error("This file hasn't finished uploading from the other device yet")
        api.download(api.fileUrl(file.collectionId, file.id, file.storedName), cached)
        cached
    }

    fun isAvailableOffline(file: DriveFile): Boolean =
        File(pendingRoot, file.id).exists() || offline.copyOf(file) != null || File(File(cacheRoot, file.id), safeName(file.storedName.ifEmpty { file.name })).exists()

    /** An intent that opens the file in whichever app handles its type. */
    fun viewIntent(local: File, displayName: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", local)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, SyncEngine.guessMime(displayName))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Removes local bytes after the record is deleted. */
    fun forget(id: String) {
        File(pendingRoot, id).deleteRecursively()
        File(cacheRoot, id).deleteRecursively()
        offline.forget(id)
        offline.setFilePinned(id, false)
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment

    private fun safeName(name: String) = name.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifEmpty { "file" }
}
