// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant

/** What a lap was, as the watch or the step of a workout said (FIT `intensity`), with the FIT number and name. */
enum class LapIntensity(val fit: Int, val key: String) {
    ACTIVE(0, "active"),
    REST(1, "rest"),
    WARMUP(2, "warmup"),
    COOLDOWN(3, "cooldown"),
    RECOVERY(4, "recovery"),
    INTERVAL(5, "interval"),
    OTHER(6, "other"),
    ;

    companion object {
        private val byFit = entries.associateBy { it.fit }
        private val byKey = entries.associateBy { it.key }

        fun fromFit(code: Long?): LapIntensity? = code?.takeIf { it in 0..0xFF }?.let { byFit[it.toInt()] }

        fun fromKey(key: String?): LapIntensity? = key?.let { byKey[it] }
    }
}

/**
 * v1.68.0: one lap as the watch recorded it (FIT `lap`, message 19): ended by the lap button, by auto lap or by the
 * next step of a workout. Every value is optional; the time is the timer's, so a pause does not count.
 */
data class WatchLap(
    val start: Instant? = null,
    val durationS: Double? = null,
    val distanceM: Double? = null,
    val avgHr: Int? = null,
    val avgPower: Int? = null,
    val ascentM: Int? = null,
    val intensity: LapIntensity? = null,
) {
    /** Seconds per kilometre, when the lap has a time and a distance of at least ten metres. */
    val paceSPerKm: Double?
        get() = durationS?.takeIf { it > 0 }?.let { d -> distanceM?.takeIf { it >= 10 }?.let { d / (it / 1000.0) } }

    /** Metres per second, under the same conditions. */
    val speedMps: Double?
        get() = durationS?.takeIf { it > 0 }?.let { d -> distanceM?.takeIf { it >= 10 }?.let { it / d } }
}

object WatchLaps {
    const val MAX_LAPS = 1_000
    const val MAX_DURATION_S = 86_400.0
    const val MAX_DISTANCE_M = 1_000_000.0
    const val MAX_POWER_W = 3_000
    const val MAX_ASCENT_M = 10_000

    fun duration(value: Double?): Double? = value?.takeIf { it.isFinite() && it in 0.0..MAX_DURATION_S }

    fun distance(value: Double?): Double? = value?.takeIf { it.isFinite() && it in 0.0..MAX_DISTANCE_M }

    fun heartRate(value: Int?): Int? = value?.takeIf { it in 20..250 }

    fun power(value: Int?): Int? = value?.takeIf { it in 0..MAX_POWER_W }

    fun ascent(value: Int?): Int? = value?.takeIf { it in 0..MAX_ASCENT_M }

    /**
     * A FIT `lap` message: [timerMs] is field 8 (or 7, the elapsed time), [distanceCm] field 9, [avgHr] 15, [avgPower]
     * 19, [ascent] 21 and [intensity] 23. A lap without a time and without a distance is no lap.
     */
    fun fromFit(start: Instant?, timerMs: Long?, distanceCm: Long?, avgHr: Long?, avgPower: Long?, ascent: Long?, intensity: Long?): WatchLap? {
        val lap = WatchLap(
            start = start,
            durationS = duration(timerMs?.let { it / 1000.0 }),
            distanceM = distance(distanceCm?.let { it / 100.0 }),
            avgHr = avgHr?.takeIf { it in 0..0xFF }?.toInt()?.let(::heartRate),
            avgPower = avgPower?.takeIf { it in 0..MAX_POWER_W }?.toInt(),
            ascentM = ascent?.takeIf { it in 0..MAX_ASCENT_M }?.toInt(),
            intensity = LapIntensity.fromFit(intensity),
        )
        return if (lap.durationS == null && lap.distanceM == null) null else lap
    }

    /**
     * What the watch wrote, kept when it says more than the activity itself: one lap is the whole activity (every watch
     * writes at least that one), so it is no lap list.
     */
    fun kept(laps: List<WatchLap>): List<WatchLap> = if (laps.size < 2) emptyList() else laps.take(MAX_LAPS)

    /** True when the laps are the steps of a workout: some lap is a warm-up, a rest or anything but plain active. */
    fun isWorkout(laps: List<WatchLap>): Boolean = laps.any { it.intensity != null && it.intensity != LapIntensity.ACTIVE }

    /** The laps as the open format writes them: one object per lap, without the keys that have no value. */
    fun toJson(laps: List<WatchLap>): JsonArray = buildJsonArray {
        for (l in laps.take(MAX_LAPS)) {
            add(
                buildJsonObject {
                    l.start?.let { put("start", it.toString()) }
                    duration(l.durationS)?.let { put("durationS", it) }
                    distance(l.distanceM)?.let { put("distanceM", it) }
                    heartRate(l.avgHr)?.let { put("avgHr", it) }
                    power(l.avgPower)?.let { put("avgPower", it) }
                    ascent(l.ascentM)?.let { put("ascentM", it) }
                    l.intensity?.let { put("intensity", it.key) }
                },
            )
        }
    }

    /** Reads what [toJson] wrote. Anything that is not a lap object is left out and every value is checked. */
    fun fromJson(array: JsonArray): List<WatchLap> = array.asSequence().mapNotNull { element ->
        val o = element as? JsonObject ?: return@mapNotNull null
        fun text(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
        fun number(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
        fun whole(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
        WatchLap(
            start = text("start")?.let { runCatching { Instant.parse(it) }.getOrNull() },
            durationS = duration(number("durationS")),
            distanceM = distance(number("distanceM")),
            avgHr = heartRate(whole("avgHr")),
            avgPower = power(whole("avgPower")),
            ascentM = ascent(whole("ascentM")),
            intensity = LapIntensity.fromKey(text("intensity")),
        )
    }.take(MAX_LAPS).toList()

    /** For a database column: null when there are none. */
    fun encode(laps: List<WatchLap>): String? = if (laps.isEmpty()) null else toJson(laps).toString()

    /** What [encode] wrote; a damaged value reads as no laps rather than failing the activity. */
    fun decode(text: String?): List<WatchLap> =
        if (text.isNullOrBlank()) emptyList() else runCatching { fromJson(Json.parseToJsonElement(text).jsonArray) }.getOrDefault(emptyList())
}
