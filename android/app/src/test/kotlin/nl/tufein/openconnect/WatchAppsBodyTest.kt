// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import nl.tufein.openconnect.core.watch.ble.GarminInstalledApps
import nl.tufein.openconnect.core.watch.ble.GarminInstalledApps.App
import nl.tufein.openconnect.core.watch.ble.GarminInstalledApps.Kind
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.WatchAppsBody
import nl.tufein.openconnect.ui.watchAppSize
import nl.tufein.openconnect.watch.AppsFailure
import nl.tufein.openconnect.watch.WatchAppsUi
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * v1.60.0 (B20): the body of the *Connect IQ apps on the watch* card on its own: the button and what it says while asking,
 * the reasons when no list comes, the free space, the apps grouped by kind with their version and size, and the watch's
 * own apps counted and shown only on request.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class WatchAppsBodyTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val listing = GarminInstalledApps.Listing(
        apps = listOf(
            App("Crystal", Kind.WATCH_FACE, version = 12, sizeBytes = 98_304, disabled = false, favorite = true, builtIn = false),
            App("Spotify", Kind.MUSIC, version = 410, sizeBytes = 5_400_000, disabled = false, favorite = false, builtIn = false),
            App("Weather Radar", Kind.WIDGET, version = null, sizeBytes = null, disabled = true, favorite = false, builtIn = false),
            App("Run", Kind.ACTIVITY, version = null, sizeBytes = null, disabled = false, favorite = false, builtIn = true),
        ),
        freeBytes = 52_428_800,
        freeSlots = 18,
    )

    private fun show(ui: WatchAppsUi, watchName: String? = "fenix 8 - 47mm", busy: Boolean = false, onList: () -> Unit = {}) {
        rule.setContent {
            OpenConnectTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) { WatchAppsBody(ui, watchName, busy, onList) }
            }
        }
    }

    private fun line(tag: String) = rule.onNodeWithTag(tag).performScrollTo()

    /** A button keeps its tag on the outside and its click (and so whether it is enabled) on the one child inside. */
    private fun button(tag: String) = line(tag).onChild()

    @Test
    fun withoutAWatchThereIsNothingToAsk() {
        show(WatchAppsUi(), watchName = null)
        line("watch-apps-no-watch").assertTextEquals("Sync your watch over Bluetooth first; then the phone can ask it which apps it has.")
        rule.onNodeWithTag("watch-apps-list").assertDoesNotExist()
    }

    @Test
    fun theButtonAsksTheScreen() {
        var asked = 0
        show(WatchAppsUi(), onList = { asked++ })
        button("watch-apps-list").assertIsEnabled().assertTextEquals("Show the apps").performClick()
        rule.waitForIdle()
        assertEquals(1, asked)
    }

    @Test
    fun whileAskingTheButtonSaysSoAndWaits() {
        show(WatchAppsUi(asking = true))
        button("watch-apps-list").assertIsNotEnabled().assertTextEquals("Asking the watch…")
    }

    @Test
    fun aSyncOnTheLinkMakesTheButtonWait() {
        show(WatchAppsUi(), busy = true)
        button("watch-apps-list").assertIsNotEnabled()
    }

    @Test
    fun aFailureSaysWhyAndAnOlderListStays() {
        show(WatchAppsUi(listing = listing, failure = AppsFailure.NO_ANSWER))
        line("watch-apps-failure").assertTextContains("The watch did not answer.", substring = true)
        button("watch-apps-list").assertTextEquals("Ask again")
        line("watch-apps-kind-watch_face").assertTextEquals("Watch faces (1)")
    }

    @Test
    fun theListIsGroupedByKindWithTheFreeSpaceAndTheWatchesOwnAppsOnRequest() {
        show(WatchAppsUi(listing = listing, atMillis = 1_700_000_000_000L))
        line("watch-apps-free").assertTextContains("50.0 MB free, room for 18 more apps, asked at ", substring = true)
        line("watch-apps-kind-watch_face").assertTextEquals("Watch faces (1)")
        rule.onNodeWithText("Crystal, version 12, 96 KB, favourite").performScrollTo()
        line("watch-apps-kind-widget").assertTextEquals("Widgets and glances (1)")
        rule.onNodeWithText("Weather Radar, switched off").performScrollTo()
        line("watch-apps-kind-music").assertTextEquals("Music (1)")
        rule.onNodeWithText("Spotify, version 410, 5.1 MB").performScrollTo()
        rule.onNodeWithTag("watch-apps-none").assertDoesNotExist()

        line("watch-apps-own").assertTextEquals("Plus 1 of the watch's own apps and activities.")
        rule.onNodeWithTag("watch-apps-own-kind-activity").assertDoesNotExist()
        button("watch-apps-show-own").assertTextEquals("Show the watch's own too").performClick()
        line("watch-apps-own-kind-activity").assertTextEquals("Activities (1)")
        rule.onNodeWithText("Run").performScrollTo()
        button("watch-apps-show-own").assertTextEquals("Only the Connect IQ apps")
    }

    @Test
    fun aWatchWithOnlyItsOwnAppsSaysThereAreNoConnectIqAppsYet() {
        val own = listing.copy(apps = listing.apps.filter { it.builtIn }, freeSlots = 1)
        show(WatchAppsUi(listing = own))
        line("watch-apps-none").assertTextEquals("No Connect IQ apps on this watch yet.")
        line("watch-apps-free").assertTextEquals("50.0 MB free, room for 1 more app")
    }

    @Test
    fun sizesAreKilobytesBelowAMegabyteAndMegabytesAbove() {
        assertEquals("0 KB", watchAppSize(0))
        assertEquals("1 KB", watchAppSize(1_000))
        assertEquals("1023 KB", watchAppSize(1023L * 1024))
        assertEquals("1.0 MB", watchAppSize(1024L * 1024 - 1), "what would round to 1024 KB is a megabyte")
        assertEquals("1.0 MB", watchAppSize(1024L * 1024))
    }
}
