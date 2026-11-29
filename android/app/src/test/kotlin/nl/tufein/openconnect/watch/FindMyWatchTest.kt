// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import nl.tufein.openconnect.core.InMemoryRepository
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.53.0 (B13): the phone makes the current watch ring. The controller's side: one round at a time, what the card says
 * in each state, and that a watch that never answers, refuses or cannot be reached ends the round with a reason instead of
 * a spinner that never stops. The Bluetooth messages are in the core tests.
 */
class FindMyWatchTest {
    private val fenix = GarminBleWatch("AA:BB:CC:DD:EE:FF", "fenix 8 - 47mm", paired = true)

    /** A ringer that notes what the controller did with it. */
    private class NoteRinger : WatchRinger {
        val stops = AtomicInteger()
        val closes = AtomicInteger()

        override fun stop() {
            stops.incrementAndGet()
        }

        override fun close() {
            closes.incrementAndGet()
        }
    }

    private val ringer = NoteRinger()
    private var listener: ((Boolean) -> Unit)? = null

    private val make: suspend (GarminBleWatch, (Boolean) -> Unit) -> WatchRinger = { _, onRinging ->
        listener = onRinging
        ringer
    }

    private fun link(error: Boolean = false) = FakeGarminBle(findWatch = if (error) null else make)

    private val timings = FindTimings(answerMs = 120, ringMs = 400, closeGraceMs = 30)

    private fun controller(ble: GarminBleLink, remembered: GarminBleWatch? = fenix) = WatchController(
        repo = InMemoryRepository(), usb = FakeUsb { error("no USB") }, ble = FakeBle(),
        scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined, zone = { ZoneId.of("Europe/Amsterdam") },
        garminBle = ble, garminMemory = InMemoryGarminWatchMemory(watch = remembered), findTimings = timings,
    )

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "gave up waiting for $what" }
            Thread.sleep(10)
        }
    }

    @Test
    fun `asking, ringing and stopping show on the card, and the connection is let go afterwards`() {
        val ble = link()
        val c = controller(ble)
        assertEquals(WatchFinding.IDLE, c.state.value.garmin.finding)

        c.findMyWatch()
        assertEquals(WatchFinding.ASKING, c.state.value.garmin.finding, "asking until the watch says it rings")
        assertEquals(listOf(fenix), ble.findOpened.toList(), "the current watch is the one asked")

        listener!!(true)
        assertEquals(WatchFinding.RINGING, c.state.value.garmin.finding)
        assertNull(c.state.value.garmin.findFailure)

        c.stopFindMyWatch()
        assertEquals(1, ringer.stops.get(), "the watch is asked to stop")
        assertEquals(WatchFinding.IDLE, c.state.value.garmin.finding)
        assertNull(c.state.value.garmin.findFailure, "stopping is nothing to complain about")
        waitUntil("the connection to be let go") { ringer.closes.get() == 1 }
    }

    @Test
    fun `a watch that says no ends the round with the reason`() {
        val c = controller(link())
        c.findMyWatch()
        listener!!(false)
        assertEquals(WatchFinding.IDLE, c.state.value.garmin.finding)
        assertEquals(FindFailure.REFUSED, c.state.value.garmin.findFailure)
        waitUntil("the connection to be let go") { ringer.closes.get() == 1 }
    }

    @Test
    fun `a watch that is found on the watch itself ends the round without a complaint`() {
        val c = controller(link())
        c.findMyWatch()
        listener!!(true)
        listener!!(false) // the person pressed a button on the watch
        assertEquals(WatchFinding.IDLE, c.state.value.garmin.finding)
        assertNull(c.state.value.garmin.findFailure)
    }

    @Test
    fun `a watch that never answers ends the round, and is asked to stop in case it answers late`() {
        val c = controller(link())
        c.findMyWatch()
        waitUntil("the silence to end the round") { c.state.value.garmin.finding == WatchFinding.IDLE }
        assertEquals(FindFailure.NO_ANSWER, c.state.value.garmin.findFailure)
        assertEquals(1, ringer.stops.get())
        waitUntil("the connection to be let go") { ringer.closes.get() == 1 }
    }

    @Test
    fun `a watch that rings is let go of when the minute is over`() {
        val c = controller(link())
        c.findMyWatch()
        listener!!(true)
        waitUntil("the round to end") { c.state.value.garmin.finding == WatchFinding.IDLE }
        assertNull(c.state.value.garmin.findFailure, "ringing for the whole time is a success")
        waitUntil("the connection to be let go") { ringer.closes.get() == 1 }
    }

    @Test
    fun `a watch that cannot be reached says so, and nothing is left running`() {
        val c = controller(link(error = true))
        c.findMyWatch()
        assertEquals(WatchFinding.IDLE, c.state.value.garmin.finding)
        assertEquals(FindFailure.CANNOT_CONNECT, c.state.value.garmin.findFailure)
        assertNull(c.state.value.garmin.step, "no connection step is left on the card")
        c.stopFindMyWatch() // nothing to stop, nothing breaks
    }

    @Test
    fun `without a remembered watch nothing is asked`() {
        val ble = link()
        val c = controller(ble, remembered = null)
        c.findMyWatch()
        assertEquals(WatchFinding.IDLE, c.state.value.garmin.finding)
        assertTrue(ble.findOpened.isEmpty())
    }

    @Test
    fun `only one round at a time, and late answers of an old round are ignored`() {
        val ble = link()
        val c = controller(ble)
        c.findMyWatch()
        c.findMyWatch()
        assertEquals(1, ble.findOpened.size, "a second tap while asking does not ask again")
        c.stopFindMyWatch()
        listener!!(true) // the watch answers after the person stopped
        assertEquals(WatchFinding.IDLE, c.state.value.garmin.finding)
        c.findMyWatch()
        assertEquals(2, ble.findOpened.size, "a new round can start after the old one ended")
        c.close()
        assertEquals(WatchFinding.IDLE, c.state.value.garmin.finding, "leaving the screen ends the round")
    }
}
