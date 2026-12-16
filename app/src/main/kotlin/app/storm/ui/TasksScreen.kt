package app.storm.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.storm.core.Collections
import app.storm.core.Lesson
import app.storm.core.Frequency
import app.storm.core.RecurrenceRule
import app.storm.core.TaskRepeat
import app.storm.core.Priority
import app.storm.core.Project
import app.storm.core.Subject
import app.storm.core.Subtask
import app.storm.core.Task
import app.storm.core.jsonOf
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

enum class TaskFilter(val label: String) { Open("All open"), Today("Today"), Upcoming("Upcoming"), Someday("No date"), Done("Done") }

/** Stateful wrapper: reads the database, hands plain data to [TasksContent]. */
@Composable
fun TasksScreen(bottomSpace: Dp, fabBottom: Dp) {
    val c = container()
    val tasks by c.repo.tasksState.collectAsState()
    val projects by c.repo.projectsState.collectAsState()
    val subjects by c.repo.subjectsState.collectAsState()
    val pending by c.repo.pendingIdsState.collectAsState()
    var filter by rememberSaveable { mutableStateOf(TaskFilter.Open) }
    val actions = rememberTaskActions()

    Box(Modifier.fillMaxSize()) {
        TasksContent(
            tasks = tasks, projects = projects, subjects = subjects, pending = pending,
            today = LocalDate.now(), zone = ZoneId.systemDefault(),
            filter = filter, onFilter = { filter = it },
            onToggle = actions.toggle, onOpen = actions.open, onDelete = actions.askDelete,
            bottomSpace = bottomSpace,
        )
        StormFab(
            StormIcons.Add, "New task", onClick = actions.add,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = fabBottom),
        )
    }
    TaskDialogs(actions, projects, subjects)
}

/** Everything a screen needs to complete, open, add and delete tasks (shared by Today and Tasks). */
class TaskActions(
    val toggle: (Task) -> Unit,
    val open: (Task) -> Unit,
    val askDelete: (Task) -> Unit,
    val add: () -> Unit,
) {
    var editing by mutableStateOf<Task?>(null)
    var deleting by mutableStateOf<Task?>(null)
    var adding by mutableStateOf(false)
    /** Pre-filled subject and due day for the add sheet ("Add homework" on a lesson). */
    var preset by mutableStateOf<AddPreset?>(null)

    fun addHomework(subject: String, due: LocalDate?) {
        preset = AddPreset(subject, due)
        adding = true
    }
}

data class AddPreset(val subject: String?, val due: LocalDate?)

@Composable
fun rememberTaskActions(): TaskActions {
    val c = container()
    val scope = rememberCoroutineScope()
    return remember {
        lateinit var a: TaskActions
        a = TaskActions(
            toggle = { t -> scope.launch { c.repo.setTaskDone(t.id, !t.completed) } },
            open = { t -> a.editing = t },
            askDelete = { t -> a.deleting = t },
            add = { a.preset = null; a.adding = true },
        )
        a
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDialogs(actions: TaskActions, projects: List<Project>, subjects: List<Subject> = emptyList()) {
    val c = container()
    val scope = rememberCoroutineScope()
    actions.editing?.let { target ->
        TaskForm(
            initial = target, projects = projects, subjects = subjects,
            onClose = { actions.editing = null },
            onSave = { fields -> scope.launch { c.repo.update(Collections.TASKS, target.id, fields) }; actions.editing = null },
            onDelete = { actions.editing = null; actions.deleting = target },
        )
    }
    actions.deleting?.let { t ->
        AlertDialog(
            onDismissRequest = { actions.deleting = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Delete task?") },
            text = { Text("“${t.title}” is removed on all your devices.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { c.repo.delete(Collections.TASKS, t.id) }
                    actions.deleting = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { actions.deleting = null }) { Text("Cancel") } },
        )
    }
    if (actions.adding) {
        ModalBottomSheet(
            onDismissRequest = { actions.adding = false },
            // Open fully: half-open, the pinned Add button would sit below the screen edge.
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) },
        ) {
            val preset = actions.preset
            QuickAddContent(
                projects = projects, subjects = subjects, today = LocalDate.now(),
                initialSubject = preset?.subject, initialDue = if (preset != null) preset.due else LocalDate.now(),
                onAdd = { fields ->
                    scope.launch { c.repo.create(Collections.TASKS, fields) }
                    actions.adding = false
                },
            )
        }
    }
}

@Composable
fun TasksContent(
    tasks: List<Task>,
    projects: List<Project>,
    pending: Set<String>,
    today: LocalDate,
    zone: ZoneId,
    filter: TaskFilter,
    onFilter: (TaskFilter) -> Unit,
    onToggle: (Task) -> Unit,
    onOpen: (Task) -> Unit,
    onDelete: (Task) -> Unit,
    bottomSpace: Dp,
    subjects: List<Subject> = emptyList(),
) {
    val colors = MaterialTheme.colorScheme
    fun day(t: Task): LocalDate? = t.due?.atZone(zone)?.toLocalDate()
    val open = tasks.filter { !it.completed }
    val overdue = open.filter { day(it)?.isBefore(today) == true }.sortedBy { it.sortKey }
    val dueToday = open.filter { day(it) == today }.sortedWith(compareBy<Task>({ it.dueTime == null }, { it.dueTime }, { -it.priority.ordinal }))
    val upcoming = open.filter { day(it)?.isAfter(today) == true }.sortedBy { it.sortKey }
    val someday = open.filter { it.due == null }.sortedByDescending { it.priority.ordinal }
    val done = tasks.filter { it.completed }.sortedByDescending { it.due }
    val projectById = projects.associateBy { it.id }
    val subjectById = subjects.associateBy { it.id }

    val sections: List<Triple<String, List<Task>, Color?>> = when (filter) {
        TaskFilter.Open -> listOf(Triple("Overdue", overdue, colors.error), Triple("Today", dueToday, null), Triple("Upcoming", upcoming, null), Triple("No date", someday, null))
        TaskFilter.Today -> listOf(Triple("Overdue", overdue, colors.error), Triple("Today", dueToday, null))
        TaskFilter.Upcoming -> listOf(Triple("Upcoming", upcoming, null))
        TaskFilter.Someday -> listOf(Triple("No date", someday, null))
        TaskFilter.Done -> listOf(Triple("Completed", done, colors.tertiary))
    }.filter { it.second.isNotEmpty() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomSpace)) {
        item {
            ScreenHeader(
                "Tasks",
                eyebrow = if (open.isEmpty()) "All clear" else "${open.size} open · ${done.size} done",
            )
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Overdue", overdue.size, colors.error, Modifier.weight(1f)) { onFilter(TaskFilter.Today) }
                StatTile("Today", dueToday.size, colors.primary, Modifier.weight(1f)) { onFilter(TaskFilter.Today) }
                StatTile("Later", upcoming.size, colors.secondary, Modifier.weight(1f)) { onFilter(TaskFilter.Upcoming) }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TaskFilter.entries.forEach { f -> Pill(f.label, selected = filter == f, onClick = { onFilter(f) }) }
            }
        }
        if (sections.isEmpty()) item {
            if (tasks.isEmpty()) EmptyState(StormIcons.TaskAlt, "Nothing to do yet", "Tap + to add your first task. It saves on the phone and syncs to your Mac.")
            else EmptyState(StormIcons.TaskAlt, "Nothing here", "No tasks match this filter.")
        }
        sections.forEach { (label, list, color) ->
            item(key = "s-$label") { SectionTitle(label, color = color ?: colors.onSurface, count = list.size, modifier = Modifier.padding(top = 0.dp)) }
            item(key = "c-$label") {
                TaskCard(list, projectById, pending, today, zone, onToggle, onOpen, onDelete, Modifier.padding(horizontal = ScreenPadding), subjectById)
            }
        }
    }
}

@Composable
private fun StatTile(label: String, count: Int, color: Color, modifier: Modifier, onClick: () -> Unit) {
    StormCard(modifier, onClick = onClick, padding = PaddingValues(horizontal = 14.dp, vertical = 14.dp), shape = RoundedCornerShape(20.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.height(10.dp))
        Text(count.toString(), style = MaterialTheme.typography.headlineMedium, color = if (count == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A card of task rows. Swipe right completes, swipe left asks to delete. */
@Composable
fun TaskCard(
    list: List<Task>,
    projectById: Map<String, Project>,
    pending: Set<String>,
    today: LocalDate,
    zone: ZoneId,
    onToggle: (Task) -> Unit,
    onOpen: (Task) -> Unit,
    onDelete: ((Task) -> Unit)?,
    modifier: Modifier = Modifier,
    subjectById: Map<String, Subject> = emptyMap(),
) {
    StormCard(modifier.fillMaxWidth()) {
        list.forEachIndexed { i, t ->
            if (i > 0) CardDivider(start = 60.dp)
            key(t.id) {
                SwipeRow(
                    onSwipeRight = { onToggle(t) },
                    onSwipeLeft = onDelete?.let { d -> { d(t) } },
                    rightDone = t.completed,
                ) {
                    TaskRow(t, t.project?.let { projectById[it] }, t.id in pending, today, zone, onToggle = { onToggle(t) }, onClick = { onOpen(t) },
                        subject = t.subject?.let { subjectById[it] })
                }
            }
        }
    }
}

@Composable
fun SwipeRow(
    onSwipeRight: () -> Unit,
    onSwipeLeft: (() -> Unit)?,
    rightDone: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var width by remember { mutableIntStateOf(1) }
    Box(Modifier.fillMaxWidth().onSizeChanged { width = it.width }) {
        val x = offset.value
        if (x != 0f) {
            val right = x > 0
            val tint = if (right) colors.tertiary else colors.error
            Row(
                Modifier.matchParentSize().background(tint.copy(alpha = (abs(x) / width * 1.6f).coerceIn(0.1f, 0.35f))).padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (right) Arrangement.Start else Arrangement.End,
            ) {
                Icon(if (right) StormIcons.Check else StormIcons.Delete, null, Modifier.size(22.dp), tint = tint)
                Spacer(Modifier.width(8.dp))
                Text(if (right) (if (rightDone) "Reopen" else "Done") else "Delete", style = MaterialTheme.typography.labelLarge, color = tint)
            }
        }
        Box(
            Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }
                .background(colors.surfaceContainer)
                .pointerInput(onSwipeLeft != null) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                val threshold = width * 0.3f
                                when {
                                    offset.value > threshold -> {
                                        offset.animateTo(width.toFloat())
                                        onSwipeRight()
                                        offset.snapTo(0f)
                                    }
                                    offset.value < -threshold && onSwipeLeft != null -> {
                                        offset.animateTo(0f)
                                        onSwipeLeft()
                                    }
                                    else -> offset.animateTo(0f)
                                }
                            }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f) } },
                    ) { change, drag ->
                        change.consume()
                        val next = (offset.value + drag).let { if (onSwipeLeft == null) it.coerceAtLeast(0f) else it }
                        scope.launch { offset.snapTo(next) }
                    }
                },
        ) { content() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskRow(
    task: Task, project: Project?, pending: Boolean, today: LocalDate, zone: ZoneId, onToggle: () -> Unit, onClick: () -> Unit,
    subject: Subject? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundCheck(task.completed, onToggle, ring = priorityColor(task.priority, colors))
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(
                task.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                color = if (task.completed) colors.onSurfaceVariant else colors.onSurface,
            )
            val due = task.due?.atZone(zone)?.toLocalDate()
            if (due != null || project != null || subject != null || task.subtasks.isNotEmpty() || task.priority == Priority.high || task.repeats) {
                Spacer(Modifier.height(5.dp))
                FlowRow(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (due != null) {
                        val late = due.isBefore(today) && !task.completed
                        MetaTag(
                            if (task.dueTime != null) StormIcons.Clock else StormIcons.Calendar,
                            dueLabel(due, today) + (task.dueTime?.let { " · ${it.format(timeFormat)}" } ?: ""),
                            if (late) colors.error else colors.onSurfaceVariant,
                        )
                    }
                    if (task.priority == Priority.high && !task.completed) MetaTag(StormIcons.Flag, "High", colors.secondary)
                    TaskRepeat.label(task.recurrence)?.let { MetaTag(StormIcons.Repeat, it, colors.onSurfaceVariant) }
                    if (task.subtasks.isNotEmpty()) {
                        val all = task.subtasksDone == task.subtasks.size
                        MetaTag(StormIcons.Checklist, "${task.subtasksDone}/${task.subtasks.size}", if (all) colors.tertiary else colors.onSurfaceVariant)
                    }
                    subject?.let { MetaTag(StormIcons.School, it.name, parseHex(it.color) ?: colors.primary) }
                    project?.let {
                        Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background(parseHex(it.color) ?: colors.outline, CircleShape))
                            Spacer(Modifier.width(5.dp))
                            Text(it.name, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (pending) Icon(StormIcons.Pending, "Waiting to sync", Modifier.size(16.dp), tint = colors.outline)
    }
}

@Composable
fun MetaTag(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.10f)).padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(12.dp), tint = color)
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1)
    }
}

/** Bottom sheet body for adding a task quickly: title, when, priority, project. */
@Composable
fun QuickAddContent(
    projects: List<Project>,
    today: LocalDate,
    onAdd: (JsonObject) -> Unit,
    initialTitle: String = "",
    subjects: List<Subject> = emptyList(),
    initialSubject: String? = null,
    initialDue: LocalDate? = today,
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(initialTitle) }
    var due by remember { mutableStateOf(initialDue) }
    var priority by remember { mutableStateOf(Priority.medium) }
    var projectId by remember { mutableStateOf<String?>(null) }
    var subjectId by remember { mutableStateOf(initialSubject) }
    var repeat by remember { mutableStateOf(RecurrenceRule()) }
    var dueTime by remember { mutableStateOf<LocalTime?>(null) }
    val colors = MaterialTheme.colorScheme
    fun submit() {
        val t = title.trim()
        if (t.isEmpty()) return
        onAdd(jsonOf(
            "title" to t, "notes" to "", "completed" to false, "priority" to priority.name,
            "due" to (due?.let { Task.dueAtNoon(it) } ?: ""), "project" to (projectId ?: ""),
            "subject" to (subjectId ?: ""), "recurrence" to repeat.toJson(),
            "dueTime" to ((if (due != null) dueTime else null)?.let { Lesson.formatTime(it) } ?: ""),
        ))
        title = ""
    }

    // The options scroll and the Add button stays pinned underneath them, so a long subject list
    // can neither push the button off the sheet nor squash it when the keyboard takes half the screen.
    Column(Modifier.fillMaxWidth()) {
    Column(
        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
            .padding(horizontal = ScreenPadding).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val presetSubject = initialSubject?.let { id -> subjects.firstOrNull { it.id == id } }
        Text(if (presetSubject != null) "${presetSubject.name} homework" else "New task", style = MaterialTheme.typography.titleLarge)
        SoftField(
            title, { title = it }, "What needs doing?",
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            textStyle = MaterialTheme.typography.titleMedium,
        )
        PillFlow {
            Pill("Today", due == today, { due = today }, icon = StormIcons.Sun)
            Pill("Tomorrow", due == today.plusDays(1), { due = today.plusDays(1) }, icon = StormIcons.Calendar)
            val custom = due != null && due != today && due != today.plusDays(1)
            Pill(if (custom) due!!.format(shortDayFormat) else "Pick date", custom, { pickDate(context, due ?: today) { due = it } }, icon = StormIcons.Calendar)
            Pill("No date", due == null, { due = null; dueTime = null })
        }
        if (due != null) PillFlow {
            Pill("No time", dueTime == null, { dueTime = null }, icon = StormIcons.Clock)
            Pill(dueTime?.format(timeFormat) ?: "Set time", dueTime != null, { pickTime(context, dueTime ?: LocalTime.of(9, 0)) { dueTime = it } })
        }
        RepeatPills(repeat) { repeat = it }
        PillFlow {
            Priority.entries.reversed().forEach { p ->
                val pc = priorityColor(p, colors)
                Pill(p.name.replaceFirstChar { it.uppercase() }, priority == p, { priority = p }, dot = pc, accent = if (p == Priority.low) colors.onSurfaceVariant else pc)
            }
        }
        if (projects.isNotEmpty()) PillFlow {
            projects.forEach { p ->
                Pill(p.name, projectId == p.id, { projectId = if (projectId == p.id) null else p.id }, dot = parseHex(p.color) ?: colors.outline)
            }
        }
        if (subjects.isNotEmpty()) PillFlow {
            subjects.forEach { sub ->
                Pill(sub.name, subjectId == sub.id, { subjectId = if (subjectId == sub.id) null else sub.id }, dot = parseHex(sub.color) ?: colors.outline)
            }
        }
    }
    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
    PrimaryButton(
        "Add task", { submit() },
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(top = 12.dp, bottom = 16.dp),
        enabled = title.isNotBlank(), icon = StormIcons.Add,
    )
    }
}

@Composable
fun TaskForm(
    initial: Task,
    projects: List<Project>,
    onClose: () -> Unit,
    onSave: (JsonObject) -> Unit,
    onDelete: () -> Unit,
    inDialog: Boolean = true,
    subjects: List<Subject> = emptyList(),
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    var title by remember { mutableStateOf(initial.title) }
    var notes by remember { mutableStateOf(initial.notes) }
    var due by remember { mutableStateOf(initial.due?.atZone(zone)?.toLocalDate()) }
    var priority by remember { mutableStateOf(initial.priority) }
    var projectId by remember { mutableStateOf(initial.project) }
    var subjectId by remember { mutableStateOf(initial.subject) }
    var subtasks by remember { mutableStateOf(initial.subtasks) }
    var repeat by remember { mutableStateOf(initial.recurrence ?: RecurrenceRule()) }
    var dueTime by remember { mutableStateOf(initial.dueTime) }
    var reminders by remember { mutableStateOf(initial.reminders.toSet()) }
    val colors = MaterialTheme.colorScheme
    val today = LocalDate.now()

    val save = {
        // Send only what changed (SYNC-SPEC.md), so an edit never overwrites fields changed on the Mac.
        val fields = buildMap<String, Any?> {
            if (title.trim() != initial.title) put("title", title.trim())
            if (notes != initial.notes) put("notes", notes)
            if (due != initial.due?.atZone(zone)?.toLocalDate()) put("due", due?.let { Task.dueAtNoon(it) } ?: "")
            if (priority != initial.priority) put("priority", priority.name)
            if (projectId != initial.project) put("project", projectId ?: "")
            if (subjectId != initial.subject) put("subject", subjectId ?: "")
            val cleaned = subtasks.filter { it.title.isNotBlank() }.map { it.copy(title = it.title.trim()) }
            if (cleaned != initial.subtasks) put("subtasks", Subtask.toJson(cleaned))
            if (repeat != (initial.recurrence ?: RecurrenceRule())) put("recurrence", repeat.toJson())
            val time = if (due == null) null else dueTime
            if (time != initial.dueTime) put("dueTime", time?.let { Lesson.formatTime(it) } ?: "")
            if (reminders != initial.reminders.toSet()) put("reminders", reminders.sorted())
        }
        onSave(jsonOf(*fields.toList().toTypedArray()))
    }
    val body: @Composable ColumnScope.() -> Unit = {
        TitleField(title, { title = it }, "Task title", Modifier.padding(vertical = 8.dp))
        FormSection(StormIcons.Checklist, if (subtasks.isEmpty()) "Steps" else "Steps · ${subtasks.count { it.done }}/${subtasks.size}") {
            SubtaskEditor(subtasks) { subtasks = it }
        }
        FormSection(StormIcons.Calendar, "Due") {
            PillFlow {
                Pill("Today", due == today, { due = today })
                Pill("Tomorrow", due == today.plusDays(1), { due = today.plusDays(1) })
                val custom = due != null && due != today && due != today.plusDays(1)
                Pill(if (custom) due!!.format(shortDayFormat) else "Pick date", custom, { pickDate(context, due ?: today) { due = it } }, icon = StormIcons.Calendar)
                Pill("None", due == null, { due = null; dueTime = null })
            }
            if (due != null) PillFlow {
                Pill("No time", dueTime == null, { dueTime = null }, icon = StormIcons.Clock)
                Pill(dueTime?.format(timeFormat) ?: "Set time", dueTime != null, { pickTime(context, dueTime ?: LocalTime.of(9, 0)) { dueTime = it } })
            }
        }
        if (due != null && dueTime != null) FormSection(StormIcons.Bell, "Remind me") {
            PillFlow {
                val atTime = reminders.isEmpty() || 0 in reminders
                Pill("At time", atTime, { reminders = if (0 in reminders) reminders - 0 else reminders + 0 })
                listOf(10 to "10 min before", 30 to "30 min before", 60 to "1 hour before", 1440 to "1 day before").forEach { (m, label) ->
                    Pill(label, m in reminders, { reminders = if (m in reminders) reminders - m else reminders + m })
                }
            }
            Text("Pick none to be reminded at the time.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        FormSection(StormIcons.Repeat, "Repeat") {
            RepeatPills(repeat, showIcon = false) { repeat = it }
            if (repeat.frequency != Frequency.none) Text(
                "Ticking it off brings the next one back${if (due == null) ", starting from today" else ""}.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
        }
        FormSection(StormIcons.Flag, "Priority") {
            PillFlow {
                Priority.entries.reversed().forEach { p ->
                    val pc = priorityColor(p, colors)
                    Pill(p.name.replaceFirstChar { it.uppercase() }, priority == p, { priority = p }, dot = pc, accent = if (p == Priority.low) colors.onSurfaceVariant else pc)
                }
            }
        }
        if (projects.isNotEmpty()) FormSection(StormIcons.Folder, "Project") {
            PillFlow {
                Pill("None", projectId == null, { projectId = null })
                projects.forEach { p -> Pill(p.name, projectId == p.id, { projectId = p.id }, dot = parseHex(p.color) ?: colors.outline) }
            }
        }
        if (subjects.isNotEmpty() || subjectId != null) FormSection(StormIcons.School, "Homework for") {
            PillFlow {
                Pill("None", subjectId == null, { subjectId = null })
                subjects.forEach { sub -> Pill(sub.name, subjectId == sub.id, { subjectId = sub.id }, dot = parseHex(sub.color) ?: colors.outline) }
            }
        }
        FormSection(StormIcons.Notes, "Notes") {
            SoftField(notes, { notes = it }, "Add details", singleLine = false, minLines = 4)
        }
        DangerButton("Delete task", onDelete)
    }
    if (inDialog) FormScreen("Edit task", title.isNotBlank(), onClose, save, body)
    else FormBody("Edit task", title.isNotBlank(), onClose, save, body)
}

/** Checklist inside a task: tick, rename in place, remove, and add new steps at the bottom. */
@Composable
fun SubtaskEditor(items: List<Subtask>, onChange: (List<Subtask>) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var draft by remember { mutableStateOf("") }
    fun addDraft() {
        val t = draft.trim()
        if (t.isNotEmpty()) onChange(items + Subtask.new(t))
        draft = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items.forEachIndexed { i, st ->
            key(st.id) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundCheck(st.done, { onChange(items.toMutableList().also { it[i] = st.copy(done = !st.done) }) }, ring = colors.outline, size = 20.dp)
                    BasicTextField(
                        value = st.title,
                        onValueChange = { v -> onChange(items.toMutableList().also { it[i] = st.copy(title = v) }) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = if (st.done) colors.onSurfaceVariant else colors.onSurface,
                            textDecoration = if (st.done) TextDecoration.LineThrough else null,
                        ),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                    )
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).clickable { onChange(items.filterIndexed { j, _ -> j != i }) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(StormIcons.Close, "Remove step", Modifier.size(18.dp), tint = colors.onSurfaceVariant) }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = if (items.isEmpty()) 0.dp else 6.dp)) {
            SoftField(
                draft, { draft = it }, "Add a step", Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { addDraft() }),
            )
            Spacer(Modifier.width(8.dp))
            CircleButton(StormIcons.Add, "Add step", { addDraft() })
        }
    }
}

/** Never / Daily / Weekly / Monthly / Custom… for a task. Custom picks "every N days, weeks or months". */
@Composable
fun RepeatPills(rule: RecurrenceRule, showIcon: Boolean = true, onChange: (RecurrenceRule) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    val simple = rule.frequency == Frequency.none || rule.interval <= 1
    PillFlow {
        Pill("Never", rule.frequency == Frequency.none, { onChange(RecurrenceRule()) }, icon = if (showIcon) StormIcons.Repeat else null)
        listOf(Frequency.daily, Frequency.weekly, Frequency.monthly).forEach { f ->
            Pill(TaskRepeat.label(RecurrenceRule(f))!!, simple && rule.frequency == f, { onChange(rule.copy(frequency = f, interval = 1)) })
        }
        Pill(if (simple) "Custom" else TaskRepeat.label(rule)!!, !simple, { custom = true })
    }
    if (custom) CustomRepeatDialog(rule, { custom = false }) { onChange(it); custom = false }
}

@Composable
private fun CustomRepeatDialog(initial: RecurrenceRule, onDismiss: () -> Unit, onDone: (RecurrenceRule) -> Unit) {
    var every by remember { mutableStateOf(maxOf(if (initial.frequency == Frequency.none) 2 else initial.interval, 1)) }
    var unit by remember { mutableStateOf(if (initial.frequency == Frequency.none) Frequency.weekly else initial.frequency) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Repeat every") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircleButton(StormIcons.Remove, "Fewer", { if (every > 1) every-- })
                    Text("$every", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.widthIn(min = 32.dp))
                    CircleButton(StormIcons.Add, "More", { if (every < 99) every++ })
                }
                PillFlow {
                    listOf(Frequency.daily to "days", Frequency.weekly to "weeks", Frequency.monthly to "months").forEach { (f, label) ->
                        Pill(if (every == 1) label.dropLast(1) else label, unit == f, { unit = f })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(initial.copy(frequency = unit, interval = every)) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
