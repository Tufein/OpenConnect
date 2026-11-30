// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.abs

/**
 * v1.69.0: the numbers a watch writes in the session of an activity that Cercis did not show yet, like Garmin
 * Connect's stats: the elapsed time with the pauses, the time in motion, the top speed, the descent and the temperature
 * at the wrist. Every value is optional.
 */
data class ActivityStats(
    val elapsedS: Double? = null,
    val movingS: Double? = null,
    val maxSpeedMps: Double? = null,
    val descentM: Int? = null,
    val avgTempC: Int? = null,
    val minTempC: Int? = null,
    val maxTempC: Int? = null,
) {
    val isEmpty: Boolean
        get() = elapsedS == null && movingS == null && maxSpeedMps == null && descentM == null &&
            avgTempC == null && minTempC == null && maxTempC == null

    companion object {
        const val MAX_TIME_S = 7 * 86_400.0
        const val MAX_SPEED_MPS = 60.0
        const val MAX_DESCENT_M = 20_000
        const val MIN_TEMP_C = -60
        const val MAX_TEMP_C = 70

        fun time(value: Double?): Double? = value?.takeIf { it.isFinite() && it in 0.0..MAX_TIME_S }

        fun speed(value: Double?): Double? = value?.takeIf { it.isFinite() && it > 0 && it <= MAX_SPEED_MPS }

        fun descent(value: Int?): Int? = value?.takeIf { it in 0..MAX_DESCENT_M }

        fun temperature(value: Int?): Int? = value?.takeIf { it in MIN_TEMP_C..MAX_TEMP_C }

        /**
         * The session fields of a FIT activity: [elapsedMs] 7 and [timerMs] 8, [movingMs] 59, [maxSpeed] 125 or 15 (both in
         * mm/s), [descent] 23, [avgTemp] 57, [maxTemp] 58 and [minTemp] 150. An elapsed time within a second of the timer
         * time says nothing new (there was no pause) and is left out. Null when nothing is left.
         */
        fun fromFit(elapsedMs: Long?, timerMs: Long?, movingMs: Long?, maxSpeed: Long?, descent: Long?, avgTemp: Long?, minTemp: Long?, maxTemp: Long?): ActivityStats? {
            val elapsed = time(elapsedMs?.let { it / 1000.0 })
            val timer = timerMs?.let { it / 1000.0 }
            val stats = ActivityStats(
                elapsedS = elapsed?.takeIf { timer == null || abs(it - timer) >= 1.0 },
                movingS = time(movingMs?.let { it / 1000.0 }),
                maxSpeedMps = speed(maxSpeed?.let { it / 1000.0 }),
                descentM = descent?.takeIf { it in 0..MAX_DESCENT_M }?.toInt(),
                avgTempC = avgTemp?.takeIf { it in MIN_TEMP_C..MAX_TEMP_C }?.toInt(),
                minTempC = minTemp?.takeIf { it in MIN_TEMP_C..MAX_TEMP_C }?.toInt(),
                maxTempC = maxTemp?.takeIf { it in MIN_TEMP_C..MAX_TEMP_C }?.toInt(),
            )
            return stats.takeUnless { it.isEmpty }
        }

        /** The open format: one object, without the keys that have no value. */
        fun toJson(stats: ActivityStats): JsonObject = buildJsonObject {
            time(stats.elapsedS)?.let { put("elapsedS", it) }
            time(stats.movingS)?.let { put("movingS", it) }
            speed(stats.maxSpeedMps)?.let { put("maxSpeedMps", it) }
            descent(stats.descentM)?.let { put("descentM", it) }
            temperature(stats.avgTempC)?.let { put("avgTempC", it) }
            temperature(stats.minTempC)?.let { put("minTempC", it) }
            temperature(stats.maxTempC)?.let { put("maxTempC", it) }
        }

        /** Reads what [toJson] wrote, checking every value; null when nothing is left. */
        fun fromJson(o: JsonObject): ActivityStats? {
            fun number(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
            fun whole(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
            return ActivityStats(
                elapsedS = time(number("elapsedS")),
                movingS = time(number("movingS")),
                maxSpeedMps = speed(number("maxSpeedMps")),
                descentM = descent(whole("descentM")),
                avgTempC = temperature(whole("avgTempC")),
                minTempC = temperature(whole("minTempC")),
                maxTempC = temperature(whole("maxTempC")),
            ).takeUnless { it.isEmpty }
        }

        /** For a database column: null when there is nothing. */
        fun encode(stats: ActivityStats?): String? = stats?.takeUnless { it.isEmpty }?.let { toJson(it).toString() }

        /** What [encode] wrote; a damaged value reads as no stats rather than failing the activity. */
        fun decode(text: String?): ActivityStats? =
            if (text.isNullOrBlank()) null else runCatching { fromJson(Json.parseToJsonElement(text).jsonObject) }.getOrNull()
    }
}
