// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.Breathing
import nl.tufein.openconnect.core.HrvBand
import nl.tufein.openconnect.core.HrvPosition
import nl.tufein.openconnect.core.SignalDirection
import nl.tufein.openconnect.core.SignalTrend
import nl.tufein.openconnect.core.YearChange
import nl.tufein.openconnect.core.YearHealth
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
private fun muted(): Color = MaterialTheme.colorScheme.onSurfaceVariant

private fun signedInt(value: Int?): String = if (value == null) "–" else (if (value > 0) "+" else "") + Fmt.thousands(value)

private fun signedDecimal(value: Double?): String =
    if (value == null) "–" else String.format(Locale.getDefault(), "%+.1f", value)

/**
 * Steps, sleep and resting heart rate year after year (v1.21.0, D1), newest year first, with the change from the year before
 * under it. A figure the year has too few days for is a dash. Lives on the Health tab.
 */
@Composable
internal fun HealthYearsCard(years: List<YearHealth>, change: YearChange?) {
    FoldableCard("health-years", stringResource(R.string.years_title)) {
        if (years.isEmpty()) {
            Text(stringResource(R.string.years_none), style = MaterialTheme.typography.bodyMedium)
        } else {
            for (y in years.asReversed()) {
                Text(
                    stringResource(
                        R.string.years_row,
                        y.year,
                        y.avgSteps?.let { Fmt.thousands(it) } ?: "–",
                        y.avgSleepH?.let { Fmt.oneDecimal(it) } ?: "–",
                        y.avgRestingHr?.let { Fmt.oneDecimal(it) } ?: "–",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (change != null) {
                Text(
                    stringResource(R.string.years_change, change.to, change.from, signedInt(change.steps), signedDecimal(change.sleepH), signedDecimal(change.restingHr)),
                    style = MaterialTheme.typography.titleSmall,
                )
            } else if (years.size == 1) {
                Text(stringResource(R.string.years_one), style = MaterialTheme.typography.bodySmall, color = muted())
            }
        }
        Text(stringResource(R.string.years_note), style = MaterialTheme.typography.bodySmall, color = muted())
    }
}

private fun positionText(p: HrvPosition): Int = when (p) {
    HrvPosition.BELOW -> R.string.hrvband_below
    HrvPosition.IN -> R.string.hrvband_in
    HrvPosition.ABOVE -> R.string.hrvband_above
}

/** The last two weeks of heart-rate variability as dots over a shaded band of your own normal (v1.21.0, D2). */
@Composable
internal fun HrvBandCard(band: HrvBand) {
    val colors = MaterialTheme.colorScheme
    val metrics = OpenConnectColors.metrics
    val low = band.low.roundToInt()
    val high = band.high.roundToInt()
    val last = band.nights.last()
    val lastTint = when (last.position) {
        HrvPosition.BELOW -> colors.error
        HrvPosition.IN -> colors.primary
        HrvPosition.ABOVE -> colors.tertiary
    }
    val description = stringResource(R.string.hrvband_desc, band.nights.size, low, high)
    val bandColor = metrics.distance.copy(alpha = 0.22f)
    val lineColor = metrics.distance
    val belowColor = colors.error
    val aboveColor = colors.tertiary
    val inColor = colors.primary
    FoldableCard("health-hrv-band", stringResource(R.string.hrvband_title)) {
        Text(stringResource(R.string.hrvband_normal, low, high), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.hrvband_last, last.ms, stringResource(positionText(last.position))),
            style = MaterialTheme.typography.bodyMedium,
            color = lastTint,
        )
        Canvas(Modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = description }) {
            val values = band.nights.map { it.ms.toDouble() }
            val lo = min(values.min(), band.low)
            val hi = max(values.max(), band.high)
            val pad = max((hi - lo) * 0.12, 1.0)
            val top = hi + pad
            val bottom = lo - pad
            fun y(v: Double) = (size.height * (1.0 - (v - bottom) / (top - bottom))).toFloat()
            fun x(i: Int) = if (values.size == 1) size.width / 2f else size.width * i / (values.size - 1)
            drawRect(bandColor, Offset(0f, y(band.high)), Size(size.width, y(band.low) - y(band.high)))
            for (i in 0 until values.size - 1) drawLine(lineColor, Offset(x(i), y(values[i])), Offset(x(i + 1), y(values[i + 1])), strokeWidth = 3f)
            for ((i, night) in band.nights.withIndex()) {
                val c = when (night.position) {
                    HrvPosition.BELOW -> belowColor
                    HrvPosition.IN -> inColor
                    HrvPosition.ABOVE -> aboveColor
                }
                drawCircle(c, radius = 7f, center = Offset(x(i), y(values[i])))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(Fmt.shortDate(band.nights.first().date), style = MaterialTheme.typography.labelSmall, color = muted())
            Text(Fmt.shortDate(last.date), style = MaterialTheme.typography.labelSmall, color = muted())
        }
        Text(
            stringResource(
                R.string.hrvband_counts,
                band.nights.size,
                band.nights.count { it.position == HrvPosition.BELOW },
                band.nights.count { it.position == HrvPosition.IN },
                band.nights.count { it.position == HrvPosition.ABOVE },
            ),
            style = MaterialTheme.typography.bodySmall,
        )
        Text(stringResource(R.string.hrvband_note), style = MaterialTheme.typography.bodySmall, color = muted())
    }
}

private fun directionText(d: SignalDirection): Int = when (d) {
    SignalDirection.LOWER -> R.string.breathing_lower
    SignalDirection.STABLE -> R.string.breathing_stable
    SignalDirection.HIGHER -> R.string.breathing_higher
}

@Composable
private fun SignalLine(trend: SignalTrend?, format: Int, none: Int) {
    if (trend == null) {
        Text(stringResource(none), style = MaterialTheme.typography.bodyMedium, color = muted())
    } else {
        Text(
            stringResource(format, Fmt.oneDecimal(trend.recent), Fmt.oneDecimal(trend.normal), stringResource(directionText(trend.direction))),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Breathing rate and blood oxygen as a trend, with an honest "not enough readings" instead of a guess (v1.21.0, D6). */
@Composable
internal fun BreathingCard(b: Breathing) {
    FoldableCard("health-breathing", stringResource(R.string.breathing_title)) {
        SignalLine(b.respiration, R.string.breathing_resp, R.string.breathing_none_resp)
        SignalLine(b.spo2, R.string.breathing_spo2, R.string.breathing_none_spo2)
        b.lowestSpo2?.let { Text(stringResource(R.string.breathing_lowest, it), style = MaterialTheme.typography.bodyMedium) }
        if (b.lowDays > 0) Text(stringResource(R.string.breathing_low_days, b.lowDays), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        Text(stringResource(R.string.breathing_note), style = MaterialTheme.typography.bodySmall, color = muted())
    }
}
