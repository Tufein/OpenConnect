package nl.tufein.openconnect.core

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Core domain models. Storage, file formats and report facts all convert to and from these. */
enum class Sport(val key: String) {
    RUNNING("running"),
    CYCLING("cycling"),
    SWIMMING("swimming"),
    WALKING("walking"),
    HIKING("hiking"),
    STRENGTH("strength"),
    YOGA("yoga"),
    OTHER("other"),
    ;

    companion object {
        fun fromKey(key: String?): Sport = entries.firstOrNull { it.key == key } ?: OTHER
    }
}

data class TrackPoint(
    val time: Instant,
    val lat: Double? = null,
    val lon: Double? = null,
    /** Metres above sea level. */
    val ele: Double? = null,
    /** Beats per minute. */
    val hr: Int? = null,
    val cadence: Int? = null,
    /** Watts. */
    val power: Int? = null,
    /** Cumulative distance in metres, when the source records it. */
    val distanceM: Double? = null,
) {
    val hasPosition: Boolean get() = lat != null && lon != null
}

data class Activity(
    val id: String,
    /** Where it came from: "import", "demo", "garmin", ... */
    val source: String = "import",
    val externalId: String? = null,
    val name: String = "",
    val sport: Sport = Sport.OTHER,
    val startTime: Instant,
    val durationS: Double = 0.0,
    val distanceM: Double = 0.0,
    val elevationGainM: Double = 0.0,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
    val calories: Int? = null,
    val deviceName: String? = null,
    val track: List<TrackPoint> = emptyList(),
    /**
     * v1.65.0 (B2): the Training Effect the watch worked out for this activity, aerobic and anaerobic, from 0.0 to 5.0
     * (see [TrainingEffects]); null when the source gave none.
     */
    val aerobicEffect: Double? = null,
    val anaerobicEffect: Double? = null,
    /** v1.65.0: how hard it felt (1 to 10) and how the person felt (0 very weak to 100 very strong), as answered on the watch. */
    val perceivedEffort: Int? = null,
    val feel: Int? = null,
    /** v1.65.0: the watch's exercise load for this activity (its EPOC estimate, Garmin's "Training Load"); null when none. */
    val trainingLoad: Double? = null,
    /** v1.66.0 (C8): the sets of a strength workout, rests included, as the watch recorded them; empty for anything else. */
    val sets: List<StrengthSet> = emptyList(),
    /** v1.67.0 (C7): the length of the pool in metres, as set on the watch for a pool swim; null for anything else. */
    val poolLengthM: Double? = null,
    /** v1.67.0 (C7): the lengths of a pool swim, rests at the wall included, as the watch recorded them; empty for anything else. */
    val lengths: List<SwimLength> = emptyList(),
    /** v1.68.0: the laps as the watch recorded them (lap button, auto lap, workout steps); empty when it wrote only one. */
    val laps: List<WatchLap> = emptyList(),
    /** v1.69.0: the watch's elapsed and moving time, top speed, descent and temperature; null when it wrote none. */
    val stats: ActivityStats? = null,
) {
    val avgSpeedMps: Double?
        get() = if (durationS <= 0 || distanceM <= 0) null else distanceM / durationS

    val paceSPerKm: Double?
        get() = avgSpeedMps?.let { 1000.0 / it }

    val hasGps: Boolean get() = track.any { it.hasPosition }
}

/** One calendar day of all-day health data. */
data class DailySummary(
    val date: LocalDate,
    val steps: Int = 0,
    val stepsGoal: Int? = null,
    val distanceM: Double = 0.0,
    val activeKcal: Int = 0,
    val floorsClimbed: Int = 0,
    val moderateIntensityMin: Int = 0,
    val vigorousIntensityMin: Int = 0,
    val restingHr: Int? = null,
    val minHr: Int? = null,
    val maxHr: Int? = null,
    val avgStress: Int? = null,
    val maxStress: Int? = null,
    val bodyBatteryHigh: Int? = null,
    val bodyBatteryLow: Int? = null,
    /** Heart-rate variability of the last night in milliseconds, as the watch reports it. */
    val hrvMs: Int? = null,
    val spo2Avg: Int? = null,
    val spo2Min: Int? = null,
    /** Breaths per minute, averaged over the day. */
    val respirationAvg: Double? = null,
) {
    /** Garmin counts vigorous minutes double towards the weekly goal. */
    val intensityMinutes: Int get() = moderateIntensityMin + 2 * vigorousIntensityMin
}

data class SleepSummary(
    /** The calendar day the sleep ends on. */
    val date: LocalDate,
    /** Time asleep (deep, light and REM) for sleep read from a watch; demo data includes the awake time. */
    val durationS: Int = 0,
    val deepS: Int = 0,
    val lightS: Int = 0,
    val remS: Int = 0,
    val awakeS: Int = 0,
    val score: Int? = null,
    /**
     * v1.46.0 (D3): when the main sleep began and ended, if the source says so (the watch, the Garmin account, Health
     * Connect). Older nights and sources without times keep null; the sleep regularity then leaves them out.
     */
    val start: java.time.Instant? = null,
    val end: java.time.Instant? = null,
) {
    val hours: Double get() = durationS / 3600.0
}

/** One day's weight (and optionally body fat), entered by hand; [grams] is the weight in grams. */
data class BodyEntry(
    val date: LocalDate,
    val grams: Int,
    val bodyFatPct: Double? = null,
) {
    val kg: Double get() = grams / 1000.0
}

/**
 * One blood pressure reading (v1.41.0, D5): typed in on the Health tab or read from Health Connect. [time] identifies it, so
 * storing a reading with the same moment again replaces it. Pressures in mmHg, [pulse] in beats per minute.
 */
data class BloodPressureReading(
    val time: Instant,
    val systolic: Int,
    val diastolic: Int,
    val pulse: Int? = null,
    val source: String = SOURCE_HAND,
) {
    companion object {
        const val SOURCE_HAND = "hand"
        const val SOURCE_HEALTH_CONNECT = "healthconnect"
    }
}

/**
 * Water the person logged for one day (v1.1.0). Garmin does not offer water in the API, so this stays a local figure:
 * a running total per day, not a list of drinks. Storing the same day again replaces the total.
 */
data class WaterEntry(
    val date: LocalDate,
    val millilitres: Int,
) {
    val litres: Double get() = millilitres / 1000.0
}

/** An AI report kept so unchanged input is not regenerated (and re-billed). */
data class StoredReport(
    val kind: String,
    val subject: String,
    val text: String,
    val provider: String,
    val model: String?,
    val factsHash: String,
    val createdAt: Instant,
)

fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val radius = 6_371_008.8
    val p1 = Math.toRadians(lat1)
    val p2 = Math.toRadians(lat2)
    val dPhi = p2 - p1
    val dLambda = Math.toRadians(lon2 - lon1)
    val a = sin(dPhi / 2).pow(2) + cos(p1) * cos(p2) * sin(dLambda / 2).pow(2)
    return 2 * radius * asin(sqrt(a))
}

/** Total ascent with a small hysteresis so GPS or barometer noise is not counted. */
fun elevationGain(elevations: List<Double>, thresholdM: Double = 1.0): Double {
    if (elevations.isEmpty()) return 0.0
    var gain = 0.0
    var reference = elevations.first()
    for (ele in elevations.drop(1)) {
        if (ele - reference >= thresholdM) {
            gain += ele - reference
            reference = ele
        } else if (reference - ele >= thresholdM) {
            reference = ele
        }
    }
    return gain
}

/** Fill derived summary metrics from the track when they are missing or zero. */
fun finalizeActivity(activity: Activity): Activity {
    val track = activity.track
    if (track.isEmpty()) return activity

    val duration = if (activity.durationS <= 0 && track.size > 1) {
        Duration.between(track.first().time, track.last().time).toMillis() / 1000.0
    } else {
        activity.durationS
    }

    val distance = if (activity.distanceM <= 0) {
        val cumulative = track.mapNotNull { it.distanceM }
        if (cumulative.isNotEmpty()) {
            cumulative.max()
        } else {
            track.filter { it.hasPosition }.zipWithNext().sumOf { (a, b) ->
                haversineM(a.lat!!, a.lon!!, b.lat!!, b.lon!!)
            }
        }
    } else {
        activity.distanceM
    }

    val gain = if (activity.elevationGainM <= 0) {
        elevationGain(track.mapNotNull { it.ele })
    } else {
        activity.elevationGainM
    }

    val hrs = track.mapNotNull { it.hr }.filter { it != 0 }
    val avgHr = activity.avgHr ?: if (hrs.isNotEmpty()) pyRound(hrs.sum().toDouble() / hrs.size) else null
    val maxHr = activity.maxHr ?: if (hrs.isNotEmpty()) hrs.max() else null

    return activity.copy(
        durationS = duration,
        distanceM = distance,
        elevationGainM = gain,
        avgHr = avgHr,
        maxHr = maxHr,
    )
}

/** Round half to even, like Python's `round`, so the app and the server agree on borderline values. */
fun pyRound(value: Double): Int = Math.rint(value).toInt()

internal fun clampInt(value: Double, lo: Int, hi: Int): Int = max(lo, minOf(hi, value.roundToInt()))
