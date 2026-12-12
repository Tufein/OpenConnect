package nl.tufein.openconnect

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import nl.tufein.openconnect.core.PlanAdaptation
import nl.tufein.openconnect.core.PlanConfig
import nl.tufein.openconnect.core.PlanGoal
import nl.tufein.openconnect.core.TrainingPlans
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.PlanContent
import nl.tufein.openconnect.ui.PlanState
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * v1.24.0 (G6): after a missed week the plan's proposal is asked as "CONTINUE?" in the Retro style. It is the same
 * proposal with the same two choices, so Apply and Not now still send the same action token; only the asking is playful.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class RetroContinueScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private var applied: String? = null
    private var dismissed: String? = null

    private fun show(style: String) {
        rule.setContent {
            OpenConnectTheme(style = style) {
                PlanContent(
                    state = proposalState(),
                    onCreate = { _, _, _ -> },
                    onDelete = {},
                    onRace = {},
                    onSendWorkouts = {},
                    onSaveWorkout = {},
                    onDeleteWorkout = {},
                    contentPadding = PaddingValues(),
                    onApplyPlanChange = { applied = it },
                    onDismissPlanChange = { dismissed = it },
                )
            }
        }
    }

    @Test
    fun theRetroStyleAsksContinueAndNamesBothWeeks() {
        show("retro")
        scrollToText("CONTINUE?")
        scrollToText("was missed. Play it again in week", substring = true)
        // The plain proposal is still there below the question.
        scrollToText("Apply")
        scrollToText("Not now")
    }

    @Test
    fun applySendsTheProposalsTokenAndNothingElse() {
        show("retro")
        scrollToText("CONTINUE?")
        clickText("Apply")
        assertEquals("ui-action-token", applied)
        assertEquals(null, dismissed)
    }

    @Test
    fun notNowSendsTheDismissalAndNothingElse() {
        show("retro")
        scrollToText("CONTINUE?")
        clickText("Not now")
        assertEquals("ui-action-token", dismissed)
        assertEquals(null, applied)
    }

    @Test
    fun theDefaultStyleKeepsTheQuietCard() {
        show("editorial")
        scrollToText("Apply")
        assertFalse(hasText("CONTINUE?", substring = false), "no arcade question outside the Retro style")
        assertFalse(hasText("was missed. Play it again", substring = true))
    }

    @Test
    fun theCleanStyleKeepsTheQuietCardToo() {
        show("clean")
        scrollToText("Apply")
        assertFalse(hasText("CONTINUE?", substring = false))
    }

    private fun proposalState(): PlanState {
        val today = LocalDate.now(ZoneOffset.UTC)
        val config = PlanConfig(
            PlanGoal.TEN_K,
            runsPerWeek = 3,
            weeks = 8,
            start = TrainingPlans.mondayOf(today.minusWeeks(1)).toString(),
            baselineKm = 30.0,
        )
        val plan = TrainingPlans.build(config)
        val progress = TrainingPlans.progress(plan, emptyList(), today)
        val assessment = PlanAdaptation.assess(plan, progress.weeks)
        val proposal = requireNotNull(PlanAdaptation.propose(plan, assessment, emptyList(), today))
        return PlanState(
            loaded = true,
            plan = plan,
            progress = progress,
            assessment = assessment,
            proposal = proposal,
            proposalActionId = "ui-action-token",
            today = today,
        )
    }

    private fun hasText(text: String, substring: Boolean = false): Boolean =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun scrollToText(text: String, substring: Boolean = false) {
        if (!hasText(text, substring)) {
            rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTextMatcher(text, substring))
        }
    }

    private fun clickText(text: String) {
        scrollToText(text)
        rule.onNodeWithText(text).performScrollTo().performClick()
    }
}
