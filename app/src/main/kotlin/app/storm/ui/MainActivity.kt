package app.storm.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import app.storm.AppContainer
import app.storm.StormApp
import kotlinx.coroutines.launch

enum class Tab(val label: String, val icon: ImageVector) {
    Tasks("Tasks", StormIcons.Check),
    Calendar("Calendar", StormIcons.Calendar),
    Drive("Drive", StormIcons.Folder),
    Settings("Settings", StormIcons.Gear),
}

class MainActivity : ComponentActivity() {
    private val sharedUri = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleShare(intent)
        val container = (application as StormApp).container
        setContent { StormTheme { StormRoot(container, sharedUri.value) { sharedUri.value = null } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val uri = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        sharedUri.value = uri
    }
}

@Composable
fun container(): AppContainer = (LocalContext.current.applicationContext as StormApp).container

@Composable
fun StormRoot(container: AppContainer, sharedUri: Uri?, onShareHandled: () -> Unit) {
    val account by container.settings.account.collectAsState()
    var tab by rememberSaveable { mutableStateOf(if (account.token == null) Tab.Settings else Tab.Tasks) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // A file shared from another app lands in the drive's top folder.
    LaunchedEffect(sharedUri) {
        val uri = sharedUri ?: return@LaunchedEffect
        tab = Tab.Drive
        runCatching { container.drive.import(uri, "/") }
            .onSuccess { snackbar.showSnackbar("Added to Drive. It uploads when your Mac is reachable.") }
            .onFailure { snackbar.showSnackbar("Couldn't add the file: ${it.message}") }
        onShareHandled()
    }

    // Once per launch, quietly look for a newer release; only mention it if there is one.
    LaunchedEffect(Unit) {
        if (container.settings.githubToken.isNotBlank()) {
            container.updater.check()
            val state = container.updater.state.value
            if (state is app.storm.update.UpdateState.Available) {
                snackbar.showSnackbar("Storm 0.1.${state.release.version} is available. Settings > App updates.")
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        val toast: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
        when (tab) {
            Tab.Tasks -> TasksScreen(modifier)
            Tab.Calendar -> CalendarScreen(modifier)
            Tab.Drive -> DriveScreen(modifier, toast)
            Tab.Settings -> SettingsScreen(modifier)
        }
    }
}
