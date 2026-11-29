package nl.tufein.openconnect.core

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * The office categories of the European Society of Cardiology (ESC) guideline of 2024: below 120/70 is not raised, up to
 * 139/89 is raised, from 140 or 90 it is high. A reading counts in the higher category of its two numbers. [LOW] (below 90
 * systolic or 60 diastolic, when not raised) is the usual rule of thumb for low blood pressure. A guide, not a diagnosis.
 */
enum class BpCategory { LOW, NOT_RAISED, RAISED, HIGH }

/** Why a typed reading was refused. */
enum class BpProblem { OUT_OF_RANGE, SYSTOLIC_NOT_ABOVE_DIASTOLIC }

/** Two pressures, rounded to whole mmHg. */
data class BpPair(val systolic: Int, val diastolic: Int)

/** What the Blood pressure card shows: the latest reading and the last [BloodPressure.DAYS] days. */
data class BpSummary(
    val latest: BloodPressureReading,
    val latestCategory: BpCategory,
    /** Readings in the last [BloodPressure.DAYS] days, the latest included. */
    val count: Int,
    val average: BpPair,
    val averageCategory: BpCategory,
    /** Readings before noon and from six in the evening, the times home measuring advice asks for; null without any. */
    val morning: BpPair?,
    val evening: BpPair?,
)

object BloodPressure {
    const val DAYS = 30L
    val SYSTOLIC = 50..300
    val DIASTOLIC = 30..200
    val PULSE = 20..250

    fun category(systolic: Int, diastolic: Int): BpCategory = when {
        systolic >= 140 || diastolic >= 90 -> BpCategory.HIGH
        systolic >= 120 || diastolic >= 70 -> BpCategory.RAISED
        systolic < 90 || diastolic < 60 -> BpCategory.LOW
        else -> BpCategory.NOT_RAISED
    }

    /** Null when the reading can be stored. A pulse is optional. */
    fun check(systolic: Int, diastolic: Int, pulse: Int?): BpProblem? = when {
        systolic !in SYSTOLIC || diastolic !in DIASTOLIC || (pulse != null && pulse !in PULSE) -> BpProblem.OUT_OF_RANGE
        systolic <= diastolic -> BpProblem.SYSTOLIC_NOT_ABOVE_DIASTOLIC
        else -> null
    }

    /** Null without a reading in the last [DAYS] days: an old reading says nothing about now. */
    fun summary(readings: List<BloodPressureReading>, now: Instant, zone: ZoneId = ZoneId.systemDefault()): BpSummary? {
        val recent = readings.filter { it.time <= now && it.time > now.minus(Duration.ofDays(DAYS)) }.sortedBy { it.time }
        val latest = recent.lastOrNull() ?: return null
        val average = average(recent)!!
        val hour = { r: BloodPressureReading -> r.time.atZone(zone).hour }
        return BpSummary(
            latest = latest,
            latestCategory = category(latest.systolic, latest.diastolic),
            count = recent.size,
            average = average,
            averageCategory = category(average.systolic, average.diastolic),
            morning = average(recent.filter { hour(it) < 12 }),
            evening = average(recent.filter { hour(it) >= 18 }),
        )
    }

    private fun average(readings: List<BloodPressureReading>): BpPair? =
        if (readings.isEmpty()) null else BpPair(readings.map { it.systolic }.average().roundToInt(), readings.map { it.diastolic }.average().roundToInt())
}
