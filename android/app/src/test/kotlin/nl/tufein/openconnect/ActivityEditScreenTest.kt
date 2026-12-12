package nl.tufein.openconnect

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** v1.34.0 (E5): the detail screen shows where an activity came from, its note, and edits the name, sport and note. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class ActivityEditScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val run = Activity(
        "garmin:1", "garmin", name = "Running", sport = Sport.RUNNING, startTime = Instant.parse("2026-11-20T07:00:00Z"),
        durationS = 1800.0, distanceM = 7200.0, deviceName = "fenix 8",
    )

    private fun show(state: DetailState, onEdit: (String, Sport, String) -> Unit = { _, _, _ -> }) {
        rule.setContent {
            OpenConnectTheme {
                ActivityDetailScreen(state, busy = false, active = ActiveAi.TEMPLATE, onBack = {}, onGenerate = {}, onExport = {}, onDelete = {}, onEdit = onEdit)
            }
        }
    }

    @Test
    fun theSourceAndTheNoteAreShown() {
        show(DetailState(loaded = true, activity = run, note = "Muddy after the rain."))
        waitForText("Source: Garmin account · fenix 8")
        waitForText("Muddy after the rain.")
    }

    @Test
    fun theFormSavesTheNewNameSportAndNoteAndCloses() {
        var saved: Triple<String, Sport, String>? = null
        show(DetailState(loaded = true, activity = run)) { name, sport, note -> saved = Triple(name, sport, note) }
        click("activity-edit")
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("activity-edit-name").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("activity-edit-name").performScrollTo().performTextReplacement("Trail with Sam")
        click("activity-edit-sport-cycling")
        rule.onNodeWithTag("activity-edit-note").performScrollTo().performTextReplacement("Flat tyre at km 12")
        click("activity-edit-save")
        assertEquals(Triple("Trail with Sam", Sport.CYCLING, "Flat tyre at km 12"), saved)
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("activity-edit-name").fetchSemanticsNodes().isEmpty() }
        // The source line is still there after editing.
        waitForText("Source: Garmin account · fenix 8")
    }

    @Test
    fun aBlankNameCannotBeSavedAndCancelChangesNothing() {
        var saved = 0
        show(DetailState(loaded = true, activity = run, note = "kept")) { _, _, _ -> saved++ }
        click("activity-edit")
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("activity-edit-name").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("activity-edit-name").performScrollTo().performTextReplacement("   ")
        waitForText("An activity needs a name.")
        assertTrue(SemanticsProperties.Disabled in clickTarget("activity-edit-save").config, "Save is off without a name")
        click("activity-edit-cancel")
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("activity-edit-name").fetchSemanticsNodes().isEmpty() }
        assertEquals(0, saved)
        waitForText("kept")
    }

    @Test
    fun aRingRowHasNoEditButton() {
        show(DetailState(loaded = true, activity = run.copy(id = "oura:w1", source = "oura", deviceName = "Oura Ring"), fromRing = true))
        // The device is not said twice when the source already names it.
        waitForText("Source: Oura Ring")
        assertTrue(rule.onAllNodesWithText("Oura Ring · Oura Ring", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithTag("activity-edit").fetchSemanticsNodes().isEmpty())
    }

    /** Pixel buttons keep the tag on an outer box and the click on a row inside it: find the click below the tag. */
    private fun click(tag: String) {
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        runCatching { rule.onNode(hasTestTag(tag), useUnmergedTree = true).performScrollTo() }.onFailure { }
        val target = clickTarget(tag)
        rule.runOnIdle { target.config[SemanticsActions.OnClick].action?.invoke() }
        rule.waitForIdle()
    }

    private fun clickTarget(tag: String): SemanticsNode {
        fun find(node: SemanticsNode): SemanticsNode? {
            if (node.config.contains(SemanticsActions.OnClick)) return node
            return node.children.firstNotNullOfOrNull { find(it) }
        }
        val root = rule.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode()
        return find(root) ?: throw AssertionError("no click action inside test tag $tag")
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
