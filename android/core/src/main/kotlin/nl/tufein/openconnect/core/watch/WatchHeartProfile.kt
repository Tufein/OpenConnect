// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch

import nl.tufein.openconnect.core.HeartZones
import nl.tufein.openconnect.core.formats.FitReader
import java.time.Instant

/** How a watch works out its heart-rate zones (the FIT type `hr_zone_calc`). */
enum class HrZoneCalc(val fit: Int) {
    /** Limits typed in on the watch or in Garmin Connect. */
    CUSTOM(0),

    /** A percentage of the maximum heart rate: Garmin's default, and the way Cercis works its zones out. */
    PERCENT_MAX_HR(1),

    /** A percentage of the heart-rate reserve (the maximum minus the resting heart rate). */
    PERCENT_HRR(2),

    /** A percentage of the heart rate at the lactate threshold. */
    PERCENT_LTHR(3),
    ;

    companion object {
        fun fromFit(value: Long?): HrZoneCalc? = entries.firstOrNull { it.fit.toLong() == value }
    }
}

/**
 * v1.64.0 (B10): the heart-rate settings a Garmin watch writes into each activity file: the maximum its zones use, the
 * heart rate at the threshold, the resting heart rate of its user profile and how it works out its zones. [from] is the
 * start of that activity, so the newest file wins; [device] names the watch.
 */
data class WatchHeartProfile(
    val maxHr: Int,
    val thresholdHr: Int? = null,
    val restingHr: Int? = null,
    val calc: HrZoneCalc? = null,
    val from: Instant,
    val device: String? = null,
)

object WatchHeartProfiles {
    // Message and field numbers from Garmin's FIT profile.
    /** `user_profile`: 8 resting_heart_rate, 11 default_max_heart_rate. */
    private const val USER_PROFILE = 3

    /** `zones_target`: 1 max_heart_rate, 2 threshold_heart_rate, 5 hr_calc_type. */
    private const val ZONES_TARGET = 7

    /** `time_in_zone`: 0 reference_mesg, 10 hr_calc_type, 11 max_heart_rate, 12 resting_heart_rate, 13 threshold_heart_rate. */
    private const val TIME_IN_ZONE = 216
    private const val SESSION = 18L

    private val USER_PROFILE_FIELDS = setOf(8, 11)
    private val ZONES_TARGET_FIELDS = setOf(1, 2, 5)
    private val TIME_IN_ZONE_FIELDS = setOf(0, 10, 11, 12, 13)

    const val MIN_RESTING_HR = 25
    const val MAX_RESTING_HR = 120
    const val MIN_THRESHOLD_HR = 80

    /**
     * The profile in an activity file, or null when the file holds no believable maximum. The zones' own maximum
     * (`zones_target`) comes first, then the one the session's time in zones was counted with (`time_in_zone` of the
     * session), then the user profile's default. Every value is checked against what a heart can do, so a damaged file
     * cannot set a maximum of 40. Throws [nl.tufein.openconnect.core.formats.FormatError] for a file that is not FIT.
     */
    fun read(data: ByteArray, from: Instant, device: String? = null): WatchHeartProfile? {
        var zones: FitReader.Values? = null
        var profile: FitReader.Values? = null
        var session: FitReader.Values? = null
        FitReader.read(
            data,
            wanted = {
                when (it) {
                    ZONES_TARGET -> ZONES_TARGET_FIELDS
                    USER_PROFILE -> USER_PROFILE_FIELDS
                    TIME_IN_ZONE -> TIME_IN_ZONE_FIELDS
                    else -> null
                }
            },
        ) { global, v ->
            when (global) {
                ZONES_TARGET -> if (zones == null) zones = v
                USER_PROFILE -> if (profile == null) profile = v
                // a file has one per lap and one for the session; the session's is the one for the whole activity
                TIME_IN_ZONE -> if (session == null && v[0] == SESSION) session = v
            }
        }
        val z = zones
        val p = profile
        val s = session
        val max = listOf(z?.get(1), s?.get(11), p?.get(11))
            .firstNotNullOfOrNull { bpm(it, HeartZones.MIN_MAX_HR, HeartZones.MAX_MAX_HR) } ?: return null
        return WatchHeartProfile(
            maxHr = max,
            thresholdHr = listOf(z?.get(2), s?.get(13)).firstNotNullOfOrNull { bpm(it, MIN_THRESHOLD_HR, max - 1) },
            restingHr = listOf(p?.get(8), s?.get(12)).firstNotNullOfOrNull { bpm(it, MIN_RESTING_HR, MAX_RESTING_HR) },
            calc = HrZoneCalc.fromFit(z?.get(5)) ?: HrZoneCalc.fromFit(s?.get(10)),
            from = from,
            device = device?.takeIf { it.isNotBlank() },
        )
    }

    private fun bpm(value: Long?, min: Int, max: Int): Int? = value?.takeIf { it in min..max }?.toInt()

    /** The newer of two profiles, by the start of the activity each came from; either may be missing. */
    fun newer(a: WatchHeartProfile?, b: WatchHeartProfile?): WatchHeartProfile? = when {
        a == null -> b
        b == null -> a
        b.from.isAfter(a.from) -> b
        else -> a
    }

    /** One line for the settings: a version, the maximum, threshold, resting, how the zones are worked out, when and which watch. */
    fun encode(p: WatchHeartProfile): String = listOf(
        "1",
        p.maxHr.toString(),
        p.thresholdHr?.toString().orEmpty(),
        p.restingHr?.toString().orEmpty(),
        p.calc?.name.orEmpty(),
        p.from.toEpochMilli().toString(),
        p.device.orEmpty().replace('\n', ' '),
    ).joinToString("|")

    /** Reads what [encode] wrote; null for nothing, another version or a value no heart has. */
    fun decode(text: String?): WatchHeartProfile? {
        val parts = text?.split('|', limit = 7) ?: return null
        if (parts.size != 7 || parts[0] != "1") return null
        val max = parts[1].toIntOrNull()?.takeIf { it in HeartZones.MIN_MAX_HR..HeartZones.MAX_MAX_HR } ?: return null
        val from = parts[5].toLongOrNull()?.let(Instant::ofEpochMilli) ?: return null
        return WatchHeartProfile(
            maxHr = max,
            thresholdHr = parts[2].toIntOrNull()?.takeIf { it in MIN_THRESHOLD_HR until max },
            restingHr = parts[3].toIntOrNull()?.takeIf { it in MIN_RESTING_HR..MAX_RESTING_HR },
            calc = HrZoneCalc.entries.firstOrNull { it.name == parts[4] },
            from = from,
            device = parts[6].takeIf { it.isNotBlank() },
        )
    }
}
