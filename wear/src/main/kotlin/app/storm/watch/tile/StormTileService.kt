package app.storm.watch.tile

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.TimelineBuilders.Timeline
import androidx.wear.protolayout.material3.ColorScheme
import androidx.wear.protolayout.material3.MaterialScope
import androidx.wear.protolayout.material3.Typography
import androidx.wear.protolayout.material3.primaryLayout
import androidx.wear.protolayout.material3.text
import androidx.wear.protolayout.material3.textEdgeButton
import androidx.wear.protolayout.types.argb
import androidx.wear.protolayout.types.layoutString
import androidx.wear.tiles.Material3TileService
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import app.storm.watch.MainActivity
import app.storm.watch.WatchStore
import app.storm.watch.agenda
import app.storm.watch.ui.startsIn
import app.storm.watch.ui.time
import java.time.Instant
import java.time.ZoneId

private val tileColors = ColorScheme(
    primary = 0xFF8B97FF.toInt().argb,
    onPrimary = 0xFF0B0D3A.toInt().argb,
    primaryContainer = 0xFF6D7BFF.toInt().argb,
    onPrimaryContainer = 0xFFFFFFFF.toInt().argb,
    secondary = 0xFFFFB547.toInt().argb,
    tertiary = 0xFF5EE0B0.toInt().argb,
    surfaceContainer = 0xFF161826.toInt().argb,
    onSurface = 0xFFECEDF7.toInt().argb,
    onSurfaceVariant = 0xFF9A9DB8.toInt().argb,
    background = 0xFF000000.toInt().argb,
    onBackground = 0xFFECEDF7.toInt().argb,
)

/** "Storm today" tile: the event happening now or next, and how many tasks are due today. Tap opens the app. */
class StormTileService : Material3TileService(allowDynamicTheme = false, defaultColorScheme = tileColors) {

    override suspend fun MaterialScope.tileResponse(requestParams: RequestBuilders.TileRequest): TileBuilders.Tile {
        val ctx = this@StormTileService
        WatchStore.init(ctx)
        val state = WatchStore.state.value
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val a = state.agenda(now, zone)
        val next = a.next

        val (headline, detail) = when {
            state.snapshot == null -> "Open Storm" to "on your phone to link"
            next != null -> next.title to "${startsIn(next.start, next.end, now, zone).lowercase().replaceFirstChar { it.uppercase() }}"
            else -> "No more events" to "today"
        }
        val tasksLine = when (val n = a.dueToday.size) {
            0 -> if (state.snapshot == null) "" else "No tasks due"
            1 -> "1 task due today"
            else -> "$n tasks due today"
        }
        val nextTime = next?.let { if (it.start > now.toEpochMilli()) time(it.start, zone) else null }

        val open = ModifiersBuilders.Clickable.Builder()
            .setId("open")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder().setAndroidActivity(
                    ActionBuilders.AndroidActivity.Builder()
                        .setPackageName(ctx.packageName)
                        .setClassName(MainActivity::class.java.name)
                        .build()
                ).build()
            ).build()

        val main = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .apply {
                if (nextTime != null) addContent(text(nextTime.layoutString, typography = Typography.NUMERAL_SMALL, color = colorScheme.primary))
                addContent(text(headline.layoutString, typography = Typography.TITLE_MEDIUM, maxLines = 2, color = colorScheme.onSurface))
                if (nextTime == null) addContent(text(detail.layoutString, typography = Typography.BODY_SMALL, color = colorScheme.onSurfaceVariant))
                if (tasksLine.isNotEmpty()) addContent(
                    text(tasksLine.layoutString, typography = Typography.LABEL_MEDIUM,
                        color = if (a.dueToday.isNotEmpty()) colorScheme.secondary else colorScheme.tertiary)
                )
            }.build()

        val layout = primaryLayout(
            titleSlot = { text("Storm".layoutString) },
            mainSlot = { main },
            bottomSlot = { textEdgeButton(onClick = open, labelContent = { text("Open".layoutString) }) },
        )

        return TileBuilders.Tile.Builder()
            .setResourcesVersion("1")
            .setTileTimeline(Timeline.fromLayoutElement(layout))
            // "In 25 min" goes stale; the phone also pushes an update whenever data changes.
            .setFreshnessIntervalMillis(10 * 60 * 1000L)
            .build()
    }
}
