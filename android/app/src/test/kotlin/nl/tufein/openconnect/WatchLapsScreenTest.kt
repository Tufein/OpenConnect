package nl.tufein.openconnect

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import nl.tufein.openconnect.ai.ActiveAi
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.LapIntensity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.SwimLength
import nl.tufein.openconnect.core.SwimStroke
import nl.tufein.openconnect.core.WatchLap
import nl.tufein.openconnect.ui.ActivityDetailScreen
import nl.tufein.openconnect.ui.DetailState
import nl.tufein.openconnect.ui.OpenConnectTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.assertFalse

/**
 * v1.68.0: the laps the watch recorded, like Garmin Connect's lap list: distance and time, then pace (or speed for a
 * ride), heart rate, power and climb. A workout's laps say what each step was; plain laps do not repeat "Active". One lap
 * (the whole activity) and a pool swim (its lengths card says more) show no laps card.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class WatchLapsScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val start = Instant.parse("2026-11-30T19:00:00Z")
    private fun at(s: Long) = start.plusSeconds(s)
    private val run = Activity(
        "watch:11", "watch", name = "Morning run", sport = Sport.RUNNING, startTime = start, durationS = 740.0, distanceM = 2_470.0,
        deviceName = "fenix 8",
        laps = listOf(
            WatchLap(start, 300.0, 1_000.0, avgHr = 150, ascentM = 7, intensity = LapIntensity.ACTIVE),
            WatchLap(at(300), 290.0, 1_000.0, avgHr = 155, intensity = LapIntensity.ACTIVE),
            WatchLap(at(590), 150.0, 470.0, avgHr = 158),
        ),
    )
    private val ride = Activity(
        "watch:12", "watch", name = "Ride with intervals", sport = Sport.CYCLING, startTime = start, durationS = 1_680.0,
        distanceM = 13_200.0, deviceName = "fenix 8",
        laps = listOf(
            WatchLap(start, 600.0, 5_000.0, avgHr = 120, avgPower = 150, intensity = LapIntensity.WARMUP),
            WatchLap(at(600), 300.0, 3_000.0, avgHr = 165, avgPower = 320, intensity = LapIntensity.INTERVAL),
            WatchLap(at(900), 180.0, 1_200.0, avgHr = 140, intensity = LapIntensity.RECOVERY),
            WatchLap(at(1_080), 600.0, 4_000.0, avgHr = 125, intensity = LapIntensity.COOLDOWN),
        ),
    )

    private fun show(activity: Activity) {
        rule.setContent {
            OpenConnectTheme {
                ActivityDetailScreen(
                    DetailState(loaded = true, activity = activity), busy = false, active = ActiveAi.TEMPLATE,
                    onBack = {}, onGenerate = {}, onExport = {}, onDelete = {}, onEdit = { _, _, _ -> },
                )
            }
        }
    }

    @Test
    fun aRunListsItsLapsWithPaceAndHeartRate() {
        show(run)
        waitForText("Laps")
        waitForText("3 laps as your watch recorded them")
        waitForText("1.00 km · 5:00")
        waitForText("5:00 /km · 150 bpm · +7 m")
        waitForText("1.00 km · 4:50")
        waitForText("4:50 /km · 155 bpm")
        // 150 s over 470 m
        waitForText("0.47 km · 2:30")
        waitForText("5:19 /km · 158 bpm")
        waitForText("A lap ends where", substring = true)
        assertFalse(hasText("Active"), "plain laps do not say active on every line")
    }

    @Test
    fun aWorkoutRideSaysWhatEachStepWasWithSpeedAndPower() {
        show(ride)
        waitForText("4 laps as your watch recorded them")
        waitForText("Warm-up · 5.00 km · 10:00")
        waitForText("30.0 km/h · 120 bpm · 150 W")
        waitForText("Interval · 3.00 km · 5:00")
        waitForText("36.0 km/h · 165 bpm · 320 W")
        waitForText("Recovery · 1.20 km · 3:00")
        waitForText("Cool-down · 4.00 km · 10:00")
        waitForText("24.0 km/h · 125 bpm")
    }

    @Test
    fun oneLapIsTheWholeActivityAndHasNoCard() {
        show(run.copy(laps = run.laps.take(1)))
        // the AI report comes after the card's place, so the list has passed it
        waitForText("AI report")
        rule.waitForIdle()
        assertFalse(hasText("Laps"), "no card for one lap")
    }

    @Test
    fun aPoolSwimShowsItsLengthsInsteadOfLaps() {
        val swim = run.copy(
            sport = Sport.SWIMMING, poolLengthM = 25.0,
            lengths = listOf(SwimLength(start, 30.0, strokes = 15, stroke = SwimStroke.FREESTYLE), SwimLength(at(30), 31.0, strokes = 16, stroke = SwimStroke.FREESTYLE)),
        )
        show(swim)
        waitForText("Lengths")
        waitForText("AI report")
        rule.waitForIdle()
        assertFalse(hasText("Laps"), "the lengths card says more than the laps")
    }

    private fun hasText(text: String, substring: Boolean = false): Boolean =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun waitForText(text: String, substring: Boolean = false) {
        if (!hasText(text, substring)) {
            val scrollers = rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes()
            if (scrollers.isNotEmpty()) runCatching { rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTextMatcher(text, substring)) }.onFailure { }
        }
        rule.waitUntil(10_000) { hasText(text, substring) }
    }
}
