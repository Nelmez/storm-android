package app.storm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class WeatherTest {
    // Shape of a real Open-Meteo answer (timeformat=unixtime, Warsaw, UTC+1), trimmed to a few hours and two days.
    private val sample = """
        {"latitude":52.25,"longitude":21.0,"utc_offset_seconds":3600,"timezone":"Europe/Warsaw",
         "current":{"time":1797238800,"interval":900,"temperature_2m":-0.4,"weather_code":71,"is_day":1},
         "hourly":{"time":[1797235200,1797238800,1797242400],
                   "temperature_2m":[-1.2,-0.4,0.6],"weather_code":[3,71,61],"is_day":[1,1,1],
                   "precipitation_probability":[10,60,null]},
         "daily":{"time":[1797202800,1797289200],"weather_code":[71,0],
                  "temperature_2m_max":[1.4,3.0],"temperature_2m_min":[-3.1,-5.5],
                  "precipitation_probability_max":[80,0]}}
    """.trimIndent()

    @Test fun parsesCurrentHoursAndDays() {
        val f = Forecast.parse(sample, Instant.ofEpochSecond(1797239000))
        assertEquals(-0.4, f.current!!.tempC, 0.001)
        assertEquals(WeatherKind.Snow, f.current!!.kind)
        assertEquals(3, f.hours.size)
        assertNull(f.hours[2].rainChance)
        // 1797202800 + 3600 is midnight on the local date.
        assertEquals(LocalDate.of(2026, 12, 14), f.days[0].date)
        assertEquals(LocalDate.of(2026, 12, 15), f.days[1].date)
        assertEquals(WeatherKind.Clear, f.days[1].kind)
    }

    @Test fun hourAtPicksTheCoveringSlot() {
        val f = Forecast.parse(sample, Instant.ofEpochSecond(1797239000))
        assertEquals(-0.4, f.hourAt(Instant.ofEpochSecond(1797238800 + 1800))!!.tempC, 0.001)
        assertEquals(0.6, f.hourAt(Instant.ofEpochSecond(1797242400))!!.tempC, 0.001)
        assertNull(f.hourAt(Instant.ofEpochSecond(1797235200 - 1)))
        assertNull(f.hourAt(Instant.ofEpochSecond(1797242400 + 3600)))
    }

    @Test fun staleAfterHalfAnHour() {
        val f = Forecast.parse(sample, Instant.ofEpochSecond(1000))
        assertTrue(f.isStale(Instant.ofEpochSecond(1000 + 31 * 60)))
        assertTrue(!f.isStale(Instant.ofEpochSecond(1000 + 29 * 60)))
    }

    @Test fun celsiusRounds() {
        assertEquals("0°", celsius(-0.4))
        assertEquals("-3°", celsius(-2.6))
        assertEquals("12°", celsius(11.5))
    }

    @Test fun wmoCodes() {
        assertEquals(WeatherKind.PartlyCloudy, WeatherKind.of(2))
        assertEquals(WeatherKind.Fog, WeatherKind.of(48))
        assertEquals(WeatherKind.Rain, WeatherKind.of(81))
        assertEquals(WeatherKind.Snow, WeatherKind.of(86))
        assertEquals(WeatherKind.Thunder, WeatherKind.of(95))
    }

    @Test fun parsesPlaces() {
        val places = OpenMeteo().parsePlaces(
            """{"results":[{"name":"Kraków","latitude":50.06,"longitude":19.94,"country":"Poland","admin1":"Lesser Poland"}]}"""
        )
        assertEquals("Kraków, Lesser Poland, Poland", places.single().label)
        assertTrue(OpenMeteo().parsePlaces("{}").isEmpty())
    }

    @Test fun forecastUrlAsksForCelsiusFriendlyFields() {
        val url = OpenMeteo().forecastUrl(Place.Warsaw)
        assertTrue(url.contains("latitude=52.2298"))
        assertTrue(url.contains("timeformat=unixtime"))
        assertTrue(!url.contains("fahrenheit"))
    }
}
