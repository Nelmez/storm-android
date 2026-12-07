package app.storm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextDecoration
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
    var editing by remember { mutableStateOf<Task?>(null) }
    var adding by remember { mutableStateOf(false) }
    var showDone by rememberSaveable { mutableStateOf(false) }

    val open = tasks.filter { !it.completed }.sortedWith(compareBy<Task>({ it.due == null }, { it.due }, { -it.priority.ordinal }))
    val done = tasks.filter { it.completed }.sortedByDescending { it.due }
    val projectById = projects.associateBy { it.id }

    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 88.dp)) {
            item { ScreenTitle("Tasks", "${open.size} open") }
            if (open.isEmpty()) item { EmptyHint("Nothing to do. Add a task with +.") }
            items(open, key = { it.id }) { t ->
                TaskRow(t, projectById[t.project], t.id in pending,
                    onToggle = { scope.launch { c.repo.update(Collections.TASKS, t.id, jsonOf("completed" to !t.completed)) } },
                    onClick = { editing = t })
            }
            if (done.isNotEmpty()) item {
                TextButton(onClick = { showDone = !showDone }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(if (showDone) "Hide completed (${done.size})" else "Show completed (${done.size})")
                }
            }
            if (showDone) items(done, key = { it.id }) { t ->
                TaskRow(t, projectById[t.project], t.id in pending,
                    onToggle = { scope.launch { c.repo.update(Collections.TASKS, t.id, jsonOf("completed" to !t.completed)) } },
                    onClick = { editing = t })
            }
        }
        FloatingActionButton(onClick = { adding = true }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Icon(StormIcons.Add, contentDescription = "Add task")
        }
    }

    if (adding || editing != null) {
        TaskDialog(
            initial = editing,
            projects = projects,
            onDismiss = { adding = false; editing = null },
            onSave = { fields ->
                val target = editing
                scope.launch {
                    if (target == null) c.repo.create(Collections.TASKS, fields) else c.repo.update(Collections.TASKS, target.id, fields)
                }
                adding = false; editing = null
            },
            onDelete = editing?.let { t -> { scope.launch { c.repo.delete(Collections.TASKS, t.id) }; editing = null } },
        )
    }
}

@Composable
private fun TaskRow(task: Task, project: Project?, pending: Boolean, onToggle: () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = task.completed, onCheckedChange = { onToggle() })
        Column(Modifier.weight(1f)) {
            Text(
                task.title,
                style = MaterialTheme.typography.bodyLarge,
                textDecoration = if (task.completed) TextDecoration.LineThrough else null,
            )
            val sub = buildList {
                task.due?.let { add(dueLabel(it.atZone(ZoneId.systemDefault()).toLocalDate())) }
                if (task.priority == Priority.high) add("High priority")
                project?.let { add(it.name) }
            }.joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        project?.let { Box(Modifier.size(10.dp).background(parseHex(it.color) ?: Color.Gray, CircleShape)) }
        if (pending) {
            Spacer(Modifier.width(8.dp))
            Icon(StormIcons.Pending, contentDescription = "Waiting to sync", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.outline)
        }
    }
}

private fun dueLabel(day: LocalDate): String {
    val today = LocalDate.now()
    return when {
        day == today -> "Today"
        day == today.plusDays(1) -> "Tomorrow"
        day.isBefore(today) -> "Overdue · ${day.format(dayFormat)}"
        else -> day.format(dayFormat)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskDialog(
    initial: Task?,
    projects: List<Project>,
    onDismiss: () -> Unit,
    onSave: (kotlinx.serialization.json.JsonObject) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var due by remember { mutableStateOf(initial?.due?.atZone(ZoneId.systemDefault())?.toLocalDate()) }
    var priority by remember { mutableStateOf(initial?.priority ?: Priority.medium) }
    var projectId by remember { mutableStateOf(initial?.project) }
    var projectMenu by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New task" else "Edit task") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickDate(context, due ?: LocalDate.now()) { due = it } }) {
                        Text(due?.format(dayFormat) ?: "Add due date")
                    }
                    if (due != null) TextButton(onClick = { due = null }) { Text("Clear") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Priority.entries.forEach { p ->
                        FilterChip(selected = priority == p, onClick = { priority = p }, label = { Text(p.name.replaceFirstChar { it.uppercase() }) })
                    }
                }
                if (projects.isNotEmpty()) {
                    ExposedDropdownMenuBox(expanded = projectMenu, onExpandedChange = { projectMenu = it }) {
                        OutlinedTextField(
                            value = projects.firstOrNull { it.id == projectId }?.name ?: "No project",
                            onValueChange = {}, readOnly = true, label = { Text("Project") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(projectMenu) },
                            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        )
                        DropdownMenu(expanded = projectMenu, onDismissRequest = { projectMenu = false }) {
                            DropdownMenuItem(text = { Text("No project") }, onClick = { projectId = null; projectMenu = false })
                            projects.forEach { p ->
                                DropdownMenuItem(text = { Text(p.name) }, onClick = { projectId = p.id; projectMenu = false })
                            }
                        }
                    }
                }
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete task", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = {
                val dueAt = due?.let { Task.dueAtNoon(it) }
                // Send only what changed (SYNC-SPEC.md), so an edit never overwrites fields changed on the Mac.
                val fields = buildMap<String, Any?> {
                    if (initial == null || title.trim() != initial.title) put("title", title.trim())
                    if (initial == null || notes != initial.notes) put("notes", notes)
                    if (initial == null || due != initial.due?.atZone(ZoneId.systemDefault())?.toLocalDate()) put("due", dueAt ?: "")
                    if (initial == null || priority != initial.priority) put("priority", priority.name)
                    if (initial == null || projectId != initial.project) put("project", projectId ?: "")
                    if (initial == null) put("completed", false)
                }
                onSave(jsonOf(*fields.toList().toTypedArray()))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun EmptyHint(text: String) {
    Text(text, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}
