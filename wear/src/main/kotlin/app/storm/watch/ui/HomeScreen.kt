package app.storm.watch.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.TimeText
import app.storm.core.WatchEvent
import app.storm.core.WatchTask
import app.storm.watch.WatchState
import app.storm.watch.agenda
import java.time.Instant
import java.time.ZoneId

enum class RefreshState { Idle, Asking, Asked, NoPhone }

private const val LATER_LIMIT = 25

/**
 * The whole watch app: one list, scrolled with the bezel or a swipe. Stateless, so screenshot tests can render it.
 * Order: today's header, the current/next event as a hero card, the rest of today's schedule, tasks due today,
 * later tasks, ones just ticked off, tomorrow, then sync status.
 */
@Composable
fun HomeScreen(
    state: WatchState,
    now: Instant,
    zone: ZoneId,
    ownVersion: Int,
    refresh: RefreshState,
    onToggle: (WatchTask, Boolean) -> Unit,
    onRefresh: () -> Unit,
    listState: ScalingLazyListState = rememberScalingLazyListState(),
) {
    val a = state.agenda(now, zone)
    val snap = state.snapshot
    val nowMs = now.toEpochMilli()

    AppScaffold(timeText = { TimeText() }) {
        ScreenScaffold(scrollState = listState) {
            ScalingLazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().background(Storm.bg),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 30.dp, bottom = 56.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                autoCentering = null,
            ) {
                item { Header(dayTitle(a.today), if (snap == null) "Storm" else "Today") }

                if (snap == null) {
                    item { NotLinked() }
                    item { RefreshButton(refresh, onRefresh) }
                    return@ScalingLazyColumn
                }

                val upcoming = a.events.filter { it.end > nowMs }
                val hero = upcoming.firstOrNull()
                item {
                    if (hero != null) HeroEvent(hero, startsIn(hero.start, hero.end, now, zone), range(hero.start, hero.end, zone))
                    else HeroSummary(a.dueToday.size, a.events.isNotEmpty())
                }
                a.allDay.forEach { e -> item(key = "ad" + e.key) { AllDayPill(e) } }
                if (upcoming.size > 1) {
                    item { Section("Later today") }
                    upcoming.drop(1).forEach { e -> item(key = e.key) { EventRow(e, range(e.start, e.end, zone)) } }
                }

                if (a.dueToday.isNotEmpty()) {
                    item { Section("Due today · ${a.dueToday.size}") }
                    tasks(a.dueToday, checked = false, a, zone, onToggle)
                }
                if (a.later.isNotEmpty()) {
                    item { Section("Later") }
                    tasks(a.later.take(LATER_LIMIT), checked = false, a, zone, onToggle)
                    if (a.later.size > LATER_LIMIT) item { Note("+${a.later.size - LATER_LIMIT} more on your phone") }
                }
                if (a.dueToday.isEmpty() && a.later.isEmpty() && a.done.isEmpty()) {
                    item { Note("No open tasks") }
                }
                if (a.done.isNotEmpty()) {
                    item { Section("Done") }
                    tasks(a.done, checked = true, a, zone, onToggle)
                }
                if (a.tomorrow.isNotEmpty()) {
                    item { Section("Tomorrow") }
                    a.tomorrow.take(4).forEach { e ->
                        item(key = "t" + e.key) { EventRow(e, if (e.allDay) "All day" else range(e.start, e.end, zone)) }
                    }
                }

                item { Spacer(Modifier.height(4.dp)) }
                if (!snap.signedIn) item { Note("Sign in on your phone to sync", Storm.amber) }
                if (snap.phoneVersion > ownVersion) {
                    item { Note("Phone has v0.1.${snap.phoneVersion}, watch v0.1.$ownVersion. Install the new watch app.", Storm.amber) }
                }
                item { Note(ago(snap.generatedAt, now)) }
                item { RefreshButton(refresh, onRefresh) }
            }
        }
    }
}

private fun ScalingLazyListScope.tasks(
    list: List<WatchTask>, checked: Boolean, a: app.storm.watch.Agenda, zone: ZoneId, onToggle: (WatchTask, Boolean) -> Unit,
) {
    list.forEach { t ->
        item(key = (if (checked) "d" else "o") + t.id) {
            TaskRow(t, checked, dueLabel(t.due, a.today, zone)) { onToggle(t, !checked) }
        }
    }
}

@Composable
private fun T(text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = 1, color: Color? = null, align: TextAlign? = null, strike: Boolean = false) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.let { s ->
            var r = s
            if (color != null) r = r.copy(color = color)
            if (align != null) r = r.copy(textAlign = align)
            if (strike) r = r.copy(textDecoration = TextDecoration.LineThrough)
            r
        },
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Header(date: String, title: String) {
    Column(Modifier.fillMaxWidth().padding(bottom = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        T(date, Type.label, align = TextAlign.Center)
        T(title, Type.display, align = TextAlign.Center)
    }
}

@Composable
private fun Section(text: String) {
    T(text.uppercase(), Type.label.copy(color = Storm.muted), Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), align = TextAlign.Center)
}

@Composable
private fun Note(text: String, color: Color = Storm.muted) {
    T(text, Type.caption, Modifier.fillMaxWidth().padding(horizontal = 8.dp), maxLines = 3, color = color, align = TextAlign.Center)
}

@Composable
private fun HeroEvent(e: WatchEvent, status: String, times: String) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Storm.brand)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        T(status, Type.label, color = Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.height(2.dp))
        T(e.title, Type.title, maxLines = 2, color = Color.White)
        T(times, Type.caption, color = Color.White.copy(alpha = 0.8f))
    }
}

@Composable
private fun HeroSummary(due: Int, hadEvents: Boolean) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Storm.brand)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        T(if (hadEvents) "NO MORE EVENTS" else "NO EVENTS TODAY", Type.label, color = Color.White.copy(alpha = 0.8f))
        Spacer(Modifier.height(2.dp))
        T(
            when (due) { 0 -> "All clear"; 1 -> "1 task due"; else -> "$due tasks due" },
            Type.title, color = Color.White, align = TextAlign.Center,
        )
    }
}

@Composable
private fun AllDayPill(e: WatchEvent) {
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).background(Storm.card).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(parseHex(e.color) ?: Storm.primary))
        Spacer(Modifier.width(8.dp))
        T(e.title, Type.caption.copy(color = Storm.text), Modifier.weight(1f))
        T("All day", Type.caption.copy(color = Storm.faint))
    }
}

@Composable
private fun EventRow(e: WatchEvent, times: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Storm.card)
            .border(1.dp, Storm.cardBorder, RoundedCornerShape(22.dp))
            .padding(start = 12.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).height(30.dp).clip(CircleShape).background(parseHex(e.color) ?: Storm.primary))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            T(e.title, Type.body, maxLines = 2)
            T(times, Type.caption)
        }
    }
}

@Composable
private fun TaskRow(t: WatchTask, checked: Boolean, due: String?, onClick: () -> Unit) {
    val overdue = due == "Overdue"
    val secondary = listOfNotNull(due, t.project).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Storm.card)
            .border(1.dp, Storm.cardBorder, RoundedCornerShape(22.dp))
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(start = 10.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Check(checked, ring = if (t.priority == "high") Storm.amber else parseHex(t.color) ?: Storm.faint)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            T(t.title, Type.body, maxLines = 2, color = if (checked) Storm.muted else null, strike = checked)
            if (secondary.isNotEmpty() && !checked) {
                T(secondary, Type.caption, color = if (overdue) Storm.amber else null)
            }
        }
    }
}

/** Round check: coloured ring when open, mint disc with a tick when done. */
@Composable
private fun Check(checked: Boolean, ring: Color) {
    Canvas(Modifier.size(24.dp)) {
        val r = size.minDimension / 2
        if (checked) {
            drawCircle(Storm.mint, r)
            val p = Path().apply {
                moveTo(size.width * 0.28f, size.height * 0.52f)
                lineTo(size.width * 0.44f, size.height * 0.68f)
                lineTo(size.width * 0.73f, size.height * 0.36f)
            }
            drawPath(p, Color(0xFF00382A), style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawCircle(ring, r - 1.dp.toPx(), center = Offset(r, r), style = Stroke(width = 2.dp.toPx()))
        }
    }
}

@Composable
private fun NotLinked() {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Storm.card).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        T("Open Storm on your phone", Type.body, maxLines = 2, align = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        T("The watch gets your tasks and events from the phone app.", Type.caption, maxLines = 4, align = TextAlign.Center)
    }
}

@Composable
private fun RefreshButton(state: RefreshState, onClick: () -> Unit) {
    val label = when (state) {
        RefreshState.Idle -> "Refresh"
        RefreshState.Asking, RefreshState.Asked -> "Asking phone…"
        RefreshState.NoPhone -> "Phone not connected"
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxWidth().height(44.dp).clip(CircleShape)
                .background(if (state == RefreshState.NoPhone) androidx.compose.ui.graphics.SolidColor(Storm.card) else Storm.brand)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            T(label, Type.button, color = if (state == RefreshState.NoPhone) Storm.amber else null)
        }
    }
}
