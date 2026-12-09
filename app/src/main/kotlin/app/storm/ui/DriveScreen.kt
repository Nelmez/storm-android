package app.storm.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.storm.core.Collections
import app.storm.core.DriveFile
import app.storm.core.Folder
import app.storm.core.jsonOf
import kotlinx.coroutines.launch

/** Folder paths look like "/school/notes"; the root is "/". */
fun parentOf(path: String) = path.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }
private fun join(parent: String, name: String) = if (parent == "/") "/$name" else "$parent/$name"
private fun norm(p: String) = p.trimEnd('/').ifEmpty { "/" }

/** Every folder: real folder records plus any path a file uses (SYNC-SPEC.md), with all their parents. */
fun allFolderPaths(folders: List<Folder>, files: List<DriveFile>): Set<String> =
    (folders.map { it.path } + files.map { it.folderPath })
        .flatMap { p -> generateSequence(norm(p)) { if (it == "/") null else parentOf(it) }.toList() }
        .toSet()

data class FileUi(val file: DriveFile, val pending: Boolean, val offline: Boolean, val pinned: Boolean = false, val downloading: Boolean = false)

/** The Photos entry on Drive's front page. */
data class PhotosSummary(val count: Int, val backupOn: Boolean, val line: String)

@Composable
fun DriveScreen(bottomSpace: Dp, fabBottom: Dp, toast: (String) -> Unit) {
    val c = container()
    val context = LocalContext.current
    val files by c.repo.filesState.collectAsState()
    val folders by c.repo.foldersState.collectAsState()
    val pending by c.repo.pendingIdsState.collectAsState()
    val pins by c.offline.pins.collectAsState()
    val downloading by c.offline.downloading.collectAsState()
    val offlineRevision by c.offline.revision.collectAsState()
    val backupPrefs by c.photoBackup.settings.collectAsState()
    val backupStatus by c.photoBackup.status.collectAsState()
    var showPhotos by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var path by rememberSaveable { mutableStateOf("/") }
    var opening by remember { mutableStateOf<String?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<DriveFile?>(null) }
    val allPaths = allFolderPaths(folders, files)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val target = path
        scope.launch {
            uris.forEach { uri -> runCatching { c.drive.import(uri, target) }.onFailure { toast("Couldn't add a file: ${it.message}") } }
            if (uris.isNotEmpty()) toast("${uris.size} file(s) added. They upload when your Mac is reachable.")
        }
    }

    if (showPhotos) {
        PhotosScreen(bottomSpace, onBack = { showPhotos = false }, toast = toast)
        return
    }

    BackHandlerIf(path != "/") { path = parentOf(path) }

    val photoCount = remember(files) { app.storm.core.DrivePlans.photos(files).size }
    val folderPinned = remember(pins, path) { c.offline.isFolderPinned(path) }

    Box(Modifier.fillMaxSize()) {
        DriveContent(
            path = path, allPaths = allPaths,
            files = remember(files, pending, pins, downloading, offlineRevision) {
                files.map { FileUi(it, it.id in pending, c.drive.isAvailableOffline(it), c.offline.isPinned(it), it.id in downloading) }
            },
            opening = opening,
            onNavigate = { path = it },
            onOpen = { f ->
                opening = f.id
                scope.launch {
                    runCatching {
                        val local = c.drive.localCopy(f)
                        context.startActivity(c.drive.viewIntent(local, f.name))
                    }.onFailure {
                        toast(if (it is ActivityNotFoundException) "No app on this phone opens ${f.name}" else "Couldn't open: ${it.message}")
                    }
                    opening = null
                }
            },
            onDelete = { confirmDelete = it },
            onNewFolder = { newFolder = true },
            bottomSpace = bottomSpace,
            photos = PhotosSummary(
                photoCount, backupPrefs.enabled,
                when {
                    !backupPrefs.enabled -> "Back up your camera photos to your Mac"
                    backupStatus.running -> "Backing up…"
                    backupStatus.message.isNotEmpty() -> backupStatus.message
                    else -> "Backup is on"
                },
            ),
            onPhotos = { showPhotos = true },
            onPin = { f, on ->
                c.offline.setFilePinned(f.id, on)
                toast(if (on) "${f.name} will stay on this phone" else "${f.name} is no longer kept on this phone")
            },
            folderPinned = folderPinned,
            onPinFolder = { on ->
                c.offline.setFolderPinned(path, on)
                toast(if (on) "Everything in ${path.substringAfterLast('/')} will stay on this phone" else "Files in ${path.substringAfterLast('/')} are no longer kept on this phone")
            },
        )
        StormFab(
            StormIcons.Upload, "Upload", onClick = { picker.launch(arrayOf("*/*")) }, label = "Upload",
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = fabBottom),
        )
    }

    if (newFolder) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newFolder = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("New folder") },
            text = { SoftField(name, { name = it.replace("/", "") }, "Folder name") },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    val p = join(path, name.trim())
                    if (p !in allPaths) scope.launch { c.repo.create(Collections.FOLDERS, jsonOf("path" to p)) }
                    newFolder = false
                    path = p
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { newFolder = false }) { Text("Cancel") } },
        )
    }

    confirmDelete?.let { f ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Delete ${f.name}?") },
            text = { Text("It is removed from Storm on all your devices.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { c.repo.delete(Collections.FILES, f.id); c.drive.forget(f.id) }
                    confirmDelete = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun DriveContent(
    path: String,
    allPaths: Set<String>,
    files: List<FileUi>,
    opening: String?,
    onNavigate: (String) -> Unit,
    onOpen: (DriveFile) -> Unit,
    onDelete: (DriveFile) -> Unit,
    onNewFolder: () -> Unit,
    bottomSpace: Dp,
    photos: PhotosSummary? = null,
    onPhotos: () -> Unit = {},
    onPin: (DriveFile, Boolean) -> Unit = { _, _ -> },
    folderPinned: Boolean = false,
    onPinFolder: (Boolean) -> Unit = {},
) {
    val subfolders = allPaths.filter { it != "/" && parentOf(it) == path }.sortedBy { it.lowercase() }
    val here = files.filter { norm(it.file.folderPath) == path }.sortedBy { it.file.name.lowercase() }
    fun itemsIn(p: String): Int = allPaths.count { it != "/" && parentOf(it) == p } + files.count { norm(it.file.folderPath) == p }
    val isRoot = path == "/"

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomSpace)) {
        item {
            ScreenHeader(
                if (isRoot) "Drive" else path.substringAfterLast('/'),
                eyebrow = if (isRoot) "Your files" else "Drive" + parentOf(path).let { if (it == "/") "" else it.replace("/", " / ") },
            ) {
                if (!isRoot) {
                    CircleButton(StormIcons.Left, "Back", { onNavigate(parentOf(path)) })
                    Spacer(Modifier.width(8.dp))
                    PinFolderButton(folderPinned) { onPinFolder(!folderPinned) }
                    Spacer(Modifier.width(8.dp))
                }
                CircleButton(StormIcons.NewFolder, "New folder", onNewFolder)
            }
        }
        if (isRoot) item { StorageCard(files) }
        if (isRoot && photos != null) item { PhotosCard(photos, onPhotos) }
        if (!isRoot) item { Breadcrumbs(path, onNavigate) }
        if (subfolders.isEmpty() && here.isEmpty()) item {
            EmptyState(StormIcons.Folder, "This folder is empty", "Tap Upload, or share a file to Storm from any app.")
        }
        if (subfolders.isNotEmpty()) {
            item { SectionTitle("Folders", count = subfolders.size) }
            subfolders.chunked(2).forEach { pair ->
                item(key = "f-" + pair.first()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pair.forEach { p -> FolderCard(p, itemsIn(p), Modifier.weight(1f)) { onNavigate(p) } }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        if (here.isNotEmpty()) {
            item { SectionTitle("Files", count = here.size) }
            item {
                StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) {
                    here.forEachIndexed { i, f ->
                        if (i > 0) CardDivider(start = 76.dp)
                        FileRow(f, busy = opening == f.file.id || f.downloading, onClick = { onOpen(f.file) }, onDelete = { onDelete(f.file) }, onPin = { onPin(f.file, it) })
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageCard(files: List<FileUi>) {
    val colors = MaterialTheme.colorScheme
    val total = files.sumOf { it.file.size ?: 0L }
    val offline = files.count { it.offline }
    val byKind = files.groupBy { FileKind.of(it.file.name) }.mapValues { (_, l) -> l.sumOf { it.file.size ?: 0L } }
    StormCard(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding),
        padding = PaddingValues(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(colors.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(StormIcons.Cloud, null, Modifier.size(24.dp), tint = colors.onPrimaryContainer) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(humanSize(total), style = MaterialTheme.typography.headlineSmall)
                Text("${files.size} files · $offline on this phone", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        if (total > 0) {
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(colors.surfaceContainerHighest)) {
                FileKind.entries.forEach { k ->
                    val share = (byKind[k] ?: 0L).toFloat() / total
                    if (share > 0f) Box(Modifier.weight(share).fillMaxHeight().background(k.color))
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                FileKind.entries.filter { (byKind[it] ?: 0L) > 0 }.forEach { k ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(k.color, CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text("${k.title} ${humanSize(byKind[k] ?: 0)}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderCard(path: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    val tint = folderColor(path)
    StormCard(modifier, onClick = onClick, padding = PaddingValues(16.dp), shape = RoundedCornerShape(22.dp)) {
        IconTile(tint, icon = StormIcons.Folder, size = 42.dp)
        Spacer(Modifier.height(14.dp))
        Text(path.substringAfterLast('/'), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (count == 1) "1 item" else "$count items", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Breadcrumbs(path: String, onNavigate: (String) -> Unit) {
    val parts = path.split('/').filter { it.isNotEmpty() }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding).padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Pill("Drive", false, { onNavigate("/") }, icon = StormIcons.Cloud)
        parts.forEachIndexed { i, name ->
            Icon(StormIcons.Right, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
            Pill(name, i == parts.lastIndex, { onNavigate("/" + parts.take(i + 1).joinToString("/")) })
        }
    }
}

@Composable
private fun FileRow(f: FileUi, busy: Boolean, onClick: () -> Unit, onDelete: () -> Unit, onPin: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val (label, tint) = fileBadge(f.file.name)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp, color = tint)
        } else IconTile(tint, label = label)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(f.file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (icon, text, color) = when {
                    f.pending -> Triple(StormIcons.Upload, "Waiting to upload", colors.secondary)
                    f.pinned && f.offline -> Triple(DriveIcons.OfflinePin, "Kept on this phone", colors.tertiary)
                    f.pinned -> Triple(StormIcons.Download, "Downloading to keep", colors.secondary)
                    f.offline -> Triple(StormIcons.Check, "On this phone", colors.tertiary)
                    else -> Triple(StormIcons.Cloud, "In the cloud", colors.onSurfaceVariant)
                }
                Icon(icon, null, Modifier.size(13.dp), tint = color)
                Spacer(Modifier.width(5.dp))
                Text(
                    listOfNotNull(f.file.size?.let { humanSize(it) }, text).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(StormIcons.More, "More", tint = colors.onSurfaceVariant) }
            DropdownMenu(
                expanded = menu, onDismissRequest = { menu = false },
                containerColor = colors.surfaceContainerHighest, shape = RoundedCornerShape(16.dp),
            ) {
                DropdownMenuItem(
                    text = { Text("Open") }, leadingIcon = { Icon(StormIcons.File, null) },
                    onClick = { menu = false; onClick() },
                )
                DropdownMenuItem(
                    text = { Text(if (f.pinned) "Don't keep on this phone" else "Keep on this phone") },
                    leadingIcon = { Icon(DriveIcons.OfflinePin, null) },
                    onClick = { menu = false; onPin(!f.pinned) },
                )
                DropdownMenuItem(
                    text = { Text("Delete", color = colors.error) }, leadingIcon = { Icon(StormIcons.Delete, null, tint = colors.error) },
                    onClick = { menu = false; onDelete() },
                )
            }
        }
    }
}

@Composable
private fun PinFolderButton(pinned: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .background(if (pinned) colors.tertiaryContainer else colors.surfaceContainerHigh)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            DriveIcons.OfflinePin, if (pinned) "Stop keeping this folder on the phone" else "Keep this folder on the phone",
            Modifier.size(22.dp), tint = if (pinned) colors.onTertiaryContainer else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun PhotosCard(photos: PhotosSummary, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    StormCard(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(top = 12.dp),
        onClick = onClick,
    ) {
        SettingRow(
            DriveIcons.Photos, colors.primary,
            if (photos.count == 0) "Photos" else "Photos · ${photos.count}",
            photos.line,
            trailing = { Icon(StormIcons.Right, null, tint = colors.onSurfaceVariant) },
        )
    }
}
