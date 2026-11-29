package nl.tufein.openconnect.core

/** What a verdict is judged on. */
enum class WhyJudge {
    /** The average of the period against fixed limits. */
    AVERAGE,

    /** How far the average is from zero (your normal), either way: the skin temperature. */
    DISTANCE_FROM_NORMAL,

    /** The latest value as a share of your own average: heart-rate variability, which is personal. */
    LATEST_AGAINST_OWN_AVERAGE,
}

/**
 * The limits behind "in a good range", "fair" and "worth watching" for one measure: [good] and [fair] are inclusive
 * ranges of the judged value (an open end is infinite). Anything outside [fair] is "worth watching".
 */
data class WhyBands(val judge: WhyJudge, val good: ClosedFloatingPointRange<Double>, val fair: ClosedFloatingPointRange<Double>) {
    /** The verdict for a judged value: the average, its distance from normal, or the latest as a share of the average. */
    fun verdict(judged: Double): Verdict = if (judged in good) Verdict.GOOD else if (judged in fair) Verdict.FAIR else Verdict.WATCH
}

/**
 * v1.40.0 (F3): "Why does the app say this?" for every chart. The verdict limits as data, so the screen can show them
 * next to your own number, and the trend window, so the screen can say what was compared. [ChartInsight] keeps its own
 * limits as they were written; `WhyTest` checks for every measure that both give the same verdict, so a limit cannot
 * change in one place only.
 */
object Why {
    private const val INF = Double.POSITIVE_INFINITY
    private const val NEG = Double.NEGATIVE_INFINITY

    /** How many readings the trend compares on each side; null with fewer than six readings, when there is no trend. */
    fun trendWindow(readings: Int): Int? = if (readings >= 6) minOf(7, readings / 2) else null

    /** Below this change in percent a trend is "stable". */
    const val STABLE_BELOW_PCT = 5

    fun bands(metric: ChartMetric): WhyBands = when (metric) {
        ChartMetric.STEPS -> avg(10_000.0..INF, 7_000.0..INF)
        ChartMetric.SLEEP -> avg(7.0..9.0, 6.0..INF)
        ChartMetric.RESTING_HR -> avg(NEG..60.0, NEG..80.0)
        ChartMetric.BODY_BATTERY -> avg(75.0..INF, 50.0..INF)
        ChartMetric.HRV -> WhyBands(WhyJudge.LATEST_AGAINST_OWN_AVERAGE, 0.9..INF, 0.75..INF)
        ChartMetric.SPO2 -> avg(95.0..INF, 90.0..INF)
        ChartMetric.RESPIRATION -> avg(12.0..20.0, 10.0..25.0)
        ChartMetric.STRESS -> avg(NEG..25.0, NEG..50.0)
        ChartMetric.READINESS -> avg(70.0..INF, 40.0..INF)
        ChartMetric.SLEEP_SCORE -> avg(80.0..INF, 60.0..INF)
        ChartMetric.ACTIVITY_SCORE -> avg(70.0..INF, 50.0..INF)
        ChartMetric.LOWEST_HR -> avg(NEG..55.0, NEG..70.0)
        ChartMetric.TEMPERATURE -> WhyBands(WhyJudge.DISTANCE_FROM_NORMAL, 0.0..0.5, 0.0..1.0)
        ChartMetric.STRAIN -> avg(6.0..17.0, 4.0..18.5)
    }

    private fun avg(good: ClosedFloatingPointRange<Double>, fair: ClosedFloatingPointRange<Double>) = WhyBands(WhyJudge.AVERAGE, good, fair)

    /** The value the verdict of [insight] was judged on, as [bands] describes it. */
    fun judged(insight: ChartInsight): Double = when (bands(insight.metric).judge) {
        WhyJudge.AVERAGE -> insight.average
        WhyJudge.DISTANCE_FROM_NORMAL -> kotlin.math.abs(insight.average)
        WhyJudge.LATEST_AGAINST_OWN_AVERAGE -> if (insight.average == 0.0) INF else insight.latest / insight.average
    }

    /**
     * Whether the app worked the number out itself instead of showing what a device sent: only readiness for the watch
     * (and the band, which has no score of its own), from sleep, Body Battery, HRV, resting heart rate and stress.
     */
    fun madeByTheApp(metric: ChartMetric, source: InsightSource): Boolean =
        metric == ChartMetric.READINESS && (source == InsightSource.GARMIN || source == InsightSource.HUME)
}
