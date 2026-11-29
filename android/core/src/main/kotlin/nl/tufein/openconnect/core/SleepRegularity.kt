package nl.tufein.openconnect.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** v1.46.0 (D3): how alike your days are in when you sleep, not only how long. */
enum class SleepRegularityLevel {
    /** Asleep and awake at about the same clock times from one day to the next. */
    REGULAR,

    /** Some days the night starts or ends clearly earlier or later. */
    MIXED,

    /** Bed and wake times move a lot from day to day. */
    IRREGULAR,
}

/**
 * The Sleep Regularity Index (Phillips et al., *Scientific Reports* 2017): the chance of being in the same state, asleep
 * or awake, at any minute and the same minute 24 hours later, rescaled to -100..100. 100 is the same times every day, 0 is
 * no better than chance. [pairs] is how many pairs of consecutive days it was worked out from; [bedtime] and [wake] are
 * the typical clock times (a circular mean, so 23:30 and 00:30 give midnight, not noon).
 */
data class SleepRegularity(
    val index: Int,
    val pairs: Int,
    val bedtime: LocalTime,
    val wake: LocalTime,
    val level: SleepRegularityLevel,
)

object SleepRegularityCalculator {
    const val WINDOW = 14

    /** Fewer pairs of consecutive days than this say too little. */
    const val MIN_PAIRS = 5

    /** The app's own bands, not a medical norm: from [REGULAR_FROM] regular, from [MIXED_FROM] mixed, below irregular. */
    const val REGULAR_FROM = 80
    const val MIXED_FROM = 60

    /** A "night" longer than this is a recording error, not sleep. */
    private const val LONGEST_NIGHT_S = 16 * 3600L

    /**
     * Each night counts as asleep from its start to its end, wake-ups inside it included, and naps are left out: the
     * stored nights only know the main sleep. Each day's window runs from noon the day before to noon on the day the
     * night ends, in [zone].
     */
    fun compute(sleeps: List<SleepSummary>, today: LocalDate, zone: ZoneId): SleepRegularity? {
        val from = today.minusDays((WINDOW - 1).toLong())
        val nights = sleeps.asSequence()
            .filter { it.date in from..today }
            .mapNotNull { n ->
                val start = n.start ?: return@mapNotNull null
                val end = n.end ?: return@mapNotNull null
                val length = end.epochSecond - start.epochSecond
                if (length <= 0 || length > LONGEST_NIGHT_S) null else n.date to (start to end)
            }
            .toMap()
        var same = 0L
        var minutes = 0L
        var pairs = 0
        for ((date, night) in nights) {
            val next = nights[date.plusDays(1)] ?: continue
            pairs++
            val windowA = date.minusDays(1).atTime(12, 0).atZone(zone).toInstant()
            val windowB = date.atTime(12, 0).atZone(zone).toInstant()
            for (m in 0 until MINUTES_PER_DAY) {
                val a = asleep(night, windowA.plusSeconds(m * 60L))
                val b = asleep(next, windowB.plusSeconds(m * 60L))
                if (a == b) same++
                minutes++
            }
        }
        if (pairs < MIN_PAIRS) return null
        val index = (200.0 * same / minutes - 100).roundToInt()
        val level = when {
            index >= REGULAR_FROM -> SleepRegularityLevel.REGULAR
            index >= MIXED_FROM -> SleepRegularityLevel.MIXED
            else -> SleepRegularityLevel.IRREGULAR
        }
        return SleepRegularity(
            index = index,
            pairs = pairs,
            bedtime = typicalTime(nights.values.map { it.first }, zone),
            wake = typicalTime(nights.values.map { it.second }, zone),
            level = level,
        )
    }

    private const val MINUTES_PER_DAY = 24 * 60

    private fun asleep(night: Pair<Instant, Instant>, t: Instant) = !t.isBefore(night.first) && t.isBefore(night.second)

    /** The circular mean of clock times, to the minute: 23:30 and 00:30 average to 00:00. */
    fun typicalTime(moments: List<Instant>, zone: ZoneId): LocalTime {
        var x = 0.0
        var y = 0.0
        for (moment in moments) {
            val local = moment.atZone(zone).toLocalTime()
            val angle = (local.hour * 60 + local.minute) / MINUTES_PER_DAY.toDouble() * 2 * Math.PI
            x += cos(angle)
            y += sin(angle)
        }
        var minute = (atan2(y, x) / (2 * Math.PI) * MINUTES_PER_DAY).roundToInt()
        if (minute < 0) minute += MINUTES_PER_DAY
        return LocalTime.of((minute / 60) % 24, minute % 60)
    }
}
