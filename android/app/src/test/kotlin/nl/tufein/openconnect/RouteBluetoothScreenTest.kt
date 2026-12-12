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
import nl.tufein.openconnect.ai.ActiveAi
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Course
import nl.tufein.openconnect.core.CoursePoint
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.ui.ActivityDetailScreen
import nl.tufein.openconnect.ui.DetailState
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.RouteActions
import nl.tufein.openconnect.ui.RouteCard
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v1.54.0 (B15): the Bluetooth button next to the USB one, on the route card and on an activity's detail screen. It is only there
 * when the app remembers a Garmin watch, it asks the view model to send, and while a send runs it shows the percentage and
 * the buttons wait (one send at a time; the watch has room for one phone).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class RouteBluetoothScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val calls = mutableListOf<String>()
    private val course = Course("Rondje Bos", Sport.RUNNING, (0 until 11).map { CoursePoint(52.0 + it * 0.001, 5.0) })

    private fun actions(bluetooth: Boolean, percent: Int? = null) = RouteActions(
        onSend = { calls += "usb" },
        onSendBluetooth = if (bluetooth) ({ calls += "bluetooth" }) else null,
        sendingPercent = percent,
    )

    private fun has(text: String, substring: Boolean = false) =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun hasTag(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun withoutARememberedWatchThereIsNoBluetoothButton() {
        rule.setContent { OpenConnectTheme { RouteCard(course, actions(bluetooth = false)) } }
        rule.waitUntil(10_000) { has("Rondje Bos: 1.11 km, 11 points") }
        assertTrue(hasTag("route-send"), "the USB way stays")
        assertTrue(!hasTag("route-send-bluetooth"), "no watch to send to, so no button that cannot work")
        assertTrue(!has("To the watch (Bluetooth)"))
    }

    @Test
    fun withARememberedWatchTheButtonAsksToSendOverBluetooth() {
        rule.setContent { OpenConnectTheme { RouteCard(course, actions(bluetooth = true)) } }
        rule.waitUntil(10_000) { has("To the watch (Bluetooth)") }
        rule.onNodeWithTag("route-send-bluetooth").performClick()
        rule.waitUntil(10_000) { calls == listOf("bluetooth") }
        assertTrue(!hasTag("route-sending"), "no progress line while nothing is sent")
    }

    @Test
    fun whileASendRunsTheCardShowsThePercentageAndTheButtonsWait() {
        rule.setContent { OpenConnectTheme { RouteCard(course, actions(bluetooth = true, percent = 42)) } }
        rule.waitUntil(10_000) { has("Sending to the watch… 42%") }
        rule.onNodeWithTag("route-send-bluetooth").performClick()
        rule.onNodeWithTag("route-send").performClick()
        rule.waitForIdle()
        assertEquals(emptyList(), calls, "a second send cannot start while the first one is going")
        assertTrue(isDisabled("route-send-bluetooth"))
        assertTrue(isDisabled("route-send"))
    }

    // ---- an activity's detail screen ---------------------------------------------------------------------------------

    private val run = Activity(
        "garmin:1", "garmin", name = "Running", sport = Sport.RUNNING, startTime = Instant.parse("2026-11-20T07:00:00Z"),
        durationS = 1800.0, distanceM = 7200.0, deviceName = "fenix 8",
        track = (0 until 6).map { TrackPoint(Instant.parse("2026-11-20T07:00:00Z").plusSeconds(it * 30L), lat = 52.0 + it * 0.001, lon = 5.0) },
    )

    private fun showDetail(bluetooth: Boolean, percent: Int? = null) {
        rule.setContent {
            OpenConnectTheme {
                ActivityDetailScreen(
                    DetailState(loaded = true, activity = run), busy = false, active = ActiveAi.TEMPLATE, onBack = {}, onGenerate = {},
                    onExport = {}, onDelete = {}, onSendRoute = { calls += "usb" },
                    onSendRouteBluetooth = if (bluetooth) ({ calls += "bluetooth" }) else null, routeSendingPercent = percent,
                )
            }
        }
    }

    /** Pixel buttons keep the tag on an outer box and the click on a row inside it: find the click below the tag. */
    private fun click(tag: String) {
        rule.waitUntil(10_000) { hasTag(tag) }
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

    /** A disabled pixel button has the Disabled mark on the clickable inside its tagged box; a tap on it does nothing. */
    private fun isDisabled(tag: String): Boolean {
        fun marked(node: SemanticsNode): Boolean =
            node.config.contains(SemanticsProperties.Disabled) || node.children.any { marked(it) }
        return marked(rule.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode())
    }

    private fun scrollToText(text: String) {
        if (!has(text)) {
            val scrollers = rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes()
            if (scrollers.isNotEmpty()) runCatching { rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTextMatcher(text)) }.onFailure { }
        }
        rule.waitUntil(10_000) { has(text) }
    }

    @Test
    fun theDetailScreenOffersBluetoothOnlyWithARememberedWatch() {
        showDetail(bluetooth = false)
        scrollToText("Route to watch")
        rule.waitUntil(10_000) { hasTag("activity-route-send") }
        assertTrue(!hasTag("activity-route-send-bluetooth"))
        assertTrue(!isDisabled("activity-route-send"), "the USB button works when nothing is being sent")
    }

    @Test
    fun theDetailScreenSendsTheTrackOverBluetoothAndShowsTheProgress() {
        showDetail(bluetooth = true)
        scrollToText("Route to watch (Bluetooth)")
        assertTrue(!isDisabled("activity-route-send-bluetooth"))
        click("activity-route-send-bluetooth")
        assertEquals(listOf("bluetooth"), calls)
    }

    @Test
    fun theDetailScreenShowsThePercentageWhileSending() {
        showDetail(bluetooth = true, percent = 7)
        scrollToText("Sending to the watch… 7%")
        runCatching { rule.onNode(hasTestTag("activity-route-send"), useUnmergedTree = true).performScrollTo() }.onFailure { }
        assertTrue(isDisabled("activity-route-send-bluetooth"), "a second send cannot start while the first one is going")
        assertTrue(isDisabled("activity-route-send"), "nor the USB one: both write to the same watch")
    }
}
