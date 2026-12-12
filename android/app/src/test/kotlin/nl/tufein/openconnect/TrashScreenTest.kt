package nl.tufein.openconnect

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrashedActivity
import nl.tufein.openconnect.ui.ActivitiesScreen
import nl.tufein.openconnect.ui.ActivitiesState
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.TRASH_EMPTY_CANCEL_TAG
import nl.tufein.openconnect.ui.TRASH_EMPTY_SURE_TAG
import nl.tufein.openconnect.ui.TRASH_EMPTY_TAG
import nl.tufein.openconnect.ui.TrashCard
import nl.tufein.openconnect.ui.trashRestoreTag
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals

/** v1.35.0 (E4): the trash card lists what was deleted with its days left, puts back, and asks before emptying. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class TrashScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val now = Instant.parse("2026-11-28T20:00:00Z")
    private val run = Activity("garmin:1", "garmin", name = "Morning run", sport = Sport.RUNNING, startTime = Instant.parse("2026-11-20T07:00:00Z"), durationS = 1800.0, distanceM = 7200.0)
    private val ride = Activity("watch:2", "watch", name = "Ride", sport = Sport.CYCLING, startTime = Instant.parse("2026-11-21T07:00:00Z"), durationS = 3600.0, distanceM = 30_000.0)
    private val items = listOf(TrashedActivity(run, now.minus(Duration.ofDays(2))), TrashedActivity(ride, now.minus(Duration.ofDays(29)).minusSeconds(3600)))

    @Test
    fun theCardListsEachActivityWithItsSourceAndDaysLeftAndPutsBack() {
        var restored: String? = null
        rule.setContent { OpenConnectTheme { TrashCard(items, onRestore = { restored = it }, onEmpty = {}, now = now) } }
        waitForText("Trash (2)")
        waitForText("Morning run")
        waitForText("Garmin account", substring = true)
        waitForText("Gone for good in 28 days")
        waitForText("Gone for good in 1 day")
        click(trashRestoreTag("watch:2"))
        assertEquals("watch:2", restored)
    }

    @Test
    fun emptyingAsksOnceMoreAndKeepThemChangesNothing() {
        var emptied = 0
        rule.setContent { OpenConnectTheme { TrashCard(items, onRestore = {}, onEmpty = { emptied++ }, now = now) } }
        click(TRASH_EMPTY_TAG)
        waitForText("This cannot be undone", substring = true)
        click(TRASH_EMPTY_CANCEL_TAG)
        assertEquals(0, emptied)
        click(TRASH_EMPTY_TAG)
        click(TRASH_EMPTY_SURE_TAG)
        assertEquals(1, emptied)
    }

    @Test
    fun theTrashIsOnTheActivitiesTabEvenWhenNoActivityIsLeft() {
        var restored: String? = null
        rule.setContent {
            OpenConnectTheme {
                ActivitiesScreen(ActivitiesState(loaded = true, trash = items.take(1)), {}, {}, {}, {}, onRestore = { restored = it })
            }
        }
        waitForText("Trash (1)")
        click(trashRestoreTag("garmin:1"))
        assertEquals("garmin:1", restored)
    }

    /** Pixel buttons keep the tag on an outer box and the click on a row inside it: find the click below the tag. */
    private fun click(tag: String) {
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        runCatching { rule.onNode(hasTestTag(tag), useUnmergedTree = true).performScrollTo() }.onFailure { }
        fun find(node: SemanticsNode): SemanticsNode? {
            if (node.config.contains(SemanticsActions.OnClick)) return node
            return node.children.firstNotNullOfOrNull { find(it) }
        }
        val root = rule.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode()
        val target = find(root) ?: throw AssertionError("no click action inside test tag $tag")
        rule.runOnIdle { target.config[SemanticsActions.OnClick].action?.invoke() }
        rule.waitForIdle()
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
