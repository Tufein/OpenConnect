package nl.tufein.openconnect

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.WatchScreen
import nl.tufein.openconnect.watch.GarminBleUi
import nl.tufein.openconnect.watch.LiveSteps
import nl.tufein.openconnect.watch.WatchUi
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.NumberFormat
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v1.57.0: the watch card has a *Live steps* switch (off by default) and, once it is on, one line that says how many steps
 * the watch has counted today, of what goal, and when the phone heard it. It sits in the root package next to the other
 * Watch screen tests (see [WatchCalendarSwitchScreenTest] for why).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class LiveStepsScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private fun has(text: String, substring: Boolean = false) = rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun tagged(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private val numbers = NumberFormat.getIntegerInstance()

    @Test
    fun theSwitchIsThereAndTurnsLiveStepsOnWithoutAnyLineWhileItIsOff() {
        val calls = mutableListOf<Boolean>()
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = WatchUi(),
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onGarminLiveSteps = { calls += it },
                )
            }
        }
        rule.onNodeWithTag("watch-live-steps").performScrollTo()
        assertTrue(has("Live steps"))
        assertTrue(has("kept in memory", substring = true), "the note says the count is not saved")
        assertTrue(!tagged("watch-live-steps-last"), "no line while the switch is off")
        rule.onNodeWithTag("watch-live-steps").performClick()
        rule.waitForIdle()
        assertEquals(listOf(true), calls)
    }

    @Test
    fun theLineSaysNothingYetThenTheStepsOfTheGoalAndThenTheStepsAlone() {
        var ui by mutableStateOf(WatchUi(garmin = GarminBleUi(liveSteps = true)))
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                )
            }
        }
        rule.onNodeWithTag("watch-live-steps-last").performScrollTo()
        assertTrue(has("No steps received yet", substring = true))

        ui = WatchUi(garmin = GarminBleUi(liveSteps = true, lastSteps = LiveSteps(4321, 10_000, 1_700_000_000_000L)))
        rule.waitForIdle()
        rule.onNodeWithTag("watch-live-steps-last").performScrollTo()
        assertTrue(has("Steps today: ${numbers.format(4321)} of ${numbers.format(10_000)}, at ", substring = true))

        ui = WatchUi(garmin = GarminBleUi(liveSteps = true, lastSteps = LiveSteps(250, null, 1_700_000_000_000L)))
        rule.waitForIdle()
        rule.onNodeWithTag("watch-live-steps-last").performScrollTo()
        assertTrue(has("Steps today: ${numbers.format(250)}, at ", substring = true))
        assertTrue(!has("Steps today: ${numbers.format(250)} of", substring = true), "no goal, no 'of'")

        ui = WatchUi(garmin = GarminBleUi(liveSteps = false, lastSteps = LiveSteps(250, null, 1_700_000_000_000L)))
        rule.waitForIdle()
        assertTrue(!tagged("watch-live-steps-last"), "switching it off takes the line away, whatever was counted")
    }
}
