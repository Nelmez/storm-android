package app.storm.weather

import android.content.Context
import app.storm.core.Forecast
import app.storm.core.OpenMeteo
import app.storm.core.Place
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

data class WeatherPrefs(val enabled: Boolean = true, val place: Place = Place.Warsaw)

/**
 * Weather for the Today screen, the calendar and the widget. Comes from Open-Meteo (free, no key) for one
 * place chosen in Settings, and the last answer is kept so weather still shows offline.
 * Settings live on this phone only; nothing weather-related is synced to the server.
 */
class WeatherStore(context: Context, private val api: OpenMeteo = OpenMeteo()) {
    private val prefs = context.getSharedPreferences("weather", Context.MODE_PRIVATE)
    private val lock = Mutex()

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<WeatherPrefs> = _settings

    private val _forecast = MutableStateFlow(if (_settings.value.enabled) readCache() else null)
    /** Null while weather is off or nothing was fetched yet. */
    val forecast: StateFlow<Forecast?> = _forecast

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private fun readSettings(): WeatherPrefs {
        val name = prefs.getString("placeName", null)
        val place = if (name == null) Place.Warsaw else Place(
            name, prefs.getFloat("placeLat", 0f).toDouble(), prefs.getFloat("placeLon", 0f).toDouble(),
            prefs.getString("placeRegion", "") ?: "",
        )
        return WeatherPrefs(prefs.getBoolean("enabled", true), place)
    }

    private fun placeKey(p: Place) = "%.3f,%.3f".format(java.util.Locale.ROOT, p.latitude, p.longitude)

    private fun readCache(): Forecast? {
        val text = prefs.getString("forecastJson", null) ?: return null
        if (prefs.getString("forecastPlace", null) != placeKey(_settings.value.place)) return null
        val at = Instant.ofEpochSecond(prefs.getLong("forecastAt", 0))
        return runCatching { Forecast.parse(text, at) }.getOrNull()
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("enabled", enabled).apply()
        _settings.value = _settings.value.copy(enabled = enabled)
        _forecast.value = if (enabled) readCache() else null
    }

    fun setPlace(place: Place) {
        prefs.edit().putString("placeName", place.name).putFloat("placeLat", place.latitude.toFloat())
            .putFloat("placeLon", place.longitude.toFloat()).putString("placeRegion", place.region)
            .remove("forecastJson").apply()
        _settings.value = _settings.value.copy(place = place)
        _forecast.value = null
    }

    /** Fetches a new forecast unless the kept one is younger than half an hour. Never throws. */
    suspend fun refresh(force: Boolean = false) = lock.withLock {
        val s = _settings.value
        if (!s.enabled) return@withLock
        val current = _forecast.value
        if (!force && current != null && !current.isStale()) return@withLock
        runCatching { api.forecast(s.place) }
            .onSuccess { (f, text) ->
                if (_settings.value.place != s.place) return@onSuccess
                prefs.edit().putString("forecastJson", text).putLong("forecastAt", f.fetchedAt.epochSecond)
                    .putString("forecastPlace", placeKey(s.place)).apply()
                _forecast.value = f
                _error.value = null
            }
            .onFailure { _error.value = it.message ?: "Couldn't load the weather" }
    }

    suspend fun searchPlaces(query: String): List<Place> = api.searchPlaces(query)
}
