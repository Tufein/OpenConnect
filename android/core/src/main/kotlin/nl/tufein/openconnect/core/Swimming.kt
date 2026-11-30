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
import kotlin.math.roundToInt

/** The strokes of Garmin's FIT profile (`swim_stroke`), with the FIT number and the FIT name (the key in a backup). */
enum class SwimStroke(val fit: Int, val key: String) {
    FREESTYLE(0, "freestyle"),
    BACKSTROKE(1, "backstroke"),
    BREASTSTROKE(2, "breaststroke"),
    BUTTERFLY(3, "butterfly"),
    DRILL(4, "drill"),
    MIXED(5, "mixed"),
    IM(6, "im"),
    IM_BY_ROUND(7, "im_by_round"),
    REVERSE_IM(8, "rimo"),
    ;

    companion object {
        private val byFit = entries.associateBy { it.fit }
        private val byKey = entries.associateBy { it.key }

        fun fromFit(code: Long?): SwimStroke? = code?.takeIf { it in 0..0xFF }?.let { byFit[it.toInt()] }

        fun fromKey(key: String?): SwimStroke? = key?.let { byKey[it] }
    }
}

/**
 * v1.67.0 (C7): one length of a pool swim as the watch recorded it (FIT `length`, message 101): when it started, how
 * long it took, whether it was a rest at the wall, the strokes and the stroke. Every value is optional.
 */
data class SwimLength(
    val start: Instant? = null,
    val durationS: Double? = null,
    val rest: Boolean = false,
    val strokes: Int? = null,
    val stroke: SwimStroke? = null,
)

/** Lengths swum one after the other without a rest, and the rest after them; Garmin Connect calls this an interval. */
data class SwimInterval(val lengths: List<SwimLength>, val restAfterS: Double?) {
    /** The stroke of every length, or [SwimStroke.MIXED] when they differ, or null when the watch named none. */
    val stroke: SwimStroke?
        get() = lengths.mapNotNull { it.stroke }.distinct().let { if (it.size > 1) SwimStroke.MIXED else it.firstOrNull() }
}

/** The totals of a pool swim, counted over the lengths that were swum (not the rests), like Garmin Connect. */
data class SwimSummary(
    val lengths: Int,
    val distanceM: Double?,
    val swimS: Double,
    val restS: Double,
    val strokes: Int,
    val strokesPerLength: Double?,
    val swolf: Double?,
    val pace100S: Double?,
    val byStroke: Map<SwimStroke, Int>,
)

object Swimming {
    const val MAX_LENGTHS = 2_000
    const val MIN_POOL_M = 10.0
    const val MAX_POOL_M = 150.0
    const val MAX_LENGTH_S = 3_600.0
    const val MAX_STROKES = 500

    fun pool(value: Double?): Double? = value?.takeIf { it.isFinite() && it in MIN_POOL_M..MAX_POOL_M }

    fun duration(value: Double?): Double? = value?.takeIf { it.isFinite() && it in 0.0..MAX_LENGTH_S }

    fun strokes(value: Int?): Int? = value?.takeIf { it in 0..MAX_STROKES }

    /** FIT session field 44 `pool_length`: metres times 100 (2500 is 25 m). */
    fun poolFromFit(raw: Long?): Double? = pool(raw?.let { it / 100.0 })

    /**
     * A FIT `length` message: [timerMs] is field 4 (or 3, the elapsed time), [strokes] field 5, [stroke] field 7 and
     * [lengthType] field 12 (0 a rest, 1 swum). A length with nothing in it is no length.
     */
    fun fromFit(start: Instant?, timerMs: Long?, strokes: Long?, stroke: Long?, lengthType: Long?): SwimLength? {
        val length = SwimLength(
            start = start,
            durationS = duration(timerMs?.let { it / 1000.0 }),
            rest = lengthType == 0L,
            strokes = strokes?.takeIf { it in 0..MAX_STROKES }?.toInt(),
            stroke = SwimStroke.fromFit(stroke),
        )
        return if (length.durationS == null && length.strokes == null && length.stroke == null) null else length
    }

    /** Swum lengths between rests; a rest belongs to the interval before it. */
    fun intervals(lengths: List<SwimLength>): List<SwimInterval> {
        val out = ArrayList<SwimInterval>()
        var current = ArrayList<SwimLength>()
        var rest = 0.0
        var rested = false
        fun close() {
            if (current.isNotEmpty()) out += SwimInterval(current, if (rested) rest else null)
            current = ArrayList()
            rest = 0.0
            rested = false
        }
        for (l in lengths) {
            if (l.rest) {
                rest += l.durationS ?: 0.0
                rested = true
            } else {
                if (rested) close()
                current += l
            }
        }
        close()
        return out
    }

    fun summary(lengths: List<SwimLength>, poolM: Double?): SwimSummary {
        val swum = lengths.filter { !it.rest }
        val pool = pool(poolM)
        val swimS = swum.sumOf { it.durationS ?: 0.0 }
        val withStrokes = swum.mapNotNull { it.strokes }
        // SWOLF: the seconds of a length plus its strokes, over the lengths that have both
        val swolfs = swum.mapNotNull { l -> l.durationS?.let { d -> l.strokes?.let { s -> d.roundToInt() + s } } }
        val distance = pool?.let { it * swum.size }
        return SwimSummary(
            lengths = swum.size,
            distanceM = distance,
            swimS = swimS,
            restS = lengths.filter { it.rest }.sumOf { it.durationS ?: 0.0 },
            strokes = withStrokes.sum(),
            strokesPerLength = withStrokes.takeIf { it.isNotEmpty() }?.average(),
            swolf = swolfs.takeIf { it.isNotEmpty() }?.average(),
            pace100S = distance?.takeIf { it > 0 && swimS > 0 }?.let { swimS / it * 100 },
            byStroke = swum.mapNotNull { it.stroke }.groupingBy { it }.eachCount(),
        )
    }

    /** The lengths as the open format writes them: one object per length, without the keys that have no value. */
    fun toJson(lengths: List<SwimLength>): JsonArray = buildJsonArray {
        for (l in lengths.take(MAX_LENGTHS)) {
            add(
                buildJsonObject {
                    l.start?.let { put("start", it.toString()) }
                    duration(l.durationS)?.let { put("durationS", it) }
                    put("type", if (l.rest) "rest" else "active")
                    strokes(l.strokes)?.let { put("strokes", it) }
                    l.stroke?.let { put("stroke", it.key) }
                },
            )
        }
    }

    /** Reads what [toJson] wrote. Anything that is not a length object is left out and every value is checked. */
    fun fromJson(array: JsonArray): List<SwimLength> = array.asSequence().mapNotNull { element ->
        val o = element as? JsonObject ?: return@mapNotNull null
        fun text(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
        fun number(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
        fun whole(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
        SwimLength(
            start = text("start")?.let { runCatching { Instant.parse(it) }.getOrNull() },
            durationS = duration(number("durationS")),
            rest = text("type") == "rest",
            strokes = strokes(whole("strokes")),
            stroke = SwimStroke.fromKey(text("stroke")),
        )
    }.take(MAX_LENGTHS).toList()

    /** For a database column: null when there are none. */
    fun encode(lengths: List<SwimLength>): String? = if (lengths.isEmpty()) null else toJson(lengths).toString()

    /** What [encode] wrote; a damaged value reads as no lengths rather than failing the activity. */
    fun decode(text: String?): List<SwimLength> =
        if (text.isNullOrBlank()) emptyList() else runCatching { fromJson(Json.parseToJsonElement(text).jsonArray) }.getOrDefault(emptyList())
}
