package nl.tufein.openconnect

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Duplicates
import nl.tufein.openconnect.core.IdleTail
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.ui.ActivitiesScreen
import nl.tufein.openconnect.ui.ActivitiesState
import nl.tufein.openconnect.ui.DOUBLES_KEEP_TAG
import nl.tufein.openconnect.ui.DOUBLES_MERGE_TAG
import nl.tufein.openconnect.ui.ForgottenStopCard
import nl.tufein.openconnect.ui.HISTORY_UNDO_TAG
import nl.tufein.openconnect.ui.HistoryEdit
import nl.tufein.openconnect.ui.HistoryUndo
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.STOP_CUT_TAG
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** v1.29.0 (E3, E6): the duplicates report on the Activities tab, the way back, and the forgotten-stop card. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class HistoryRepairScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val start = Instant.parse("2026-11-20T07:00:00Z")
    private val watch = Activity("garmin:1", "garmin", name = "Morning run", sport = Sport.RUNNING, startTime = start, durationS = 1800.0, distanceM = 7200.0, deviceName = "fenix 8")
    private val manual = Activity("manual:1", "manual", name = "Run with Sam", sport = Sport.RUNNING, startTime = start.plusSeconds(40), durationS = 1750.0, distanceM = 7000.0, avgHr = 150)
    private val other = Activity("import:x", "import", name = "Evening ride", sport = Sport.CYCLING, startTime = start.plusSeconds(36_000), durationS = 3600.0, distanceM = 30_000.0)

    private fun state(): ActivitiesState {
        val items = listOf(other, manual, watch)
        return ActivitiesState(loaded = true, sports = listOf(Sport.RUNNING, Sport.CYCLING), items = items, doubles = Duplicates.find(items))
    }

    @Test
    fun theReportListsEachRecordingWithItsSourceAndMergePassesTheGroup() {
        var merged: List<String>? = null
        var opened: String? = null
        rule.setContent {
            OpenConnectTheme {
                ActivitiesScreen(state(), {}, { opened = it }, {}, {}, onMerge = { merged = it })
            }
        }
        waitForText("Possibly double (1)")
        waitForText("Garmin account · Morning run")
        waitForText("Entered by hand · Run with Sam")
        waitForText("fenix 8", substring = true)
        // The ride ten hours later is not part of it.
        assertTrue(rule.onAllNodesWithText("· Evening ride", substring = true).fetchSemanticsNodes().isEmpty())
        rule.onAllNodesWithText("Entered by hand · Run with Sam")[0].performClick()
        assertEquals("manual:1", opened)
        rule.onNodeWithTag(DOUBLES_MERGE_TAG).performScrollTo().performClick()
        assertEquals(setOf("garmin:1", "manual:1"), merged?.toSet())
    }

    @Test
    fun notTheSamePassesTheKeyOfTheGroup() {
        var kept: String? = null
        rule.setContent {
            OpenConnectTheme {
                ActivitiesScreen(state(), {}, {}, {}, {}, onKeepApart = { kept = it })
            }
        }
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag(DOUBLES_KEEP_TAG)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(DOUBLES_KEEP_TAG).performScrollTo().performClick()
        assertEquals("garmin:1|manual:1", kept)
    }

    @Test
    fun afterAMergeTheWayBackIsOnTop() {
        var undone = 0
        val undo = HistoryUndo(HistoryEdit.MERGED, listOf(watch, manual), "", "garmin:1")
        rule.setContent {
            OpenConnectTheme {
                ActivitiesScreen(state().copy(doubles = emptyList()), {}, {}, {}, {}, undo = undo, onUndo = { undone++ })
            }
        }
        waitForText("Merged into one activity.")
        assertTrue(rule.onAllNodesWithText("Possibly double", substring = true).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag(HISTORY_UNDO_TAG).performClick()
        assertEquals(1, undone)
    }

    @Test
    fun theForgottenStopCardSaysHowLongAndCuts() {
        var cut = 0
        rule.setContent {
            OpenConnectTheme { ForgottenStopCard(IdleTail(start.plusSeconds(1800), 23 * 60L)) { cut++ } }
        }
        waitForText("Forgot to stop?")
        waitForText("For the last 23 min you hardly moved", substring = true)
        rule.onNodeWithTag(STOP_CUT_TAG).performClick()
        assertEquals(1, cut)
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
