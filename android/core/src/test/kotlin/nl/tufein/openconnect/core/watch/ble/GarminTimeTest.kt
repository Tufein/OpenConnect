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
 * v1.62.0 (B22): the watch keeps the phone's time and time zone, as with Garmin Connect. The phone tells the watch its time
 * changed (system event TIME_UPDATED, as Gadgetbridge's `onSetTime`); the watch then asks for the time and gets the zone
 * the phone has at that moment.
 */
class GarminTimeTest {
    private val scheduler = ExecutorScheduler()
    private val watch = FakeGarminWatch(files = emptyMap())
    private val log = CopyOnWriteArrayList<String>()

    /** The phone's zone, which the test changes as a trip would. */
    @Volatile private var zone: ZoneId = ZoneId.of("Europe/Amsterdam")
    private val at = Instant.parse("2026-11-30T09:00:00Z")

    @AfterTest
    fun stop() {
        watch.shutdown()
        scheduler.shutdown()
    }

    private fun session() = GarminBleSession(
        watch.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
        now = { at }, zone = { zone }, log = { log += it },
    ).also { watch.phone = it }

    private fun connect(): GarminBleSession = session().also {
        it.start()
        it.awaitReady(5_000)
    }

    private fun settle() {
        watch.drain()
        Thread.sleep(100)
        watch.drain()
    }

    private fun events() = watch.fromPhone.filter { it.type == GfdiType.SYSTEM_EVENT }.map { SystemEvent.entries[it.payload[0].toInt()] }

    /** The offset (in seconds) of the phone's answer to the watch's time question with reference [reference]. */
    private fun answeredOffset(reference: Int): Int {
        val answer = watch.fromPhone.last { it.type == GfdiType.RESPONSE && it.reader().short() == GfdiType.CURRENT_TIME_REQUEST }.reader()
        answer.short()
        assertEquals(GfdiStatus.ACK, answer.byte())
        assertEquals(reference, answer.int())
        assertEquals(at.epochSecond - 631065600L, answer.int().toLong(), "the phone's time, counted from Garmin's epoch")
        return answer.int()
    }

    @Test
    fun `telling the watch sends TIME_UPDATED after the handshake and says so in the log`() {
        val session = connect()
        settle()
        assertFalse(SystemEvent.TIME_UPDATED in events(), "the handshake itself is unchanged")

        assertTrue(session.tellTimeChanged())
        settle()
        assertEquals(SystemEvent.TIME_UPDATED, events().last())
        assertTrue(log.contains("time: told the watch the phone's time changed"), log.joinToString("\n"))
        session.close()
    }

    @Test
    fun `before the handshake and after the end there is nothing to tell`() {
        val waiting = session()
        assertFalse(waiting.tellTimeChanged(), "not started")
        assertTrue(watch.fromPhone.none { it.type == GfdiType.SYSTEM_EVENT })

        val session = connect()
        session.close()
        assertFalse(session.tellTimeChanged(), "closed")
        assertFalse(log.contains("time: told the watch the phone's time changed"))
    }

    @Test
    fun `after a trip the watch asks again and gets the new zone`() {
        val session = connect()
        watch.say(GfdiMessage.build(GfdiType.CURRENT_TIME_REQUEST) { int(7) })
        settle()
        assertEquals(3600, answeredOffset(7), "Amsterdam in November is an hour ahead of UTC")

        zone = ZoneId.of("America/New_York")
        assertTrue(session.tellTimeChanged())
        watch.say(GfdiMessage.build(GfdiType.CURRENT_TIME_REQUEST) { int(8) }) // what the watch does after TIME_UPDATED
        settle()
        assertEquals(-5 * 3600, answeredOffset(8), "the zone the phone has now, not the one it had at the start")

        val timeLines = log.filter { it.startsWith("time: ") }
        assertEquals(
            listOf(
                "time: the watch asked for the time; answered with UTC+01:00",
                "time: told the watch the phone's time changed",
                "time: the watch asked for the time; answered with UTC-05:00",
            ),
            timeLines,
        )
        session.close()
    }

    @Test
    fun `the log names only the offset from UTC`() {
        assertEquals("UTC", GarminBleSession.utcOffset(0))
        assertEquals("UTC+01:00", GarminBleSession.utcOffset(3600))
        assertEquals("UTC-03:30", GarminBleSession.utcOffset(-12_600))
        assertEquals("UTC+05:45", GarminBleSession.utcOffset(20_700))
        assertEquals("UTC+14:00", GarminBleSession.utcOffset(14 * 3600))
    }

    @Test
    fun `the watch check counts the phone telling as asked and the watch's question as works`() {
        assertEquals(WatchFeature.TIME to FeatureState.ASKED, WatchFeatureCheck.classify("time: told the watch the phone's time changed"))
        assertEquals(WatchFeature.TIME to FeatureState.WORKS, WatchFeatureCheck.classify("sync: time: the watch asked for the time; answered with UTC"))
        assertNull(WatchFeatureCheck.classify("time: the phone's time zone changed"), "what the phone noticed is not the watch's part")
        assertNull(WatchFeatureCheck.classify("sync: real-time steps: 1234"), "a real-time line is not about the time")
        assertEquals("time", WatchFeature.TIME.key)
        assertTrue(WatchFeature.TIME.ordinal > WatchFeature.AUTO_SYNC.ordinal, "added after the older ones, so the copied check keeps its order")
    }
}
