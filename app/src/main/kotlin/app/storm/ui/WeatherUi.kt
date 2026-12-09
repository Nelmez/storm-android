package app.storm.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.storm.core.Forecast
import app.storm.core.WeatherDay
import app.storm.core.WeatherHour
import app.storm.core.WeatherKind
import app.storm.core.celsius
import app.storm.weather.WeatherArt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun WeatherIcon(kind: WeatherKind, isDay: Boolean, size: Dp, modifier: Modifier = Modifier, ink: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Canvas(modifier.size(size).semantics { contentDescription = kind.label }) {
        drawIntoCanvas { WeatherArt.draw(it.nativeCanvas, kind, isDay, this.size.minDimension, ink.toArgb()) }
    }
}

/** Small "☁ 3°" tag shown beside an event. */
@Composable
fun WeatherTag(hour: WeatherHour, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        WeatherIcon(hour.kind, hour.isDay, 18.dp, ink = color)
        Spacer(Modifier.width(4.dp))
        Text(celsius(hour.tempC), style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1, softWrap = false)
    }
}

/** "☁ 4° / -1°" for a whole day (calendar day header). */
@Composable
fun WeatherDayTag(day: WeatherDay, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        WeatherIcon(day.kind, true, 18.dp, ink = c)
        Spacer(Modifier.width(4.dp))
        Text("${celsius(day.maxC)} / ${celsius(day.minC)}", style = MaterialTheme.typography.bodyMedium, color = c, maxLines = 1, softWrap = false)
    }
}

/** The weather card on Today: now, today's high and low, and the next hours. */
@Composable
fun WeatherCard(forecast: Forecast, placeName: String, now: Instant, zone: ZoneId, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val current = forecast.now(now) ?: return
    val today = forecast.day(now.atZone(zone).toLocalDate())
    val start = forecast.hours.indexOfFirst { it.time > now }
    val next = if (start < 0) emptyList() else forecast.hours.drop(start).filterIndexed { i, _ -> i % 2 == 0 }.take(5)
    StormCard(modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WeatherIcon(current.kind, current.isDay, 48.dp, ink = colors.onSurface)
            Spacer(Modifier.width(14.dp))
            Text(celsius(current.tempC), style = MaterialTheme.typography.displaySmall, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(current.kind.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val parts = listOfNotNull(
                    today?.let { "H ${celsius(it.maxC)}  L ${celsius(it.minC)}" },
                    today?.rainChance?.takeIf { it >= 20 }?.let { "$it% rain" },
                )
                if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
                Text(placeName, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (next.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                next.forEach { h ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(h.time.atZone(zone).toLocalTime().format(timeFormat), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, softWrap = false)
                        Spacer(Modifier.height(6.dp))
                        WeatherIcon(h.kind, h.isDay, 24.dp)
                        Spacer(Modifier.height(6.dp))
                        Text(celsius(h.tempC), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

/** Weather for an event starting at [start]: the hourly slot, or the day for all-day events. */
fun Forecast?.forEvent(start: Instant, allDay: Boolean, zone: ZoneId): WeatherHour? {
    if (this == null) return null
    if (!allDay) return hourAt(start)
    val d = day(start.atZone(zone).toLocalDate()) ?: return null
    return WeatherHour(start, d.maxC, d.code, true, d.rainChance)
}

fun Forecast?.forDay(day: LocalDate): WeatherDay? = this?.day(day)
