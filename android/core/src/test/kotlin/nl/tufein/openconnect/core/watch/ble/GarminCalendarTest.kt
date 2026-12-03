package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GarminCalendarTest {
    private val zone = ZoneId.of("Europe/Brussels")
    private val now = Instant.parse("2026-11-29T09:00:00Z") // 10:00 in Brussels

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

    private fun field(number: Int, inner: ByteArray) = varint((number.toLong() shl 3) or 2) + varint(inner.size.toLong()) + inner
    private fun number(number: Int, value: Long) = varint(number.toLong() shl 3) + varint(value)
    private fun smart(vararg parts: ByteArray) = field(1, field(1, parts.fold(ByteArray(0)) { a, b -> a + b }))

    /** The answer read back: the status and, per event, its fields by number. */
    private fun read(smart: ByteArray): Pair<Long?, List<Map<Int, Any>>> {
        fun fields(bytes: ByteArray): List<Pair<Int, Any>> {
            val out = ArrayList<Pair<Int, Any>>()
            var pos = 0
            fun v(): Long {
                var r = 0L
                var s = 0
                while (true) {
                    val b = bytes[pos++].toInt() and 0xFF
                    r = r or ((b and 0x7F).toLong() shl s)
                    if (b and 0x80 == 0) return r
                    s += 7
                }
            }
            while (pos < bytes.size) {
                val tag = v()
                val n = (tag ushr 3).toInt()
                when ((tag and 7).toInt()) {
                    0 -> out += n to v()
                    2 -> {
                        val len = v().toInt()
                        out += n to bytes.copyOfRange(pos, pos + len)
                        pos += len
                    }
                    else -> error("wire type")
                }
            }
            return out
        }
        val service = fields(smart).single().also { assertEquals(1, it.first) }.second as ByteArray
        val response = fields(service).single().also { assertEquals(2, it.first) }.second as ByteArray
        val all = fields(response)
        val status = all.firstOrNull { it.first == 1 }?.second as Long?
        val events = all.filter { it.first == 2 }.map { (_, b) ->
            fields(b as ByteArray).associate { (n, value) -> n to if (value is ByteArray) String(value, Charsets.UTF_8) else value }
        }
        return status to events
    }

    @Test
    fun `the request is read with Gadgetbridge's defaults, unknown fields skipped, and anything else is not a request`() {
        val request = GarminCalendar.parseRequest(
            smart(number(1, 100), number(2, 200), number(3, 1), number(5, 0), number(11, 20), number(14, 4), field(99, byteArrayOf(1, 2))),
        )
        assertNotNull(request)
        assertEquals(GarminCalendar.Request(begin = 100, end = 200, includeLocation = false, maxTitleLength = 20, maxEvents = 4), request)
        assertEquals(GarminCalendar.Request(), GarminCalendar.parseRequest(byteArrayOf(0x0a, 2, 0x0a, 0)))
        // a Connect IQ web request, a broken length, nothing at all
        assertNull(GarminCalendar.parseRequest(byteArrayOf(0x12, 5, 0x2a, 3, 0x0a, 1, 0x61)))
        assertNull(GarminCalendar.parseRequest(byteArrayOf(0x0a, 9, 0x0a, 0)))
        assertNull(GarminCalendar.parseRequest(ByteArray(0)))
    }

    @Test
    fun `the answer counts in the watch's own clock, whichever the request uses`() {
        val unix = GarminCalendar.Request(begin = now.epochSecond - 3600)
        val garmin = GarminCalendar.Request(begin = now.epochSecond - GarminCalendar.GARMIN_EPOCH_OFFSET - 3600)
        assertEquals(0L, GarminCalendar.offset(unix, now))
        assertEquals(GarminCalendar.GARMIN_EPOCH_OFFSET, GarminCalendar.offset(garmin, now))
        assertEquals(0L, GarminCalendar.offset(GarminCalendar.Request(), now), "no window: seconds since 1970, as Gadgetbridge")

        val item = CalendarItem("Run", Instant.parse("2026-11-29T17:00:00Z"), Instant.parse("2026-11-29T18:00:00Z"))
        val inGarmin = read(GarminCalendar.answer(garmin, listOf(item), GarminCalendar.range(garmin, now, zone), now).smart).second.single()
        assertEquals(item.start.epochSecond - GarminCalendar.GARMIN_EPOCH_OFFSET, inGarmin[5])
        val inUnix = read(GarminCalendar.answer(unix, listOf(item), GarminCalendar.range(unix, now, zone), now).smart).second.single()
        assertEquals(item.start.epochSecond, inUnix[5])
        assertEquals(item.end.epochSecond, inUnix[6])
        assertEquals(0L, inUnix[7])
    }

    @Test
    fun `only today and tomorrow go, inside the window the watch asked for`() {
        assertEquals(
            Instant.parse("2026-11-28T23:00:00Z") to Instant.parse("2026-11-30T23:00:00Z"),
            GarminCalendar.window(now, zone),
        )
        // a week asked: still two days
        val week = GarminCalendar.Request(begin = now.epochSecond, end = now.epochSecond + 7 * 86_400)
        assertEquals(now to Instant.parse("2026-11-30T23:00:00Z"), GarminCalendar.range(week, now, zone))
        // last week asked: nothing
        val past = GarminCalendar.Request(begin = now.epochSecond - 8 * 86_400, end = now.epochSecond - 7 * 86_400)
        assertNull(GarminCalendar.range(past, now, zone))
        val (status, events) = read(GarminCalendar.answer(past, listOf(CalendarItem("x", now, now.plusSeconds(60))), null, now).smart)
        assertEquals(1L, status)
        assertTrue(events.isEmpty())

        val range = GarminCalendar.range(GarminCalendar.Request(), now, zone)
        val items = listOf(
            CalendarItem("Day after", Instant.parse("2026-12-01T08:00:00Z"), Instant.parse("2026-12-01T09:00:00Z")),
            CalendarItem("Tomorrow", Instant.parse("2026-11-30T08:00:00Z"), Instant.parse("2026-11-30T09:00:00Z"), location = "  Park \n gate "),
            CalendarItem("Yesterday evening into today", Instant.parse("2026-11-28T22:00:00Z"), Instant.parse("2026-11-29T00:30:00Z")),
            CalendarItem("Holiday", Instant.parse("2026-11-28T23:00:00Z"), Instant.parse("2026-11-29T23:00:00Z"), allDay = true),
        )
        val answer = GarminCalendar.answer(GarminCalendar.Request(), items, range, now)
        val got = read(answer.smart).second
        assertEquals(listOf("Yesterday evening into today", "Holiday", "Tomorrow"), got.map { it[2] })
        assertEquals(1L, got[1][7])
        assertEquals("Park gate", got[2][3])
        assertEquals(3, answer.sent)
        assertEquals(0, answer.left)
    }

    @Test
    fun `a watch that asks for timed events only leaves the all-day holiday out`() {
        val range = GarminCalendar.range(GarminCalendar.Request(), now, zone)
        val items = listOf(
            CalendarItem("Holiday", Instant.parse("2026-11-28T23:00:00Z"), Instant.parse("2026-11-29T23:00:00Z"), allDay = true),
            CalendarItem("Run", Instant.parse("2026-11-29T17:00:00Z"), Instant.parse("2026-11-29T18:00:00Z")),
        )
        val answer = GarminCalendar.answer(GarminCalendar.Request(includeAllDay = false), items, range, now)
        assertEquals(listOf("Run"), read(answer.smart).second.map { it[2] })
        assertEquals(1, answer.sent)
    }

    @Test
    fun `the watch's limits are kept, and the answer always fits in one chunk`() {
        val range = GarminCalendar.range(GarminCalendar.Request(), now, zone)
        val items = (0 until 30).map { i ->
            CalendarItem("Meeting number $i with a rather long title that goes on", now.plusSeconds(i * 600L), now.plusSeconds(i * 600L + 300), location = "Room $i")
        }
        val few = GarminCalendar.Request(includeLocation = false, maxTitleLength = 10, maxEvents = 3)
        val small = read(GarminCalendar.answer(few, items, range, now).smart).second
        assertEquals(listOf("Meeting nu", "Meeting nu", "Meeting nu"), small.map { it[2] })
        assertTrue(small.none { 3 in it }, "no place when the watch does not want it")

        val all = GarminCalendar.answer(GarminCalendar.Request(), items, range, now)
        assertTrue(all.smart.size <= GarminCalendar.MAX_BYTES, "${all.smart.size} bytes")
        assertTrue(all.sent in 1 until 30)
        assertEquals(30, all.sent + all.left)
        assertEquals(all.sent, read(all.smart).second.size)

        val noTitle = read(GarminCalendar.answer(GarminCalendar.Request(includeTitle = false), items.take(1), range, now).smart).second.single()
        assertTrue(2 !in noTitle)
    }

    @Test
    fun `a long title is cut at sixty letters, never inside a letter pair`() {
        assertEquals("a".repeat(60), GarminCalendar.cut("a".repeat(80), 0))
        assertEquals("a".repeat(60), GarminCalendar.cut("a".repeat(80), 500))
        val smiles = "😀".repeat(5)
        assertEquals("😀".repeat(3), GarminCalendar.cut(smiles, 3))
        assertEquals("Lunch with Ann", GarminCalendar.cut("  Lunch\twith\n Ann ", 0))
    }
}
