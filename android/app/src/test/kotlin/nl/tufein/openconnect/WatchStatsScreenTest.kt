package nl.tufein.openconnect

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import nl.tufein.openconnect.ai.ActiveAi
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.ActivityStats
import nl.tufein.openconnect.core.Sport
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
 * v1.69.0: the stats the watch wrote for an activity, like Garmin Connect: the elapsed time when there was a pause, the
 * time in motion with its pace or speed, the best pace or top speed, the descent and the temperature at the wrist.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class WatchStatsScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val start = Instant.parse("2026-11-30T07:00:00Z")
    private val run = Activity(
        "watch:13", "watch", name = "Frosty run", sport = Sport.RUNNING, startTime = start, durationS = 1_800.0, distanceM = 5_000.0,
        deviceName = "fenix 8",
        stats = ActivityStats(elapsedS = 1_900.0, movingS = 1_750.0, maxSpeedMps = 5.25, descentM = 28, avgTempC = 4, minTempC = -2, maxTempC = 9),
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
    fun aRunShowsItsPausesPaceInMotionBestPaceDescentAndTemperature() {
        show(run)
        waitForText("Stats")
        waitForText("Elapsed time")
        waitForText("31:40")
        waitForText("Moving time")
        waitForText("29:10")
        // 1750 s over 5 km
        waitForText("Moving pace")
        waitForText("5:50 /km")
        // 1000 m at 5.25 m/s
        waitForText("Best pace")
        waitForText("3:10 /km")
        waitForText("Descent")
        waitForText("28 m")
        waitForText("Average temperature")
        waitForText("4 °C")
        waitForText("Lowest and highest temperature")
        waitForText("-2 °C – 9 °C")
        waitForText("at your wrist", substring = true)
    }

    @Test
    fun aRideWithoutAPauseShowsSpeedsAndNoElapsedTime() {
        show(
            run.copy(
                sport = Sport.CYCLING, name = "Ride", durationS = 3_600.0, distanceM = 30_000.0,
                stats = ActivityStats(elapsedS = 3_600.0, movingS = 3_500.0, maxSpeedMps = 15.0),
            ),
        )
        waitForText("Moving time")
        waitForText("58:20")
        // 30 km in 3500 s, and 15 m/s
        waitForText("Moving speed")
        waitForText("30.9 km/h")
        waitForText("Top speed")
        waitForText("54.0 km/h")
        assertFalse(hasText("Elapsed time"), "no pause, so the elapsed time is the duration above")
        assertFalse(hasText("Best pace"), "a ride has a speed, not a pace")
        assertFalse(hasText("Average temperature"))
    }

    @Test
    fun anActivityWithoutStatsHasNoCard() {
        show(run.copy(stats = null))
        // the AI report comes after the card's place, so the list has passed it
        waitForText("AI report")
        rule.waitForIdle()
        assertFalse(hasText("Stats"), "no empty card")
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
