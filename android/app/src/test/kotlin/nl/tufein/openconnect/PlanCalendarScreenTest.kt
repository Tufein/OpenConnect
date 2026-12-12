package nl.tufein.openconnect

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.core.PlanCalendar
import nl.tufein.openconnect.core.PlanConfig
import nl.tufein.openconnect.core.PlanGoal
import nl.tufein.openconnect.core.SessionType
import nl.tufein.openconnect.core.TrainingPlans
import nl.tufein.openconnect.i18n.AppLocale
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.PlanContent
import nl.tufein.openconnect.ui.PlanState
import nl.tufein.openconnect.ui.planCalendarWords
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** v1.23.0 (K2): the plan as a calendar file, from the button on the Plan tab to the words in the file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class PlanCalendarScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val today = LocalDate.now(ZoneOffset.UTC)
    private val plan = TrainingPlans.build(PlanConfig(PlanGoal.TEN_K, 3, 8, TrainingPlans.mondayOf(today.minusWeeks(1)).toString(), 30.0))

    private fun state() = PlanState(loaded = true, plan = plan, progress = TrainingPlans.progress(plan, emptyList(), today), today = today)

    @Test
    fun thePlanTabOffersTheCalendarFileFoldedAndSavesItWhenAsked() {
        var saved = 0
        rule.setContent {
            OpenConnectTheme {
                PlanContent(
                    state = state(),
                    onCreate = { _, _, _ -> },
                    onDelete = {},
                    onRace = {},
                    onSendWorkouts = {},
                    onSaveWorkout = {},
                    onDeleteWorkout = {},
                    contentPadding = PaddingValues(),
                    onExportCalendar = { saved++ },
                )
            }
        }
        scrollToText("Plan in your calendar")
        assertFalse(hasText("Save as calendar file"), "folded until you open it")
        clickText("Plan in your calendar")
        scrollToText("Save as calendar file")
        clickText("Save as calendar file")
        assertEquals(1, saved)
    }

    @Test
    fun theWordsInTheFileFollowTheLanguageOfTheApp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val dutch = planCalendarWords(AppLocale.wrap(app, "nl"), PlanGoal.TEN_K)
        val english = planCalendarWords(AppLocale.wrap(app, "en"), PlanGoal.TEN_K)

        assertEquals("Cercis: 10K plan", english.calendarName)
        assertEquals("Easy run", english.sessionNames.getValue(SessionType.EASY))
        assertEquals("Week 2 of 8", english.weekLabel(2, 8))
        assertEquals("Running", english.category)
        assertEquals("Week 2 van 8", dutch.weekLabel(2, 8))
        assertTrue(dutch.sessionNames.getValue(SessionType.EASY) != english.sessionNames.getValue(SessionType.EASY), "Dutch is not English")
        // Every kind of session has a name and a hint, and no two kinds share a name.
        for (words in listOf(dutch, english)) {
            assertEquals(SessionType.values().toSet(), words.sessionNames.keys)
            assertEquals(SessionType.values().toSet(), words.sessionHints.keys)
            assertEquals(5, words.sessionNames.values.toSet().size)
            assertTrue(words.sessionNames.values.all { it.isNotBlank() } && words.sessionHints.values.all { it.isNotBlank() })
        }
        val ics = PlanCalendar.toIcs(plan, dutch, Instant.parse("2026-11-28T16:30:15Z"))
        val first = plan.weeks.first().sessions.first()
        assertContains(ics, "SUMMARY:" + dutch.sessionNames.getValue(first.type) + " · ")
        assertContains(ics, "Week 1 van 8")
        assertFalse(ics.contains("Easy run"), "a Dutch calendar holds no English names")
    }

    private fun hasText(text: String, substring: Boolean = false): Boolean =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun scrollToText(text: String, substring: Boolean = false) {
        if (!hasText(text, substring)) {
            rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTextMatcher(text, substring))
        }
        rule.waitUntil(10_000) { hasText(text, substring) }
    }

    private fun clickText(text: String) {
        scrollToText(text)
        rule.onNodeWithText(text).performScrollTo().performClick()
    }
}
