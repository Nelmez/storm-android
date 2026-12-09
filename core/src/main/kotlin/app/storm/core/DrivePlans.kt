package app.storm.core

import java.time.Instant
import java.time.ZoneId

/**
 * Pure rules for Storm Drive's "keep offline" and photo backup, shared by the Android app and its tests.
 * The Mac app follows the same rules (docs/DRIVE-EXTRAS.md in storm-mac).
 */
object DrivePlans {
    /** Root folder for phone photo backup. Photos go in /Photos/<year>/<month>, e.g. /Photos/2026/12. */
    const val PHOTOS_ROOT = "/Photos"
    /** Largest file the server takes (files.file maxSize in the drive-extras migration). */
    const val MAX_UPLOAD_BYTES = 2L * 1024 * 1024 * 1024

    fun photoFolder(takenAt: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
        val d = takenAt.atZone(zone)
        return "$PHOTOS_ROOT/${d.year}/${"%02d".format(d.monthValue)}"
    }

    private fun norm(p: String) = p.trimEnd('/').ifEmpty { "/" }

    /** True when [path] is [folder] or inside it. */
    fun isInside(path: String, folder: String): Boolean {
        val p = norm(path); val f = norm(folder)
        return f == "/" || p == f || p.startsWith("$f/")
    }

    /** A file is kept offline if it is pinned itself or sits in a pinned folder (subfolders included). */
    fun isPinned(file: DriveFile, pinnedFiles: Set<String>, pinnedFolders: Set<String>): Boolean =
        file.id in pinnedFiles || pinnedFolders.any { isInside(file.folderPath, it) }

    /**
     * What should be on this device: record id -> stored name, for every pinned file that has reached the server.
     * Files still uploading from this device already have their bytes here.
     */
    fun wantedOffline(files: List<DriveFile>, pinnedFiles: Set<String>, pinnedFolders: Set<String>): Map<String, String> =
        files.filter { it.storedName.isNotEmpty() && isPinned(it, pinnedFiles, pinnedFolders) }
            .associate { it.id to it.storedName }

    /** Everything in the Photos folder, newest first, for the Photos grid. */
    fun photos(files: List<DriveFile>): List<DriveFile> =
        files.filter { (it.isImage || it.isVideo) && isInside(it.folderPath, PHOTOS_ROOT) }
            .sortedWith(compareByDescending<DriveFile> { it.takenAt ?: it.created ?: Instant.EPOCH }.thenByDescending { it.id })

    /**
     * Whether a phone photo still needs uploading. [knownHashes] are the sha256 values already in Drive;
     * [knownNamesInFolder] covers records from a server without the sha256 field (name + folder match).
     */
    fun needsUpload(sha256: String, name: String, folder: String, knownHashes: Set<String>, knownNamesInFolder: Set<String>): Boolean =
        sha256 !in knownHashes && "$folder/$name" !in knownNamesInFolder
}
