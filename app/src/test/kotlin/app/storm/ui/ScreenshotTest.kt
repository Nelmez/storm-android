package app.storm.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.storm.core.CalendarEvent
import app.storm.core.DriveFile
import app.storm.core.DrivePlans
import app.storm.core.Folder
import app.storm.core.Frequency
import app.storm.core.Priority
import app.storm.core.Project
import app.storm.core.RecurrenceRule
import app.storm.core.Lesson
import app.storm.core.Subject
import app.storm.core.Subtask
import app.storm.core.Task
import java.time.DayOfWeek
import java.time.LocalTime
import app.storm.sync.SyncState
import app.storm.update.UpdateState
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

/**
 * Renders every screen with sample data into app/build/screenshots/ (CI uploads them).
 * Run: ./gradlew :app:recordRoborazziDebug
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
open class ScreenshotTest {
    /** File name prefix and text size; the S25 subclass overrides these. */
    open val prefix = ""
    open val fontScale = 1f

    private val zone: ZoneId = ZoneId.of("Europe/Warsaw")
    private val now = LocalDateTime.of(2026, 12, 9, 10, 24)
    private val today = now.toLocalDate()

    init {
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        Locale.setDefault(Locale.UK)
    }

    private fun at(day: LocalDate, h: Int, m: Int = 0) = day.atTime(h, m).atZone(zone).toInstant()

    private val projects = listOf(
        Project("p1", "School", "#6D7BFF"),
        Project("p2", "Home", "#5EE0B0"),
        Project("p3", "Storm", "#FFB547"),
    )

    private val tasks = listOf(
        Task("t1", "Finish physics lab report", "", false, Task.dueAtNoon(today.minusDays(1), zone), Priority.high, "p1"),
        Task("t2", "Read chapter 7 for history", "", false, Task.dueAtNoon(today, zone), Priority.medium, "p1", subject = "s3"),
        Task("t3", "Buy a birthday present for Ola", "", false, Task.dueAtNoon(today, zone), Priority.high, "p2"),
        Task("t4", "Water the plants", "", true, Task.dueAtNoon(today, zone), Priority.low, "p2"),
        Task("t5", "Sync Android with the Mac server", "", false, Task.dueAtNoon(today.plusDays(2), zone), Priority.medium, "p3"),
        Task("t6", "Maths homework, exercises 4.1 to 4.12", "", false, Task.dueAtNoon(today.plusDays(1), zone), Priority.medium, "p1",
            subject = "s1", subtasks = listOf(Subtask("a", "4.1 to 4.4", true), Subtask("b", "4.5 to 4.8", true), Subtask("c", "4.9 to 4.12", false))),
        Task("t7", "Clean up the downloads folder", "", false, null, Priority.low, null),
        Task("t8", "Dentist appointment call", "", true, Task.dueAtNoon(today, zone), Priority.medium, null),
    )

    private fun ev(id: String, title: String, day: LocalDate, h1: Int, m1: Int, h2: Int, m2: Int, project: String?, repeat: Boolean = false, allDay: Boolean = false) =
        CalendarEvent(
            id, title, "", at(day, h1, m1), at(day, h2, m2), allDay,
            if (repeat) RecurrenceRule(Frequency.weekly) else null, if (repeat) listOf(10) else emptyList(), project, zone.id, emptySet(),
        )

    private val events = listOf(
        ev("e1", "Maths", today, 8, 0, 8, 45, "p1", repeat = true),
        ev("e2", "Physics lab", today, 10, 0, 11, 30, "p1"),
        ev("e3", "Lunch with Kuba", today, 13, 0, 14, 0, "p2"),
        ev("e4", "Gym", today, 17, 30, 19, 0, null, repeat = true),
        ev("e5", "Ola's birthday", today.plusDays(2), 0, 0, 23, 59, "p2", allDay = true),
        ev("e6", "English", today.plusDays(1), 9, 0, 9, 45, "p1", repeat = true),
        ev("e7", "Storm review", today.minusDays(2), 18, 0, 19, 0, "p3"),
    )

    private val subjects = listOf(
        Subject("s1", "Maths", "#8B97FF", "Mrs Nowak", "204"),
        Subject("s2", "Physics", "#FFB547", "Mr Wójcik", "Lab 2"),
        Subject("s3", "History", "#F472B6", "", "112"),
        Subject("s4", "English", "#5EE0B0", "Ms Smith", "15"),
        Subject("s5", "PE", "#22D3EE", "", "Gym"),
    )

    private fun les(id: String, s: String, day: DayOfWeek, h: Int, m: Int, len: Long = 45) =
        Lesson(id, s, day, LocalTime.of(h, m), LocalTime.of(h, m).plusMinutes(len), "")

    private val lessons = listOf(
        les("l1", "s1", DayOfWeek.WEDNESDAY, 8, 0), les("l2", "s4", DayOfWeek.WEDNESDAY, 8, 55),
        les("l3", "s2", DayOfWeek.WEDNESDAY, 9, 50, 90), les("l4", "s3", DayOfWeek.WEDNESDAY, 11, 35),
        les("l5", "s5", DayOfWeek.WEDNESDAY, 12, 40),
        les("l6", "s1", DayOfWeek.THURSDAY, 8, 0), les("l7", "s3", DayOfWeek.THURSDAY, 8, 55),
        les("l8", "s4", DayOfWeek.MONDAY, 8, 0), les("l9", "s2", DayOfWeek.TUESDAY, 10, 0), les("l10", "s1", DayOfWeek.FRIDAY, 9, 0),
    )

    private val files = listOf(
        DriveFile("f1", "Physics lab report.pdf", "/", "x", 2_400_000, "c"),
        DriveFile("f2", "IMG_2041.jpg", "/", "x", 3_800_000, "c"),
        DriveFile("f3", "Budget 2027.xlsx", "/", "x", 54_000, "c"),
        DriveFile("f4", "Lecture recording — week 12 thermodynamics.m4a", "/", "x", 41_000_000, "c"),
        DriveFile("f5", "notes.md", "/school", "x", 4_200, "c"),
        DriveFile("f6", "holiday.mp4", "/photos", "x", 182_000_000, "c"),
        DriveFile("f7", "screenshot.png", "/photos", "x", 900_000, "c"),
    )
    private val folders = listOf(Folder("d1", "/school"), Folder("d2", "/photos"), Folder("d3", "/work"), Folder("d4", "/school/maths"))
    private val bottom = 150.dp

    // A cold, grey December day in Warsaw: hourly temperatures from 00:00 today for three days.
    private val forecast = run {
        val start = today.atStartOfDay(zone).toInstant()
        val temps = listOf(-3.0, -3.4, -3.6, -3.8, -4.0, -3.9, -3.5, -2.8, -1.6, -0.4, 0.8, 1.9, 2.6, 3.1, 3.2, 2.7, 1.8, 0.9, 0.2, -0.5, -1.1, -1.6, -2.0, -2.4)
        val codes = listOf(3, 3, 3, 45, 45, 45, 3, 3, 2, 2, 1, 1, 2, 3, 61, 61, 3, 71, 71, 71, 3, 3, 0, 0)
        val hours = (0 until 72).map { i ->
            app.storm.core.WeatherHour(start.plusSeconds(i * 3600L), temps[i % 24] + (i / 24) * 1.5, codes[i % 24], (i % 24) in 8..15, 40)
        }
        app.storm.core.Forecast(
            now.atZone(zone).toInstant(), hours.first { it.time.atZone(zone).hour == 10 }.copy(code = 1), hours,
            listOf(
                app.storm.core.WeatherDay(today, 61, 3.2, -4.0, 70),
                app.storm.core.WeatherDay(today.plusDays(1), 3, 4.7, -2.5, 20),
                app.storm.core.WeatherDay(today.plusDays(2), 71, 1.0, -6.0, 80),
            ),
        )
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        captureRoboImage("build/screenshots/$prefix$name.png") {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                StormTheme(dark = true) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
                }
            }
        }
    }

    @Composable
    private fun WithNav(tab: Tab, content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize()) {
            content()
            StormNavBar(tab, {}, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp))
        }
    }

    @Composable
    private fun Fab(label: String? = null) = Box(Modifier.fillMaxSize()) {
        StormFab(StormIcons.Add, "Add", {}, Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 94.dp), label = label)
    }

    @Test fun today() = shot("1-today") {
        WithNav(Tab.Today) {
            TodayContent(now, zone, tasks, events, projects, setOf("t2"), SyncBadge("Synced", SyncBadge.Kind.Ok),
                {}, {}, {}, {}, {}, {}, {}, bottom, subjects = subjects, lessons = lessons, forecast = forecast, placeName = "Pabianice")
            Fab()
        }
    }

    @Test fun todayNoWeather() = shot("1c-today-no-weather") {
        WithNav(Tab.Today) {
            TodayContent(now, zone, tasks, events, projects, setOf("t2"), SyncBadge("Synced", SyncBadge.Kind.Ok),
                {}, {}, {}, {}, {}, {}, {}, bottom)
            Fab()
        }
    }

    @Test fun weatherIcons() {
        if (prefix.isNotEmpty()) return
        captureRoboImage("build/screenshots/14-weather-icons.png") {
            StormTheme(dark = true) {
                Column(Modifier.background(MaterialTheme.colorScheme.background).padding(16.dp)) {
                    listOf(true, false).forEach { day ->
                        androidx.compose.foundation.layout.Row {
                            app.storm.core.WeatherKind.entries.forEach { k ->
                                WeatherIcon(k, day, 44.dp, Modifier.padding(6.dp), ink = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }

    private val searchResults by lazy {
        app.storm.core.Search.run("lab", tasks, events, files + DriveFile("f8", "Lab safety rules.pdf", "/school", "x", 120_000, "c"),
            projects.associateBy { it.id }, now.atZone(zone).toInstant(), zone)
    }

    @Test fun search() = shot("12-search") {
        SearchContent("lab", {}, searchResults, projects.associateBy { it.id }, emptySet(), today, zone,
            {}, {}, {}, {}, {}, bottomSpace = 24.dp, autoFocus = false)
    }

    @Test fun searchEmpty() = shot("12b-search-empty") {
        SearchContent("", {}, app.storm.core.SearchResults.Empty, emptyMap(), emptySet(), today, zone,
            {}, {}, {}, {}, {}, bottomSpace = 24.dp, autoFocus = false)
    }

    @Test fun weatherSettings() = shot("5e-weather-settings") {
        Column(Modifier.padding(top = 24.dp)) {
            WeatherSettingsCard(app.storm.weather.WeatherPrefs(true, app.storm.core.Place("Kraków", 50.06, 19.94, "Lesser Poland, Poland")), {}, {})
        }
    }

    @Test fun todayEventsOnly() = shot("1b-today-events-only") {
        WithNav(Tab.Today) {
            TodayContent(now, zone, emptyList(), events, projects, emptySet(), SyncBadge("Synced", SyncBadge.Kind.Ok),
                {}, {}, {}, {}, {}, {}, {}, bottom)
            Fab()
        }
    }

    @Test fun themes() {
        if (prefix.isNotEmpty()) return
        listOf(AccentTheme.Forest to false, AccentTheme.Sunset to true, AccentTheme.Rose to false, AccentTheme.Graphite to true).forEach { (accent, dark) ->
            captureRoboImage("build/screenshots/10-theme-${accent.name.lowercase()}-${if (dark) "dark" else "light"}.png") {
                StormTheme(dark = dark, accent = accent) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        WithNav(Tab.Today) {
                            TodayContent(now, zone, tasks, events, projects, emptySet(), SyncBadge("Synced", SyncBadge.Kind.Ok),
                                {}, {}, {}, {}, {}, {}, {}, bottom)
                            Fab()
                        }
                    }
                }
            }
        }
    }

    @Test fun tasks() = shot("2-tasks") {
        WithNav(Tab.Tasks) {
            TasksContent(tasks, projects, setOf("t5"), today, zone, TaskFilter.Open, {}, {}, {}, {}, bottom)
            Fab()
        }
    }

    @Test fun tasksEmpty() = shot("2b-tasks-empty") {
        WithNav(Tab.Tasks) { TasksContent(emptyList(), emptyList(), emptySet(), today, zone, TaskFilter.Open, {}, {}, {}, {}, bottom); Fab() }
    }

    @Test fun calendar() = shot("3-calendar") {
        WithNav(Tab.Calendar) {
            CalendarContent(events, projects, today, today, now, zone, {}, {}, bottom, forecast = forecast)
            Fab()
        }
    }

    @Test fun calendarAllDay() = shot("3b-calendar-other-day") {
        WithNav(Tab.Calendar) { CalendarContent(events, projects, today.plusDays(2), today, now, zone, {}, {}, bottom); Fab() }
    }

    @Test fun drive() = shot("4-drive") {
        WithNav(Tab.Drive) {
            DriveContent(
                "/", allFolderPaths(folders, files),
                files.map { FileUi(it, it.id == "f3", it.id in setOf("f1", "f5"), pinned = it.id == "f1") }, null, {}, {}, {}, {}, bottom,
                photos = PhotosSummary(photos.size, true, "Everything is backed up"),
            )
            Fab("Upload")
        }
    }

    @Test fun driveFolder() = shot("4b-drive-folder") {
        WithNav(Tab.Drive) {
            DriveContent(
                "/school", allFolderPaths(folders, files), files.map { FileUi(it, false, it.id == "f5", pinned = true) }, null, {}, {}, {}, {}, bottom,
                folderPinned = true,
            )
        }
    }

    private val photoColors = listOf(0xFF5C6BC0, 0xFF26A69A, 0xFFFFA726, 0xFFEF5350, 0xFF8D6E63, 0xFF42A5F5, 0xFF9CCC65, 0xFFAB47BC)
    private val photos = (0 until 14).map { i ->
        val taken = now.minusDays(i * 3L).atZone(zone).toInstant()
        DriveFile("p$i", if (i % 5 == 2) "VID_$i.mp4" else "IMG_$i.jpg", DrivePlans.photoFolder(taken, zone), "x", 3_000_000, "c", takenAt = taken)
    }

    @Composable
    private fun FakeThumb(f: DriveFile, m: Modifier) {
        Box(m.background(androidx.compose.ui.graphics.Color(photoColors[f.id.drop(1).toInt() % photoColors.size])))
    }

    @Test fun photos() = shot("4c-photos") {
        WithNav(Tab.Drive) {
            PhotosContent(
                photos,
                BackupUi(
                    app.storm.drive.BackupPrefs(enabled = true),
                    app.storm.drive.BackupStatus(onPhone = 1240, backedUp = 1236, lastRun = now.atZone(zone).toInstant(), message = "Backing up 4 of 8", running = true),
                    needsPermission = false, partialAccess = false,
                ),
                {}, {}, {}, {}, {}, {}, bottom, zone,
            ) { f, m -> FakeThumb(f, m) }
        }
    }

    @Test fun photosSettings() = shot("4e-photos-settings") {
        WithNav(Tab.Drive) {
            PhotosContent(
                photos.take(3),
                BackupUi(app.storm.drive.BackupPrefs(enabled = true), app.storm.drive.BackupStatus(onPhone = 1240, backedUp = 1240, lastRun = now.atZone(zone).toInstant(), message = "Everything is backed up"), false, false),
                {}, {}, {}, {}, {}, {}, bottom, zone, initialSettings = true,
            ) { f, m -> FakeThumb(f, m) }
        }
    }

    @Test fun photosOff() = shot("4d-photos-off") {
        WithNav(Tab.Drive) {
            PhotosContent(
                emptyList(),
                BackupUi(app.storm.drive.BackupPrefs(), app.storm.drive.BackupStatus(), needsPermission = true, partialAccess = false, existing = 1240 to 8_600_000_000L),
                {}, {}, {}, {}, {}, {}, bottom, zone,
            ) { f, m -> FakeThumb(f, m) }
        }
    }

    @Test fun settings() = shot("5-settings") {
        SettingsContent(
            email = "me@example.com", serverUrl = "http://100.114.187.9:8090", signedIn = true,
            sync = SyncState(lastSuccess = now.atZone(zone).toInstant(), message = "Synced"), pendingCount = 0,
            update = UpdateState.UpToDate(12), installedVersion = 12, githubToken = "", signInError = null, signingIn = false,
            onBack = {}, onSignIn = { _, _, _ -> }, onSaveAddress = {}, onSignOut = {}, onSyncNow = {}, onRedownload = {},
            onCheckUpdates = {}, onInstall = {}, onOpenInstaller = {}, onGithubToken = {}, bottomSpace = 24.dp,
            lastSyncedText = { "10:24" },
        )
    }

    @Test fun appearance() = shot("5d-appearance") {
        Column(Modifier.padding(top = 24.dp)) {
            AppearanceCard(app.storm.data.ThemePrefs(accent = "Indigo", pureBlack = true), {})
        }
    }

    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Test fun pickers() = shot("11-pickers") {
        Column(Modifier.padding(16.dp)) {
            androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(28.dp)) {
                androidx.compose.material3.DatePicker(
                    androidx.compose.material3.rememberDatePickerState(initialSelectedDateMillis = today.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()),
                    colors = androidx.compose.material3.DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                )
            }
        }
    }

    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Test fun timePicker() = shot("11b-time-picker") {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(28.dp)) {
                Box(Modifier.padding(24.dp)) { androidx.compose.material3.TimePicker(androidx.compose.material3.rememberTimePickerState(17, 30, true)) }
            }
        }
    }

    @Test fun reminders() = shot("5c-reminders") {
        Column(Modifier.padding(top = 24.dp)) {
            RemindersCard(app.storm.core.ReminderPrefs(), notificationsAllowed = false, onChange = {}, onAllowNotifications = {})
        }
    }

    @Test fun settingsSignedOut() = shot("5b-settings-signed-out") {
        SettingsContent(
            email = "", serverUrl = "", signedIn = false, sync = SyncState(), pendingCount = 0,
            update = UpdateState.Idle, installedVersion = 12, githubToken = "", signInError = null, signingIn = false,
            onBack = {}, onSignIn = { _, _, _ -> }, onSaveAddress = {}, onSignOut = {}, onSyncNow = {}, onRedownload = {},
            onCheckUpdates = {}, onInstall = {}, onOpenInstaller = {}, onGithubToken = {}, bottomSpace = 24.dp,
        )
    }

    @Test fun quickAdd() = shot("6-quick-add") {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(top = 24.dp),
            ) { QuickAddContent(projects, today, {}, initialTitle = "Revise for the chemistry test") }
        }
    }

    @Test fun taskForm() = shot("7-task-form") {
        TaskForm(tasks[0].copy(notes = "Graphs from Tuesday's measurements, plus the error analysis."), projects, {}, {}, {}, inDialog = false)
    }

    @Test fun eventForm() = shot("8-event-form") {
        EventForm(null, today, {}, {}, null, null, inDialog = false)
    }

    @Test fun eventFormEdit() = shot("8b-event-form-edit") {
        EventForm(app.storm.core.Occurrence(events[3], events[3].start, events[3].end), today, {}, {}, {}, {}, inDialog = false)
    }

    @Test fun todayLight() {
        if (prefix.isNotEmpty()) return
        captureRoboImage("build/screenshots/9-today-light.png") {
            StormTheme(dark = false) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    WithNav(Tab.Today) {
                        TodayContent(now, zone, tasks, events, projects, emptySet(), SyncBadge("Synced", SyncBadge.Kind.Ok),
                            {}, {}, {}, {}, {}, {}, {}, bottom)
                        Fab()
                    }
                }
            }
        }
    }
    @Test fun timetable() = shot("10-timetable") {
        WithNav(Tab.Calendar) {
            TimetableContent(subjects, lessons, tasks, emptySet(), DayOfWeek.WEDNESDAY, now, zone, {}, {}, {}, {}, {}, {}, {}, {}, bottom)
            Fab()
        }
    }

    @Test fun timetableEmpty() = shot("10b-timetable-empty") {
        WithNav(Tab.Calendar) {
            TimetableContent(emptyList(), emptyList(), emptyList(), emptySet(), DayOfWeek.WEDNESDAY, now, zone, {}, {}, {}, {}, {}, {}, {}, {}, bottom)
        }
    }

    @Test fun timetableThursday() = shot("10c-timetable-tomorrow") {
        WithNav(Tab.Calendar) {
            TimetableContent(subjects, lessons, tasks, emptySet(), DayOfWeek.THURSDAY, now, zone, {}, {}, {}, {}, {}, {}, {}, {}, bottom)
            Fab()
        }
    }

    @Test fun timetableFromKreda() = shot("10d-timetable-kreda") {
        WithNav(Tab.Calendar) {
            TimetableContent(
                subjects, lessons, tasks, emptySet(), DayOfWeek.WEDNESDAY, now, zone, {}, {}, {}, {}, {}, {}, {}, {}, bottom,
                kreda = app.storm.kreda.KredaState(
                    installed = true, enabled = true, allowed = true,
                    lastImport = now.minusMinutes(12).atZone(zone).toInstant(), kredaFetched = now.minusHours(1).atZone(zone).toInstant(),
                ),
            )
            Fab()
        }
    }

    @Test fun calendarWithSwitch() = shot("3c-calendar-switch") {
        WithNav(Tab.Calendar) { CalendarContent(events, projects, today, today, now, zone, {}, {}, bottom, onMode = {}, onView = {}); Fab() }
    }

    @Test fun calendarMonth() = shot("3d-calendar-month") {
        WithNav(Tab.Calendar) {
            MonthContent(events, projects, today.plusDays(1), today, now, zone, {}, {}, bottom, onView = {}, onMode = {}, forecast = forecast)
            Fab(addOnLabel(today.plusDays(1)))
        }
    }

    @Test fun calendarAgenda() = shot("3e-calendar-agenda") {
        WithNav(Tab.Calendar) {
            AgendaContent(events, projects, today, now, zone, {}, bottom, onView = {}, onMode = {})
            Fab(addOnLabel(today))
        }
    }

    @Test fun lessonForm() = shot("11-lesson-form") {
        LessonForm(lessons[2], subjects, DayOfWeek.WEDNESDAY, {}, { _, _ -> }, {}, inDialog = false)
    }

    @Test fun subjectForm() = shot("11b-subject-form") {
        SubjectForm(subjects[0], "#8B97FF", {}, {}, {}, inDialog = false)
    }

    @Test fun taskFormSubtasks() = shot("7b-task-form-subtasks") {
        TaskForm(tasks.first { it.id == "t6" }, projects, {}, {}, {}, inDialog = false, subjects = subjects)
    }

    @Test fun homeworkAdd() = shot("6b-homework-add") {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(top = 24.dp),
            ) { QuickAddContent(projects, today, {}, initialTitle = "Exercises 5.1 to 5.6", subjects = subjects, initialSubject = "s1", initialDue = today.plusDays(1)) }
        }
    }

    /** A real school's worth of subjects: the options scroll and Add task stays pinned at full height. */
    private val manySubjects = listOf(
        "Biologia", "Chemia", "Fizyka", "Geografia", "Historia", "Język angielski", "Język angielski zawodowy",
        "Język niemiecki", "Język polski", "Matematyka", "Programowanie aplikacji internetowych.",
        "Projektowanie i administrowanie bazami", "Wychowanie fizyczne",
    ).mapIndexed { i, n -> Subject("m$i", n, listOf("#F472B6", "#5EE0B0", "#22D3EE", "#FF7A6B", "#FFB547", "#8B97FF")[i % 6], "", "") }

    @Composable
    private fun sheet(maxHeight: androidx.compose.ui.unit.Dp?, content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .then(if (maxHeight != null) Modifier.heightIn(max = maxHeight) else Modifier.statusBarsPadding().padding(top = 48.dp))
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).padding(top = 24.dp),
            ) { content() }
        }
    }

    @Test fun quickAddManySubjects() = shot("6c-quick-add-many-subjects") {
        sheet(null) { QuickAddContent(projects, today, {}, subjects = manySubjects) }
    }

    /** Roughly what's left above the keyboard on the phone. */
    @Test fun quickAddKeyboardUp() = shot("6d-quick-add-keyboard-up") {
        sheet(380.dp) { QuickAddContent(projects, today, {}, initialTitle = "Zadanie 5.3", subjects = manySubjects) }
    }
}

/** Samsung Galaxy S25 at its default display size (360 dp wide) with large text, where titles used to get cut off. */
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-xxhdpi")
class ScreenshotS25Test : ScreenshotTest() {
    override val prefix = "s25-"
    override val fontScale = 1.3f
}
