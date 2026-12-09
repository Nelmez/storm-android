package app.storm.ui

import android.content.ActivityNotFoundException
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.storm.core.DriveFile
import app.storm.core.EventHit
import app.storm.core.FileHit
import app.storm.core.Occurrence
import app.storm.core.Project
import app.storm.core.Search
import app.storm.core.SearchResults
import app.storm.core.Task
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Search across tasks, events and Drive files. Opens from the search button on Today (or the widget). */
@Composable
fun SearchScreen(bottomSpace: Dp, onBack: () -> Unit) {
    val c = container()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tasks by c.repo.tasksState.collectAsState()
    val events by c.repo.eventsState.collectAsState()
    val files by c.repo.filesState.collectAsState()
    val projects by c.repo.projectsState.collectAsState()
    val pending by c.repo.pendingIdsState.collectAsState()
    val taskActions = rememberTaskActions()
    val eventActions = rememberEventActions()
    var query by rememberSaveable { mutableStateOf("") }
    var opening by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val zone = ZoneId.systemDefault()
    val projectById = remember(projects) { projects.associateBy { it.id } }
    val results = remember(query, tasks, events, files, projectById) {
        Search.run(query, tasks, events, files, projectById, zone = zone)
    }

    SearchContent(
        query = query, onQuery = { query = it }, results = results, projects = projectById, pending = pending,
        today = LocalDate.now(), zone = zone, opening = opening, problem = problem,
        onBack = onBack,
        onToggle = taskActions.toggle, onOpenTask = taskActions.open,
        onOpenEvent = { hit ->
            val length = java.time.Duration.between(hit.event.start, hit.event.end)
            eventActions.editing = Occurrence(hit.event, hit.at, hit.at.plus(length))
        },
        onOpenFile = { f ->
            opening = f.id
            problem = null
            scope.launch {
                runCatching { context.startActivity(c.drive.viewIntent(c.drive.localCopy(f), f.name)) }
                    .onFailure { problem = if (it is ActivityNotFoundException) "No app on this phone opens ${f.name}" else "Couldn't open ${f.name}: ${it.message}" }
                opening = null
            }
        },
        bottomSpace = bottomSpace,
    )
    TaskDialogs(taskActions, projects)
    EventDialogs(eventActions)
}

@Composable
fun SearchContent(
    query: String,
    onQuery: (String) -> Unit,
    results: SearchResults,
    projects: Map<String, Project>,
    pending: Set<String>,
    today: LocalDate,
    zone: ZoneId,
    onBack: () -> Unit,
    onToggle: (Task) -> Unit,
    onOpenTask: (Task) -> Unit,
    onOpenEvent: (EventHit) -> Unit,
    onOpenFile: (DriveFile) -> Unit,
    bottomSpace: Dp,
    opening: String? = null,
    problem: String? = null,
    autoFocus: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleButton(StormIcons.Left, "Back", onBack)
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier.weight(1f).heightIn(min = 52.dp).clip(CircleShape).background(colors.surfaceContainerHigh).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(StormIcons.Search, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Search tasks, events, files", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicTextField(
                        query, onQuery, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                }
                if (query.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        StormIcons.Close, "Clear", tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(32.dp).clip(CircleShape).clickable { onQuery("") }.padding(6.dp),
                    )
                }
            }
        }

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomSpace)) {
            if (problem != null) item {
                Text(problem, style = MaterialTheme.typography.bodyMedium, color = colors.error, modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp))
            }
            when {
                query.isBlank() -> item {
                    EmptyState(StormIcons.Search, "Search everything", "Tasks, events and Drive files, even offline. Accents don't matter: \"zolw\" finds \"żółw\".")
                }
                results.isEmpty() -> item {
                    EmptyState(StormIcons.Search, "No matches", "Nothing in your tasks, calendar or Drive matches \"${query.trim()}\".")
                }
                else -> {
                    if (results.tasks.isNotEmpty()) {
                        item { SectionTitle("Tasks", count = results.tasks.size) }
                        item {
                            TaskCard(results.tasks.map { it.task }, projects, pending, today, zone, onToggle, onOpenTask, null, Modifier.padding(horizontal = ScreenPadding))
                        }
                    }
                    if (results.events.isNotEmpty()) {
                        item { SectionTitle("Events", count = results.events.size) }
                        item {
                            StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) {
                                results.events.forEachIndexed { i, hit ->
                                    if (i > 0) CardDivider(start = 74.dp)
                                    EventResultRow(hit, projects, today, zone) { onOpenEvent(hit) }
                                }
                            }
                        }
                    }
                    if (results.files.isNotEmpty()) {
                        item { SectionTitle("Files", count = results.files.size) }
                        item {
                            StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) {
                                results.files.forEachIndexed { i, hit ->
                                    if (i > 0) CardDivider(start = 74.dp)
                                    FileResultRow(hit, opening == hit.file.id) { onOpenFile(hit.file) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EventResultRow(hit: EventHit, projects: Map<String, Project>, today: LocalDate, zone: ZoneId, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val color = hit.event.project?.let { projects[it] }?.let { parseHex(it.color) } ?: colors.primary
    val at = hit.at.atZone(zone)
    val day = at.toLocalDate()
    val dayText = if (day.year == today.year) dueLabel(day, today) else day.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
    val whenText = if (hit.event.allDay) "$dayText · all day" else "$dayText · ${at.toLocalTime().format(timeFormat)}"
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(color, icon = StormIcons.Calendar)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.event.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (hit.upcoming) colors.onSurface else colors.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (hit.upcoming) whenText else "Last: $whenText", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
                if (hit.event.recurrence?.frequency?.let { it != app.storm.core.Frequency.none } == true) {
                    Spacer(Modifier.width(6.dp))
                    Icon(StormIcons.Repeat, "Repeats", Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun FileResultRow(hit: FileHit, busy: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (label, tint) = fileBadge(hit.file.name)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp, color = tint)
        } else IconTile(tint, label = label)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                listOfNotNull(if (hit.file.folderPath == "/") "Drive" else "Drive${hit.file.folderPath}", hit.file.size?.let { humanSize(it) }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
