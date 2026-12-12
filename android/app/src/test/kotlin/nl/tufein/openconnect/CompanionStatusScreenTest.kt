// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.WatchScreen
import nl.tufein.openconnect.watch.CompanionState
import nl.tufein.openconnect.watch.GarminBleUi
import nl.tufein.openconnect.watch.GarminBleWatch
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
 * v2.4.1 (B3): under the background switch the Watch screen says where the CompanionDeviceManager association
 * stands. A failure shows the app's own line above Android's words and offers *Link again*; without a remembered
 * watch the (greyed) switch gets the hint that says why, instead of only looking disabled.
 * It sits in the root package next to the other Watch screen tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class CompanionStatusScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private fun tagged(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8", paired = true)

    private fun screen(ui: WatchUi, onRepair: () -> Unit = {}) {
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onCompanionRepair = onRepair,
                )
            }
        }
    }

    @Test
    fun aFailureShowsTheAppsLineTheSystemWordsAndLinkAgain() {
        var taps = 0
        screen(
            WatchUi(
                garmin = GarminBleUi(
                    remembered = fenix,
                    background = true,
                    companionState = CompanionState.Failed("the user turned this down"),
                ),
            ),
        ) { taps++ }

        rule.onNodeWithTag("watch-companion-status").performScrollTo()
            .assertTextContains("Android could not link the watch", substring = true)
        rule.onNodeWithTag("watch-companion-failed-detail").assertTextEquals("the user turned this down")

        rule.onNodeWithTag("watch-companion-repair").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(1, taps, "the button asks Android again")
    }

    @Test
    fun linkedSaysSoAndOffersNoButton() {
        screen(
            WatchUi(
                garmin = GarminBleUi(
                    remembered = fenix,
                    background = true,
                    companionState = CompanionState.Associated,
                ),
            ),
        )

        rule.onNodeWithTag("watch-companion-status").performScrollTo()
            .assertTextContains("Linked with Android", substring = true)
        assertTrue(!tagged("watch-companion-repair"), "nothing to ask again while it is linked")
    }

    @Test
    fun withoutAWatchTheLineSaysToSyncOneFirst() {
        screen(WatchUi())

        rule.onNodeWithTag("watch-companion-needs-watch").performScrollTo()
            .assertTextContains("First sync a watch over Bluetooth above", substring = true)
        assertTrue(!tagged("watch-companion-status"), "no standing to show without a watch")
        assertTrue(!tagged("watch-companion-repair"), "and nothing to link again")
    }
}
