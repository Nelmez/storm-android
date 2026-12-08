package app.storm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private val monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy")

/** Week strip on top, the selected day's events below. */
@Composable
fun CalendarScreen(modifier: Modifier) {
    val c = container()
    val events by c.repo.events.collectAsState(initial = emptyList())
    val projects by c.repo.projects.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    var selectedEpoch by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    val selected = LocalDate.ofEpochDay(selectedEpoch)
    val weekStart = selected.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    var editing by remember { mutableStateOf<Occurrence?>(null) }
    var adding by remember { mutableStateOf(false) }

    val weekOccurrences = remember(events, weekStart) {
        Recurrence.expand(events, weekStart.atStartOfDay(zone).toInstant(), weekStart.plusDays(7).atStartOfDay(zone).toInstant().minusMillis(1), zone)
    }
    fun on(day: LocalDate): List<Occurrence> {
        val start = day.atStartOfDay(zone).toInstant()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant()
        return weekOccurrences.filter { it.start < end && it.end >= start }
    }
    val colorByProject = projects.associate { it.id to parseHex(it.color) }
    val dayEvents = on(selected)

    Box(modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                ScreenHeader(selected.format(monthFormat).replaceFirstChar { it.uppercase() }, "Week of ${weekStart.format(dayFormat)}") {
                    IconButton(onClick = { selectedEpoch -= 7 }) { Icon(StormIcons.Left, "Previous week") }
                    TextButton(onClick = { selectedEpoch = today.toEpochDay() }) { Text("Today") }
                    IconButton(onClick = { selectedEpoch += 7 }) { Icon(StormIcons.Right, "Next week") }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (i in 0L until 7L) {
                        val d = weekStart.plusDays(i)
                        DayCell(d, isSelected = d == selected, isToday = d == today, hasEvents = on(d).isNotEmpty(), modifier = Modifier.weight(1f)) {
                            selectedEpoch = d.toEpochDay()
                        }
                    }
                }
            }
            item {
                val label = when (selected) {
                    today -> "Today"
                    today.plusDays(1) -> "Tomorrow"
                    else -> selected.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
                }
                SectionLabel("$label · ${selected.format(dayFormat)}")
            }
            if (dayEvents.isEmpty()) item {
                EmptyState(StormIcons.Calendar, "Nothing planned", "Tap New event to add something on this day.")
            }
            items(dayEvents, key = { it.key }) { occ ->
                EventCard(occ, colorByProject[occ.event.project], zone) { editing = occ }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { adding = true },
            icon = { Icon(StormIcons.Add, null) },
            text = { Text("New event") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (adding || editing != null) {
        EventForm(
            occurrence = editing, defaultDay = selected,
            onClose = { adding = false; editing = null },
            onSave = { fields ->
                val target = editing
                scope.launch {
                    if (target == null) c.repo.create(Collections.EVENTS, fields + jsonOf("timezone" to zone.id, "exceptions" to emptyList<String>()))
                    else c.repo.update(Collections.EVENTS, target.event.id, fields)
                }
                adding = false; editing = null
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
private fun DayCell(day: LocalDate, isSelected: Boolean, isToday: Boolean, hasEvents: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.padding(horizontal = 2.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(3),
            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1,
        )
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.size(40.dp)
                .background(if (isSelected) colors.primary else Color.Transparent, CircleShape)
                .then(if (isToday && !isSelected) Modifier.border(1.5.dp, colors.primary, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                day.dayOfMonth.toString(), style = MaterialTheme.typography.titleSmall,
                color = if (isSelected) colors.onPrimary else colors.onSurface, textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.size(5.dp).background(if (hasEvents) colors.secondary else Color.Transparent, CircleShape))
    }
}

@Composable
private fun EventCard(occ: Occurrence, color: Color?, zone: ZoneId, onClick: () -> Unit) {
    val e = occ.event
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp), color = colors.surfaceContainer,
    ) {
        Row(Modifier.height(IntrinsicSize.Min).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(color ?: colors.primary))
            Column(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp).weight(1f)) {
                Text(e.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                val time = if (e.allDay) "All day"
                else "${occ.start.atZone(zone).toLocalTime().format(timeFormat)} – ${occ.end.atZone(zone).toLocalTime().format(timeFormat)}"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(StormIcons.Clock, null, Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(time, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (e.recurrence?.frequency?.let { it != Frequency.none } == true) {
                        Spacer(Modifier.width(10.dp))
                        Icon(StormIcons.Repeat, "Repeats", Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun EventForm(
    occurrence: Occurrence?,
    defaultDay: LocalDate,
    onClose: () -> Unit,
    onSave: (JsonObject) -> Unit,
    onSkipDay: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val initial: CalendarEvent? = occurrence?.event
    // Editing changes the series, so the form shows the series' first start, not the tapped occurrence.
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

    val start = if (allDay) date.atStartOfDay() else LocalDateTime.of(date, startTime)
    val end = if (allDay) endDate.atTime(LocalTime.of(23, 59, 59)) else LocalDateTime.of(endDate, endTime)

    FormScreen(
        title = if (initial == null) "New event" else "Edit event",
        saveEnabled = title.isNotBlank() && !end.isBefore(start),
        onClose = onClose,
        onSave = {
            val startI = start.atZone(zone).toInstant()
            val endI = end.atZone(zone).toInstant()
            val rule = RecurrenceRule(frequency, initial?.recurrence?.interval ?: 1, until?.atTime(23, 59, 59)?.atZone(zone)?.toInstant())
            // Only changed fields go to the server (SYNC-SPEC.md).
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
        },
    ) {
        OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        FormRow(StormIcons.Clock, "When") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("All day", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(allDay, { allDay = it })
            }
            Text("Starts", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickDate(context, date) { d -> if (!endDate.isAfter(date) || endDate.isBefore(d)) endDate = d; date = d } }) { Text(date.format(dayFormat)) }
                if (!allDay) OutlinedButton(onClick = { pickTime(context, startTime) { startTime = it } }) { Text(startTime.format(timeFormat)) }
            }
            Text("Ends", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickDate(context, endDate) { endDate = it } }) { Text(endDate.format(dayFormat)) }
                if (!allDay) OutlinedButton(onClick = { pickTime(context, endTime) { endTime = it } }) { Text(endTime.format(timeFormat)) }
            }
        }

        FormRow(StormIcons.Repeat, "Repeats") {
            Chips {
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
        }

        FormRow(StormIcons.Bell, "Remind me") {
            Chips {
                listOf(10 to "10 min", 30 to "30 min", 60 to "1 hour", 1440 to "1 day").forEach { (m, label) ->
                    FilterChip(selected = m in reminders, onClick = { reminders = if (m in reminders) reminders - m else reminders + m }, label = { Text(label) })
                }
            }
            Text("Reminders sync with the Mac. Phone notifications come in a later version.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        FormRow(StormIcons.Notes, "Description") {
            OutlinedTextField(description, { description = it }, minLines = 3, placeholder = { Text("Add details") }, modifier = Modifier.fillMaxWidth())
        }

        if (onSkipDay != null) TextButton(onClick = onSkipDay) { Text("Skip only this day") }
        if (onDelete != null) TextButton(onClick = onDelete) {
            Text(if (onSkipDay != null) "Delete every occurrence" else "Delete event", color = MaterialTheme.colorScheme.error)
        }
    }
}
