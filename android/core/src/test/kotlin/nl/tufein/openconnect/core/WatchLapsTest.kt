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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.68.0: the laps a watch records (FIT `lap`, message 19), ended by the lap button, by auto lap or by the next step of
 * a workout: read, written back, kept through the backup and a merge. One lap is the whole activity and no lap list.
 */
class WatchLapsTest {
    private val start = Instant.parse("2026-11-30T19:00:00Z")
    private fun at(s: Long) = start.plusSeconds(s)
    private val warmUp = WatchLap(start, 600.0, 1800.0, avgHr = 128, intensity = LapIntensity.WARMUP)
    private val hard = WatchLap(at(600), 240.0, 1000.0, avgHr = 171, avgPower = 310, ascentM = 4, intensity = LapIntensity.INTERVAL)
    private val easy = WatchLap(at(840), 120.0, 300.0, avgHr = 140, intensity = LapIntensity.RECOVERY)
    private val coolDown = WatchLap(at(960), 300.0, 900.0, avgHr = 132, intensity = LapIntensity.COOLDOWN)
    private val laps = listOf(warmUp, hard, easy, coolDown)
    private val run = Activity(
        id = "watch:11", source = "watch", name = "Intervals", sport = Sport.RUNNING, startTime = start, durationS = 1_260.0,
        distanceM = 4_000.0, deviceName = "fenix 8", laps = laps,
    )

    @Test
    fun `a FIT file keeps every lap both ways, and one lap is no lap list`() {
        val back = Formats.import(Formats.export(run, "fit").bytes, "laps.fit")
        assertEquals(laps, back.laps)

        val plain = Formats.import(Formats.export(run.copy(laps = emptyList()), "fit").bytes, "plain.fit")
        assertEquals(emptyList(), plain.laps, "the one lap of the whole activity is no lap list")
        val single = Formats.import(Formats.export(run.copy(laps = listOf(warmUp)), "fit").bytes, "single.fit")
        assertEquals(emptyList(), single.laps)
        assertEquals(emptyList(), Formats.import(Formats.export(TestData.activity(), "fit").bytes, "run.fit").laps)
    }

    @Test
    fun `a lap message as the watch writes it, with its own timestamp and Garmin's numbers`() {
        val end = start.plusSeconds(300).epochSecond - FIT_EPOCH
        val file = withLaps(
            // 300 s on the timer, 1000 m (100000 cm), 150 bpm, no power, 7 m up, active (0); only the timestamp (the end)
            lap(timestamp = end, timerMs = 300_000, distanceCm = 100_000, hr = 150, ascent = 7, intensity = 0),
            // no timer time: the elapsed time stands in; Garmin's "invalid" heart rate and an intensity it does not have
            lap(timestamp = end + 200, elapsedMs = 200_000, power = 250, intensity = 9),
            // a lap with nothing in it is no lap
            lap(timestamp = end + 210),
        )
        val read = Formats.import(file, "laps.fit").laps
        // the file is Cercis's own export without laps, so it starts with the one lap of the whole activity
        assertEquals(WatchLap(start, 1_260.0, 4_000.0), read.first())
        assertEquals(
            listOf(
                WatchLap(start, 300.0, 1_000.0, avgHr = 150, ascentM = 7, intensity = LapIntensity.ACTIVE),
                WatchLap(at(300), 200.0, avgPower = 250),
            ),
            read.drop(1),
        )
    }

    @Test
    fun `values the watch cannot mean are left out, not the lap`() {
        assertEquals(
            WatchLap(distanceM = 500.0, intensity = LapIntensity.WARMUP),
            WatchLaps.fromFit(start = null, timerMs = 2L * 86_400_000, distanceCm = 50_000, avgHr = 300, avgPower = 5_000, ascent = 20_000, intensity = 2),
        )
        assertEquals(WatchLap(durationS = 60.0), WatchLaps.fromFit(null, 60_000, null, 10, null, null, null), "10 bpm is no heart rate")
        assertNull(WatchLaps.fromFit(null, null, null, 150, 200, 10, 0), "a lap without a time and a distance")
        assertEquals(LapIntensity.OTHER, LapIntensity.fromFit(6))
        assertNull(LapIntensity.fromFit(7))
        assertNull(LapIntensity.fromFit(-1))
        assertEquals(LapIntensity.entries.size, LapIntensity.entries.map { it.fit }.toSet().size, "one number per intensity")
    }

    @Test
    fun `one lap is kept as none, a workout says what each step was, and pace needs a distance`() {
        assertEquals(emptyList(), WatchLaps.kept(listOf(warmUp)))
        assertEquals(listOf(warmUp, hard), WatchLaps.kept(listOf(warmUp, hard)))
        assertEquals(WatchLaps.MAX_LAPS, WatchLaps.kept(List(WatchLaps.MAX_LAPS + 5) { hard }).size)

        assertTrue(WatchLaps.isWorkout(laps))
        assertFalse(WatchLaps.isWorkout(listOf(hard.copy(intensity = LapIntensity.ACTIVE), easy.copy(intensity = null))), "plain laps")

        val km = WatchLap(durationS = 300.0, distanceM = 1_000.0)
        assertEquals(300.0, km.paceSPerKm)
        assertEquals(1_000.0 / 300.0, km.speedMps)
        assertNull(km.copy(distanceM = 5.0).paceSPerKm, "five metres say nothing about a pace")
        assertNull(km.copy(durationS = 0.0).speedMps)
        assertNull(km.copy(distanceM = null).paceSPerKm)
    }

    @Test
    fun `the database text and the backup read back the same, and damage reads as no laps`() {
        assertEquals(laps, WatchLaps.decode(WatchLaps.encode(laps)))
        assertNull(WatchLaps.encode(emptyList()), "no laps, no text")
        assertEquals(emptyList(), WatchLaps.decode("not json"))
        assertEquals(emptyList(), WatchLaps.decode(null))
        assertEquals(
            listOf(WatchLap(durationS = 90.0, intensity = LapIntensity.REST), WatchLap(distanceM = 400.0)),
            WatchLaps.decode("""[1, "x", {"durationS":90,"intensity":"rest","avgHr":900}, {"distanceM":400,"intensity":"sprint","avgPower":-3}]"""),
            "what is not a lap is skipped, an unknown intensity and impossible values are no value",
        )
        val many = List(WatchLaps.MAX_LAPS + 20) { hard }
        assertEquals(WatchLaps.MAX_LAPS, WatchLaps.decode(WatchLaps.encode(many)).size)
    }

    @Test
    fun `a backup keeps the laps, and an activity without laps writes none`() {
        val repo = InMemoryRepository().apply {
            upsertActivity(run)
            upsertActivity(TestData.activity())
        }
        val json = Backup.writeJson(repo, Instant.parse("2026-11-30T20:00:00Z"))
        assertEquals(1, Regex("\"laps\"").findAll(json).count(), "only the intervals have laps")
        assertTrue(json.contains("\"intensity\":\"cooldown\""), "the intensity is written by its FIT name")
        val restored = InMemoryRepository()
        Backup.restore(json.toByteArray(Charsets.UTF_8), restored)
        assertEquals(laps, restored.getActivity(run.id)!!.laps)
        assertEquals(emptyList(), restored.getActivity(TestData.activity().id)!!.laps)
    }

    @Test
    fun `merging two recordings of one run keeps the laps of the one that has them`() {
        val fromPhone = run.copy(id = "import:1", laps = emptyList())
        assertEquals(laps, ActivityMerge.fill(fromPhone, run).laps)
        assertEquals(listOf(hard, easy), ActivityMerge.fill(run.copy(laps = listOf(hard, easy)), run).laps, "the kept one's own laps win")
    }

    // ------------------------------------------------------------------------------------- a watch's lap message

    private val FIT_EPOCH = 631_065_600L

    /** One `lap` record on local message 9 after its definition: 253 timestamp, 7 elapsed, 8 timer, 9 distance, 15 hr, 19 power, 21 ascent, 23 intensity. */
    private fun lap(
        timestamp: Long, elapsedMs: Long? = null, timerMs: Long? = null, distanceCm: Long? = null, hr: Long? = null, power: Long? = null,
        ascent: Long? = null, intensity: Long? = null,
    ): ByteArray {
        val b = ByteArrayOutputStream()
        // definition: local 9, little endian, global 19, eight fields (number, size, base type)
        b.write(byteArrayOf(0x49, 0, 0, 19, 0, 8))
        b.write(
            byteArrayOf(
                253.toByte(), 4, 0x86.toByte(), 7, 4, 0x86.toByte(), 8, 4, 0x86.toByte(), 9, 4, 0x86.toByte(),
                15, 1, 0x02, 19, 2, 0x84.toByte(), 21, 2, 0x84.toByte(), 23, 1, 0,
            ),
        )
        b.write(9)
        fun le(value: Long, size: Int) = repeat(size) { i -> b.write(((value shr (8 * i)) and 0xFF).toInt()) }
        le(timestamp, 4)
        le(elapsedMs ?: 0xFFFF_FFFFL, 4)
        le(timerMs ?: 0xFFFF_FFFFL, 4)
        le(distanceCm ?: 0xFFFF_FFFFL, 4)
        le(hr ?: 0xFF, 1)
        le(power ?: 0xFFFF, 2)
        le(ascent ?: 0xFFFF, 2)
        le(intensity ?: 0xFF, 1)
        return b.toByteArray()
    }

    /** Cercis's own export of the run without laps (so with the one lap of the whole run), with [extra] records added the way a watch writes them. */
    private fun withLaps(vararg extra: ByteArray): ByteArray {
        val file = Formats.export(run.copy(laps = emptyList()), "fit").bytes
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
