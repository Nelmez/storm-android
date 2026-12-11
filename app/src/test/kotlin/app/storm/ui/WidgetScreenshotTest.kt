package app.storm.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import org.robolectric.RuntimeEnvironment
import app.storm.core.CalendarEvent
import app.storm.core.Forecast
import app.storm.core.Priority
import app.storm.core.Project
import app.storm.core.Task
import app.storm.core.WeatherDay
import app.storm.core.WeatherHour
import app.storm.data.ThemePrefs
import app.storm.widget.AgendaData
import app.storm.widget.AgendaWidgetContent
import app.storm.widget.QuickAddWidgetContent
import app.storm.widget.StormGlanceTheme
import app.storm.widget.buildAgenda
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

/** Renders the home screen widgets through Glance's RemoteViews, the same way the launcher would. */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-night-xxhdpi")
class WidgetScreenshotTest {
    private val zone = ZoneId.of("Europe/Warsaw")
    private val now = LocalDateTime.of(2026, 12, 9, 10, 24)
    private val today = now.toLocalDate()

    init {
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        Locale.setDefault(Locale.UK)
    }

    private fun at(h: Int, m: Int = 0, plus: Long = 0) = today.plusDays(plus).atTime(h, m).atZone(zone).toInstant()

    private val projects = listOf(Project("p1", "School", "#6D7BFF"), Project("p2", "Home", "#5EE0B0"))
    private val tasks = listOf(
        Task("t1", "Finish physics lab report", "", false, Task.dueAtNoon(today.minusDays(1), zone), Priority.high, "p1"),
        Task("t2", "Read chapter 7 for history", "", false, Task.dueAtNoon(today, zone), Priority.medium, "p1"),
        Task("t3", "Water the plants", "", true, Task.dueAtNoon(today, zone), Priority.low, "p2"),
    )
    private fun ev(id: String, title: String, s: java.time.Instant, e: java.time.Instant, p: String?) =
        CalendarEvent(id, title, "", s, e, false, null, emptyList(), p, zone.id, emptySet())
    private val events = listOf(
        ev("e1", "Physics lab", at(10), at(11, 30), "p1"),
        ev("e2", "Lunch with Kuba", at(13), at(14), "p2"),
        ev("e3", "Gym", at(17, 30), at(19), null),
        ev("e4", "English", at(9, 0, 1), at(9, 45, 1), "p1"),
    )
    private val forecast = run {
        val start = today.atStartOfDay(zone).toInstant()
        val hours = (0 until 48).map { i -> WeatherHour(start.plusSeconds(i * 3600L), -3.0 + (i % 24) * 0.3, if (i % 24 in 12..15) 61 else 3, i % 24 in 8..15, 30) }
        Forecast(now.atZone(zone).toInstant(), hours[10].copy(code = 2), hours, listOf(WeatherDay(today, 61, 3.0, -4.0, 60)))
    }

    private fun render(name: String, w: Int, h: Int, content: @androidx.compose.runtime.Composable () -> Unit) = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val result = GlanceRemoteViews().compose(context, DpSize(w.dp, h.dp)) { StormGlanceTheme(ThemePrefs()) { content() } }
        val parent = FrameLayout(context)
        val view = result.remoteViews.apply(context, parent)
        val density = context.resources.displayMetrics.density
        val pw = (w * density).toInt(); val ph = (h * density).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, pw, ph)
        val bmp = Bitmap.createBitmap(pw + 64, ph + 64, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(0xFF2B2D3A.toInt()) // stand-in for a wallpaper
        canvas.translate(32f, 32f)
        view.draw(canvas)
        bmp.captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun agenda() = render("13-widget-agenda", 320, 300) {
        AgendaWidgetContent(buildAgenda(tasks, events, projects, forecast, now, zone))
    }

    @Test fun agendaEmpty() = render("13b-widget-agenda-empty", 320, 170) {
        AgendaWidgetContent(buildAgenda(emptyList(), events.takeLast(1), projects, forecast, now, zone))
    }

    @Test fun agendaLessonsLeft() = render("13d-widget-agenda-lessons", 320, 170) {
        val subjects = listOf(app.storm.core.Subject("s1", "Maths", "#F2B33D", "", "12"))
        val lessons = listOf(
            app.storm.core.Lesson("l1", "s1", today.dayOfWeek, java.time.LocalTime.of(11, 0), java.time.LocalTime.of(11, 45), ""),
            app.storm.core.Lesson("l2", "s1", today.dayOfWeek, java.time.LocalTime.of(12, 0), java.time.LocalTime.of(12, 45), ""),
        )
        val data = buildAgenda(tasks.filter { it.completed }, emptyList(), projects, forecast, now, zone, subjects = subjects, lessons = lessons)
        org.junit.Assert.assertEquals("Tasks done, 2 lessons to go", data.emptyHeadline)
        AgendaWidgetContent(data)
    }

    @Test fun quickAdd() = render("13c-widget-quick-add", 300, 64) { QuickAddWidgetContent() }
}
