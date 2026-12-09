package app.storm.drive

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import app.storm.core.DriveFile
import app.storm.core.DriveKinds
import app.storm.sync.SyncController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Small square previews for the Photos grid, cheapest source first:
 *  1. memory, then cacheDir/thumbs/<recordId>.jpg;
 *  2. this phone's own gallery thumbnail, for photos it backed up (works offline);
 *  3. bytes already on the phone (kept offline, cached, or waiting to upload);
 *  4. the server's 320x320 thumbnail (images only).
 */
class Thumbnails(
    private val context: Context,
    private val sync: SyncController,
    private val drive: DriveFiles,
    private val backup: PhotoBackup,
) {
    private val memory = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val dir = File(context.cacheDir, "thumbs")
    private val network = Semaphore(4)

    fun cached(file: DriveFile): Bitmap? = memory.get(key(file))

    private fun key(file: DriveFile) = file.id + ":" + file.storedName

    suspend fun load(file: DriveFile): Bitmap? = withContext(Dispatchers.IO) {
        val k = key(file)
        memory.get(k)?.let { return@withContext it }
        val disk = File(dir, "${file.id}-${file.storedName.hashCode()}.jpg")
        val bmp = (if (disk.exists()) BitmapFactory.decodeFile(disk.path) else null)
            ?: fromGallery(file)?.also { save(it, disk) }
            ?: fromLocalBytes(file)?.also { save(it, disk) }
            ?: fromServer(file, disk)
        bmp?.also { memory.put(k, it) }
    }

    private fun save(bmp: Bitmap, disk: File) = runCatching {
        disk.parentFile?.mkdirs()
        disk.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
    }

    private fun fromGallery(file: DriveFile): Bitmap? {
        val mediaId = backup.mediaIdFor(file.id) ?: return null
        val base = if (file.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = ContentUris.withAppendedId(base, mediaId)
        return runCatching {
            if (Build.VERSION.SDK_INT >= 29) context.contentResolver.loadThumbnail(uri, Size(SIZE, SIZE), null)
            else @Suppress("DEPRECATION") MediaStore.Images.Thumbnails.getThumbnail(context.contentResolver, mediaId, MediaStore.Images.Thumbnails.MINI_KIND, null)
        }.getOrNull()
    }

    private suspend fun fromLocalBytes(file: DriveFile): Bitmap? {
        if (!drive.isAvailableOffline(file)) return null
        val local = runCatching { drive.localCopy(file) }.getOrNull() ?: return null
        return runCatching {
            if (file.isVideo) {
                if (Build.VERSION.SDK_INT >= 29) ThumbnailUtils.createVideoThumbnail(local, Size(SIZE, SIZE), null) else null
            } else decodeSampled(local)
        }.getOrNull()
    }

    private suspend fun fromServer(file: DriveFile, disk: File): Bitmap? {
        if (file.name.substringAfterLast('.', "").lowercase() !in DriveKinds.THUMBABLE) return null
        if (file.storedName.isEmpty() || file.collectionId.isEmpty()) return null
        val api = sync.api() ?: return null
        return network.withPermit {
            runCatching {
                api.download(api.thumbUrl(file.collectionId, file.id, file.storedName), disk)
                // A server without the thumbnail setting sends the full photo: shrink it before keeping it.
                val bmp = decodeSampled(disk) ?: return@runCatching null
                if (disk.length() > 200_000) save(bmp, disk)
                bmp
            }.getOrNull()
        }
    }

    private fun decodeSampled(f: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= SIZE && bounds.outHeight / (sample * 2) >= SIZE) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return ThumbnailUtils.extractThumbnail(bmp, SIZE, SIZE)
    }

    companion object { const val SIZE = 320 }
}
