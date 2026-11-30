// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.watch.ble.GarminFileType
import nl.tufein.openconnect.core.watch.ble.GarminInstalledApps
import nl.tufein.openconnect.core.watch.ble.GarminInstalledApps.App
import nl.tufein.openconnect.core.watch.ble.GarminInstalledApps.Kind
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * v1.60.0 (B20): the phone asks the current watch which Connect IQ apps it has. The controller's side: one question at a
 * time, the list kept with the time it came, a reason instead of a spinner when it does not come, an old list kept when a
 * new question fails, and a list never shown for a watch it did not come from. The Bluetooth messages are in the core tests.
 */
class WatchAppsTest {
    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8 - 47mm", paired = true)
    private val forerunner = GarminBleWatch("11:22:33:44:55:66", "Forerunner 965", paired = true)
    private val at = Instant.parse("2026-11-30T09:15:00Z")

    private val listing = GarminInstalledApps.Listing(
        apps = listOf(
            App("Crystal", Kind.WATCH_FACE, version = 12, sizeBytes = 98_304, disabled = false, favorite = true, builtIn = false),
            App("Run", Kind.ACTIVITY, version = null, sizeBytes = null, disabled = false, favorite = false, builtIn = true),
        ),
        freeBytes = 52_428_800,
        freeSlots = 18,
    )

    private fun controller(ble: GarminBleLink, memory: GarminWatchMemory = InMemoryGarminWatchMemory(fenix)) = WatchController(
        repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { ZoneId.of("Europe/Amsterdam") },
        garminBle = ble, garminMemory = memory, now = { at },
        findTimings = FindTimings(answerMs = 5_000, ringMs = 5_000, closeGraceMs = 30),
    )

    @Test
    fun `the list of the current watch is kept with the time it came`() {
        val ble = FakeGarminBle(apps = { listing })
        val c = controller(ble)
        assertEquals(WatchAppsUi(), c.state.value.garmin.apps, "nothing is asked before the person asks")

        c.listWatchApps()

        assertEquals(listOf(fenix), ble.appsOpened.toList(), "the current watch is the one asked")
        val apps = c.state.value.garmin.apps
        assertSame(listing, apps.listing)
        assertEquals(at.toEpochMilli(), apps.atMillis)
        assertFalse(apps.asking)
        assertNull(apps.failure)
        assertNull(c.state.value.garmin.step, "no connection step is left on the card")
    }

    @Test
    fun `while the watch is asked the card says so, and a second press asks nothing more`() {
        val answer = CompletableDeferred<GarminInstalledApps.Listing>()
        val ble = FakeGarminBle(apps = { answer.await() })
        val c = controller(ble)

        c.listWatchApps()
        assertTrue(c.state.value.garmin.apps.asking)
        c.listWatchApps()
        assertEquals(1, ble.appsOpened.size, "one question at a time")

        answer.complete(listing)
        assertFalse(c.state.value.garmin.apps.asking)
        assertSame(listing, c.state.value.garmin.apps.listing)
    }

    @Test
    fun `no answer, an unreadable answer and no connection each give their own reason`() {
        val cases = listOf(
            WatchAppsException(unreadable = false, message = "no answer") to AppsFailure.NO_ANSWER,
            WatchAppsException(unreadable = true, message = "unreadable") to AppsFailure.UNREADABLE,
            WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "out of reach") to AppsFailure.CANNOT_CONNECT,
            IllegalStateException("a link that broke in a way nobody foresaw") to AppsFailure.CANNOT_CONNECT,
        )
        for ((thrown, expected) in cases) {
            val c = controller(FakeGarminBle(apps = { throw thrown }))
            c.listWatchApps()
            val apps = c.state.value.garmin.apps
            assertEquals(expected, apps.failure, "for ${thrown.message}")
            assertFalse(apps.asking, "the spinner stops for ${thrown.message}")
            assertNull(apps.listing)
            assertNull(c.state.value.garmin.step)
        }
    }

    @Test
    fun `a link without the question at all is a connection that could not be made`() {
        val c = controller(FakeGarminBle(apps = null))
        c.listWatchApps()
        assertEquals(AppsFailure.CANNOT_CONNECT, c.state.value.garmin.apps.failure)
    }

    @Test
    fun `a failed second question keeps the first list, and a good one clears the reason`() {
        var fail = false
        val c = controller(FakeGarminBle(apps = { if (fail) throw WatchAppsException(false, "silent") else listing }))
        c.listWatchApps()
        fail = true
        c.listWatchApps()
        assertSame(listing, c.state.value.garmin.apps.listing, "an older list is better than none")
        assertEquals(AppsFailure.NO_ANSWER, c.state.value.garmin.apps.failure)

        fail = false
        c.listWatchApps()
        assertNull(c.state.value.garmin.apps.failure)
        assertSame(listing, c.state.value.garmin.apps.listing)
    }

    @Test
    fun `an answer that comes after the person switched watches is dropped`() {
        val answer = CompletableDeferred<GarminInstalledApps.Listing>()
        val c = controller(FakeGarminBle(apps = { answer.await() }), InMemoryGarminWatchMemory(fenix, listOf(forerunner)))

        c.listWatchApps()
        c.useGarmin(forerunner)
        assertEquals(forerunner, c.state.value.garmin.remembered)
        assertTrue(c.state.value.garmin.apps.asking, "the button waits for the question still on its way")

        answer.complete(listing)
        assertEquals(WatchAppsUi(), c.state.value.garmin.apps, "the fenix's apps are not shown for the Forerunner")
    }

    @Test
    fun `switching or forgetting the watch clears its list`() {
        val c = controller(FakeGarminBle(apps = { listing }), InMemoryGarminWatchMemory(fenix, listOf(forerunner)))
        c.listWatchApps()
        assertSame(listing, c.state.value.garmin.apps.listing)

        c.useGarmin(fenix) // the same watch: its list stays
        assertSame(listing, c.state.value.garmin.apps.listing)

        c.useGarmin(forerunner)
        assertEquals(WatchAppsUi(), c.state.value.garmin.apps)

        c.listWatchApps()
        c.forgetGarmin()
        assertEquals(WatchAppsUi(), c.state.value.garmin.apps)
    }

    @Test
    fun `while find my watch holds the link the question waits, and while asking nothing else starts`() = runBlocking {
        val ringer = object : WatchRinger {
            override fun stop() = Unit

            override fun close() = Unit
        }
        val answer = CompletableDeferred<GarminInstalledApps.Listing>()
        val ble = FakeGarminBle(findWatch = { _, _ -> ringer }, apps = { answer.await() })
        val c = controller(ble)

        c.findMyWatch()
        c.listWatchApps()
        assertEquals(AppsFailure.BUSY, c.state.value.garmin.apps.failure)
        assertTrue(ble.appsOpened.isEmpty(), "the watch is not asked while it is being found")
        c.stopFindMyWatch()

        c.listWatchApps()
        assertNull(c.state.value.garmin.apps.failure, "a new question clears the old reason")
        c.findMyWatch()
        assertEquals(1, ble.findOpened.size, "find my watch waits while the apps are asked")
        val send = c.sendFiles(listOf(WatchUpload("Lus.fit", GarminFileType.COURSES, ByteArray(8))))
        assertEquals(SendOutcome.Busy, send)
        assertTrue(ble.uploadOpened.isEmpty())

        answer.complete(listing)
        assertSame(listing, c.state.value.garmin.apps.listing)
    }

    @Test
    fun `without a remembered watch nothing is asked`() {
        val ble = FakeGarminBle(apps = { listing })
        val c = controller(ble, InMemoryGarminWatchMemory())
        c.listWatchApps()
        assertTrue(ble.appsOpened.isEmpty())
        assertEquals(WatchAppsUi(), c.state.value.garmin.apps)
    }
}
