package app.storm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.storm.core.CalendarEvent
import app.storm.core.Forecast
import app.storm.core.WeatherHour
import app.storm.core.Collections
import app.storm.core.Frequency
import app.storm.core.Occurrence
import app.storm.core.Project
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
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.time.format.TextStyle as JTextStyle

/** Expands events into the occurrences that overlap [from, to). */
fun occurrencesBetween(events: List<CalendarEvent>, from: LocalDate, to: LocalDate, zone: ZoneId): List<Occurrence> =
    Recurrence.expand(events, from.atStartOfDay(zone).toInstant(), to.atStartOfDay(zone).toInstant().minusMillis(1), zone)

fun List<Occurrence>.onDay(day: LocalDate, zone: ZoneId): List<Occurrence> {
    val start = day.atStartOfDay(zone).toInstant()
    val end = day.plusDays(1).atStartOfDay(zone).toInstant()
    return filter { it.start < end && (it.end > start || it.start >= start) }.sortedWith(compareBy({ !it.event.allDay }, { it.start }))
}

fun Occurrence.repeats() = event.recurrence?.frequency?.let { it != Frequency.none } == true

@Composable
fun CalendarScreen(bottomSpace: Dp, fabBottom: Dp, mode: CalendarMode = CalendarMode.Calendar, onMode: (CalendarMode) -> Unit = {}) {
    androidx.compose.animation.Crossfade(mode, label = "calendar-mode") { m ->
        if (m == CalendarMode.Timetable) TimetableScreen(bottomSpace, fabBottom, onMode)
        else EventsCalendarScreen(bottomSpace, fabBottom, onMode)
    }
}

@Composable
private fun EventsCalendarScreen(bottomSpace: Dp, fabBottom: Dp, onMode: (CalendarMode) -> Unit) {
    val c = container()
    val events by c.repo.eventsState.collectAsState()
    val projects by c.repo.projectsState.collectAsState()
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    var selectedEpoch by rememberSaveable { mutableStateOf(today.toEpochDay()) }
    val selected = LocalDate.ofEpochDay(selectedEpoch)
    val events2 = rememberEventActions()
    val forecast by c.weather.forecast.collectAsState()

    var view by remember { mutableStateOf(runCatching { CalendarView.valueOf(c.settings.calendarView) }.getOrDefault(CalendarView.Week)) }
    val onView: (CalendarView) -> Unit = { view = it; c.settings.calendarView = it.name }
    val now = LocalDateTime.now()

    Box(Modifier.fillMaxSize()) {
        androidx.compose.animation.Crossfade(view, label = "calendar-view") { v ->
            when (v) {
                CalendarView.Week -> CalendarContent(
                    events = events, projects = projects, selected = selected, today = today, now = now, zone = zone,
                    onSelect = { selectedEpoch = it.toEpochDay() },
                    onOpen = { events2.editing = it },
                    bottomSpace = bottomSpace,
                    onMode = onMode,
                    forecast = forecast,
                    onView = onView,
                )
                CalendarView.Month -> MonthContent(
                    events, projects, selected, today, now, zone,
                    onSelect = { selectedEpoch = it.toEpochDay() }, onOpen = { events2.editing = it },
                    bottomSpace = bottomSpace, onView = onView, onMode = onMode, forecast = forecast,
                )
                CalendarView.Agenda -> AgendaContent(
                    events, projects, today, now, zone, onOpen = { events2.editing = it },
                    bottomSpace = bottomSpace, onView = onView, onMode = onMode,
                )
            }
        }
        // Week keeps its round +; Month and Agenda say which day the event goes on.
        val addDay = if (view == CalendarView.Agenda) today else selected
        StormFab(
            StormIcons.Add, "New event", onClick = { events2.addingOn = addDay },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = fabBottom),
            label = if (view == CalendarView.Week) null else addOnLabel(addDay),
        )
    }
    EventDialogs(events2)
}

/** Open/add state for the event form (shared by Today and Calendar). */
class EventActions {
    var editing by mutableStateOf<Occurrence?>(null)
    var addingOn by mutableStateOf<LocalDate?>(null)
}

@Composable
fun rememberEventActions() = remember { EventActions() }

@Composable
fun EventDialogs(actions: EventActions) {
    val c = container()
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    val editing = actions.editing
    val addingOn = actions.addingOn
    if (editing == null && addingOn == null) return
    fun close() { actions.editing = null; actions.addingOn = null }
    EventForm(
        occurrence = editing, defaultDay = addingOn ?: LocalDate.now(),
        onClose = ::close,
        onSave = { fields ->
            scope.launch {
                if (editing == null) c.repo.create(Collections.EVENTS, fields + jsonOf("timezone" to zone.id, "exceptions" to emptyList<String>()))
                else c.repo.update(Collections.EVENTS, editing.event.id, fields)
            }
            close()
        },
        onSkipDay = editing?.takeIf { it.repeats() }?.let { occ ->
            {
                val skipped = occ.event.exceptions + Recurrence.dayKey(occ.start, zone)
                scope.launch { c.repo.update(Collections.EVENTS, occ.event.id, jsonOf("exceptions" to skipped.sorted())) }
                close()
            }
        },
        onDelete = editing?.let { occ -> { scope.launch { c.repo.delete(Collections.EVENTS, occ.event.id) }; close() } },
    )
}

@Composable
fun CalendarContent(
    events: List<CalendarEvent>,
    projects: List<Project>,
    selected: LocalDate,
    today: LocalDate,
    now: LocalDateTime,
    zone: ZoneId,
    onSelect: (LocalDate) -> Unit,
    onOpen: (Occurrence) -> Unit,
    bottomSpace: Dp,
    onMode: ((CalendarMode) -> Unit)? = null,
    forecast: Forecast? = null,
    onView: ((CalendarView) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val weekStart = selected.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val week = remember(events, weekStart) { occurrencesBetween(events, weekStart, weekStart.plusDays(7), zone) }
    val colorByProject = projects.associate { it.id to parseHex(it.color) }
    val projectName = projects.associate { it.id to it.name }
    val dayEvents = week.onDay(selected, zone)
    val allDay = dayEvents.filter { it.event.allDay }
    val timed = dayEvents.filter { !it.event.allDay }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomSpace)) {
        item {
            ScreenHeader(
                selected.month.getDisplayName(JTextStyle.FULL_STANDALONE, Locale.getDefault()).replaceFirstChar { it.uppercase() },
                eyebrow = "${selected.year} · Week ${selected.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}",
                below = if (onMode != null || onView != null) ({ CalendarHeaderControls(CalendarView.Week, onView, onMode) }) else null,
            ) {
                if (weekStart != today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) {
                    if (onView != null) TodayDateButton(today) { onSelect(today) }
                    else SoftButton("Today", { onSelect(today) }, Modifier.height(44.dp))
                    Spacer(Modifier.width(8.dp))
                }
                CircleButton(StormIcons.Left, "Previous week", { onSelect(selected.minusDays(7)) })
                Spacer(Modifier.width(8.dp))
                CircleButton(StormIcons.Right, "Next week", { onSelect(selected.plusDays(7)) })
            }
        }
        item {
            StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), padding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    for (i in 0L until 7L) {
                        val d = weekStart.plusDays(i)
                        val dots = week.onDay(d, zone).take(3).map { colorByProject[it.event.project] ?: colors.primary }
                        DayCell(d, d == selected, d == today, dots, Modifier.weight(1f)) { onSelect(d) }
                    }
                }
            }
        }
        item {
            val label = when (selected) {
                today -> "Today"
                today.plusDays(1) -> "Tomorrow"
                today.minusDays(1) -> "Yesterday"
                else -> selected.dayOfWeek.getDisplayName(JTextStyle.FULL, Locale.getDefault())
            }
            SectionTitle(label, count = dayEvents.size.takeIf { it > 0 }) {
                forecast.forDay(selected)?.let {
                    WeatherDayTag(it)
                    Text("  ·  ", style = MaterialTheme.typography.bodyMedium, color = colors.outline)
                }
                Text(selected.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
        if (allDay.isNotEmpty()) item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding).padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                allDay.forEach { occ ->
                    val col = colorByProject[occ.event.project] ?: colors.primary
                    Row(
                        Modifier.clip(RoundedCornerShape(14.dp)).background(col.copy(alpha = 0.16f))
                            .border(1.dp, col.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .clickable { onOpen(occ) }.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(StormIcons.Sun, null, Modifier.size(16.dp), tint = col)
                        Spacer(Modifier.width(8.dp))
                        Text(occ.event.title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
        if (timed.isEmpty()) item {
            if (allDay.isEmpty()) EmptyState(StormIcons.Calendar, "Nothing planned", "A free day. Tap + to add an event.")
            else EmptyState(StormIcons.Clock, "No timed events", "Tap + to add something with a time.")
        }
        // The "now" line sits between the last event that started and the next one.
        val showNow = selected == today
        val nowInstant = now.atZone(zone).toInstant()
        var nowShown = false
        timed.forEach { occ ->
            if (showNow && !nowShown && occ.start > nowInstant) {
                nowShown = true
                item(key = "now") { NowLine(now.toLocalTime()) }
            }
            item(key = occ.key) {
                TimelineEvent(occ, colorByProject[occ.event.project] ?: colors.primary, occ.event.project?.let { projectName[it] }, zone,
                    isNow = showNow && occ.start <= nowInstant && occ.end > nowInstant, isPast = occ.end < nowInstant,
                    weather = forecast.forEvent(occ.start, false, zone)) { onOpen(occ) }
            }
        }
        if (showNow && !nowShown && timed.isNotEmpty()) item(key = "now") { NowLine(now.toLocalTime()) }
    }
}

@Composable
private fun DayCell(day: LocalDate, isSelected: Boolean, isToday: Boolean, dots: List<Color>, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.padding(horizontal = 3.dp).clip(RoundedCornerShape(16.dp))
            .then(if (isSelected) Modifier.background(colors.primary) else Modifier)
            .clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            day.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault()).take(3).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) colors.onPrimary.copy(alpha = 0.8f) else colors.onSurfaceVariant, maxLines = 1,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            day.dayOfMonth.toString(), style = MaterialTheme.typography.titleLarge,
            color = when {
                isSelected -> colors.onPrimary
                isToday -> colors.primary
                else -> colors.onSurface
            },
        )
        Spacer(Modifier.height(6.dp))
        Row(Modifier.height(5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            dots.forEach { Box(Modifier.size(5.dp).background(if (isSelected) colors.onPrimary else it, CircleShape)) }
        }
    }
}

@Composable
private fun NowLine(time: LocalTime) {
    val red = MaterialTheme.colorScheme.error
    Row(Modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, top = 2.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(time.format(timeFormat), style = MaterialTheme.typography.labelMedium, color = red, maxLines = 1, softWrap = false, modifier = Modifier.width(TimeColumn))
        Box(Modifier.size(9.dp).background(red, CircleShape))
        Box(Modifier.weight(1f).height(2.dp).background(red.copy(alpha = 0.7f)))
    }
}

@Composable
fun TimelineEvent(occ: Occurrence, color: Color, project: String?, zone: ZoneId, isNow: Boolean, isPast: Boolean, weather: WeatherHour? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val start = occ.start.atZone(zone).toLocalTime()
    val end = occ.end.atZone(zone).toLocalTime()
    Row(Modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, bottom = 10.dp)) {
        Column(Modifier.width(TimeColumn).padding(top = 14.dp, end = 6.dp)) {
            Text(start.format(timeFormat), style = MaterialTheme.typography.titleSmall, color = if (isPast) colors.onSurfaceVariant else colors.onSurface, maxLines = 1, softWrap = false)
            Text(end.format(timeFormat), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        StormCard(
            Modifier.weight(1f), onClick = onClick, shape = RoundedCornerShape(20.dp),
            color = if (isNow) color.copy(alpha = 0.14f) else colors.surfaceContainer,
        ) {
            Row(Modifier.height(IntrinsicSize.Min)) {
                Box(Modifier.padding(vertical = 12.dp).padding(start = 10.dp).width(4.dp).fillMaxHeight().clip(CircleShape).background(if (isPast) color.copy(alpha = 0.4f) else color))
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)) {
                    if (isNow) {
                        Text("NOW", style = MaterialTheme.typography.labelSmall, color = color)
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(
                        occ.event.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = if (isPast) colors.onSurfaceVariant else colors.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val mins = java.time.Duration.between(occ.start, occ.end).toMinutes()
                        val length = when {
                            mins < 60 -> "$mins min"
                            mins % 60 == 0L -> "${mins / 60} h"
                            else -> "${mins / 60} h ${mins % 60} min"
                        }
                        Text(length, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        project?.let {
                            Text("  ·  ", style = MaterialTheme.typography.bodySmall, color = colors.outline)
                            Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (occ.repeats()) {
                            Spacer(Modifier.width(8.dp))
                            Icon(StormIcons.Repeat, "Repeats", Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                        }
                        if (occ.event.reminders.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            Icon(StormIcons.Bell, "Has reminders", Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                }
                if (weather != null && !isPast) WeatherTag(weather, Modifier.padding(top = 12.dp, end = 14.dp))
            }
        }
    }
}

@Composable
fun EventForm(
    occurrence: Occurrence?,
    defaultDay: LocalDate,
    onClose: () -> Unit,
    onSave: (JsonObject) -> Unit,
    onSkipDay: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    inDialog: Boolean = true,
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
    val valid = title.isNotBlank() && !end.isBefore(start)

    val save = {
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
    }

    val body: @Composable ColumnScope.() -> Unit = {
        TitleField(title, { title = it }, "Event title", Modifier.padding(vertical = 8.dp))
        FormSection(StormIcons.Clock, "When") {
            SwitchRow("All day", allDay) { allDay = it }
            TimeLine("Starts") {
                ValueChip(date.format(shortDayFormat), { pickDate(context, date) { d -> if (endDate.isBefore(d) || endDate == date) endDate = d; date = d } })
                if (!allDay) ValueChip(startTime.format(timeFormat), {
                    pickTime(context, startTime) { t ->
                        // Keep the length when the start moves.
                        val length = java.time.Duration.between(LocalDateTime.of(date, startTime), LocalDateTime.of(endDate, endTime))
                        startTime = t
                        val newEnd = LocalDateTime.of(date, t).plus(length)
                        endDate = newEnd.toLocalDate(); endTime = newEnd.toLocalTime()
                    }
                })
            }
            TimeLine("Ends") {
                ValueChip(endDate.format(shortDayFormat), { pickDate(context, endDate) { endDate = it } })
                if (!allDay) ValueChip(endTime.format(timeFormat), { pickTime(context, endTime) { endTime = it } })
            }
            if (end.isBefore(start)) Text("The end is before the start.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        FormSection(StormIcons.Repeat, "Repeat") {
            PillFlow {
                Frequency.entries.forEach { f ->
                    Pill(if (f == Frequency.none) "Never" else f.name.replaceFirstChar { it.uppercase() }, frequency == f, { frequency = f })
                }
            }
            if (frequency != Frequency.none) TimeLine("Until") {
                ValueChip(until?.format(shortDayFormat) ?: "Forever", { pickDate(context, until ?: date.plusMonths(3)) { until = it } }, muted = until == null)
                if (until != null) ValueChip("Forever", { until = null }, muted = true)
            }
        }
        FormSection(StormIcons.Bell, "Remind me") {
            PillFlow {
                listOf(10 to "10 min", 30 to "30 min", 60 to "1 hour", 1440 to "1 day").forEach { (m, label) ->
                    Pill(label, m in reminders, { reminders = if (m in reminders) reminders - m else reminders + m })
                }
            }
            Text("Pick none to use the default from Settings.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FormSection(StormIcons.Notes, "Notes") {
            SoftField(description, { description = it }, "Add details", singleLine = false, minLines = 3)
        }
        if (onSkipDay != null) SoftButton("Skip only this day", onSkipDay, Modifier.fillMaxWidth(), icon = StormIcons.Close)
        if (onDelete != null) DangerButton(if (onSkipDay != null) "Delete every occurrence" else "Delete event", onDelete)
    }
    val heading = if (initial == null) "New event" else "Edit event"
    if (inDialog) FormScreen(heading, valid, onClose, save, body) else FormBody(heading, valid, onClose, save, body)
}

/** Time column width for the timeline; grows with the phone's text size so "08:00" never wraps. */
private val TimeColumn: Dp @Composable get() = (56 * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp + 8.dp

/** Label above, values below; the values wrap onto a new line on narrow screens or with large text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimeLine(label: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}
