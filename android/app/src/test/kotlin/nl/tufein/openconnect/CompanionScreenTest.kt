// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.WatchScreen
import nl.tufein.openconnect.watch.CompanionAssociation
import nl.tufein.openconnect.watch.GarminBleUi
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.WatchUi
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v2.4.0 (B3): under the background switch, and only while it is on and a watch is remembered, the
 * watch card has a separate opt-in row for pairing the watch for background sync. It shows whether
 * the watch is paired, and on a phone that cannot pair it says so instead of offering the button.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class CompanionScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private fun tagged(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8", paired = true)

    private fun show(ui: WatchUi, onAssociate: (android.app.Activity) -> Unit = {}, onDisassociate: () -> Unit = {}) {
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onCompanionAssociate = onAssociate,
                    onCompanionDisassociate = onDisassociate,
                )
            }
        }
    }

    @Test
    fun theRowAppearsOnlyWithARememberedWatchAndTheBackgroundSwitchOn() {
        show(WatchUi(garmin = GarminBleUi(remembered = fenix, background = true, companionAvailable = true)))
        rule.onNodeWithTag("watch-companion").performScrollTo().assertIsEnabled()
        rule.onNodeWithTag("watch-companion-line").performScrollTo()
            .assertTextEquals("Not paired: tap to pair the watch above, so it can sync with the app closed.")

        show(WatchUi(garmin = GarminBleUi(remembered = fenix, background = false, companionAvailable = true)))
        rule.waitForIdle()
        assertTrue(!tagged("watch-companion"), "no row while the background switch is off")

        show(WatchUi(garmin = GarminBleUi(remembered = null, background = true, companionAvailable = true)))
        rule.waitForIdle()
        assertTrue(!tagged("watch-companion"), "no row without a remembered watch")
    }

    @Test
    fun tappingPairAsksForTheAssociationAndTappingStopRemovesIt() {
        var associateCalls = 0
        var ui by mutableStateOf(WatchUi(garmin = GarminBleUi(remembered = fenix, background = true, companionAvailable = true)))
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onCompanionAssociate = { associateCalls++ },
                    onCompanionDisassociate = { ui = ui.copy(garmin = ui.garmin.copy(companion = CompanionAssociation.None)) },
                )
            }
        }
        rule.onNodeWithTag("watch-companion").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(1, associateCalls, "the pairing flow starts with the activity")

        ui = ui.copy(garmin = ui.garmin.copy(companion = CompanionAssociation.Associated(fenix.address, "7")))
        rule.waitForIdle()
        rule.onNodeWithTag("watch-companion").performScrollTo()
        assertTrue(rule.onAllNodesWithText("Stop background pairing").fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithTag("watch-companion-line").performScrollTo()
            .assertTextEquals("Paired: the watch can sync with the app closed.")
        rule.onNodeWithTag("watch-companion").performClick()
        rule.waitForIdle()
        assertEquals(CompanionAssociation.None, ui.garmin.companion, "tapping stop removes the pairing")
    }

    @Test
    fun aPhoneThatCannotPairSaysSoInsteadOfOfferingTheButton() {
        show(WatchUi(garmin = GarminBleUi(remembered = fenix, background = true, companionAvailable = false)))
        rule.onNodeWithTag("watch-companion").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("watch-companion-line").performScrollTo()
            .assertTextEquals("Background pairing needs Android 13 or newer; this phone keeps the three-hour check.")
    }
}
