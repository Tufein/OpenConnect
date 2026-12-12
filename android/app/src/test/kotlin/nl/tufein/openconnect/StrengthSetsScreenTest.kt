package nl.tufein.openconnect

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import nl.tufein.openconnect.ai.ActiveAi
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.ExerciseCategory
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.StrengthSet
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
 * v1.66.0 (C8): a strength workout from a watch lists its sets like Garmin Connect: the exercise, the repetitions and
 * weight or the time, the rest after a set, and the totals above them. An activity without sets shows no card.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class StrengthSetsScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val start = Instant.parse("2026-11-30T17:00:00Z")
    private val workout = Activity(
        "watch:7", "watch", name = "Strength", sport = Sport.STRENGTH, startTime = start, durationS = 1_800.0, deviceName = "fenix 8",
        sets = listOf(
            StrengthSet(start, 45.0, reps = 10, weightKg = 62.5, exercise = ExerciseCategory.BENCH_PRESS),
            StrengthSet(start.plusSeconds(45), 90.0, rest = true),
            StrengthSet(start.plusSeconds(135), 60.0, exercise = ExerciseCategory.PLANK),
            StrengthSet(start.plusSeconds(195), 30.0, reps = 15, exercise = ExerciseCategory.PUSH_UP),
            StrengthSet(start.plusSeconds(225), 40.0, reps = 8, weightKg = 20.0),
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
    fun theSetsAreListedWithTheirRestsAndTotals() {
        show(workout)
        waitForText("Sets")
        waitForText("4 sets · 33 reps")
        waitForText("785 kg lifted in total")
        waitForText("Bench press")
        waitForText("10 × 62.5 kg · 0:45 · rest 1:30")
        waitForText("Plank")
        waitForText("1:00")
        waitForText("Push-up")
        waitForText("15 reps · 0:30")
        // a set the watch named no exercise for
        waitForText("Exercise")
        waitForText("8 × 20 kg · 0:40")
    }

    @Test
    fun oneSetIsSaidAsOneAndBodyweightHasNoKilos() {
        show(workout.copy(sets = listOf(StrengthSet(start, 20.0, reps = 1, exercise = ExerciseCategory.PULL_UP))))
        waitForText("1 set · 1 rep")
        waitForText("Pull-up")
        assertFalse(hasText("lifted in total", substring = true), "no total of kilos without weights")
    }

    @Test
    fun anActivityWithoutSetsHasNoCard() {
        show(workout.copy(sets = emptyList()))
        // the AI report comes after the card's place, so the list has passed it
        waitForText("AI report")
        rule.waitForIdle()
        assertFalse(hasText("Sets"), "no empty card")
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
