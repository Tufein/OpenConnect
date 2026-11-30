// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.weather

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.net.URLEncoder

/**
 * v1.56.0 (B14): a place the person chose for the watch's weather, for the moment the watch names none. [name] is what
 * the list shows, [detail] (region and country) tells places of one name apart, and the position is already rounded to
 * about a kilometre, the same rounding every weather lookup uses.
 */
data class WeatherPlace(val name: String, val detail: String, val latitude: Double, val longitude: Double) {
    /** The name and the line that tells it apart, for the watch card. */
    val label: String get() = if (detail.isEmpty()) name else "$name, $detail"
}

/**
 * v1.56.0 (B14): looks a place up by name in Open-Meteo's search (the same service as the weather itself, no account and
 * no key). Only the typed name and the app's language go out; at most [MAX_RESULTS] answers come back and what is kept
 * of each is a name, a region, a country and a position rounded to two decimals. It uses the one weather network seam,
 * [WeatherHttp], so a test answers from memory.
 */
class PlaceSearch(private val http: WeatherHttp) {
    /** The address that asks for [query] (trimmed, cut to [MAX_QUERY] characters and encoded) with the names in [language]. */
    fun url(query: String, language: String): String {
        val name = URLEncoder.encode(query.trim().take(MAX_QUERY), "UTF-8")
        val lang = if (language in LANGUAGES) language else "en"
        return "https://geocoding-api.open-meteo.com/v1/search?name=$name&count=$MAX_RESULTS&language=$lang&format=json"
    }

    /**
     * The places that fit [query], best first. A name shorter than [MIN_QUERY] letters is not asked at all. Throws
     * [IOException] when the network fails and [WeatherException] for an answer that is not what the service sends.
     */
    @Throws(IOException::class)
    fun search(query: String, language: String): List<WeatherPlace> {
        if (query.trim().length < MIN_QUERY) return emptyList()
        return parse(String(http.get(url(query, language)), Charsets.UTF_8))
    }

    /** Reads an answer of the search. An answer without `results` is no places; entries that are not a place are left out. */
    @Throws(WeatherException::class)
    fun parse(json: String): List<WeatherPlace> {
        val root = try {
            Json.parseToJsonElement(json).jsonObject
        } catch (e: Exception) {
            throw WeatherException("The place search answer is not JSON")
        }
        val results = root["results"] as? JsonArray ?: return emptyList()
        val places = LinkedHashSet<WeatherPlace>()
        for (element in results) {
            val entry = element as? JsonObject ?: continue
            val name = entry.text("name", MAX_NAME) ?: continue
            val latitude = entry.number("latitude") ?: continue
            val longitude = entry.number("longitude") ?: continue
            if (!WeatherService.valid(latitude, longitude)) continue
            val detail = listOfNotNull(entry.text("admin1", MAX_DETAIL), entry.text("country", MAX_DETAIL)).joinToString(", ").take(MAX_DETAIL)
            places += WeatherPlace(name, detail, WeatherService.round(latitude), WeatherService.round(longitude))
            if (places.size >= MAX_RESULTS) break
        }
        return places.toList()
    }

    /** A text that is really text, without control characters, cut to [max]; null when nothing is left. */
    private fun JsonObject.text(key: String, max: Int): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            ?.filterNot { it.isISOControl() }?.trim()?.take(max)?.takeIf { it.isNotEmpty() }

    /** A number that is really a number: a quoted "52.0" is not one. */
    private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

    companion object {
        const val HOST = "geocoding-api.open-meteo.com"

        /** The most answers asked for and kept: a list on a phone screen, not a gazetteer. */
        const val MAX_RESULTS = 5

        /** Fewer letters than this are not worth a request. */
        const val MIN_QUERY = 2

        /** The longest name that is sent; no place name is longer, and a paste of a page cannot become a long address. */
        const val MAX_QUERY = 80

        /** The longest name and the longest region-and-country line that are kept of an answer. */
        const val MAX_NAME = 60
        const val MAX_DETAIL = 100

        /** The languages the app is written in; the search answers in them, anything else is asked in English. */
        private val LANGUAGES = setOf("en", "nl", "de", "fr")
    }
}
