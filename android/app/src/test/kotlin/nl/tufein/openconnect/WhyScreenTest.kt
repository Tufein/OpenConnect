package nl.tufein.openconnect

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import nl.tufein.openconnect.core.ChartInsight
import nl.tufein.openconnect.core.ChartMetric
import nl.tufein.openconnect.core.InsightSource
import nl.tufein.openconnect.ui.InsightCaption
import nl.tufein.openconnect.ui.MetricTile
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.ScoreTile
import nl.tufein.openconnect.ui.StatTile
import nl.tufein.openconnect.ui.WhyFold
import nl.tufein.openconnect.ui.whyTag
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/** v1.40.0 (F3): every chart reading can say why: the source, the limits next to your number, the days and the trend. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class WhyScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val start = LocalDate.parse("2026-11-01")

    private fun insight(metric: ChartMetric, values: List<Double>) =
        assertNotNull(ChartInsight.of(metric, values.mapIndexed { i, v -> start.plusDays(i.toLong()) to v }))

    private fun has(text: String, substring: Boolean = true) =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun hasTag(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    /** Any why-button, including one on a card, so a tile without one can be checked as a group. */
    private val whyButtons = SemanticsMatcher("a why-button") { node ->
        node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("why-") == true
    }

    /** The same slot the screens pass to a tile: a folded [WhyFold] built from a real dated series. */
    private fun explanation(metric: ChartMetric, values: List<Double>, cardKey: String? = null): @Composable () -> Unit {
        val insight = insight(metric, values)
        val content: @Composable () -> Unit = { WhyFold(insight, metric, InsightSource.GARMIN, cardKey) }
        return content
    }

    private fun openTag(tag: String) {
        rule.waitUntil(10_000) { hasTag(tag) }
        rule.onNodeWithTag(tag).performClick()
        rule.waitUntil(10_000) { hasTag(tag + "-open") }
    }

    private fun open(metric: ChartMetric, source: InsightSource, values: List<Double>) {
        rule.setContent { OpenConnectTheme { Column(Modifier.verticalScroll(rememberScrollState())) { InsightCaption(insight(metric, values), metric, source = source) } } }
        rule.waitUntil(10_000) { has("Why does the app say this?") }
        openTag(whyTag(metric))
    }

    /** One chartless tile as it is wired on Home or Health: a metric, its card key and the tile that explains it. */
    private data class ChartlessTile(
        val metric: ChartMetric,
        val cardKey: String?,
        val values: List<Double>,
        val content: @Composable (Modifier, @Composable () -> Unit) -> Unit,
    )

    @Test
    fun restingHeartRateShowsTheLimitsNextToYourAverageTheDaysAndTheTrend() {
        open(ChartMetric.RESTING_HR, InsightSource.GARMIN, List(14) { 50.0 + it % 7 })
        rule.waitUntil(10_000) { has("In a good range, because your average is 53 bpm. In a good range: 60 bpm or lower. Fair: 80 bpm or lower.") }
        rule.waitUntil(10_000) { has("your watch, your Garmin account, Health Connect or an imported file") }
        rule.waitUntil(10_000) { has("Worked out from 14 days with a value") }
        rule.waitUntil(10_000) { has("The latest: 56 bpm.") }
        rule.waitUntil(10_000) { has("the last 7 readings with the 7 before; a change under 5% is stable.") }
        rule.onNodeWithTag(whyTag(ChartMetric.RESTING_HR)).performClick()
        rule.waitUntil(10_000) { !hasTag(whyTag(ChartMetric.RESTING_HR) + "-open") }
    }

    @Test
    fun readinessForTheWatchIsTheAppsOwnEstimateAndForTheRingTheRingsScore() {
        open(ChartMetric.READINESS, InsightSource.GARMIN, listOf(80.0, 82.0, 78.0))
        rule.waitUntil(10_000) { has("the app works this out itself, from sleep (35%), Body Battery (25%), HRV (15%)") }
        rule.waitUntil(10_000) { has("own normal of the last 28 days") }
        rule.waitUntil(10_000) { has("Worked out from 3 days") }
        // Three readings make no trend, so there is no trend line.
        rule.waitUntil(10_000) { !has("The trend compares") }
    }

    @Test
    fun aRingScoreTemperatureAndHrvSayWhatTheyAreJudgedOn() {
        val which = mutableStateOf(ChartMetric.TEMPERATURE)
        rule.setContent {
            OpenConnectTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    InsightCaption(insight(ChartMetric.TEMPERATURE, listOf(-0.2, 0.1, -0.3)), ChartMetric.TEMPERATURE, source = InsightSource.OURA)
                    InsightCaption(insight(ChartMetric.HRV, listOf(50.0, 50.0, 50.0, 30.0)), ChartMetric.HRV, source = InsightSource.OURA)
                    InsightCaption(insight(ChartMetric.READINESS, listOf(70.0)), ChartMetric.READINESS, source = InsightSource.OURA)
                }
            }
        }
        rule.waitUntil(10_000) { hasTag(whyTag(which.value)) }
        rule.onNodeWithTag(whyTag(ChartMetric.TEMPERATURE)).performClick()
        rule.onNodeWithTag(whyTag(ChartMetric.HRV)).performClick()
        rule.onNodeWithTag(whyTag(ChartMetric.READINESS)).performClick()
        rule.waitUntil(10_000) { has("In a good range: 0.5 °C or lower either way. Fair: 1.0 °C or lower.") }
        rule.waitUntil(10_000) { has("your latest value (30 ms) is held against your own average (45 ms). In a good range from 90% of it, fair from 75%.") }
        rule.waitUntil(10_000) { has("Where it comes from: Oura, as it came in.") }
        rule.waitUntil(10_000) { has("Worked out from 1 day with a value") }
    }

    @Test
    fun everyMeasureForEverySourceHasAnExplanation() {
        val pairs = InsightSource.entries.flatMap { s -> s.metrics.map { it to s } }.distinctBy { it.first } +
            (ChartMetric.entries - InsightSource.entries.flatMap { it.metrics }.toSet()).map { it to InsightSource.GARMIN }
        val index = mutableStateOf(0)
        rule.setContent {
            val (metric, source) = pairs[index.value]
            OpenConnectTheme { Column(Modifier.verticalScroll(rememberScrollState())) { InsightCaption(insight(metric, List(8) { 10.0 + it }), metric, source = source) } }
        }
        for (i in pairs.indices) {
            index.value = i
            val metric = pairs[i].first
            rule.waitUntil(10_000) { hasTag(whyTag(metric)) }
            rule.onNodeWithTag(whyTag(metric)).performClick()
            rule.waitUntil(10_000) { hasTag(whyTag(metric) + "-open") && has("Where it comes from") && has("Worked out from 8 days") }
        }
    }

    /** v2.0.0 (F3): the chartless Home and Health tiles get the same explanation as the charts, keyed per card so a
     * score ring and its chart can sit on one screen without sharing a tag. Also checks a tile with no metric stays quiet. */
    @Test
    fun chartlessTilesExplainThemselvesFromTheirOwnDatedSeries() {
        val captionValues = List(8) { 72.0 + it }
        val cases = listOf(
            // Home's four health signals.
            ChartlessTile(ChartMetric.RESTING_HR, "home-resting-hr", List(8) { 50.0 + it }) { m, e ->
                MetricTile("Resting heart rate", "52", Color(0xFFFF8A4D), m, "bpm", explanation = e)
            },
            ChartlessTile(ChartMetric.BODY_BATTERY, "home-battery", List(8) { 60.0 + it }) { m, e ->
                MetricTile("Body Battery", "67", Color(0xFF4DA8FF), m, explanation = e)
            },
            ChartlessTile(ChartMetric.STRESS, "home-stress", List(8) { 30.0 - it }) { m, e ->
                MetricTile("Stress", "23", Color(0xFF2FC4F0), m, explanation = e)
            },
            ChartlessTile(ChartMetric.SLEEP, "home-sleep", List(8) { 7.0 + it / 10.0 }) { m, e ->
                MetricTile("Sleep", "7h 30", Color(0xFFA58BFF), m, "h", explanation = e)
            },
            ChartlessTile(ChartMetric.STEPS, "home-avg-steps", List(8) { 8_000.0 + it * 100 }) { m, e ->
                StatTile("Average steps", "8,350", m, color = Color(0xFF2FD18B), explanation = e)
            },
            // Health's score rings, each with its own dated series.
            ChartlessTile(ChartMetric.READINESS, "health-score-readiness", List(8) { 70.0 + it }) { m, e ->
                ScoreTile("Readiness", 77, Color(0xFF2FD18B), m, explanation = e)
            },
            ChartlessTile(ChartMetric.SLEEP_SCORE, "health-score-sleep", List(8) { 80.0 + it }) { m, e ->
                ScoreTile("Sleep score", 87, Color(0xFFA58BFF), m, explanation = e)
            },
            ChartlessTile(ChartMetric.BODY_BATTERY, "health-score-battery", List(8) { 60.0 + it }) { m, e ->
                ScoreTile("Body Battery", 67, Color(0xFF4DA8FF), m, explanation = e)
            },
            ChartlessTile(ChartMetric.STRESS, "health-score-stress", List(8) { 30.0 - it }) { m, e ->
                ScoreTile("Stress", 23, Color(0xFF2FC4F0), m, explanation = e)
            },
            // The chart on Health keeps the old tag, next to the score ring for the same metric.
            ChartlessTile(ChartMetric.READINESS, null, captionValues) { _, _ ->
                InsightCaption(insight(ChartMetric.READINESS, captionValues), ChartMetric.READINESS)
            },
        )
        // One card in composition at a time, switched through state: this test checks each tile's explanation wiring,
        // not how ten folded explanations behave together in a long scroll column.
        val index = mutableStateOf(0)
        rule.setContent {
            val case = cases[index.value]
            OpenConnectTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    case.content(Modifier, explanation(case.metric, case.values, case.cardKey))
                }
            }
        }
        for (i in cases.indices) {
            index.value = i
            val case = cases[i]
            val tag = whyTag(case.metric, case.cardKey)
            openTag(tag)
            rule.waitUntil(10_000) { has("Where it comes from") && has("Worked out from 8 days") }
            rule.onNodeWithTag(tag).performClick()
            rule.waitUntil(10_000) { !hasTag(tag + "-open") }
        }
    }

    @Test
    fun aNonMetricTileHasNoWhyButton() {
        rule.setContent {
            OpenConnectTheme { Column { StatTile("Distance", "12.4 km", unit = "km") } }
        }
        rule.waitUntil(10_000) { has("Distance") }
        assertFalse(rule.onAllNodes(whyButtons).fetchSemanticsNodes().isNotEmpty(), "a distance card has no dated metric series")
    }
}
