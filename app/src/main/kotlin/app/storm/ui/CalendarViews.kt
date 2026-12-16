package app.storm.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.storm.core.CalendarEvent
import app.storm.core.Forecast
import app.storm.core.Occurrence
import app.storm.core.Project
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.time.format.TextStyle as JTextStyle

/** How the Calendar tab lays out events. Remembered on this phone (Settings.calendarView). */
enum class CalendarView(val label: String) { Week("Week"), Month("Month"), Agenda("Agenda") }

private val CalendarView.icon: ImageVector
    get() = when (this) {
        CalendarView.Week -> ViewIcons.Week
        CalendarView.Month -> ViewIcons.Month
        CalendarView.Agenda -> ViewIcons.Agenda
    }

private object ViewIcons {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(pathData = androidx.compose.ui.graphics.vector.addPathNodes(path), fill = androidx.compose.ui.graphics.SolidColor(Color.Black))
        .build()

    val Week = icon("view_week", "M3 5h4v14H3zm7 0h4v14h-4zm7 0h4v14h-4z")
    val Month = icon("view_month", "M4 4h4v4H4zm6 0h4v4h-4zm6 0h4v4h-4zM4 10h4v4H4zm6 0h4v4h-4zm6 0h4v4h-4zM4 16h4v4H4zm6 0h4v4h-4zm6 0h4v4h-4z")
    val Agenda = icon("view_agenda", "M3 5h3v3H3zm5 .5h13v2H8zM3 10.5h3v3H3zm5 .5h13v2H8zM3 16h3v3H3zm5 .5h13v2H8z")
}

/** Three-way icon toggle: week strip, month grid, agenda list. Same height as the Calendar/Timetable pills. */
@Composable
fun CalendarViewSwitch(view: CalendarView, onView: (CalendarView) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.height(36.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, colors.outlineVariant, RoundedCornerShape(8.dp)).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        CalendarView.entries.forEach { v ->
            val on = v == view
            Box(
                Modifier.fillMaxHeight().width(40.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (on) colors.primaryContainer else Color.Transparent)
                    .clickable { onView(v) },
                contentAlignment = Alignment.Center,
            ) { Icon(v.icon, "${v.label} view", Modifier.size(18.dp), tint = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant) }
        }
    }
}

/** Calendar/Timetable pills plus the view toggle; the toggle drops to its own line when space runs out. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarHeaderControls(view: CalendarView, onView: ((CalendarView) -> Unit)?, onMode: ((CalendarMode) -> Unit)?) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onMode != null) CalendarModeSwitch(CalendarMode.Calendar, onMode)
        if (onView != null) {
            if (onMode != null) Spacer(Modifier.weight(1f))
            CalendarViewSwitch(view, onView)
        }
    }
}

/** Round header button showing today's day number, like a desk calendar page. Jumps back to today. */
@Composable
fun TodayDateButton(today: LocalDate, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    // Fixed size inside a fixed box: it is an icon, so it does not follow the phone's text size.
    val fontSize = with(LocalDensity.current) { 11.dp.toSp() }
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(colors.surfaceContainerHigh).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(24.dp).border(1.5.dp, colors.onSurfaceVariant, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            Text(today.dayOfMonth.toString(), fontSize = fontSize, fontWeight = FontWeight.Bold, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
    }
}

fun monthTitle(month: YearMonth): String =
    month.month.getDisplayName(JTextStyle.FULL_STANDALONE, Locale.getDefault()).replaceFirstChar { it.uppercase() }

private val addDayFormat: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

/** Label of the add button in Month and Agenda: says which day the new event goes on. */
fun addOnLabel(day: LocalDate): String = "Add ${day.format(addDayFormat)}"

// ---------------------------------------------------------------- Agenda

/** One agenda line: start time, coloured bar, title with "start – end" below. */
@Composable
fun AgendaRow(occ: Occurrence, day: LocalDate, color: Color, zone: ZoneId, isPast: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val start = occ.start.atZone(zone)
    val end = occ.end.atZone(zone)
    val startsToday = start.toLocalDate() == day
    val endsToday = end.toLocalDate() == day
    val left = when {
        occ.event.allDay -> "All day"
        startsToday -> start.toLocalTime().format(timeFormat)
        else -> "…"
    }
    val range = when {
        occ.event.allDay -> if (start.toLocalDate() == end.toLocalDate()) "All day" else "${start.toLocalDate().format(shortDayFormat)} – ${end.toLocalDate().format(shortDayFormat)}"
        startsToday && endsToday -> "${start.toLocalTime().format(timeFormat)} – ${end.toLocalTime().format(timeFormat)}"
        startsToday -> "${start.toLocalTime().format(timeFormat)} – ${end.format(shortDayFormat)} ${end.toLocalTime().format(timeFormat)}"
        else -> "Until ${if (endsToday) end.toLocalTime().format(timeFormat) else end.format(shortDayFormat)}"
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = ScreenPadding, vertical = 12.dp).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            left, style = MaterialTheme.typography.titleSmall, maxLines = 2, modifier = Modifier.width(AgendaTimeColumn).padding(top = 2.dp),
            color = if (isPast) colors.onSurfaceVariant else colors.onSurface,
        )
        Box(Modifier.padding(vertical = 2.dp).width(4.dp).fillMaxHeight().clip(CircleShape).background(if (isPast) color.copy(alpha = 0.45f) else color))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                occ.event.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (isPast) colors.onSurfaceVariant else colors.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(range, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f, fill = false))
                if (occ.repeats()) {
                    Spacer(Modifier.width(8.dp))
                    Icon(StormIcons.Repeat, "Repeats", Modifier.size(14.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

private val AgendaTimeColumn: Dp @Composable get() = (52 * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp + 8.dp

@Composable
private fun DayHeading(day: LocalDate, today: LocalDate) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (day == today) {
            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(colors.primary).padding(horizontal = 10.dp, vertical = 4.dp)) {
                Text("Today", style = MaterialTheme.typography.labelLarge, color = colors.onPrimary)
            }
            Spacer(Modifier.width(10.dp))
        }
        Text(day.format(shortDayFormat), style = MaterialTheme.typography.titleSmall, color = if (day == today) colors.onSurface else colors.onSurfaceVariant)
    }
}

/**
 * Agenda: every day that has something, under a date heading, scrolling both ways without end.
 * The header stays put and its title follows the month you are looking at.
 */
@Composable
fun AgendaContent(
    events: List<CalendarEvent>,
    projects: List<Project>,
    today: LocalDate,
    now: java.time.LocalDateTime,
    zone: ZoneId,
    onOpen: (Occurrence) -> Unit,
    bottomSpace: Dp,
    onView: ((CalendarView) -> Unit)? = null,
    onMode: ((CalendarMode) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    var daysBack by remember { mutableLongStateOf(30L) }
    var daysAhead by remember { mutableLongStateOf(120L) }
    val from = today.minusDays(daysBack)
    val to = today.plusDays(daysAhead)
    val occurrences = remember(events, from, to) { occurrencesBetween(events, from, to, zone) }
    val colorByProject = projects.associate { it.id to parseHex(it.color) }
    // Days with something on them, plus today so "now" always has a place in the list.
    val days = remember(occurrences, from, to, today) {
        generateSequence(from) { it.plusDays(1) }.takeWhile { it < to }
            .map { it to occurrences.onDay(it, zone) }
            .filter { (d, list) -> list.isNotEmpty() || d == today }
            .toList()
    }
    val todayIndex = days.indexOfFirst { it.first >= today }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = todayIndex)
    val scope = rememberCoroutineScope()

    // Load more when either end comes into view. Items are keyed by date, so adding days above keeps your place.
    LaunchedEffect(list) {
        snapshotFlow { list.firstVisibleItemIndex to (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) }
            .distinctUntilChanged()
            .collect { (first, last) ->
                val total = list.layoutInfo.totalItemsCount
                if (total > 0 && last >= total - 3 && daysAhead < 3650) daysAhead += 120
                if (first == 0 && list.firstVisibleItemScrollOffset == 0 && daysBack < 3650 && total > 0) daysBack += 60
            }
    }

    val shownMonth by remember(days) {
        derivedStateOf { days.getOrNull(list.firstVisibleItemIndex)?.first?.let(YearMonth::from) ?: YearMonth.from(today) }
    }
    val nowInstant = now.atZone(zone).toInstant()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            monthTitle(shownMonth),
            eyebrow = "${shownMonth.year} · Agenda",
            below = if (onMode != null || onView != null) ({ CalendarHeaderControls(CalendarView.Agenda, onView, onMode) }) else null,
        ) {
            TodayDateButton(today) { scope.launch { list.animateScrollToItem(days.indexOfFirst { it.first >= today }.coerceAtLeast(0)) } }
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = bottomSpace)) {
            days.forEach { (day, dayEvents) ->
                item(key = day.toEpochDay()) {
                    Column {
                        DayHeading(day, today)
                        if (dayEvents.isEmpty()) {
                            Text(
                                "Nothing planned", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp),
                            )
                        }
                        dayEvents.forEach { occ ->
                            AgendaRow(occ, day, colorByProject[occ.event.project] ?: colors.primary, zone, isPast = occ.end < nowInstant) { onOpen(occ) }
                        }
                        Spacer(Modifier.height(6.dp))
                        HorizontalDivider(Modifier.padding(horizontal = ScreenPadding), color = colors.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Month

/** Month grid (bars in each day's colours) with the picked day's events listed underneath. */
@Composable
fun MonthContent(
    events: List<CalendarEvent>,
    projects: List<Project>,
    selected: LocalDate,
    today: LocalDate,
    now: java.time.LocalDateTime,
    zone: ZoneId,
    onSelect: (LocalDate) -> Unit,
    onOpen: (Occurrence) -> Unit,
    bottomSpace: Dp,
    onView: ((CalendarView) -> Unit)? = null,
    onMode: ((CalendarMode) -> Unit)? = null,
    forecast: Forecast? = null,
) {
    val colors = MaterialTheme.colorScheme
    val month = YearMonth.from(selected)
    val colorByProject = projects.associate { it.id to parseHex(it.color) }
    val dayEvents = remember(events, selected) { occurrencesBetween(events, selected, selected.plusDays(1), zone).onDay(selected, zone) }
    val nowInstant = now.atZone(zone).toInstant()

    // Moving a month keeps the day of the month; landing on this month goes to today.
    fun goTo(m: YearMonth) = onSelect(if (m == YearMonth.from(today)) today else m.atDay(selected.dayOfMonth.coerceAtMost(m.lengthOfMonth())))

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomSpace)) {
        item {
            ScreenHeader(
                monthTitle(month),
                eyebrow = "${month.year} · Month",
                below = if (onMode != null || onView != null) ({ CalendarHeaderControls(CalendarView.Month, onView, onMode) }) else null,
            ) {
                if (month != YearMonth.from(today) || selected != today) {
                    TodayDateButton(today) { onSelect(today) }
                    Spacer(Modifier.width(8.dp))
                }
                CircleButton(StormIcons.Left, "Previous month", { goTo(month.minusMonths(1)) })
                Spacer(Modifier.width(8.dp))
                CircleButton(StormIcons.Right, "Next month", { goTo(month.plusMonths(1)) })
            }
        }
        item {
            AnimatedContent(
                month, label = "month",
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally { it / 3 * dir } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 * dir } + fadeOut())
                },
            ) { m ->
                MonthGrid(m, events, colorByProject, selected, today, zone, onSelect, onSwipe = { goTo(m.plusMonths(it.toLong())) })
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, top = 22.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(selected.dayOfMonth.toString(), style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        selected.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault()).uppercase(),
                        style = MaterialTheme.typography.labelLarge, color = if (selected.dayOfWeek == DayOfWeek.SUNDAY) colors.error else colors.onSurface,
                    )
                    val rel = when (selected) {
                        today -> "Today"
                        today.plusDays(1) -> "Tomorrow"
                        today.minusDays(1) -> "Yesterday"
                        else -> null
                    }
                    if (rel != null) Text(rel, style = MaterialTheme.typography.bodySmall, color = colors.primary)
                }
                forecast.forDay(selected)?.let { WeatherDayTag(it) }
            }
        }
        if (dayEvents.isEmpty()) item {
            Text(
                "Nothing planned. Tap Add to put something on this day.", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp),
            )
        }
        dayEvents.forEach { occ ->
            item(key = occ.key) {
                AgendaRow(occ, selected, colorByProject[occ.event.project] ?: colors.primary, zone, isPast = occ.end < nowInstant) { onOpen(occ) }
            }
        }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    events: List<CalendarEvent>,
    colorByProject: Map<String, Color?>,
    selected: LocalDate,
    today: LocalDate,
    zone: ZoneId,
    onSelect: (LocalDate) -> Unit,
    onSwipe: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val gridStart = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val gridEnd = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).plusDays(1)
    val weeks = (ChronoUnit.DAYS.between(gridStart, gridEnd) / 7).toInt()
    val occurrences = remember(events, gridStart, gridEnd) { occurrencesBetween(events, gridStart, gridEnd, zone) }
    val cellHeight = (64 * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp
    val swipeThreshold = with(LocalDensity.current) { 60.dp.toPx() }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPadding - 6.dp)
            .pointerInput(month) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total < -swipeThreshold) onSwipe(1) else if (total > swipeThreshold) onSwipe(-1) },
                    onHorizontalDrag = { _, dx -> total += dx },
                )
            },
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            for (i in 0L until 7L) {
                val d = gridStart.plusDays(i).dayOfWeek
                Text(
                    d.getDisplayName(JTextStyle.SHORT, Locale.getDefault()).uppercase(), style = MaterialTheme.typography.labelSmall,
                    color = if (d == DayOfWeek.SUNDAY) colors.error else colors.onSurfaceVariant,
                    textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f),
                )
            }
        }
        for (w in 0 until weeks) {
            Row(Modifier.fillMaxWidth()) {
                for (i in 0 until 7) {
                    val day = gridStart.plusDays((w * 7 + i).toLong())
                    val bars = occurrences.onDay(day, zone).map { colorByProject[it.event.project] ?: colors.primary }
                    MonthCell(day, YearMonth.from(day) == month, day == selected, day == today, bars, cellHeight, Modifier.weight(1f)) { onSelect(day) }
                }
            }
        }
    }
}

@Composable
private fun MonthCell(day: LocalDate, inMonth: Boolean, isSelected: Boolean, isToday: Boolean, bars: List<Color>, height: Dp, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val tint = bars.firstOrNull()
    Column(
        modifier.padding(2.dp).height(height).alpha(if (inMonth) 1f else 0.4f).clip(shape)
            .background(colors.surfaceContainer)
            .then(if (tint != null) Modifier.background(tint.copy(alpha = 0.14f)) else Modifier)
            .then(if (isSelected) Modifier.border(1.5.dp, colors.primary, shape) else Modifier)
            .clickable(onClick = onClick).padding(top = 5.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val numberColor = when {
            isToday -> colors.onPrimary
            day.dayOfWeek == DayOfWeek.SUNDAY -> colors.error
            else -> colors.onSurface
        }
        Box(
            Modifier.clip(RoundedCornerShape(6.dp)).then(if (isToday) Modifier.background(colors.primary) else Modifier).padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = numberColor, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.height(5.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // Room for three lines: with more events, two bars and a "+n" count.
            val shown = if (bars.size > 3) 2 else bars.size
            bars.take(shown).forEach { Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(it)) }
            if (bars.size > 3) Text(
                "+${bars.size - shown}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(), lineHeight = MaterialTheme.typography.labelSmall.fontSize,
            )
        }
    }
}
