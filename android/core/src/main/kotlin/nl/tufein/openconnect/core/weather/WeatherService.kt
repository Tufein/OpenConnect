// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.weather

import java.io.IOException
import java.util.Locale

/** Why no weather came out of [WeatherService.get]; the log shows the name, never the place. */
enum class WeatherFailure { NO_PLACE, NO_NETWORK, BAD_ANSWER }

/** The weather for a place, or why there is none. */
sealed interface WeatherResult {
    class Got(val weather: Weather, val fromCache: Boolean) : WeatherResult
    class Failed(val why: WeatherFailure) : WeatherResult
}

/**
 * v1.51.0: asks [OpenMeteo] for the place a watch names, at most once per [cacheSec] per place. A watch asks again every
 * few minutes (and some ask several ways at once: a FIT record and three web addresses); one answer serves them all. The
 * place is rounded to two decimals first, so a watch that walks a hundred metres does not cost a new request. Only the
 * newest few places are remembered, in memory, and none outlives the app.
 */
class WeatherService(
    private val source: OpenMeteo,
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000 },
    private val cacheSec: Long = CACHE_SEC,
) {
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, Weather>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Weather>): Boolean = size > MAX_PLACES
    }

    /** The weather at [latitude], [longitude] in degrees. Blocks while it asks the network: never call it from a Bluetooth callback. */
    fun get(latitude: Double, longitude: Double): WeatherResult {
        if (!valid(latitude, longitude)) return WeatherResult.Failed(WeatherFailure.NO_PLACE)
        val key = key(latitude, longitude)
        val now = nowSec()
        synchronized(lock) { cache[key] }?.takeIf { now - it.fetchedSec < cacheSec }?.let { return WeatherResult.Got(it, fromCache = true) }
        val fresh = try {
            source.fetch(round(latitude), round(longitude), now)
        } catch (e: WeatherException) {
            return stale(key, WeatherFailure.BAD_ANSWER)
        } catch (e: IOException) {
            return stale(key, WeatherFailure.NO_NETWORK)
        } catch (e: RuntimeException) {
            return stale(key, WeatherFailure.BAD_ANSWER)
        }
        synchronized(lock) { cache[key] = fresh }
        return WeatherResult.Got(fresh, fromCache = false)
    }

    /** When the service does not answer, an hour-old answer still beats an empty widget. */
    private fun stale(key: String, why: WeatherFailure): WeatherResult {
        val old = synchronized(lock) { cache[key] }
        val now = nowSec()
        return if (old != null && now - old.fetchedSec < STALE_SEC) WeatherResult.Got(old, fromCache = true) else WeatherResult.Failed(why)
    }

    private fun key(latitude: Double, longitude: Double) = String.format(Locale.ROOT, "%.2f,%.2f", latitude, longitude)

    companion object {
        /** How long an answer is used again: weather does not change in ten minutes, and a watch asks every few. */
        const val CACHE_SEC = 10 * 60L

        /** How long an answer is used when the service cannot be reached. */
        const val STALE_SEC = 3 * 3600L
        const val MAX_PLACES = 4

        fun valid(latitude: Double, longitude: Double): Boolean =
            latitude in -90.0..90.0 && longitude in -180.0..180.0 && !(latitude == 0.0 && longitude == 0.0)

        /** Two decimals: about a kilometre, more than a forecast can tell apart. */
        fun round(degrees: Double): Double = Math.round(degrees * 100.0) / 100.0

        /** Garmin writes places as semicircles: 2^31 of them make 180 degrees. Null for the "no position" value. */
        fun degreesFromSemicircles(semicircles: Int): Double? =
            if (semicircles == Int.MAX_VALUE) null else semicircles * (180.0 / 2147483648.0)

        fun semicirclesFromDegrees(degrees: Double): Int = Math.round(degrees * (2147483648.0 / 180.0)).coerceIn(Int.MIN_VALUE.toLong(), (Int.MAX_VALUE - 1).toLong()).toInt()
    }
}
