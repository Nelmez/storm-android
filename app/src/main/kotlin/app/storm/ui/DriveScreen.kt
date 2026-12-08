package app.storm.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.storm.core.Collections
import app.storm.core.DriveFile
import app.storm.core.jsonOf
import kotlinx.coroutines.launch

/** Folder paths look like "/school/notes"; the root is "/". */
private fun parentOf(path: String) = path.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }
private fun join(parent: String, name: String) = if (parent == "/") "/$name" else "$parent/$name"

private fun iconFor(name: String): ImageVector = when (name.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg", "png", "gif", "webp", "heic", "bmp" -> StormIcons.Image
    else -> StormIcons.File
}

@Composable
fun DriveScreen(modifier: Modifier, toast: (String) -> Unit) {
    val c = container()
    val context = LocalContext.current
    val files by c.repo.files.collectAsState(initial = emptyList())
    val folders by c.repo.folders.collectAsState(initial = emptyList())
    val pending by c.repo.pendingIds.collectAsState(initial = emptySet())
    val scope = rememberCoroutineScope()
    var path by rememberSaveable { mutableStateOf("/") }
    var opening by remember { mutableStateOf<String?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<DriveFile?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val target = path
        scope.launch {
            uris.forEach { uri -> runCatching { c.drive.import(uri, target) }.onFailure { toast("Couldn't add a file: ${it.message}") } }
            if (uris.isNotEmpty()) toast("${uris.size} file(s) added. They upload when your Mac is reachable.")
        }
    }

    // Every folder: real folder records plus any path a file uses (SYNC-SPEC.md), deduplicated here.
    val allPaths = (folders.map { it.path } + files.map { it.folderPath })
        .flatMap { p -> generateSequence(p.trimEnd('/').ifEmpty { "/" }) { if (it == "/") null else parentOf(it) }.toList() }
        .toSet()
    val subfolders = allPaths.filter { it != "/" && parentOf(it) == path }.sortedBy { it.lowercase() }
    val here = files.filter { (it.folderPath.trimEnd('/').ifEmpty { "/" }) == path }.sortedBy { it.name.lowercase() }
    val summary = "${subfolders.size} folder(s) · ${here.size} file(s)"

    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 170.dp)) {
            item { ScreenHeader("Drive", summary) }
            item { Breadcrumbs(path) { path = it } }
            if (subfolders.isEmpty() && here.isEmpty()) item {
                EmptyState(StormIcons.Folder, "This folder is empty", "Upload with the arrow button, or share a file to Storm from any app.")
            }
            if (subfolders.isNotEmpty()) item {
                Spacer(Modifier.padding(top = 8.dp))
                GroupCard {
                    subfolders.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 76.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        ListRow(StormIcons.Folder, p.substringAfterLast('/'), null, onClick = { path = p })
                    }
                }
            }
            if (here.isNotEmpty()) item {
                Spacer(Modifier.padding(top = 12.dp))
                GroupCard {
                    here.forEachIndexed { i, f ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 76.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        val status = when {
                            f.id in pending -> "Waiting to upload"
                            c.drive.isAvailableOffline(f) -> listOfNotNull("On this phone", f.size?.let { humanSize(it) }).joinToString(" · ")
                            else -> listOfNotNull("In the cloud", f.size?.let { humanSize(it) }).joinToString(" · ")
                        }
                        ListRow(
                            iconFor(f.name), f.name, status,
                            busy = opening == f.id,
                            onClick = {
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
                            onDelete = { confirmDelete = f },
                        )
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SmallFloatingActionButton(onClick = { newFolder = true }) { Icon(StormIcons.NewFolder, "New folder") }
            ExtendedFloatingActionButton(onClick = { picker.launch(arrayOf("*/*")) }, icon = { Icon(StormIcons.Upload, null) }, text = { Text("Upload") })
        }
    }

    if (newFolder) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newFolder = false },
            title = { Text("New folder") },
            text = { OutlinedTextField(name, { name = it.replace("/", "") }, label = { Text("Name") }, singleLine = true) },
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
private fun Breadcrumbs(path: String, onNavigate: (String) -> Unit) {
    val parts = path.split('/').filter { it.isNotEmpty() }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onNavigate("/") }) { Text("Drive") }
        parts.forEachIndexed { i, name ->
            Icon(StormIcons.Right, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
            TextButton(onClick = { onNavigate("/" + parts.take(i + 1).joinToString("/")) }) { Text(name) }
        }
    }
}

@Composable
private fun ListRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    busy: Boolean = false,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (busy) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
        else IconBadge(icon)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (onDelete != null) IconButton(onClick = onDelete) { Icon(StormIcons.Delete, "Delete", tint = MaterialTheme.colorScheme.outline) }
        else Spacer(Modifier.width(12.dp))
    }
}

private fun humanSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024)
    else -> "%.2f GB".format(bytes / 1024.0 / 1024 / 1024)
}
