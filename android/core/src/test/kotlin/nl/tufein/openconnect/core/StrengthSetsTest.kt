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
 * v1.66.0 (C8): the sets of a strength workout, as a Garmin watch writes them into the activity file (FIT `set`, message
 * 225): read, written back, kept through the backup and a merge, and added up like Garmin Connect does.
 */
class StrengthSetsTest {
    private val start = Instant.parse("2026-11-30T17:00:00Z")
    private val bench = StrengthSet(start, 45.0, reps = 10, weightKg = 62.5, exercise = ExerciseCategory.BENCH_PRESS)
    private val rest = StrengthSet(start.plusSeconds(45), 90.0, rest = true)
    private val plank = StrengthSet(start.plusSeconds(135), 60.0, exercise = ExerciseCategory.PLANK)
    private val pushUps = StrengthSet(start.plusSeconds(195), 30.0, reps = 15, exercise = ExerciseCategory.PUSH_UP)
    private val unnamed = StrengthSet(start.plusSeconds(225), 40.0, reps = 8, weightKg = 20.0)
    private val sets = listOf(bench, rest, plank, pushUps, unnamed)
    private val workout = Activity(
        id = "watch:7", source = "watch", name = "Strength", sport = Sport.STRENGTH, startTime = start, durationS = 1_800.0,
        deviceName = "fenix 8", sets = sets,
    )

    @Test
    fun `a FIT file keeps every set both ways, and a file without sets has none`() {
        val back = Formats.import(Formats.export(workout, "fit").bytes, "strength.fit")
        assertEquals(Sport.STRENGTH, back.sport)
        assertEquals(sets, back.sets)

        val run = Formats.import(Formats.export(TestData.activity(), "fit").bytes, "run.fit")
        assertEquals(emptyList(), run.sets)
    }

    @Test
    fun `a set message as the watch writes it, with its own timestamp and Garmin's numbers`() {
        // set_type active, 12 repetitions of 40 kg (640 sixteenths) of squats (28), 50 s, and only the timestamp (the end)
        val end = start.plusSeconds(50).epochSecond - FIT_EPOCH
        val file = withSets(
            set(timestamp = end, durationMs = 50_000, reps = 12, weight16 = 640, type = 1, category = 28),
            // a rest: nothing but its time
            set(timestamp = end + 60, durationMs = 60_000, type = 0),
            // Garmin's "unknown" exercise (65534) with repetitions keeps the set without a name
            set(timestamp = end + 100, durationMs = 40_000, reps = 6, type = 1, category = 65_534),
            // a set with nothing in it is no set
            set(timestamp = end + 110, type = 1),
        )
        val read = Formats.import(file, "strength.fit").sets
        assertEquals(
            listOf(
                StrengthSet(start, 50.0, reps = 12, weightKg = 40.0, exercise = ExerciseCategory.SQUAT),
                StrengthSet(start.plusSeconds(50), 60.0, rest = true),
                StrengthSet(start.plusSeconds(110), 40.0, reps = 6),
            ),
            read,
        )
    }

    @Test
    fun `values the watch cannot mean are left out, not the set`() {
        assertEquals(
            StrengthSet(reps = null, weightKg = null, exercise = ExerciseCategory.CURL, durationS = null),
            StrengthSets.fromFit(start = null, durationMs = 30L * 3_600_000, reps = 5_000, weight16 = 20_000, setType = 1, category = 7),
        )
        assertNull(StrengthSets.fromFit(null, null, null, null, 1, null), "an empty set")
        assertNull(ExerciseCategory.fromFit(48), "48 is not in Garmin's list")
        assertNull(ExerciseCategory.fromFit(-1))
        assertEquals(ExerciseCategory.BIKE_OUTDOOR, ExerciseCategory.fromFit(53))
        assertEquals(ExerciseCategory.entries.size, ExerciseCategory.entries.map { it.fit }.toSet().size, "one number per category")
    }

    @Test
    fun `the totals count the working sets, and the rests only as rest`() {
        val s = StrengthSets.summary(sets)
        assertEquals(4, s.sets)
        assertEquals(10 + 15 + 8, s.reps)
        assertEquals(10 * 62.5 + 8 * 20.0, s.volumeKg, "a set without weight adds no kilos")
        assertEquals(45.0 + 60 + 30 + 40, s.workS)
        assertEquals(90.0, s.restS)
        assertEquals(StrengthSummary(0, 0, 0.0, 0.0, 0.0), StrengthSets.summary(emptyList()))
    }

    @Test
    fun `the database text and the backup read back the same, and damage reads as no sets`() {
        assertEquals(sets, StrengthSets.decode(StrengthSets.encode(sets)))
        assertNull(StrengthSets.encode(emptyList()), "no sets, no text")
        assertEquals(emptyList(), StrengthSets.decode("not json"))
        assertEquals(emptyList(), StrengthSets.decode(null))
        assertEquals(
            listOf(StrengthSet(reps = 3), StrengthSet(rest = true, durationS = 30.0)),
            StrengthSets.decode("""[1, "x", {"reps":3,"exercise":"juggling","weightKg":-4}, {"type":"rest","durationS":30}]"""),
            "what is not a set is skipped, an unknown exercise and an impossible weight are no value",
        )
        val many = List(StrengthSets.MAX_SETS + 20) { pushUps }
        assertEquals(StrengthSets.MAX_SETS, StrengthSets.decode(StrengthSets.encode(many)).size)
    }

    @Test
    fun `a backup keeps the sets, and an activity without sets writes none`() {
        val repo = InMemoryRepository().apply {
            upsertActivity(workout)
            upsertActivity(TestData.activity())
        }
        val json = Backup.writeJson(repo, Instant.parse("2026-11-30T18:00:00Z"))
        assertEquals(1, Regex("\"sets\"").findAll(json).count(), "only the workout has sets")
        assertTrue(json.contains("\"exercise\":\"bench_press\""), "the exercise is written by its FIT name")
        val restored = InMemoryRepository()
        Backup.restore(json.toByteArray(Charsets.UTF_8), restored)
        assertEquals(sets, restored.getActivity(workout.id)!!.sets)
        assertEquals(emptyList(), restored.getActivity(TestData.activity().id)!!.sets)
    }

    @Test
    fun `merging two recordings of one workout keeps the sets of the one that has them`() {
        val fromPhone = workout.copy(id = "import:1", sets = emptyList())
        assertEquals(sets, ActivityMerge.fill(fromPhone, workout).sets)
        assertEquals(listOf(pushUps), ActivityMerge.fill(workout.copy(sets = listOf(pushUps)), workout).sets, "the kept one's own sets win")
    }

    // ------------------------------------------------------------------------------------- a watch's set message

    private val fitEpochOffset = 631_065_600L
    private val FIT_EPOCH get() = fitEpochOffset

    /** One `set` record on local message 9 after its definition: 254 timestamp, 0 duration, 3 reps, 4 weight, 5 type, 7 category. */
    private fun set(timestamp: Long, durationMs: Long? = null, reps: Long? = null, weight16: Long? = null, type: Long, category: Long? = null): ByteArray {
        val b = ByteArrayOutputStream()
        // definition: local 9, little endian, global 225, six fields (number, size, base type)
        b.write(byteArrayOf(0x49, 0, 0, (225 and 0xFF).toByte(), 0, 6))
        b.write(byteArrayOf(254.toByte(), 4, 0x86.toByte(), 0, 4, 0x86.toByte(), 3, 2, 0x84.toByte(), 4, 2, 0x84.toByte(), 5, 1, 0x02, 7, 2, 0x84.toByte()))
        b.write(9)
        fun le(value: Long, size: Int) = repeat(size) { i -> b.write(((value shr (8 * i)) and 0xFF).toInt()) }
        le(timestamp, 4)
        le(durationMs ?: 0xFFFF_FFFFL, 4)
        le(reps ?: 0xFFFF, 2)
        le(weight16 ?: 0xFFFF, 2)
        le(type, 1)
        le(category ?: 0xFFFF, 2)
        return b.toByteArray()
    }

    /** Cercis's own export of the workout without sets, with [extra] records added the way a watch writes them. */
    private fun withSets(vararg extra: ByteArray): ByteArray {
        val file = Formats.export(workout.copy(sets = emptyList()), "fit").bytes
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
