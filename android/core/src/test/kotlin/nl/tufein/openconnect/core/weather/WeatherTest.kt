// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.weather

import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.51.0: the weather for the watch comes from Open-Meteo for the place the watch names. These tests read a real-shaped
 * answer, check what leaves the phone (a rounded place, nothing else), and check the short memory that stops a watch that
 * asks three ways at once from costing three lookups.
 */
class WeatherTest {
    private val amsterdam = WeatherFixtures.AMSTERDAM

    @Test
    fun `an answer is read into now, hours from this hour on and days`() {
        val w = WeatherFixtures.weather()

        assertEquals(amsterdam, w.zone)
        assertEquals(WeatherFixtures.NOW_SEC, w.now.atSec)
        assertEquals(8.1, w.now.tempC)
        assertEquals(5.2, w.now.feelsC)
        assertEquals(81, w.now.humidity)
        assertEquals(240, w.now.windDeg)
        assertEquals(4.5, w.now.windMs)
        assertEquals(1011.2, w.now.pressureHpa)
        assertEquals(Sky.OVERCAST, w.now.sky)
        assertEquals(100, w.now.cloudCover)
        // what the current block does not hold comes from the hour it falls in (16:00)
        assertEquals(4.9, w.now.dewC)
        assertEquals(20, w.now.precipitationProbability)

        // the 15:00 hour is already over
        assertEquals(3, w.hours.size)
        assertEquals(LocalDateTime.parse("2026-11-29T16:00").atZone(amsterdam).toEpochSecond(), w.hours[0].atSec)
        assertEquals(listOf(8.1, 7.6, 7.0), w.hours.map { it.tempC })
        assertEquals(listOf(Sky.OVERCAST, Sky.LIGHT_RAIN, Sky.RAIN), w.hours.map { it.sky })
        assertNull(w.hours[2].uvIndex, "a null in the answer is no value, not zero")
        assertEquals(0.0, w.hours[0].uvIndex)

        assertEquals(2, w.days.size)
        assertEquals(DayOfWeek.SUNDAY.value, w.days[0].dayOfWeek)
        assertEquals(DayOfWeek.MONDAY.value, w.days[1].dayOfWeek)
        assertEquals(9.0, w.days[0].highC)
        assertEquals(3.0, w.days[1].lowC)
        assertEquals(LocalDateTime.parse("2026-11-29T00:00").atZone(amsterdam).toEpochSecond(), w.days[0].dateSec)
        assertEquals(LocalDateTime.parse("2026-11-29T07:50").atZone(amsterdam).toEpochSecond(), w.days[0].sunriseSec)
        assertEquals(Sky.LIGHT_RAIN, w.days[1].sky)
    }

    @Test
    fun `an answer without a temperature or not JSON is refused`() {
        val open = OpenMeteo { error("no network") }
        assertFailsWith<WeatherException> { open.parse("not json", 0) }
        assertFailsWith<WeatherException> { open.parse("""{"hourly":{}}""", 0) }
        assertFailsWith<WeatherException> { open.parse("""{"current":{"time":"2026-11-29T16:30"}}""", 0) }
    }

    @Test
    fun `the request carries a rounded place and nothing else about the person`() {
        val url = OpenMeteo { error("no network") }.url(52.373456, 4.891234)
        assertTrue(url.startsWith("https://api.open-meteo.com/v1/forecast?"))
        assertTrue("latitude=52.37&longitude=4.89&" in url, url)
        // the places are the only values that vary; no id, no key, no name
        val query = url.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
        assertEquals(
            setOf("latitude", "longitude", "current", "hourly", "daily", "wind_speed_unit", "timezone", "forecast_days", "forecast_hours"),
            query.keys,
        )
        assertEquals("ms", query["wind_speed_unit"])
    }

    @Test
    fun `one lookup serves every question of ten minutes and a nearby place`() {
        var calls = 0
        var clock = 1_000_000L
        val urls = ArrayList<String>()
        val service = WeatherService(OpenMeteo { urls += it; calls++; WeatherFixtures.JSON.toByteArray() }, nowSec = { clock })

        val first = service.get(52.3731, 4.8912)
        assertIs<WeatherResult.Got>(first)
        assertFalse(first.fromCache)
        val again = service.get(52.3749, 4.8899) // the same two decimals: 52.37, 4.89
        assertIs<WeatherResult.Got>(again)
        assertTrue(again.fromCache)
        assertEquals(1, calls)
        assertTrue("latitude=52.37&longitude=4.89" in urls.single())

        clock += WeatherService.CACHE_SEC + 1
        assertFalse((service.get(52.37, 4.89) as WeatherResult.Got).fromCache)
        assertEquals(2, calls)

        service.get(51.5, 5.4) // another place is another lookup
        assertEquals(3, calls)
    }

    @Test
    fun `when the service cannot be reached an answer of the last hours is used, then nothing`() {
        var online = true
        var clock = 1_000_000L
        val service = WeatherService(
            OpenMeteo { if (online) WeatherFixtures.JSON.toByteArray() else throw IOException("offline") },
            nowSec = { clock },
        )
        assertIs<WeatherResult.Got>(service.get(52.37, 4.89))

        online = false
        clock += WeatherService.CACHE_SEC + 60
        val stale = service.get(52.37, 4.89)
        assertIs<WeatherResult.Got>(stale)
        assertTrue(stale.fromCache, "an old answer beats an empty widget")

        clock += WeatherService.STALE_SEC
        val none = service.get(52.37, 4.89)
        assertIs<WeatherResult.Failed>(none)
        assertEquals(WeatherFailure.NO_NETWORK, none.why)
    }

    @Test
    fun `a service that answers nonsense is a bad answer, and no place is no lookup`() {
        var calls = 0
        val service = WeatherService(OpenMeteo { calls++; "<html>sorry</html>".toByteArray() })
        assertEquals(WeatherFailure.BAD_ANSWER, (service.get(52.37, 4.89) as WeatherResult.Failed).why)

        assertEquals(WeatherFailure.NO_PLACE, (service.get(0.0, 0.0) as WeatherResult.Failed).why)
        assertEquals(WeatherFailure.NO_PLACE, (service.get(95.0, 4.0) as WeatherResult.Failed).why)
        assertEquals(1, calls, "an impossible place never reaches the network")
    }

    @Test
    fun `places are written as semicircles and back, and the no-position value is no place`() {
        val semi = WeatherService.semicirclesFromDegrees(52.37)
        assertEquals(52.37, WeatherService.degreesFromSemicircles(semi)!!, 1e-6)
        assertEquals(-4.9, WeatherService.degreesFromSemicircles(WeatherService.semicirclesFromDegrees(-4.9))!!, 1e-6)
        assertNull(WeatherService.degreesFromSemicircles(Int.MAX_VALUE))
        assertEquals(90.0, WeatherService.degreesFromSemicircles(0x40000000)!!, 1e-9)
    }

    @Test
    fun `every code the service uses has a sky and every sky has a word in four languages`() {
        val known = (0..99).mapNotNull { Sky.fromWmo(it) }.toSet()
        // WMO has no "mostly cloudy" (3 is overcast); Garmin's table has it, so it stays for the day a code maps to it
        assertEquals(Sky.entries.toSet() - Sky.MOSTLY_CLOUDY, known, "every other sky is reachable from some code")
        assertNull(Sky.fromWmo(42), "a code that is not in the table is no sky")
        assertEquals(Sky.THUNDERSTORM, Sky.fromWmo(99))
        assertEquals(Sky.CLEAR, Sky.fromWmo(0))

        for (words in listOf(WeatherWords.ENGLISH, WeatherWords.DUTCH, WeatherWords.GERMAN, WeatherWords.FRENCH)) {
            val all = Sky.entries.map { words.of(it) }
            assertTrue(all.none { it.isBlank() })
            assertEquals(all.size, all.toSet().size, "no two skies share a word")
        }
        assertEquals("Bewolkt", WeatherWords.forLanguage("nl").of(Sky.OVERCAST))
        assertEquals("Overcast", WeatherWords.forLanguage("sv").of(Sky.OVERCAST), "another language gets English")
    }

    @Test
    fun `the summary names the temperature and the sky and nothing about the place`() {
        val w = WeatherFixtures.weather()
        assertEquals("8 °C, overcast", w.summary())
        assertEquals("8 °C, bewolkt", w.summary(WeatherWords.DUTCH))
        assertEquals("-3 °C", w.copy(now = w.now.copy(tempC = -2.6, sky = null)).summary())
    }
}
