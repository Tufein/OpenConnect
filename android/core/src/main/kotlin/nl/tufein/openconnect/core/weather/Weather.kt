// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.weather

import java.time.ZoneId

/**
 * v1.51.0: how the sky looks, in the three vocabularies this app has to speak. The weather service says it with a WMO
 * code, a Garmin watch's FIT weather record wants a `weather_status` number, and the HTTP answers a newer Garmin watch
 * asks for want an icon number (the order of the Venu 3's icons, as Gadgetbridge found out). [owm] is the OpenWeather
 * code that Gadgetbridge's two tables start from; it is only here to show where each row comes from.
 *
 * The FIT numbers are the `WeatherStatus` values of the FIT profile: 0 clear, 1 partly cloudy, 2 mostly cloudy, 3 rain,
 * 4 snow, 6 thunderstorms, 8 fog, 13 scattered showers, 15 unknown precipitation, 16 light rain, 17 heavy rain,
 * 18 light snow, 19 heavy snow, 22 cloudy.
 */
enum class Sky(val owm: Int, val icon: Int, val fit: Int, val key: String) {
    CLEAR(800, 5, 0, "clear"),
    MAINLY_CLEAR(801, 8, 1, "mainly_clear"),
    PARTLY_CLOUDY(802, 8, 1, "partly_cloudy"),
    MOSTLY_CLOUDY(803, 15, 2, "mostly_cloudy"),
    OVERCAST(804, 15, 22, "overcast"),
    FOG(741, 47, 8, "fog"),
    DRIZZLE(301, 17, 16, "drizzle"),
    HEAVY_DRIZZLE(302, 17, 17, "heavy_drizzle"),
    FREEZING_RAIN(511, 40, 15, "freezing_rain"),
    LIGHT_RAIN(500, 17, 16, "light_rain"),
    RAIN(501, 17, 3, "rain"),
    HEAVY_RAIN(502, 17, 17, "heavy_rain"),
    LIGHT_SNOW(600, 38, 18, "light_snow"),
    SNOW(601, 38, 4, "snow"),
    HEAVY_SNOW(602, 38, 19, "heavy_snow"),
    SHOWERS(521, 17, 13, "showers"),
    HEAVY_SHOWERS(522, 17, 17, "heavy_showers"),
    SNOW_SHOWERS(621, 38, 4, "snow_showers"),
    HEAVY_SNOW_SHOWERS(622, 38, 19, "heavy_snow_showers"),
    THUNDERSTORM(211, 27, 6, "thunderstorm"),
    ;

    companion object {
        /** The sky for a WMO weather code (the ones Open-Meteo uses), or null for a number that is not in the table. */
        fun fromWmo(code: Int): Sky? = when (code) {
            0 -> CLEAR
            1 -> MAINLY_CLEAR
            2 -> PARTLY_CLOUDY
            3 -> OVERCAST
            45, 48 -> FOG
            51, 53 -> DRIZZLE
            55 -> HEAVY_DRIZZLE
            56, 57, 66, 67 -> FREEZING_RAIN
            61 -> LIGHT_RAIN
            63 -> RAIN
            65 -> HEAVY_RAIN
            71 -> LIGHT_SNOW
            73, 77 -> SNOW
            75 -> HEAVY_SNOW
            80, 81 -> SHOWERS
            82 -> HEAVY_SHOWERS
            85 -> SNOW_SHOWERS
            86 -> HEAVY_SNOW_SHOWERS
            95, 96, 99 -> THUNDERSTORM
            else -> null
        }
    }
}

/** The weather now, at the place asked for. Every number but the sky and the temperature may be unknown. */
data class WeatherNow(
    /** Seconds since 1970 of the reading. */
    val atSec: Long,
    val tempC: Double,
    val feelsC: Double? = null,
    val humidity: Int? = null,
    val dewC: Double? = null,
    val windMs: Double? = null,
    /** Where the wind comes from, in degrees. */
    val windDeg: Int? = null,
    val pressureHpa: Double? = null,
    val sky: Sky? = null,
    val precipitationProbability: Int? = null,
    val cloudCover: Int? = null,
)

/** One hour of the forecast. */
data class WeatherHour(
    val atSec: Long,
    val tempC: Double,
    val feelsC: Double? = null,
    val humidity: Int? = null,
    val dewC: Double? = null,
    val precipitationProbability: Int? = null,
    val windMs: Double? = null,
    val windDeg: Int? = null,
    val uvIndex: Double? = null,
    val pressureHpa: Double? = null,
    val sky: Sky? = null,
)

/** One day of the forecast. [dateSec] is the first second of that day in the place's own time zone. */
data class WeatherDay(
    val dateSec: Long,
    /** 1 Monday .. 7 Sunday, as `java.time.DayOfWeek.getValue`. */
    val dayOfWeek: Int,
    val highC: Double,
    val lowC: Double,
    val precipitationProbability: Int? = null,
    val windMs: Double? = null,
    val windDeg: Int? = null,
    val uvIndexMax: Double? = null,
    val sunriseSec: Long? = null,
    val sunsetSec: Long? = null,
    val sky: Sky? = null,
)

/**
 * What the weather service answered for one place: now, the next hours and the next days. [latitude] and [longitude] are
 * the place the answer is for, in degrees, rounded the way the request was.
 */
data class Weather(
    val latitude: Double,
    val longitude: Double,
    val zone: ZoneId,
    /** When this was fetched, seconds since 1970. */
    val fetchedSec: Long,
    val now: WeatherNow,
    val hours: List<WeatherHour>,
    val days: List<WeatherDay>,
)

/** A short line for the screen and the log: `8 °C, overcast`. No place, nothing that says where the person is. */
fun Weather.summary(words: WeatherWords = WeatherWords.ENGLISH): String {
    val temperature = Math.round(now.tempC).toInt()
    val sky = now.sky?.let { words.of(it) }
    return if (sky == null) "$temperature °C" else "$temperature °C, ${sky.lowercase()}"
}

/** The names of the skies, for the description a watch shows next to the icon. */
class WeatherWords private constructor(private val names: Map<Sky, String>) {
    fun of(sky: Sky): String = names.getValue(sky)

    companion object {
        /** The words for a language code (`nl`, `de`, `fr`); anything else gets English. */
        fun forLanguage(language: String): WeatherWords = when (language.lowercase()) {
            "nl" -> DUTCH
            "de" -> GERMAN
            "fr" -> FRENCH
            else -> ENGLISH
        }

        private fun table(vararg words: String): WeatherWords {
            require(words.size == Sky.entries.size) { "one word per sky, in the order of Sky" }
            return WeatherWords(Sky.entries.zip(words).toMap())
        }

        val ENGLISH = table(
            "Clear", "Mainly clear", "Partly cloudy", "Mostly cloudy", "Overcast", "Fog", "Drizzle", "Heavy drizzle",
            "Freezing rain", "Light rain", "Rain", "Heavy rain", "Light snow", "Snow", "Heavy snow", "Showers",
            "Heavy showers", "Snow showers", "Heavy snow showers", "Thunderstorm",
        )
        val DUTCH = table(
            "Helder", "Overwegend helder", "Half bewolkt", "Overwegend bewolkt", "Bewolkt", "Mist", "Motregen",
            "Zware motregen", "IJzel", "Lichte regen", "Regen", "Zware regen", "Lichte sneeuw", "Sneeuw",
            "Zware sneeuw", "Buien", "Zware buien", "Sneeuwbuien", "Zware sneeuwbuien", "Onweer",
        )
        val GERMAN = table(
            "Klar", "Überwiegend klar", "Teilweise bewölkt", "Überwiegend bewölkt", "Bedeckt", "Nebel", "Nieselregen",
            "Starker Nieselregen", "Gefrierender Regen", "Leichter Regen", "Regen", "Starker Regen", "Leichter Schneefall",
            "Schnee", "Starker Schneefall", "Schauer", "Starke Schauer", "Schneeschauer", "Starke Schneeschauer", "Gewitter",
        )
        val FRENCH = table(
            "Dégagé", "Plutôt dégagé", "Partiellement nuageux", "Plutôt nuageux", "Couvert", "Brouillard", "Bruine",
            "Forte bruine", "Pluie verglaçante", "Pluie faible", "Pluie", "Forte pluie", "Neige faible", "Neige",
            "Forte neige", "Averses", "Fortes averses", "Averses de neige", "Fortes averses de neige", "Orage",
        )
    }
}
