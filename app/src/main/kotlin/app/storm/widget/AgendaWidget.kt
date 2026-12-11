package app.storm.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.storm.R
import app.storm.StormApp
import app.storm.core.Collections
import app.storm.core.WeatherHour
import app.storm.core.celsius
import app.storm.core.jsonOf
import app.storm.data.ThemePrefs
import app.storm.ui.AccentTheme
import app.storm.ui.MainActivity
import app.storm.ui.Tab
import app.storm.ui.accentScheme
import app.storm.weather.WeatherArt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.ZoneId

/** Home screen widget: today's events and tasks with the weather. Tick a task right on the home screen. */
class AgendaWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = (context.applicationContext as StormApp).container
        withTimeoutOrNull(5_000) { c.weather.refresh() }
        val data = buildAgenda(
            c.repo.tasks.first(), c.repo.events.first(), c.repo.projects.first(), c.weather.forecast.value,
            LocalDateTime.now(), ZoneId.systemDefault(),
            subjects = c.repo.subjects.first(), lessons = c.repo.lessons.first(),
        )
        val theme = c.settings.theme.value
        provideContent {
            StormGlanceTheme(theme) { AgendaWidgetContent(data) }
        }
    }
}

class AgendaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AgendaWidget()
}

/** Wallpaper colours when the app uses them (Glance's default), otherwise the app's accent theme. */
@Composable
fun StormGlanceTheme(theme: ThemePrefs, content: @Composable () -> Unit) {
    if (theme.wallpaper && android.os.Build.VERSION.SDK_INT >= 31) GlanceTheme(content = content)
    else {
        val accent = AccentTheme.entries.firstOrNull { it.name == theme.accent } ?: AccentTheme.Indigo
        GlanceTheme(colors = ColorProviders(light = accentScheme(accent, false), dark = accentScheme(accent, true)), content = content)
    }
}

private fun fixed(c: Color) = androidx.glance.color.ColorProvider(day = c, night = c)

internal fun openIntent(context: Context, tab: Tab? = null, action: String? = null): Intent =
    Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .apply {
            tab?.let { putExtra(MainActivity.EXTRA_TAB, it.name) }
            action?.let { putExtra(MainActivity.EXTRA_ACTION, it) }
            // Distinct data keeps Android from merging the widget's different PendingIntents into one.
            data = android.net.Uri.parse("storm://widget/${tab?.name ?: "-"}/${action ?: "-"}")
        }

private val TaskIdKey = ActionParameters.Key<String>("taskId")

/** Ticks a task from the widget. */
class ToggleTaskAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[TaskIdKey] ?: return
        val c = (context.applicationContext as StormApp).container
        val task = c.repo.tasks.first().firstOrNull { it.id == id } ?: return
        c.repo.update(Collections.TASKS, id, jsonOf("completed" to !task.completed))
        AgendaWidget().updateAll(context)
    }
}

@Composable
fun AgendaWidgetContent(data: AgendaData) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    Column(
        GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(colors.surface)
            .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 4.dp),
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.defaultWeight().clickable(actionStartActivity(openIntent(context, Tab.Today)))) {
                Text(data.weekday.uppercase(), style = TextStyle(color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                Text(data.date, style = TextStyle(color = colors.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            }
            data.now?.let { w ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.padding(end = 8.dp)
                    .clickable(actionStartActivity(openIntent(context, Tab.Today)))) {
                    WeatherImage(w, 28)
                    Spacer(GlanceModifier.width(4.dp))
                    Text(celsius(w.tempC), style = TextStyle(color = colors.onSurface, fontSize = 20.sp), maxLines = 1)
                }
            }
            RoundButton(R.drawable.widget_add, "New task", colors.primary, colors.onPrimary,
                actionStartActivity(openIntent(context, Tab.Today, MainActivity.ACTION_QUICK_ADD)))
        }
        Spacer(GlanceModifier.height(10.dp))

        val nothing = data.events.isEmpty() && data.tasks.isEmpty()
        if (nothing) {
            Column(GlanceModifier.fillMaxWidth().defaultWeight().clickable(actionStartActivity(openIntent(context, Tab.Calendar)))) {
                Text(data.emptyHeadline, style = TextStyle(color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium))
                (data.nextLesson ?: data.tomorrow)?.let {
                    Spacer(GlanceModifier.height(8.dp))
                    ItemRow(it)
                }
            }
        } else {
            // A plain column (not a scrolling list): it renders the same on every launcher and shows how many
            // rows fit the widget's current size, with "+N more" for the rest.
            val all = data.events + data.tasks
            val fits = ((LocalSize.current.height.value - 74f) / 50f).toInt().coerceAtLeast(1)
            val shown = if (all.size > fits) all.take(maxOf(1, fits - 1)) else all
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                shown.forEach { ItemRow(it) }
                if (all.size > shown.size) {
                    Text("+${all.size - shown.size} more", style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp),
                        modifier = GlanceModifier.padding(start = 4.dp).clickable(actionStartActivity(openIntent(context, Tab.Today))))
                }
            }
        }
    }
}

@Composable
private fun ItemRow(item: AgendaItem) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val open = actionStartActivity(openIntent(context, if (item.isTask) Tab.Tasks else Tab.Calendar))
    Box(GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(
            GlanceModifier.fillMaxWidth().cornerRadius(14.dp).background(colors.surfaceVariant).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (item.isTask) {
                Image(
                    ImageProvider(R.drawable.widget_ring), "Mark done",
                    GlanceModifier.size(26.dp).clickable(actionRunCallback<ToggleTaskAction>(actionParametersOf(TaskIdKey to item.id))),
                    colorFilter = ColorFilter.tint(if (item.overdue) colors.error else fixed(Color(item.color))),
                )
            } else {
                Box(GlanceModifier.width(4.dp).height(30.dp).cornerRadius(2.dp).background(fixed(Color(item.color)))) {}
            }
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight().clickable(open)) {
                Text(item.title, style = TextStyle(color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                Text(item.detail, style = TextStyle(color = if (item.overdue) colors.error else colors.onSurfaceVariant, fontSize = 12.sp), maxLines = 1)
            }
            item.weather?.let { w ->
                Spacer(GlanceModifier.width(6.dp))
                WeatherImage(w, 18)
                Spacer(GlanceModifier.width(2.dp))
                Text(celsius(w.tempC), style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp), maxLines = 1)
            }
        }
    }
}

@Composable
internal fun RoundButton(icon: Int, description: String, bg: ColorProvider, fg: ColorProvider, action: androidx.glance.action.Action, size: Int = 40) {
    Box(
        GlanceModifier.size(size.dp).cornerRadius((size / 2).dp).background(bg).clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Image(ImageProvider(icon), description, GlanceModifier.size((size * 0.55f).dp), colorFilter = ColorFilter.tint(fg))
    }
}

@Composable
private fun WeatherImage(w: WeatherHour, sizeDp: Int) {
    val context = LocalContext.current
    val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val px = (sizeDp * context.resources.displayMetrics.density).toInt().coerceAtLeast(16)
    val ink = if (night) 0xFFC6C8D8.toInt() else 0xFF5A5D72.toInt()
    Image(ImageProvider(WeatherArt.bitmap(w.kind, w.isDay, px, ink)), w.kind.label, GlanceModifier.size(sizeDp.dp))
}

/** Redraws every Storm widget (after data, weather or theme changes). */
suspend fun updateWidgets(context: Context) {
    runCatching { AgendaWidget().updateAll(context) }
    runCatching { QuickAddWidget().updateAll(context) }
}
