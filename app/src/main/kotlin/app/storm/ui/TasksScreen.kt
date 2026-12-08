package app.storm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.storm.core.Collections
import app.storm.core.Priority
import app.storm.core.Project
import app.storm.core.Task
import app.storm.core.jsonOf
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun TasksScreen(modifier: Modifier) {
    val c = container()
    val tasks by c.repo.tasks.collectAsState(initial = emptyList())
    val projects by c.repo.projects.collectAsState(initial = emptyList())
    val pending by c.repo.pendingIds.collectAsState(initial = emptySet())
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    var editing by remember { mutableStateOf<Task?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    var quick by rememberSaveable { mutableStateOf("") }

    val today = LocalDate.now()
    fun day(t: Task): LocalDate? = t.due?.atZone(zone)?.toLocalDate()
    val open = tasks.filter { !it.completed }
    val overdue = open.filter { day(it)?.isBefore(today) == true }.sortedBy { it.due }
    val dueToday = open.filter { day(it) == today }.sortedByDescending { it.priority.ordinal }
    val upcoming = open.filter { day(it)?.isAfter(today) == true }.sortedBy { it.due }
    val someday = open.filter { it.due == null }.sortedByDescending { it.priority.ordinal }
    val done = tasks.filter { it.completed }.sortedByDescending { it.due }
    val projectById = projects.associateBy { it.id }
    val errorColor = MaterialTheme.colorScheme.error

    fun toggle(t: Task) = scope.launch { c.repo.update(Collections.TASKS, t.id, jsonOf("completed" to !t.completed)) }
    fun addQuick() {
        val title = quick.trim()
        if (title.isEmpty()) return
        quick = ""
        scope.launch { c.repo.create(Collections.TASKS, jsonOf("title" to title, "notes" to "", "completed" to false, "priority" to "medium")) }
    }

    val summary = when {
        open.isEmpty() -> "All clear"
        overdue.isNotEmpty() -> "${open.size} open · ${overdue.size} overdue"
        else -> "${open.size} open"
    }

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { ScreenHeader("Tasks", summary) }
        item {
            OutlinedTextField(
                value = quick, onValueChange = { quick = it },
                placeholder = { Text("Add a task") }, singleLine = true,
                shape = RoundedCornerShape(28.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { addQuick() }),
                trailingIcon = { IconButton(onClick = { addQuick() }, enabled = quick.isNotBlank()) { Icon(StormIcons.Add, "Add") } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }
        if (tasks.isEmpty()) item {
            EmptyState(StormIcons.Check, "Nothing to do", "Type above to add your first task. It saves on the phone and syncs to your Mac.")
        }

        fun section(label: String, list: List<Task>, labelColor: Color? = null) {
            if (list.isEmpty()) return
            item(key = "s-$label") { SectionLabel(label, labelColor ?: MaterialTheme.colorScheme.onSurfaceVariant) }
            item(key = "c-$label") {
                GroupCard {
                    list.forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 60.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        TaskRow(t, projectById[t.project], t.id in pending, today, zone, onToggle = { toggle(t) }, onClick = { editing = t })
                    }
                }
            }
        }
        section("Overdue", overdue, errorColor)
        section("Today", dueToday)
        section("Upcoming", upcoming)
        section("No date", someday)

        if (done.isNotEmpty()) {
            item(key = "toggle-done") {
                TextButton(onClick = { showDone = !showDone }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(if (showDone) "Hide completed (${done.size})" else "Show completed (${done.size})")
                }
            }
            if (showDone) item(key = "c-done") {
                GroupCard {
                    done.forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 60.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        TaskRow(t, projectById[t.project], t.id in pending, today, zone, onToggle = { toggle(t) }, onClick = { editing = t })
                    }
                }
            }
        }
    }

    editing?.let { target ->
        TaskForm(
            initial = target, projects = projects,
            onClose = { editing = null },
            onSave = { fields -> scope.launch { c.repo.update(Collections.TASKS, target.id, fields) }; editing = null },
            onDelete = { scope.launch { c.repo.delete(Collections.TASKS, target.id) }; editing = null },
        )
    }
}

@Composable
private fun TaskRow(task: Task, project: Project?, pending: Boolean, today: LocalDate, zone: ZoneId, onToggle: () -> Unit, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = task.completed, onCheckedChange = { onToggle() })
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(
                task.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                color = if (task.completed) colors.onSurfaceVariant else colors.onSurface,
            )
            val due = task.due?.atZone(zone)?.toLocalDate()
            if (due != null || project != null || task.priority == Priority.high) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (due != null) Text(
                        dueLabel(due, today), style = MaterialTheme.typography.bodySmall,
                        color = if (due.isBefore(today) && !task.completed) colors.error else colors.onSurfaceVariant,
                    )
                    if (task.priority == Priority.high) Text("High", style = MaterialTheme.typography.labelSmall, color = colors.secondary)
                    project?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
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

private fun dueLabel(day: LocalDate, today: LocalDate): String = when {
    day == today -> "Today"
    day == today.plusDays(1) -> "Tomorrow"
    day == today.minusDays(1) -> "Yesterday"
    else -> day.format(dayFormat)
}

@Composable
private fun TaskForm(
    initial: Task,
    projects: List<Project>,
    onClose: () -> Unit,
    onSave: (kotlinx.serialization.json.JsonObject) -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    var title by remember { mutableStateOf(initial.title) }
    var notes by remember { mutableStateOf(initial.notes) }
    var due by remember { mutableStateOf(initial.due?.atZone(zone)?.toLocalDate()) }
    var priority by remember { mutableStateOf(initial.priority) }
    var projectId by remember { mutableStateOf(initial.project) }

    FormScreen(
        title = "Edit task", saveEnabled = title.isNotBlank(), onClose = onClose,
        onSave = {
            // Send only what changed (SYNC-SPEC.md), so an edit never overwrites fields changed on the Mac.
            val fields = buildMap<String, Any?> {
                if (title.trim() != initial.title) put("title", title.trim())
                if (notes != initial.notes) put("notes", notes)
                if (due != initial.due?.atZone(zone)?.toLocalDate()) put("due", due?.let { Task.dueAtNoon(it) } ?: "")
                if (priority != initial.priority) put("priority", priority.name)
                if (projectId != initial.project) put("project", projectId ?: "")
            }
            onSave(jsonOf(*fields.toList().toTypedArray()))
        },
    ) {
        OutlinedTextField(title, { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
        FormRow(StormIcons.Notes, "Notes") {
            OutlinedTextField(notes, { notes = it }, minLines = 3, placeholder = { Text("Add details") }, modifier = Modifier.fillMaxWidth())
        }
        FormRow(StormIcons.Calendar, "Due date") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickDate(context, due ?: LocalDate.now()) { due = it } }) { Text(due?.format(dayFormat) ?: "No date") }
                if (due != null) TextButton(onClick = { due = null }) { Text("Clear") }
            }
        }
        FormRow(StormIcons.Check, "Priority") {
            Chips {
                Priority.entries.forEach { p ->
                    FilterChip(selected = priority == p, onClick = { priority = p }, label = { Text(p.name.replaceFirstChar { it.uppercase() }) })
                }
            }
        }
        if (projects.isNotEmpty()) FormRow(StormIcons.Folder, "Project") {
            Chips {
                FilterChip(selected = projectId == null, onClick = { projectId = null }, label = { Text("None") })
                projects.forEach { p ->
                    FilterChip(selected = projectId == p.id, onClick = { projectId = p.id }, label = { Text(p.name) })
                }
            }
        }
        TextButton(onClick = onDelete) { Text("Delete task", color = MaterialTheme.colorScheme.error) }
    }
}
