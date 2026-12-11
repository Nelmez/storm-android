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
import app.storm.core.Collections
import app.storm.core.Lesson
import app.storm.core.Subject
import app.storm.core.Task
import app.storm.core.Timetable
import app.storm.core.KredaImport
import app.storm.core.jsonOf
import app.storm.kreda.KredaImporter
import app.storm.kreda.KredaState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import app.storm.core.plus
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.time.format.TextStyle as JTextStyle

/** The Calendar tab shows either the calendar or the school timetable. */
enum class CalendarMode { Calendar, Timetable }

/** Colours offered for subjects (stored as hex so the Mac shows the same ones). */
val SubjectColors = listOf("#8B97FF", "#FFB547", "#5EE0B0", "#F472B6", "#60A5FA", "#A78BFA", "#FF7A59", "#22D3EE", "#A3E635", "#F87171")

@Composable
fun CalendarModeSwitch(mode: CalendarMode, onMode: (CalendarMode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Calendar", mode == CalendarMode.Calendar, { onMode(CalendarMode.Calendar) }, icon = StormIcons.Calendar)
        Pill("Timetable", mode == CalendarMode.Timetable, { onMode(CalendarMode.Timetable) }, icon = StormIcons.School)
    }
}

fun DayOfWeek.short(): String = getDisplayName(JTextStyle.SHORT, Locale.getDefault()).replaceFirstChar { it.uppercase() }
fun DayOfWeek.full(): String = getDisplayName(JTextStyle.FULL, Locale.getDefault()).replaceFirstChar { it.uppercase() }

/** The date this weekday next falls on, today included. Homework shown on the timetable is for that date. */
fun nextDate(day: DayOfWeek, today: LocalDate): LocalDate = today.with(TemporalAdjusters.nextOrSame(day))

/** Lesson form / subject form state for the timetable. */
class TimetableActions {
    var editingLesson by mutableStateOf<Lesson?>(null)
    var addingLessonOn by mutableStateOf<DayOfWeek?>(null)
    var editingSubject by mutableStateOf<Subject?>(null)
    var addingSubject by mutableStateOf(false)
}

@Composable
fun TimetableScreen(bottomSpace: Dp, fabBottom: Dp, onMode: (CalendarMode) -> Unit) {
    val c = container()
    val subjects by c.repo.subjectsState.collectAsState()
    val lessons by c.repo.lessonsState.collectAsState()
    val tasks by c.repo.tasksState.collectAsState()
    val projects by c.repo.projectsState.collectAsState()
    val pending by c.repo.pendingIdsState.collectAsState()
    val today = LocalDate.now()
    var selected by rememberSaveable { mutableStateOf(today.dayOfWeek) }
    val actions = remember { TimetableActions() }
    val taskActions = rememberTaskActions()
    val zone = ZoneId.systemDefault()
    val kreda by c.kreda.state.collectAsState()
    var kredaAsk by remember { mutableStateOf<KredaAsk?>(null) }
    val scope = rememberCoroutineScope()
    val askKreda = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        c.kreda.refreshState()
        scope.launch { c.kreda.importNow() }
    }
    fun startKreda(replaceManual: Boolean) {
        kredaAsk = null
        c.kreda.enable(replaceManual)
        if (c.kreda.allowed()) scope.launch { c.kreda.importNow() } else askKreda.launch(KredaImporter.PERMISSION)
    }
    LaunchedEffect(Unit) { c.kreda.refreshState() }
    val manualCount = lessons.count { !KredaImport.isImported(it.id) }

    Box(Modifier.fillMaxSize()) {
        TimetableContent(
            subjects = subjects, lessons = lessons, tasks = tasks, pending = pending, selected = selected,
            now = LocalDateTime.now(), zone = zone, onSelect = { selected = it },
            onOpenLesson = { actions.editingLesson = it },
            onAddHomework = { l -> taskActions.addHomework(l.subject, Timetable.nextLessonDay(lessons, l.subject, today)) },
            onOpenSubject = { actions.editingSubject = it },
            onAddSubject = { actions.addingSubject = true },
            onToggleTask = taskActions.toggle, onOpenTask = taskActions.open,
            onMode = onMode, bottomSpace = bottomSpace,
            kreda = kreda,
            onKreda = {
                when {
                    !kreda.enabled && manualCount > 0 -> kredaAsk = KredaAsk.Start
                    !kreda.enabled -> startKreda(false)
                    !kreda.installed -> kredaAsk = KredaAsk.Manage
                    !kreda.allowed -> askKreda.launch(KredaImporter.PERMISSION)
                    else -> kredaAsk = KredaAsk.Manage
                }
            },
        )
        StormFab(
            StormIcons.Add, "Add lesson",
            onClick = { if (subjects.isEmpty()) actions.addingSubject = true else actions.addingLessonOn = selected },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = ScreenPadding, bottom = fabBottom),
        )
    }
    TimetableDialogs(actions, subjects, lessons)
    TaskDialogs(taskActions, projects, subjects)
    KredaDialogs(
        kredaAsk, manualCount, onDismiss = { kredaAsk = null }, onStart = ::startKreda,
        onUpdate = { kredaAsk = null; scope.launch { c.kreda.importNow() } },
        onStop = { kredaAsk = null; c.kreda.disable() },
    )
}

/** Tapping the Kreda card: turn the import on (asking about hand-typed lessons and for Kreda's permission), or manage it. */
@Composable
fun KredaDialogs(asking: KredaAsk?, manualCount: Int, onDismiss: () -> Unit, onStart: (replaceManual: Boolean) -> Unit, onUpdate: () -> Unit, onStop: () -> Unit) {
    when (asking) {
        null -> {}
        KredaAsk.Start -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Import from Kreda?") },
            text = {
                Text(
                    "Storm will keep your timetable in step with Kreda's plan, on this phone and your Mac. " +
                        "You already typed in $manualCount lesson(s). Replace them with Kreda's, or keep them as well?",
                )
            },
            confirmButton = { TextButton(onClick = { onStart(true) }) { Text("Replace mine") } },
            dismissButton = {
                Row {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(onClick = { onStart(false) }) { Text("Keep both") }
                }
            },
        )
        KredaAsk.Manage -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text("Kreda import") },
            text = {
                Text(
                    "Storm checks Kreda's plan about every 30 minutes. Lessons from Kreda are replaced at each check, so change them in " +
                        "the school diary, not here. Stopping keeps the lessons you have now.",
                )
            },
            confirmButton = { TextButton(onClick = onUpdate) { Text("Update now") } },
            dismissButton = { TextButton(onClick = onStop) { Text("Stop importing", color = MaterialTheme.colorScheme.error) } },
        )
    }
}

enum class KredaAsk { Start, Manage }

private val kredaTimeFormat = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)

/** The Kreda row at the top of the timetable. */
@Composable
fun KredaCard(kreda: KredaState, hasImported: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    fun Instant.text() = kredaTimeFormat.format(atZone(ZoneId.systemDefault()))
    val subtitle = when {
        !kreda.enabled -> if (hasImported) "Import stopped. Tap to turn it back on" else "Fill in your timetable from the school diary"
        !kreda.installed -> "Kreda isn't installed on this phone"
        !kreda.allowed -> "Tap to allow Storm to read Kreda's plan"
        kreda.lastImport != null -> listOfNotNull(
            "Updated ${kreda.lastImport.text()}",
            kreda.kredaFetched?.let { "Kreda synced ${it.text()}" },
        ).joinToString(" · ")
        else -> kreda.message ?: "Waiting for the first import"
    }
    StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(bottom = 12.dp)) {
        SettingRow(
            StormIcons.Sync, if (kreda.enabled && kreda.allowed) colors.tertiary else colors.primary,
            if (kreda.enabled) "From Kreda" else "Import from Kreda", subtitle, onClick = onClick,
        ) { Icon(StormIcons.Right, null, tint = colors.onSurfaceVariant) }
        // Problems from the last check (success messages are already said by the subtitle).
        val note = kreda.message?.takeIf { kreda.enabled && !it.startsWith("Up to date") && !it.startsWith("Updated") }
        if (note != null && note != subtitle) {
            Text(note, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
        }
    }
}


@Composable
fun TimetableDialogs(actions: TimetableActions, subjects: List<Subject>, lessons: List<Lesson>) {
    val c = container()
    val scope = rememberCoroutineScope()
    val lesson = actions.editingLesson
    val day = actions.addingLessonOn
    if (lesson != null || day != null) {
        fun close() { actions.editingLesson = null; actions.addingLessonOn = null }
        LessonForm(
            initial = lesson, subjects = subjects, defaultDay = day ?: DayOfWeek.MONDAY,
            defaultStart = day?.let { d -> Timetable.lessonsOn(lessons, nextDate(d, LocalDate.now())).lastOrNull()?.end?.plusMinutes(10) },
            onClose = ::close,
            onSave = { fields, newSubjectName ->
                scope.launch {
                    var f = fields
                    if (newSubjectName != null) {
                        val color = SubjectColors[subjects.size % SubjectColors.size]
                        val id = c.repo.create(Collections.SUBJECTS, jsonOf("name" to newSubjectName, "color" to color, "teacher" to "", "room" to ""))
                        f = f + jsonOf("subject" to id)
                    }
                    if (lesson == null) c.repo.create(Collections.LESSONS, f) else c.repo.update(Collections.LESSONS, lesson.id, f)
                }
                close()
            },
            onDelete = lesson?.let { l -> { scope.launch { c.repo.delete(Collections.LESSONS, l.id) }; close() } },
        )
    }
    val subject = actions.editingSubject
    if (subject != null || actions.addingSubject) {
        fun close() { actions.editingSubject = null; actions.addingSubject = false }
        SubjectForm(
            initial = subject, defaultColor = SubjectColors[subjects.size % SubjectColors.size],
            onClose = ::close,
            onSave = { fields ->
                scope.launch {
                    if (subject == null) c.repo.create(Collections.SUBJECTS, fields) else c.repo.update(Collections.SUBJECTS, subject.id, fields)
                }
                close()
            },
            onDelete = subject?.let { s ->
                {
                    // A subject's lessons go with it; its homework stays as ordinary tasks.
                    scope.launch {
                        lessons.filter { it.subject == s.id }.forEach { c.repo.delete(Collections.LESSONS, it.id) }
                        c.repo.delete(Collections.SUBJECTS, s.id)
                    }
                    close()
                }
            },
        )
    }
}

@Composable
fun TimetableContent(
    subjects: List<Subject>,
    lessons: List<Lesson>,
    tasks: List<Task>,
    pending: Set<String>,
    selected: DayOfWeek,
    now: LocalDateTime,
    zone: ZoneId,
    onSelect: (DayOfWeek) -> Unit,
    onOpenLesson: (Lesson) -> Unit,
    onAddHomework: (Lesson) -> Unit,
    onOpenSubject: (Subject) -> Unit,
    onAddSubject: () -> Unit,
    onToggleTask: (Task) -> Unit,
    onOpenTask: (Task) -> Unit,
    onMode: (CalendarMode) -> Unit,
    bottomSpace: Dp,
    kreda: KredaState = KredaState(),
    onKreda: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val today = now.toLocalDate()
    val subjectById = subjects.associateBy { it.id }
    val days = Timetable.schoolDays(lessons)
    val date = nextDate(selected, today)
    val dayLessons = Timetable.lessonsOn(lessons, date)
    val nowNext = if (date == today) Timetable.nowOrNext(lessons, now) else null
    val nowNextId = nowNext?.first?.id
    val nowIsOn = nowNext?.second == true
    val homework = tasks.filter { it.subject != null && it.subject in subjectById && !it.completed }.sortedBy { it.due }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomSpace)) {
        item {
            ScreenHeader(
                "Timetable",
                eyebrow = if (lessons.isEmpty()) "School week" else "${lessons.size} lessons a week",
                below = { CalendarModeSwitch(CalendarMode.Timetable, onMode) },
            )
        }
        if (kreda.installed || kreda.enabled) item {
            KredaCard(kreda, lessons.any { KredaImport.isImported(it.id) }, onKreda)
        }
        if (subjects.isEmpty()) {
            item {
                EmptyState(StormIcons.School, "Set up your timetable", "Add your subjects, then each lesson of the week. Homework you add to a subject shows up here and on your Mac.")
            }
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PrimaryButton("Add a subject", onAddSubject, icon = StormIcons.Add)
                }
            }
            return@LazyColumn
        }
        item {
            StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), padding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    days.forEach { d ->
                        val dots = Timetable.lessonsOn(lessons, nextDate(d, today)).take(4).map { parseHex(subjectById[it.subject]?.color) ?: colors.primary }
                        WeekdayCell(d, d == selected, d == today.dayOfWeek, dots, Modifier.weight(1f)) { onSelect(d) }
                    }
                }
            }
        }
        item {
            val label = when (date) {
                today -> "Today"
                today.plusDays(1) -> "Tomorrow"
                else -> selected.full()
            }
            SectionTitle(label, count = dayLessons.size.takeIf { it > 0 }) {
                Text(date.format(shortDayFormat), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
        if (dayLessons.isEmpty()) item {
            EmptyState(StormIcons.Sun, "No lessons", "Nothing on ${selected.full()}. Tap + to add a lesson.")
        }
        dayLessons.forEach { l ->
            item(key = "l-${l.id}") {
                val subject = subjectById[l.subject]
                LessonRow(
                    lesson = l, subject = subject,
                    homeworkDue = Timetable.homeworkDue(tasks, l.subject, date, zone).size,
                    isNow = nowNextId == l.id && nowIsOn,
                    isNext = nowNextId == l.id && !nowIsOn,
                    isPast = date == today && l.end <= now.toLocalTime(),
                    onClick = { onOpenLesson(l) }, onAddHomework = { onAddHomework(l) },
                )
            }
        }
        if (homework.isNotEmpty()) {
            item { SectionTitle("Homework", count = homework.size) }
            item {
                TaskCard(homework, emptyMap(), pending, today, zone, onToggleTask, onOpenTask, null, Modifier.padding(horizontal = ScreenPadding), subjectById)
            }
        }
        item { SectionTitle("Subjects", count = subjects.size) }
        item {
            StormCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) {
                subjects.forEachIndexed { i, s ->
                    if (i > 0) CardDivider()
                    val perWeek = lessons.count { it.subject == s.id }
                    val open = homework.count { it.subject == s.id }
                    val details = listOfNotNull(
                        if (perWeek == 1) "1 lesson a week" else "$perWeek lessons a week",
                        s.teacher.ifBlank { null },
                        s.room.ifBlank { null }?.let { "Room $it" },
                        if (open > 0) "$open homework" else null,
                    ).joinToString(" · ")
                    SettingRow(StormIcons.School, parseHex(s.color) ?: colors.primary, s.name, details, onClick = { onOpenSubject(s) }) {
                        Icon(StormIcons.Right, null, tint = colors.onSurfaceVariant)
                    }
                }
                CardDivider()
                SettingRow(StormIcons.Add, colors.primary, "Add subject", onClick = onAddSubject)
            }
        }
    }
}

@Composable
private fun WeekdayCell(day: DayOfWeek, isSelected: Boolean, isToday: Boolean, dots: List<Color>, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.padding(horizontal = 3.dp).clip(RoundedCornerShape(16.dp))
            .then(if (isSelected) Modifier.background(colors.primary) else Modifier)
            .clickable(onClick = onClick).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            day.short().take(3), style = MaterialTheme.typography.titleSmall, maxLines = 1,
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

private val LessonTimeColumn: Dp @Composable get() = (56 * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp + 8.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LessonRow(
    lesson: Lesson,
    subject: Subject?,
    homeworkDue: Int,
    isNow: Boolean,
    isNext: Boolean,
    isPast: Boolean,
    onClick: () -> Unit,
    onAddHomework: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val color = parseHex(subject?.color) ?: colors.primary
    val room = lesson.room.ifBlank { subject?.room ?: "" }
    Row(Modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, bottom = 10.dp)) {
        Column(Modifier.width(LessonTimeColumn).padding(top = 14.dp, end = 6.dp)) {
            Text(lesson.start.format(timeFormat), style = MaterialTheme.typography.titleSmall, color = if (isPast) colors.onSurfaceVariant else colors.onSurface, maxLines = 1, softWrap = false)
            Text(lesson.end.format(timeFormat), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
        }
        StormCard(
            Modifier.weight(1f), onClick = onClick, shape = RoundedCornerShape(20.dp),
            color = if (isNow) color.copy(alpha = 0.14f) else colors.surfaceContainer,
        ) {
            Row(Modifier.height(IntrinsicSize.Min)) {
                Box(Modifier.padding(vertical = 12.dp).padding(start = 10.dp).width(4.dp).fillMaxHeight().clip(CircleShape).background(if (isPast) color.copy(alpha = 0.4f) else color))
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp)) {
                    if (isNow || isNext) {
                        Text(if (isNow) "NOW" else "NEXT", style = MaterialTheme.typography.labelSmall, color = color)
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(
                        subject?.name ?: "Unknown subject", style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = if (isPast) colors.onSurfaceVariant else colors.onSurface,
                    )
                    if (room.isNotBlank() || !subject?.teacher.isNullOrBlank() || homeworkDue > 0) {
                        Spacer(Modifier.height(5.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (room.isNotBlank()) MetaTag(StormIcons.Place, room, colors.onSurfaceVariant)
                            subject?.teacher?.takeIf { it.isNotBlank() }?.let { MetaTag(StormIcons.Person, it, colors.onSurfaceVariant) }
                            if (homeworkDue > 0) MetaTag(StormIcons.TaskAlt, if (homeworkDue == 1) "Homework due" else "$homeworkDue homework due", colors.secondary)
                        }
                    }
                }
                Box(
                    Modifier.align(Alignment.CenterVertically).padding(end = 6.dp).size(44.dp).clip(CircleShape).clickable(onClick = onAddHomework),
                    contentAlignment = Alignment.Center,
                ) { Icon(StormIcons.Add, "Add homework", Modifier.size(20.dp), tint = colors.onSurfaceVariant) }
            }
        }
    }
}

/** Compact list of today's lessons for the Today screen. */
@Composable
fun TodayLessonsCard(lessons: List<Lesson>, subjectById: Map<String, Subject>, now: LocalDateTime, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val t = now.toLocalTime()
    StormCard(modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(vertical = 6.dp)) {
        lessons.forEach { l ->
            val s = subjectById[l.subject]
            val color = parseHex(s?.color) ?: colors.primary
            val past = l.end <= t
            val on = l.start <= t && t < l.end
            Row(
                Modifier.fillMaxWidth().then(if (on) Modifier.background(color.copy(alpha = 0.12f)) else Modifier)
                    .padding(horizontal = 18.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    l.start.format(timeFormat), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false,
                    color = if (past) colors.onSurfaceVariant else colors.onSurface, modifier = Modifier.width(LessonTimeColumn),
                )
                Box(Modifier.size(10.dp).background(if (past) color.copy(alpha = 0.4f) else color, CircleShape))
                Spacer(Modifier.width(12.dp))
                Text(
                    s?.name ?: "Lesson", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (past) colors.onSurfaceVariant else colors.onSurface, modifier = Modifier.weight(1f),
                )
                val room = l.room.ifBlank { s?.room ?: "" }
                if (on) Text("NOW", style = MaterialTheme.typography.labelSmall, color = color)
                else if (room.isNotBlank()) Text(room, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/** Add or edit one weekly lesson. A new subject can be typed in place; [onSave] gets its name. */
@Composable
fun LessonForm(
    initial: Lesson?,
    subjects: List<Subject>,
    defaultDay: DayOfWeek,
    onClose: () -> Unit,
    onSave: (JsonObject, String?) -> Unit,
    onDelete: (() -> Unit)?,
    defaultStart: LocalTime? = null,
    inDialog: Boolean = true,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val start0 = initial?.start ?: defaultStart ?: LocalTime.of(8, 0)
    var subjectId by remember { mutableStateOf(initial?.subject ?: subjects.singleOrNull()?.id) }
    var newSubject by remember { mutableStateOf<String?>(null) }
    var day by remember { mutableStateOf(initial?.weekday ?: defaultDay) }
    var start by remember { mutableStateOf(start0) }
    var end by remember { mutableStateOf(initial?.end ?: start0.plusMinutes(45)) }
    var room by remember { mutableStateOf(initial?.room ?: "") }
    val creating = newSubject != null
    val valid = end > start && (if (creating) !newSubject.isNullOrBlank() else subjectId != null)

    val save = {
        val fields = buildMap<String, Any?> {
            if (!creating && (initial == null || subjectId != initial.subject)) put("subject", subjectId)
            if (initial == null || day != initial.weekday) put("weekday", day.value)
            if (initial == null || start != initial.start) put("start", Lesson.formatTime(start))
            if (initial == null || end != initial.end) put("end", Lesson.formatTime(end))
            if (initial == null || room.trim() != initial.room) put("room", room.trim())
        }
        onSave(jsonOf(*fields.toList().toTypedArray()), newSubject?.trim()?.takeIf { creating })
    }
    val body: @Composable ColumnScope.() -> Unit = {
        if (initial != null && KredaImport.isImported(initial.id)) {
            Text(
                "This lesson comes from Kreda. Changes are replaced at the next import, so fix it in the school diary.",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
        }
        FormSection(StormIcons.School, "Subject") {
            PillFlow {
                subjects.forEach { s ->
                    Pill(s.name, !creating && subjectId == s.id, { subjectId = s.id; newSubject = null }, dot = parseHex(s.color) ?: colors.outline)
                }
                Pill("New subject", creating, { newSubject = if (creating) null else "" }, icon = StormIcons.Add)
            }
            if (creating) SoftField(newSubject ?: "", { newSubject = it }, "Subject name, e.g. Maths")
        }
        FormSection(StormIcons.Calendar, "Day") {
            PillFlow {
                DayOfWeek.entries.forEach { d -> Pill(d.short(), day == d, { day = d }) }
            }
        }
        FormSection(StormIcons.Clock, "Time") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                ValueChip(start.format(timeFormat), {
                    pickTime(context, start) { t ->
                        val length = java.time.Duration.between(start, end)
                        start = t
                        end = t.plus(length).let { if (it <= t) LocalTime.of(23, 59) else it }
                    }
                })
                Text("–", style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant)
                ValueChip(end.format(timeFormat), { pickTime(context, end) { end = it } })
            }
            PillFlow {
                listOf(30, 45, 60, 90).forEach { m ->
                    Pill("$m min", java.time.Duration.between(start, end).toMinutes() == m.toLong(), { end = start.plusMinutes(m.toLong()) })
                }
            }
            if (end <= start) Text("The lesson ends before it starts.", style = MaterialTheme.typography.bodySmall, color = colors.error)
        }
        FormSection(StormIcons.Place, "Room") {
            val subjectRoom = subjects.firstOrNull { it.id == subjectId }?.room.orEmpty()
            SoftField(room, { room = it }, if (subjectRoom.isNotBlank() && !creating) "Usually $subjectRoom" else "e.g. 204")
        }
        if (onDelete != null) DangerButton("Delete lesson", onDelete)
    }
    val heading = if (initial == null) "New lesson" else "Edit lesson"
    if (inDialog) FormScreen(heading, valid, onClose, save, body) else FormBody(heading, valid, onClose, save, body)
}

@Composable
fun SubjectForm(
    initial: Subject?,
    defaultColor: String,
    onClose: () -> Unit,
    onSave: (JsonObject) -> Unit,
    onDelete: (() -> Unit)?,
    inDialog: Boolean = true,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var color by remember { mutableStateOf(initial?.color ?: defaultColor) }
    var teacher by remember { mutableStateOf(initial?.teacher ?: "") }
    var room by remember { mutableStateOf(initial?.room ?: "") }
    val save = {
        val fields = buildMap<String, Any?> {
            if (initial == null || name.trim() != initial.name) put("name", name.trim())
            if (initial == null || color != initial.color) put("color", color)
            if (initial == null || teacher.trim() != initial.teacher) put("teacher", teacher.trim())
            if (initial == null || room.trim() != initial.room) put("room", room.trim())
        }
        onSave(jsonOf(*fields.toList().toTypedArray()))
    }
    val body: @Composable ColumnScope.() -> Unit = {
        TitleField(name, { name = it }, "Subject name", Modifier.padding(vertical = 8.dp))
        FormSection(StormIcons.School, "Colour") {
            ColorSwatches(color) { color = it }
        }
        FormSection(StormIcons.Person, "Teacher") {
            SoftField(teacher, { teacher = it }, "Optional")
        }
        FormSection(StormIcons.Place, "Usual room") {
            SoftField(room, { room = it }, "Optional, e.g. 204")
        }
        if (onDelete != null) {
            DangerButton("Delete subject", onDelete)
            Text(
                "Its lessons are deleted too. Homework stays in your tasks.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
    val heading = if (initial == null) "New subject" else "Edit subject"
    if (inDialog) FormScreen(heading, name.isNotBlank(), onClose, save, body) else FormBody(heading, name.isNotBlank(), onClose, save, body)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorSwatches(selected: String, onPick: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SubjectColors.forEach { hex ->
            val c = parseHex(hex) ?: colors.primary
            val on = hex.equals(selected, ignoreCase = true)
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(c)
                    .then(if (on) Modifier.border(3.dp, colors.onSurface, CircleShape) else Modifier)
                    .clickable { onPick(hex) },
                contentAlignment = Alignment.Center,
            ) { if (on) Icon(StormIcons.Check, "Selected", Modifier.size(20.dp), tint = Color.Black.copy(alpha = 0.75f)) }
        }
    }
}
