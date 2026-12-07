package app.storm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import app.storm.update.UpdateState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun SettingsScreen(modifier: Modifier) {
    val c = container()
    val account by c.settings.account.collectAsState()
    val state by c.sync.state.collectAsState()
    val pendingCount by c.repo.pendingCount.collectAsState(initial = 0)
    val scope = rememberCoroutineScope()

    var url by remember { mutableStateOf(account.serverUrl) }
    var email by remember { mutableStateOf(account.email) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val update by c.updater.state.collectAsState()
    var githubToken by remember { mutableStateOf(c.settings.githubToken) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenTitle("Settings")
        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Sync", style = MaterialTheme.typography.titleMedium)
                Text(if (state.running) "Syncing…" else state.message)
                state.lastSuccess?.let {
                    Text("Last synced " + DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(it.atZone(ZoneId.systemDefault())),
                        style = MaterialTheme.typography.bodySmall)
                }
                Text(if (pendingCount == 0) "No changes waiting" else "$pendingCount change(s) waiting to sync", style = MaterialTheme.typography.bodySmall)
                if (account.token != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !state.running, onClick = { scope.launch { c.sync.syncNow() } }) { Text("Sync now") }
                    OutlinedButton(enabled = !state.running, onClick = { scope.launch { c.sync.downloadEverythingAgain() } }) { Text("Download everything again") }
                }
            }
        }


        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Updates", style = MaterialTheme.typography.titleMedium)
                Text("Installed: version 0.1.${c.updater.installedVersion}", style = MaterialTheme.typography.bodySmall)
                Text(
                    "Storm's code lives in a private GitHub repo, so updates need a GitHub token: on github.com open Settings > Developer settings > " +
                        "Fine-grained tokens, give it only the Nelmez/storm-android repo and read-only access to Contents, then paste it here.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(githubToken, { githubToken = it; c.settings.githubToken = it }, label = { Text("GitHub token (read-only)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                when (val u = update) {
                    UpdateState.Checking -> Text("Checking…")
                    UpdateState.Downloading -> Text("Downloading the update…")
                    is UpdateState.UpToDate -> Text("You have the latest version.")
                    is UpdateState.Failed -> Text(u.message, color = MaterialTheme.colorScheme.error)
                    UpdateState.NeedsInstallPermission -> {
                        Text("Allow Storm to install apps in the screen that just opened, come back, then tap Install.")
                        Button(onClick = { c.updater.openInstaller() }) { Text("Install now") }
                    }
                    is UpdateState.Available -> {
                        Text("Version 0.1.${u.release.version} is available (${u.release.sizeBytes / 1024 / 1024} MB).")
                        Button(onClick = { scope.launch { c.updater.install(u.release) } }) { Text("Download and install") }
                    }
                    UpdateState.Idle -> {}
                }
                OutlinedButton(enabled = update != UpdateState.Checking && update != UpdateState.Downloading,
                    onClick = { scope.launch { c.updater.check() } }) { Text("Check for updates") }
            }
        }

        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Your Mac", style = MaterialTheme.typography.titleMedium)
            Text(
                "Your Mac's Tailscale address, for example https://your-mac.tail1234.ts.net (after running `tailscale serve --bg 8090` on the Mac). " +
                    "Install Tailscale on this phone and sign in with the same account as the Mac.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(url, { url = it }, label = { Text("Server address") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
            if (account.token == null) {
                OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Button(enabled = !busy && url.isNotBlank() && email.isNotBlank() && password.isNotEmpty(), onClick = {
                    busy = true; error = null
                    scope.launch {
                        c.sync.signIn(url, email, password)
                            .onSuccess { password = "" }
                            .onFailure { error = "Couldn't sign in: ${it.message}. Check the address, that the Mac is awake, and Tailscale is on." }
                        busy = false
                    }
                }) { Text(if (busy) "Signing in…" else "Sign in") }
            } else {
                Text("Signed in as ${account.email}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (url.trim() != account.serverUrl) OutlinedButton(onClick = {
                        c.settings.save(serverUrl = app.storm.core.OkHttpPocketBase.normalizeUrl(url), token = account.token)
                        c.sync.requestSync(0)
                    }) { Text("Save address") }
                    TextButton(onClick = { c.sync.signOut() }) { Text("Sign out") }
                }
            }
        }
    }
}
