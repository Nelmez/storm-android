package app.storm.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.zIndex
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.storm.AppContainer
import app.storm.StormApp
import kotlinx.coroutines.launch

enum class Tab(val label: String, val icon: ImageVector) {
    Today("Today", StormIcons.Sun),
    Tasks("Tasks", StormIcons.TaskAlt),
    Calendar("Calendar", StormIcons.Calendar),
    Drive("Drive", StormIcons.Folder),
}

class MainActivity : ComponentActivity() {
    private val sharedUri = mutableStateOf<Uri?>(null)
    private val openTab = mutableStateOf<Tab?>(null)
    private val quickAdd = mutableStateOf(0)
    private val openSearch = mutableStateOf(false)
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        handleShare(intent)
        handleOpenTab(intent)
        val container = (application as StormApp).container
        // Reminders need the notification permission on Android 13+. Ask once; after that it lives in Settings.
        if (Build.VERSION.SDK_INT >= 33 && !container.settings.askedNotificationPermission &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            container.settings.askedNotificationPermission = true
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val theme by container.settings.theme.collectAsState()
            StormTheme(theme) {
                // Status/navigation bar icons follow the app's light/dark choice, not only the system's.
                val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                LaunchedEffect(dark) {
                    val t = android.graphics.Color.TRANSPARENT
                    val style = if (dark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t)
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                StormRoot(
                    container, sharedUri.value, { sharedUri.value = null }, openTab.value, { openTab.value = null },
                    quickAddRequest = quickAdd.value, onQuickAddHandled = { quickAdd.value = 0 },
                    searchRequest = openSearch.value, onSearchHandled = { openSearch.value = false },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
        handleOpenTab(intent)
    }

    /** Tapping a reminder or a widget opens the matching tab, the new-task sheet or search. */
    private fun handleOpenTab(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_ACTION)) {
            ACTION_QUICK_ADD -> quickAdd.value += 1
            ACTION_SEARCH -> openSearch.value = true
        }
        intent?.removeExtra(EXTRA_ACTION)
        val name = intent?.getStringExtra(EXTRA_TAB) ?: return
        openTab.value = Tab.entries.firstOrNull { it.name == name }
    }

    companion object {
        const val EXTRA_TAB = "app.storm.TAB"
        const val EXTRA_ACTION = "app.storm.ACTION"
        const val ACTION_QUICK_ADD = "quick_add"
        const val ACTION_SEARCH = "search"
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

/** False inside a tab that is loaded but not on screen. */
val LocalTabActive = compositionLocalOf { true }

/** Back handler that only works while its tab is the one on screen. */
@Composable
fun BackHandlerIf(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled && LocalTabActive.current, onBack)

/** Measures the content but only places (draws, hit-tests) it when [show] is true. */
fun Modifier.placeIf(show: Boolean) = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    layout(p.width, p.height) { if (show) p.place(0, 0) }
}

/** Space the floating nav bar takes at the bottom (bar + gap). Lists pad by this so their last row isn't hidden. */
val NavBarHeight = 64.dp
val NavBarGap = 14.dp

@Composable
fun StormRoot(
    container: AppContainer,
    sharedUri: Uri?,
    onShareHandled: () -> Unit,
    openTab: Tab? = null,
    onOpenTabHandled: () -> Unit = {},
    quickAddRequest: Int = 0,
    onQuickAddHandled: () -> Unit = {},
    searchRequest: Boolean = false,
    onSearchHandled: () -> Unit = {},
) {
    val account by container.settings.account.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.Today) }
    var calendarMode by rememberSaveable { mutableStateOf(CalendarMode.Calendar) }
    var settingsOpen by rememberSaveable { mutableStateOf(account.token == null) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(openTab) {
        val target = openTab ?: return@LaunchedEffect
        settingsOpen = false
        searchOpen = false
        tab = target
        onOpenTabHandled()
    }
    LaunchedEffect(searchRequest) {
        if (!searchRequest) return@LaunchedEffect
        settingsOpen = false
        searchOpen = true
        onSearchHandled()
    }
    LaunchedEffect(quickAddRequest) {
        if (quickAddRequest == 0) return@LaunchedEffect
        settingsOpen = false
        searchOpen = false
        tab = Tab.Today
    }

    // A file shared from another app lands in the drive's top folder.
    LaunchedEffect(sharedUri) {
        val uri = sharedUri ?: return@LaunchedEffect
        settingsOpen = false
        tab = Tab.Drive
        runCatching { container.drive.import(uri, "/") }
            .onSuccess { snackbar.showSnackbar("Added to Drive. It uploads when your Mac is reachable.") }
            .onFailure { snackbar.showSnackbar("Couldn't add the file: ${it.message}") }
        onShareHandled()
    }

    // Once per launch, quietly look for a newer release; only mention it if there is one.
    LaunchedEffect(Unit) {
        container.updater.check()
        val state = container.updater.state.value
        if (state is app.storm.update.UpdateState.Available) {
            val r = snackbar.showSnackbar("Storm 0.1.${state.release.version} is available", actionLabel = "Update", duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) settingsOpen = true
        }
    }

    BackHandler(settingsOpen) { settingsOpen = false }
    BackHandler(searchOpen && !settingsOpen) { searchOpen = false }
    BackHandler(!settingsOpen && !searchOpen && tab != Tab.Today) { tab = Tab.Today }

    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomSpace = navInset + NavBarHeight + NavBarGap + 88.dp
    val fabBottom = navInset + NavBarHeight + NavBarGap + 16.dp
    val toast: (String) -> Unit = { msg -> scope.launch { snackbar.showSnackbar(msg) } }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // All four tabs stay composed once loaded (they're built in the background right after launch), so
        // switching only fades one in instead of building a whole screen. Hidden tabs aren't drawn or touchable.
        val screen: Tab? = if (settingsOpen || searchOpen) null else tab
        var loaded by remember { mutableStateOf(setOf(tab)) }
        LaunchedEffect(tab) { loaded = loaded + tab }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(400)
            loaded = Tab.entries.toSet()
        }
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            Tab.entries.forEach { t ->
                if (t in loaded) key(t) {
                    val active = screen == t
                    // Material fade-through: the old tab fades out fast, the new one fades in and settles from 96 %.
                    val shown by animateFloatAsState(
                        if (active) 1f else 0f,
                        if (active) tween(220, delayMillis = 50, easing = LinearOutSlowInEasing) else tween(80, easing = FastOutLinearInEasing),
                        label = "tab-${t.name}",
                    )
                    Box(
                        Modifier.fillMaxSize().zIndex(if (active) 1f else 0f).placeIf(shown > 0f)
                            .graphicsLayer {
                                alpha = shown
                                val sc = 0.96f + 0.04f * shown
                                scaleX = sc; scaleY = sc
                            },
                    ) {
                        CompositionLocalProvider(LocalTabActive provides active) {
                            when (t) {
                                Tab.Today -> TodayScreen(bottomSpace, fabBottom, onSettings = { settingsOpen = true },
                                    onCalendar = { calendarMode = CalendarMode.Calendar; tab = Tab.Calendar }, onTasks = { tab = Tab.Tasks },
                                    onTimetable = { calendarMode = CalendarMode.Timetable; tab = Tab.Calendar },
                                    onSearch = { searchOpen = true },
                                    quickAddRequest = quickAddRequest, onQuickAddHandled = onQuickAddHandled)
                                Tab.Tasks -> TasksScreen(bottomSpace, fabBottom)
                                Tab.Calendar -> CalendarScreen(bottomSpace, fabBottom, calendarMode) { calendarMode = it }
                                Tab.Drive -> DriveScreen(bottomSpace, fabBottom, toast)
                            }
                        }
                    }
                }
            }
            // Search rises over the tabs (Material shared-axis Y).
            AnimatedVisibility(
                visible = searchOpen && !settingsOpen,
                enter = slideInVertically(motionSpring()) { it / 8 } + fadeIn(tween(200, 30)),
                exit = slideOutVertically(motionSpring()) { it / 8 } + fadeOut(tween(110)),
                modifier = Modifier.zIndex(1.5f),
            ) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    SearchScreen(bottomSpace = navInset + 32.dp, onBack = { searchOpen = false })
                }
            }
            // Settings slides over the tabs from the side (Material shared-axis X).
            AnimatedVisibility(
                visible = settingsOpen,
                enter = slideInHorizontally(motionSpring()) { it / 5 } + fadeIn(tween(220, 40)),
                exit = slideOutHorizontally(motionSpring()) { it / 5 } + fadeOut(tween(120)),
                modifier = Modifier.zIndex(2f),
            ) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    SettingsScreen(bottomSpace = navInset + 32.dp, onBack = { settingsOpen = false })
                }
            }
        }
        AnimatedVisibility(
            visible = !settingsOpen && !searchOpen,
            enter = slideInVertically(motionSpring()) { it } + fadeIn(),
            exit = slideOutVertically(tween(160)) { it } + fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            StormNavBar(tab, { tab = it }, Modifier.padding(bottom = navInset + NavBarGap))
        }
        PickerHost()
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = fabBottom + 60.dp)) { data ->
            Snackbar(
                data, shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                actionColor = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Floating pill-shaped tab bar. The selected tab grows into a tinted pill with its label. */
@Composable
fun StormNavBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.padding(horizontal = 24.dp),
        shape = CircleShape,
        color = colors.surfaceContainer,
        shadowElevation = 6.dp,
        tonalElevation = 3.dp,
    ) {
        Row(
            Modifier.height(NavBarHeight).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Tab.entries.forEach { t -> NavItem(t, t == selected) { onSelect(t) } }
        }
    }
}

@Composable
private fun NavItem(tab: Tab, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) colors.primaryContainer else Color.Transparent, label = "nav-bg")
    val fg by animateColorAsState(if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant, label = "nav-fg")
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.height(48.dp).clip(CircleShape).background(bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = ripple(bounded = true)) {
                if (!selected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            }
            .animateContentSize(motionSpring())
            .padding(horizontal = if (selected) 16.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(tab.icon, tab.label, Modifier.size(22.dp), tint = fg)
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Text(tab.label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
        }
    }
}

/** One spring for all movement: quick, no bounce (Material "standard" feel). */
fun <T> motionSpring() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
