// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.54.0 (B15): the phone puts a file (a course, a workout) on the watch. The messages are checked byte for byte against what
 * Gadgetbridge's CreateFileMessage, UploadRequestMessage and FileTransferDataMessage build; the watch's answers are built here by
 * hand from the layouts of its status messages. A real fenix 8 has not been seen taking a file yet.
 */
class GarminUploadTest {
    private val scheduler = ExecutorScheduler()
    private val log = CopyOnWriteArrayList<String>()
    private var watch: FakeGarminWatch? = null

    @AfterTest
    fun stop() {
        watch?.shutdown()
        scheduler.shutdown()
    }

    private fun hex(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    /** A file whose bytes tell where they are, so a piece in the wrong place shows. */
    private fun file(size: Int) = ByteArray(size) { (it * 31 + it / 251).toByte() }

    // ------------------------------------------------------------------------------------ the messages

    @Test
    fun `the messages are the bytes Gadgetbridge sends`() {
        val create = GarminUpload.createFile(0x1234, GarminFileType.COURSES, 0x0102030405060708L)
        assertEquals(GfdiType.CREATE_FILE, create.type)
        // size, data type 128, sub type 6, file index 0, reserved 0, sub type mask 0, number mask ffff, no path, the file id
        assertContentEquals(hex(0x34, 0x12, 0, 0, 0x80, 0x06, 0, 0, 0, 0, 0xFF, 0xFF, 0, 0, 8, 7, 6, 5, 4, 3, 2, 1), create.payload)
        assertEquals(5, GarminFileType.WORKOUTS.subType, "a workout is file type 5")

        val request = GarminUpload.uploadRequest(7, 0x1234)
        assertEquals(GfdiType.UPLOAD_REQUEST, request.type)
        assertContentEquals(hex(7, 0, 0x34, 0x12, 0, 0, 0, 0, 0, 0, 0, 0), request.payload) // slot, size, offset 0, crc seed 0

        val piece = GarminUpload.fileData(300, 0xABCD, hex(1, 2, 3))
        assertEquals(GfdiType.FILE_TRANSFER_DATA, piece.type)
        assertContentEquals(hex(0, 0xCD, 0xAB, 0x2C, 0x01, 0, 0, 1, 2, 3), piece.payload) // flags, crc, offset, bytes
    }

    @Test
    fun `a piece holds the packet limit minus thirteen bytes, and never less than one`() {
        assertEquals(362, GarminUpload.chunkSize(375))
        assertEquals(4083, GarminUpload.chunkSize(4096))
        assertEquals(1, GarminUpload.chunkSize(5))
        assertEquals(1, GarminUpload.chunkSize(-3))
    }

    @Test
    fun `what the watch says is read, and what cannot be read is nothing`() {
        // CREATE_FILE: RESPONSE [5005][ack] then status, slot, type, sub type, number; the reader starts after the ack
        val ok = GarminUpload.readCreated(0, GfdiMessage.response(GfdiType.CREATE_FILE) { byte(0); short(7); byte(128); byte(6); short(1) }.reader().also { it.short(); it.byte() })
        assertNotNull(ok)
        assertEquals(GarminUpload.CreateStatus.OK, ok.status)
        assertEquals(7, ok.index)
        val duplicate = GarminUpload.readCreated(0, GfdiMessage.response(GfdiType.CREATE_FILE) { byte(1); short(7) }.reader().also { it.short(); it.byte() })
        assertEquals(GarminUpload.CreateStatus.DUPLICATE, duplicate?.status)
        val strange = GarminUpload.readCreated(0, GfdiMessage.response(GfdiType.CREATE_FILE) { byte(99); short(7) }.reader().also { it.short(); it.byte() })
        assertNull(strange?.status, "a status number nobody knows is not guessed")
        assertNull(GarminUpload.readCreated(0, GfdiMessage.response(GfdiType.CREATE_FILE) { byte(0) }.reader().also { it.short(); it.byte() }), "an answer that stops early")
        assertEquals(GfdiStatus.NAK, GarminUpload.readCreated(GfdiStatus.NAK, GfdiReader(ByteArray(0)))?.ack, "a refusal carries nothing more")

        val accepted = GarminUpload.readAccepted(0, GfdiMessage.response(GfdiType.UPLOAD_REQUEST) { byte(0); int(0); int(65_000); short(0) }.reader().also { it.short(); it.byte() })
        assertEquals(GarminUpload.UploadStatus.OK, accepted?.status)
        assertEquals(65_000, accepted?.maxSize)
        assertNull(GarminUpload.readAccepted(0, GfdiReader(hex(0, 1, 2))), "half an answer")

        val progress = GarminUpload.readProgress(0, GfdiMessage.response(GfdiType.FILE_TRANSFER_DATA) { byte(0); int(362) }.reader().also { it.short(); it.byte() })
        assertEquals(GarminUpload.TransferStatus.OK, progress?.status)
        assertEquals(362, progress?.offset)
        assertNull(GarminUpload.readProgress(0, GfdiReader(hex(0))))
    }

    @Test
    fun `every status the watch can give means one thing for the person`() {
        val why = GarminUploadRefusedException.Why.entries
        assertNull(GarminUpload.refusal(GarminUpload.CreateStatus.OK, GfdiStatus.ACK))
        assertNull(GarminUpload.refusal(GarminUpload.CreateStatus.DUPLICATE, GfdiStatus.ACK), "a duplicate is not a refusal, the app says it is there already")
        assertEquals(GarminUploadRefusedException.Why.NO_SPACE, GarminUpload.refusal(GarminUpload.CreateStatus.NO_SPACE, GfdiStatus.ACK))
        assertEquals(GarminUploadRefusedException.Why.NO_SPACE, GarminUpload.refusal(GarminUpload.CreateStatus.NO_SLOTS, GfdiStatus.ACK))
        assertEquals(GarminUploadRefusedException.Why.NO_SPACE, GarminUpload.refusal(GarminUpload.CreateStatus.NO_SPACE_FOR_TYPE, GfdiStatus.ACK))
        assertEquals(GarminUploadRefusedException.Why.NOT_SUPPORTED, GarminUpload.refusal(GarminUpload.CreateStatus.UNSUPPORTED, GfdiStatus.ACK))
        assertEquals(GarminUploadRefusedException.Why.NOT_SUPPORTED, GarminUpload.refusal(null as GarminUpload.CreateStatus?, GfdiStatus.UNSUPPORTED), "the watch does not know the message at all")
        assertEquals(GarminUploadRefusedException.Why.REFUSED, GarminUpload.refusal(GarminUpload.CreateStatus.OK, GfdiStatus.NAK))
        assertEquals(GarminUploadRefusedException.Why.REFUSED, GarminUpload.refusal(null as GarminUpload.CreateStatus?, GfdiStatus.ACK))

        assertNull(GarminUpload.refusal(GarminUpload.UploadStatus.OK, GfdiStatus.ACK))
        assertEquals(GarminUploadRefusedException.Why.NO_SPACE, GarminUpload.refusal(GarminUpload.UploadStatus.NO_SPACE_LEFT, GfdiStatus.ACK))
        assertEquals(GarminUploadRefusedException.Why.NOT_READY, GarminUpload.refusal(GarminUpload.UploadStatus.NOT_READY, GfdiStatus.ACK))
        assertEquals(GarminUploadRefusedException.Why.REFUSED, GarminUpload.refusal(GarminUpload.UploadStatus.INVALID, GfdiStatus.ACK))
        assertEquals(GarminUploadRefusedException.Why.REFUSED, GarminUpload.refusal(GarminUpload.UploadStatus.CRC_INCORRECT, GfdiStatus.ACK))
        assertEquals(GarminUploadRefusedException.Why.NOT_SUPPORTED, GarminUpload.refusal(null as GarminUpload.UploadStatus?, GfdiStatus.UNSUPPORTED))
        assertEquals(4, why.size, "four ways to be told no, each with its own words in the app")
    }

    // ------------------------------------------------------------------------------ with a pretend watch

    private fun connect(fake: FakeGarminWatch): GarminBleSession {
        watch = fake
        val session = GarminBleSession(
            fake.pipe, PhoneIdentity("phone", "Google", "Pixel 9"), scheduler, maxWrite = 20,
            now = { Instant.parse("2026-11-29T22:30:00Z") }, zone = { ZoneId.of("Europe/Amsterdam") }, log = { log += it },
        )
        fake.phone = session
        session.start()
        session.awaitReady(5_000)
        settle()
        return session
    }

    private fun settle() {
        val w = watch ?: return
        w.drain()
        Thread.sleep(120)
        w.drain()
    }

    private fun pieces(fake: FakeGarminWatch) = fake.fromPhone.filter { it.type == GfdiType.FILE_TRANSFER_DATA }

    @Test
    fun `a course goes to the watch whole, piece by piece, under the packet limit the watch gave`() {
        val fake = FakeGarminWatch(files = emptyMap(), maxPacketSize = 375)
        val session = connect(fake)
        val data = file(5_000)
        val progress = CopyOnWriteArrayList<Pair<Int, Int>>()

        val result = session.upload(GarminFileType.COURSES, data) { sent, total -> progress += sent to total }

        assertEquals(UploadResult.SENT, result)
        assertEquals(1, fake.uploaded.size)
        val (kind, stored) = fake.uploaded.single()
        assertContentEquals(intArrayOf(128, 6), kind, "a course is file type 128/6")
        assertContentEquals(data, stored, "every byte arrived, in order, and the running checksum held on the watch's side")
        val sizes = pieces(fake).map { it.payload.size - 7 }
        assertEquals(data.size, sizes.sum())
        assertTrue(sizes.max() <= 362, "no piece is over the watch's limit minus thirteen: $sizes")
        assertEquals(14, sizes.size, "5000 bytes in pieces of 362")
        assertEquals(5_000 to 5_000, progress.last())
        assertTrue(progress.map { it.first }.zipWithNext().all { (a, b) -> b > a }, "progress only goes forward")
        assertTrue(fake.fromPhone.any { it.type == GfdiType.SYSTEM_EVENT && it.payload[0].toInt() == SystemEvent.SYNC_COMPLETE.ordinal }, "the watch is told the sync is over, as Gadgetbridge does")
        session.close()
    }

    @Test
    fun `a workout is file type five, and a small file is one piece`() {
        val fake = FakeGarminWatch(files = emptyMap())
        val session = connect(fake)
        assertEquals(UploadResult.SENT, session.upload(GarminFileType.WORKOUTS, file(90)))
        assertContentEquals(intArrayOf(128, 5), fake.uploaded.single().first)
        assertEquals(1, pieces(fake).size)
        session.close()
    }

    @Test
    fun `a file the watch has already is not sent again`() {
        val fake = FakeGarminWatch(files = emptyMap(), createStatus = GarminUpload.CreateStatus.DUPLICATE.ordinal)
        val session = connect(fake)
        assertEquals(UploadResult.ALREADY_THERE, session.upload(GarminFileType.COURSES, file(900)))
        settle()
        assertTrue(pieces(fake).isEmpty())
        assertTrue(fake.uploaded.isEmpty())
        assertTrue(log.contains("upload: the watch has this file already"))
        session.close()
    }

    @Test
    fun `a watch that has no room, does not take courses, or is busy says so in its own words`() {
        fun refusalOf(fake: FakeGarminWatch): GarminUploadRefusedException {
            val session = connect(fake)
            try {
                return assertFailsWith<GarminUploadRefusedException> { session.upload(GarminFileType.COURSES, file(900)) }
            } finally {
                session.close()
                fake.shutdown()
            }
        }
        assertEquals(GarminUploadRefusedException.Why.NO_SPACE, refusalOf(FakeGarminWatch(files = emptyMap(), createStatus = GarminUpload.CreateStatus.NO_SPACE.ordinal)).why)
        assertEquals(GarminUploadRefusedException.Why.NO_SPACE, refusalOf(FakeGarminWatch(files = emptyMap(), createStatus = GarminUpload.CreateStatus.NO_SLOTS.ordinal)).why)
        assertEquals(GarminUploadRefusedException.Why.NOT_SUPPORTED, refusalOf(FakeGarminWatch(files = emptyMap(), createStatus = GarminUpload.CreateStatus.UNSUPPORTED.ordinal)).why)
        assertEquals(GarminUploadRefusedException.Why.NOT_READY, refusalOf(FakeGarminWatch(files = emptyMap(), uploadStatus = GarminUpload.UploadStatus.NOT_READY.ordinal)).why)
        assertEquals(GarminUploadRefusedException.Why.NO_SPACE, refusalOf(FakeGarminWatch(files = emptyMap(), uploadStatus = GarminUpload.UploadStatus.NO_SPACE_LEFT.ordinal)).why)
        assertTrue(log.any { it == "upload: the watch said no to the new file (NO_SPACE)" }, "log: $log")
    }

    @Test
    fun `a watch that stops the upload half way ends it with a refusal, and the link is free again`() {
        val fake = FakeGarminWatch(files = emptyMap(), maxPacketSize = 375, abortUploadAfterPieces = 3)
        val session = connect(fake)
        val refused = assertFailsWith<GarminUploadRefusedException> { session.upload(GarminFileType.COURSES, file(5_000)) }
        assertEquals(GarminUploadRefusedException.Why.REFUSED, refused.why)
        assertTrue("ABORT" in refused.message.orEmpty())
        assertTrue(fake.uploaded.isEmpty(), "half a file is never taken for a whole one")
        assertEquals(3, pieces(fake).size, "the phone sent no more pieces after the watch stopped it")
        session.close()
    }

    @Test
    fun `a watch that wants the file from somewhere else is refused politely`() {
        val fake = FakeGarminWatch(files = emptyMap(), uploadStartOffset = 100)
        val session = connect(fake)
        val refused = assertFailsWith<GarminUploadRefusedException> { session.upload(GarminFileType.COURSES, file(900)) }
        assertEquals(GarminUploadRefusedException.Why.REFUSED, refused.why)
        assertTrue(pieces(fake).isEmpty(), "nothing is sent from a place the phone does not understand")
        session.close()
    }

    @Test
    fun `a watch that never answers ends the upload with a timeout, and the next upload may start`() {
        val fake = FakeGarminWatch(files = emptyMap(), ignoreNewFiles = true)
        val session = connect(fake)
        val failed = assertFailsWith<GarminBleException> { session.upload(GarminFileType.COURSES, file(900), idleTimeoutMs = 300) }
        assertEquals(GarminBleException.Reason.TIMEOUT, failed.reason)
        // nothing is left behind: a second try is not "one upload at a time"
        val again = assertFailsWith<GarminBleException> { session.upload(GarminFileType.COURSES, file(900), idleTimeoutMs = 300) }
        assertEquals(GarminBleException.Reason.TIMEOUT, again.reason)
        session.close()
    }

    @Test
    fun `only one upload at a time, and a closed link says so`() {
        val fake = FakeGarminWatch(files = emptyMap(), ignoreNewFiles = true)
        val session = connect(fake)
        val first = java.util.concurrent.CompletableFuture.supplyAsync {
            runCatching { session.upload(GarminFileType.COURSES, file(900), idleTimeoutMs = 10_000) }
        }
        val until = System.currentTimeMillis() + 5_000
        while (fake.fromPhone.none { it.type == GfdiType.CREATE_FILE }) {
            check(System.currentTimeMillis() < until) { "the first upload never started" }
            Thread.sleep(20)
        }
        assertFailsWith<IllegalStateException> { session.upload(GarminFileType.COURSES, file(10)) }
        session.close()
        val ended = first.get(5, java.util.concurrent.TimeUnit.SECONDS).exceptionOrNull()
        assertTrue(ended is GarminBleException && ended.reason == GarminBleException.Reason.CLOSED, "ended with $ended")
        assertEquals(GarminBleException.Reason.CLOSED, assertFailsWith<GarminBleException> { session.upload(GarminFileType.COURSES, file(10)) }.reason)
    }

    @Test
    fun `an empty file is not a file`() {
        val fake = FakeGarminWatch(files = emptyMap())
        val session = connect(fake)
        assertFailsWith<IllegalArgumentException> { session.upload(GarminFileType.COURSES, ByteArray(0)) }
        session.close()
    }

    @Test
    fun `the log says what happened and never what is in the file`() {
        val fake = FakeGarminWatch(files = emptyMap(), maxPacketSize = 375)
        val session = connect(fake)
        session.upload(GarminFileType.COURSES, file(5_000))
        val mine = log.filter { it.startsWith("upload:") }
        assertTrue("upload: asking the watch for room for a COURSES file of 5000 bytes" in mine, "log: $mine")
        assertTrue("upload: the watch made room for the file" in mine)
        assertTrue("upload: the watch has the whole file" in mine)
        assertTrue(mine.size <= 8, "a line per quarter, not one per piece: $mine")
        assertTrue(log.none { "Pixel" in it || "0x" in it }, "no device name and no bytes")
        session.close()
    }
}
