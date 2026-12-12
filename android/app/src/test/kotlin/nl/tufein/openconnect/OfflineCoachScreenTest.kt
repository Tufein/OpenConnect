package nl.tufein.openconnect

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import nl.tufein.openconnect.ai.ActiveAi
import nl.tufein.openconnect.ai.CoachMessage
import nl.tufein.openconnect.ai.CoachUi
import nl.tufein.openconnect.core.AdviceLevel
import nl.tufein.openconnect.core.AdviceLimit
import nl.tufein.openconnect.core.BodyWarning
import nl.tufein.openconnect.core.GoalProgress
import nl.tufein.openconnect.core.LoadStatus
import nl.tufein.openconnect.core.OfflineCoach
import nl.tufein.openconnect.core.PlanConfig
import nl.tufein.openconnect.core.PlanGoal
import nl.tufein.openconnect.core.PlanProgress
import nl.tufein.openconnect.core.RampLevel
import nl.tufein.openconnect.core.RampRate
import nl.tufein.openconnect.core.TodayAdvice
import nl.tufein.openconnect.core.TrainingLoad
import nl.tufein.openconnect.core.TrainingPlans
import nl.tufein.openconnect.core.TrainingState
import nl.tufein.openconnect.core.TrainingStatus
import nl.tufein.openconnect.core.Vo2Trend
import nl.tufein.openconnect.core.WarningLevel
import nl.tufein.openconnect.core.WeekState
import nl.tufein.openconnect.core.WeeklyGoalProgress
import nl.tufein.openconnect.core.reports.CoachDisclosure
import nl.tufein.openconnect.core.reports.CoachFacts
import nl.tufein.openconnect.core.reports.CoachProposalFacts
import nl.tufein.openconnect.core.reports.CoachWeekFacts
import nl.tufein.openconnect.core.reports.TokenUsage
import nl.tufein.openconnect.ui.CoachContent
import nl.tufein.openconnect.ui.OpenConnectTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * v1.22.0 (F1, F2): the coach without an AI shows notes with their sources when there is no key, and with a key the
 * folded "What goes to the AI?" card shows the text the next question sends.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class OfflineCoachScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val facts = CoachFacts(
        weeks = listOf(CoachWeekFacts(3, 30.0, 24.1, "behind")),
        proposal = CoachProposalFacts(3, 5, listOf("easy", "long"), "Move the long run to week 5."),
    )

    private val planConfig = PlanConfig(PlanGoal.TEN_K, runsPerWeek = 3, weeks = 8, start = "2026-11-02", baselineKm = 30.0)
    private val trainingPlan = TrainingPlans.build(planConfig)

    /** The real plan seen from the middle of week 4 (the fixture pattern of OfflineCoachTest). */
    private fun planProgress(vararg doneShare: Double): PlanProgress {
        val today = trainingPlan.weeks[3].start.plusDays(2)
        val base = TrainingPlans.progress(trainingPlan, emptyList(), today)
        val weeks = base.weeks.mapIndexed { i, w ->
            if (i < doneShare.size) {
                val km = w.week.volumeKm * doneShare[i]
                // The plan's own rule: 80 percent of the planned distance is done.
                w.copy(doneKm = km, state = if (doneShare[i] >= 0.8) WeekState.DONE else WeekState.BEHIND)
            } else {
                w
            }
        }
        return base.copy(weeks = weeks)
    }

    @Test
    fun withoutAKeyTheCoachStillHasNotesAndEachSaysWhereItComesFrom() {
        val notes = OfflineCoach.review(
            load = TrainingLoad(emptyList(), 330.0, 300.0, 1.1, LoadStatus.STEADY),
            ramp = RampRate(1.6, 480.0, 300.0, RampLevel.SPIKE),
            advice = TodayAdvice(AdviceLevel.EASY, AdviceLimit.FORM),
            warning = BodyWarning(WarningLevel.MILD, 2, 4.0, null),
        )
        rule.setContent {
            OpenConnectTheme {
                CoachContent(
                    state = CoachUi(canAsk = false),
                    active = ActiveAi.TEMPLATE,
                    onAsk = {},
                    onClear = {},
                    onOpenAiSettings = {},
                    notes = notes,
                )
            }
        }
        // The old way in is still there: the card that says how to add a key.
        waitForText("The coach needs an AI", substring = true)
        scrollToText("Coach without an AI")
        waitForText("Looking back")
        scrollToText("In line with the last four weeks", substring = true)
        scrollToText("Source: your training load, this week 1.1× your average of four weeks.")
        scrollToText("A big jump in one week", substring = true)
        scrollToText("Source: your training load, this week 1.6× your usual week.")
        waitForText("Today")
        scrollToText("Resting heart rate or HRV has been off for 2 days in a row.")
        scrollToText("Keep it easy. You are carrying a lot of fatigue from the last weeks.")
        scrollToText("Source: your readiness and your form today; the weaker of the two decides.")
        scrollToText("Source: your resting heart rate and HRV of the last 2 days against your own last four weeks.")
        // Two of these ask you to take care.
        assertTrue(hasText("Take care", substring = false))
    }

    @Test
    fun everyNoteKindShowsItsSourceLine() {
        val notes = OfflineCoach.review(
            progress = planProgress(1.0, 1.0, 1.0),
            goals = WeeklyGoalProgress(GoalProgress(150, 160.0), GoalProgress(20, 12.0), GoalProgress(3, 3.0)),
            load = TrainingLoad(emptyList(), 330.0, 300.0, 1.1, LoadStatus.STEADY),
            ramp = RampRate(1.6, 480.0, 300.0, RampLevel.SPIKE),
            advice = TodayAdvice(AdviceLevel.EASY, AdviceLimit.FORM),
            status = TrainingStatus(TrainingState.PRODUCTIVE, LoadStatus.HEAVY, 1.2, Vo2Trend.UP, 1.5),
            warning = BodyWarning(WarningLevel.MILD, 2, 4.0, null),
        )
        rule.setContent {
            OpenConnectTheme {
                CoachContent(
                    state = CoachUi(canAsk = false),
                    active = ActiveAi.TEMPLATE,
                    onAsk = {},
                    onClear = {},
                    onOpenAiSettings = {},
                    notes = notes,
                )
            }
        }
        // F7 (docs/COACH-CONTRACT.md): all seven note kinds are on screen, each with its exact source line
        // (coach_src_plan/goals/status in values/strings.xml, word for word after formatting).
        scrollToText("Source: your training plan, week 3: 36.5 of 36.5 km run.")
        scrollToText("Source: your weekly goals (minutes of intensity, distance and number of activities).")
        scrollToText("Source: your training load (1.2× your average) and the trend of your VO2max estimates.")
        assertEquals(7, rule.onAllNodesWithText("Source:", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun withNothingToGoOnItSaysSoInsteadOfInventingAdvice() {
        rule.setContent {
            OpenConnectTheme {
                CoachContent(
                    state = CoachUi(canAsk = false),
                    active = ActiveAi.TEMPLATE,
                    onAsk = {},
                    onClear = {},
                    onOpenAiSettings = {},
                )
            }
        }
        scrollToText("Nothing to look back on yet", substring = true)
        assertFalse(hasText("Source:", substring = true))
        assertFalse(hasText("Looking back", substring = false))
    }

    private fun showChat(vararg messages: CoachMessage) {
        rule.setContent {
            OpenConnectTheme {
                CoachContent(
                    state = CoachUi(messages = messages.toList(), canAsk = true),
                    active = ActiveAi.CLAUDE,
                    onAsk = {},
                    onClear = {},
                    onOpenAiSettings = {},
                )
            }
        }
    }

    @Test
    fun anAnswerSaysHowManyTokensItTookAndTheChatAddsThemUp() {
        showChat(
            CoachMessage("user", "How was my week?"),
            CoachMessage("assistant", "Fine.", "anthropic", "claude-opus-5-5", TokenUsage(1240, 310)),
            CoachMessage("user", "And next week?"),
            CoachMessage("assistant", "Easy.", "anthropic", "claude-opus-5-5", TokenUsage(2000, 400)),
        )
        scrollToText("1,240 tokens in, 310 out")
        scrollToText("2,000 tokens in, 400 out")
        scrollToText("This chat so far: 3,240 tokens in, 710 out", substring = true)
        // Tokens, never a price: prices change and differ per account.
        assertFalse(hasText("$", substring = true))
        assertFalse(hasText("€", substring = true))
    }

    @Test
    fun withoutUsageNothingIsShownAboutTokens() {
        showChat(CoachMessage("user", "Hi"), CoachMessage("assistant", "Hello.", "anthropic", "claude-opus-5-5"))
        scrollToText("Hello.")
        assertFalse(hasText("tokens", substring = true))
    }

    @Test
    fun withAKeyTheDisclosureShowsExactlyWhatTheNextQuestionSends() {
        rule.setContent {
            OpenConnectTheme {
                CoachContent(
                    state = CoachUi(canAsk = true),
                    active = ActiveAi.GEMINI,
                    onAsk = {},
                    onClear = {},
                    onOpenAiSettings = {},
                    disclose = { question -> CoachDisclosure.preview(facts, emptyList(), question, "en") },
                )
            }
        }
        waitForText("What goes to the AI?")
        // Folded until you open it: nothing is shown that you did not ask to see.
        assertFalse(hasText("planned_km", substring = true))
        clickText("What goes to the AI?")
        waitForText("planned_km", substring = true)
        waitForText("Move the long run to week 5.", substring = true)
        waitForText("Question: …", substring = true)
        // It follows the box.
        rule.onNode(hasSetTextAction()).performTextInput("Am I on track?")
        waitForText("Question: Am I on track?", substring = true)
    }

    private fun hasText(text: String, substring: Boolean = false): Boolean =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun waitForText(text: String, substring: Boolean = false) {
        rule.waitUntil(10_000) { hasText(text, substring) }
    }

    private fun scrollToText(text: String, substring: Boolean = false) {
        if (!hasText(text, substring)) {
            rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTextMatcher(text, substring))
        }
        waitForText(text, substring)
    }

    private fun clickText(text: String) {
        scrollToText(text)
        rule.onNodeWithText(text).performScrollTo().performClick()
    }
}
