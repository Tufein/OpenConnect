// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import java.time.Instant
import java.time.ZoneId

/** One appointment from the phone's calendar, as far as the watch gets it: no organiser, no description, no guests. */
data class CalendarItem(
    val title: String,
    val start: Instant,
    val end: Instant,
    val allDay: Boolean = false,
    val location: String? = null,
)

/**
 * v1.42.0 (B4): the watch's calendar question (`Smart.calendar_service.calendar_request`, Gadgetbridge's
 * `gdi_calendar_service.proto`) answered with the real appointments of today and tomorrow, when the person switched it
 * on. Without that the answer stays "OK, no events", byte for byte what the app sent before.
 *
 * Only the title, the place, the start, the end and "all day" go; never the organiser, the description, the guests or
 * the reminders, whatever the watch asks for. The answer is kept within one protobuf chunk ([MAX_BYTES], Gadgetbridge's
 * chunk size), so a very full day loses its last appointments instead of needing a chunked answer nobody has tried.
 */
object GarminCalendar {
    private const val CALENDAR_SERVICE = 1
    private const val CALENDAR_REQUEST = 1
    private const val CALENDAR_RESPONSE = 2
    private const val STATUS_OK = 1

    /** Seconds from 1970 to Garmin's own epoch, 31 December 1989 00:00 UTC. */
    const val GARMIN_EPOCH_OFFSET = 631_065_600L

    /** One protobuf chunk as Gadgetbridge sends them; the whole Smart message stays within it. */
    const val MAX_BYTES = 375

    /** A title or place longer than this is cut, even when the watch asks for more. */
    const val MAX_TEXT = 60

    /** The days that go: today and tomorrow. */
    const val DAYS = 2L

    /** What the watch asked: the window ([begin]..[end], in the watch's seconds) and how much it wants. */
    data class Request(
        val begin: Long? = null,
        val end: Long? = null,
        val includeTitle: Boolean = true,
        val includeLocation: Boolean = true,
        val includeAllDay: Boolean = true,
        val maxTitleLength: Int = 0,
        val maxLocationLength: Int = 0,
        val maxEvents: Int = 100,
    )

    /**
     * The request in [smart], or null when [smart] is not a calendar request. Unknown fields are skipped; a broken
     * message is not a request.
     */
    fun parseRequest(smart: ByteArray): Request? {
        val outer = Proto(smart)
        val tag = outer.varint() ?: return null
        if (tag.wire() != 2 || tag.field() != CALENDAR_SERVICE) return null
        val service = Proto(outer.take(outer.varint() ?: return null) ?: return null)
        val innerTag = service.varint() ?: return null
        if (innerTag.wire() != 2 || innerTag.field() != CALENDAR_REQUEST) return null
        val body = Proto(service.take(service.varint() ?: return null) ?: return null)
        var request = Request()
        while (true) {
            val fieldTag = body.varint() ?: break
            when (fieldTag.wire()) {
                0 -> {
                    val value = body.varint() ?: return null
                    request = when (fieldTag.field()) {
                        1 -> request.copy(begin = value)
                        2 -> request.copy(end = value)
                        4 -> request.copy(includeTitle = value != 0L)
                        5 -> request.copy(includeLocation = value != 0L)
                        9 -> request.copy(includeAllDay = value != 0L)
                        11 -> request.copy(maxTitleLength = value.coerceIn(0, 10_000).toInt())
                        12 -> request.copy(maxLocationLength = value.coerceIn(0, 10_000).toInt())
                        14 -> request.copy(maxEvents = value.coerceIn(0, 10_000).toInt())
                        else -> request
                    }
                }
                1 -> body.take(8) ?: return null
                2 -> body.take(body.varint() ?: return null) ?: return null
                5 -> body.take(4) ?: return null
                else -> return null
            }
        }
        return request
    }

    /**
     * Which clock the watch counts in. Gadgetbridge answers in seconds since 1970; Garmin counts from 1989 elsewhere. The
     * request's own begin tells: whichever reading lies nearer to [now] is the watch's clock, and the answer uses the same.
     */
    fun offset(request: Request, now: Instant): Long {
        val begin = request.begin ?: return 0L
        val asUnix = kotlin.math.abs(begin - now.epochSecond)
        val asGarmin = kotlin.math.abs(begin + GARMIN_EPOCH_OFFSET - now.epochSecond)
        return if (asGarmin < asUnix) GARMIN_EPOCH_OFFSET else 0L
    }

    /** Today 00:00 to the day after tomorrow 00:00, in [zone]. */
    fun window(now: Instant, zone: ZoneId): Pair<Instant, Instant> {
        val today = now.atZone(zone).toLocalDate()
        return today.atStartOfDay(zone).toInstant() to today.plusDays(DAYS).atStartOfDay(zone).toInstant()
    }

    /**
     * The part of today and tomorrow the watch asked about, or null when they do not overlap. A request without a window
     * gets the two days whole.
     */
    fun range(request: Request, now: Instant, zone: ZoneId): Pair<Instant, Instant>? {
        val (from, to) = window(now, zone)
        val shift = offset(request, now)
        val askedFrom = request.begin?.let { Instant.ofEpochSecond(it + shift) } ?: from
        val askedTo = request.end?.let { Instant.ofEpochSecond(it + shift) } ?: to
        val start = maxOf(from, askedFrom)
        val end = minOf(to, askedTo)
        return if (start.isBefore(end)) start to end else null
    }

    /** The answer: status OK and the [items] that overlap [range], earliest first, as many as fit. */
    fun answer(request: Request, items: List<CalendarItem>, range: Pair<Instant, Instant>?, now: Instant): Answer {
        val shift = offset(request, now)
        val chosen = if (range == null) {
            emptyList()
        } else {
            items.filter { (request.includeAllDay || !it.allDay) && (it.end.isAfter(range.first) && it.start.isBefore(range.second) || it.start == range.first) }
                .sortedWith(compareBy({ it.start }, { it.title }))
                .take(request.maxEvents)
        }
        val status = number(1, STATUS_OK.toLong())
        var events = ByteArray(0)
        var sent = 0
        for (item in chosen) {
            val event = field(2, event(item, request, shift))
            val whole = wrap(status + events + event)
            if (whole.size > MAX_BYTES) break
            events += event
            sent++
        }
        return Answer(wrap(status + events), sent, chosen.size - sent)
    }

    /** The Smart message to send, how many appointments it holds, and how many did not fit. */
    class Answer(val smart: ByteArray, val sent: Int, val left: Int)

    private fun wrap(response: ByteArray): ByteArray = field(CALENDAR_SERVICE, field(CALENDAR_RESPONSE, response))

    private fun event(item: CalendarItem, request: Request, shift: Long): ByteArray {
        var out = ByteArray(0)
        if (request.includeTitle) out += text(2, cut(item.title, request.maxTitleLength))
        val place = item.location?.trim().orEmpty()
        if (request.includeLocation && place.isNotEmpty()) out += text(3, cut(place, request.maxLocationLength))
        out += number(5, (item.start.epochSecond - shift).coerceIn(0, 0xFFFF_FFFFL))
        out += number(6, (item.end.epochSecond - shift).coerceIn(0, 0xFFFF_FFFFL))
        out += number(7, if (item.allDay) 1L else 0L)
        return out
    }

    /** [value] cut to [asked] characters (0 is "no limit") and never more than [MAX_TEXT], never inside a letter pair. */
    internal fun cut(value: String, asked: Int): String {
        val clean = value.replace(Regex("\\s+"), " ").trim()
        val limit = if (asked in 1 until MAX_TEXT) asked else MAX_TEXT
        if (clean.codePointCount(0, clean.length) <= limit) return clean
        return clean.substring(0, clean.offsetByCodePoints(0, limit))
    }

    private fun text(number: Int, value: String): ByteArray = field(number, value.toByteArray(Charsets.UTF_8))

    private fun field(number: Int, inner: ByteArray): ByteArray = varint((number.toLong() shl 3) or 2) + varint(inner.size.toLong()) + inner

    private fun number(number: Int, value: Long): ByteArray = varint(number.toLong() shl 3) + varint(value)

    private fun varint(value: Long): ByteArray {
        val out = ArrayList<Byte>()
        var v = value
        while (v >= 0x80 || v < 0) {
            out += ((v and 0x7F) or 0x80).toByte()
            v = v ushr 7
        }
        out += v.toByte()
        return out.toByteArray()
    }

    private fun Long.field(): Int = (this ushr 3).toInt()

    private fun Long.wire(): Int = (this and 0x07L).toInt()

    private class Proto(private val bytes: ByteArray) {
        private var pos = 0

        fun varint(): Long? {
            var result = 0L
            var shift = 0
            while (pos < bytes.size && shift < 64) {
                val b = bytes[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
            return null
        }

        fun take(count: Long): ByteArray? {
            if (count < 0 || count > bytes.size - pos) return null
            val out = bytes.copyOfRange(pos, pos + count.toInt())
            pos += count.toInt()
            return out
        }

        fun take(count: Int): ByteArray? = take(count.toLong())
    }
}
