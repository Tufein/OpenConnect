// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.weather

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** The one network seam of the weather: tests answer from memory, the app uses HttpURLConnection. */
fun interface WeatherHttp {
    @Throws(IOException::class)
    fun get(url: String): ByteArray
}

/**
 * Plain HTTPS GET with a size cap and short timeouts: a slow or hostile server cannot hold a watch's question for long.
 * [openConnection] is a seam for tests: production uses the real [URL.openConnection].
 */
class UrlConnectionWeatherHttp(
    private val maxBytes: Int = 512 * 1024,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : WeatherHttp {
    override fun get(url: String): ByteArray {
        require(url.startsWith("https://")) { "Only HTTPS weather URLs are allowed" }
        val connection = openConnection(URL(url))
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 8_000
            connection.readTimeout = 12_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "Cercis")
            connection.setRequestProperty("Accept", "application/json")
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("The weather service returned HTTP $status")
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            connection.inputStream.use { stream ->
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > maxBytes) throw IOException("The weather answer is larger than ${maxBytes / 1024} KB")
                }
            }
            return out.toByteArray()
        } finally {
            connection.disconnect()
        }
    }
}

/** The weather service answered, but not with something this app can use. */
class WeatherException(message: String) : IOException(message)

/**
 * v1.51.0: the weather for a place from Open-Meteo (open-meteo.com), which needs no account and no key and takes
 * only a latitude and a longitude. The place is rounded to two decimals (about a kilometre) before it leaves the phone;
 * nothing else goes along, and the answer is never kept beyond the short cache in [WeatherService].
 */
class OpenMeteo(private val http: WeatherHttp) {
    /** The address that asks for [latitude], [longitude] (degrees; rounded here) in the units this app works in. */
    fun url(latitude: Double, longitude: Double): String {
        fun two(v: Double) = String.format(Locale.ROOT, "%.2f", v)
        return "https://api.open-meteo.com/v1/forecast?latitude=${two(latitude)}&longitude=${two(longitude)}" +
            "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,surface_pressure," +
            "cloud_cover,wind_speed_10m,wind_direction_10m" +
            "&hourly=temperature_2m,apparent_temperature,relative_humidity_2m,dew_point_2m,precipitation_probability," +
            "weather_code,surface_pressure,wind_speed_10m,wind_direction_10m,uv_index" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,uv_index_max," +
            "wind_speed_10m_max,wind_direction_10m_dominant,sunrise,sunset" +
            "&wind_speed_unit=ms&timezone=auto&forecast_days=$DAYS&forecast_hours=$HOURS"
    }

    /** Asks for the weather at [latitude], [longitude] (degrees) and reads the answer; [nowSec] says when it is. */
    @Throws(IOException::class)
    fun fetch(latitude: Double, longitude: Double, nowSec: Long): Weather {
        val body = http.get(url(latitude, longitude))
        return parse(String(body, Charsets.UTF_8), nowSec)
    }

    /** Reads an Open-Meteo answer; throws [WeatherException] for one that has no current temperature. */
    @Throws(WeatherException::class)
    fun parse(json: String, nowSec: Long): Weather {
        val root = try {
            Json.parseToJsonElement(json).jsonObject
        } catch (e: Exception) {
            throw WeatherException("The weather answer is not JSON")
        }
        val zone = zoneOf(root)
        fun local(text: String?): Long? = text?.let { runCatching { LocalDateTime.parse(it).atZone(zone).toEpochSecond() }.getOrNull() }

        val current = root["current"] as? JsonObject ?: throw WeatherException("The weather answer has no current weather")
        val currentSec = local(current.text("time")) ?: nowSec
        val temp = current.number("temperature_2m") ?: throw WeatherException("The weather answer has no temperature")

        val hourly = root["hourly"] as? JsonObject
        val hourTimes = hourly?.texts("time").orEmpty().map(::local)
        val hourStart = currentSec - Math.floorMod(currentSec, 3600L)
        fun column(name: String): List<Double?> = hourly?.numbers(name).orEmpty()
        val temps = column("temperature_2m")
        val feels = column("apparent_temperature")
        val humidity = column("relative_humidity_2m")
        val dew = column("dew_point_2m")
        val rainChance = column("precipitation_probability")
        val codes = column("weather_code")
        val pressure = column("surface_pressure")
        val wind = column("wind_speed_10m")
        val windDir = column("wind_direction_10m")
        val uv = column("uv_index")
        val hours = ArrayList<WeatherHour>()
        for (i in hourTimes.indices) {
            val at = hourTimes[i] ?: continue
            val t = temps.getOrNull(i) ?: continue
            if (at < hourStart) continue
            hours += WeatherHour(
                atSec = at,
                tempC = t,
                feelsC = feels.getOrNull(i),
                humidity = humidity.getOrNull(i)?.toInt(),
                dewC = dew.getOrNull(i),
                precipitationProbability = rainChance.getOrNull(i)?.toInt(),
                windMs = wind.getOrNull(i),
                windDeg = windDir.getOrNull(i)?.toInt(),
                uvIndex = uv.getOrNull(i),
                pressureHpa = pressure.getOrNull(i),
                sky = codes.getOrNull(i)?.toInt()?.let(Sky::fromWmo),
            )
            if (hours.size >= HOURS) break
        }
        // what the current block does not say, the hour it falls in does
        val thisHour = hours.firstOrNull { it.atSec == hourStart }

        val daily = root["daily"] as? JsonObject
        val dayDates = daily?.texts("time").orEmpty()
        fun dayColumn(name: String): List<Double?> = daily?.numbers(name).orEmpty()
        val dayCodes = dayColumn("weather_code")
        val highs = dayColumn("temperature_2m_max")
        val lows = dayColumn("temperature_2m_min")
        val dayRain = dayColumn("precipitation_probability_max")
        val dayUv = dayColumn("uv_index_max")
        val dayWind = dayColumn("wind_speed_10m_max")
        val dayWindDir = dayColumn("wind_direction_10m_dominant")
        val rises = daily?.texts("sunrise").orEmpty()
        val sets = daily?.texts("sunset").orEmpty()
        val days = ArrayList<WeatherDay>()
        for (i in dayDates.indices) {
            val date = runCatching { LocalDate.parse(dayDates[i]) }.getOrNull() ?: continue
            val high = highs.getOrNull(i) ?: continue
            val low = lows.getOrNull(i) ?: continue
            days += WeatherDay(
                dateSec = date.atStartOfDay(zone).toEpochSecond(),
                dayOfWeek = date.dayOfWeek.value,
                highC = high,
                lowC = low,
                precipitationProbability = dayRain.getOrNull(i)?.toInt(),
                windMs = dayWind.getOrNull(i),
                windDeg = dayWindDir.getOrNull(i)?.toInt(),
                uvIndexMax = dayUv.getOrNull(i),
                sunriseSec = local(rises.getOrNull(i)),
                sunsetSec = local(sets.getOrNull(i)),
                sky = dayCodes.getOrNull(i)?.toInt()?.let(Sky::fromWmo),
            )
            if (days.size >= DAYS) break
        }

        return Weather(
            latitude = root.number("latitude") ?: 0.0,
            longitude = root.number("longitude") ?: 0.0,
            zone = zone,
            fetchedSec = nowSec,
            now = WeatherNow(
                atSec = currentSec,
                tempC = temp,
                feelsC = current.number("apparent_temperature"),
                humidity = current.number("relative_humidity_2m")?.toInt(),
                dewC = thisHour?.dewC,
                windMs = current.number("wind_speed_10m"),
                windDeg = current.number("wind_direction_10m")?.toInt(),
                pressureHpa = current.number("surface_pressure"),
                sky = current.number("weather_code")?.toInt()?.let(Sky::fromWmo),
                precipitationProbability = thisHour?.precipitationProbability,
                cloudCover = current.number("cloud_cover")?.toInt(),
            ),
            hours = hours,
            days = days,
        )
    }

    private fun zoneOf(root: JsonObject): ZoneId {
        val name = root.text("timezone")
        if (name != null) runCatching { return ZoneId.of(name) }.onFailure { }
        val offset = root["utc_offset_seconds"]?.let { (it as? JsonPrimitive)?.intOrNull } ?: 0
        return ZoneOffset.ofTotalSeconds(offset)
    }

    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.number(name: String): Double? = (this[name] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.array(name: String): JsonArray? = this[name] as? JsonArray
    private fun JsonObject.texts(name: String): List<String> = array(name)?.map { (it as? JsonPrimitive)?.contentOrNull.orEmpty() }.orEmpty()
    private fun JsonObject.numbers(name: String): List<Double?> = array(name)?.map { element: JsonElement -> (element as? JsonPrimitive)?.doubleOrNull }.orEmpty()

    companion object {
        const val HOST = "api.open-meteo.com"

        /** How many hours and days one answer holds; the watch asks for 12 hours and 5 days at most. */
        const val HOURS = 24
        const val DAYS = 7
    }
}
