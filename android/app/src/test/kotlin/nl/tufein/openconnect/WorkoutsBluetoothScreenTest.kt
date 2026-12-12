package nl.tufein.openconnect

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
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
import kotlin.test.assertTrue

/**
 * v1.55.0 (B16): the Bluetooth button under the USB one on the work-outs card of the Plan tab. It is only there when the app
 * remembers a Garmin watch, it asks the view model to send, and while a send runs it shows the percentage and both buttons wait.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class WorkoutsBluetoothScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val today = LocalDate.now(ZoneOffset.UTC)
    private val plan = TrainingPlans.build(PlanConfig(PlanGoal.TEN_K, 3, 8, TrainingPlans.mondayOf(today.minusWeeks(1)).toString(), 30.0))
    private val calls = mutableListOf<String>()

    private fun state(sending: Int? = null) =
        PlanState(loaded = true, plan = plan, progress = TrainingPlans.progress(plan, emptyList(), today), today = today, workoutsSending = sending)

    private fun show(state: PlanState, bluetooth: Boolean) {
        val shown = mutableStateOf(state)
        rule.setContent {
            OpenConnectTheme {
                PlanContent(
                    state = shown.value,
                    onCreate = { _, _, _ -> },
                    onDelete = {},
                    onRace = {},
                    onSendWorkouts = { calls += "usb" },
                    onSaveWorkout = {},
                    onDeleteWorkout = {},
                    contentPadding = PaddingValues(),
                    onSendWorkoutsBluetooth = if (bluetooth) ({ calls += "bluetooth" }) else null,
                )
            }
        }
    }

    private fun has(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun hasTag(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun scrollToText(text: String) {
        if (!has(text)) rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTextMatcher(text))
        rule.waitUntil(10_000) { has(text) }
    }

    private fun isDisabled(tag: String): Boolean {
        fun marked(node: SemanticsNode): Boolean = node.config.contains(SemanticsProperties.Disabled) || node.children.any { marked(it) }
        return marked(rule.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode())
    }

    @Test
    fun withoutARememberedWatchOnlyTheUsbButtonIsThere() {
        show(state(), bluetooth = false)
        scrollToText("Send the next 7 days to my watch (USB)")
        assertTrue(!hasTag("workouts-send-bluetooth"))
        assertTrue(!has("Send the next 7 days to my watch (Bluetooth)"))
    }

    @Test
    fun withARememberedWatchTheBluetoothButtonAsksToSend() {
        show(state(), bluetooth = true)
        scrollToText("Send the next 7 days to my watch (Bluetooth)")
        assertTrue(has("Send the next 7 days to my watch (USB)"), "the USB way stays")
        assertTrue(!hasTag("workouts-sending"), "no progress line while nothing is sent")
        rule.onNodeWithTag("workouts-send-bluetooth").performScrollTo().performClick()
        rule.waitUntil(10_000) { calls == listOf("bluetooth") }
    }

    @Test
    fun whileASendRunsThePercentageShowsAndBothButtonsWait() {
        show(state(sending = 37), bluetooth = true)
        scrollToText("Sending to the watch… 37%")
        rule.onNodeWithTag("workouts-send-bluetooth").performScrollTo()
        assertTrue(isDisabled("workouts-send-bluetooth"), "a second send cannot start while the first one is going")
        rule.onNodeWithTag("workouts-send-bluetooth").performClick()
        rule.waitForIdle()
        assertEquals(emptyList(), calls)
    }
}
