package app.storm.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.storm.core.CalendarEvent
import app.storm.core.Forecast
import app.storm.core.WeatherHour
import app.storm.core.Occurrence
import app.storm.core.Lesson
import app.storm.core.Project
import app.storm.core.Subject
import app.storm.core.Timetable
import app.storm.core.Task
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** What the sync chip in the Today header says. */
data class SyncBadge(val text: String, val kind: Kind) { enum class Kind { Ok, Busy, Waiting, Problem, Off } }

@Composable
fun SyncBadge.color(): Color = when (kind) {
    SyncBadge.Kind.Ok -> MaterialTheme.colorScheme.tertiary
    SyncBadge.Kind.Busy, SyncBadge.Kind.Waiting -> MaterialTheme.colorScheme.secondary
    SyncBadge.Kind.Problem -> MaterialTheme.colorScheme.error
    SyncBadge.Kind.Off -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun TodayScreen(
    bottomSpace: Dp, fabBottom: Dp, onSettings: () -> Unit, onCalendar: () -> Unit, onTasks: () -> Unit, onTimetable: () -> Unit = onCalendar,
    onSearch: () -> Unit = {}, quickAddRequest: Int = 0, onQuickAddHandled: () -> Unit = {},
) {
    val c = container()
    val tasks by c.repo.tasksState.collectAsState()
    val events by c.repo.eventsState.collectAsState()
    val projects by c.repo.projectsState.collectAsState()
    val subjects by c.repo.subjectsState.collectAsState()
    val lessons by c.repo.lessonsState.collectAsState()
    val pending by c.repo.pendingIdsState.collectAsState()
    val sync by c.sync.state.collectAsState()
    val pendingCount by c.repo.pendingCountState.collectAsState()
    val account by c.settings.account.collectAsState()
    val taskActions = rememberTaskActions()
    val eventActions = rememberEventActions()
    val forecast by c.weather.forecast.collectAsState()
    val weatherPrefs by c.weather.settings.collectAsState()

    // The quick-add widget opens the app straight into the new-task sheet.
    LaunchedEffect(quickAddRequest) {
        if (quickAddRequest > 0) { taskActions.add(); onQuickAddHandled() }
    }

    val badge = when {
        account.token == null -> SyncBadge("Not signed in", SyncBadge.Kind.Problem)
        sync.running -> SyncBadge("Syncing", SyncBadge.Kind.Busy)
        sync.needsSignIn -> SyncBadge("Sign in again", SyncBadge.Kind.Problem)
        pendingCount > 0 -> SyncBadge("$pendingCount waiting", SyncBadge.Kind.Waiting)
        sync.lastSuccess != null -> SyncBadge("Synced", SyncBadge.Kind.Ok)
        else -> SyncBadge("Offline", SyncBadge.Kind.Off)
    }

    Box(Modifier.fillMaxSize()) {
        TodayContent(
            now = LocalDateTime.now(), zone = ZoneId.systemDefault(),
            tasks = tasks, events = events, projects = projects, pending = pending, badge = badge,
            onToggle = taskActions.toggle, onOpenTask = taskActions.open, onDeleteTask = taskActions.askDelete,
            onOpenEvent = { eventActions.editing = it },
            onSettings = onSettings, onCalendar = onCalendar, onTasks = onTasks,
            bottomSpace = bottomSpace,
            subjects = subjects, lessons = lessons, onTimetable = onTimetable,
            forecast = forecast, placeName = weatherPrefs.place.name, onSearch = onSearch,
        )
        StormFab(
            StormIcons.Add, "New task", onClick = taskActions.add,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = fabBottom),
        )
    }
    TaskDialogs(taskActions, projects, subjects)
    EventDialogs(eventActions)
}

@Composable
fun TodayContent(
    now: LocalDateTime,
    zone: ZoneId,
    tasks: List<Task>,
    events: List<CalendarEvent>,
    projects: List<Project>,
    pending: Set<String>,
    badge: SyncBadge,
    onToggle: (Task) -> Unit,
    onOpenTask: (Task) -> Unit,
    onDeleteTask: (Task) -> Unit,
    onOpenEvent: (Occurrence) -> Unit,
    onSettings: () -> Unit,
    onCalendar: () -> Unit,
    onTasks: () -> Unit,
    bottomSpace: Dp,
    subjects: List<Subject> = emptyList(),
    lessons: List<Lesson> = emptyList(),
    onTimetable: () -> Unit = onCalendar,
    forecast: Forecast? = null,
    placeName: String = "",
    onSearch: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val today = now.toLocalDate()
    val nowI = now.atZone(zone).toInstant()
    fun day(t: Task): LocalDate? = t.due?.atZone(zone)?.toLocalDate()
    val overdue = tasks.filter { !it.completed && day(it)?.isBefore(today) == true }.sortedBy { it.sortKey }
    val todays = tasks.filter { day(it) == today }.sortedWith(compareBy<Task>({ it.completed }, { it.dueTime == null }, { it.dueTime }, { -it.priority.ordinal }))
    val doneToday = todays.count { it.completed }
    val openToday = todays.size - doneToday
    val occ = remember(events, today) { occurrencesBetween(events, today, today.plusDays(1), zone).onDay(today, zone) }
    val timed = occ.filter { !it.event.allDay }
    val upcoming = timed.filter { it.end > nowI }
    val next = upcoming.firstOrNull()
    val projectById = projects.associateBy { it.id }
    val colorByProject = projects.associate { it.id to parseHex(it.color) }
    val subjectById = subjects.associateBy { it.id }
    val todaysLessons = Timetable.lessonsOn(lessons, today)
    val lessonsLeft = Timetable.lessonsLeft(lessons, now)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomSpace)) {
        item {
            ScreenHeader(
                greeting(now.hour), eyebrow = today.format(longDayFormat),
                below = { StatusChip(badge.text, badge.color(), onClick = onSettings) },
            ) {
                CircleButton(StormIcons.Search, "Search", onSearch)
                Spacer(Modifier.width(8.dp))
                CircleButton(StormIcons.Gear, "Settings", onSettings)
            }
        }
        item {
            HeroCard(openToday, doneToday, overdue.size, upcoming.size, timed.size, onTasks,
                lessonsLeft = lessonsLeft.size, lessonsTotal = todaysLessons.size, lessonTag = lessonTag(lessons, subjectById, now))
        }
        if (forecast?.now(nowI) != null) item {
            WeatherCard(forecast, placeName, nowI, zone, Modifier.padding(horizontal = ScreenPadding).padding(top = 12.dp), onClick = onCalendar)
        }

        item { SectionTitle("Next up") { TextLink("Calendar", onCalendar) } }
        item {
            if (next == null) {
                StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), padding = PaddingValues(18.dp), onClick = onCalendar) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(colors.tertiary, icon = StormIcons.Calendar)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(if (timed.isEmpty()) "No events today" else "That's all for today", style = MaterialTheme.typography.titleSmall)
                            Text(if (timed.isEmpty()) "Nothing on the calendar." else "Nothing else on the calendar.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            } else {
                NextUpCard(next, colorByProject[next.event.project] ?: colors.primary, zone, nowI, forecast.forEvent(next.start, false, zone)) { onOpenEvent(next) }
            }
        }
        val later = upcoming.drop(1)
        if (later.isNotEmpty()) item {
            Column(Modifier.padding(top = 10.dp)) {
                later.take(4).forEach { o ->
                    TimelineEvent(o, colorByProject[o.event.project] ?: colors.primary, o.event.project?.let { projectById[it]?.name }, zone,
                        isNow = o.start <= nowI, isPast = false, weather = forecast.forEvent(o.start, false, zone)) { onOpenEvent(o) }
                }
            }
        }

        if (todaysLessons.isNotEmpty()) {
            item { SectionTitle("Lessons", count = lessonsLeft.size.takeIf { it > 0 }) { TextLink("Timetable", onTimetable) } }
            item { TodayLessonsCard(todaysLessons, subjectById, now, onTimetable, Modifier.padding(horizontal = ScreenPadding)) }
        }

        if (overdue.isNotEmpty()) {
            item { SectionTitle("Overdue", color = colors.error, count = overdue.size) }
            item { TaskCard(overdue, projectById, pending, today, zone, onToggle, onOpenTask, onDeleteTask, Modifier.padding(horizontal = ScreenPadding), subjectById) }
        }
        item { SectionTitle("Today's tasks", count = todays.size.takeIf { it > 0 }) { TextLink("All tasks", onTasks) } }
        item {
            if (todays.isEmpty()) {
                StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), padding = PaddingValues(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(colors.primary, icon = StormIcons.TaskAlt)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("Nothing due today", style = MaterialTheme.typography.titleSmall)
                            Text("Tap + to plan something.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            } else TaskCard(todays, projectById, pending, today, zone, onToggle, onOpenTask, onDeleteTask, Modifier.padding(horizontal = ScreenPadding), subjectById)
        }
    }
}

@Composable
private fun TextLink(text: String, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
    )
}

/**
 * Headline for the summary card: tasks first, then lessons, then events. "All done for today" only once
 * today's tasks are ticked and the last lesson is over; "Nothing planned" only when the day was empty.
 * The Mac has the same wording (Theme.swift todayHeadline).
 */
fun todayHeadline(open: Int, done: Int, eventsLeft: Int, eventsTotal: Int, lessonsLeft: Int = 0, lessonsTotal: Int = 0): String {
    fun events(n: Int) = if (n == 1) "1 event" else "$n events"
    fun lessons(n: Int) = if (n == 1) "1 lesson" else "$n lessons"
    return when {
        open == 1 -> "1 task left"
        open > 1 -> "$open tasks left"
        done > 0 && lessonsLeft > 0 -> "Tasks done, ${lessons(lessonsLeft)} to go"
        lessonsLeft > 0 && lessonsLeft == lessonsTotal -> "${lessons(lessonsLeft)} today"
        lessonsLeft > 0 -> "${lessons(lessonsLeft)} left"
        done > 0 && eventsLeft > 0 -> "Tasks done, ${events(eventsLeft)} to go"
        done > 0 -> "All done for today"
        eventsLeft > 0 && eventsLeft == eventsTotal -> "${events(eventsLeft)} today"
        eventsLeft > 0 -> "${events(eventsLeft)} left today"
        eventsTotal > 0 || lessonsTotal > 0 -> "Done for the day"
        else -> "Nothing planned"
    }
}

/** "Now: Maths until 10:45" or "Next: Maths 10:00" for the summary card, or null when school is over. */
fun lessonTag(lessons: List<Lesson>, subjectById: Map<String, Subject>, now: LocalDateTime): String? {
    val (lesson, isNow) = Timetable.nowOrNext(lessons, now) ?: return null
    val name = subjectById[lesson.subject]?.name?.takeIf { it.isNotBlank() } ?: "Lesson"
    return if (isNow) "Now: $name until ${lesson.end.format(timeFormat)}" else "Next: $name ${lesson.start.format(timeFormat)}"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroCard(
    open: Int, done: Int, overdue: Int, eventsLeft: Int, eventsTotal: Int, onClick: () -> Unit,
    lessonsLeft: Int = 0, lessonsTotal: Int = 0, lessonTag: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val total = open + done
    val progress = if (total == 0) 0f else done.toFloat() / total
    StormCard(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), onClick = onClick,
        color = colors.primaryContainer, shape = RoundedCornerShape(28.dp), padding = PaddingValues(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Today", style = MaterialTheme.typography.labelLarge, color = colors.onPrimaryContainer.copy(alpha = 0.8f))
                Spacer(Modifier.height(4.dp))
                Text(todayHeadline(open, done, eventsLeft, eventsTotal, lessonsLeft, lessonsTotal), style = MaterialTheme.typography.headlineSmall, color = colors.onPrimaryContainer)
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    when {
                        total > 0 -> HeroTag(if (eventsTotal == 1) "1 event" else "$eventsTotal events")
                        eventsTotal > 0 || lessonsTotal > 0 -> HeroTag("No tasks due")
                        else -> HeroTag("No tasks or events")
                    }
                    if (lessonTag != null) HeroTag(lessonTag)
                    if (overdue > 0) HeroTag("$overdue overdue", colors.error)
                }
            }
            if (total > 0) {
                Spacer(Modifier.width(16.dp))
                Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    ProgressRing(progress, Modifier.fillMaxSize(), stroke = 6.dp, track = colors.onPrimaryContainer.copy(alpha = 0.15f), color = colors.primary)
                    Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium, color = colors.onPrimaryContainer)
                }
            }
        }
    }
}

@Composable
private fun HeroTag(text: String, dot: Color? = null) {
    val c = MaterialTheme.colorScheme.onPrimaryContainer
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(c.copy(alpha = 0.10f)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dot != null) {
            Box(Modifier.size(7.dp).background(dot, CircleShape))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = c)
    }
}

@Composable
private fun NextUpCard(occ: Occurrence, color: Color, zone: ZoneId, now: java.time.Instant, weather: WeatherHour?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val start = occ.start.atZone(zone).toLocalTime()
    val end = occ.end.atZone(zone).toLocalTime()
    val mins = java.time.Duration.between(now, occ.start).toMinutes()
    val whenText = when {
        occ.start <= now -> "Happening now"
        mins < 60 -> "In $mins min"
        else -> "In ${mins / 60} h ${mins % 60} min"
    }
    StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), onClick = onClick, padding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.heightIn(min = 52.dp).widthIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(start.format(timeFormat), style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(whenText.uppercase(), style = MaterialTheme.typography.labelSmall, color = color)
                Spacer(Modifier.height(2.dp))
                Text(occ.event.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${start.format(timeFormat)} – ${end.format(timeFormat)}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (weather != null) {
                WeatherTag(weather)
                Spacer(Modifier.width(4.dp))
            }
            Icon(StormIcons.Right, null, tint = colors.onSurfaceVariant)
        }
    }
}
