// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.53.0 (B13): the phone makes the watch ring. The questions are checked byte for byte against what Gadgetbridge's
 * `GarminSupport.onFindDevice` builds from Garmin's `gdi_find_my_watch.proto`; the watch's answers are built here by hand
 * from the same field numbers. A real fenix 8 has not been seen answering yet.
 */
class GarminFindWatchTest {
    private val scheduler = ExecutorScheduler()
    private val watch = FakeGarminWatch(files = emptyMap())
    private val log = CopyOnWriteArrayList<String>()
    private val rings = CopyOnWriteArrayList<Boolean>()

    @AfterTest
    fun stop() {
        watch.shutdown()
        scheduler.shutdown()
    }

    private fun hex(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    // The watch's side, built by hand: Smart.find_my_watch_service (12) { find_response (2) | cancel_response (4) | cancel_request (3) }

    private fun findResponse(status: Int?) = ProtoWriter.bytes(12, ProtoWriter.bytes(2, status?.let { ProtoWriter.number(1, it.toLong()) } ?: ByteArray(0)))

    private fun cancelResponse(status: Int?) = ProtoWriter.bytes(12, ProtoWriter.bytes(4, status?.let { ProtoWriter.number(1, it.toLong()) } ?: ByteArray(0)))

    private val cancelFromWatch = ProtoWriter.bytes(12, ProtoWriter.bytes(3, ByteArray(0)))

    @Test
    fun `the questions are the bytes Gadgetbridge sends`() {
        // Smart { find_my_watch_service (12) { find_request (1) { timeout (1): 60 } } }
        assertContentEquals(hex(0x62, 0x04, 0x0A, 0x02, 0x08, 0x3C), GarminFindWatch.question(true))
        // Smart { find_my_watch_service (12) { cancel_request (3) {} } }
        assertContentEquals(hex(0x62, 0x02, 0x1A, 0x00), GarminFindWatch.question(false))
        assertContentEquals(hex(0x62, 0x04, 0x0A, 0x02, 0x08, 0x1E), GarminFindWatch.question(true, 30))
        assertContentEquals(GarminFindWatch.question(true, 1), GarminFindWatch.question(true, -5), "a timeout below one second becomes one second")
        assertEquals(60, GarminFindWatch.DEFAULT_TIMEOUT_SEC)
    }

    @Test
    fun `what the watch says is read as an event, and nothing else is guessed`() {
        assertEquals(GarminFindWatch.Event.RINGING, GarminFindWatch.read(findResponse(100)))
        assertEquals(GarminFindWatch.Event.RINGING, GarminFindWatch.read(findResponse(null)), "no status is the same as OK")
        assertEquals(GarminFindWatch.Event.REFUSED, GarminFindWatch.read(findResponse(200)))
        assertEquals(GarminFindWatch.Event.STOPPED, GarminFindWatch.read(cancelResponse(100)))
        assertEquals(GarminFindWatch.Event.REFUSED, GarminFindWatch.read(cancelResponse(200)))
        assertEquals(GarminFindWatch.Event.FOUND_ON_WATCH, GarminFindWatch.read(cancelFromWatch))
        assertEquals(GarminFindWatch.Event.OTHER, GarminFindWatch.read(GarminFindWatch.question(true)), "our own question is nothing the watch says")
        assertEquals(GarminFindWatch.Event.OTHER, GarminFindWatch.read(ProtoWriter.bytes(12, ByteArray(0))))
        assertNull(GarminFindWatch.read(GarminProtobuf.BATTERY_QUESTION), "another service is not about this")
        assertNull(GarminFindWatch.read(ByteArray(0)))
        assertNull(GarminFindWatch.read(hex(0xFF, 0xFF, 0xFF)), "half a message ends the reading, it never throws")
    }

    // ------------------------------------------------------------------------------ with a pretend watch

    private fun connect(): GarminBleSession {
        val session = GarminBleSession(
            watch.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-29T16:00:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
        )
        session.onWatchRinging = { rings += it }
        watch.phone = session
        session.start()
        session.awaitReady(5_000)
        settle()
        return session
    }

    private fun settle() {
        watch.drain()
        Thread.sleep(120)
        watch.drain()
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "gave up waiting for $what; log: $log" }
            Thread.sleep(20)
        }
    }

    /** The watch's confirmations of the phone's protobuf answers: request id, then "kept" or "discarded". */
    private fun confirmations() = watch.fromPhone.filter { it.type == GfdiType.RESPONSE && it.reader().short() == GfdiType.PROTOBUF_RESPONSE }

    @Test
    fun `asking the watch to ring and to stop reaches the app after each answer`() {
        val session = connect()
        assertTrue(session.findWatch(true))
        waitUntil("the question") { watch.protobufQuestions.size == 1 }
        val ask = watch.protobufQuestions.last()
        assertContentEquals(GarminFindWatch.question(true), ask.data)
        assertTrue(rings.isEmpty(), "nothing is claimed before the watch answers")

        watch.say(GarminProtobuf.response(ask.requestId, findResponse(100)))
        waitUntil("ringing") { rings.toList() == listOf(true) }
        assertTrue(log.contains("find my watch: asked the watch to ring"))
        assertTrue(log.contains("find my watch: the watch is ringing"))
        settle()
        val kept = confirmations().last().reader().also { it.short(); it.byte() }
        assertEquals(ask.requestId, kept.short(), "the phone confirms the answer to its own question as kept")
        kept.int()
        assertEquals(GarminProtobuf.CHUNK_KEPT, kept.byte())

        assertTrue(session.findWatch(false))
        waitUntil("the cancel") { watch.protobufQuestions.size == 2 }
        val cancel = watch.protobufQuestions.last()
        assertContentEquals(GarminFindWatch.question(false), cancel.data)
        assertTrue(cancel.requestId != ask.requestId, "each question has its own id")
        watch.say(GarminProtobuf.response(cancel.requestId, cancelResponse(100)))
        waitUntil("stopped") { rings.toList() == listOf(true, false) }
        assertTrue(log.contains("find my watch: the watch stopped ringing"))
        session.close()
    }

    @Test
    fun `a watch that says no is not ringing`() {
        val session = connect()
        session.findWatch(true)
        waitUntil("the question") { watch.protobufQuestions.size == 1 }
        watch.say(GarminProtobuf.response(watch.protobufQuestions.last().requestId, findResponse(200)))
        waitUntil("refused") { rings.toList() == listOf(false) }
        assertTrue(log.contains("find my watch: the watch said no"))
        session.close()
    }

    @Test
    fun `the person stopping it on the watch is told to the app, and the watch gets the usual answer`() {
        val session = connect()
        watch.say(GfdiMessage.build(GfdiType.PROTOBUF_REQUEST) { short(0x0777); int(0); int(cancelFromWatch.size); int(cancelFromWatch.size); bytes(cancelFromWatch) })
        waitUntil("found") { rings.toList() == listOf(false) }
        assertTrue(log.contains("find my watch: the watch was found (stopped on the watch)"))
        assertTrue(log.any { it.startsWith(GarminProtobuf.LOG_PREFIX) && "find_my_watch_service" in it && "cancel_request" in it }, "log: $log")
        settle()
        assertTrue(watch.fromPhone.any { it.type == GfdiType.PROTOBUF_RESPONSE || (it.type == GfdiType.RESPONSE && it.reader().short() == GfdiType.PROTOBUF_REQUEST) })
        session.close()
    }

    @Test
    fun `an answer that is not to our question is not taken for one`() {
        val session = connect()
        session.findWatch(true)
        waitUntil("the question") { watch.protobufQuestions.size == 1 }
        watch.say(GarminProtobuf.response(0x7001, findResponse(100)))
        settle()
        assertTrue(rings.isEmpty())
        session.close()
    }

    @Test
    fun `a listener that fails costs neither the link nor the answer`() {
        val session = connect()
        session.onWatchRinging = { error("the app had a bad moment") }
        session.findWatch(true)
        waitUntil("the question") { watch.protobufQuestions.size == 1 }
        watch.say(GarminProtobuf.response(watch.protobufQuestions.last().requestId, findResponse(100)))
        waitUntil("the log") { log.any { it == "find my watch: IllegalStateException" } }
        assertTrue(session.findWatch(false), "the link still works")
        session.close()
    }

    @Test
    fun `a closed link asks nothing, and the log never holds anything but the words`() {
        val session = connect()
        session.close()
        assertFalse(session.findWatch(true))
        settle()
        assertTrue(watch.protobufQuestions.isEmpty())
        assertTrue(log.none { "Pixel" in it || "0x" in it })
    }
}
