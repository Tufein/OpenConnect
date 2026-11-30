// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.core.watch.ble.GarminFileAccess
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import nl.tufein.openconnect.watch.LiveWatchRegistry
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * v1.62.0 (B22) through the real app: Android's broadcast for a new time zone reaches the open notification connection,
 * which tells the watch; and a phone without a container yet builds none for it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = OpenConnectApp::class)
class WatchClockBroadcastTest {
    private val app get() = ApplicationProvider.getApplicationContext<OpenConnectApp>()

    private val files = object : GarminFileAccess {
        override fun listDirectory() = emptyList<nl.tufein.openconnect.core.watch.ble.GarminDirectoryEntry>()

        override fun download(index: Int) = ByteArray(0)
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + 15_000_000_000L
        while (!condition()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.nanoTime() >= deadline) fail("Timed out waiting for $message")
            Thread.sleep(10)
        }
    }

    @Test
    fun aNewTimeZoneOnThePhoneReachesTheOpenConnection() {
        app.deleteDatabase("openconnect.db")
        app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) })
        app.containerOverride = AppContainer(repository = SqliteRepository(app), settings = settings, usb = FakeUsb { error("no USB") }, ble = FakeBle())
        val container = app.container
        val tells = AtomicInteger()
        container.liveRegistry.publish(
            LiveWatchRegistry.Live(
                "AA:BB:CC:DD:EE:FF", "fenix 8", files, usable = { true }, finishSync = {},
                tellTime = { tells.incrementAndGet(); true },
            ),
        )
        await("the tell for the connection coming up") { tells.get() == 1 }

        app.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
        await("the tell for the new zone") { tells.get() == 2 }
        assertTrue(container.forwardTrail.flow.value.any { it.text == "time: the phone's time zone changed" })
    }

    @Test
    fun aClockChangeBeforeTheAppBuiltItsPartsBuildsNothing() {
        app.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
        // the container is built lazily, on the first screen or job; a broadcast must not be that first thing
        val field = OpenConnectApp::class.java.getDeclaredField("containerLazy").apply { isAccessible = true }
        assertEquals(false, (field.get(app) as Lazy<*>).isInitialized())
    }
}
