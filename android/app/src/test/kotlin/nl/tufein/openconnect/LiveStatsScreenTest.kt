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
import nl.tufein.openconnect.core.watch.ble.GarminLiveStats
import nl.tufein.openconnect.core.watch.ble.LiveStats
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.WatchScreen
import nl.tufein.openconnect.watch.GarminBleUi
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
 * v1.58.0: the watch card has a *More live values* switch (off by default) and, once it is on, one line for each of the
 * calories, floors, Body Battery and breathing the watch has reported (or one line saying nothing has come yet). It sits
 * in the root package next to the other Watch screen tests (see [WatchCalendarSwitchScreenTest] for why).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class LiveStatsScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private fun has(text: String, substring: Boolean = false) = rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun tagged(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private val numbers = NumberFormat.getIntegerInstance()

    private val at = 1_700_000_000_000L

    private fun show(stats: LiveStats, on: Boolean = true) = WatchUi(garmin = GarminBleUi(liveStats = on, lastStats = stats))

    @Test
    fun theSwitchIsThereAndTurnsTheValuesOnWithoutAnyLineWhileItIsOff() {
        val calls = mutableListOf<Boolean>()
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = WatchUi(),
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onGarminLiveStats = { calls += it },
                )
            }
        }
        rule.onNodeWithTag("watch-live-stats").performScrollTo()
        assertTrue(has("More live values"))
        assertTrue(has("kept in memory", substring = true), "the note says the values are not saved")
        assertTrue(!tagged("watch-live-stats-none"), "no line while the switch is off")
        rule.onNodeWithTag("watch-live-stats").performClick()
        rule.waitForIdle()
        assertEquals(listOf(true), calls)
    }

    @Test
    fun theLinesSayNothingYetThenEachValueWithItsOwnWords() {
        var ui by mutableStateOf(show(LiveStats()))
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                )
            }
        }
        rule.onNodeWithTag("watch-live-stats-none").performScrollTo()
        assertTrue(has("Nothing received yet", substring = true))

        ui = show(
            LiveStats()
                .with(GarminLiveStats.Calories(2345, 678), at)
                .with(GarminLiveStats.Floors(12, 9, 10), at)
                .with(GarminLiveStats.BodyBattery(63), at)
                .with(GarminLiveStats.Breathing(14), at),
        )
        rule.waitForIdle()
        rule.onNodeWithTag("watch-live-stats-calories").performScrollTo()
        assertTrue(has("Calories today: ${numbers.format(2345)} kcal, of which ${numbers.format(678)} active, at ", substring = true))
        rule.onNodeWithTag("watch-live-stats-floors").performScrollTo()
        assertTrue(has("Floors today: 12 up, 9 down, goal 10 up, at ", substring = true))
        rule.onNodeWithTag("watch-live-stats-battery").performScrollTo()
        assertTrue(has("Body Battery: 63%, at ", substring = true))
        rule.onNodeWithTag("watch-live-stats-breathing").performScrollTo()
        assertTrue(has("Breathing: 14 per minute, at ", substring = true))
        assertTrue(!tagged("watch-live-stats-none"), "once something has come the 'nothing yet' line is gone")
    }

    @Test
    fun aLineIsOnlyThereForAValueTheWatchGaveAndLeavesOutAMissingPart() {
        var ui by mutableStateOf(
            show(
                LiveStats()
                    .with(GarminLiveStats.Calories(500, null), at)
                    .with(GarminLiveStats.Floors(3, 3, null), at),
            ),
        )
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                )
            }
        }
        rule.onNodeWithTag("watch-live-stats-calories").performScrollTo()
        assertTrue(has("Calories today: ${numbers.format(500)} kcal, at ", substring = true))
        assertTrue(!has("kcal, of which", substring = true), "no active part, no 'of which'")
        rule.onNodeWithTag("watch-live-stats-floors").performScrollTo()
        assertTrue(has("Floors today: 3 up, 3 down, at ", substring = true))
        assertTrue(!has("down, goal", substring = true), "no goal, no 'goal' in the line")
        assertTrue(!tagged("watch-live-stats-battery"), "the watch gave no Body Battery, so there is no line for it")
        assertTrue(!tagged("watch-live-stats-breathing"))

        ui = show(ui.garmin.lastStats, on = false)
        rule.waitForIdle()
        assertTrue(!tagged("watch-live-stats-calories") && !tagged("watch-live-stats-floors"), "switching it off takes the lines away")
    }
}
