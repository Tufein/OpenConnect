package nl.tufein.openconnect

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import nl.tufein.openconnect.ai.ActiveAi
import nl.tufein.openconnect.core.Activity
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
 * v1.65.0 (B2): an activity from a watch shows the Training Effect the watch worked out (aerobic and anaerobic, in
 * Garmin's words), its exercise load, and the effort and feel the person answered on the watch; an activity without them
 * shows no card.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class TrainingEffectScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val run = Activity(
        "watch:1", "watch", name = "Running", sport = Sport.RUNNING, startTime = Instant.parse("2026-11-29T07:30:00Z"),
        durationS = 2_700.0, distanceM = 9_000.0, deviceName = "fenix 8",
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
    fun theWatchsTrainingEffectEffortAndFeelAreShownInGarminsWords() {
        show(run.copy(aerobicEffect = 3.2, anaerobicEffect = 1.1, perceivedEffort = 7, feel = 75, trainingLoad = 143.6))
        waitForText("Training Effect")
        waitForText("Aerobic: 3.2 · Improving")
        waitForText("Anaerobic: 1.1 · Minor benefit")
        waitForText("Exercise load: 144")
        waitForText("How hard it felt: 7 of 10, hard")
        waitForText("How you felt: strong")
        waitForText("Your watch’s own estimate", substring = true)
        waitForText("oxygen debt (EPOC)", substring = true)
    }

    @Test
    fun onlyWhatTheWatchHadIsShown() {
        show(run.copy(perceivedEffort = 3, feel = 0))
        waitForText("How hard it felt: 3 of 10, light")
        waitForText("How you felt: very weak")
        assertFalse(hasText("Aerobic:", substring = true), "no Training Effect line without a value")
        assertFalse(hasText("Your watch’s own estimate", substring = true), "the note explains the Training Effect only")
        assertFalse(hasText("Exercise load", substring = true), "no load line without a load")
    }

    @Test
    fun anActivityWithoutThemHasNoCard() {
        show(run)
        // the AI report comes after the card's place, so the list has passed it
        waitForText("AI report")
        rule.waitForIdle()
        assertFalse(hasText("Training Effect"), "no empty card")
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
