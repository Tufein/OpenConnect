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
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.60.0 (B20): the list of Connect IQ apps on the watch. The question is checked byte for byte against what Gadgetbridge's
 * `GarminSupport.onAppInfoReq` builds; the watch's answers are built here by hand from the field numbers of Garmin's
 * `gdi_connect_iq_installed_apps.proto`. A real fenix 8 has not been seen answering yet.
 */
class GarminInstalledAppsTest {
    private val scheduler = ExecutorScheduler()
    private val watch = FakeGarminWatch(files = emptyMap())
    private val log = CopyOnWriteArrayList<String>()
    private val listings = CopyOnWriteArrayList<Any>()

    @AfterTest
    fun stop() {
        watch.shutdown()
        scheduler.shutdown()
    }

    private fun hex(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    // The watch's side, built by hand: Smart.connect_iq_installed_apps_service (3) { get_installed_apps_response (2) { ... } }

    /** One InstalledApp: store id (1), type (2), name (3), disabled (4), version (5), file name (6), size (7), favourite (9). */
    private fun app(
        name: String?,
        type: Int,
        version: Long? = null,
        file: String? = null,
        size: Long? = null,
        disabled: Boolean = false,
        favorite: Boolean? = null,
    ): ByteArray {
        var out = ProtoWriter.bytes(1, ByteArray(16) { it.toByte() }) + ProtoWriter.number(2, type.toLong())
        if (name != null) out += ProtoWriter.string(3, name)
        out += ProtoWriter.number(4, if (disabled) 1 else 0)
        if (version != null) out += ProtoWriter.number(5, version)
        if (file != null) out += ProtoWriter.string(6, file)
        if (size != null) out += ProtoWriter.number(7, size)
        if (favorite != null) out += ProtoWriter.number(9, if (favorite) 1 else 0)
        return out
    }

    private fun answer(freeBytes: Long, freeSlots: Int, vararg apps: ByteArray): ByteArray {
        var response = ProtoWriter.number(1, freeBytes) + ProtoWriter.number(2, freeSlots.toLong())
        for (a in apps) response += ProtoWriter.bytes(3, a)
        return ProtoWriter.bytes(3, ProtoWriter.bytes(2, response))
    }

    private val face = app("Crystal", 3, version = 412, file = "CRYSTAL.PRG", size = 81_920, favorite = true)
    private val spotify = app("Spotify", 7, version = 30, file = "SPOTIFY.PRG", size = 300_000)
    private val run = app("Run", 8) // a built-in activity: no file
    private val field = app("Running Power", 4, version = 7, file = "RPOWER.PRG", size = 12_000, disabled = true)

    @Test
    fun `the question is the bytes Gadgetbridge sends`() {
        // Smart { connect_iq_installed_apps_service (3) { get_installed_apps_request (1) { app_type (1): ALL (5) } } }
        assertContentEquals(hex(0x1A, 0x04, 0x0A, 0x02, 0x08, 0x05), GarminInstalledApps.question())
    }

    @Test
    fun `the answer gives each app with its kind, version, size and whether it is the watch's own`() {
        val listing = GarminInstalledApps.read(answer(5_242_880, 17, spotify, run, field, face))!!
        assertEquals(5_242_880L, listing.freeBytes)
        assertEquals(17, listing.freeSlots)
        assertEquals(
            listOf(
                GarminInstalledApps.App("Crystal", GarminInstalledApps.Kind.WATCH_FACE, 412, 81_920, disabled = false, favorite = true, builtIn = false),
                GarminInstalledApps.App("Run", GarminInstalledApps.Kind.ACTIVITY, null, null, disabled = false, favorite = false, builtIn = true),
                GarminInstalledApps.App("Running Power", GarminInstalledApps.Kind.DATA_FIELD, 7, 12_000, disabled = true, favorite = false, builtIn = false),
                GarminInstalledApps.App("Spotify", GarminInstalledApps.Kind.MUSIC, 30, 300_000, disabled = false, favorite = false, builtIn = false),
            ),
            listing.apps,
            "sorted by kind (faces first), then by name",
        )
    }

    @Test
    fun `kinds the app does not know, version zero and impossible sizes are not guessed at`() {
        assertEquals(GarminInstalledApps.Kind.WATCH_APP, GarminInstalledApps.Kind.of(1))
        assertEquals(GarminInstalledApps.Kind.WIDGET, GarminInstalledApps.Kind.of(2))
        assertEquals(GarminInstalledApps.Kind.OTHER, GarminInstalledApps.Kind.of(5), "ALL is a question, not a kind")
        assertEquals(GarminInstalledApps.Kind.OTHER, GarminInstalledApps.Kind.of(99))
        assertEquals(GarminInstalledApps.Kind.OTHER, GarminInstalledApps.Kind.of(0))
        val odd = GarminInstalledApps.read(
            answer(0, 0, app("Odd", 99, version = 0, file = "ODD.PRG", size = (1L shl 31))),
        )!!.apps.single()
        assertEquals(GarminInstalledApps.Kind.OTHER, odd.kind)
        assertNull(odd.version, "version 0 is no version")
        assertNull(odd.sizeBytes, "two gigabytes is no Connect IQ app")
        assertFalse(odd.builtIn)
    }

    @Test
    fun `a name loses control characters and is cut, and an entry without a name is left out`() {
        val apps = GarminInstalledApps.read(
            answer(0, 0, app("  Bad\u0000\nName\u0007  ", 1, file = "X.PRG"), app("x".repeat(100), 2, file = "Y.PRG"), app(null, 1, file = "Z.PRG")),
        )!!.apps
        assertEquals(listOf("BadName", "x".repeat(GarminInstalledApps.MAX_NAME)), apps.map { it.name })
    }

    @Test
    fun `no more than the maximum is read, and other messages are no list`() {
        val many = Array(GarminInstalledApps.MAX_APPS + 5) { app("App $it", 1, file = "A$it.PRG") }
        assertEquals(GarminInstalledApps.MAX_APPS, GarminInstalledApps.read(answer(0, 0, *many))!!.apps.size)
        assertEquals(emptyList(), GarminInstalledApps.read(answer(1_000, 3))!!.apps, "a watch without apps answers an empty list")
        assertNull(GarminInstalledApps.read(GarminInstalledApps.question()), "our own question is not the answer")
        assertNull(GarminInstalledApps.read(GarminProtobuf.BATTERY_QUESTION))
        assertNull(GarminInstalledApps.read(ByteArray(0)))
        assertNull(GarminInstalledApps.read(hex(0x1A, 0x7F, 0x00)), "half a message ends the reading, it never throws")
    }

    // ------------------------------------------------------------------------------ putting chunks together

    private fun chunk(id: Int, offset: Int, total: Int, data: ByteArray) = GarminProtobuf.Chunk(id, offset, total, data)

    @Test
    fun `chunks that follow each other make the whole, and one that does not fit breaks it`() {
        val joiner = ChunkJoiner(limit = 100)
        assertIs<ChunkJoiner.Step.More>(joiner.add(chunk(1, 0, 6, hex(1, 2))))
        assertIs<ChunkJoiner.Step.More>(joiner.add(chunk(1, 2, 6, hex(3, 4))))
        val whole = joiner.add(chunk(1, 4, 6, hex(5, 6)))
        assertIs<ChunkJoiner.Step.Whole>(whole)
        assertContentEquals(hex(1, 2, 3, 4, 5, 6), whole.data)

        assertContentEquals(hex(9), (joiner.add(chunk(2, 0, 1, hex(9))) as ChunkJoiner.Step.Whole).data, "one chunk is a whole at once")

        joiner.add(chunk(3, 0, 6, hex(1, 2)))
        assertEquals("a piece is missing", (joiner.add(chunk(3, 4, 6, hex(5, 6))) as ChunkJoiner.Step.Broken).why)
        assertEquals("the first piece is missing", (joiner.add(chunk(3, 2, 6, hex(3, 4))) as ChunkJoiner.Step.Broken).why)
        joiner.add(chunk(4, 0, 6, hex(1, 2)))
        assertEquals("the size changed on the way", (joiner.add(chunk(4, 2, 8, hex(3, 4))) as ChunkJoiner.Step.Broken).why)
        assertEquals("it is larger than 100 bytes", (joiner.add(chunk(5, 0, 101, hex(1))) as ChunkJoiner.Step.Broken).why)
        assertEquals("its size cannot be right", (joiner.add(chunk(6, 0, -1, hex(1))) as ChunkJoiner.Step.Broken).why)
        assertIs<ChunkJoiner.Step.Whole>(joiner.add(chunk(7, 0, 2, hex(1, 2))), "a new answer starts afresh after a broken one")
    }

    // ------------------------------------------------------------------------------ with a pretend watch

    private fun connect(): GarminBleSession {
        val session = GarminBleSession(
            watch.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-30T09:00:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
        )
        session.onInstalledApps = { listings += (it ?: "broken") }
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

    /** The phone's confirmations of the watch's protobuf answers: request id, offset, then "kept". */
    private fun confirmations() = watch.fromPhone.filter { it.type == GfdiType.RESPONSE && it.reader().short() == GfdiType.PROTOBUF_RESPONSE }

    @Test
    fun `the phone asks once the handshake is done and the list reaches the app, with only a count in the log`() {
        val session = connect()
        assertTrue(session.askInstalledApps())
        waitUntil("the question") { watch.protobufQuestions.size == 1 }
        val ask = watch.protobufQuestions.last()
        assertContentEquals(GarminInstalledApps.question(), ask.data)
        assertTrue(listings.isEmpty(), "nothing before the watch answers")

        watch.say(GarminProtobuf.response(ask.requestId, answer(5_242_880, 17, face, spotify, run)))
        waitUntil("the list") { listings.size == 1 }
        val listing = listings.single() as GarminInstalledApps.Listing
        assertEquals(listOf("Crystal", "Run", "Spotify"), listing.apps.map { it.name })
        assertTrue(log.contains("connect iq: asked the watch for its apps"))
        assertTrue(log.contains("connect iq: the watch listed 3 apps"))
        assertTrue(log.none { "Crystal" in it || "Spotify" in it || "CRYSTAL" in it }, "the log never says which apps: $log")
        settle()
        assertTrue(confirmations().isNotEmpty(), "the phone confirms the answer as kept")
        session.close()
    }

    @Test
    fun `a long list in several chunks is put back together`() {
        val session = connect()
        assertTrue(session.askInstalledApps())
        waitUntil("the question") { watch.protobufQuestions.size == 1 }
        val id = watch.protobufQuestions.last().requestId
        val smart = answer(1_000_000, 4, *Array(30) { app("App number $it", 1, version = 1, file = "APP$it.PRG", size = 4_096) })
        assertTrue(smart.size > 500, "big enough for several chunks")
        var offset = 0
        while (offset < smart.size) {
            val size = minOf(200, smart.size - offset)
            watch.say(GarminProtobuf.responseChunk(id, smart, offset, size))
            offset += size
        }
        waitUntil("the list") { listings.size == 1 }
        assertEquals(30, (listings.single() as GarminInstalledApps.Listing).apps.size)
        settle()
        val offsets = confirmations().map { it.reader().also { r -> r.short(); r.byte(); r.short() }.int() }
        assertEquals((0 until smart.size step 200).toList(), offsets.takeLast((smart.size + 199) / 200), "each chunk is confirmed at its own offset")
        session.close()
    }

    @Test
    fun `chunks that do not fit together and an answer the app cannot read give no list, and say why`() {
        val session = connect()
        assertTrue(session.askInstalledApps())
        waitUntil("the question") { watch.protobufQuestions.size == 1 }
        val smart = answer(0, 0, face, spotify)
        watch.say(GarminProtobuf.responseChunk(watch.protobufQuestions.last().requestId, smart, 0, 10))
        watch.say(GarminProtobuf.responseChunk(watch.protobufQuestions.last().requestId, smart, 20, smart.size - 20))
        waitUntil("the broken answer") { listings.size == 1 }
        assertEquals("broken", listings.single())
        assertTrue(log.any { it == "connect iq: the answer came in pieces that do not fit together (a piece is missing)" }, log.toString())

        assertTrue(session.askInstalledApps())
        waitUntil("the second question") { watch.protobufQuestions.size == 2 }
        watch.say(GarminProtobuf.response(watch.protobufQuestions.last().requestId, GarminProtobuf.BATTERY_QUESTION))
        waitUntil("the unreadable answer") { listings.size == 2 }
        assertEquals("broken", listings.last())
        assertTrue(log.contains("connect iq: an answer this app cannot read"))
        session.close()
    }

    @Test
    fun `an answer to someone else's question is not taken, and a failing listener costs nothing`() {
        val session = connect()
        session.onInstalledApps = { error("broken listener") }
        assertTrue(session.askInstalledApps())
        waitUntil("the question") { watch.protobufQuestions.size == 1 }
        val id = watch.protobufQuestions.last().requestId
        watch.say(GarminProtobuf.response((id + 7) and 0xFFFF, answer(0, 0, face)))
        settle()
        assertTrue(log.none { it.startsWith("connect iq: the watch listed") }, "another request id is not our answer: $log")

        watch.say(GarminProtobuf.response(id, answer(0, 0, face)))
        waitUntil("the listener's failure") { log.contains("connect iq: IllegalStateException") }
        assertTrue(session.askInstalledApps(), "the connection is still there for the next question")
        session.close()
    }

    @Test
    fun `before the handshake or after closing, the phone does not ask`() {
        val session = GarminBleSession(
            watch.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-30T09:00:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
        )
        assertFalse(session.askInstalledApps(), "no handshake yet")
        watch.phone = session
        session.start()
        session.awaitReady(5_000)
        session.close()
        assertFalse(session.askInstalledApps(), "closed")
        assertTrue(watch.protobufQuestions.isEmpty())
    }
}
