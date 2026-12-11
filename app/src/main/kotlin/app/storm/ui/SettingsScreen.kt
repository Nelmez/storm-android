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
import app.storm.data.ThemeMode
import app.storm.data.ThemePrefs
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.launch
import app.storm.core.Place
import app.storm.weather.WeatherPrefs
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun SettingsScreen(bottomSpace: Dp, onBack: () -> Unit) {
    val c = container()
    val account by c.settings.account.collectAsState()
    val state by c.sync.state.collectAsState()
    val pendingCount by c.repo.pendingCountState.collectAsState()
    val update by c.updater.state.collectAsState()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val reminders by c.settings.reminders.collectAsState()
    val theme by c.settings.theme.collectAsState()
    val context = LocalContext.current
    var notificationsAllowed by remember { mutableStateOf(ReminderScheduler.canNotify(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notificationsAllowed = ReminderScheduler.canNotify(context) }
    val weather by c.weather.settings.collectAsState()
    var pickingPlace by remember { mutableStateOf(false) }
    if (pickingPlace) PlacePickerDialog(
        onSearch = { c.weather.searchPlaces(it) },
        onPick = { place -> c.weather.setPlace(place); pickingPlace = false; scope.launch { c.weather.refresh(force = true) } },
        onDismiss = { pickingPlace = false },
    )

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
        theme = theme,
        onTheme = { c.settings.saveTheme(it) },
        weather = weather,
        onWeatherEnabled = { on -> c.weather.setEnabled(on); if (on) scope.launch { c.weather.refresh() } },
        onPickPlace = { pickingPlace = true },
        kredaSlot = {
            val lessons by c.repo.lessonsState.collectAsState()
            KredaHost(lessons) { k, onKreda -> KredaCard(k, lessons.any { app.storm.core.KredaImport.isImported(it.id) }, onKreda) }
        },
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
    theme: ThemePrefs = ThemePrefs(),
    onTheme: (ThemePrefs) -> Unit = {},
    weather: WeatherPrefs = WeatherPrefs(),
    onWeatherEnabled: (Boolean) -> Unit = {},
    onPickPlace: () -> Unit = {},
    kredaSlot: @Composable () -> Unit = {},
    lastSyncedText: (Instant) -> String = { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(it.atZone(ZoneId.systemDefault())) },
) {
    val colors = MaterialTheme.colorScheme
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
                Box(Modifier.size(56.dp).clip(CircleShape).background(colors.primaryContainer), contentAlignment = Alignment.Center) {
                    Text((email.firstOrNull() ?: 'S').uppercase(), style = MaterialTheme.typography.headlineSmall, color = colors.onPrimaryContainer)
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
                    PrimaryButton("Sync now", onSyncNow, Modifier.fillMaxWidth(), enabled = !sync.running, icon = StormIcons.Sync)
                    SoftButton("Re-download all", onRedownload, Modifier.fillMaxWidth().height(50.dp), enabled = !sync.running, icon = StormIcons.Download)
                }
            }
        }

        // ---- Appearance ----
        SectionTitle("Appearance")
        AppearanceCard(theme, onTheme)

        // ---- Weather ----
        SectionTitle("Weather")
        WeatherSettingsCard(weather, onWeatherEnabled, onPickPlace)

        // ---- School timetable (Kreda) ----
        SectionTitle("School timetable")
        kredaSlot()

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
                    PrimaryButton(
                        if (signingIn) "Signing in…" else "Sign in", { onSignIn(url, mail, password); password = "" },
                        Modifier.fillMaxWidth(),
                        enabled = !signingIn && url.isNotBlank() && mail.isNotBlank() && password.isNotEmpty(),
                    )
                    Text("Tailscale must be on, on this phone and on the Mac.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (url.trim() != serverUrl) PrimaryButton("Save address", { onSaveAddress(url) }, Modifier.fillMaxWidth())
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
                    is UpdateState.Available -> PrimaryButton("Download and install", { onInstall(update.release) }, Modifier.fillMaxWidth(), icon = StormIcons.Download)
                    UpdateState.NeedsInstallPermission -> PrimaryButton("Install now", onOpenInstaller, Modifier.fillMaxWidth())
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
fun RemindersCard(
    prefs: ReminderPrefs,
    notificationsAllowed: Boolean,
    onChange: (ReminderPrefs) -> Unit,
    onAllowNotifications: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) {
        SettingRow(
            StormIcons.Bell, colors.primary, "Reminders",
            when {
                !prefs.enabled -> "Off"
                !notificationsAllowed -> "Notifications are blocked for Storm"
                else -> "On this phone and your watch"
            },
        ) {
            Switch(
                prefs.enabled, { onChange(prefs.copy(enabled = it)) },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = colors.primary, checkedThumbColor = colors.onPrimary,
                    uncheckedTrackColor = colors.surfaceContainerHighest, uncheckedBorderColor = colors.outlineVariant,
                ),
            )
        }
        if (prefs.enabled) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!notificationsAllowed) {
                    PrimaryButton("Allow notifications", onAllowNotifications, Modifier.fillMaxWidth(), icon = StormIcons.Bell)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceCard(theme: ThemePrefs, onTheme: (ThemePrefs) -> Unit) {
    val colors = MaterialTheme.colorScheme
    StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), padding = PaddingValues(20.dp)) {
        Text("Theme", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(10.dp))
        PillFlow {
            ThemeMode.entries.forEach { m ->
                Pill(
                    when (m) { ThemeMode.System -> "Follow phone"; ThemeMode.Light -> "Light"; ThemeMode.Dark -> "Dark" },
                    theme.mode == m, { onTheme(theme.copy(mode = m)) },
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text("Colour", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (wallpaperColorsSupported) Swatch("Wallpaper", null, theme.wallpaper) { onTheme(theme.copy(wallpaper = true)) }
            AccentTheme.entries.forEach { a ->
                Swatch(a.label, a, !theme.wallpaper && theme.accent == a.name) {
                    onTheme(theme.copy(wallpaper = false, accent = a.name))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        CardDivider(start = 0.dp)
        Spacer(Modifier.height(4.dp))
        SwitchRow("Pure black in dark mode", theme.pureBlack) { onTheme(theme.copy(pureBlack = it)) }
        Text("Saves battery on the S25's OLED screen.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

/** A round colour sample: the theme's primary on top, its container below (Material's theme picker look). */
@Composable
private fun Swatch(label: String, accent: AccentTheme?, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.background.luminance() < 0.5f
    val scheme = accent?.let { accentScheme(it, dark) }
    Column(
        Modifier.width(60.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape)
                .then(if (selected) Modifier.border(3.dp, colors.primary, CircleShape) else Modifier)
                .padding(if (selected) 5.dp else 0.dp).clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (scheme != null) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().weight(1f).background(scheme.primary))
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        Box(Modifier.fillMaxHeight().weight(1f).background(scheme.primaryContainer))
                        Box(Modifier.fillMaxHeight().weight(1f).background(scheme.surfaceContainerHighest))
                    }
                }
            } else {
                // Wallpaper: the phone's own colours (already applied when selected, so show the current scheme).
                Box(Modifier.fillMaxSize().background(colors.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    Icon(StormIcons.Image, null, Modifier.size(22.dp), tint = colors.primary)
                }
            }
            if (selected) Box(Modifier.size(22.dp).clip(CircleShape).background(colors.surface.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
                Icon(StormIcons.Check, null, Modifier.size(16.dp), tint = colors.onSurface)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) colors.onSurface else colors.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
fun WeatherSettingsCard(prefs: WeatherPrefs, onEnabled: (Boolean) -> Unit, onPickPlace: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) {
        SettingRow(StormIcons.Sun, colors.secondary, "Show weather", if (prefs.enabled) "On Today, beside events and in the widget, in °C" else "Off") {
            Switch(
                prefs.enabled, onEnabled,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = colors.primary, checkedThumbColor = colors.onPrimary,
                    uncheckedTrackColor = colors.surfaceContainerHighest, uncheckedBorderColor = colors.outlineVariant,
                ),
            )
        }
        if (prefs.enabled) {
            CardDivider()
            SettingRow(StormIcons.Place, colors.primary, prefs.place.name, prefs.place.region.ifBlank { null }, onClick = onPickPlace) {
                Icon(StormIcons.Right, "Change place", tint = colors.onSurfaceVariant)
            }
            Text(
                "Forecast from Open-Meteo, free and without an account. Only the place goes to it.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            )
        }
    }
}

/** Type a town, pick it from Open-Meteo's list. */
@Composable
fun PlacePickerDialog(onSearch: suspend (String) -> List<Place>, onPick: (Place) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { results = emptyList(); problem = null; return@LaunchedEffect }
        kotlinx.coroutines.delay(300)
        runCatching { onSearch(query) }
            .onSuccess { results = it; problem = if (it.isEmpty()) "No places called \"${query.trim()}\"" else null }
            .onFailure { problem = "Couldn't search: ${it.message}" }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceContainerHigh,
        title = { Text("Weather place") },
        text = {
            Column {
                SoftField(query, { query = it }, "Town or city, e.g. Kraków")
                Spacer(Modifier.height(8.dp))
                problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(4.dp)) }
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    results.forEach { p ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(p) }.padding(horizontal = 8.dp, vertical = 10.dp),
                        ) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall)
                            if (p.region.isNotBlank()) Text(p.region, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
