package app.storm.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.storm.core.DriveFile
import app.storm.core.DrivePlans
import app.storm.drive.BackupPrefs
import app.storm.drive.BackupStatus
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Icons used only by the Drive extras (kept apart from StormIcons). Material icons, Apache 2.0 paths. */
object DriveIcons {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black))
        .build()

    val OfflinePin = icon("offline_pin", "M12 2C6.5 2 2 6.5 2 12s4.5 10 10 10 10-4.5 10-10S17.5 2 12 2zm5 16H7v-2h10v2zm-6.7-4L7 10.7l1.4-1.4 1.9 1.9 5.3-5.3L17 7.3 10.3 14z")
    val Photos = icon("photo_library", "M22 16V4c0-1.1-.9-2-2-2H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2zm-11-4l2.03 2.71L16 11l4 5H8l3-4zM2 6v14c0 1.1.9 2 2 2h14v-2H4V6H2z")
    val Play = icon("play", "M8 5v14l11-7z")
    val Backup = icon("backup", "M19.35 10.04C18.67 6.59 15.64 4 12 4 9.11 4 6.6 5.64 5.35 8.04 2.34 8.36 0 10.91 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96zM14 13v4h-4v-4H7l5-5 5 5h-3z")
    val Wifi = icon("wifi", "M1 9l2 2c4.97-4.97 13.03-4.97 18 0l2-2C16.93 2.93 7.08 2.93 1 9zm8 8l3 3 3-3c-1.65-1.66-4.34-1.66-6 0zm-4-4l2 2c2.76-2.76 7.24-2.76 10 0l2-2C15.14 9.14 8.87 9.14 5 13z")
    val Charging = icon("charging", "M15.67 4H14V2h-4v2H8.33C7.6 4 7 4.6 7 5.33v15.33C7 21.4 7.6 22 8.33 22h7.33c.74 0 1.34-.6 1.34-1.33V5.33C17 4.6 16.4 4 15.67 4zM11 20v-5.5H9L13 7v5.5h2L11 20z")
    val Video = icon("videocam", "M17 10.5V7c0-.55-.45-1-1-1H4c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h12c.55 0 1-.45 1-1v-3.5l4 4v-11l-4 4z")
    val Screenshot = icon("screenshot", "M17 1H7c-1.1 0-2 .9-2 2v18c0 1.1.9 2 2 2h10c1.1 0 2-.9 2-2V3c0-1.1-.9-2-2-2zm0 18H7V5h10v14zM9 7h2V6H8v3h1zm6 0V6h-3v1h2v2h1zm-6 10v-2H8v3h3v-1zm6-1v1h-2v1h3v-3z")
}

/** Everything the Photos screen needs to know about backup. */
data class BackupUi(
    val prefs: BackupPrefs,
    val status: BackupStatus,
    val needsPermission: Boolean,
    val partialAccess: Boolean,
    /** Photos already on the phone (count, bytes), once known. */
    val existing: Pair<Int, Long>? = null,
)

private val monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault())
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dayClockFormat = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault())

fun lastRunLabel(at: Instant?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String? {
    at ?: return null
    val t = at.atZone(zone)
    return if (t.toLocalDate() == now.atZone(zone).toLocalDate()) "Last check ${clockFormat.format(t)}" else "Last check ${dayClockFormat.format(t)}"
}

@Composable
fun PhotosScreen(bottomSpace: Dp, onBack: () -> Unit, toast: (String) -> Unit) {
    val c = container()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val files by c.repo.filesState.collectAsState()
    val prefs by c.photoBackup.settings.collectAsState()
    val status by c.photoBackup.status.collectAsState()
    var permissionTick by remember { mutableIntStateOf(0) }
    var existing by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var pendingTurnOn by remember { mutableStateOf<Boolean?>(null) }
    val photos = remember(files) { DrivePlans.photos(files) }

    val needsPermission = remember(permissionTick, prefs) { !c.photoBackup.hasFullAccess() && !c.photoBackup.hasPartialAccess() }
    val partial = remember(permissionTick, prefs) { c.photoBackup.hasPartialAccess() }

    LaunchedEffect(permissionTick, prefs.enabled, prefs.videos, prefs.screenshots) {
        if (prefs.enabled) c.photoBackup.refreshCounts()
        else if (!needsPermission) existing = c.photoBackup.existingSummary(prefs.videos)
    }

    fun turnOn(includeExisting: Boolean) {
        c.photoBackup.save(prefs.copy(enabled = true, since = if (includeExisting) 0 else Instant.now().epochSecond))
        c.photoBackup.runSoon()
        toast("Photo backup is on")
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionTick++
        val turn = pendingTurnOn
        pendingTurnOn = null
        if (c.photoBackup.hasFullAccess() || c.photoBackup.hasPartialAccess()) {
            if (turn != null) turnOn(turn)
        } else {
            toast("Storm can't back up photos without access to them")
        }
    }

    BackHandlerIf(true, onBack)

    PhotosContent(
        photos = photos,
        backup = BackupUi(prefs, status, needsPermission, partial, existing),
        onBack = onBack,
        onTurnOn = { includeExisting ->
            if (needsPermission) { pendingTurnOn = includeExisting; permissions.launch(c.photoBackup.permissionsToAsk()) }
            else turnOn(includeExisting)
        },
        onPrefs = { new ->
            if (new.videos && !prefs.videos && android.os.Build.VERSION.SDK_INT >= 33) permissions.launch(c.photoBackup.permissionsToAsk(new))
            c.photoBackup.save(new)
        },
        onBackupNow = { c.photoBackup.runSoon() },
        onAllowAll = {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }
        },
        onOpen = { f ->
            scope.launch {
                runCatching { context.startActivity(c.drive.viewIntent(c.drive.localCopy(f), f.name)) }
                    .onFailure { toast(if (it is ActivityNotFoundException) "No app on this phone opens ${f.name}" else "Couldn't open: ${it.message}") }
            }
        },
        bottomSpace = bottomSpace,
        thumb = { f, m -> PhotoThumb(f, m) },
    )
}

@Composable
private fun PhotoThumb(file: DriveFile, modifier: Modifier) {
    val thumbs = container().thumbs
    var bmp by remember(file.id, file.storedName) { mutableStateOf(thumbs.cached(file)) }
    LaunchedEffect(file.id, file.storedName) { if (bmp == null) bmp = thumbs.load(file) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(if (file.isVideo) DriveIcons.Video else StormIcons.Image, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
fun PhotosContent(
    photos: List<DriveFile>,
    backup: BackupUi,
    onBack: () -> Unit,
    onTurnOn: (includeExisting: Boolean) -> Unit,
    onPrefs: (BackupPrefs) -> Unit,
    onBackupNow: () -> Unit,
    onAllowAll: () -> Unit,
    onOpen: (DriveFile) -> Unit,
    bottomSpace: Dp,
    zone: ZoneId = ZoneId.systemDefault(),
    initialSettings: Boolean = false,
    thumb: @Composable (DriveFile, Modifier) -> Unit,
) {
    val byMonth = remember(photos) {
        photos.groupBy { f -> (f.takenAt ?: f.created ?: Instant.EPOCH).atZone(zone).let { it.year * 100 + it.monthValue } }
    }
    var showSettings by remember { mutableStateOf(initialSettings) }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomSpace),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            ScreenHeader(
                "Photos", eyebrow = "Drive",
                subtitle = when (photos.size) { 0 -> "Backed-up photos from your phone"; 1 -> "1 photo or video"; else -> "${photos.size} photos and videos" },
            ) {
                CircleButton(StormIcons.Left, "Back", onBack)
                if (backup.prefs.enabled) {
                    Spacer(Modifier.width(8.dp))
                    CircleButton(if (showSettings) StormIcons.Close else StormIcons.Gear, if (showSettings) "Hide backup settings" else "Backup settings", { showSettings = !showSettings })
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { BackupCard(backup, showSettings, onTurnOn, onPrefs, onBackupNow, onAllowAll) }
        if (photos.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            EmptyState(DriveIcons.Photos, "No photos yet", if (backup.prefs.enabled) "They appear here as they reach your Mac." else "Turn on backup and your camera photos show up here, on your Mac too.")
        }
        byMonth.forEach { (_, list) ->
            val first = list.first().let { it.takenAt ?: it.created ?: Instant.EPOCH }.atZone(zone)
            item(key = "m-${first.year}-${first.monthValue}", span = { GridItemSpan(maxLineSpan) }) {
                SectionTitle(monthFormat.format(first).replaceFirstChar { it.titlecase() }, count = list.size)
            }
            items(list, key = { it.id }) { f ->
                Box(Modifier.aspectRatio(1f).clickable { onOpen(f) }) {
                    thumb(f, Modifier.fillMaxSize())
                    if (f.isVideo) Box(
                        Modifier.align(Alignment.BottomStart).padding(6.dp).size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(DriveIcons.Play, "Video", Modifier.size(14.dp), tint = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun BackupCard(
    backup: BackupUi,
    showSettings: Boolean,
    onTurnOn: (Boolean) -> Unit,
    onPrefs: (BackupPrefs) -> Unit,
    onBackupNow: () -> Unit,
    onAllowAll: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val p = backup.prefs
    val s = backup.status
    Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!p.enabled) {
            var includeExisting by remember { mutableStateOf(true) }
            StormCard(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(colors.primary, icon = DriveIcons.Backup, size = 48.dp, corner = 16.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Back up your photos", style = MaterialTheme.typography.titleMedium)
                        Text("Camera photos go to Drive on your Mac, over Wi-Fi.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Include photos already on this phone", style = MaterialTheme.typography.bodyLarge)
                        backup.existing?.let { (n, bytes) ->
                            if (n > 0) Text("$n items · ${humanSize(bytes)}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    Switch(includeExisting, { includeExisting = it })
                }
                Spacer(Modifier.height(14.dp))
                PrimaryButton("Turn on backup", { onTurnOn(includeExisting) }, Modifier.fillMaxWidth(), icon = DriveIcons.Backup)
            }
            return@Column
        }

        StormCard(Modifier.fillMaxWidth(), padding = PaddingValues(20.dp)) {
            val allDone = s.onPhone > 0 && s.backedUp >= s.onPhone
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(if (allDone) colors.tertiary else colors.primary, icon = if (allDone) StormIcons.Check else DriveIcons.Backup, size = 48.dp, corner = 16.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            s.running -> "Backing up…"
                            s.onPhone == 0 -> "Backup is on"
                            allDone -> "All backed up"
                            else -> "${s.backedUp} of ${s.onPhone} backed up"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val line = listOfNotNull(s.message.ifEmpty { null }, if (!s.running) lastRunLabel(s.lastRun) else null).joinToString(" · ")
                    if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (s.onPhone > 0) {
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { if (s.onPhone == 0) 0f else (s.backedUp.toFloat() / s.onPhone).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                    color = if (allDone) colors.tertiary else colors.primary,
                    trackColor = colors.surfaceContainerHighest,
                    drawStopIndicator = {},
                )
            }
            if (backup.partialAccess) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Storm can only see the photos you picked. Allow all photos to back up everything.",
                    style = MaterialTheme.typography.bodySmall, color = colors.secondary,
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("Back up now", onBackupNow, Modifier.weight(1f), icon = StormIcons.Sync)
                if (backup.partialAccess || backup.needsPermission) SoftButton("Allow all", onAllowAll, Modifier.weight(1f), icon = DriveIcons.Photos)
            }
        }

        if (showSettings) StormCard(Modifier.fillMaxWidth()) {
            ToggleRow(DriveIcons.Wifi, colors.primary, "Only on Wi-Fi", "Saves your mobile data", p.wifiOnly) { onPrefs(p.copy(wifiOnly = it)) }
            CardDivider()
            ToggleRow(DriveIcons.Charging, colors.tertiary, "Only while charging", "Back up now ignores this", p.chargingOnly) { onPrefs(p.copy(chargingOnly = it)) }
            CardDivider()
            ToggleRow(DriveIcons.Video, colors.secondary, "Include videos", "Up to 2 GB each", p.videos) { onPrefs(p.copy(videos = it)) }
            CardDivider()
            ToggleRow(DriveIcons.Screenshot, colors.onSurfaceVariant, "Include screenshots", null, p.screenshots) { onPrefs(p.copy(screenshots = it)) }
            CardDivider()
            SettingRow(StormIcons.Close, colors.error, "Turn off backup", "Photos already in Drive stay there", onClick = { onPrefs(p.copy(enabled = false)) })
        }
    }
}

@Composable
private fun ToggleRow(icon: ImageVector, tint: Color, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    SettingRow(icon, tint, title, subtitle, onClick = { onChange(!checked) }) {
        Switch(checked, onChange)
    }
}
