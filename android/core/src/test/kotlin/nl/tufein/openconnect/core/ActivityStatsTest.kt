// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.formats.Fit
import nl.tufein.openconnect.core.formats.Formats
import java.io.ByteArrayOutputStream
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.69.0: more of what a watch writes in the session of an activity (FIT `session`, message 18): the elapsed time with
 * the pauses (7), the moving time (59), the top speed (125, else 15), the descent (23) and the temperature (57, 58, 150).
 * Read, written back, kept through the backup and a merge.
 */
class ActivityStatsTest {
    private val start = Instant.parse("2026-11-30T07:00:00Z")
    private val frosty = ActivityStats(elapsedS = 1_900.0, movingS = 1_750.5, maxSpeedMps = 5.25, descentM = 28, avgTempC = 4, minTempC = -2, maxTempC = 9)
    private val run = Activity(
        id = "watch:13", source = "watch", name = "Frosty run", sport = Sport.RUNNING, startTime = start, durationS = 1_800.0,
        distanceM = 5_000.0, deviceName = "fenix 8", stats = frosty,
    )

    @Test
    fun `a FIT file keeps the stats both ways, and an activity without them gets none`() {
        val back = Formats.import(Formats.export(run, "fit").bytes, "frosty.fit")
        assertEquals(frosty, back.stats)
        assertEquals(1_800.0, back.durationS, "the duration stays the timer time")

        assertNull(Formats.import(Formats.export(run.copy(stats = null), "fit").bytes, "plain.fit").stats, "no pause and nothing else: no stats")
        assertNull(Formats.import(Formats.export(TestData.activity(), "fit").bytes, "run.fit").stats)
    }

    @Test
    fun `a session as a watch writes it, where the enhanced top speed wins`() {
        val s = start.epochSecond - FIT_EPOCH
        // a ride: one hour on the timer, 1:02:05 from start to finish, 58:20 in motion, a top speed of 12.345 m/s in the
        // enhanced field and a rounded 12.000 in the old one, 410 m down, 31 °C on average at the wrist, 18 to 33
        val file = fitFile(
            session(
                timestamp = s + 3_725, start = s, elapsedMs = 3_725_000, timerMs = 3_600_000, sport = 2, movingMs = 3_500_000,
                enhancedMaxSpeed = 12_345, maxSpeed = 12_000, descent = 410, avgTemp = 31, maxTemp = 33, minTemp = 18,
            ),
        )
        val ride = Formats.import(file, "ride.fit")
        assertEquals(Sport.CYCLING, ride.sport)
        assertEquals(3_600.0, ride.durationS)
        assertEquals(ActivityStats(3_725.0, 3_500.0, 12.345, 410, 31, 18, 33), ride.stats)
    }

    @Test
    fun `values the watch cannot mean are left out, and an elapsed time without a pause says nothing`() {
        assertEquals(
            ActivityStats(maxTempC = 25),
            ActivityStats.fromFit(
                elapsedMs = 8L * 86_400_000, timerMs = 1_000, movingMs = null, maxSpeed = 70_000, descent = 30_000,
                avgTemp = 80, minTemp = -70, maxTemp = 25,
            ),
        )
        assertNull(ActivityStats.fromFit(null, null, null, null, null, null, null, null), "nothing")
        assertNull(ActivityStats.fromFit(1_800_400, 1_800_000, null, 0, null, null, null, null), "no pause, and a top speed of 0")
        assertEquals(ActivityStats(elapsedS = 1_801.0), ActivityStats.fromFit(1_801_000, 1_800_000, null, null, null, null, null, null))
        assertEquals(ActivityStats(elapsedS = 60.0), ActivityStats.fromFit(60_000, null, null, null, null, null, null, null), "no timer time to compare with")
    }

    @Test
    fun `the database text and the backup read back the same, and damage reads as none`() {
        assertEquals(frosty, ActivityStats.decode(ActivityStats.encode(frosty)))
        assertNull(ActivityStats.encode(null))
        assertNull(ActivityStats.encode(ActivityStats()), "an empty object is no stats")
        assertNull(ActivityStats.decode("not json"))
        assertNull(ActivityStats.decode("[1, 2]"))
        assertNull(ActivityStats.decode(null))
        assertEquals(
            ActivityStats(maxSpeedMps = 5.0),
            ActivityStats.decode("""{"descentM":-3,"avgTempC":"warm","maxSpeedMps":5,"movingS":null}"""),
            "an impossible descent, a word for a temperature and a null are no value",
        )
    }

    @Test
    fun `a backup keeps the stats, and an activity without them writes none`() {
        val repo = InMemoryRepository().apply {
            upsertActivity(run)
            upsertActivity(TestData.activity())
        }
        val json = Backup.writeJson(repo, Instant.parse("2026-11-30T20:00:00Z"))
        assertEquals(1, Regex("\"stats\"").findAll(json).count(), "only the frosty run has stats")
        assertTrue(json.contains("\"minTempC\":-2"), "below zero stays below zero")
        val restored = InMemoryRepository()
        Backup.restore(json.toByteArray(Charsets.UTF_8), restored)
        assertEquals(frosty, restored.getActivity(run.id)!!.stats)
        assertNull(restored.getActivity(TestData.activity().id)!!.stats)
    }

    @Test
    fun `merging two recordings of one run keeps the stats of the one that has them`() {
        val fromPhone = run.copy(id = "import:1", stats = null)
        assertEquals(frosty, ActivityMerge.fill(fromPhone, run).stats)
        val own = ActivityStats(descentM = 3)
        assertEquals(own, ActivityMerge.fill(run.copy(stats = own), run).stats, "the kept one's own stats win")
    }

    // ------------------------------------------------------------------------------- a watch's session message

    private val FIT_EPOCH = 631_065_600L

    /** One `session` record on local message 0 after its definition, with the fields a watch writes for these stats. */
    private fun session(
        timestamp: Long, start: Long, elapsedMs: Long, timerMs: Long, sport: Long, movingMs: Long, enhancedMaxSpeed: Long, maxSpeed: Long,
        descent: Long, avgTemp: Long, maxTemp: Long, minTemp: Long,
    ): ByteArray {
        val b = ByteArrayOutputStream()
        // definition: local 0, little endian, global 18, twelve fields (number, size, base type)
        b.write(byteArrayOf(0x40, 0, 0, 18, 0, 12))
        b.write(
            byteArrayOf(
                253.toByte(), 4, 0x86.toByte(), 2, 4, 0x86.toByte(), 7, 4, 0x86.toByte(), 8, 4, 0x86.toByte(), 5, 1, 0,
                59, 4, 0x86.toByte(), 125, 4, 0x86.toByte(), 15, 2, 0x84.toByte(), 23, 2, 0x84.toByte(),
                57, 1, 0x01, 58, 1, 0x01, 150.toByte(), 1, 0x01,
            ),
        )
        b.write(0)
        fun le(value: Long, size: Int) = repeat(size) { i -> b.write(((value shr (8 * i)) and 0xFF).toInt()) }
        le(timestamp, 4)
        le(start, 4)
        le(elapsedMs, 4)
        le(timerMs, 4)
        le(sport, 1)
        le(movingMs, 4)
        le(enhancedMaxSpeed, 4)
        le(maxSpeed, 2)
        le(descent, 2)
        le(avgTemp, 1)
        le(maxTemp, 1)
        le(minTemp, 1)
        return b.toByteArray()
    }

    /** A FIT file of [records] alone: the 14-byte header with its CRC, the records and the file's CRC. */
    private fun fitFile(vararg records: ByteArray): ByteArray {
        val body = records.fold(ByteArray(0)) { acc, x -> acc + x }
        val header = ByteArray(14)
        header[0] = 14
        header[1] = 0x20
        header[2] = (2132 and 0xFF).toByte()
        header[3] = (2132 shr 8).toByte()
        for (i in 0 until 4) header[4 + i] = ((body.size shr (8 * i)) and 0xFF).toByte()
        ".FIT".toByteArray(Charsets.US_ASCII).copyInto(header, 8)
        val headerCrc = Fit.crc16(header, 0, 12)
        header[12] = headerCrc.toByte()
        header[13] = (headerCrc shr 8).toByte()
        val out = header + body + ByteArray(2)
        val crc = Fit.crc16(out, 0, out.size - 2)
        out[out.size - 2] = crc.toByte()
        out[out.size - 1] = (crc shr 8).toByte()
        return out
    }
}
