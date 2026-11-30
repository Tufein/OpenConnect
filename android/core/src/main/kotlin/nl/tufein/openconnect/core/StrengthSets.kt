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

/**
 * The exercise categories of Garmin's FIT profile (`exercise_category`), with the FIT number and the FIT name. The name is
 * also the key in a backup, so a file stays readable without this list.
 */
enum class ExerciseCategory(val fit: Int, val key: String) {
    BENCH_PRESS(0, "bench_press"),
    CALF_RAISE(1, "calf_raise"),
    CARDIO(2, "cardio"),
    CARRY(3, "carry"),
    CHOP(4, "chop"),
    CORE(5, "core"),
    CRUNCH(6, "crunch"),
    CURL(7, "curl"),
    DEADLIFT(8, "deadlift"),
    FLYE(9, "flye"),
    HIP_RAISE(10, "hip_raise"),
    HIP_STABILITY(11, "hip_stability"),
    HIP_SWING(12, "hip_swing"),
    HYPEREXTENSION(13, "hyperextension"),
    LATERAL_RAISE(14, "lateral_raise"),
    LEG_CURL(15, "leg_curl"),
    LEG_RAISE(16, "leg_raise"),
    LUNGE(17, "lunge"),
    OLYMPIC_LIFT(18, "olympic_lift"),
    PLANK(19, "plank"),
    PLYO(20, "plyo"),
    PULL_UP(21, "pull_up"),
    PUSH_UP(22, "push_up"),
    ROW(23, "row"),
    SHOULDER_PRESS(24, "shoulder_press"),
    SHOULDER_STABILITY(25, "shoulder_stability"),
    SHRUG(26, "shrug"),
    SIT_UP(27, "sit_up"),
    SQUAT(28, "squat"),
    TOTAL_BODY(29, "total_body"),
    TRICEPS_EXTENSION(30, "triceps_extension"),
    WARM_UP(31, "warm_up"),
    RUN(32, "run"),
    BIKE(33, "bike"),
    CARDIO_SENSORS(34, "cardio_sensors"),
    MOVE(35, "move"),
    POSE(36, "pose"),
    BANDED_EXERCISES(37, "banded_exercises"),
    BATTLE_ROPE(38, "battle_rope"),
    ELLIPTICAL(39, "elliptical"),
    FLOOR_CLIMB(40, "floor_climb"),
    INDOOR_BIKE(41, "indoor_bike"),
    INDOOR_ROW(42, "indoor_row"),
    LADDER(43, "ladder"),
    SANDBAG(44, "sandbag"),
    SLED(45, "sled"),
    SLEDGE_HAMMER(46, "sledge_hammer"),
    STAIR_STEPPER(47, "stair_stepper"),
    SUSPENSION(49, "suspension"),
    TIRE(50, "tire"),
    RUN_INDOOR(52, "run_indoor"),
    BIKE_OUTDOOR(53, "bike_outdoor"),
    ;

    companion object {
        private val byFit = entries.associateBy { it.fit }
        private val byKey = entries.associateBy { it.key }

        /** A FIT number, or nothing for `unknown` (65534), the "invalid" marker or a number this list does not know. */
        fun fromFit(code: Long?): ExerciseCategory? = code?.takeIf { it in 0..0xFFFF }?.let { byFit[it.toInt()] }

        fun fromKey(key: String?): ExerciseCategory? = key?.let { byKey[it] }
    }
}

/**
 * v1.66.0 (C8): one set of a strength workout as the watch recorded it (FIT `set`, message 225): when it started, how
 * long it took, whether it was a rest, the repetitions, the weight and the exercise category. Every value is optional,
 * because a watch writes only what it counted: a plank has a time and no repetitions, a push-up no weight.
 */
data class StrengthSet(
    val start: Instant? = null,
    val durationS: Double? = null,
    val rest: Boolean = false,
    val reps: Int? = null,
    val weightKg: Double? = null,
    val exercise: ExerciseCategory? = null,
)

/** The totals of a workout's sets: only the working sets count, the rests only for [restS]. */
data class StrengthSummary(val sets: Int, val reps: Int, val volumeKg: Double, val workS: Double, val restS: Double)

object StrengthSets {
    /** More than any real workout; a file with more is cut here rather than filling the database. */
    const val MAX_SETS = 500
    const val MAX_REPS = 1_000
    const val MAX_WEIGHT_KG = 1_000.0
    const val MAX_DURATION_S = 6 * 3_600.0

    fun duration(value: Double?): Double? = value?.takeIf { it.isFinite() && it in 0.0..MAX_DURATION_S }

    fun reps(value: Int?): Int? = value?.takeIf { it in 0..MAX_REPS }

    fun weight(value: Double?): Double? = value?.takeIf { it.isFinite() && it in 0.0..MAX_WEIGHT_KG }

    /**
     * A FIT `set` message: [durationMs] is field 0 (scale 1000), [reps] field 3, [weight16] field 4 (scale 16, so 960 is
     * 60 kg), [setType] field 5 (0 rest, 1 active) and [category] field 7. A set with nothing in it is no set.
     */
    fun fromFit(start: Instant?, durationMs: Long?, reps: Long?, weight16: Long?, setType: Long?, category: Long?): StrengthSet? {
        val set = StrengthSet(
            start = start,
            durationS = duration(durationMs?.let { it / 1000.0 }),
            rest = setType == 0L,
            reps = reps?.takeIf { it in 0..MAX_REPS }?.toInt(),
            weightKg = weight(weight16?.let { it / 16.0 }),
            exercise = ExerciseCategory.fromFit(category),
        )
        val empty = set.durationS == null && set.reps == null && set.weightKg == null && set.exercise == null
        return if (empty) null else set
    }

    fun summary(sets: List<StrengthSet>): StrengthSummary {
        val work = sets.filter { !it.rest }
        return StrengthSummary(
            sets = work.size,
            reps = work.sumOf { it.reps ?: 0 },
            volumeKg = work.sumOf { (it.reps ?: 0) * (it.weightKg ?: 0.0) },
            workS = work.sumOf { it.durationS ?: 0.0 },
            restS = sets.filter { it.rest }.sumOf { it.durationS ?: 0.0 },
        )
    }

    /** The sets as the open format writes them: one object per set, without the keys that have no value. */
    fun toJson(sets: List<StrengthSet>): JsonArray = buildJsonArray {
        for (s in sets.take(MAX_SETS)) {
            add(
                buildJsonObject {
                    s.start?.let { put("start", it.toString()) }
                    duration(s.durationS)?.let { put("durationS", it) }
                    put("type", if (s.rest) "rest" else "active")
                    reps(s.reps)?.let { put("reps", it) }
                    weight(s.weightKg)?.let { put("weightKg", it) }
                    s.exercise?.let { put("exercise", it.key) }
                },
            )
        }
    }

    /** Reads what [toJson] wrote. Anything that is not a set object is left out and every value is checked, never refused. */
    fun fromJson(array: JsonArray): List<StrengthSet> = array.asSequence().mapNotNull { element ->
        val o = element as? JsonObject ?: return@mapNotNull null
        fun text(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
        fun number(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() }
        fun whole(key: String) = o[key]?.takeIf { it !is JsonNull }?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
        StrengthSet(
            start = text("start")?.let { runCatching { Instant.parse(it) }.getOrNull() },
            durationS = duration(number("durationS")),
            rest = text("type") == "rest",
            reps = reps(whole("reps")),
            weightKg = weight(number("weightKg")),
            exercise = ExerciseCategory.fromKey(text("exercise")),
        )
    }.take(MAX_SETS).toList()

    /** For a database column: null when there are none, so an activity without sets stores nothing. */
    fun encode(sets: List<StrengthSet>): String? = if (sets.isEmpty()) null else toJson(sets).toString()

    /** What [encode] wrote; a damaged value reads as no sets rather than failing the activity. */
    fun decode(text: String?): List<StrengthSet> =
        if (text.isNullOrBlank()) emptyList() else runCatching { fromJson(Json.parseToJsonElement(text).jsonArray) }.getOrDefault(emptyList())
}
