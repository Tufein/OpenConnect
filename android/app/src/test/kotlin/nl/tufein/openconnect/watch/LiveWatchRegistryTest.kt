// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import nl.tufein.openconnect.core.watch.ble.GarminFileAccess
import nl.tufein.openconnect.core.watch.ble.ExecutorScheduler
import nl.tufein.openconnect.core.watch.ble.GarminBlePipe
import nl.tufein.openconnect.core.watch.ble.GarminBleSession
import nl.tufein.openconnect.core.watch.ble.GarminInstalledApps
import nl.tufein.openconnect.core.watch.ble.MusicCommand
import nl.tufein.openconnect.core.watch.ble.NowPlaying
import nl.tufein.openconnect.core.watch.ble.PhoneIdentity
import nl.tufein.openconnect.core.watch.ble.PhoneMusic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** The one place where the notification connection and a sync find out about each other. */
class LiveWatchRegistryTest {
    private val files = object : GarminFileAccess {
        override fun listDirectory() = emptyList<nl.tufein.openconnect.core.watch.ble.GarminDirectoryEntry>()

        override fun download(index: Int) = ByteArray(0)
    }

    private fun live(
        address: String = "AA:BB:CC:DD:EE:FF",
        usable: () -> Boolean = { true },
        finish: () -> Unit = {},
        refresh: () -> Unit = {},
    ) = LiveWatchRegistry.Live(address, "fenix 8", files, usable, finish, refresh)

    @Test
    fun `nothing is shared until a connection is published`() {
        assertNull(LiveWatchRegistry().sharedFor("AA:BB:CC:DD:EE:FF"))
    }

    @Test
    fun `a published connection is shared with a sync for the same watch, whatever the case of the address`() {
        val registry = LiveWatchRegistry()
        val one = live()
        registry.publish(one)
        assertSame(one, registry.sharedFor("aa:bb:cc:dd:ee:ff"))
        assertNull(registry.sharedFor("11:22:33:44:55:66"), "another watch has its own connection")
    }

    @Test
    fun `a connection that no longer works is not shared`() {
        val registry = LiveWatchRegistry()
        var alive = true
        registry.publish(live(usable = { alive }))
        assertNotNull(registry.sharedFor("AA:BB:CC:DD:EE:FF"))
        alive = false
        assertNull(registry.sharedFor("AA:BB:CC:DD:EE:FF"))
    }

    @Test
    fun `closing the handle takes the connection away, but not a newer one`() {
        val registry = LiveWatchRegistry()
        val first = registry.publish(live())
        first.close()
        val second = live()
        val newer = registry.acquire(second.address).publish(second)
        first.close() // stale cleanup cannot remove the replacement
        assertSame(second, registry.sharedFor("AA:BB:CC:DD:EE:FF"))
        newer.close()
    }

    @Test
    fun `closing the only handle empties the registry`() {
        val registry = LiveWatchRegistry()
        registry.publish(live()).close()
        assertNull(registry.sharedFor("AA:BB:CC:DD:EE:FF"))
    }

    @Test
    fun `a sync through the shared connection can ask for a fresh charge`() {
        var asked = 0
        val registry = LiveWatchRegistry()
        registry.publish(live(refresh = { asked++ }))
        registry.sharedFor("AA:BB:CC:DD:EE:FF")?.refreshBattery()
        assertEquals(1, asked)
    }

    @Test
    fun `a sync is busy until it says it is done, and saying so twice counts once`() {
        val registry = LiveWatchRegistry()
        assertFalse(registry.syncBusy)
        val a = registry.beginSync()
        val b = registry.beginSync()
        assertTrue(registry.syncBusy)
        a.close()
        a.close()
        assertTrue(registry.syncBusy, "the other sync is still going")
        b.close()
        assertFalse(registry.syncBusy)
    }

    @Test
    fun `only one acquisition can establish while the address has no live connection`() {
        val registry = LiveWatchRegistry()
        val first = registry.acquire("AA:BB:CC:DD:EE:FF")
        val secondFuture = CompletableFuture<LiveWatchRegistry.Acquisition>()
        val thread = Thread { secondFuture.complete(registry.acquire("aa:bb:cc:dd:ee:ff")) }
        thread.start()

        try {
            assertFalse(secondFuture.isDone, "the second caller must wait for the first establishment")
            val live = live()
            val owner = first.publish(live)
            val second = secondFuture.get(2, TimeUnit.SECONDS)
            try {
                assertSame(live, second.live, "the waiter borrows the session the first caller published")
            } finally {
                second.close()
                owner.close()
            }
        } finally {
            first.close()
            thread.join(2_000)
        }
    }

    @Test
    fun `closing a live owner defers shutdown until its last borrower releases`() {
        val registry = LiveWatchRegistry()
        var shutdowns = 0
        val gate = registry.beginSync()
        val owner = registry.acquire("AA:BB:CC:DD:EE:FF").publish(live()) {
            shutdowns++
            gate.close()
        }
        val borrower = registry.acquire("aa:bb:cc:dd:ee:ff")
        assertTrue(registry.syncBusy, "a standalone HR owner holds the notification retry gate")

        owner.close()
        owner.close()
        assertNull(registry.sharedFor("AA:BB:CC:DD:EE:FF"), "an owner-closed Live cannot get new borrowers")
        assertEquals(0, shutdowns, "an in-flight sync keeps using its borrowed GATT")

        val nextFuture = CompletableFuture<LiveWatchRegistry.Acquisition>()
        val nextThread = Thread { nextFuture.complete(registry.acquire("11:22:33:44:55:66")) }
        nextThread.start()
        assertFalse(nextFuture.isDone, "a replacement GATT waits while the old borrowed session is draining")
        borrower.close()
        borrower.close()
        assertEquals(1, shutdowns, "shutdown runs exactly once after the last borrower")
        assertFalse(registry.syncBusy, "the notification retry gate opens after owner shutdown")
        val next = nextFuture.get(2, TimeUnit.SECONDS)
        try {
            assertNull(next.live, "once shutdown finishes, the next caller reserves a fresh connection")
        } finally {
            next.close()
            nextThread.join(2_000)
        }
    }

    @Test
    fun `an abandoned reservation cannot consume the next acquisition reservation`() {
        val registry = LiveWatchRegistry()
        val abandoned = registry.acquire("AA:BB:CC:DD:EE:FF")
        abandoned.close()
        val next = registry.acquire("11:22:33:44:55:66")
        assertFailsWith<IllegalStateException> { abandoned.publish(live()) }
        abandoned.close()
        val liveB = live(address = "11:22:33:44:55:66")
        val owner = next.publish(liveB)
        assertSame(liveB, registry.sharedFor("11:22:33:44:55:66"))
        owner.close()
        assertNull(registry.sharedFor("11:22:33:44:55:66"))
    }

    @Test
    fun `a reservation is global and a different address cannot establish beside it`() {
        val registry = LiveWatchRegistry()
        val first = registry.acquire("AA:BB:CC:DD:EE:FF")
        val secondFuture = CompletableFuture<LiveWatchRegistry.Acquisition>()
        val thread = Thread {
            try {
                secondFuture.complete(registry.acquire("11:22:33:44:55:66"))
            } catch (e: Throwable) {
                secondFuture.completeExceptionally(e)
            }
        }
        thread.start()

        try {
            assertFalse(secondFuture.isDone, "a different address waits for the one global GATT reservation")
            val liveA = live()
            val owner = first.publish(liveA)
            val failure = runCatching { secondFuture.get(2, TimeUnit.SECONDS) }.exceptionOrNull()
            assertTrue(failure?.cause is LiveWatchRegistry.ConnectionBusyException, "$failure")
            assertSame(liveA, registry.sharedFor("AA:BB:CC:DD:EE:FF"), "address B cannot overwrite address A")
            assertNull(registry.sharedFor("11:22:33:44:55:66"))
            owner.close()
        } finally {
            first.close()
            thread.join(2_000)
        }
    }

    @Test
    fun `a different address cannot overwrite a published live connection`() {
        val registry = LiveWatchRegistry()
        val liveA = live()
        val owner = registry.publish(liveA)
        try {
            assertFailsWith<LiveWatchRegistry.ConnectionBusyException> {
                registry.acquire("11:22:33:44:55:66")
            }
            assertFailsWith<LiveWatchRegistry.ConnectionBusyException> {
                registry.publish(live(address = "11:22:33:44:55:66"))
            }
            assertSame(liveA, registry.sharedFor("AA:BB:CC:DD:EE:FF"))
        } finally {
            owner.close()
        }
    }

    @Test
    fun `sync borrowers on a shared live are serialized`() {
        val registry = LiveWatchRegistry()
        val live = live()
        registry.publish(live)
        val first = registry.acquire("AA:BB:CC:DD:EE:FF", serializeSync = true)
        val secondFuture = CompletableFuture<LiveWatchRegistry.Acquisition>()
        val thread = Thread { secondFuture.complete(registry.acquire("AA:BB:CC:DD:EE:FF", serializeSync = true)) }
        thread.start()

        try {
            assertFalse(secondFuture.isDone, "two directory/sync conversations must not overlap on one session")
            first.close()
            val second = secondFuture.get(2, TimeUnit.SECONDS)
            try {
                assertSame(live, second.live)
            } finally {
                second.close()
            }
        } finally {
            first.close()
            thread.join(2_000)
        }
    }

    @Test
    fun `a sync borrows the exact live file session and can finish sync on it`() {
        val registry = LiveWatchRegistry()
        var finishes = 0
        val live = live(finish = { finishes++ })
        val owner = registry.acquire("AA:BB:CC:DD:EE:FF").publish(live)
        val sync = registry.acquire("AA:BB:CC:DD:EE:FF", serializeSync = true)
        try {
            assertSame(live.files, sync.live?.files)
            sync.live?.finishSync()
            assertEquals(1, finishes)
        } finally {
            sync.close()
            owner.close()
        }
    }

    @Test
    fun `an unhealthy connection cannot be published`() {
        val registry = LiveWatchRegistry()
        val acquisition = registry.acquire("AA:BB:CC:DD:EE:FF")
        try {
            kotlin.test.assertFailsWith<IllegalStateException> {
                acquisition.publish(live(usable = { false }))
            }
        } finally {
            acquisition.close()
        }
        assertNull(registry.sharedFor("AA:BB:CC:DD:EE:FF"))
        val next = registry.acquire("AA:BB:CC:DD:EE:FF")
        try {
            assertNull(next.live)
        } finally {
            next.close()
        }
    }

    @Test
    fun `standalone HR live forwards session commands instead of silently ignoring them`() {
        val scheduler = ExecutorScheduler()
        val session = GarminBleSession(
            pipe = GarminBlePipe { },
            phone = PhoneIdentity("phone", "maker", "model"),
            scheduler = scheduler,
            heartRate = true,
        )
        try {
            val live = liveForSession(
                address = "AA:BB:CC:DD:EE:FF",
                name = "fenix 8",
                files = files,
                session = session,
                usable = { !session.isEnded },
                refreshBattery = {},
                restart = {},
            )
            val ringing: (Boolean) -> Unit = {}
            assertFalse(live.ring(true, ringing), "a session before handshake is not ready to ring")
            assertSame(ringing, session.onWatchRinging, "find-watch listener is installed on the HR session")

            val apps: (GarminInstalledApps.Listing?) -> Unit = {}
            assertFalse(live.askApps(apps), "a session before handshake is not ready to list apps")
            assertSame(apps, session.onInstalledApps, "Connect IQ listener is installed on the HR session")

            assertFalse(live.tellTime(), "time updates return the session's not-ready outcome")
            val _ = live.changeAutoUpload(false)
            assertFalse(session.autoUpload, "the setting change reaches the HR session")

            val player = object : PhoneMusic {
                override fun perform(command: MusicCommand) = false
                override fun watch(onChange: (NowPlaying) -> Unit) = AutoCloseable { }
            }
            live.changeMusic(player)
            assertSame(player, session.music, "music changes reach the HR session")
            assertFalse(live.supportsNotifications, "an HR-only connection cannot masquerade as notification-capable")
        } finally {
            session.close()
            scheduler.shutdown()
        }
    }
}
