// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.core.watch.ble.GarminSyncRequest
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.WatchScreen
import nl.tufein.openconnect.watch.AutoSyncOutcome
import nl.tufein.openconnect.watch.AutoSyncSeen
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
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
 * v1.61.0 (B21): the watch card has a *Sync when the watch asks* switch (on by default) and, under it, a line that says
 * when the watch last asked and what became of it. And the app passes what the open connection hears to the controller.
 * It sits in the root package next to the other Watch screen tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class AutoSyncScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private fun tagged(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private val at = 1_700_000_000_000L

    @Test
    fun theSwitchIsOnAndSaysItNeedsTheOpenConnectionAndTheLineSaysTheWatchHasNotAskedYet() {
        val calls = mutableListOf<Boolean>()
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = WatchUi(),
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                    onWatchAutoSync = { calls += it },
                )
            }
        }
        rule.onNodeWithTag("watch-auto-sync").performScrollTo()
        assertTrue(rule.onAllNodesWithText("Sync when the watch asks").fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("notifications keep the connection", substring = true).fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithTag("watch-auto-sync-last").performScrollTo().assertTextEquals("The watch has not asked since the app started.")
        rule.onNodeWithTag("watch-auto-sync").performClick()
        rule.waitForIdle()
        assertEquals(listOf(false), calls, "on by default, so a tap switches it off")
    }

    @Test
    fun eachOutcomeHasItsOwnWordsAndTheLineGoesWhenTheSwitchIsOff() {
        var ui by mutableStateOf(WatchUi(garmin = GarminBleUi(autoSyncSeen = AutoSyncSeen(at, AutoSyncOutcome.WAITING))))
        rule.setContent {
            OpenConnectTheme {
                WatchScreen(
                    ui = ui,
                    onBack = {}, onSearchUsb = {}, onRead = {}, onScan = {}, onConnect = {}, onStopLive = {}, onSaveLive = {},
                    onReadFolder = {},
                )
            }
        }
        val words = mapOf(
            AutoSyncOutcome.WAITING to "syncing in a moment.",
            AutoSyncOutcome.SYNCING to "syncing now.",
            AutoSyncOutcome.SYNCED to "synced.",
            AutoSyncOutcome.FAILED to "the sync did not work (see above).",
            AutoSyncOutcome.BUSY to "skipped, the connection was busy. The next request tries again.",
        )
        for ((outcome, end) in words) {
            ui = WatchUi(garmin = GarminBleUi(autoSyncSeen = AutoSyncSeen(at, outcome)))
            rule.waitForIdle()
            rule.onNodeWithTag("watch-auto-sync-last").performScrollTo()
                .assertTextContains("The watch asked at ", substring = true)
                .assertTextContains(end, substring = true)
        }
        ui = WatchUi(garmin = GarminBleUi(autoSync = false, autoSyncSeen = AutoSyncSeen(at, AutoSyncOutcome.SYNCED)))
        rule.waitForIdle()
        assertTrue(!tagged("watch-auto-sync-last"), "no line while the switch is off")
    }

    @Test
    fun whatTheOpenConnectionHearsReachesTheWatchController() {
        val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8 - 47mm", paired = true)
        settings.garminWatch.save(fenix)
        val container = AppContainer(repository = SqliteRepository(app), settings = settings, usb = FakeUsb { error("no USB") }, ble = FakeBle())
        assertTrue(container.watch.state.value.garmin.autoSync, "on by default, read from the settings")

        container.liveRegistry.onSyncWanted(fenix.address, GarminSyncRequest(GarminSyncRequest.Type.AUTOMATIC, 1L shl GarminSyncRequest.ACTIVITIES))
        assertEquals(AutoSyncOutcome.WAITING, container.watch.state.value.garmin.autoSyncSeen?.outcome, "the controller heard the watch ask")

        // v1.63.0 (B23): the open connection tells the watch whether it may upload by itself when the switch changes
        val told = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        val files = object : nl.tufein.openconnect.core.watch.ble.GarminFileAccess {
            override fun listDirectory() = emptyList<nl.tufein.openconnect.core.watch.ble.GarminDirectoryEntry>()

            override fun download(index: Int) = ByteArray(0)
        }
        container.liveRegistry.publish(
            nl.tufein.openconnect.watch.LiveWatchRegistry.Live(
                fenix.address, fenix.name, files, usable = { true }, finishSync = {},
                changeAutoUpload = { on -> told += on; true },
            ),
        )

        // switching it off is kept in the settings and stops the sync that was waiting (no Bluetooth in this test)
        container.watch.setWatchAutoSync(false)
        assertEquals(listOf(false), told.toList(), "the watch hears it over the open connection")
        assertEquals(false, settings.garminBle.autoSync)
        assertEquals(null, container.watch.state.value.garmin.autoSyncSeen)
        assertEquals(false, SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) }).garminBle.autoSync, "still off after a restart")
    }
}
