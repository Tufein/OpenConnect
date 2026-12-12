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
import androidx.compose.runtime.mutableStateOf
import nl.tufein.openconnect.core.JournalBook
import nl.tufein.openconnect.core.JournalTag
import nl.tufein.openconnect.core.PlanAdaptation
import nl.tufein.openconnect.core.PlanConfig
import nl.tufein.openconnect.core.PlanGoal
import nl.tufein.openconnect.core.TrainingPlans
import nl.tufein.openconnect.ui.JournalCard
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
import kotlin.test.assertTrue

/** v1.26.0 (D4): ill or injured in the journal, and what the plan says about a week that was missed that way. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class UnwellScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val today = LocalDate.now(ZoneOffset.UTC)

    private fun planState(journal: JournalBook): PlanState {
        val config = PlanConfig(
            PlanGoal.TEN_K,
            runsPerWeek = 3,
            weeks = 8,
            start = TrainingPlans.mondayOf(today.minusWeeks(1)).toString(),
            baselineKm = 30.0,
        )
        val plan = TrainingPlans.build(config)
        val progress = TrainingPlans.progress(plan, emptyList(), today)
        val assessment = PlanAdaptation.assess(plan, progress.weeks, journal)
        val proposal = PlanAdaptation.propose(plan, assessment, emptyList(), today)
        return PlanState(loaded = true, plan = plan, progress = progress, assessment = assessment, proposal = proposal, proposalActionId = "token", today = today)
    }

    private fun show(state: PlanState) {
        rule.setContent {
            OpenConnectTheme {
                PlanContent(
                    state = state,
                    onCreate = { _, _, _ -> },
                    onDelete = {},
                    onRace = {},
                    onSendWorkouts = {},
                    onSaveWorkout = {},
                    onDeleteWorkout = {},
                    contentPadding = PaddingValues(),
                )
            }
        }
    }

    private fun unwellWeek(): JournalBook {
        val firstMonday = TrainingPlans.mondayOf(today.minusWeeks(1))
        return (0L until 3L).fold(JournalBook()) { book, day -> book.toggle(firstMonday.plusDays(day), if (day == 1L) JournalTag.INJURED else JournalTag.ILL) }
    }

    @Test
    fun aWeekMissedWhileUnwellIsExcusedAndBringsNoProposal() {
        val state = planState(unwellWeek())
        assertEquals(1, state.assessment.excused.size, "the first week is excused")
        assertTrue(state.proposal == null)
        show(state)
        scrollToText("Week 1 excused: 3 days ill or injured")
        scrollToText("A week you were ill or injured is not held against the plan", substring = true)
        assertFalse(hasText("Missed week 1"), "not called missed")
        assertEquals(0, rule.onAllNodesWithText("Apply").fetchSemanticsNodes().size)
    }

    @Test
    fun theSameWeekWithoutTheJournalIsMissedAndProposesAChange() {
        val state = planState(JournalBook())
        assertTrue(state.assessment.excused.isEmpty())
        show(state)
        scrollToText("Missed week 1")
        scrollToText("Apply")
    }

    @Test
    fun theJournalOffersInjuredNextToIllAndTogglesIt() {
        val book = mutableStateOf(JournalBook())
        var toggled: JournalTag? = null
        rule.setContent {
            OpenConnectTheme {
                JournalCard(book.value, today, onToggle = { _, tag -> toggled = tag; book.value = book.value.toggle(today, tag) })
            }
        }
        assertTrue(hasText("Feeling ill"))
        assertTrue(hasText("Injured"))
        rule.onNodeWithText("Injured").performClick()
        assertEquals(JournalTag.INJURED, toggled)
        assertTrue(book.value.unwell(today))
    }

    private fun hasText(text: String, substring: Boolean = false): Boolean =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun scrollToText(text: String, substring: Boolean = false) {
        if (!hasText(text, substring)) {
            rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTextMatcher(text, substring))
        }
        assertTrue(hasText(text, substring), "\"$text\" is on the screen")
        rule.onNodeWithText(text, substring = substring).performScrollTo()
    }
}
