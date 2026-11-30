// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.58.0: the calories, floors, Body Battery and breathing a Garmin watch pushes while a phone is connected. The packets
 * are read as Gadgetbridge reads them; the session asks for the four services only when the app wants them, and keeps
 * going when the watch refuses one, sends something unreadable, closes one or the listener fails. A real watch has not
 * confirmed any of it yet.
 */
class GarminLiveStatsTest {
    private val phone = PhoneIdentity("Stefan's phone", "Google", "Pixel 9")
    private val scheduler = ExecutorScheduler()
    private val watches = ArrayList<FakeGarminWatch>()
    private val log = CopyOnWriteArrayList<String>()
    private val heard = CopyOnWriteArrayList<GarminLiveStats.Reading>()

    private val calories = MultiLink.SERVICE_REALTIME_CALORIES
    private val floors = MultiLink.SERVICE_REALTIME_FLOORS
    private val battery = MultiLink.SERVICE_REALTIME_BODY_BATTERY
    private val breathing = MultiLink.SERVICE_REALTIME_RESPIRATION

    @AfterTest
    fun stop() {
        watches.forEach { it.shutdown() }
        scheduler.shutdown()
    }

    private fun connect(
        watch: FakeGarminWatch,
        liveStats: Boolean = true,
        liveSteps: Boolean = false,
        onStat: (GarminLiveStats.Reading) -> Unit = { heard += it },
    ): GarminBleSession {
        watches += watch
        val session = GarminBleSession(
            watch.pipe, phone, scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-30T09:00:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
        )
        session.liveStats = liveStats
        session.onStat = onStat
        session.liveSteps = liveSteps
        watch.phone = session
        session.start()
        return session
    }

    /** Waits (a few seconds at most) until the watch has given [services] a handle and the phone has taken the answer in. */
    private fun waitForHandles(watch: FakeGarminWatch, services: List<Int> = GarminLiveStats.SERVICES) {
        val end = System.nanoTime() + 5_000_000_000L
        while (services.any { watch.statHandles[it] == null } && System.nanoTime() < end) {
            watch.drain()
            Thread.sleep(10)
        }
        assertTrue(services.all { watch.statHandles[it] != null }, "the watch gave every service a handle: $log")
        // the answers travel back on the watch's thread; let them land before the first packet goes out
        val settled = System.nanoTime() + 5_000_000_000L
        while (services.any { s -> log.none { "real-time ${GarminLiveStats.name(s)} on handle" in it } } && System.nanoTime() < settled) Thread.sleep(10)
        for (s in services) {
            assertTrue(log.any { "real-time ${GarminLiveStats.name(s)} on handle" in it }, log.toString())
        }
    }

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    // --------------------------------------------------------------------------------------------- reading packets

    @Test
    fun `calories are two unsigned little-endian numbers`() {
        // by hand: 0x0929 = 2345 total, 0x02A6 = 678 active
        assertEquals(
            GarminLiveStats.Calories(2345, 678),
            GarminLiveStats.parse(calories, bytes(0x29, 0x09, 0, 0, 0xA6, 0x02, 0, 0)),
        )
        assertEquals(GarminLiveStats.Calories(0, 0), GarminLiveStats.parse(calories, ByteArray(8)), "a new day starts at zero")
        assertEquals(
            GarminLiveStats.Calories(100_000, 100_000),
            GarminLiveStats.parse(calories, bytes(0xA0, 0x86, 0x01, 0, 0xA0, 0x86, 0x01, 0)),
            "the limit itself is allowed",
        )
    }

    @Test
    fun `calories that are too short or impossible are not a reading and a bad active part is dropped`() {
        assertNull(GarminLiveStats.parse(calories, ByteArray(0)))
        assertNull(GarminLiveStats.parse(calories, ByteArray(7)), "seven bytes are not two numbers")
        assertNull(GarminLiveStats.parse(calories, bytes(0xA1, 0x86, 0x01, 0, 0, 0, 0, 0)), "100001 kilocalories is a misread")
        assertNull(GarminLiveStats.parse(calories, bytes(0xFF, 0xFF, 0xFF, 0xFF, 0, 0, 0, 0)), "unsigned: all ones is not minus one")
        assertEquals(
            GarminLiveStats.Calories(500, null),
            GarminLiveStats.parse(calories, bytes(0xF4, 0x01, 0, 0, 0xFF, 0xFF, 0xFF, 0xFF)),
            "the total is good, the active part is not: keep the total",
        )
    }

    @Test
    fun `floors are three unsigned little-endian 16-bit numbers`() {
        assertEquals(GarminLiveStats.Floors(12, 9, 10), GarminLiveStats.parse(floors, bytes(12, 0, 9, 0, 10, 0)))
        // 0x0123 = 291 climbed: the high byte counts
        assertEquals(GarminLiveStats.Floors(291, 0, 10), GarminLiveStats.parse(floors, bytes(0x23, 0x01, 0, 0, 10, 0)))
        assertEquals(GarminLiveStats.Floors(3, 3, null), GarminLiveStats.parse(floors, bytes(3, 0, 3, 0, 0, 0)), "a goal of zero is no goal")
        assertEquals(
            GarminLiveStats.Floors(3, 3, null),
            GarminLiveStats.parse(floors, bytes(3, 0, 3, 0, 0x11, 0x27)),
            "10001 is not a goal",
        )
        assertEquals(
            GarminLiveStats.Floors(3, 3, 10_000),
            GarminLiveStats.parse(floors, bytes(3, 0, 3, 0, 0x10, 0x27)),
            "the limit itself is allowed",
        )
    }

    @Test
    fun `floors that are too short or impossible are not a reading`() {
        assertNull(GarminLiveStats.parse(floors, ByteArray(0)))
        assertNull(GarminLiveStats.parse(floors, ByteArray(5)))
        assertNull(GarminLiveStats.parse(floors, bytes(0xFF, 0xFF, 0, 0, 10, 0)), "unsigned: 65535 floors is a misread")
        assertNull(GarminLiveStats.parse(floors, bytes(0, 0, 0x11, 0x27, 10, 0)), "so is 10001 floors down")
    }

    @Test
    fun `body battery is a percent, and 127 means the watch does not know`() {
        assertEquals(GarminLiveStats.BodyBattery(63), GarminLiveStats.parse(battery, bytes(63)))
        assertEquals(GarminLiveStats.BodyBattery(0), GarminLiveStats.parse(battery, bytes(0)))
        assertEquals(GarminLiveStats.BodyBattery(100), GarminLiveStats.parse(battery, bytes(100, 99, 98)), "later bytes are not looked at")
        assertEquals(GarminLiveStats.NotKnown, GarminLiveStats.parse(battery, bytes(0x7F)))
        assertNull(GarminLiveStats.parse(battery, bytes(101)))
        assertNull(GarminLiveStats.parse(battery, bytes(0xFE)), "a negative charge is a misread, not a missing value")
        assertNull(GarminLiveStats.parse(battery, ByteArray(0)))
    }

    @Test
    fun `breathing is breaths per minute, and below zero means the watch does not know`() {
        assertEquals(GarminLiveStats.Breathing(14), GarminLiveStats.parse(breathing, bytes(14)))
        assertEquals(GarminLiveStats.Breathing(120), GarminLiveStats.parse(breathing, bytes(120)), "the limit itself is allowed")
        assertEquals(GarminLiveStats.NotKnown, GarminLiveStats.parse(breathing, bytes(0xFE)), "usually -2")
        assertEquals(GarminLiveStats.NotKnown, GarminLiveStats.parse(breathing, bytes(0xFF)))
        assertNull(GarminLiveStats.parse(breathing, bytes(0)), "no breathing at all is not a measurement")
        assertNull(GarminLiveStats.parse(breathing, bytes(121)))
        assertNull(GarminLiveStats.parse(breathing, ByteArray(0)))
    }

    @Test
    fun `a service that is not one of the four is not read`() {
        assertNull(GarminLiveStats.parse(MultiLink.SERVICE_REALTIME_STEPS, bytes(1, 0, 0, 0, 1, 0, 0, 0)))
        assertNull(GarminLiveStats.parse(99, bytes(1)))
        assertEquals(listOf(8, 9, 20, 21), GarminLiveStats.SERVICES)
    }

    // ------------------------------------------------------------------------------------------- what the app keeps

    @Test
    fun `the newest value of each kind is kept with its own time`() {
        var stats = LiveStats()
        assertTrue(stats.isEmpty)

        stats = stats.with(GarminLiveStats.Calories(100, 40), 1_000)
        stats = stats.with(GarminLiveStats.BodyBattery(80), 2_000)
        assertEquals(Seen(GarminLiveStats.Calories(100, 40), 1_000), stats.calories)
        assertEquals(Seen(80, 2_000), stats.bodyBattery)
        assertNull(stats.floors)
        assertNull(stats.breathing)
        assertFalse(stats.isEmpty)

        stats = stats.with(GarminLiveStats.Floors(2, 1, 10), 3_000).with(GarminLiveStats.Breathing(13), 3_500)
        stats = stats.with(GarminLiveStats.Calories(130, 60), 4_000)
        assertEquals(Seen(GarminLiveStats.Calories(130, 60), 4_000), stats.calories, "a newer reading replaces the older one")
        assertEquals(Seen(80, 2_000), stats.bodyBattery, "and leaves the others and their times alone")
        assertEquals(Seen(GarminLiveStats.Floors(2, 1, 10), 3_000), stats.floors)
        assertEquals(Seen(13, 3_500), stats.breathing)

        assertEquals(stats, stats.with(GarminLiveStats.NotKnown, 9_000), "a value the watch does not know changes nothing")
    }

    // ------------------------------------------------------------------------------------------- the session

    @Test
    fun `the four services are not asked for unless the app switched them on`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch, liveStats = false)
        session.awaitReady(5_000)
        watch.drain()
        Thread.sleep(100)
        watch.drain()
        assertEquals(emptyMap(), watch.statRegistrations.mapValues { it.value.get() }, "no registration, so nothing else on the link changes")
        assertTrue(watch.statHandles.isEmpty())
        session.close()
    }

    @Test
    fun `each service is registered once and its readings reach the app`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch)
        session.awaitReady(5_000)
        waitForHandles(watch)
        assertEquals(GarminLiveStats.SERVICES.associateWith { 1 }, watch.statRegistrations.mapValues { it.value.get() }, "once each")
        assertEquals(4, watch.statHandles.values.toSet().size, "four different handles")

        watch.sendStat(calories, bytes(0x29, 0x09, 0, 0, 0xA6, 0x02, 0, 0)) // 2345 and 678
        watch.sendStat(floors, bytes(12, 0, 9, 0, 10, 0))
        watch.sendStat(battery, bytes(63))
        watch.sendStat(breathing, bytes(14))
        assertEquals(
            listOf(
                GarminLiveStats.Calories(2345, 678),
                GarminLiveStats.Floors(12, 9, 10),
                GarminLiveStats.BodyBattery(63),
                GarminLiveStats.Breathing(14),
            ),
            heard.toList(),
            "each packet is told apart by its handle",
        )
        // the handles are 4 to 7; none of the measured numbers is one of them, so a number in a line of these services is a leak
        val ours = log.filter { it.startsWith("real-time") }
        assertTrue(ours.size >= 4, "one line per service: $log")
        assertTrue(
            ours.none { line -> listOf("2345", "678", "12", "9", "10", "63", "14").any { Regex("\\b$it\\b").containsMatchIn(line) } },
            "the log says that the services run, never what they measured: $log",
        )
        session.close()
    }

    @Test
    fun `a watch that refuses one service still gives the others`() {
        val watch = FakeGarminWatch(files = emptyMap(), refuseStats = setOf(floors))
        val session = connect(watch)
        session.awaitReady(5_000)
        waitForHandles(watch, listOf(calories, battery, breathing))
        val end = System.nanoTime() + 5_000_000_000L
        while (log.none { "real-time floors refused (status 2)" in it } && System.nanoTime() < end) {
            watch.drain()
            Thread.sleep(10)
        }
        assertTrue(log.any { "real-time floors refused (status 2)" in it }, log.toString())
        assertNull(watch.statHandles[floors])
        assertTrue(session.ready && !session.isEnded, "the link goes on")

        watch.sendStat(battery, bytes(50))
        assertEquals(listOf<GarminLiveStats.Reading>(GarminLiveStats.BodyBattery(50)), heard.toList())
        session.close()
    }

    @Test
    fun `an unreadable packet is skipped and logged once per service, and not-known values are silent`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch)
        session.awaitReady(5_000)
        waitForHandles(watch)

        watch.sendStat(floors, bytes(1, 2))
        watch.sendStat(floors, bytes(3))
        watch.sendStat(calories, bytes(1))
        watch.sendStat(battery, bytes(0x7F))
        watch.sendStat(breathing, bytes(0xFE))
        assertEquals(emptyList(), heard.toList())
        assertEquals(1, log.count { "real-time floors: a packet of" in it }, "once per service, not every few seconds: $log")
        assertEquals(1, log.count { "real-time calories: a packet of" in it }, log.toString())
        assertTrue(log.none { "real-time body battery: a packet" in it || "real-time breathing: a packet" in it }, "a value that is not known is not a fault: $log")

        watch.sendStat(floors, bytes(1, 0, 0, 0, 10, 0))
        assertEquals(listOf<GarminLiveStats.Reading>(GarminLiveStats.Floors(1, 0, 10)), heard.toList(), "the next good packet still counts")
        session.close()
    }

    @Test
    fun `a listener that fails does not end the link or lose the next reading`() {
        val watch = FakeGarminWatch(files = emptyMap())
        var calls = 0
        val session = connect(watch, onStat = { reading ->
            calls++
            if (calls == 1) error("boom")
            heard += reading
        })
        session.awaitReady(5_000)
        waitForHandles(watch)

        watch.sendStat(battery, bytes(70))
        assertTrue(log.any { "real-time body battery: IllegalStateException" in it }, log.toString())
        assertFalse(session.isEnded)
        watch.sendStat(battery, bytes(71))
        assertEquals(listOf<GarminLiveStats.Reading>(GarminLiveStats.BodyBattery(71)), heard.toList())
        session.close()
    }

    @Test
    fun `a service the watch closes stops reaching the app`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch)
        session.awaitReady(5_000)
        waitForHandles(watch)

        watch.closeStat(battery)
        val end = System.nanoTime() + 5_000_000_000L
        while (log.none { "the watch closed its real-time body battery" in it } && System.nanoTime() < end) Thread.sleep(10)
        assertTrue(log.any { "the watch closed its real-time body battery" in it }, log.toString())

        watch.sendStat(battery, bytes(60)) // still goes out on the old handle, which the phone no longer knows
        watch.sendStat(breathing, bytes(15))
        assertEquals(listOf<GarminLiveStats.Reading>(GarminLiveStats.Breathing(15)), heard.toList(), "the others carry on")
        assertFalse(session.isEnded)
        session.close()
    }

    @Test
    fun `steps and the four services can run on one connection`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val steps = CopyOnWriteArrayList<Pair<Int, Int?>>()
        watches += watch
        val session = GarminBleSession(
            watch.pipe, phone, scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-30T09:00:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
        )
        session.liveSteps = true
        session.onSteps = { s, g -> steps += s to g }
        session.liveStats = true
        session.onStat = { heard += it }
        watch.phone = session
        session.start()
        session.awaitReady(5_000)
        waitForHandles(watch)
        val end = System.nanoTime() + 5_000_000_000L
        while (watch.stepsHandle == 0 && System.nanoTime() < end) {
            watch.drain()
            Thread.sleep(10)
        }
        assertTrue(watch.stepsHandle != 0, log.toString())
        Thread.sleep(50)

        watch.sendSteps(500)
        watch.sendStat(breathing, bytes(12))
        watch.drain()
        assertEquals(listOf(500 to 10_000), steps.toList(), "the steps handle is told apart from the others")
        assertEquals(listOf<GarminLiveStats.Reading>(GarminLiveStats.Breathing(12)), heard.toList())
        session.close()
    }
}
