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
 * v1.61.0 (B21): the watch's SYNCHRONIZATION message (GFDI 5037), which says it has something new. Read as Gadgetbridge's
 * SynchronizationMessage reads it; worth a sync on the same rule (activities, workouts, activity summaries, sleep, or the
 * person chose *Sync* on the watch). Before v1.61.0 the session only acknowledged it.
 */
class GarminSyncRequestTest {
    private val scheduler = ExecutorScheduler()
    private val watch = FakeGarminWatch(files = emptyMap())
    private val log = CopyOnWriteArrayList<String>()

    @AfterTest
    fun stop() {
        watch.shutdown()
        scheduler.shutdown()
    }

    private fun bits(vararg bit: Int): Long = bit.fold(0L) { mask, b -> mask or (1L shl b) }

    /** The payload the watch sends: the type, the size of the mask, then the mask, little endian. */
    private fun payload(type: Int, mask: Long, size: Int = 8): ByteArray =
        byteArrayOf(type.toByte(), size.toByte()) + ByteArray(size) { i -> (mask ushr (8 * i)).toByte() }

    private fun message(type: Int, mask: Long, size: Int = 8) = GfdiMessage(GfdiType.SYNCHRONIZATION, payload(type, mask, size))

    // ------------------------------------------------------------------------------ reading the message

    @Test
    fun `the type and the kinds of file are read from the mask`() {
        val request = GarminSyncRequest.parse(payload(1, bits(GarminSyncRequest.ACTIVITIES, GarminSyncRequest.SLEEP)))!!
        assertEquals(GarminSyncRequest.Type.AUTOMATIC, request.type)
        assertEquals(listOf("activities", "sleep"), request.kinds)
        assertTrue(request.worthSyncing)

        val manual = GarminSyncRequest.parse(payload(0, 0L))!!
        assertEquals(GarminSyncRequest.Type.MANUAL, manual.type)
        assertEquals(emptyList(), manual.kinds)
        assertTrue(manual.worthSyncing, "the person chose Sync on the watch: always worth it")

        assertEquals(GarminSyncRequest.Type.OTHER, GarminSyncRequest.parse(payload(2, 0L))!!.type)
    }

    @Test
    fun `only activities, workouts, activity summaries and sleep are worth an automatic sync`() {
        for (bit in listOf(GarminSyncRequest.WORKOUTS, GarminSyncRequest.ACTIVITIES, GarminSyncRequest.ACTIVITY_SUMMARY, GarminSyncRequest.SLEEP)) {
            assertTrue(GarminSyncRequest(GarminSyncRequest.Type.AUTOMATIC, bits(bit)).worthSyncing, "bit $bit")
        }
        // settings, goals, the user profile, metrics and the HRV status wait for the next sync, as in Gadgetbridge
        val notWorth = GarminSyncRequest(GarminSyncRequest.Type.AUTOMATIC, bits(1, 2, 11, 22, 36))
        assertFalse(notWorth.worthSyncing)
        assertEquals(listOf("settings", "goals", "user profile", "metrics", "hrv status"), notWorth.kinds)
        assertFalse(GarminSyncRequest(GarminSyncRequest.Type.OTHER, 0L).worthSyncing)
    }

    @Test
    fun `a four-byte mask is read without sign, and bits without a name are left out of the kinds`() {
        val request = GarminSyncRequest.parse(payload(1, bits(5, 31), size = 4))!!
        assertEquals(bits(5, 31), request.mask, "bit 31 is bit 31, not every bit above it as well")
        assertEquals(listOf("activities"), request.kinds)
    }

    @Test
    fun `what is not a request this app can read gives none`() {
        assertNull(GarminSyncRequest.parse(byteArrayOf()))
        assertNull(GarminSyncRequest.parse(byteArrayOf(1)))
        assertNull(GarminSyncRequest.parse(byteArrayOf(3, 8) + ByteArray(8)), "an unknown type")
        assertNull(GarminSyncRequest.parse(byteArrayOf(1, 2, 0, 0)), "a mask of two bytes")
        assertNull(GarminSyncRequest.parse(byteArrayOf(1, 8, 0, 0, 0)), "a mask cut short")
    }

    // ------------------------------------------------------------------------------ in a session with the fake watch

    private fun connect(): GarminBleSession {
        val session = GarminBleSession(
            watch.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-30T09:00:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
        )
        watch.phone = session
        session.start()
        session.awaitReady(5_000)
        return session
    }

    private fun answersTo(type: Int) = watch.fromPhone.filter { it.type == GfdiType.RESPONSE && it.reader().short() == type }

    private fun settle() {
        watch.drain()
        Thread.sleep(100)
        watch.drain()
    }

    @Test
    fun `a request worth a sync reaches the app after the watch got its acknowledgement, and the log names only the kinds`() {
        val session = connect()
        val heard = CopyOnWriteArrayList<GarminSyncRequest>()
        session.onSyncWanted = { heard += it }

        watch.say(message(1, bits(GarminSyncRequest.ACTIVITIES)))
        settle()

        assertEquals(listOf(GarminSyncRequest(GarminSyncRequest.Type.AUTOMATIC, bits(GarminSyncRequest.ACTIVITIES))), heard.toList())
        assertEquals(GfdiStatus.ACK, answersTo(GfdiType.SYNCHRONIZATION).single().payload[2].toInt(), "the watch still gets its ACK")
        assertTrue(log.any { it == "the watch asks for a sync (automatic: activities)" }, log.joinToString("\n"))
        session.close()
    }

    @Test
    fun `a request not worth a sync is acknowledged and logged, and the app does not hear it`() {
        val session = connect()
        val heard = CopyOnWriteArrayList<GarminSyncRequest>()
        session.onSyncWanted = { heard += it }

        watch.say(message(1, bits(11, 22)))
        settle()

        assertTrue(heard.isEmpty())
        assertEquals(1, answersTo(GfdiType.SYNCHRONIZATION).size)
        assertTrue(log.any { it == "the watch has something new (automatic: user profile, metrics); that waits for the next sync" }, log.joinToString("\n"))
    }

    @Test
    fun `a request that comes before anyone listens is handed over when the app starts listening, once`() {
        val session = connect()
        watch.say(message(0, 0L))
        watch.say(message(1, bits(GarminSyncRequest.SLEEP)))
        settle()

        val heard = CopyOnWriteArrayList<GarminSyncRequest>()
        session.onSyncWanted = { heard += it }
        assertEquals(listOf(GarminSyncRequest(GarminSyncRequest.Type.AUTOMATIC, bits(GarminSyncRequest.SLEEP))), heard.toList(), "the latest one")

        session.onSyncWanted = { heard += it }
        assertEquals(1, heard.size, "a held request is handed over only once")
        session.onSyncWanted = null
        watch.say(message(0, 0L))
        settle()
        assertEquals(1, heard.size, "nobody listens: it is held again")
    }

    @Test
    fun `an unreadable request and a failing listener cost the watch nothing`() {
        val session = connect()
        session.onSyncWanted = { error("the app had a bad moment") }

        watch.say(GfdiMessage(GfdiType.SYNCHRONIZATION, byteArrayOf(1, 3, 0, 0, 0)))
        watch.say(message(0, 0L))
        settle()

        assertEquals(2, answersTo(GfdiType.SYNCHRONIZATION).size, "both answered")
        assertTrue(log.any { it == "the watch asked for a sync in a way this app cannot read (5 bytes)" })
        assertTrue(log.any { it == "sync request: IllegalStateException" })
        assertEquals(80, session.awaitBattery(2_000), "the session still answers afterwards")
        session.close()
    }

    @Test
    fun `the watch check counts the request as asked and the app's sync lines as works or went wrong`() {
        assertEquals(WatchFeature.AUTO_SYNC to FeatureState.ASKED, WatchFeatureCheck.classify("the watch asks for a sync (automatic: activities)"))
        assertEquals(WatchFeature.AUTO_SYNC to FeatureState.WORKS, WatchFeatureCheck.classify("auto sync: done, 2 new"))
        assertEquals(WatchFeature.AUTO_SYNC to FeatureState.PROBLEM, WatchFeatureCheck.classify("auto sync: failed (NOT_FOUND)"))
        assertEquals(WatchFeature.AUTO_SYNC to FeatureState.PROBLEM, WatchFeatureCheck.classify("the watch asked for a sync in a way this app cannot read (5 bytes)"))
        assertEquals(WatchFeature.AUTO_SYNC to FeatureState.PROBLEM, WatchFeatureCheck.classify("sync request: IllegalStateException"))
        assertNull(WatchFeatureCheck.classify("the watch has something new (automatic: metrics); that waits for the next sync"))
    }
}
