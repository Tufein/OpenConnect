package nl.tufein.openconnect.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.40.0 (F3): the limits behind every verdict are stated as data and agree with the verdict the charts give. */
class WhyTest {
    /** Values around and between every limit of [bands], plus far outside, so a limit that drifted is caught. */
    private fun probes(bands: WhyBands): List<Double> {
        val edges = listOf(bands.good.start, bands.good.endInclusive, bands.fair.start, bands.fair.endInclusive).filter { it.isFinite() }
        val near = edges.flatMap { listOf(it - 0.01, it, it + 0.01) }
        val grid = (-40..400).map { it * 0.05 } + (0..250).map { it * 50.0 }
        return (near + grid).distinct()
    }

    @Test
    fun everyMeasureHasLimitsThatGiveTheSameVerdictAsTheCharts() {
        for (metric in ChartMetric.entries) {
            val bands = Why.bands(metric)
            assertTrue(bands.good.start >= bands.fair.start && bands.good.endInclusive <= bands.fair.endInclusive, "$metric: good lies inside fair")
            for (x in probes(bands)) {
                val chart = when (bands.judge) {
                    WhyJudge.LATEST_AGAINST_OWN_AVERAGE -> ChartInsight.verdictOf(metric, 100.0, x * 100.0)
                    else -> ChartInsight.verdictOf(metric, x, x)
                }
                val judged = if (bands.judge == WhyJudge.DISTANCE_FROM_NORMAL) kotlin.math.abs(x) else x
                assertEquals(chart, bands.verdict(judged), "$metric at $x")
            }
        }
    }

    @Test
    fun theJudgedValueIsTheAverageTheDistanceFromNormalOrTheShareOfYourOwnAverage() {
        val day = LocalDate.parse("2026-11-01")
        fun insight(metric: ChartMetric, vararg values: Double) =
            assertNotNull(ChartInsight.of(metric, values.mapIndexed { i, v -> day.plusDays(i.toLong()) to v }))

        val rhr = insight(ChartMetric.RESTING_HR, 50.0, 54.0, 52.0)
        assertEquals(52.0, Why.judged(rhr))
        assertEquals(Verdict.GOOD, Why.bands(ChartMetric.RESTING_HR).verdict(Why.judged(rhr)))
        assertEquals(day, rhr.firstDate)
        assertEquals(day.plusDays(2), rhr.latestDate)

        assertEquals(0.8, Why.judged(insight(ChartMetric.TEMPERATURE, -0.8, -0.8)), 1e-9)
        val hrv = insight(ChartMetric.HRV, 50.0, 50.0, 50.0, 30.0) // average 45, latest 30: two thirds
        assertEquals(30.0 / 45.0, Why.judged(hrv), 1e-9)
        assertEquals(hrv.verdict, Why.bands(ChartMetric.HRV).verdict(Why.judged(hrv)))
    }

    @Test
    fun theTrendComparesUpToSevenReadingsOnEachSideFromSixReadings() {
        assertNull(Why.trendWindow(5))
        assertEquals(3, Why.trendWindow(6))
        assertEquals(7, Why.trendWindow(14))
        assertEquals(7, Why.trendWindow(30))
    }

    @Test
    fun onlyReadinessForTheWatchAndTheBandIsWorkedOutByTheApp() {
        val made = ChartMetric.entries.flatMap { m -> InsightSource.entries.filter { Why.madeByTheApp(m, it) }.map { m to it } }
        assertEquals(listOf(ChartMetric.READINESS to InsightSource.GARMIN, ChartMetric.READINESS to InsightSource.HUME), made)
    }
}
