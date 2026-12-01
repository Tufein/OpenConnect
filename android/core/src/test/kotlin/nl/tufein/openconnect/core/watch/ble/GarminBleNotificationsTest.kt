@file:Suppress("UNNECESSARY_NOT_NULL_ASSERTION")
// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/** Phone notifications over a whole session: real handshake, real framing, a pretend watch that asks and acknowledges. */
class GarminBleNotificationsTest {
    private val phone = PhoneIdentity("Stefan's phone", "Google", "Pixel 9")
    private val scheduler = ExecutorScheduler()
    private val watches = ArrayList<FakeGarminWatch>()
    private val log = CopyOnWriteArrayList<String>()

    @AfterTest
    fun stop() {
        watches.forEach { it.shutdown() }
        scheduler.shutdown()
    }

    private fun connect(
        watch: FakeGarminWatch,
        useMlr: Boolean = true,
        notifications: NotificationOptions? = NotificationOptions("Dismiss", { if (it == "com.whatsapp") "WhatsApp" else null }),
        askGraceMs: Long = GarminBleSession.ASK_GRACE_MS,
        heartbeatMs: Long = GarminBleSession.HEARTBEAT_MS,
        clock: () -> Instant = { Instant.parse("2026-11-19T13:30:05Z") },
        answerWaitMs: Long = GarminNotifications.ANSWER_WAIT_MS,
        setup: (GarminBleSession) -> Unit = {},
    ): GarminBleSession {
        watches += watch
        val session = GarminBleSession(
            watch.pipe, phone, scheduler, maxWrite = 20, useMlr = useMlr,
            now = clock, zone = { ZoneId.of("Europe/Amsterdam") },
            log = { log += it }, notifications = notifications, askGraceMs = askGraceMs, heartbeatMs = heartbeatMs,
            answerWaitMs = answerWaitMs,
        )
        watch.phone = session
        setup(session)
        session.start()
        session.awaitReady(5_000)
        return session
    }

    private fun eventually(what: String, check: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            if (check()) return
            Thread.sleep(10)
        }
        fail("never happened: $what; log: $log")
    }

    private fun note(id: Int, body: String = "Zie je morgen?", category: WatchNotificationCategory = WatchNotificationCategory.SMS) = WatchNotification(
        id = id, appId = "com.whatsapp", appName = "WhatsApp", title = "Jan", body = body,
        whenMillis = Instant.parse("2026-11-19T13:30:05Z").toEpochMilli(), category = category,
    )

    private fun text(bytes: ByteArray?) = String(bytes ?: error("missing"), Charsets.UTF_8)

    @Test
    fun `a watch that subscribes is shown a notification with its title, text, date and a dismiss action`() {
        for (mlr in listOf(true, false)) {
            val watch = FakeGarminWatch(files = emptyMap(), reliable = mlr, notifications = true)
            val session = connect(watch, useMlr = mlr)
            val notifier = session.notifier!!
            eventually("the watch subscribes") { notifier.subscribed }
            assertEquals(PostResult.SENT, notifier.post(note(42)))
            eventually("the watch shows it") { watch.shown[42] != null }

            val shown = watch.shown.getValue(42)
            assertEquals("com.whatsapp", text(shown[0]))
            assertEquals("Jan", text(shown[1]))
            assertEquals("Zie je morgen?", text(shown[3]))
            assertEquals("14", text(shown[4]))
            assertEquals("20261119T143005", text(shown[5]))
            assertEquals("01" + "62" + "04" + "07" + "Dismiss".toByteArray().toHex(), shown[127]!!.toHex())

            // announced once: ADD, flags FOREGROUND|DECLINE, category SMS, count 1, with actions
            assertEquals(listOf(listOf(0, 0x12, 12, 1, 42, 2)), watch.updates.map { it.toList() })
            // the answer to the subscription said yes
            eventually("the watch saw the answer") { watch.subscriptionReply != null }
            assertEquals("ac1300000100", watch.subscriptionReply!!.toHex())
            session.close()
        }
    }

    @Test
    fun `a session tells whoever listens when it ends, once, and says whether it was on purpose`() {
        val lost = FakeGarminWatch(files = emptyMap(), reliable = true, notifications = true)
        val dropped = connect(lost)
        val endings = CopyOnWriteArrayList<GarminBleException>()
        dropped.onEnded = { endings += it }
        dropped.onDisconnected("The watch went out of reach")
        dropped.onDisconnected("again") // a second report of the same loss is not a second ending
        assertEquals(listOf(GarminBleException.Reason.DISCONNECTED), endings.map { it.reason })
        assertEquals("The watch went out of reach", endings.single().message)

        val onPurpose = connect(FakeGarminWatch(files = emptyMap(), reliable = true, notifications = true))
        val closings = CopyOnWriteArrayList<GarminBleException>()
        onPurpose.onEnded = { closings += it }
        onPurpose.close()
        assertEquals(listOf(GarminBleException.Reason.CLOSED), closings.map { it.reason })
    }

    @Test
    fun `a long message crosses in several chunks and arrives whole`() {
        for (mlr in listOf(true, false)) {
            val watch = FakeGarminWatch(files = emptyMap(), reliable = mlr, notifications = true)
            val session = connect(watch, useMlr = mlr)
            val notifier = session.notifier!!
            eventually("the watch subscribes") { notifier.subscribed }
            val long = (1..120).joinToString(" ") { "woord$it" }.take(500)
            notifier.post(note(7, body = long))
            eventually("the watch shows it") { watch.shown[7] != null }
            assertEquals(long, text(watch.shown.getValue(7)[3]))
            session.close()
        }
    }

    @Test
    fun `an update and a removal reach the watch, with the count that is left`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = true)
        val session = connect(watch)
        val notifier = session.notifier!!
        eventually("the watch subscribes") { notifier.subscribed }
        notifier.post(note(1))
        notifier.post(note(2))
        notifier.post(note(1, body = "Toch niet"))
        eventually("three updates") { watch.updates.size == 3 }
        assertEquals(listOf(0, 0, 1), watch.updates.map { it[0] }) // ADD, ADD, MODIFY
        eventually("all three answers arrived") { watch.answersReceived.get() == 3 }
        assertEquals("Toch niet", text(watch.shown.getValue(1)[3]))
        notifier.remove(1)
        eventually("the removal") { watch.updates.size == 4 }
        val removal = watch.updates.last().toList()
        assertEquals(listOf(2, 0x12, 12, 1, 1, 0), removal) // REMOVE, SMS, one left, id 1, no actions
        eventually("the watch forgets it") { watch.shown[1] == null }
        session.close()
    }

    @Test
    fun `dismissing on the watch reaches the phone`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = true)
        val session = connect(watch)
        val notifier = session.notifier!!
        val dismissed = CopyOnWriteArrayList<Int>()
        notifier.onDismissedOnWatch = { dismissed += it }
        eventually("the watch subscribes") { notifier.subscribed }
        notifier.post(note(9))
        eventually("the watch shows it") { watch.shown[9] != null }
        watch.dismissOnWatch(9)
        eventually("the phone hears it") { dismissed.isNotEmpty() }
        assertEquals(listOf(9), dismissed)
        session.close()
    }

    @Test
    fun `the watch can ask what an app is called`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = true)
        val session = connect(watch)
        eventually("the watch subscribes") { session.notifier!!.subscribed }
        watch.askAppName("com.whatsapp")
        eventually("the name") { watch.appNames["com.whatsapp"] == "WhatsApp" }
        session.close()
    }

    @Test
    fun `a notification posted before the watch subscribes is shown once it does`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = false)
        val session = connect(watch)
        val notifier = session.notifier!!
        assertEquals(PostResult.WAITING, notifier.post(note(3)))
        watch.subscribeToNotifications()
        eventually("the watch shows it") { watch.shown[3] != null }
        session.close()
    }

    @Test
    fun `files and notifications share one link without getting in each other's way`() {
        val files = mapOf(5 to (GarminFileType.MONITOR to Random(1).nextBytes(6_000)))
        val watch = FakeGarminWatch(files, chunkSize = 200, notifications = true)
        val session = connect(watch)
        val notifier = session.notifier!!
        eventually("the watch subscribes") { notifier.subscribed }
        val posting = Thread {
            repeat(5) { notifier.post(note(100 + it, body = "bericht $it")); Thread.sleep(20) }
        }
        posting.start()
        assertContentEquals(files.getValue(5).second, session.download(5))
        posting.join()
        eventually("all five are shown") { (100..104).all { watch.shown[it] != null } }
        session.close()
    }

    @Test
    fun `a session that only syncs tells the watch notifications are off`() {
        val watch = FakeGarminWatch(files = emptyMap())
        val session = connect(watch, notifications = null)
        watch.subscribeToNotifications()
        eventually("the watch hears the answer") { watch.subscriptionReply != null }
        // ACK, DISABLED, the request echoed
        assertEquals("ac1300010100", watch.subscriptionReply!!.toHex())
        assertEquals(null, session.notifier)
        session.close()
    }

    @Test
    fun `when the link drops, nothing more is sent`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = true)
        val session = connect(watch)
        val notifier = session.notifier!!
        eventually("the watch subscribes") { notifier.subscribed }
        session.onDisconnected()
        assertEquals(PostResult.OFF, notifier.post(note(1)))
        assertTrue(watch.updates.isEmpty())
    }

    @Test
    fun `a watch that never asks for notifications is shown them anyway after the grace period`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = false)
        val session = connect(watch, askGraceMs = 150)
        val notifier = session.notifier!!
        assertEquals(PostResult.WAITING, notifier.post(note(11)))
        assertEquals(WatchAsk.NOT_YET, notifier.stats.watch)
        eventually("the phone gives up waiting and sends it") { watch.shown[11] != null }
        assertEquals(WatchAsk.ASSUMED, notifier.stats.watch)
        assertEquals("Zie je morgen?", text(watch.shown.getValue(11)[3]))
        assertEquals(1, notifier.stats.answered)
        assertTrue(log.any { "has not asked for notifications yet" in it }, "the log says why: $log")
        session.close()
    }

    @Test
    fun `a watch that asks in time is not second-guessed`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = true)
        val session = connect(watch, askGraceMs = 150)
        val notifier = session.notifier!!
        eventually("the watch subscribes") { notifier.subscribed }
        Thread.sleep(300)
        assertEquals(WatchAsk.ON, notifier.stats.watch)
        session.close()
    }

    @Test
    fun `the log names every kind of message the watch sends`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = true)
        val session = connect(watch)
        eventually("the watch subscribes") { session.notifier!!.subscribed }
        assertTrue(log.any { "watch sent DEVICE_INFORMATION (5024)" in it }, "log: $log")
        assertTrue(log.any { "watch sent CONFIGURATION (5050)" in it }, "log: $log")
        assertTrue(log.any { "watch sent NOTIFICATION_SUBSCRIPTION (5036)" in it }, "log: $log")
        session.close()
    }

    private fun registered(handle: Int, reliable: Boolean) = java.nio.ByteBuffer.allocate(16).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
        put(0)
        put(MultiLink.REGISTER_RESP.toByte())
        putLong(MultiLink.CLIENT_ID)
        putShort(MultiLink.SERVICE_GFDI.toShort())
        put(0) // status: granted
        put(handle.toByte())
        put(if (reliable) 1 else 0)
    }.array().copyOf(15)

    @Test
    fun `a watch that stops acknowledging ends the session, so the connection is made again, and the log shows what was sent`() {
        val manual = ManualScheduler()
        var clock = Instant.parse("2026-11-19T19:02:00Z")
        val lines = ArrayList<String>()
        val written = ArrayList<ByteArray>()
        val session = GarminBleSession(
            { written += it }, phone, manual, maxWrite = 20, useMlr = true, now = { clock },
            zone = { ZoneId.of("Europe/Amsterdam") }, log = { lines += it }, notifications = NotificationOptions(),
            answerWaitMs = 600_000, // this test is about the link layer giving up, not about the unanswered announcement
        )
        var ended: GarminBleException? = null
        session.onEnded = { ended = it }

        assertEquals(null, session.heardSecondsAgo(), "nothing heard yet")
        session.onNotification(registered(handle = 1, reliable = true))
        clock = clock.plusSeconds(95)
        assertEquals(95L, session.heardSecondsAgo())

        session.notifier!!.assumeSubscribed()
        session.notifier!!.post(note(7))
        assertTrue(lines.any { it.startsWith("to the watch: NOTIFICATION_UPDATE (5033), link: 0 unacknowledged, 0 waiting, window 32") }, lines.toString())
        assertTrue(lines.any { "announced notification 7 to the watch" in it && "last heard from the watch 95 s ago" in it }, lines.toString())

        manual.advance(5_001)
        assertEquals(null, ended, "not dead yet")
        manual.advance(60_000)
        assertEquals(GarminBleException.Reason.DISCONNECTED, ended?.reason, lines.toString())
        assertTrue(session.isEnded)
        assertTrue(lines.any { "the link is dead" in it }, lines.toString())
    }

    @Test
    fun `what the watch answers is named in the log, and a message nobody handles is answered unsupported`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = true)
        val session = connect(watch)
        eventually("the watch subscribes") { session.notifier!!.subscribed }
        assertEquals(PostResult.SENT, session.notifier!!.post(note(9)))
        eventually("the watch confirms the announcement") { log.any { "watch answered NOTIFICATION_UPDATE (5033): ACK" in it } }
        eventually("the notifier counts the confirmation") { session.notifier!!.stats.acknowledged >= 1 }
        assertTrue(log.any { "to the watch: SUPPORTED_FILE_TYPES_REQUEST (5031)" in it }, log.toString())
    }

    @Test
    fun `a link that has been quiet gets a small question, again and again`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = true)
        // the real clock, a heartbeat every 200 ms: quiet means 150 ms without a packet
        val session = connect(watch, heartbeatMs = 200, clock = { Instant.now() })
        eventually("the watch subscribes") { session.notifier!!.subscribed }
        eventually("the heartbeat goes out") { log.any { "heartbeat: the watch has been quiet" in it } }
        eventually("and again") { log.count { "heartbeat: the watch has been quiet" in it } >= 3 }
        // each one is a real question the watch can answer: a file types request after the introductions
        assertTrue(watch.fromPhone.count { it.type == GfdiType.SUPPORTED_FILE_TYPES_REQUEST } >= 3)
        session.close()
        val heartbeats = log.count { "heartbeat:" in it }
        Thread.sleep(500)
        assertEquals(heartbeats, log.count { "heartbeat:" in it }, "a closed session asks nothing more")
    }

    @Test
    fun `a watch whose messages stop being answered is noticed, what it missed is handed over, and the session ends to start again`() {
        val watch = FakeGarminWatch(files = emptyMap(), notifications = true, stuckAfterUpdates = 1)
        val session = connect(watch, answerWaitMs = 300)
        val missed = java.util.concurrent.CopyOnWriteArrayList<WatchNotification>()
        session.notifier!!.onUndelivered = { missed += it }
        val ended = java.util.concurrent.CompletableFuture<GarminBleException>()
        session.onEnded = { ended.complete(it) }
        eventually("the watch subscribes") { session.notifier!!.subscribed }

        assertEquals(PostResult.SENT, session.notifier!!.post(note(1)))
        eventually("the first one is shown and its last chunk confirmed") { session.notifier!!.stats.answered >= 1 }
        assertFalse(ended.isDone, "a watch that answers is left alone")

        assertEquals(PostResult.SENT, session.notifier!!.post(note(2)))
        val error = ended.get(5, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue(watch.stuck)
        assertEquals(GarminBleException.Reason.DISCONNECTED, error.reason)
        assertTrue("stopped answering" in (error.message ?: ""), error.message)
        assertEquals(listOf(2), missed.map { it.id }, "only the one that did not arrive goes again")
        assertTrue(log.any { "announcement 2" in it && "has sent nothing since" in it && "it is stuck" in it }, log.toString())
        assertTrue(session.isEnded)
    }

    @Test
    fun `the watch's protobuf questions are named in the log and told they are not handled`() {
        val watch = FakeGarminWatch(
            files = emptyMap(),
            extraAfterHello = listOf(
                // core_service, get_location_request
                GfdiMessage.build(GfdiType.PROTOBUF_REQUEST) { short(4); int(0); int(4); int(4); bytes(byteArrayOf(0x6a, 2, 0x1a, 0)) },
            ),
        )
        val session = connect(watch)
        eventually("the question is answered") { watch.fromPhone.any { it.type == GfdiType.RESPONSE && it.reader().short() == GfdiType.PROTOBUF_REQUEST } }
        assertTrue(log.any { it == "watch asked over protobuf: core_service, get_location_request; not handled, the watch is told so" }, log.toString())
        val answer = watch.fromPhone.first { it.type == GfdiType.RESPONSE && it.reader().short() == GfdiType.PROTOBUF_REQUEST }.payload
        assertEquals(listOf(GarminProtobuf.CHUNK_DISCARDED, GarminProtobuf.UNKNOWN_REQUEST_ID), answer.takeLast(2).map { it.toInt() and 0xFF })
        session.close()
    }

    @Test
    fun `the watch's calendar question is answered with an empty calendar, and the log says so once`() {
        val watch = FakeGarminWatch(
            files = emptyMap(),
            extraAfterHello = listOf(
                // calendar_events_service, calendar_events_request
                GfdiMessage.build(GfdiType.PROTOBUF_REQUEST) { short(9); int(0); int(4); int(4); bytes(byteArrayOf(0x0a, 2, 0x0a, 0)) },
            ),
        )
        val session = connect(watch)
        eventually("the calendar is sent") { watch.fromPhone.any { it.type == GfdiType.PROTOBUF_RESPONSE } }
        // first "received" (a plain ACK, as Gadgetbridge does for a whole question it handles), then the answer
        val ack = watch.fromPhone.first { it.type == GfdiType.RESPONSE && it.reader().short() == GfdiType.PROTOBUF_REQUEST }
        assertEquals(3, ack.payload.size, "original type and status, nothing about chunks")
        assertTrue(watch.fromPhone.indexOf(ack) < watch.fromPhone.indexOfFirst { it.type == GfdiType.PROTOBUF_RESPONSE })
        val r = watch.fromPhone.first { it.type == GfdiType.PROTOBUF_RESPONSE }.reader()
        assertEquals(listOf(9, 0, 6, 6), listOf(r.short(), r.int(), r.int(), r.int()))
        assertEquals(listOf(0x0a, 4, 0x12, 2, 0x08, 1), r.rest().map { it.toInt() and 0xFF })
        assertTrue(log.any { it == "watch asked over protobuf: calendar_events_service, calendar_events_request; answered: no calendar events" }, log.toString())
        assertFalse(log.any { it.startsWith("watch sent PROTOBUF_REQUEST") }, "the line above says it already: ${log}")
        session.close()
    }

    @Test
    fun `with the calendar switched on the watch gets today's and tomorrow's appointments, and the log only counts them`() {
        // the clock says 2026-11-19 14:30 in Amsterdam; the watch asks from 2026-11-19 00:00 to 2026-11-26 00:00 UTC
        val begin = Instant.parse("2026-11-19T00:00:00Z").epochSecond
        val end = Instant.parse("2026-11-26T00:00:00Z").epochSecond
        val request = byteArrayOf(0x08) + varint(begin) + byteArrayOf(0x10) + varint(end) + byteArrayOf(0x58, 20, 0x70, 5)
        val smart = byteArrayOf(0x0a, (request.size + 2).toByte(), 0x0a, request.size.toByte()) + request
        val watch = FakeGarminWatch(
            files = emptyMap(),
            extraAfterHello = listOf(
                GfdiMessage.build(GfdiType.PROTOBUF_REQUEST) { short(11); int(0); int(smart.size); int(smart.size); bytes(smart) },
            ),
        )
        val asked = CopyOnWriteArrayList<Pair<Instant, Instant>>()
        val session = connect(watch, setup = { s ->
            s.calendar = { from, to ->
                asked += from to to
                listOf(
                    CalendarItem("Dentist", Instant.parse("2026-11-19T15:00:00Z"), Instant.parse("2026-11-19T15:30:00Z"), location = "Main St"),
                    CalendarItem("Long run", Instant.parse("2026-11-20T07:00:00Z"), Instant.parse("2026-11-20T09:00:00Z")),
                )
            }
        })
        eventually("the calendar is sent") { watch.fromPhone.any { it.type == GfdiType.PROTOBUF_RESPONSE } }
        // the watch's own start (midnight UTC) to the day after tomorrow 00:00 in Amsterdam: never more than two days
        assertEquals(listOf(Instant.parse("2026-11-19T00:00:00Z") to Instant.parse("2026-11-20T23:00:00Z")), asked.toList())
        val r = watch.fromPhone.first { it.type == GfdiType.PROTOBUF_RESPONSE }.reader()
        assertEquals(11, r.short())
        r.int(); r.int(); r.int()
        val text = String(r.rest(), Charsets.ISO_8859_1)
        assertTrue("Dentist" in text && "Main St" in text && "Long run" in text, text)
        assertTrue(log.any { it == "watch asked over protobuf: calendar_events_service, calendar_events_request; answered: 2 calendar events" }, log.toString())
        assertFalse(log.any { "Dentist" in it || "Main St" in it }, "no title or place in the log: $log")
        session.close()
    }

    @Test
    fun `a calendar reader that fails costs the watch nothing but its appointments`() {
        val watch = FakeGarminWatch(
            files = emptyMap(),
            extraAfterHello = listOf(
                GfdiMessage.build(GfdiType.PROTOBUF_REQUEST) { short(9); int(0); int(4); int(4); bytes(byteArrayOf(0x0a, 2, 0x0a, 0)) },
            ),
        )
        val session = connect(watch, setup = { s -> s.calendar = { _, _ -> throw SecurityException("no permission") } })
        eventually("the calendar is sent") { watch.fromPhone.any { it.type == GfdiType.PROTOBUF_RESPONSE } }
        val r = watch.fromPhone.first { it.type == GfdiType.PROTOBUF_RESPONSE }.reader()
        r.short(); r.int(); r.int(); r.int()
        assertEquals(listOf(0x0a, 4, 0x12, 2, 0x08, 1), r.rest().map { it.toInt() and 0xFF })
        assertTrue(log.any { it == "calendar: SecurityException" }, log.toString())
        assertTrue(session.ready)
        session.close()
    }

    private fun varint(value: Long): ByteArray {
        val out = ArrayList<Byte>()
        var v = value
        while (v >= 0x80) {
            out += ((v and 0x7F) or 0x80).toByte()
            v = v ushr 7
        }
        out += v.toByte()
        return out.toByteArray()
    }
}
