package app.storm.drive

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.storm.StormApp
import app.storm.core.ApiException
import app.storm.core.Collections
import app.storm.core.DrivePlans
import app.storm.core.PbDate
import app.storm.core.StormId
import app.storm.core.SyncEngine
import app.storm.core.jsonOf
import app.storm.data.Repository
import app.storm.sync.SyncController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Photo backup settings (this phone only). */
data class BackupPrefs(
    val enabled: Boolean = false,
    val videos: Boolean = true,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val screenshots: Boolean = false,
    /** Only photos added after this moment (epoch seconds); 0 = everything on the phone. */
    val since: Long = 0,
)

/** What the Photos screen shows about backup. */
data class BackupStatus(
    val running: Boolean = false,
    /** Progress of the current run. */
    val done: Int = 0,
    val total: Int = 0,
    /** Photos/videos on the phone that backup covers, and how many of them are in Drive. */
    val onPhone: Int = 0,
    val backedUp: Int = 0,
    val failed: Int = 0,
    val lastRun: Instant? = null,
    val message: String = "",
)

/** One photo or video in the phone's gallery. */
data class MediaItem(
    val mediaId: Long,
    val uri: Uri,
    val name: String,
    val size: Long,
    val mime: String,
    val takenAt: Instant,
    val modified: Long,
    val video: Boolean,
)

/**
 * Backs up the phone's camera photos (and optionally videos and screenshots) into Drive, under
 * /Photos/<year>/<month>, on the Mac's PocketBase server.
 *
 *  - Runs in WorkManager: hourly, plus soon after a new photo appears, only on Wi-Fi / while charging if asked.
 *  - Streams each photo straight from the gallery (no temporary copy), with its original location data.
 *  - Skips duplicates: a local ledger of what this phone already sent, plus the sha256 of every file in Drive
 *    (so reinstalling the app, or a photo that is already in Drive from elsewhere, is not uploaded twice).
 *  - Never deletes anything from the phone, and deleting a photo on the phone keeps the backup.
 */
class PhotoBackup(
    private val context: Context,
    private val repo: Repository,
    private val sync: SyncController,
) {
    private val prefs = context.getSharedPreferences("storm-backup", Context.MODE_PRIVATE)
    private val ledger = Ledger(context)
    private val runLock = Mutex()

    private val _prefs = MutableStateFlow(readPrefs())
    val settings: StateFlow<BackupPrefs> = _prefs

    private val _status = MutableStateFlow(
        BackupStatus(
            lastRun = prefs.getLong("lastRun", 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
            message = prefs.getString("lastMessage", "") ?: "",
        ),
    )
    val status: StateFlow<BackupStatus> = _status

    private fun readPrefs() = BackupPrefs(
        enabled = prefs.getBoolean("enabled", false),
        videos = prefs.getBoolean("videos", true),
        wifiOnly = prefs.getBoolean("wifiOnly", true),
        chargingOnly = prefs.getBoolean("chargingOnly", false),
        screenshots = prefs.getBoolean("screenshots", false),
        since = prefs.getLong("since", 0),
    )

    fun save(value: BackupPrefs) {
        prefs.edit().putBoolean("enabled", value.enabled).putBoolean("videos", value.videos)
            .putBoolean("wifiOnly", value.wifiOnly).putBoolean("chargingOnly", value.chargingOnly)
            .putBoolean("screenshots", value.screenshots).putLong("since", value.since).apply()
        _prefs.value = value
        schedule()
    }

    /** Mapping record id -> gallery id, so the Photos grid can show this phone's own thumbnails offline. */
    fun mediaIdFor(recordId: String): Long? = ledger.mediaIdFor(recordId)

    // ---------- Permissions ----------

    fun permissionsToAsk(p: BackupPrefs = _prefs.value): Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.READ_MEDIA_IMAGES)
            if (p.videos) add(Manifest.permission.READ_MEDIA_VIDEO)
            if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        } else {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        // Without this Android strips the GPS position from photos it hands to apps.
        if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }.toTypedArray()

    private fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    /** Full gallery access. On Android 14 the person may have shared only some photos. */
    fun hasFullAccess(): Boolean = if (Build.VERSION.SDK_INT >= 33) granted(Manifest.permission.READ_MEDIA_IMAGES)
    else granted(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun hasPartialAccess(): Boolean = Build.VERSION.SDK_INT >= 34 && !hasFullAccess() &&
        granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

    // ---------- Scheduling ----------

    private fun constraints(p: BackupPrefs) = Constraints.Builder()
        .setRequiredNetworkType(if (p.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresCharging(p.chargingOnly)
        .setRequiresBatteryNotLow(true)
        .build()

    fun schedule() {
        val wm = WorkManager.getInstance(context)
        val p = _prefs.value
        if (!p.enabled) {
            wm.cancelUniqueWork(PERIODIC); wm.cancelUniqueWork(NEW_PHOTO)
            return
        }
        wm.enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<PhotoBackupWorker>(1, TimeUnit.HOURS).setConstraints(constraints(p)).build(),
        )
        watchForNewPhotos()
    }

    /** One-shot work that fires a minute after a new photo lands in the gallery (re-armed after every run). */
    fun watchForNewPhotos() {
        val p = _prefs.value
        if (!p.enabled) return
        val c = Constraints.Builder()
            .setRequiredNetworkType(if (p.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(p.chargingOnly)
            .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
            .addContentUriTrigger(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
            .setTriggerContentUpdateDelay(30, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(2, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            NEW_PHOTO, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<PhotoBackupWorker>().setConstraints(c).build(),
        )
    }

    /** "Back up now": runs as soon as the network allows, ignoring the charging rule. */
    fun runSoon() {
        val p = _prefs.value
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<PhotoBackupWorker>().addTag(MANUAL_TAG)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(if (p.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
                .build(),
        )
        _status.value = _status.value.copy(message = if (p.wifiOnly && !onWifi()) "Waiting for Wi-Fi" else "Starting…")
    }

    // ---------- Gallery ----------

    private fun scan(p: BackupPrefs): List<MediaItem> {
        val out = mutableListOf<MediaItem>()
        out += query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, p, video = false)
        if (p.videos) out += query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, p, video = true)
        return out.sortedByDescending { it.takenAt }
    }

    private fun query(base: Uri, p: BackupPrefs, video: Boolean): List<MediaItem> {
        val cols = mutableListOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.DATE_MODIFIED,
            "datetaken",
        )
        // Camera = DCIM (Samsung keeps screenshots in DCIM/Screenshots, others in Pictures/Screenshots).
        val pathCol = if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        cols += pathCol
        val where = StringBuilder()
        val args = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 29) {
            where.append("(($pathCol LIKE 'DCIM/%' AND $pathCol NOT LIKE '%Screenshots%')")
            if (p.screenshots) where.append(" OR $pathCol LIKE '%Screenshots%'")
            where.append(")")
        } else {
            where.append("(($pathCol LIKE '%/DCIM/%' AND $pathCol NOT LIKE '%Screenshots%')")
            if (p.screenshots) where.append(" OR $pathCol LIKE '%/Screenshots/%'")
            where.append(")")
        }
        if (p.since > 0) { where.append(" AND ${MediaStore.MediaColumns.DATE_ADDED} >= ?"); args += p.since.toString() }
        if (Build.VERSION.SDK_INT >= 30) where.append(" AND ${MediaStore.MediaColumns.IS_PENDING} = 0 AND ${MediaStore.MediaColumns.IS_TRASHED} = 0")

        val out = mutableListOf<MediaItem>()
        context.contentResolver.query(base, cols.toTypedArray(), where.toString(), args.toTypedArray(), null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val iName = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val iSize = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val iMime = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val iModified = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val iTaken = c.getColumnIndex("datetaken")
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val taken = if (iTaken >= 0 && !c.isNull(iTaken) && c.getLong(iTaken) > 0) Instant.ofEpochMilli(c.getLong(iTaken))
                else Instant.ofEpochSecond(c.getLong(iAdded))
                out += MediaItem(
                    mediaId = id,
                    uri = ContentUris.withAppendedId(base, id),
                    name = c.getString(iName) ?: "$id",
                    size = c.getLong(iSize),
                    mime = c.getString(iMime) ?: SyncEngine.guessMime(c.getString(iName) ?: ""),
                    takenAt = taken,
                    modified = c.getLong(iModified),
                    video = video,
                )
            }
        }
        return out
    }

    /** Counts for the Photos screen (cheap: no hashing). */
    suspend fun refreshCounts() = withContext(Dispatchers.IO) {
        val p = _prefs.value
        if (!hasFullAccess() && !hasPartialAccess()) return@withContext
        val items = runCatching { scan(p) }.getOrDefault(emptyList())
        val done = ledger.doneIds()
        _status.value = _status.value.copy(onPhone = items.size, backedUp = items.count { it.mediaId in done })
    }

    /** Size of everything already on the phone, for "include existing photos" when turning backup on. */
    suspend fun existingSummary(videos: Boolean): Pair<Int, Long> = withContext(Dispatchers.IO) {
        if (!hasFullAccess() && !hasPartialAccess()) return@withContext 0 to 0L
        val items = runCatching { scan(BackupPrefs(videos = videos)) }.getOrDefault(emptyList())
        items.size to items.sumOf { it.size }
    }

    // ---------- The run ----------

    private fun onWifi(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        // Tailscale is a VPN: its capabilities include the network underneath (Wi-Fi or mobile).
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return true
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return false
        return !cm.isActiveNetworkMetered
    }

    private fun charging(): Boolean = context.getSystemService(BatteryManager::class.java).isCharging

    private fun deviceName(): String =
        android.provider.Settings.Global.getString(context.contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: Build.MODEL

    private fun finish(message: String) {
        val now = Instant.now()
        prefs.edit().putLong("lastRun", now.toEpochMilli()).putString("lastMessage", message).apply()
        _status.value = _status.value.copy(running = false, lastRun = now, message = message)
    }

    /**
     * One backup pass. Returns true when it should be retried later (Mac unreachable).
     * [keepGoing] turns false when WorkManager stops the job (Wi-Fi lost, charger unplugged).
     */
    suspend fun run(manual: Boolean, keepGoing: () -> Boolean): Boolean = runLock.withLockOrSkip {
        val p = _prefs.value
        if (!p.enabled) return@withLockOrSkip false
        if (!hasFullAccess() && !hasPartialAccess()) { finish("Storm needs access to your photos. Open Photos in Drive to allow it."); return@withLockOrSkip false }
        if (p.wifiOnly && !onWifi()) { finish("Waiting for Wi-Fi"); return@withLockOrSkip false }
        if (p.chargingOnly && !manual && !charging()) { finish("Waiting for the charger"); return@withLockOrSkip false }
        val api = sync.api() ?: run { finish("Sign in to back up photos"); return@withLockOrSkip false }

        withContext(Dispatchers.IO) {
            val items = scan(p)
            val done = ledger.doneIds()
            val todo = items.filter { it.mediaId !in done }
            _status.value = _status.value.copy(running = true, done = 0, total = todo.size, onPhone = items.size, backedUp = items.size - todo.size, message = "")
            if (todo.isEmpty()) { finish("Everything is backed up"); return@withContext false }

            val files = repo.filesState.value
            val hashes = files.mapNotNull { f -> f.sha256.takeIf { it.isNotEmpty() }?.let { it to f.id } }.toMap().toMutableMap()
            val names = files.associate { "${it.folderPath}/${it.name}" to it.id }.toMutableMap()
            val source = deviceName()
            var sent = 0
            var failed = 0

            for ((i, item) in todo.withIndex()) {
                if (!keepGoing()) { finish("Paused. It carries on when Wi-Fi/charging allow."); return@withContext false }
                _status.value = _status.value.copy(done = i, message = "Backing up ${i + 1} of ${todo.size}")
                if (item.size > DrivePlans.MAX_UPLOAD_BYTES) { ledger.put(item, "", "", failed = true); failed++; continue }
                val folder = DrivePlans.photoFolder(item.takenAt)
                try {
                    val sha = sha256(item) ?: continue // vanished from the gallery meanwhile
                    val existing = hashes[sha] ?: names["$folder/${item.name}"]
                    if (existing != null) {
                        ledger.put(item, existing, sha)
                        _status.value = _status.value.copy(backedUp = _status.value.backedUp + 1)
                        continue
                    }
                    val id = StormId.make()
                    val body = jsonOf(
                        "id" to id, "name" to item.name, "folderPath" to folder, "size" to item.size,
                        "sha256" to sha, "takenAt" to PbDate.format(item.takenAt), "source" to source,
                    )
                    api.createStreaming(Collections.FILES, body, item.name, item.mime, item.size) { open(item) }
                    ledger.put(item, id, sha)
                    hashes[sha] = id; names["$folder/${item.name}"] = id
                    sent++
                } catch (e: IOException) {
                    finish(if (sent > 0) "Backed up $sent, then lost the connection to your Mac. It carries on later."
                    else "Can't reach your Mac right now. It tries again later.")
                    if (sent > 0) sync.requestSync(0)
                    return@withContext true
                } catch (e: ApiException) {
                    if (e.status == 401 || e.status == 403) { finish("Sign in again to back up photos"); return@withContext false }
                    ledger.put(item, "", "", failed = true); failed++
                }
                _status.value = _status.value.copy(backedUp = _status.value.backedUp + 1)
            }
            if (sent > 0) sync.requestSync(0)
            _status.value = _status.value.copy(failed = ledger.failedCount())
            finish(
                buildString {
                    append(if (sent == 0) "Everything is backed up" else "Backed up $sent new ${if (sent == 1) "item" else "items"}")
                    if (failed > 0) append(" · $failed couldn't be sent (too big or refused)")
                },
            )
            false
        }
    } ?: false

    private fun open(item: MediaItem) = run {
        // Ask for the original file so the photo keeps its location (needs ACCESS_MEDIA_LOCATION).
        val uri = if (Build.VERSION.SDK_INT >= 29 && granted(Manifest.permission.ACCESS_MEDIA_LOCATION))
            runCatching { MediaStore.setRequireOriginal(item.uri) }.getOrDefault(item.uri) else item.uri
        context.contentResolver.openInputStream(uri) ?: throw IOException("Can't read ${item.name}")
    }

    private fun sha256(item: MediaItem): String? {
        val md = MessageDigest.getInstance("SHA-256")
        try {
            open(item).use { input ->
                val buf = ByteArray(256 * 1024)
                while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
            }
        } catch (_: java.io.FileNotFoundException) { return null }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun <T> Mutex.withLockOrSkip(block: suspend () -> T): T? {
        if (!tryLock()) return null
        try { return block() } finally { unlock() }
    }

    companion object {
        const val PERIODIC = "storm-photo-backup"
        const val NEW_PHOTO = "storm-photo-backup-new"
        const val NOW = "storm-photo-backup-now"
        const val MANUAL_TAG = "storm-photo-backup-manual"
    }
}

/** What this phone already backed up: gallery id -> Drive record (or a failure, so it isn't retried every hour). */
private class Ledger(context: Context) : SQLiteOpenHelper(context, "photo-backup.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE backed (media_id INTEGER PRIMARY KEY, record_id TEXT NOT NULL, sha256 TEXT NOT NULL, size INTEGER, modified INTEGER, failed INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX backed_record ON backed(record_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun doneIds(): Set<Long> = readableDatabase.rawQuery("SELECT media_id FROM backed", null).use { c ->
        buildSet { while (c.moveToNext()) add(c.getLong(0)) }
    }

    fun failedCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM backed WHERE failed = 1", null).use { c ->
        if (c.moveToFirst()) c.getInt(0) else 0
    }

    fun mediaIdFor(recordId: String): Long? =
        readableDatabase.rawQuery("SELECT media_id FROM backed WHERE record_id = ? LIMIT 1", arrayOf(recordId)).use { c ->
            if (c.moveToFirst()) c.getLong(0) else null
        }

    fun put(item: MediaItem, recordId: String, sha: String, failed: Boolean = false) {
        writableDatabase.execSQL(
            "INSERT OR REPLACE INTO backed(media_id, record_id, sha256, size, modified, failed) VALUES (?, ?, ?, ?, ?, ?)",
            arrayOf<Any>(item.mediaId, recordId, sha, item.size, item.modified, if (failed) 1 else 0),
        )
    }
}

class PhotoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val backup = (applicationContext as StormApp).container.photoBackup
        val manual = PhotoBackup.MANUAL_TAG in tags
        val retry = backup.run(manual = manual) { !isStopped }
        backup.watchForNewPhotos() // content-trigger work fires once; arm it again
        return if (retry) Result.retry() else Result.success()
    }
}
