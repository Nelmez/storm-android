package app.storm.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** A place to show weather for. Chosen by name in Settings (Open-Meteo geocoding), kept on this device only. */
data class Place(val name: String, val latitude: Double, val longitude: Double, val region: String = "") {
    /** "Kraków, Lesser Poland" style label for lists. */
    val label: String get() = if (region.isBlank()) name else "$name, $region"

    companion object {
        val Home = Place("Pabianice", 51.6645, 19.3546, "Łódź Voivodeship, Poland")
    }
}

/** WMO weather codes folded into the few kinds the apps draw an icon for. */
enum class WeatherKind(val label: String) {
    Clear("Clear"), PartlyCloudy("Partly cloudy"), Cloudy("Cloudy"), Fog("Fog"),
    Drizzle("Drizzle"), Rain("Rain"), Snow("Snow"), Thunder("Thunderstorm");

    companion object {
        fun of(code: Int): WeatherKind = when (code) {
            0 -> Clear
            1, 2 -> PartlyCloudy
            3 -> Cloudy
            45, 48 -> Fog
            in 51..57 -> Drizzle
            in 61..67, in 80..82 -> Rain
            in 71..77, 85, 86 -> Snow
            in 95..99 -> Thunder
            else -> Cloudy
        }
    }
}

data class WeatherHour(val time: Instant, val tempC: Double, val code: Int, val isDay: Boolean, val rainChance: Int?) {
    val kind: WeatherKind get() = WeatherKind.of(code)
}

data class WeatherDay(val date: LocalDate, val code: Int, val maxC: Double, val minC: Double, val rainChance: Int?) {
    val kind: WeatherKind get() = WeatherKind.of(code)
}

/** One Open-Meteo answer: now, the next days by the hour, and daily highs and lows. Temperatures are °C. */
data class Forecast(
    val fetchedAt: Instant,
    val current: WeatherHour?,
    val hours: List<WeatherHour>,
    val days: List<WeatherDay>,
) {
    /** The hour slot that covers [at], or null when it's outside the forecast (more than a week ahead, or past). */
    fun hourAt(at: Instant): WeatherHour? {
        val i = hours.indexOfLast { !it.time.isAfter(at) }
        if (i < 0) return null
        val h = hours[i]
        return h.takeIf { at.epochSecond - it.time.epochSecond < 3600 }
    }

    fun day(date: LocalDate): WeatherDay? = days.firstOrNull { it.date == date }

    /** "Now" if the forecast is fresh, else the hourly slot for the current time. */
    fun now(at: Instant = Instant.now()): WeatherHour? =
        if (current != null && at.epochSecond - current.time.epochSecond < 3 * 3600) current else hourAt(at)

    fun isStale(at: Instant = Instant.now(), maxAgeMinutes: Long = 30): Boolean = at.epochSecond - fetchedAt.epochSecond > maxAgeMinutes * 60

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Parses a forecast answer fetched with timeformat=unixtime (see [OpenMeteo.forecastUrl]). */
        fun parse(text: String, fetchedAt: Instant): Forecast {
            val o = json.parseToJsonElement(text).jsonObject
            val offset = (o["utc_offset_seconds"] as? JsonPrimitive)?.intOrNull ?: 0
            val current = (o["current"] as? JsonObject)?.let { c ->
                val t = c.num("time")?.toLong() ?: return@let null
                val temp = c.num("temperature_2m") ?: return@let null
                WeatherHour(Instant.ofEpochSecond(t), temp, c.num("weather_code")?.toInt() ?: 3, (c.num("is_day") ?: 1.0) > 0.5, null)
            }
            val hours = (o["hourly"] as? JsonObject)?.let { h ->
                val times = h.longs("time")
                val temps = h.doubles("temperature_2m")
                val codes = h.doubles("weather_code")
                val day = h.doubles("is_day")
                val rain = h.doubles("precipitation_probability")
                times.indices.mapNotNull { i ->
                    val t = times[i] ?: return@mapNotNull null
                    val temp = temps.getOrNull(i) ?: return@mapNotNull null
                    WeatherHour(Instant.ofEpochSecond(t), temp, codes.getOrNull(i)?.toInt() ?: 3,
                        (day.getOrNull(i) ?: 1.0) > 0.5, rain.getOrNull(i)?.toInt())
                }
            } ?: emptyList()
            val days = (o["daily"] as? JsonObject)?.let { d ->
                val times = d.longs("time")
                val codes = d.doubles("weather_code")
                val max = d.doubles("temperature_2m_max")
                val min = d.doubles("temperature_2m_min")
                val rain = d.doubles("precipitation_probability_max")
                times.indices.mapNotNull { i ->
                    val t = times[i] ?: return@mapNotNull null
                    // Daily times are local midnight as unix seconds; shift by the place's offset to get the date.
                    val date = Instant.ofEpochSecond(t + offset).atZone(ZoneOffset.UTC).toLocalDate()
                    WeatherDay(date, codes.getOrNull(i)?.toInt() ?: 3, max.getOrNull(i) ?: return@mapNotNull null,
                        min.getOrNull(i) ?: return@mapNotNull null, rain.getOrNull(i)?.toInt())
                }
            } ?: emptyList()
            return Forecast(fetchedAt, current, hours, days)
        }

        private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
        private fun JsonObject.longs(key: String): List<Long?> =
            (this[key] as? JsonArray)?.map { (it as? JsonPrimitive)?.longOrNull } ?: emptyList()
        private fun JsonObject.doubles(key: String): List<Double?> =
            (this[key] as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull } ?: emptyList()
    }
}

/** "3°" (rounded, with -0 shown as 0). */
fun celsius(value: Double): String {
    val r = value.roundToInt()
    return "${if (r == 0) 0 else r}°"
}

/**
 * Open-Meteo: free for personal use, no account or API key. Forecast in °C for any place,
 * and a place-name search for Settings.
 */
class OpenMeteo(
    private val forecastBase: String = "https://api.open-meteo.com",
    private val geocodingBase: String = "https://geocoding-api.open-meteo.com",
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun forecastUrl(place: Place): String = "$forecastBase/v1/forecast".toHttpUrl().newBuilder()
        .addQueryParameter("latitude", "%.4f".format(java.util.Locale.ROOT, place.latitude))
        .addQueryParameter("longitude", "%.4f".format(java.util.Locale.ROOT, place.longitude))
        .addQueryParameter("current", "temperature_2m,weather_code,is_day")
        .addQueryParameter("hourly", "temperature_2m,weather_code,is_day,precipitation_probability")
        .addQueryParameter("daily", "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
        .addQueryParameter("timezone", "auto")
        .addQueryParameter("forecast_days", "8")
        .addQueryParameter("timeformat", "unixtime")
        .build().toString()

    /** Returns the raw answer too, so the app can cache it and show weather offline. */
    suspend fun forecast(place: Place, now: Instant = Instant.now()): Pair<Forecast, String> = withContext(Dispatchers.IO) {
        val text = get(forecastUrl(place))
        Forecast.parse(text, now) to text
    }

    suspend fun searchPlaces(name: String): List<Place> = withContext(Dispatchers.IO) {
        if (name.isBlank()) return@withContext emptyList()
        val url = "$geocodingBase/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("name", name.trim())
            .addQueryParameter("count", "8")
            .addQueryParameter("language", "en")
            .addQueryParameter("format", "json")
            .build().toString()
        parsePlaces(get(url))
    }

    internal fun parsePlaces(text: String): List<Place> {
        val results = json.parseToJsonElement(text).jsonObject["results"] as? JsonArray ?: return emptyList()
        return results.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val lat = (o["latitude"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            val lon = (o["longitude"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            val region = listOfNotNull(o.optStr("admin1"), o.optStr("country")).joinToString(", ")
            Place(o.str("name"), lat, lon, region)
        }
    }

    private fun get(url: String): String {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Weather service answered ${r.code}")
            return r.body.string()
        }
    }
}
