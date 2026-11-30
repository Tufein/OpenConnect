// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeGarminBle
import nl.tufein.openconnect.watch.FakeUsb
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.OpenedWatch
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * v1.59.0: the *Watch check* card on the real Watch screen. The lines go into the app's trail (as the Bluetooth side writes
 * them), the card shows what they say once it is opened, the copy button puts the list on the clipboard and *Start over*
 * empties it. The single lines and the body on its own are tested in WatchFeatureCheckTest, WatchCheckTest and
 * [WatchCheckBodyTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class WatchCheckScreenTest : AppTestBase() {
    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8", paired = true)

    private fun launch() = launchFresh { app ->
        val settings = SettingsStore(app)
        settings.garminWatch.save(fenix)
        app.containerOverride = AppContainer(
            SqliteRepository(app), settings,
            FakeUsb { OpenedWatch(nl.tufein.openconnect.core.watch.InMemoryWatchSource("x", emptyMap())) { } }, FakeBle(),
            garminBle = FakeGarminBle(),
        )
    }

    private fun trail() = ApplicationProvider.getApplicationContext<OpenConnectApp>().container.forwardTrail

    @Test
    fun whatTheTrailSaysShowsUpOnTheFoldedCardAndCanBeCopiedAndCleared() {
        launch()
        trail().add("sync: watch: fenix 8 Pro 006-B4536-00, software 21.19, protocol 112, recognised as fenix 8")
        trail().add("sync: real-time steps on handle 4")
        trail().add("sync: real-time steps: the first reading arrived")
        trail().add("weather: none to send (network)")

        waitForText("Connect watch")
        clickText("Connect watch")
        scrollToText("Watch check")
        assertFalse(hasText("Copy the check", substring = false), "the card starts folded")
        clickText("Watch check")
        scrollToText("Watch: fenix 8 Pro", substring = true)
        scrollToText("[x] Live steps: works (", substring = true)
        scrollToText("[!] Weather: went wrong (", substring = true)
        assertTrue(hasText("[ ] Music controls: not seen yet", substring = false))

        // a line that arrives while the card is open moves its feature at once
        trail().add("ringing for the watch")
        scrollToText("[x] Find my phone: works (", substring = true)

        clickText("Copy the check")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val copied = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
        assertTrue(copied.startsWith("Cercis ${BuildConfig.VERSION_NAME} watch check\nwatch: fenix 8 Pro 006-B4536-00"), copied)
        assertTrue("\nlive_steps: works (" in copied, copied)
        assertTrue("\nweather: problem (" in copied, copied)
        assertTrue("\nfind_phone: works (" in copied, copied)
        assertTrue("\nmusic: not seen" in copied, copied)
        assertFalse("network" in copied, "the reason stays in the log, the check only says that it went wrong: $copied")

        clickText("Start over")
        scrollToText("No watch has introduced itself since the app started.")
        assertTrue(hasText("[ ] Live steps: not seen yet", substring = false))
    }
}
