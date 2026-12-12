package nl.tufein.openconnect

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import nl.tufein.openconnect.ai.ActiveAi
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.SwimLength
import nl.tufein.openconnect.core.SwimStroke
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
 * v1.67.0 (C7): a pool swim from a watch lists its lengths like Garmin Connect: the totals with SWOLF, strokes per length
 * and pace per 100 m, and per interval between two rests the stroke, the lengths, the distance, the time and the rest.
 * An activity without lengths shows no card.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class SwimLengthsScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val start = Instant.parse("2026-11-30T18:00:00Z")
    private fun at(s: Long) = start.plusSeconds(s)
    private val swim = Activity(
        "watch:9", "watch", name = "Pool swim", sport = Sport.SWIMMING, startTime = start, durationS = 243.0, distanceM = 125.0,
        deviceName = "fenix 8", poolLengthM = 25.0,
        lengths = listOf(
            SwimLength(start, 30.0, strokes = 16, stroke = SwimStroke.FREESTYLE),
            SwimLength(at(30), 32.0, strokes = 18, stroke = SwimStroke.FREESTYLE),
            SwimLength(at(62), 20.0, rest = true),
            SwimLength(at(82), 40.0, strokes = 12, stroke = SwimStroke.BREASTSTROKE),
            SwimLength(at(122), 42.0, strokes = 14, stroke = SwimStroke.BREASTSTROKE),
            SwimLength(at(164), 30.0, rest = true),
            SwimLength(at(194), 49.0, stroke = SwimStroke.DRILL),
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
    fun theLengthsAreListedPerIntervalWithTheTotals() {
        show(swim)
        waitForText("Lengths")
        waitForText("5 lengths · 25 m pool")
        // (30+16 + 32+18 + 40+12 + 42+14) / 4, the drill length has no strokes; 193 s over 125 m
        waitForText("SWOLF 51 · 15 strokes per length · 2:34 per 100 m · rest 0:50")
        waitForText("Freestyle")
        waitForText("2 lengths · 50 m · 1:02 · SWOLF 48 · rest 0:20")
        waitForText("Breaststroke")
        waitForText("2 lengths · 50 m · 1:22 · SWOLF 54 · rest 0:30")
        waitForText("Drill")
        waitForText("1 length · 25 m · 0:49")
        waitForText("SWOLF is the seconds", substring = true)
    }

    @Test
    fun oneLengthWithoutAPoolOrAStrokeHasNoDistance() {
        show(swim.copy(poolLengthM = null, lengths = listOf(SwimLength(start, 30.0, strokes = 15))))
        waitForText("1 length")
        waitForText("SWOLF 45 · 15 strokes per length")
        waitForText("Swim")
        waitForText("1 length · 0:30 · SWOLF 45")
        assertFalse(hasText("pool", substring = true), "no pool length was set")
        assertFalse(hasText("per 100 m", substring = true), "no pace without a distance")
    }

    @Test
    fun anActivityWithoutLengthsHasNoCard() {
        show(swim.copy(lengths = emptyList()))
        // the AI report comes after the card's place, so the list has passed it
        waitForText("AI report")
        rule.waitForIdle()
        assertFalse(hasText("Lengths"), "no empty card")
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
