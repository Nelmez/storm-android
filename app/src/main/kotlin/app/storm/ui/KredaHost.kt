package app.storm.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.storm.core.KredaImport
import app.storm.core.Lesson
import app.storm.kreda.KredaImporter
import app.storm.kreda.KredaState
import kotlinx.coroutines.launch

/**
 * Everything behind the Kreda card, shared by the Timetable and Settings: turning the import on, asking for
 * Kreda's permission (or sending you to Storm's app settings when Android won't show the prompt), and the dialogs.
 */
@Composable
fun KredaHost(lessons: List<Lesson>, content: @Composable (KredaState, onKreda: () -> Unit) -> Unit) {
    val c = container()
    val context = LocalContext.current
    val kreda by c.kreda.state.collectAsState()
    var asking by remember { mutableStateOf<KredaAsk?>(null) }
    val scope = rememberCoroutineScope()
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        c.kreda.refreshState()
        if (granted) scope.launch { c.kreda.importNow() } else asking = KredaAsk.Blocked
    }
    fun requestPermission() {
        if (!c.kreda.permissionDefined()) asking = KredaAsk.Missing else askPermission.launch(KredaImporter.PERMISSION)
    }
    fun start(replaceManual: Boolean) {
        asking = null
        c.kreda.enable(replaceManual)
        if (c.kreda.allowed()) scope.launch { c.kreda.importNow() } else requestPermission()
    }
    LaunchedEffect(Unit) { c.kreda.refreshState() }
    // Coming back from Storm's app settings or from installing Kreda.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        c.kreda.refreshState()
        if (c.kreda.state.value.enabled && c.kreda.allowed() && c.kreda.state.value.lastImport == null) scope.launch { c.kreda.importNow() }
    }
    val manualCount = lessons.count { !KredaImport.isImported(it.id) }

    content(kreda) {
        val s = c.kreda.state.value
        when {
            !s.installed -> asking = KredaAsk.Missing
            !s.enabled && manualCount > 0 -> asking = KredaAsk.Start
            !s.enabled -> start(false)
            !s.allowed -> requestPermission()
            else -> asking = KredaAsk.Manage
        }
    }

    KredaDialogs(
        asking, manualCount,
        onDismiss = { asking = null },
        onStart = ::start,
        onUpdate = { asking = null; scope.launch { c.kreda.importNow() } },
        onStop = { asking = null; c.kreda.disable() },
        onOpenAppSettings = {
            asking = null
            context.startActivity(
                Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        },
        onGetKreda = {
            asking = null
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KREDA_RELEASES)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },
    )
}

private const val KREDA_RELEASES = "https://github.com/Nelmez/Kreda/releases/latest"

enum class KredaAsk { Start, Manage, Blocked, Missing }

/** Tapping the Kreda card: turn the import on (asking about hand-typed lessons), manage it, or say what's in the way. */
@Composable
fun KredaDialogs(
    asking: KredaAsk?,
    manualCount: Int,
    onDismiss: () -> Unit,
    onStart: (replaceManual: Boolean) -> Unit,
    onUpdate: () -> Unit,
    onStop: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onGetKreda: () -> Unit,
) {
    val container = MaterialTheme.colorScheme.surfaceContainerHigh
    when (asking) {
        null -> {}
        KredaAsk.Start -> AlertDialog(
            onDismissRequest = onDismiss, containerColor = container,
            title = { Text("Import from Kreda?") },
            text = {
                Text(
                    "Storm will keep your timetable in step with Kreda's plan, on this phone and your Mac. " +
                        "You already typed in $manualCount lesson(s). Replace them with Kreda's, or keep them as well?",
                )
            },
            confirmButton = { TextButton(onClick = { onStart(true) }) { Text("Replace mine") } },
            dismissButton = { TextButton(onClick = { onStart(false) }) { Text("Keep both") } },
        )
        KredaAsk.Manage -> AlertDialog(
            onDismissRequest = onDismiss, containerColor = container,
            title = { Text("Kreda import") },
            text = {
                Text(
                    "Storm checks Kreda's plan about every 30 minutes. Lessons from Kreda are replaced at each check, so change them in " +
                        "the school diary, not here. Stopping keeps the lessons you have now.",
                )
            },
            confirmButton = { TextButton(onClick = onUpdate) { Text("Update now") } },
            dismissButton = { TextButton(onClick = onStop) { Text("Stop importing", color = MaterialTheme.colorScheme.error) } },
        )
        KredaAsk.Blocked -> AlertDialog(
            onDismissRequest = onDismiss, containerColor = container,
            title = { Text("Allow Storm to read Kreda's plan") },
            text = {
                Text(
                    "Android didn't let Storm in. Open Storm's app info, then Permissions, and allow " +
                        "\"czytanie planu lekcji z Kredy\" (it can be under Additional permissions).",
                )
            },
            confirmButton = { TextButton(onClick = onOpenAppSettings) { Text("Open app info") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
        )
        KredaAsk.Missing -> AlertDialog(
            onDismissRequest = onDismiss, containerColor = container,
            title = { Text("Kreda 1.3.0 needed") },
            text = {
                Text(
                    "Storm can't find a Kreda that shares its plan. Update Kreda to 1.3.0 or newer (Kreda → Ustawienia → " +
                        "Sprawdź aktualizacje), open its Plan once, then come back here.",
                )
            },
            confirmButton = { TextButton(onClick = onGetKreda) { Text("Get Kreda") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        )
    }
}
