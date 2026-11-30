// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.formats.Fit
import nl.tufein.openconnect.core.formats.Formats
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.67.0 (C7): the lengths of a pool swim, as a Garmin watch writes them into the activity file (FIT `length`, message
 * 101), and the pool's length from the session: read, written back, kept through the backup and a merge, and added up
 * like Garmin Connect does (SWOLF, strokes per length, pace per 100 m, intervals between rests).
 */
class SwimmingTest {
    private val start = Instant.parse("2026-11-30T18:00:00Z")
    private fun at(s: Long) = start.plusSeconds(s)
    private val crawl1 = SwimLength(start, 30.0, strokes = 16, stroke = SwimStroke.FREESTYLE)
    private val crawl2 = SwimLength(at(30), 32.0, strokes = 18, stroke = SwimStroke.FREESTYLE)
    private val wall1 = SwimLength(at(62), 20.0, rest = true)
    private val breast1 = SwimLength(at(82), 40.0, strokes = 12, stroke = SwimStroke.BREASTSTROKE)
    private val breast2 = SwimLength(at(122), 42.0, strokes = 14, stroke = SwimStroke.BREASTSTROKE)
    private val wall2 = SwimLength(at(164), 30.0, rest = true)
    private val drill = SwimLength(at(194), 49.0, stroke = SwimStroke.DRILL)
    private val lengths = listOf(crawl1, crawl2, wall1, breast1, breast2, wall2, drill)
    private val swim = Activity(
        id = "watch:9", source = "watch", name = "Pool swim", sport = Sport.SWIMMING, startTime = start, durationS = 243.0,
        distanceM = 125.0, deviceName = "fenix 8", poolLengthM = 25.0, lengths = lengths,
    )

    @Test
    fun `a FIT file keeps every length and the pool both ways, and a run has neither`() {
        val back = Formats.import(Formats.export(swim, "fit").bytes, "swim.fit")
        assertEquals(Sport.SWIMMING, back.sport)
        assertEquals(25.0, back.poolLengthM)
        assertEquals(lengths, back.lengths)

        val yards = Formats.import(Formats.export(swim.copy(poolLengthM = 22.86), "fit").bytes, "yards.fit")
        assertEquals(22.86, yards.poolLengthM, "a pool of 25 yards, in metres")

        val run = Formats.import(Formats.export(TestData.activity(), "fit").bytes, "run.fit")
        assertEquals(emptyList(), run.lengths)
        assertNull(run.poolLengthM)
    }

    @Test
    fun `a length message as the watch writes it, with its own timestamp and Garmin's numbers`() {
        val end = start.plusSeconds(31).epochSecond - FIT_EPOCH
        val file = withLengths(
            // freestyle (0), 31 s on the timer, 16 strokes, swum (1), and only the timestamp (the end)
            length(timestamp = end, timerMs = 31_000, strokes = 16, stroke = 0, type = 1),
            // a rest at the wall (0): only its time
            length(timestamp = end + 20, timerMs = 20_000, type = 0),
            // no timer time: the elapsed time stands in; a stroke Garmin's list does not have is no stroke
            length(timestamp = end + 55, elapsedMs = 35_000, strokes = 20, stroke = 9, type = 1),
            // a length with nothing in it is no length
            length(timestamp = end + 60, type = 1),
        )
        val read = Formats.import(file, "swim.fit")
        assertEquals(
            listOf(
                SwimLength(start, 31.0, strokes = 16, stroke = SwimStroke.FREESTYLE),
                SwimLength(at(31), 20.0, rest = true),
                SwimLength(at(51), 35.0, strokes = 20),
            ),
            read.lengths,
        )
        assertEquals(25.0, read.poolLengthM)
    }

    @Test
    fun `values the watch cannot mean are left out, not the length`() {
        assertEquals(
            SwimLength(stroke = SwimStroke.BACKSTROKE),
            Swimming.fromFit(start = null, timerMs = 2L * 3_600_000, strokes = 600, stroke = 1, lengthType = 1),
        )
        assertNull(Swimming.fromFit(null, null, null, null, 0), "an empty rest")
        assertEquals(25.0, Swimming.poolFromFit(2_500))
        assertEquals(22.86, Swimming.poolFromFit(2_286))
        assertNull(Swimming.poolFromFit(500), "a pool of 5 m")
        assertNull(Swimming.poolFromFit(20_000), "a pool of 200 m")
        assertNull(Swimming.poolFromFit(null))
        assertEquals(SwimStroke.REVERSE_IM, SwimStroke.fromFit(8))
        assertNull(SwimStroke.fromFit(9))
        assertNull(SwimStroke.fromFit(-1))
        assertEquals(SwimStroke.entries.size, SwimStroke.entries.map { it.fit }.toSet().size, "one number per stroke")
    }

    @Test
    fun `the totals count the lengths swum, the rests only as rest, and SWOLF is seconds plus strokes`() {
        val s = Swimming.summary(lengths, 25.0)
        assertEquals(5, s.lengths)
        assertEquals(125.0, s.distanceM)
        assertEquals(30.0 + 32 + 40 + 42 + 49, s.swimS)
        assertEquals(50.0, s.restS)
        assertEquals(16 + 18 + 12 + 14, s.strokes)
        assertEquals(15.0, s.strokesPerLength, "the drill length has no strokes and does not count")
        // (30+16 + 32+18 + 40+12 + 42+14) / 4
        assertEquals(51.0, s.swolf)
        assertEquals(193.0 / 125 * 100, s.pace100S!!, 1e-9)
        assertEquals(mapOf(SwimStroke.FREESTYLE to 2, SwimStroke.BREASTSTROKE to 2, SwimStroke.DRILL to 1), s.byStroke)

        val noPool = Swimming.summary(lengths, null)
        assertNull(noPool.distanceM, "without a pool there is no distance")
        assertNull(noPool.pace100S)
        assertEquals(SwimSummary(0, null, 0.0, 0.0, 0, null, null, null, emptyMap()), Swimming.summary(emptyList(), null))
    }

    @Test
    fun `the lengths between two rests make an interval, with the rest after it`() {
        val intervals = Swimming.intervals(lengths)
        assertEquals(listOf(listOf(crawl1, crawl2), listOf(breast1, breast2), listOf(drill)), intervals.map { it.lengths })
        assertEquals(listOf(20.0, 30.0, null), intervals.map { it.restAfterS })
        assertEquals(listOf(SwimStroke.FREESTYLE, SwimStroke.BREASTSTROKE, SwimStroke.DRILL), intervals.map { it.stroke })

        val mixed = Swimming.intervals(listOf(wall1, crawl1, breast1, wall2, wall1))
        assertEquals(1, mixed.size, "a rest before the first length starts nothing")
        assertEquals(SwimStroke.MIXED, mixed.single().stroke)
        assertEquals(50.0, mixed.single().restAfterS, "two rests in a row are one")
        assertNull(SwimInterval(listOf(SwimLength(durationS = 30.0)), null).stroke)
    }

    @Test
    fun `the database text and the backup read back the same, and damage reads as no lengths`() {
        assertEquals(lengths, Swimming.decode(Swimming.encode(lengths)))
        assertNull(Swimming.encode(emptyList()), "no lengths, no text")
        assertEquals(emptyList(), Swimming.decode("not json"))
        assertEquals(emptyList(), Swimming.decode(null))
        assertEquals(
            listOf(SwimLength(strokes = 3), SwimLength(rest = true, durationS = 30.0)),
            Swimming.decode("""[1, "x", {"strokes":3,"stroke":"doggy","durationS":-4}, {"type":"rest","durationS":30}]"""),
            "what is not a length is skipped, an unknown stroke and an impossible time are no value",
        )
        val many = List(Swimming.MAX_LENGTHS + 20) { crawl1 }
        assertEquals(Swimming.MAX_LENGTHS, Swimming.decode(Swimming.encode(many)).size)
    }

    @Test
    fun `a backup keeps the lengths and the pool, and an activity without them writes neither`() {
        val repo = InMemoryRepository().apply {
            upsertActivity(swim)
            upsertActivity(TestData.activity())
        }
        val json = Backup.writeJson(repo, Instant.parse("2026-11-30T19:00:00Z"))
        assertEquals(1, Regex("\"lengths\"").findAll(json).count(), "only the swim has lengths")
        assertEquals(1, Regex("\"poolLengthM\"").findAll(json).count(), "and a pool")
        assertTrue(json.contains("\"stroke\":\"breaststroke\""), "the stroke is written by its FIT name")
        val restored = InMemoryRepository()
        Backup.restore(json.toByteArray(Charsets.UTF_8), restored)
        assertEquals(lengths, restored.getActivity(swim.id)!!.lengths)
        assertEquals(25.0, restored.getActivity(swim.id)!!.poolLengthM)
        assertEquals(emptyList(), restored.getActivity(TestData.activity().id)!!.lengths)
        assertNull(restored.getActivity(TestData.activity().id)!!.poolLengthM)
    }

    @Test
    fun `merging two recordings of one swim keeps the lengths and pool of the one that has them`() {
        val fromPhone = swim.copy(id = "import:1", lengths = emptyList(), poolLengthM = null)
        val merged = ActivityMerge.fill(fromPhone, swim)
        assertEquals(lengths, merged.lengths)
        assertEquals(25.0, merged.poolLengthM)
        assertEquals(listOf(drill), ActivityMerge.fill(swim.copy(lengths = listOf(drill), poolLengthM = 50.0), swim).lengths, "the kept one's own lengths win")
    }

    // ---------------------------------------------------------------------------------- a watch's length message

    private val FIT_EPOCH = 631_065_600L

    /** One `length` record on local message 9 after its definition: 253 timestamp, 3 elapsed, 4 timer, 5 strokes, 7 stroke, 12 type. */
    private fun length(timestamp: Long, elapsedMs: Long? = null, timerMs: Long? = null, strokes: Long? = null, stroke: Long? = null, type: Long): ByteArray {
        val b = ByteArrayOutputStream()
        // definition: local 9, little endian, global 101, six fields (number, size, base type)
        b.write(byteArrayOf(0x49, 0, 0, 101, 0, 6))
        b.write(byteArrayOf(253.toByte(), 4, 0x86.toByte(), 3, 4, 0x86.toByte(), 4, 4, 0x86.toByte(), 5, 2, 0x84.toByte(), 7, 1, 0, 12, 1, 0))
        b.write(9)
        fun le(value: Long, size: Int) = repeat(size) { i -> b.write(((value shr (8 * i)) and 0xFF).toInt()) }
        le(timestamp, 4)
        le(elapsedMs ?: 0xFFFF_FFFFL, 4)
        le(timerMs ?: 0xFFFF_FFFFL, 4)
        le(strokes ?: 0xFFFF, 2)
        le(stroke ?: 0xFF, 1)
        le(type, 1)
        return b.toByteArray()
    }

    /** Cercis's own export of the swim without lengths (the pool stays), with [extra] records added the way a watch writes them. */
    private fun withLengths(vararg extra: ByteArray): ByteArray {
        val file = Formats.export(swim.copy(lengths = emptyList()), "fit").bytes
        val add = extra.fold(ByteArray(0)) { acc, x -> acc + x }
        val header = file[0].toInt() and 0xFF
        val size = ByteBuffer.wrap(file, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        val out = file.copyOfRange(0, header + size) + add + ByteArray(2)
        ByteBuffer.wrap(out, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(size + add.size)
        val headerCrc = Fit.crc16(out, 0, 12)
        out[12] = headerCrc.toByte()
        out[13] = (headerCrc shr 8).toByte()
        val crc = Fit.crc16(out, 0, out.size - 2)
        out[out.size - 2] = crc.toByte()
        out[out.size - 1] = (crc shr 8).toByte()
        return out
    }
}
