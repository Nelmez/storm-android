package app.storm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import app.storm.core.CalendarEvent
import app.storm.core.Collections
import app.storm.core.Frequency
import app.storm.core.Occurrence
import app.storm.core.Recurrence
import app.storm.core.RecurrenceRule
import app.storm.core.jsonOf
import app.storm.core.plus
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Week agenda: Monday to Sunday, with arrows to move between weeks. */
@Composable
fun CalendarScreen(modifier: Modifier) {
    val c = container()
    val events by c.repo.events.collectAsState(initial = emptyList())
    val projects by c.repo.projects.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    var weekStartEpoch by rememberSaveable {
        mutableStateOf(LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay())
    }
    val weekStart = LocalDate.ofEpochDay(weekStartEpoch)
    var editing by remember { mutableStateOf<Occurrence?>(null) }
    var addingOn by remember { mutableStateOf<LocalDate?>(null) }

    val occurrences = remember(events, weekStartEpoch) {
        Recurrence.expand(events, weekStart.atStartOfDay(zone).toInstant(), weekStart.plusDays(7).atStartOfDay(zone).toInstant().minusMillis(1), zone)
    }
    val colorByProject = projects.associate { it.id to parseHex(it.color) }

    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ScreenTitle("Calendar", "${weekStart.format(dayFormat)} – ${weekStart.plusDays(6).format(dayFormat)}")
                    }
                    IconButton(onClick = { weekStartEpoch -= 7 }) { Icon(StormIcons.Left, "Previous week") }
                    TextButton(onClick = {
                        weekStartEpoch = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
                    }) { Text("Today") }
                    IconButton(onClick = { weekStartEpoch += 7 }) { Icon(StormIcons.Right, "Next week") }
                }
            }
            for (offset in 0L until 7L) {
                val day = weekStart.plusDays(offset)
                val dayStart = day.atStartOfDay(zone).toInstant()
                val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant()
                val onDay = occurrences.filter { it.start < dayEnd && it.end >= dayStart }
                item(key = "h$offset") {
                    Text(
                        day.format(dayHeaderFormat) + if (day == LocalDate.now()) " · Today" else "",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (day == LocalDate.now()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().clickable { addingOn = day }.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(onDay, key = { "$offset-${it.key}" }) { occ ->
                    EventRow(occ, colorByProject[occ.event.project], zone) { editing = occ }
                }
            }
        }
        FloatingActionButton(onClick = { addingOn = LocalDate.now() }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
            Icon(StormIcons.Add, contentDescription = "Add event")
        }
    }

    val day = addingOn
    if (day != null || editing != null) {
        EventDialog(
            occurrence = editing,
            defaultDay = day ?: LocalDate.now(),
            onDismiss = { addingOn = null; editing = null },
            onSave = { fields ->
                val target = editing
                scope.launch {
                    if (target == null) c.repo.create(Collections.EVENTS, fields + jsonOf("timezone" to zone.id, "exceptions" to emptyList<String>()))
                    else c.repo.update(Collections.EVENTS, target.event.id, fields)
                }
                addingOn = null; editing = null
            },
            onSkipDay = editing?.takeIf { it.event.recurrence?.frequency.let { f -> f != null && f != Frequency.none } }?.let { occ ->
                {
                    val skipped = occ.event.exceptions + Recurrence.dayKey(occ.start, zone)
                    scope.launch { c.repo.update(Collections.EVENTS, occ.event.id, jsonOf("exceptions" to skipped.sorted())) }
                    editing = null
                }
            },
            onDelete = editing?.let { occ -> { scope.launch { c.repo.delete(Collections.EVENTS, occ.event.id) }; editing = null } },
        )
    }
}

@Composable
private fun EventRow(occ: Occurrence, color: Color?, zone: ZoneId, onClick: () -> Unit) {
    val e = occ.event
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 6.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(color ?: MaterialTheme.colorScheme.primary))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(e.title, style = MaterialTheme.typography.bodyLarge)
            val time = if (e.allDay) "All day" else "${occ.start.atZone(zone).toLocalTime().format(timeFormat)} – ${occ.end.atZone(zone).toLocalTime().format(timeFormat)}"
            val repeat = e.recurrence?.frequency?.takeIf { it != Frequency.none }?.let { " · repeats ${it.name}" } ?: ""
            Text(time + repeat, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EventDialog(
    occurrence: Occurrence?,
    defaultDay: LocalDate,
    onDismiss: () -> Unit,
    onSave: (JsonObject) -> Unit,
    onSkipDay: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val initial: CalendarEvent? = occurrence?.event
    // Editing changes the series, so the dialog shows the series' first start, not the tapped occurrence.
    val start0 = initial?.start?.atZone(zone)?.toLocalDateTime() ?: defaultDay.atTime(9, 0)
    val end0 = initial?.end?.atZone(zone)?.toLocalDateTime() ?: defaultDay.atTime(10, 0)

    var title by remember { mutableStateOf(initial?.title ?: "") }
    var description by remember { mutableStateOf(initial?.description ?: "") }
    var date by remember { mutableStateOf(start0.toLocalDate()) }
    var startTime by remember { mutableStateOf(start0.toLocalTime()) }
    var endDate by remember { mutableStateOf(end0.toLocalDate()) }
    var endTime by remember { mutableStateOf(end0.toLocalTime()) }
    var allDay by remember { mutableStateOf(initial?.allDay ?: false) }
    var frequency by remember { mutableStateOf(initial?.recurrence?.frequency ?: Frequency.none) }
    var until by remember { mutableStateOf(initial?.recurrence?.endDate?.atZone(zone)?.toLocalDate()) }
    var reminders by remember { mutableStateOf(initial?.reminders?.toSet() ?: emptySet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New event" else "Edit event") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it }, label = { Text("Description") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("All day", Modifier.weight(1f)); Switch(allDay, { allDay = it })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickDate(context, date) { d -> if (endDate.isBefore(d) || endDate == date) endDate = d; date = d } }) { Text(date.format(dayFormat)) }
                    if (!allDay) OutlinedButton(onClick = { pickTime(context, startTime) { startTime = it } }) { Text(startTime.format(timeFormat)) }
                }
                Text("Ends", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickDate(context, endDate) { endDate = it } }) { Text(endDate.format(dayFormat)) }
                    if (!allDay) OutlinedButton(onClick = { pickTime(context, endTime) { endTime = it } }) { Text(endTime.format(timeFormat)) }
                }
                Text("Repeats", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Frequency.entries.forEach { f ->
                        FilterChip(selected = frequency == f, onClick = { frequency = f },
                            label = { Text(if (f == Frequency.none) "Never" else f.name.replaceFirstChar { it.uppercase() }) })
                    }
                }
                if (frequency != Frequency.none) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickDate(context, until ?: date.plusMonths(3)) { until = it } }) {
                        Text(until?.let { "Until ${it.format(dayFormat)}" } ?: "Forever")
                    }
                    if (until != null) TextButton(onClick = { until = null }) { Text("Forever") }
                }
                Text("Remind me", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(10, 30, 60, 1440).forEach { m ->
                        FilterChip(selected = m in reminders, onClick = { reminders = if (m in reminders) reminders - m else reminders + m },
                            label = { Text(if (m == 1440) "1 day" else if (m == 60) "1 h" else "$m min") })
                    }
                }
                Text("Reminders sync with the Mac; phone notifications come in the next version.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (onSkipDay != null) TextButton(onClick = onSkipDay) { Text("Skip only this day") }
                if (onDelete != null) TextButton(onClick = onDelete) {
                    Text(if (onSkipDay != null) "Delete every occurrence" else "Delete event", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            val start = if (allDay) date.atStartOfDay() else LocalDateTime.of(date, startTime)
            val end = if (allDay) endDate.atTime(LocalTime.of(23, 59, 59)) else LocalDateTime.of(endDate, endTime)
            TextButton(enabled = title.isNotBlank() && !end.isBefore(start), onClick = {
                val startI = start.atZone(zone).toInstant()
                val endI = end.atZone(zone).toInstant()
                val rule = RecurrenceRule(frequency, initial?.recurrence?.interval ?: 1, until?.atTime(23, 59, 59)?.atZone(zone)?.toInstant())
                val fields = buildMap<String, Any?> {
                    if (initial == null || title.trim() != initial.title) put("title", title.trim())
                    if (initial == null || description != initial.description) put("description", description)
                    if (initial == null || startI != initial.start) put("start", startI)
                    if (initial == null || endI != initial.end) put("end", endI)
                    if (initial == null || allDay != initial.allDay) put("allDay", allDay)
                    if (initial == null || rule != (initial.recurrence ?: RecurrenceRule())) put("recurrence", rule.toJson())
                    if (initial == null || reminders != initial.reminders.toSet()) put("reminders", reminders.sorted().ifEmpty { null })
                }
                onSave(jsonOf(*fields.toList().toTypedArray()))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
