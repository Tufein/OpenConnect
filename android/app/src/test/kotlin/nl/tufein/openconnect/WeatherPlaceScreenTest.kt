package nl.tufein.openconnect

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import nl.tufein.openconnect.core.weather.WeatherPlace
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.WatchScreen
import nl.tufein.openconnect.watch.GarminBleUi
import nl.tufein.openconnect.watch.PlaceSearchUi
import nl.tufein.openconnect.watch.WatchUi
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v1.56.0 (B14): under the weather switch the watch card has *Place for the weather*: a name to type, *Search*, up to five
 * answers to pick from, the chosen place and a way to forget it. It sits in the root package next to the other Watch
 * screen tests (see [WatchCalendarSwitchScreenTest] for why).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class WeatherPlaceScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val utrecht = WeatherPlace("Utrecht", "Utrecht, Nederland", 52.09, 5.12)
    private val utah = WeatherPlace("Utrecht", "Utah, Verenigde Staten", 40.76, -111.89)

    private fun has(text: String, substring: Boolean = false) = rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun tagged(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** A disabled pixel button has the Disabled mark on the clickable inside its tagged box; a tap on it does nothing. */
    private fun isDisabled(tag: String): Boolean {
        fun marked(node: SemanticsNode): Boolean =
            node.config.contains(SemanticsProperties.Disabled) || node.children.any { marked(it) }
        return marked(rule.onNode(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNode())
    }

    @Test
    fun theWatchCardHasNoPlaceChoiceWhileTheWeatherSwitchIsOff() {
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = WatchUi(garmin = GarminBleUi(weather = false)),
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                )
            }
        }
        rule.onNodeWithTag("watch-weather").performScrollTo()
        assertTrue(!tagged("watch-weather-place-query"), "the place is only asked for once the weather is on")
    }

    @Test
    fun aNameIsTypedSearchedAndOneOfTheAnswersIsChosen() {
        val searched = mutableListOf<String>()
        val chosen = mutableListOf<WeatherPlace>()
        var ui by androidx.compose.runtime.mutableStateOf(WatchUi(garmin = GarminBleUi(weather = true)))
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onSearchWeatherPlace = { searched += it },
                    onChooseWeatherPlace = { chosen += it },
                )
            }
        }
        rule.onNodeWithTag("watch-weather-place").performScrollTo()
        assertTrue(has("Place for the weather"))
        assertTrue(has("No place chosen.", substring = true))

        // one letter is not enough to ask about: the button is off and a tap sends nothing
        rule.onNodeWithTag("watch-weather-place-query").performScrollTo()
        rule.onNodeWithTag("watch-weather-place-query").performTextInput("U")
        rule.waitForIdle()
        assertTrue(isDisabled("watch-weather-place-search"))
        assertEquals(emptyList(), searched)

        rule.onNodeWithTag("watch-weather-place-query").performTextInput("trecht")
        rule.waitForIdle()
        assertTrue(!isDisabled("watch-weather-place-search"))
        rule.onNodeWithTag("watch-weather-place-search").performScrollTo()
        rule.onNodeWithTag("watch-weather-place-search").performClick()
        rule.waitForIdle()
        assertEquals(listOf("Utrecht"), searched)

        ui = WatchUi(garmin = GarminBleUi(weather = true, placeSearch = PlaceSearchUi.Searching))
        rule.waitForIdle()
        assertTrue(has("Searching", substring = true))
        assertTrue(isDisabled("watch-weather-place-search"), "a second search cannot start while the first one runs")

        ui = WatchUi(garmin = GarminBleUi(weather = true, placeSearch = PlaceSearchUi.Found(listOf(utrecht, utah))))
        rule.waitForIdle()
        rule.onNodeWithTag("watch-weather-place-result-0").performScrollTo()
        assertTrue(has("Utrecht, Utrecht, Nederland"))
        assertTrue(has("Utrecht, Utah, Verenigde Staten"))
        assertTrue(has("Only the name you typed was sent to Open-Meteo", substring = true))
        // the second answer sits below the first one; a tap only reaches it once it is scrolled into view
        rule.onNodeWithTag("watch-weather-place-result-1").performScrollTo()
        rule.onNodeWithTag("watch-weather-place-result-1").performClick()
        rule.waitForIdle()
        assertEquals(listOf(utah), chosen)
    }

    @Test
    fun theChosenPlaceIsShownAndCanBeForgotten() {
        var forgotten = 0
        var ui by androidx.compose.runtime.mutableStateOf(WatchUi(garmin = GarminBleUi(weather = true, weatherPlace = utrecht)))
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onForgetWeatherPlace = { forgotten++ },
                )
            }
        }
        rule.onNodeWithTag("watch-weather-place").performScrollTo()
        assertTrue(has("Chosen place: Utrecht, Utrecht, Nederland. Used only when the watch names no place.", substring = true))
        rule.onNodeWithTag("watch-weather-place-forget").performScrollTo()
        rule.onNodeWithTag("watch-weather-place-forget").performClick()
        rule.waitForIdle()
        assertEquals(1, forgotten)

        ui = WatchUi(garmin = GarminBleUi(weather = true))
        rule.waitForIdle()
        assertTrue(!tagged("watch-weather-place-forget"), "nothing to forget when nothing is chosen")
        assertTrue(has("No place chosen.", substring = true))
    }

    @Test
    fun aSearchThatFindsNothingOrFailsSaysSoInWords() {
        var ui by androidx.compose.runtime.mutableStateOf(WatchUi(garmin = GarminBleUi(weather = true, placeSearch = PlaceSearchUi.Found(emptyList()))))
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                )
            }
        }
        rule.onNodeWithTag("watch-weather-place-empty").performScrollTo()
        assertTrue(has("No place found by that name."))
        assertTrue(!tagged("watch-weather-place-result-0"))

        ui = WatchUi(garmin = GarminBleUi(weather = true, placeSearch = PlaceSearchUi.Failed))
        rule.waitForIdle()
        rule.onNodeWithTag("watch-weather-place-failed").performScrollTo()
        assertTrue(has("The search did not work", substring = true))
    }
}
