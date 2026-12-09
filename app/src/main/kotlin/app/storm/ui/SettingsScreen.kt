package app.storm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.storm.core.OkHttpPocketBase
import app.storm.core.ReminderPrefs
import app.storm.reminders.ReminderScheduler
import java.time.LocalTime
import app.storm.sync.SyncState
import app.storm.update.UpdateState
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun SettingsScreen(bottomSpace: Dp, onBack: () -> Unit) {
    val c = container()
    val account by c.settings.account.collectAsState()
    val state by c.sync.state.collectAsState()
    val pendingCount by c.repo.pendingCount.collectAsState(initial = 0)
    val update by c.updater.state.collectAsState()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val reminders by c.settings.reminders.collectAsState()
    val context = LocalContext.current
    var notificationsAllowed by remember { mutableStateOf(ReminderScheduler.canNotify(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notificationsAllowed = ReminderScheduler.canNotify(context) }

    SettingsContent(
        email = account.email, serverUrl = account.serverUrl, signedIn = account.token != null,
        sync = state, pendingCount = pendingCount, update = update, installedVersion = c.updater.installedVersion,
        githubToken = c.settings.githubToken, signInError = error, signingIn = busy,
        onBack = onBack,
        onSignIn = { url, email, password ->
            busy = true; error = null
            scope.launch {
                c.sync.signIn(url, email, password)
                    .onFailure { error = "Couldn't sign in: ${it.message}. Check the address, that the Mac is awake, and that Tailscale is on." }
                busy = false
            }
        },
        onSaveAddress = { url ->
            c.settings.save(serverUrl = OkHttpPocketBase.normalizeUrl(url), token = account.token)
            c.sync.requestSync(0)
        },
        onSignOut = { c.sync.signOut() },
        onSyncNow = { scope.launch { c.sync.syncNow() } },
        onRedownload = { scope.launch { c.sync.downloadEverythingAgain() } },
        onCheckUpdates = { scope.launch { c.updater.check() } },
        onInstall = { r -> scope.launch { c.updater.install(r) } },
        onOpenInstaller = { c.updater.openInstaller() },
        onGithubToken = { c.settings.githubToken = it },
        bottomSpace = bottomSpace,
        reminders = reminders,
        notificationsAllowed = notificationsAllowed,
        onReminders = { c.settings.saveReminders(it) },
        onAllowNotifications = {
            context.startActivity(
                Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsContent(
    email: String,
    serverUrl: String,
    signedIn: Boolean,
    sync: SyncState,
    pendingCount: Int,
    update: UpdateState,
    installedVersion: Int,
    githubToken: String,
    signInError: String?,
    signingIn: Boolean,
    onBack: () -> Unit,
    onSignIn: (String, String, String) -> Unit,
    onSaveAddress: (String) -> Unit,
    onSignOut: () -> Unit,
    onSyncNow: () -> Unit,
    onRedownload: () -> Unit,
    onCheckUpdates: () -> Unit,
    onInstall: (app.storm.core.ReleaseInfo) -> Unit,
    onOpenInstaller: () -> Unit,
    onGithubToken: (String) -> Unit,
    bottomSpace: Dp,
    reminders: ReminderPrefs = ReminderPrefs(),
    notificationsAllowed: Boolean = true,
    onReminders: (ReminderPrefs) -> Unit = {},
    onAllowNotifications: () -> Unit = {},
    lastSyncedText: (Instant) -> String = { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(it.atZone(ZoneId.systemDefault())) },
) {
    val colors = MaterialTheme.colorScheme
    val brand = LocalStorm.current
    var url by remember { mutableStateOf(serverUrl) }
    var mail by remember { mutableStateOf(email) }
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf(githubToken) }
    var showToken by remember { mutableStateOf(githubToken.isNotEmpty()) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = bottomSpace)) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = ScreenPadding, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton(StormIcons.Left, "Back", onBack)
        }
        ScreenHeader("Settings", eyebrow = "Storm 0.1.$installedVersion")

        // ---- Account ----
        StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), padding = PaddingValues(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(brand.brand), contentAlignment = Alignment.Center) {
                    Text((email.firstOrNull() ?: 'S').uppercase(), style = MaterialTheme.typography.headlineSmall, color = Color.White)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (signedIn) email else "Not signed in", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (signedIn) serverUrl.removePrefix("https://").removePrefix("http://") else "Connect to the Storm server on your Mac",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (signedIn) {
                Spacer(Modifier.height(16.dp))
                val (label, dot) = when {
                    sync.running -> "Syncing…" to colors.secondary
                    sync.needsSignIn -> "Sign in again" to colors.error
                    pendingCount > 0 -> "$pendingCount change(s) waiting" to colors.secondary
                    sync.lastSuccess != null -> "Up to date" to colors.tertiary
                    else -> sync.message to colors.onSurfaceVariant
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusChip(label, dot)
                    sync.lastSuccess?.let {
                        Text("Last sync ${lastSyncedText(it)}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, modifier = Modifier.align(Alignment.CenterVertically))
                    }
                }
                if (sync.message.isNotBlank() && !sync.running && sync.lastSuccess == null) {
                    Spacer(Modifier.height(8.dp))
                    Text(sync.message, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BrandButton("Sync now", onSyncNow, Modifier.fillMaxWidth(), enabled = !sync.running, icon = StormIcons.Sync)
                    SoftButton("Re-download all", onRedownload, Modifier.fillMaxWidth().height(50.dp), enabled = !sync.running, icon = StormIcons.Download)
                }
            }
        }

        // ---- Server ----
        SectionTitle("Your Mac")
        StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), padding = PaddingValues(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SoftField(url, { url = it }, "http://100.x.y.z:8090", label = "Server address",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                if (!signedIn) {
                    SoftField(mail, { mail = it }, "you@example.com", label = "Email",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                    SoftField(password, { password = it }, "Password", label = "Password",
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    signInError?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
                    BrandButton(
                        if (signingIn) "Signing in…" else "Sign in", { onSignIn(url, mail, password); password = "" },
                        Modifier.fillMaxWidth(),
                        enabled = !signingIn && url.isNotBlank() && mail.isNotBlank() && password.isNotEmpty(),
                    )
                    Text("Tailscale must be on, on this phone and on the Mac.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (url.trim() != serverUrl) BrandButton("Save address", { onSaveAddress(url) }, Modifier.fillMaxWidth())
                        SoftButton("Sign out", onSignOut, Modifier.fillMaxWidth().height(50.dp), icon = StormIcons.Logout, color = colors.error)
                    }
                }
            }
        }

        // ---- Reminders ----
        SectionTitle("Reminders")
        RemindersCard(reminders, notificationsAllowed, onReminders, onAllowNotifications)

        // ---- Updates ----
        SectionTitle("Updates")
        StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) {
            SettingRow(
                StormIcons.Bolt, colors.secondary, "Version 0.1.$installedVersion",
                when (update) {
                    UpdateState.Checking -> "Checking GitHub…"
                    UpdateState.Downloading -> "Downloading the update…"
                    is UpdateState.UpToDate -> "You have the latest version"
                    is UpdateState.Available -> "Version 0.1.${update.release.version} is ready (${update.release.sizeBytes / 1024 / 1024} MB)"
                    is UpdateState.Failed -> update.message
                    UpdateState.NeedsInstallPermission -> "Allow Storm to install apps, then come back"
                    UpdateState.Idle -> "Checked each time you open Storm"
                },
            )
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (update) {
                    is UpdateState.Available -> BrandButton("Download and install", { onInstall(update.release) }, Modifier.fillMaxWidth(), icon = StormIcons.Download)
                    UpdateState.NeedsInstallPermission -> BrandButton("Install now", onOpenInstaller, Modifier.fillMaxWidth())
                    else -> SoftButton(
                        "Check for updates", onCheckUpdates, Modifier.fillMaxWidth(),
                        enabled = update != UpdateState.Checking && update != UpdateState.Downloading, icon = StormIcons.Sync,
                    )
                }
            }
            CardDivider(start = 0.dp)
            SettingRow(
                StormIcons.Server, colors.onSurfaceVariant, "GitHub token",
                if (token.isEmpty()) "Only needed if the repo goes private" else "Saved",
                onClick = { showToken = !showToken },
            ) { Icon(StormIcons.Right, null, tint = colors.onSurfaceVariant) }
            if (showToken) Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                SoftField(token, { token = it; onGithubToken(it) }, "ghp_…", visualTransformation = PasswordVisualTransformation())
            }
        }

        Text(
            "Storm keeps everything on this phone and syncs with your Mac.",
            style = MaterialTheme.typography.bodySmall, color = colors.outline, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 28.dp, start = 40.dp, end = 40.dp),
        )
    }
}

/** Reminder settings for this phone. The watch shows the same notifications, so there is nothing to set there. */
@Composable
private fun RemindersCard(
    prefs: ReminderPrefs,
    notificationsAllowed: Boolean,
    onChange: (ReminderPrefs) -> Unit,
    onAllowNotifications: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) {
        SettingRow(
            StormIcons.Bell, colors.primary, "Reminders on this phone",
            when {
                !prefs.enabled -> "Off"
                !notificationsAllowed -> "Notifications are blocked for Storm"
                else -> "Also shown on your watch"
            },
        ) {
            Switch(
                prefs.enabled, { onChange(prefs.copy(enabled = it)) },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = colors.primary, checkedThumbColor = Color.White,
                    uncheckedTrackColor = colors.surfaceContainerHighest, uncheckedBorderColor = colors.outlineVariant,
                ),
            )
        }
        if (prefs.enabled) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!notificationsAllowed) {
                    BrandButton("Allow notifications", onAllowNotifications, Modifier.fillMaxWidth(), icon = StormIcons.Bell)
                }
                Text("Before events", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                PillFlow {
                    listOf(null to "Off", 5 to "5 min", 10 to "10 min", 15 to "15 min", 30 to "30 min", 60 to "1 hour").forEach { (m, label) ->
                        Pill(label, prefs.eventMinutes == m, { onChange(prefs.copy(eventMinutes = m)) })
                    }
                }
                Text("Events with their own reminder use that instead.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Text("Tasks due today and all-day events", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                PillFlow {
                    listOf<LocalTime?>(null, LocalTime.of(7, 0), LocalTime.of(8, 0), LocalTime.of(9, 0), LocalTime.of(12, 0), LocalTime.of(18, 0)).forEach { t ->
                        Pill(t?.toString() ?: "Off", prefs.dailyAt == t, { onChange(prefs.copy(dailyAt = t)) })
                    }
                }
            }
        }
    }
}
