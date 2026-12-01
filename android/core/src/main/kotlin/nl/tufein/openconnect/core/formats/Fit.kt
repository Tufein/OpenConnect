package nl.tufein.openconnect.core.formats

import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.ActivityStats
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.core.StrengthSet
import nl.tufein.openconnect.core.StrengthSets
import nl.tufein.openconnect.core.SwimLength
import nl.tufein.openconnect.core.Swimming
import nl.tufein.openconnect.core.WatchLap
import nl.tufein.openconnect.core.WatchLaps
import nl.tufein.openconnect.core.TrainingEffects
import nl.tufein.openconnect.core.FitStep
import nl.tufein.openconnect.core.clampInt
import nl.tufein.openconnect.core.finalizeActivity
import nl.tufein.openconnect.core.watch.GarminDevices
import java.io.ByteArrayOutputStream
import java.time.Instant

/**
 * Minimal FIT activity encoder and decoder, no dependencies.
 *
 * Encoding writes the messages Garmin Connect and most platforms need for an activity upload:
 * file_id, record*, lap, session, activity. Decoding reads the same plus real-world device files
 * (big or little endian, compressed timestamps, developer fields, which it skips).
 */
internal object Fit {
    /** Seconds between the Unix epoch and the FIT epoch (1989-12-31T00:00:00Z). */
    private const val FIT_EPOCH_OFFSET = 631_065_600L
    private const val PROTOCOL_VERSION = 0x20
    private const val PROFILE_VERSION = 2132

    private val CRC_TABLE = intArrayOf(
        0x0000, 0xCC01, 0xD801, 0x1400, 0xF001, 0x3C00, 0x2800, 0xE401,
        0xA001, 0x6C00, 0x7800, 0xB401, 0x5000, 0x9C01, 0x8801, 0x4400,
    )

    fun crc16(data: ByteArray, from: Int = 0, to: Int = data.size, start: Int = 0): Int {
        var crc = start
        for (i in from until to) {
            val byte = data[i].toInt() and 0xFF
            var tmp = CRC_TABLE[crc and 0xF]
            crc = (crc shr 4) and 0x0FFF
            crc = crc xor tmp xor CRC_TABLE[byte and 0xF]
            tmp = CRC_TABLE[crc and 0xF]
            crc = (crc shr 4) and 0x0FFF
            crc = crc xor tmp xor CRC_TABLE[(byte shr 4) and 0xF]
        }
        return crc
    }

    // ----------------------------------------------------------------------------- encoding

    private class BaseType(val code: Int, val size: Int, val invalid: Long)

    private val ENUM = BaseType(0x00, 1, 0xFF)
    private val UINT8 = BaseType(0x02, 1, 0xFF)
    private val SINT8 = BaseType(0x01, 1, 0x7F)
    private val UINT16 = BaseType(0x84, 2, 0xFFFF)
    private val SINT32 = BaseType(0x85, 4, 0x7FFFFFFF)
    private val UINT32 = BaseType(0x86, 4, 0xFFFFFFFFL)
    private val UINT32Z = BaseType(0x8C, 4, 0)
    private val STRING = BaseType(0x07, 1, 0)

    /** [size] is the type's own size, except for a string, whose length is fixed per field. */
    private class FieldDef(val num: Int, val type: BaseType, val size: Int = type.size)

    private val FILE_ID = listOf(
        FieldDef(0, ENUM), FieldDef(1, UINT16), FieldDef(2, UINT16), FieldDef(3, UINT32Z), FieldDef(4, UINT32),
    )
    private val RECORD = listOf(
        FieldDef(253, UINT32), FieldDef(0, SINT32), FieldDef(1, SINT32), FieldDef(2, UINT16),
        FieldDef(3, UINT8), FieldDef(4, UINT8), FieldDef(5, UINT32), FieldDef(7, UINT16),
    )
    private val LAP = listOf(
        FieldDef(254, UINT16), FieldDef(253, UINT32), FieldDef(2, UINT32), FieldDef(7, UINT32),
        FieldDef(8, UINT32), FieldDef(9, UINT32), FieldDef(0, ENUM), FieldDef(1, ENUM),
        // v1.68.0: average heart rate, average power, ascent and intensity of a lap the watch recorded
        FieldDef(15, UINT8), FieldDef(19, UINT16), FieldDef(21, UINT16), FieldDef(23, ENUM),
    )
    private val SESSION = listOf(
        FieldDef(254, UINT16), FieldDef(253, UINT32), FieldDef(2, UINT32), FieldDef(7, UINT32),
        FieldDef(8, UINT32), FieldDef(9, UINT32), FieldDef(5, ENUM), FieldDef(6, ENUM),
        FieldDef(11, UINT16), FieldDef(16, UINT8), FieldDef(17, UINT8), FieldDef(22, UINT16),
        FieldDef(25, UINT16), FieldDef(26, UINT16), FieldDef(0, ENUM), FieldDef(1, ENUM),
        // v1.65.0 (B2): Training Effect (tenths), feel (0 to 100) and effort (times ten); "invalid" when there is none
        FieldDef(24, UINT8), FieldDef(137, UINT8), FieldDef(192, UINT8), FieldDef(193, UINT8), FieldDef(168, SINT32),
        // v1.67.0 (C7): the pool's length (metres times 100) and its unit (0 metric), for a pool swim
        FieldDef(44, UINT16), FieldDef(46, ENUM),
        // v1.69.0: moving time, top speed (mm/s), descent and the temperature (average, highest, lowest)
        FieldDef(59, UINT32), FieldDef(15, UINT16), FieldDef(23, UINT16), FieldDef(57, SINT8), FieldDef(58, SINT8), FieldDef(150, SINT8),
    )
    /** v1.66.0 (C8): a strength set; 254 is this message's timestamp (the end of the set), 10 its index. */
    private val SET = listOf(
        FieldDef(254, UINT32), FieldDef(0, UINT32), FieldDef(3, UINT16), FieldDef(4, UINT16), FieldDef(5, UINT8),
        FieldDef(6, UINT32), FieldDef(7, UINT16), FieldDef(10, UINT16),
    )
    /** v1.67.0 (C7): one length of a pool swim; 253 is its timestamp (the end of the length), 254 its index. */
    private val LENGTH = listOf(
        FieldDef(254, UINT16), FieldDef(253, UINT32), FieldDef(2, UINT32), FieldDef(3, UINT32), FieldDef(4, UINT32),
        FieldDef(5, UINT16), FieldDef(7, ENUM), FieldDef(12, ENUM),
    )
    private val ACTIVITY = listOf(
        FieldDef(253, UINT32), FieldDef(0, UINT32), FieldDef(1, UINT16), FieldDef(2, ENUM),
        FieldDef(3, ENUM), FieldDef(4, ENUM),
    )

    private val SPORT_TO_FIT = mapOf(
        Sport.RUNNING to (1 to 0),
        Sport.CYCLING to (2 to 0),
        Sport.SWIMMING to (5 to 0),
        Sport.WALKING to (11 to 0),
        Sport.HIKING to (17 to 0),
        Sport.STRENGTH to (10 to 20),
        Sport.YOGA to (10 to 43),
        Sport.OTHER to (0 to 0),
    )

    private class Writer {
        val buf = ByteArrayOutputStream()

        private fun le(value: Long, size: Int) {
            for (i in 0 until size) buf.write(((value shr (8 * i)) and 0xFF).toInt())
        }

        fun define(local: Int, global: Int, fields: List<FieldDef>) {
            buf.write(0x40 or local)
            buf.write(0) // reserved
            buf.write(0) // little endian
            le(global.toLong(), 2)
            buf.write(fields.size)
            for (f in fields) {
                buf.write(f.num)
                buf.write(f.size)
                buf.write(f.type.code)
            }
        }

        /** A value is a number (null is the type's "invalid") or, for a string field, its bytes, cut to fit and padded with zeros. */
        fun data(local: Int, fields: List<FieldDef>, values: List<Any?>) {
            check(fields.size == values.size)
            buf.write(local)
            for ((f, v) in fields.zip(values)) {
                if (v is ByteArray) {
                    val n = minOf(v.size, f.size - 1)
                    buf.write(v, 0, n)
                    repeat(f.size - n) { buf.write(0) }
                } else {
                    le((v as Number?)?.toLong() ?: f.type.invalid, f.type.size)
                }
            }
        }
    }

    private fun fitTs(instant: Instant): Long = instant.epochSecond - FIT_EPOCH_OFFSET

    private fun semicircles(degrees: Double): Long = Math.rint(degrees * (1L shl 31).toDouble() / 180.0).toLong()

    private fun clamp(value: Number?, lo: Int, hi: Int): Long? = value?.let { clampInt(it.toDouble(), lo, hi).toLong() }

    fun export(activity: Activity): ByteArray {
        val w = Writer()
        val startTs = fitTs(activity.startTime)
        val endTs = if (activity.track.isNotEmpty()) fitTs(activity.track.last().time) else startTs + Math.rint(activity.durationS).toLong()
        val elapsedMs = Math.rint(activity.durationS * 1000).toLong()
        val distanceCm = Math.rint(activity.distanceM * 100).toLong()
        val (sport, genericSub) = SPORT_TO_FIT.getValue(activity.sport)
        // v1.67.0 (C7): a swim with a pool is lap swimming (sub_sport 17), like a watch writes it
        val subSport = if (activity.sport == Sport.SWIMMING && Swimming.pool(activity.poolLengthM) != null) 17 else genericSub

        w.define(0, 0, FILE_ID)
        w.data(0, FILE_ID, listOf(4, 255, 0, 1, startTs)) // type=activity, manufacturer=development

        w.define(1, 20, RECORD)
        for (p in activity.track) {
            w.data(
                1,
                RECORD,
                listOf(
                    fitTs(p.time),
                    p.lat?.let { semicircles(it) },
                    p.lon?.let { semicircles(it) },
                    p.ele?.let { clamp((it + 500) * 5, 0, 0xFFFE) },
                    clamp(p.hr, 0, 254),
                    clamp(p.cadence, 0, 254),
                    p.distanceM?.let { Math.rint(it * 100).toLong() },
                    clamp(p.power, 0, 0xFFFE),
                ),
            )
        }

        val sets = activity.sets.take(StrengthSets.MAX_SETS)
        if (sets.isNotEmpty()) {
            w.define(5, 225, SET)
            sets.forEachIndexed { i, s ->
                val setStart = s.start?.let { fitTs(it) }
                val seconds = StrengthSets.duration(s.durationS)
                w.data(
                    5,
                    SET,
                    listOf(
                        setStart?.let { it + Math.rint(seconds ?: 0.0).toLong() },
                        seconds?.let { Math.rint(it * 1000).toLong() },
                        StrengthSets.reps(s.reps)?.toLong(),
                        StrengthSets.weight(s.weightKg)?.let { Math.rint(it * 16).toLong() },
                        if (s.rest) 0L else 1L,
                        setStart,
                        s.exercise?.fit?.toLong(),
                        i.toLong(),
                    ),
                )
            }
        }

        val lengths = activity.lengths.take(Swimming.MAX_LENGTHS)
        if (lengths.isNotEmpty()) {
            w.define(6, 101, LENGTH)
            lengths.forEachIndexed { i, l ->
                val lengthStart = l.start?.let { fitTs(it) }
                val ms = Swimming.duration(l.durationS)?.let { Math.rint(it * 1000).toLong() }
                w.data(
                    6,
                    LENGTH,
                    listOf(
                        i.toLong(),
                        lengthStart?.let { it + (ms ?: 0L) / 1000 },
                        lengthStart,
                        ms,
                        ms,
                        Swimming.strokes(l.strokes)?.toLong(),
                        l.stroke?.fit?.toLong(),
                        if (l.rest) 0L else 1L,
                    ),
                )
            }
        }

        w.define(2, 19, LAP)
        val laps = activity.laps.take(WatchLaps.MAX_LAPS)
        if (laps.isEmpty()) {
            // one lap for the whole activity, as before
            w.data(2, LAP, listOf(0, endTs, startTs, elapsedMs, elapsedMs, distanceCm, 9, 1, null, null, null, null))
        } else {
            // v1.68.0: the watch's own laps, each with its own time and values
            laps.forEachIndexed { i, l ->
                val lapStart = l.start?.let { fitTs(it) }
                val ms = WatchLaps.duration(l.durationS)?.let { Math.rint(it * 1000).toLong() }
                w.data(
                    2,
                    LAP,
                    listOf(
                        i.toLong(),
                        lapStart?.let { it + (ms ?: 0L) / 1000 },
                        lapStart,
                        ms,
                        ms,
                        WatchLaps.distance(l.distanceM)?.let { Math.rint(it * 100).toLong() },
                        9,
                        1,
                        WatchLaps.heartRate(l.avgHr)?.toLong(),
                        WatchLaps.power(l.avgPower)?.toLong(),
                        WatchLaps.ascent(l.ascentM)?.toLong(),
                        l.intensity?.fit?.toLong(),
                    ),
                )
            }
        }

        w.define(3, 18, SESSION)
        val stats = activity.stats
        w.data(
            3,
            SESSION,
            listOf(
                // v1.69.0: the elapsed time with the pauses when the watch gave one, else the timer time as before
                0, endTs, startTs, ActivityStats.time(stats?.elapsedS)?.let { Math.rint(it * 1000).toLong() } ?: elapsedMs, elapsedMs, distanceCm,
                sport.toLong(), subSport.toLong(),
                clamp(activity.calories, 0, 0xFFFE),
                clamp(activity.avgHr, 0, 254),
                clamp(activity.maxHr, 0, 254),
                clamp(activity.elevationGainM, 0, 0xFFFE),
                0, 1, 8, 1,
                TrainingEffects.effect(activity.aerobicEffect)?.let { Math.rint(it * 10).toLong() },
                TrainingEffects.effect(activity.anaerobicEffect)?.let { Math.rint(it * 10).toLong() },
                TrainingEffects.feel(activity.feel)?.toLong(),
                TrainingEffects.effort(activity.perceivedEffort)?.let { it * 10L },
                TrainingEffects.loadToFit(activity.trainingLoad),
                Swimming.pool(activity.poolLengthM)?.let { Math.rint(it * 100).toLong() },
                Swimming.pool(activity.poolLengthM)?.let { 0L },
                ActivityStats.time(stats?.movingS)?.let { Math.rint(it * 1000).toLong() },
                ActivityStats.speed(stats?.maxSpeedMps)?.let { Math.rint(it * 1000).toLong() },
                ActivityStats.descent(stats?.descentM)?.toLong(),
                ActivityStats.temperature(stats?.avgTempC)?.toLong(),
                ActivityStats.temperature(stats?.maxTempC)?.toLong(),
                ActivityStats.temperature(stats?.minTempC)?.toLong(),
            ),
        )

        w.define(4, 34, ACTIVITY)
        w.data(4, ACTIVITY, listOf(endTs, elapsedMs, 1, 0, 26, 1))

        return finish(w)
    }

    private val WORKOUT = listOf(FieldDef(4, ENUM), FieldDef(6, UINT16), FieldDef(8, STRING, 32))
    private val WORKOUT_STEP = listOf(
        FieldDef(254, UINT16), FieldDef(0, STRING, 16), FieldDef(1, ENUM), FieldDef(2, UINT32),
        FieldDef(3, ENUM), FieldDef(4, UINT32), FieldDef(5, UINT32), FieldDef(6, UINT32), FieldDef(7, ENUM),
    )

    private fun text(s: String): ByteArray = s.toByteArray(Charsets.UTF_8)

    /** A structured running workout: file_id (type workout), one workout message and one workout_step per step. */
    fun exportWorkout(name: String, steps: List<FitStep>, created: Instant): ByteArray {
        val w = Writer()
        w.define(0, 0, FILE_ID)
        w.data(0, FILE_ID, listOf(5, 255, 0, 1, fitTs(created))) // type=workout, manufacturer=development
        w.define(1, 26, WORKOUT)
        w.data(1, WORKOUT, listOf(1, steps.size, text(name))) // sport=running
        w.define(2, 27, WORKOUT_STEP)
        steps.forEachIndexed { i, s ->
            w.data(
                2,
                WORKOUT_STEP,
                listOf(i, text(s.name), s.durationType, s.durationValue, s.targetType, s.targetValue, s.low, s.high, s.intensity),
            )
        }
        return finish(w)
    }

    // v1.39.0 (B8): a course, the file a Garmin watch follows as a route.
    private val COURSE = listOf(FieldDef(4, ENUM), FieldDef(5, STRING, 16))
    private val COURSE_LAP = listOf(
        FieldDef(253, UINT32), FieldDef(2, UINT32), FieldDef(3, SINT32), FieldDef(4, SINT32), FieldDef(5, SINT32),
        FieldDef(6, SINT32), FieldDef(7, UINT32), FieldDef(8, UINT32), FieldDef(9, UINT32),
    )
    private val EVENT = listOf(FieldDef(253, UINT32), FieldDef(0, ENUM), FieldDef(1, ENUM), FieldDef(4, UINT8))
    private val COURSE_RECORD = listOf(FieldDef(253, UINT32), FieldDef(0, SINT32), FieldDef(1, SINT32), FieldDef(2, UINT16), FieldDef(5, UINT32))

    /** One point of a course: where, how high, how far from the start, and when at the course's own pace. */
    class CourseRecord(val time: Instant, val lat: Double, val lon: Double, val ele: Double?, val distanceM: Double)

    /**
     * A course as Garmin's own course files are laid out: file_id (type course), course (sport and a name of at most 15
     * bytes), one lap with start, end and totals, a timer start event, the records and a stop event.
     */
    fun exportCourse(name: String, sport: Sport, records: List<CourseRecord>, created: Instant): ByteArray {
        require(records.size >= 2) { "a course needs at least two points" }
        val w = Writer()
        val first = records.first()
        val last = records.last()
        val startTs = fitTs(first.time)
        val endTs = fitTs(last.time)
        val elapsedMs = (last.time.toEpochMilli() - first.time.toEpochMilli()).coerceAtLeast(0)
        val distanceCm = Math.rint(last.distanceM * 100).toLong()
        w.define(0, 0, FILE_ID)
        w.data(0, FILE_ID, listOf(6, 255, 0, 1, fitTs(created))) // type=course, manufacturer=development
        w.define(1, 31, COURSE)
        w.data(1, COURSE, listOf(SPORT_TO_FIT.getValue(sport).first, text(name)))
        w.define(2, 19, COURSE_LAP)
        w.data(
            2,
            COURSE_LAP,
            listOf(
                endTs, startTs, semicircles(first.lat), semicircles(first.lon), semicircles(last.lat), semicircles(last.lon),
                elapsedMs, elapsedMs, distanceCm,
            ),
        )
        w.define(3, 21, EVENT)
        w.data(3, EVENT, listOf(startTs, 0, 0, 0)) // timer, start
        w.define(4, 20, COURSE_RECORD)
        for (r in records) {
            w.data(
                4,
                COURSE_RECORD,
                listOf(fitTs(r.time), semicircles(r.lat), semicircles(r.lon), r.ele?.let { clamp((it + 500) * 5, 0, 0xFFFE) }, Math.rint(r.distanceM * 100).toLong()),
            )
        }
        w.data(3, EVENT, listOf(endTs, 0, 9, 0)) // timer, stop_disable_all
        return finish(w)
    }

    private fun finish(w: Writer): ByteArray {
        val body = w.buf.toByteArray()
        val header = ByteArray(14)
        header[0] = 14
        header[1] = PROTOCOL_VERSION.toByte()
        putLe(header, 2, PROFILE_VERSION.toLong(), 2)
        putLe(header, 4, body.size.toLong(), 4)
        ".FIT".toByteArray(Charsets.US_ASCII).copyInto(header, 8)
        putLe(header, 12, crc16(header, 0, 12).toLong(), 2)
        val all = header + body
        val out = ByteArray(all.size + 2)
        all.copyInto(out)
        putLe(out, all.size, crc16(all).toLong(), 2)
        return out
    }

    private fun putLe(target: ByteArray, at: Int, value: Long, size: Int) {
        for (i in 0 until size) target[at + i] = ((value shr (8 * i)) and 0xFF).toByte()
    }

    // ----------------------------------------------------------------------------- decoding

    private const val FILE_ID_MSG = 0
    private const val RECORD_MSG = 20
    private const val SESSION_MSG = 18
    private const val SET_MSG = 225
    private const val LENGTH_MSG = 101
    private const val LAP_MSG = 19
    /** file_id: manufacturer and product, which name the device that wrote the file. */
    private val FILE_ID_FIELDS = setOf(1, 2)
    private val RECORD_FIELDS = setOf(253, 0, 1, 2, 78, 3, 4, 5, 7)
    private val SESSION_FIELDS = setOf(2, 7, 8, 9, 5, 6, 11, 16, 17, 22, 24, 137, 168, 192, 193, 44, 59, 125, 15, 23, 57, 58, 150)

    /** v1.66.0 (C8): `set` 254 timestamp, 0 duration, 3 repetitions, 4 weight, 5 set_type, 6 start_time, 7 category. */
    private val SET_FIELDS = setOf(254, 0, 3, 4, 5, 6, 7)

    /** v1.67.0 (C7): `length` 253 timestamp, 2 start_time, 3 elapsed and 4 timer time, 5 strokes, 7 stroke, 12 length_type. */
    private val LENGTH_FIELDS = setOf(253, 2, 3, 4, 5, 7, 12)

    /** v1.68.0: `lap` 253 timestamp, 2 start, 7 elapsed and 8 timer time, 9 distance, 15 heart rate, 19 power, 21 ascent, 23 intensity. */
    private val LAP_FIELDS = setOf(253, 2, 7, 8, 9, 15, 19, 21, 23)

    fun parse(data: ByteArray): Activity {
        val track = ArrayList<TrackPoint>()
        var session: Map<Int, Long>? = null
        var device: String? = null
        val sets = ArrayList<StrengthSet>()
        val lengths = ArrayList<SwimLength>()
        val laps = ArrayList<WatchLap>()

        FitReader.read(
            data,
            wanted = {
                when (it) {
                    FILE_ID_MSG -> FILE_ID_FIELDS
                    RECORD_MSG -> RECORD_FIELDS
                    SESSION_MSG -> SESSION_FIELDS
                    SET_MSG -> SET_FIELDS
                    LENGTH_MSG -> LENGTH_FIELDS
                    LAP_MSG -> LAP_FIELDS
                    else -> null
                }
            },
        ) { global, v ->
            when (global) {
                FILE_ID_MSG -> if (device == null) {
                    device = GarminDevices.fromFit(v[1]?.toInt(), v[2]?.toInt())?.displayName
                }
                RECORD_MSG -> {
                    val ts = v[253]
                    if (ts != null) {
                        val altRaw = v[78] ?: v[2]
                        var lat = v[0]?.let { it * 180.0 / (1L shl 31) }
                        var lon = v[1]?.let { it * 180.0 / (1L shl 31) }
                        // A latitude past the pole (a damaged record) would draw a line across the map: no position then.
                        if (lat == null || lon == null || !validLatLon(lat, lon)) {
                            lat = null
                            lon = null
                        }
                        track.add(
                            TrackPoint(
                                time = Instant.ofEpochSecond(ts + FIT_EPOCH_OFFSET),
                                lat = lat,
                                lon = lon,
                                ele = altRaw?.let { it / 5.0 - 500.0 },
                                hr = v[3]?.toInt(),
                                cadence = v[4]?.toInt(),
                                power = v[7]?.toInt(),
                                distanceM = v[5]?.let { it / 100.0 },
                            ),
                        )
                    }
                }
                SET_MSG -> if (sets.size < StrengthSets.MAX_SETS) {
                    // the start, else the set's own timestamp (its end) less its duration
                    val start = v[6] ?: v[254]?.let { end -> end - (v[0] ?: 0L) / 1000 }
                    StrengthSets.fromFit(
                        start = start?.let { Instant.ofEpochSecond(it + FIT_EPOCH_OFFSET) },
                        durationMs = v[0], reps = v[3], weight16 = v[4], setType = v[5], category = v[7],
                    )?.let { sets += it }
                }
                LENGTH_MSG -> if (lengths.size < Swimming.MAX_LENGTHS) {
                    // the timer time, else the elapsed time; the start, else the length's own timestamp (its end) less that
                    val ms = v[4] ?: v[3]
                    val start = v[2] ?: v[253]?.let { end -> end - (ms ?: 0L) / 1000 }
                    Swimming.fromFit(
                        start = start?.let { Instant.ofEpochSecond(it + FIT_EPOCH_OFFSET) },
                        timerMs = ms, strokes = v[5], stroke = v[7], lengthType = v[12],
                    )?.let { lengths += it }
                }
                LAP_MSG -> if (laps.size < WatchLaps.MAX_LAPS) {
                    val ms = v[8] ?: v[7]
                    val start = v[2] ?: v[253]?.let { end -> end - (ms ?: 0L) / 1000 }
                    WatchLaps.fromFit(
                        start = start?.let { Instant.ofEpochSecond(it + FIT_EPOCH_OFFSET) },
                        timerMs = ms, distanceCm = v[9], avgHr = v[15], avgPower = v[19], ascent = v[21], intensity = v[23],
                    )?.let { laps += it }
                }
                SESSION_MSG -> if (session == null) {
                    // the session's own timestamp (when it ended) comes along, for a session that lacks its start time
                    session = (SESSION_FIELDS + FitReader.FIELD_TIMESTAMP).mapNotNull { num -> v[num]?.let { num to it } }.toMap()
                }
            }
        }

        val s = session
        if (s == null && track.isEmpty()) throw NoActivityData("FIT file contains no activity data")

        // The start: the session's start time, else the first track point, else the session's end minus its elapsed time.
        // A session without a start time and without records (a damaged or hand-made file) used to end in an
        // unexplained NoSuchElementException instead of a readable refusal.
        val start = s?.get(2)?.let { Instant.ofEpochSecond(it + FIT_EPOCH_OFFSET) }
            ?: track.firstOrNull()?.time
            ?: s?.get(FitReader.FIELD_TIMESTAMP)?.let { end -> Instant.ofEpochSecond(end + FIT_EPOCH_OFFSET - (s[7] ?: 0L) / 1000) }
            ?: throw NoActivityData("FIT session has no start time and no track points")
        var activity = Activity(
            id = "pending", source = "import", startTime = start, track = track, deviceName = device, sets = sets, lengths = lengths,
            laps = WatchLaps.kept(laps),
        )
        if (s != null) {
            val timer = s[8]?.takeIf { it != 0L } ?: s[7] ?: 0L
            activity = activity.copy(
                sport = sportFromFit(s[5]?.toInt(), s[6]?.toInt()),
                durationS = timer / 1000.0,
                distanceM = (s[9] ?: 0L) / 100.0,
                elevationGainM = (s[22] ?: 0L).toDouble(),
                avgHr = s[16]?.toInt(),
                maxHr = s[17]?.toInt(),
                calories = s[11]?.toInt(),
                // v1.65.0 (B2): what the watch worked out and what the person answered on it afterwards
                aerobicEffect = TrainingEffects.fromFit(s[24]),
                anaerobicEffect = TrainingEffects.fromFit(s[137]),
                perceivedEffort = TrainingEffects.effortFromFit(s[193]),
                feel = TrainingEffects.feelFromFit(s[192]),
                trainingLoad = TrainingEffects.loadFromFit(s[168]),
                // v1.67.0 (C7): set on the watch before a pool swim
                poolLengthM = Swimming.poolFromFit(s[44]),
                // v1.69.0: the enhanced top speed when there is one, else the 16-bit one
                stats = ActivityStats.fromFit(
                    elapsedMs = s[7], timerMs = s[8], movingMs = s[59], maxSpeed = s[125] ?: s[15], descent = s[23],
                    avgTemp = s[57], minTemp = s[150], maxTemp = s[58],
                ),
            )
        }
        activity = finalizeActivity(activity)
        activity = activity.copy(name = defaultName(activity))
        return activity.copy(id = importId(activity))
    }

    private fun sportFromFit(sport: Int?, subSport: Int?): Sport = when (sport) {
        1 -> Sport.RUNNING
        2 -> Sport.CYCLING
        5 -> Sport.SWIMMING
        11 -> Sport.WALKING
        17 -> Sport.HIKING
        10 -> when (subSport) {
            20 -> Sport.STRENGTH
            43 -> Sport.YOGA
            else -> Sport.OTHER
        }
        else -> Sport.OTHER
    }
}
