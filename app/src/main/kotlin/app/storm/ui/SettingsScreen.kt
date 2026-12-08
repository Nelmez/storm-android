package app.storm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.storm.core.OkHttpPocketBase
import app.storm.update.UpdateState
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(modifier: Modifier) {
    val c = container()
    val account by c.settings.account.collectAsState()
    val state by c.sync.state.collectAsState()
    val pendingCount by c.repo.pendingCount.collectAsState(initial = 0)
    val update by c.updater.state.collectAsState()
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    var url by remember { mutableStateOf(account.serverUrl) }
    var email by remember { mutableStateOf(account.email) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var githubToken by remember { mutableStateOf(c.settings.githubToken) }
    val signedIn = account.token != null

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        ScreenHeader("Settings", if (signedIn) account.email else "Not signed in")

        // ---- Sync ----
        SectionLabel("Sync")
        GroupCard {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dot = when {
                        state.running -> colors.secondary
                        state.needsSignIn -> colors.error
                        state.lastSuccess != null -> colors.tertiary
                        else -> colors.outline
                    }
                    Box(Modifier.size(10.dp).background(dot, CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Text(if (state.running) "Syncing…" else state.message, style = MaterialTheme.typography.titleSmall)
                }
                state.lastSuccess?.let {
                    Text("Last synced " + DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(it.atZone(ZoneId.systemDefault())),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Text(if (pendingCount == 0) "No changes waiting" else "$pendingCount change(s) waiting to sync",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (signedIn) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !state.running, onClick = { scope.launch { c.sync.syncNow() } }) { Text("Sync now") }
                    OutlinedButton(enabled = !state.running, onClick = { scope.launch { c.sync.downloadEverythingAgain() } }) { Text("Download everything again") }
                }
            }
        }

        // ---- Your Mac ----
        SectionLabel("Your Mac")
        GroupCard {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Your Mac's address on Tailscale, for example https://your-mac.tail1234.ts.net. Tailscale must be running on this phone.",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
                OutlinedTextField(url, { url = it }, label = { Text("Server address") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
                if (!signedIn) {
                    OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                    error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
                    Button(enabled = !busy && url.isNotBlank() && email.isNotBlank() && password.isNotEmpty(), onClick = {
                        busy = true; error = null
                        scope.launch {
                            c.sync.signIn(url, email, password)
                                .onSuccess { password = "" }
                                .onFailure { error = "Couldn't sign in: ${it.message}. Check the address, that the Mac is awake, and that Tailscale is on." }
                            busy = false
                        }
                    }) { Text(if (busy) "Signing in…" else "Sign in") }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (url.trim() != account.serverUrl) FilledTonalButton(onClick = {
                            c.settings.save(serverUrl = OkHttpPocketBase.normalizeUrl(url), token = account.token)
                            c.sync.requestSync(0)
                        }) { Text("Save address") }
                        TextButton(onClick = { c.sync.signOut() }) { Text("Sign out") }
                    }
                }
            }
        }

        // ---- Updates ----
        SectionLabel("Updates")
        GroupCard {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Installed: version 0.1.${c.updater.installedVersion}", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Storm's code is in a private GitHub repo, so updates need a token: on github.com open Settings > Developer settings > Fine-grained tokens, " +
                        "pick only the Nelmez/storm-android repo with read-only access to Contents, and paste it here.",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
                OutlinedTextField(githubToken, { githubToken = it; c.settings.githubToken = it }, label = { Text("GitHub token (read-only)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                when (val u = update) {
                    UpdateState.Checking -> Text("Checking…")
                    UpdateState.Downloading -> Text("Downloading the update…")
                    is UpdateState.UpToDate -> Text("You have the latest version.", color = colors.tertiary)
                    is UpdateState.Failed -> Text(u.message, color = colors.error, style = MaterialTheme.typography.bodySmall)
                    UpdateState.NeedsInstallPermission -> {
                        Text("Allow Storm to install apps in the screen that just opened, come back, then tap Install.", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { c.updater.openInstaller() }) { Text("Install now") }
                    }
                    is UpdateState.Available -> {
                        Text("Version 0.1.${u.release.version} is available (${u.release.sizeBytes / 1024 / 1024} MB).", style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { scope.launch { c.updater.install(u.release) } }) { Text("Download and install") }
                    }
                    UpdateState.Idle -> {}
                }
                OutlinedButton(
                    enabled = update != UpdateState.Checking && update != UpdateState.Downloading,
                    onClick = { scope.launch { c.updater.check() } },
                ) { Text("Check for updates") }
            }
        }
    }
}
