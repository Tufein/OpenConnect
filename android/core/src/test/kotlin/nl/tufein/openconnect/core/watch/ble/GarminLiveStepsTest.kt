// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.57.0: the steps a Garmin watch has counted today, live. The packet is read as Gadgetbridge reads it (the steps and
 * the day's goal as two unsigned little-endian 32-bit numbers behind the handle); the session registers the service only
 * when the app asks, and keeps going when the watch refuses, sends something unreadable or the listener fails. A real
 * watch has not confirmed any of it yet.
 */
class GarminLiveStepsTest {
    private val phone = PhoneIdentity("Stefan's phone", "Google", "Pixel 9")
    private val scheduler = ExecutorScheduler()
    private val watches = ArrayList<FakeGarminWatch>()
    private val log = CopyOnWriteArrayList<String>()
    private val heard = CopyOnWriteArrayList<Pair<Int, Int?>>()

    @AfterTest
    fun stop() {
        watches.forEach { it.shutdown() }
        scheduler.shutdown()
    }

    private fun connect(watch: FakeGarminWatch, liveSteps: Boolean = true, onSteps: (Int, Int?) -> Unit = { s, g -> heard += s to g }): GarminBleSession {
        watches += watch
        val session = GarminBleSession(
            watch.pipe, phone, scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-30T09:00:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
        )
        session.liveSteps = liveSteps
        session.onSteps = onSteps
        watch.phone = session
        session.start()
        return session
    }

    /** Waits (a few seconds at most) until the watch has given the steps service a handle, or fails the test. */
    private fun waitForHandle(watch: FakeGarminWatch) {
        val end = System.nanoTime() + 5_000_000_000L
        while (watch.stepsHandle == 0 && System.nanoTime() < end) {
            watch.drain()
            Thread.sleep(10)
        }
        assertTrue(watch.stepsHandle != 0, "the watch gave the steps service a handle: $log")
        // the answer travels back on the watch's thread; let it land before the first packet goes out
        val settled = System.nanoTime() + 5_000_000_000L
        while (log.none { "real-time steps on handle" in it } && System.nanoTime() < settled) Thread.sleep(10)
        assertTrue(log.any { "real-time steps on handle" in it }, log.toString())
    }

    private fun payload(steps: Long, goal: Long?): ByteArray {
        val buf = ByteBuffer.allocate(if (goal == null) 4 else 8).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(steps.toInt())
        if (goal != null) buf.putInt(goal.toInt())
        return buf.array()
    }

    // --------------------------------------------------------------------------------------------- reading a packet

    @Test
    fun `a packet is the steps and the goal, unsigned and little endian`() {
        assertEquals(GarminLiveSteps.Reading(4321, 10_000), GarminLiveSteps.parse(payload(4321, 10_000)))
        // the bytes by hand, so the reader is not tested against the helper that writes: 0x000010E1 = 4321, 0x2710 = 10000
        assertEquals(
            GarminLiveSteps.Reading(4321, 10_000),
            GarminLiveSteps.parse(byteArrayOf(0xE1.toByte(), 0x10, 0, 0, 0x10, 0x27, 0, 0)),
        )
        assertEquals(GarminLiveSteps.Reading(0, 8_000), GarminLiveSteps.parse(payload(0, 8_000)), "a new day starts at zero")
    }

    @Test
    fun `a packet without a usable goal still gives the steps`() {
        assertEquals(GarminLiveSteps.Reading(250, null), GarminLiveSteps.parse(payload(250, null)), "four bytes: no goal")
        assertEquals(GarminLiveSteps.Reading(250, null), GarminLiveSteps.parse(payload(250, 0)), "a goal of zero is no goal")
        assertEquals(GarminLiveSteps.Reading(250, null), GarminLiveSteps.parse(payload(250, 0xFFFFFFFFL)), "an absurd goal is dropped")
        assertEquals(GarminLiveSteps.Reading(250, null), GarminLiveSteps.parse(payload(250, 1_000_001)))
        assertEquals(GarminLiveSteps.Reading(250, 1_000_000), GarminLiveSteps.parse(payload(250, 1_000_000)), "the limit itself is allowed")
    }

    @Test
    fun `a packet that is too short or has an impossible count is not a reading`() {
        assertNull(GarminLiveSteps.parse(ByteArray(0)))
        assertNull(GarminLiveSteps.parse(byteArrayOf(1, 2, 3)))
        assertNull(GarminLiveSteps.parse(payload(1_000_001, 10_000)), "more than a million steps in a day is a misread")
        assertNull(GarminLiveSteps.parse(payload(0xFFFFFFFFL, 10_000)), "the count is unsigned: all ones is not minus one")
        assertNotNull(GarminLiveSteps.parse(payload(1_000_000, 10_000)))
    }

    // ------------------------------------------------------------------------------------------- the session

    @Test
    fun `the steps service is not asked for unless the app switched it on`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch, liveSteps = false)
        session.awaitReady(5_000)
        watch.drain()
        Thread.sleep(100)
        watch.drain()
        assertEquals(0, watch.stepsRegistrations.get(), "no registration, so nothing else on the link changes")
        assertEquals(0, watch.stepsHandle)
        session.close()
    }

    @Test
    fun `the watch's steps reach the app with the goal each time they change`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch)
        session.awaitReady(5_000)
        waitForHandle(watch)
        assertEquals(1, watch.stepsRegistrations.get(), "registered once")

        watch.sendSteps(120, goal = 9_000)
        watch.sendSteps(131, goal = 9_000)
        watch.sendSteps(0, goal = 10_000)
        assertEquals(listOf(120 to 9_000, 131 to 9_000, 0 to 10_000), heard.toList())
        watch.sendSteps(4719, goal = 8123)
        assertEquals(4719 to 8123, heard.last())
        assertTrue(log.none { it.contains("4719") || it.contains("8123") }, "the log says that the service runs, never how many steps: $log")
        session.close()
    }

    @Test
    fun `a watch that refuses the service costs nothing`() {
        val watch = FakeGarminWatch(files = emptyMap(), refuseSteps = true)
        val session = connect(watch)
        session.awaitReady(5_000)
        val end = System.nanoTime() + 5_000_000_000L
        while (log.none { "real-time steps refused (status 2)" in it } && System.nanoTime() < end) {
            watch.drain()
            Thread.sleep(10)
        }
        assertTrue(log.any { "real-time steps refused (status 2)" in it }, log.toString())
        assertEquals(0, watch.stepsHandle)
        assertTrue(session.ready && !session.isEnded, "the link goes on")
        assertEquals(emptyList(), heard.toList())
        session.close()
    }

    @Test
    fun `a packet this app cannot read is skipped and logged once`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch)
        session.awaitReady(5_000)
        waitForHandle(watch)

        watch.sendStepsRaw(byteArrayOf(1, 2))
        watch.sendStepsRaw(byteArrayOf(3))
        watch.sendStepsRaw(payload(2_000_000, 10_000))
        assertEquals(emptyList(), heard.toList())
        assertEquals(1, log.count { "real-time steps: a packet of" in it }, "once per connection, not every few seconds: $log")

        watch.sendSteps(77, goal = 10_000)
        assertEquals(listOf(77 to 10_000), heard.toList(), "the next good packet still counts")
        session.close()
    }

    @Test
    fun `a listener that fails does not end the link or lose the next reading`() {
        val watch = FakeGarminWatch(files = emptyMap())
        var calls = 0
        val session = connect(watch, onSteps = { steps, goal ->
            calls++
            if (calls == 1) error("boom")
            heard += steps to goal
        })
        session.awaitReady(5_000)
        waitForHandle(watch)

        watch.sendSteps(10)
        assertTrue(log.any { "real-time steps: IllegalStateException" in it }, log.toString())
        assertFalse(session.isEnded)
        watch.sendSteps(11)
        assertEquals(listOf(11 to 10_000), heard.toList())
        session.close()
    }

    @Test
    fun `steps and heart rate can both run on one connection`() {
        val watch = FakeGarminWatch(files = emptyMap())
        watches += watch
        val session = GarminBleSession(
            watch.pipe, phone, scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-30T09:00:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
            heartRate = true,
        )
        session.liveSteps = true
        session.onSteps = { s, g -> heard += s to g }
        watch.phone = session
        session.start()
        session.awaitReady(5_000)
        val beats = CopyOnWriteArrayList<Int>()
        val stream = session.startHeartRate(onBpm = { bpm, _ -> beats += bpm })
        session.awaitHeartRate(2_000)
        waitForHandle(watch)

        watch.sendSteps(500)
        watch.sendHeartRate(66, 50)
        watch.drain()
        assertEquals(listOf(500 to 10_000), heard.toList(), "the steps handle is told apart from the heart-rate handle")
        // the watch also sends a reading of its own when the phone subscribes, on its own thread: that one may land before
        // or after this one (v1.62.0, seen once on CI as "expected 66 but was 80")
        assertTrue(66 in beats, "the heart-rate handle still carries heart rate: $beats")
        assertTrue(beats.all { it == 66 || it == watch.heartRateLevel }, "nothing from the steps handle reached heart rate: $beats")
        stream.close()
        session.close()
    }
}
