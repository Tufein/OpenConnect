package nl.tufein.openconnect.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.ChartInsight
import nl.tufein.openconnect.core.ChartMetric
import nl.tufein.openconnect.core.InsightSource
import nl.tufein.openconnect.core.ReadinessCalculator
import nl.tufein.openconnect.core.ReadinessPart
import nl.tufein.openconnect.core.Verdict
import nl.tufein.openconnect.core.Why
import nl.tufein.openconnect.core.WhyJudge
import java.util.Locale
import kotlin.math.roundToInt

/** The tag of the why button. [cardKey] keeps two cards for the same metric from sharing one tag; it is empty by default
 * so the reading under a chart keeps the tag it has always had. */
fun whyTag(metric: ChartMetric, cardKey: String? = null): String =
    "why-${metric.name.lowercase()}" + if (cardKey.isNullOrEmpty()) "" else "-$cardKey"

/**
 * v1.40.0 (F3): "Why does the app say this?" under every chart's reading. Folded by default; open it shows where the
 * number comes from (a device, as it came in, or the app's own estimate), the limits behind the verdict next to your
 * own number, which days it was worked out from, and what the trend compares. Every line comes from the same
 * [ChartInsight] the reading above was made of, so the two cannot disagree. On a card instead of under a chart, pass a
 * [cardKey] so a second card for the same metric gets its own tag.
 */
@Composable
fun WhyFold(insight: ChartInsight, metric: ChartMetric, source: InsightSource, cardKey: String? = null) {
    var open by rememberSaveable(metric, source, cardKey) { mutableStateOf(false) }
    val tag = whyTag(metric, cardKey)
    QuietButton(onClick = { open = !open }, modifier = Modifier.testTag(tag)) {
        Text(stringResource(if (open) R.string.why_hide else R.string.why_show), style = MaterialTheme.typography.labelLarge)
    }
    if (!open) return
    val locale = currentLocale()
    Column(Modifier.fillMaxWidth().testTag(tag + "-open"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (line in whyLines(insight, metric, source, locale)) {
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun whyLines(insight: ChartInsight, metric: ChartMetric, source: InsightSource, locale: Locale): List<String> {
    val bands = Why.bands(metric)
    val verdict = stringResource(
        when (insight.verdict) {
            Verdict.GOOD -> R.string.insight_good
            Verdict.FAIR -> R.string.insight_fair
            Verdict.WATCH -> R.string.insight_watch
        },
    )
    val basis = when {
        Why.madeByTheApp(metric, source) -> stringResource(
            R.string.why_basis_app,
            ReadinessPart.SLEEP.weight, ReadinessPart.BODY_BATTERY.weight, ReadinessPart.HRV.weight,
            ReadinessPart.RESTING_HR.weight, ReadinessPart.STRESS.weight, ReadinessCalculator.BASELINE_DAYS,
        )
        source == InsightSource.GARMIN -> stringResource(R.string.why_basis_watch)
        else -> stringResource(R.string.why_basis_device, stringResource(sourceName(source)))
    }
    val v = { x: Double -> insightValue(metric, x, locale) }
    @Composable
    fun range(r: ClosedFloatingPointRange<Double>): String = when {
        // The distance from normal starts at zero, so "0 to 0.5" reads better as "at most 0.5".
        !r.start.isFinite() || (bands.judge == WhyJudge.DISTANCE_FROM_NORMAL && r.start == 0.0) -> stringResource(R.string.why_at_most, distance(metric, r.endInclusive, locale, bands.judge))
        !r.endInclusive.isFinite() -> stringResource(R.string.why_at_least, v(r.start))
        else -> stringResource(R.string.why_between, v(r.start), v(r.endInclusive))
    }
    val rule = when (bands.judge) {
        WhyJudge.AVERAGE -> stringResource(R.string.why_rule_average, v(insight.average), verdict, range(bands.good), range(bands.fair))
        WhyJudge.DISTANCE_FROM_NORMAL -> stringResource(R.string.why_rule_distance, v(insight.average), verdict, range(bands.good), range(bands.fair))
        WhyJudge.LATEST_AGAINST_OWN_AVERAGE -> stringResource(
            R.string.why_rule_own,
            v(insight.latest),
            v(insight.average),
            verdict,
            (bands.good.start * 100).roundToInt(),
            (bands.fair.start * 100).roundToInt(),
        )
    }
    val numbers = pluralStringResource(
        R.plurals.why_numbers,
        insight.daysWithData,
        insight.daysWithData,
        Fmt.shortDate(insight.firstDate, locale),
        Fmt.shortDate(insight.latestDate, locale),
        v(insight.latest),
    )
    val trend = Why.trendWindow(insight.daysWithData)?.takeIf { insight.trend != null }?.let {
        stringResource(R.string.why_trend, it, Why.STABLE_BELOW_PCT)
    }
    return listOfNotNull(basis, rule, numbers, trend)
}

/** A temperature limit is a distance either way, so it is written without a sign ("0.5 °C", not "+0.5 °C"). */
private fun distance(metric: ChartMetric, x: Double, locale: Locale, judge: WhyJudge): String =
    if (judge == WhyJudge.DISTANCE_FROM_NORMAL) String.format(locale, "%.1f °C", x) else insightValue(metric, x, locale)
