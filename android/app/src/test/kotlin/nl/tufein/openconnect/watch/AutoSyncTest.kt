// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.core.InMemoryRepository
import nl.tufein.openconnect.core.watch.InMemoryWatchSource
import nl.tufein.openconnect.core.watch.ble.GarminSyncRequest
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.61.0 (B21): the watch asks for a sync when it has something new, and the phone syncs, as Garmin Connect does after an
 * activity. The controller's side: which requests start a sync, that requests close together make one sync, the pause
 * between automatic syncs (doubled while they find nothing new, skipped for *Sync* chosen on the watch), a busy connection,
 * a failed sync, and the switch. How the request is read is in the core tests.
 */
class AutoSyncTest {
    private fun bytes(path: String): ByteArray =
        checkNotNull(AutoSyncTest::class.java.getResourceAsStream(path)) { "missing $path" }.readBytes()

    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8 - 47mm", paired = true)
    private val forerunner = GarminBleWatch("11:22:33:44:55:66", "Forerunner 965", paired = true)
    private val log = CopyOnWriteArrayList<String>()
    private val options = InMemoryGarminBleOptions()

    /** The controller's clock: the pause between automatic syncs is measured on it, the waiting itself is real. */
    @Volatile private var clock = Instant.parse("2026-11-30T09:00:00Z")

    private val activity = GarminSyncRequest(GarminSyncRequest.Type.AUTOMATIC, 1L shl GarminSyncRequest.ACTIVITIES)
    private val onWatch = GarminSyncRequest(GarminSyncRequest.Type.MANUAL, 0L)

    /** What a sync finds on the watch: new files by default, nothing when [empty]. */
    @Volatile private var empty = false
    private val opens = AtomicInteger()

    private fun source() = InMemoryWatchSource(
        "fenix 8",
        if (empty) emptyMap() else mapOf("Monitor/MONITOR_${opens.get()}.fit" to bytes("/watch/monitoring.fit")),
    )

    private val ble = FakeGarminBle { _, _ ->
        opens.incrementAndGet()
        OpenedWatch(source()) { }
    }

    /** v1.63.0: what the controller passed on for the watch when the switch changed. */
    private val switched = CopyOnWriteArrayList<Boolean>()

    private fun controller(
        link: GarminBleLink = ble,
        timings: AutoSyncTimings = AutoSyncTimings(settleMs = 20, cooldownMs = 1_000, maxCooldownMs = 8_000, retryMs = 100),
        find: FindTimings = FindTimings(answerMs = 5_000, ringMs = 5_000, closeGraceMs = 30),
    ) = WatchController(
        repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { ZoneId.of("Europe/Amsterdam") },
        now = { clock }, garminBle = link, garminMemory = InMemoryGarminWatchMemory(fenix, listOf(forerunner)),
        garminOptions = options, findTimings = find, autoSyncTimings = timings, log = { log += it },
        onAutoSyncChanged = { switched += it },
    )

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "gave up waiting for $what; log: $log" }
            Thread.sleep(10)
        }
    }

    private fun outcome(c: WatchController) = c.state.value.garmin.autoSyncSeen?.outcome

    @Test
    fun `a request from the current watch syncs it after a moment, and the card and the log follow`() {
        val c = controller()
        assertTrue(c.state.value.garmin.autoSync, "on by default")
        assertNull(c.state.value.garmin.autoSyncSeen, "the watch has not asked yet")

        c.watchAsksSync(fenix.address, activity)
        assertEquals(AutoSyncSeen(clock.toEpochMilli(), AutoSyncOutcome.WAITING), c.state.value.garmin.autoSyncSeen)

        waitUntil("the sync") { outcome(c) == AutoSyncOutcome.SYNCED }
        assertEquals(listOf(fenix.address), ble.opened.map { it.address }, "the current watch, through the same sync as the button")
        assertTrue(c.state.value.sync is SyncStatus.Done)
        assertEquals("auto sync: the watch asked, syncing", log.first())
        assertTrue(log.last().startsWith("auto sync: done, "), log.toString())
    }

    @Test
    fun `a request not worth a sync, from another watch, or with the switch off starts nothing`() {
        val c = controller()
        c.watchAsksSync(fenix.address, GarminSyncRequest(GarminSyncRequest.Type.AUTOMATIC, 1L shl 22))
        c.watchAsksSync(forerunner.address, activity)
        c.setWatchAutoSync(false)
        assertEquals(false, options.autoSync, "the switch is kept")
        c.watchAsksSync(fenix.address, activity)
        Thread.sleep(150)
        assertEquals(0, opens.get())
        assertNull(c.state.value.garmin.autoSyncSeen)
        assertTrue(log.isEmpty())
    }

    @Test
    fun `requests close together make one sync, and the next one waits for the pause`() {
        val c = controller()
        repeat(3) { c.watchAsksSync(fenix.address, activity) }
        waitUntil("the first sync") { outcome(c) == AutoSyncOutcome.SYNCED }
        Thread.sleep(100)
        assertEquals(1, opens.get(), "three requests, one sync")

        c.watchAsksSync(fenix.address, activity) // at once: the pause of a second is not over
        Thread.sleep(300)
        assertEquals(1, opens.get(), "waits for the pause")
        assertEquals(AutoSyncOutcome.WAITING, outcome(c))
        waitUntil("the second sync") { opens.get() == 2 && outcome(c) == AutoSyncOutcome.SYNCED }
    }

    @Test
    fun `a sync that found nothing new doubles the pause, and Sync chosen on the watch does not wait for it`() {
        val c = controller()
        empty = true
        c.watchAsksSync(fenix.address, activity)
        waitUntil("a sync that finds nothing") { outcome(c) == AutoSyncOutcome.SYNCED }
        assertEquals("auto sync: done, nothing new", log.last())

        // 1.5 s later on the clock: past the pause of 1 s, but not past the doubled one of 2 s
        clock = clock.plusMillis(1_500)
        c.watchAsksSync(fenix.address, activity)
        Thread.sleep(200)
        assertEquals(1, opens.get(), "the doubled pause is not over yet")

        // the person chose Sync on the watch: that one goes now, and takes the waiting request with it
        c.watchAsksSync(fenix.address, onWatch)
        waitUntil("the sync the person asked for") { opens.get() == 2 }
        waitUntil("its end") { outcome(c) == AutoSyncOutcome.SYNCED }
        Thread.sleep(700)
        assertEquals(2, opens.get(), "the request that waited was cancelled, not run as well")
    }

    @Test
    fun `a sync that found something new brings the pause back to normal`() {
        val c = controller()
        empty = true
        c.watchAsksSync(fenix.address, onWatch)
        waitUntil("a sync that finds nothing") { outcome(c) == AutoSyncOutcome.SYNCED }
        empty = false
        clock = clock.plusMillis(2_500) // past the doubled pause
        c.watchAsksSync(fenix.address, activity)
        waitUntil("a sync that finds something") { opens.get() == 2 && outcome(c) == AutoSyncOutcome.SYNCED }

        clock = clock.plusMillis(1_100) // past the normal pause of 1 s; a doubled one would make it wait 0.9 s more
        c.watchAsksSync(fenix.address, activity)
        Thread.sleep(400)
        assertEquals(3, opens.get(), "the third sync came without a doubled pause")
    }

    @Test
    fun `while find my watch holds the connection the sync tries once more, then gives up with a reason`() {
        val ringer = object : WatchRinger {
            override fun stop() = Unit

            override fun close() = Unit
        }
        val link = FakeGarminBle(findWatch = { _, _ -> ringer }) { _, _ -> error("no sync while the watch rings") }
        val c = controller(link)
        c.findMyWatch()
        c.watchAsksSync(fenix.address, activity)
        waitUntil("the second try to give up") { outcome(c) == AutoSyncOutcome.BUSY }
        assertTrue(link.opened.isEmpty())
        assertEquals(listOf("auto sync: skipped, the connection was busy"), log.toList())
        c.stopFindMyWatch()
    }

    @Test
    fun `switching it off stops a waiting sync and takes the line away`() {
        val c = controller()
        c.watchAsksSync(fenix.address, activity)
        waitUntil("the first sync") { outcome(c) == AutoSyncOutcome.SYNCED }
        c.watchAsksSync(fenix.address, activity) // waits for the pause
        assertEquals(AutoSyncOutcome.WAITING, outcome(c))

        c.setWatchAutoSync(false)
        assertNull(c.state.value.garmin.autoSyncSeen)
        Thread.sleep(1_300)
        assertEquals(1, opens.get(), "the waiting sync did not run")
        c.setWatchAutoSync(true)
        assertEquals(listOf(false, true), switched.toList(), "v1.63.0: each change is passed on for the watch")
    }

    @Test
    fun `a sync that fails says so on the card and in the log`() {
        val link = FakeGarminBle { _, _ -> throw WatchLinkException(WatchLinkException.Reason.NOT_FOUND, "out of reach") }
        val c = controller(link)
        c.watchAsksSync(fenix.address, activity)
        waitUntil("the failure") { outcome(c) == AutoSyncOutcome.FAILED }
        assertEquals("auto sync: failed (not_found)", log.last())
    }

    @Test
    fun `switching watches takes the line of the old one away`() {
        val c = controller()
        c.watchAsksSync(fenix.address, activity)
        waitUntil("the sync") { outcome(c) == AutoSyncOutcome.SYNCED }
        c.useGarmin(forerunner)
        assertNull(c.state.value.garmin.autoSyncSeen)
    }
}
