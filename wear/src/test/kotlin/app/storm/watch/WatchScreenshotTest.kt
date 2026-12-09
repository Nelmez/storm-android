package app.storm.watch

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import app.storm.core.WatchEvent
import app.storm.core.WatchSnapshot
import app.storm.core.WatchTask
import app.storm.watch.ui.HomeScreen
import app.storm.watch.ui.RefreshState
import app.storm.watch.ui.StormWatchTheme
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
 * Renders the watch app on a round screen into wear/build/screenshots/ (CI publishes them to the screenshots branch).
 * Galaxy Watch8 Classic: 438 px round at about 2x density, close to Wear OS's "large round" (227 dp).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w227dp-h227dp-small-notlong-round-watch-xhdpi-keyshidden-nonav")
class WatchScreenshotTest {
    private val zone: ZoneId = ZoneId.of("Europe/Warsaw")
    private val now = LocalDateTime.of(2026, 12, 9, 10, 5).atZone(zone).toInstant()
    private val today: LocalDate = LocalDate.of(2026, 12, 9)

    init {
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
        Locale.setDefault(Locale.UK)
    }

    private fun at(day: LocalDate, h: Int, m: Int = 0) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private val snapshot = WatchSnapshot(
        generatedAt = now.toEpochMilli() - 4 * 60_000,
        phoneVersion = 30,
        tasks = listOf(
            WatchTask("t1", "Physics worksheet", at(today.minusDays(1), 12), "high", "School", "#6D7BFF"),
            WatchTask("t2", "Buy bread and milk", at(today, 12), "medium", "Home", "#5EE0B0"),
            WatchTask("t3", "Email Mr Nowak about the trip", at(today, 12), "low", "School", "#6D7BFF"),
            WatchTask("t4", "Wear OS tile polish", at(today.plusDays(2), 12), "medium", "Storm", "#FFB547"),
            WatchTask("t5", "Read chapter 4", null, "low", null, null),
        ),
        events = listOf(
            WatchEvent("e0", "Szymon's birthday", at(today, 0), at(today.plusDays(1), 0), allDay = true, color = "#FFB547"),
            WatchEvent("e1", "Maths", at(today, 8), at(today, 8, 45), color = "#6D7BFF"),
            WatchEvent("e2", "Physics", at(today, 10, 30), at(today, 11, 15), color = "#6D7BFF"),
            WatchEvent("e3", "Basketball", at(today, 16), at(today, 17, 30), color = "#5EE0B0"),
            WatchEvent("e4", "Chemistry test", at(today.plusDays(1), 9), at(today.plusDays(1), 9, 45), color = "#6D7BFF"),
        ),
    )

    private val ticked = mapOf(
        "t9" to LocalTick(WatchTask("t9", "Pack PE kit", at(today, 12), "medium", "School", "#6D7BFF"), true, now.toEpochMilli() - 600_000),
    )

    private fun shot(name: String, state: WatchState, scrollTo: Int = 0, refresh: RefreshState = RefreshState.Idle) {
        captureRoboImage("build/screenshots/wear-$name.png") {
            Round {
                HomeScreen(
                    state = state, now = now, zone = zone, ownVersion = 30, refresh = refresh,
                    onToggle = { _, _ -> }, onRefresh = {},
                    listState = rememberScalingLazyListState(initialCenterItemIndex = scrollTo),
                )
            }
        }
    }

    @Composable
    private fun Round(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Color(0xFF202020))) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(Color.Black)) {
                StormWatchTheme(content)
            }
        }
    }

    private val full = WatchState(snapshot, ticked)

    @Test fun top() = shot("1-top", full)
    @Test fun schedule() = shot("2-schedule", full, scrollTo = 4)
    @Test fun tasks() = shot("3-tasks", full, scrollTo = 8)
    @Test fun later() = shot("4-later", full, scrollTo = 12)
    @Test fun bottom() = shot("5-bottom", full, scrollTo = 19)
    @Test fun notLinked() = shot("6-not-linked", WatchState())
    @Test fun allClear() = shot("7-all-clear", WatchState(snapshot.copy(tasks = emptyList(), events = emptyList())))
}
