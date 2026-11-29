// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GarminBleSessionTest {
    private val phone = PhoneIdentity("Stefan's phone", "Google", "Pixel 9")
    private val scheduler = ExecutorScheduler()
    private val watches = ArrayList<FakeGarminWatch>()
    private val log = java.util.concurrent.CopyOnWriteArrayList<String>()

    @AfterTest
    fun stop() {
        watches.forEach { it.shutdown() }
        scheduler.shutdown()
    }

    private fun connect(
        watch: FakeGarminWatch,
        useMlr: Boolean = true,
        firstConnect: Boolean = false,
        heartRate: Boolean = false,
    ): GarminBleSession {
        watches += watch
        val session = GarminBleSession(
            watch.pipe, phone, scheduler, maxWrite = 20, useMlr = useMlr, firstConnect = firstConnect,
            now = { Instant.parse("2026-11-13T09:00:00Z") }, zone = { ZoneId.of("Europe/Brussels") }, log = { log += it },
            heartRate = heartRate,
        )
        watch.phone = session
        session.start()
        return session
    }

    private fun bytes(size: Int, seed: Int) = Random(seed).nextBytes(size)

    @Test
    fun `the handshake says which Garmin the watch is`() {
        val watch = FakeGarminWatch(files = emptyMap())
        connect(watch).awaitReady(5_000)
        // the fake sends product number 4536, which is the fenix 8 in Garmin's list
        assertTrue(log.any { "recognised as fenix 8 (product number)" in it }, log.toString())
    }

    @Test
    fun `the handshake over a reliable link ends ready, with the watch's name`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch)
        val info = session.awaitReady(5_000)
        assertEquals("fenix 8", info.deviceName)
        assertEquals("21.19", info.softwareVersionText)
        assertTrue(session.ready)
        watch.drain()

        // the phone closed old handles first, then asked for a reliable GFDI handle
        assertEquals(listOf(5, 0), watch.managementFromPhone.map { it[1].toInt() })
        assertEquals(2, watch.managementFromPhone[1][12].toInt())
        val types = watch.fromPhone.map { it.type }
        // ACK + our introduction, ACK + our capabilities, then "what files do you have" and "ready to sync"
        assertEquals(
            listOf(GfdiType.RESPONSE, GfdiType.RESPONSE, GfdiType.RESPONSE, GfdiType.CONFIGURATION, GfdiType.SUPPORTED_FILE_TYPES_REQUEST, GfdiType.SYSTEM_EVENT),
            types.take(6),
        )
        val intro = watch.fromPhone[1].reader()
        assertEquals(GfdiType.DEVICE_INFORMATION, intro.short())
        assertEquals(GfdiStatus.ACK, intro.byte())
        assertEquals(150, intro.short())
        intro.short(); intro.int(); intro.short(); intro.short()
        assertEquals("Stefan's phone", intro.string())
        assertEquals("Google", intro.string())
        assertEquals("Pixel 9", intro.string())
        assertEquals(SystemEvent.SYNC_READY.ordinal, watch.fromPhone[5].payload[0].toInt())
        session.close()
    }

    @Test
    fun `right after pairing the phone also says pairing and setup are done`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch, firstConnect = true)
        session.awaitReady(5_000)
        watch.drain()
        val events = watch.fromPhone.filter { it.type == GfdiType.SYSTEM_EVENT }.map { SystemEvent.entries[it.payload[0].toInt()] }
        assertEquals(listOf(SystemEvent.SYNC_READY, SystemEvent.PAIR_COMPLETE, SystemEvent.SYNC_COMPLETE, SystemEvent.SETUP_WIZARD_COMPLETE), events)
        session.close()
    }

    @Test
    fun `a watch that refuses a reliable link gets a plain one`() {
        val watch = FakeGarminWatch(files = mapOf(3 to (GarminFileType.MONITOR to bytes(700, 3))), refuseReliable = true)
        val session = connect(watch)
        session.awaitReady(5_000)
        assertEquals(listOf(2, 0), watch.managementFromPhone.drop(1).map { it[12].toInt() })
        assertContentEquals(watch.files.getValue(3).second, session.download(3))
        session.close()
    }

    /**
     * v1.43.0: on a plain link a message goes out as several writes, and the phone sends from more than one thread (the
     * Bluetooth callback answers the watch while the app asks for a file or the battery). Without one message's writes
     * kept together, two messages interleave and the watch can read neither: CI saw a download request lost that way
     * ("File 3 stopped arriving" after the battery answer's acknowledgement got in between).
     */
    @Test
    fun `on a plain link two threads sending at once never mix their messages`() {
        val watch = FakeGarminWatch(files = emptyMap(), refuseReliable = true)
        val session = connect(watch)
        session.awaitReady(5_000)
        watch.drain()
        val before = watch.fromPhone.size
        val each = 300
        val start = java.util.concurrent.CountDownLatch(1)
        val senders = List(2) {
            Thread {
                start.await()
                repeat(each) { session.refreshBattery() }
            }.apply { start() }
        }
        start.countDown()
        senders.forEach { it.join(10_000) }
        watch.drain()
        // a battery question is several writes long; the watch answers each, and the phone acknowledges from the other thread
        val asked = watch.fromPhone.drop(before).count { it.type == GfdiType.PROTOBUF_REQUEST }
        assertEquals(2 * each, asked, "every question the phone sent reached the watch whole")
        session.close()
    }

    @Test
    fun `the directory and files come over in chunks, checked and acknowledged`() {
        val files = mapOf(
            5 to (GarminFileType.MONITOR to bytes(5_000, 1)),
            6 to (GarminFileType.ACTIVITY to bytes(12_345, 2)),
            7 to (GarminFileType.SLEEP to bytes(1, 3)),
        )
        for (mlr in listOf(true, false)) {
            val watch = FakeGarminWatch(files, reliable = mlr, chunkSize = 377)
            val session = connect(watch, useMlr = mlr)
            session.awaitReady(5_000)
            val dir = session.listDirectory()
            assertEquals(listOf(5, 6, 7), dir.map { it.index })
            assertEquals(listOf(GarminFileType.MONITOR, GarminFileType.ACTIVITY, GarminFileType.SLEEP), dir.map { it.fileType })
            val progress = ArrayList<Int>()
            assertContentEquals(files.getValue(6).second, session.download(6) { got, _ -> progress += got })
            assertEquals(12_345, progress.last())
            assertTrue(progress.size >= 12_345 / 377)
            assertContentEquals(files.getValue(5).second, session.download(5))
            assertContentEquals(files.getValue(7).second, session.download(7))
            session.close()
        }
    }

    @Test
    fun `a damaged chunk fails that file and the next file still comes`() {
        val files = mapOf(1 to (GarminFileType.MONITOR to bytes(1_000, 4)), 2 to (GarminFileType.SLEEP to bytes(50, 5)))
        val watch = FakeGarminWatch(files, chunkSize = 100, damageEvery = 3)
        val session = connect(watch)
        session.awaitReady(5_000)
        val error = assertFailsWith<GarminBleException> { session.download(1) }
        assertEquals(GarminBleException.Reason.BROKEN, error.reason)
        // the phone told the watch to stop (transfer status 2: abort)
        watch.drain()
        val abort = watch.fromPhone.last { it.type == GfdiType.RESPONSE && it.reader().short() == GfdiType.FILE_TRANSFER_DATA }.reader()
        abort.short(); abort.byte()
        assertEquals(2, abort.byte())
        assertContentEquals(files.getValue(2).second, session.download(2))
        session.close()
    }

    @Test
    fun `a file the watch does not have is refused, not waited for`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch)
        session.awaitReady(5_000)
        val error = assertFailsWith<GarminBleException> { session.download(42) }
        assertEquals(GarminBleException.Reason.REFUSED, error.reason)
        session.close()
    }

    @Test
    fun `a watch that goes quiet ends the download with a timeout`() {
        val watch = FakeGarminWatch(files = mapOf(1 to (GarminFileType.MONITOR to bytes(1_000, 6))), goQuietAfterChunks = 2)
        val session = connect(watch)
        session.awaitReady(5_000)
        val error = assertFailsWith<GarminBleException> { session.download(1, idleTimeoutMs = 500) }
        assertEquals(GarminBleException.Reason.TIMEOUT, error.reason)
        session.close()
    }

    @Test
    fun `a lost connection fails what is waiting`() {
        val watch = FakeGarminWatch(files = mapOf(1 to (GarminFileType.MONITOR to bytes(1_000, 6))), goQuietAfterChunks = 1)
        val session = connect(watch)
        session.awaitReady(5_000)
        Thread { Thread.sleep(300); session.onDisconnected() }.start()
        val error = assertFailsWith<GarminBleException> { session.download(1) }
        assertEquals(GarminBleException.Reason.DISCONNECTED, error.reason)
        assertFailsWith<GarminBleException> { session.download(1) }
    }

    @Test
    fun `the watch's questions get answers it can use`() {
        val extras = listOf(
            GfdiMessage.build(GfdiType.CURRENT_TIME_REQUEST) { int(99) },
            GfdiMessage.build(GfdiType.AUTH_NEGOTIATION) { byte(0); int(0x01) },
            GfdiMessage.build(GfdiType.PROTOBUF_REQUEST) { short(12); int(0); int(3); int(3); bytes(byteArrayOf(8, 1, 0)) },
            GfdiMessage.build(GfdiType.BATTERY_STATUS) { byte(0x10); byte(39); byte(80) },
            GfdiMessage.build(GfdiType.MUSIC_CONTROL_CAPABILITIES) { byte(0) },
            GfdiMessage.build(4999) { byte(1) },
        )
        val watch = FakeGarminWatch(files = emptyMap(), extraAfterHello = extras)
        val session = connect(watch)
        session.awaitReady(5_000)
        watch.drain()
        Thread.sleep(100)
        watch.drain()
        val answers = watch.fromPhone.filter { it.type == GfdiType.RESPONSE }.associateBy { it.reader().short() }

        val time = answers.getValue(GfdiType.CURRENT_TIME_REQUEST).reader()
        time.short()
        assertEquals(GfdiStatus.ACK, time.byte())
        assertEquals(99, time.int())
        assertEquals(Instant.parse("2026-11-13T09:00:00Z").epochSecond - 631065600L, time.int().toLong())

        val auth = answers.getValue(GfdiType.AUTH_NEGOTIATION).reader()
        auth.short(); auth.byte()
        assertEquals(0, auth.byte()) // "guess ok"
        auth.byte()
        assertEquals(0x01, auth.int())

        // a protobuf question we do not handle is answered as Gadgetbridge does: "discarded, unknown request", not a plain ACK
        val protobuf = answers.getValue(GfdiType.PROTOBUF_REQUEST).reader()
        protobuf.short()
        assertEquals(listOf(GfdiStatus.ACK, 12, 0, GarminProtobuf.CHUNK_DISCARDED, GarminProtobuf.UNKNOWN_REQUEST_ID), listOf(protobuf.byte(), protobuf.short(), protobuf.int(), protobuf.byte(), protobuf.byte()))
        assertEquals(GfdiStatus.ACK, answers.getValue(GfdiType.BATTERY_STATUS).payload[2].toInt())
        assertEquals(GfdiStatus.UNSUPPORTED, answers.getValue(4999).payload[2].toInt())
        // the watch's question about music commands is answered (Gadgetbridge answers it too), with none: ACK and zero commands
        assertEquals(listOf(GfdiStatus.ACK, 0), answers.getValue(GfdiType.MUSIC_CONTROL_CAPABILITIES).payload.drop(2).map { it.toInt() })
        session.close()
    }

    @Test
    fun `the battery is asked at the handshake and a refresh takes the newer answer`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch)
        val reported = java.util.concurrent.CopyOnWriteArrayList<Int>()
        session.onBatteryReported = { reported += it }
        session.awaitReady(5_000)
        assertEquals(80, session.awaitBattery(2_000))
        watch.drain()
        val firstRequests = watch.fromPhone.count { it.type == GfdiType.PROTOBUF_REQUEST }
        assertTrue(firstRequests >= 1, "the watch was asked for its charge")

        watch.batteryLevel = 57
        session.refreshBattery()
        assertEquals(57, session.awaitBattery(2_000))
        watch.drain()
        assertTrue(
            watch.fromPhone.count { it.type == GfdiType.PROTOBUF_REQUEST } > firstRequests,
            "a refresh asks again instead of reusing the first answer",
        )
        assertTrue(reported.contains(57), "every answer reaches the card: $reported")
        session.close()
    }

    @Test
    fun `a charge the watch sends by itself is kept without waiting for a request`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch)
        val reported = java.util.concurrent.CopyOnWriteArrayList<Int>()
        session.onBatteryReported = { reported += it }
        session.awaitReady(5_000)
        watch.drain()

        watch.reportBattery(64, requestId = 4242)
        watch.drain()
        assertEquals(64, session.batteryPercent)
        assertTrue(reported.contains(64), "the unsolicited charge reaches the card: $reported")
        session.close()
    }

    @Test
    fun `the watch sends its own heart rate without broadcast mode`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch, heartRate = true)
        val readings = java.util.concurrent.CopyOnWriteArrayList<Pair<Int, Int?>>()
        session.awaitReady(5_000)
        val stream = session.startHeartRate(onBpm = { bpm, resting -> readings += bpm to resting })
        session.awaitHeartRate(2_000)
        watch.drain()

        assertTrue(watch.heartRateSubscribed, "the watch got the 0x01 subscription")
        assertEquals(listOf(80 to 55), readings.toList())

        watch.heartRateLevel = 73
        watch.heartRateResting = 52
        watch.sendHeartRate()
        watch.drain()
        assertEquals(73 to 52, readings.last())

        stream.close()
        watch.drain()
        assertTrue(!watch.heartRateSubscribed, "closing the stream sends 0x00")
        session.close()
    }

    @Test
    fun `download before the handshake is refused`() {
        val session = GarminBleSession({ }, phone, scheduler)
        assertEquals(GarminBleException.Reason.NOT_READY, assertFailsWith<GarminBleException> { session.download(0) }.reason)
        assertEquals(GarminBleException.Reason.TIMEOUT, assertFailsWith<GarminBleException> { session.awaitReady(100) }.reason)
    }

    @Test
    fun `archiving tells the watch which file`() {
        val watch = FakeGarminWatch(files = mapOf(4 to (GarminFileType.ACTIVITY to bytes(10, 1))))
        val session = connect(watch)
        session.awaitReady(5_000)
        session.archive(4)
        session.finishSync()
        watch.drain()
        Thread.sleep(100)
        watch.drain()
        assertEquals(listOf(4), watch.archived.toList())
        assertEquals(SystemEvent.SYNC_COMPLETE.ordinal, watch.fromPhone.last { it.type == GfdiType.SYSTEM_EVENT }.payload[0].toInt())
        session.close()
    }
}
