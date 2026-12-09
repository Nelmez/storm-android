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
import app.storm.core.Occurrence
import app.storm.core.Project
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
fun TodayScreen(bottomSpace: Dp, fabBottom: Dp, onSettings: () -> Unit, onCalendar: () -> Unit, onTasks: () -> Unit) {
    val c = container()
    val tasks by c.repo.tasks.collectAsState(initial = emptyList())
    val events by c.repo.events.collectAsState(initial = emptyList())
    val projects by c.repo.projects.collectAsState(initial = emptyList())
    val pending by c.repo.pendingIds.collectAsState(initial = emptySet())
    val sync by c.sync.state.collectAsState()
    val pendingCount by c.repo.pendingCount.collectAsState(initial = 0)
    val account by c.settings.account.collectAsState()
    val taskActions = rememberTaskActions()
    val eventActions = rememberEventActions()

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
        )
        GradientFab(
            StormIcons.Add, "New task", onClick = taskActions.add,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = fabBottom),
        )
    }
    TaskDialogs(taskActions, projects)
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
) {
    val colors = MaterialTheme.colorScheme
    val today = now.toLocalDate()
    val nowI = now.atZone(zone).toInstant()
    fun day(t: Task): LocalDate? = t.due?.atZone(zone)?.toLocalDate()
    val overdue = tasks.filter { !it.completed && day(it)?.isBefore(today) == true }.sortedBy { it.due }
    val todays = tasks.filter { day(it) == today }.sortedWith(compareBy({ it.completed }, { -it.priority.ordinal }))
    val doneToday = todays.count { it.completed }
    val openToday = todays.size - doneToday
    val occ = remember(events, today) { occurrencesBetween(events, today, today.plusDays(1), zone).onDay(today, zone) }
    val timed = occ.filter { !it.event.allDay }
    val upcoming = timed.filter { it.end > nowI }
    val next = upcoming.firstOrNull()
    val projectById = projects.associateBy { it.id }
    val colorByProject = projects.associate { it.id to parseHex(it.color) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomSpace)) {
        item {
            ScreenHeader(
                greeting(now.hour), eyebrow = today.format(longDayFormat),
                below = { StatusChip(badge.text, badge.color(), onClick = onSettings) },
            ) {
                CircleButton(StormIcons.Gear, "Settings", onSettings)
            }
        }
        item { HeroCard(openToday, doneToday, overdue.size, upcoming.size, onTasks) }

        item { SectionTitle("Next up") { TextLink("Calendar", onCalendar) } }
        item {
            if (next == null) {
                StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), padding = PaddingValues(18.dp), onClick = onCalendar) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(colors.tertiary, icon = StormIcons.Calendar)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(if (timed.isEmpty()) "No events today" else "That's all for today", style = MaterialTheme.typography.titleSmall)
                            Text("Your evening is free.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            } else {
                NextUpCard(next, colorByProject[next.event.project] ?: colors.primary, zone, nowI) { onOpenEvent(next) }
            }
        }
        val later = upcoming.drop(1)
        if (later.isNotEmpty()) item {
            Column(Modifier.padding(top = 10.dp)) {
                later.take(4).forEach { o ->
                    TimelineEvent(o, colorByProject[o.event.project] ?: colors.primary, o.event.project?.let { projectById[it]?.name }, zone,
                        isNow = o.start <= nowI, isPast = false) { onOpenEvent(o) }
                }
            }
        }

        if (overdue.isNotEmpty()) {
            item { SectionTitle("Overdue", color = colors.error, count = overdue.size) }
            item { TaskCard(overdue, projectById, pending, today, zone, onToggle, onOpenTask, onDeleteTask, Modifier.padding(horizontal = ScreenPadding)) }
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
            } else TaskCard(todays, projectById, pending, today, zone, onToggle, onOpenTask, onDeleteTask, Modifier.padding(horizontal = ScreenPadding))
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

@Composable
private fun HeroCard(open: Int, done: Int, overdue: Int, events: Int, onClick: () -> Unit) {
    val brand = LocalStorm.current
    val total = open + done
    val progress = if (total == 0) 0f else done.toFloat() / total
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).clip(shape)
            .background(brand.brand)
            .drawBehind {
                // Soft light blobs for depth.
                val r1 = 120.dp.toPx()
                val c1 = Offset(size.width - 24.dp.toPx(), 0f)
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.24f), Color.Transparent), center = c1, radius = r1), r1, c1)
                val r2 = 110.dp.toPx()
                val c2 = Offset(0f, size.height)
                drawCircle(Brush.radialGradient(listOf(Color(0xFFFFB547).copy(alpha = 0.30f), Color.Transparent), center = c2, radius = r2), r2, c2)
            }
            .clickable(onClick = onClick),
    ) {
        Row(Modifier.fillMaxWidth().padding(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("TODAY", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.75f))
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        total == 0 -> "A clear day"
                        open == 0 -> "All done"
                        open == 1 -> "1 task left"
                        else -> "$open tasks left"
                    },
                    style = MaterialTheme.typography.headlineMedium, color = Color.White,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HeroTag(if (events == 1) "1 event" else "$events events")
                    if (overdue > 0) HeroTag("$overdue overdue", Color(0xFFFFD08A))
                }
            }
            Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                ProgressRing(progress, Modifier.fillMaxSize(), stroke = 9.dp, track = Color.White.copy(alpha = 0.22f), color = Color.White)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.titleLarge, color = Color.White)
                    Text("done", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.75f))
                }
            }
        }
    }
}

@Composable
private fun HeroTag(text: String, color: Color = Color.White) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = color,
        modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.16f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

@Composable
private fun NextUpCard(occ: Occurrence, color: Color, zone: ZoneId, now: java.time.Instant, onClick: () -> Unit) {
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
            Icon(StormIcons.Right, null, tint = colors.onSurfaceVariant)
        }
    }
}
