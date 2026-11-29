package nl.tufein.openconnect

import android.Manifest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.WatchScreen
import nl.tufein.openconnect.watch.GarminBleUi
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.LastWeather
import nl.tufein.openconnect.watch.WatchUi
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v1.42.0 (B4): the watch card's calendar switch turns the calendar on once Android allows it. It sits next to the other
 * Watch screen tests on purpose: as the first Compose test after the plain view-model tests it caught their leftover
 * background work as "uncaught exceptions before the test started".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class WatchCalendarSwitchScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()

    @Test
    fun theWatchCardSwitchTurnsTheCalendarOnOnceAndroidAllowsIt() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        val calls = mutableListOf<Boolean>()
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = WatchUi(),
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onGarminCalendar = { calls += it },
                )
            }
        }
        rule.onNodeWithTag("watch-calendar").performScrollTo()
        assertTrue(rule.onAllNodesWithText("Calendar on the watch").fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("today's and tomorrow's appointments", substring = true).fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithTag("watch-calendar").performClick()
        rule.waitForIdle()
        assertEquals(listOf(true), calls)
        assertTrue(rule.onAllNodesWithText("Without calendar access", substring = true).fetchSemanticsNodes().isEmpty())
    }

    /** v1.45.0 (B6): the music switch sits under the calendar, asks no permission and says what the track needs. */
    @Test
    fun theWatchCardSwitchTurnsMusicControlsOnWithoutAPermission() {
        val calls = mutableListOf<Boolean>()
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = WatchUi(),
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onGarminMusic = { calls += it },
                )
            }
        }
        rule.onNodeWithTag("watch-music").performScrollTo()
        assertTrue(rule.onAllNodesWithText("Music controls on the watch").fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("With notification access", substring = true).fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithTag("watch-music").performClick()
        rule.waitForIdle()
        assertEquals(listOf(true), calls)
    }

    /** v1.51.0: the weather switch asks no permission; with it on the card says what the watch was given last, or that nothing was yet. */
    @Test
    fun theWatchCardSwitchTurnsWeatherOnAndShowsWhatWasSentLast() {
        val calls = mutableListOf<Boolean>()
        var ui by androidx.compose.runtime.mutableStateOf(WatchUi())
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onGarminWeather = { calls += it },
                )
            }
        }
        rule.onNodeWithTag("watch-weather").performScrollTo()
        assertTrue(rule.onAllNodesWithText("Weather on the watch").fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("Open-Meteo", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithTag("watch-weather-last").fetchSemanticsNodes().isEmpty(), "no line while the switch is off")
        rule.onNodeWithTag("watch-weather").performClick()
        rule.waitForIdle()
        assertEquals(listOf(true), calls)

        ui = WatchUi(garmin = GarminBleUi(weather = true))
        rule.waitForIdle()
        rule.onNodeWithTag("watch-weather-last").performScrollTo()
        assertTrue(rule.onAllNodesWithText("No weather sent to the watch yet", substring = true).fetchSemanticsNodes().isNotEmpty())

        ui = WatchUi(garmin = GarminBleUi(weather = true, lastWeather = LastWeather(tempC = 8, skyKey = "overcast", atMillis = 1_700_000_000_000L)))
        rule.waitForIdle()
        rule.onNodeWithTag("watch-weather-last").performScrollTo()
        assertTrue(rule.onAllNodesWithText("Last weather sent to the watch: 8 °C, overcast, at ", substring = true).fetchSemanticsNodes().isNotEmpty())

        ui = WatchUi(garmin = GarminBleUi(weather = true, lastWeather = LastWeather(tempC = -3, skyKey = null, atMillis = 1_700_000_000_000L)))
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("Last weather sent to the watch: -3 °C, at ", substring = true).fetchSemanticsNodes().isNotEmpty(), "a sky that is not known is left out")
    }

    /** v1.47.0 (B11): the other watches sit on the watch card; a tap uses one, another forgets it. */
    @Test
    fun theWatchCardListsTheOtherWatchesToSwitchTo() {
        val fenix = GarminBleWatch("AA:01", "fenix 8", paired = true)
        val venu = GarminBleWatch("AA:02", "Venu 3", paired = true)
        val used = mutableListOf<GarminBleWatch>()
        val forgotten = mutableListOf<GarminBleWatch>()
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = WatchUi(garmin = GarminBleUi(remembered = fenix, others = listOf(venu), found = listOf(venu.copy(paired = false)))),
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onUseGarmin = { used += it },
                    onForgetOtherGarmin = { forgotten += it },
                )
            }
        }
        rule.onNodeWithTag("watch-others").performScrollTo()
        assertTrue(rule.onAllNodesWithText("Other watches").fetchSemanticsNodes().isNotEmpty())
        assertEquals(1, rule.onAllNodesWithText("Venu 3", substring = true).fetchSemanticsNodes().size, "a found watch that is known is not listed twice")
        rule.onNodeWithTag("watch-use-AA:02").performClick()
        rule.onNodeWithTag("watch-forget-AA:02").performClick()
        rule.waitForIdle()
        assertEquals(listOf(venu), used)
        assertEquals(listOf(venu), forgotten)
    }
}
