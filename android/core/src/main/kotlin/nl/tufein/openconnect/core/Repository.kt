package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.watch.Metric
import nl.tufein.openconnect.core.watch.MetricSample
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Storage seam. The app implements it on SQLite; tests use [InMemoryRepository].
 *
 * Listing returns activity summaries with an empty track (tracks are large); [getActivity] returns
 * the full activity.
 */
interface Repository {
    fun upsertActivity(activity: Activity)

    fun getActivity(id: String): Activity?

    /** Newest first. [start] is inclusive and [end] exclusive. */
    fun listActivities(
        sport: Sport? = null,
        start: Instant? = null,
        end: Instant? = null,
        limit: Int = 100,
        offset: Int = 0,
    ): List<Activity>

    /** Removes the activity for good. The person's delete goes to the trash instead ([trashActivity]). */
    fun deleteActivity(id: String)

    /**
     * v1.35.0 (E4): moves the activity, track and all, to the trash at [now]. False when there is no such activity.
     * Storing an activity with the same id again ([upsertActivity]) takes it out of the trash.
     */
    fun trashActivity(id: String, now: Instant): Boolean

    /** What is in the trash, most recently deleted first, with empty tracks. */
    fun listTrash(): List<TrashedActivity>

    /** Puts a trashed activity back as it was. False when it is not in the trash. */
    fun restoreActivity(id: String): Boolean

    /** Removes for good what went into the trash before [before], or everything when it is null. Returns their ids. */
    fun purgeTrash(before: Instant?): List<String>

    /** True when the trash holds an activity that starts at or after [start] and before [end]. */
    fun trashHolds(start: Instant, end: Instant): Boolean

    fun upsertDaily(daily: DailySummary)

    /** Oldest first, both ends inclusive. */
    fun listDaily(start: LocalDate, end: LocalDate): List<DailySummary>

    fun upsertSleep(sleep: SleepSummary)

    fun listSleep(start: LocalDate, end: LocalDate): List<SleepSummary>

    /** One row per day: storing the same day again replaces it. */
    fun upsertBody(entry: BodyEntry)

    /** Oldest first, both ends inclusive. */
    fun listBody(start: LocalDate, end: LocalDate): List<BodyEntry>

    /** v1.41.0: one row per moment; storing a reading with the same time again replaces it. */
    fun upsertBloodPressure(reading: BloodPressureReading)

    /** Oldest first, both ends inclusive. */
    fun listBloodPressure(from: Instant, to: Instant): List<BloodPressureReading>

    fun deleteBloodPressure(time: Instant)

    /** One row per day: storing the same day again replaces the total. */
    fun upsertWater(entry: WaterEntry)

    /** Oldest first, both ends inclusive. */
    fun listWater(start: LocalDate, end: LocalDate): List<WaterEntry>

    /** Readings from a watch, identified by metric and time: storing the same reading again changes nothing. */
    fun upsertSamples(samples: List<MetricSample>)

    /** Oldest first; [start] and [end] are calendar days on the watch's clock, both inclusive. */
    fun listSamples(start: LocalDate, end: LocalDate, metric: Metric? = null): List<MetricSample>

    /** The size a watch file had when it was last read completely, or null if it never was. */
    fun watchFileSize(path: String): Long?

    fun markWatchFile(path: String, size: Long)

    fun getReport(kind: String, subject: String): StoredReport?

    fun saveReport(report: StoredReport)

    /** A day as the Oura Ring saw it, kept apart from the watch's data (v0.17.0). */
    fun upsertOuraDay(day: nl.tufein.openconnect.core.oura.OuraDay)

    fun listOuraDays(start: LocalDate, end: LocalDate): List<nl.tufein.openconnect.core.oura.OuraDay>

    /** A day as the WHOOP band saw it, kept apart from the watch's and the ring's data (v0.49.0). */
    fun upsertWhoopDay(day: nl.tufein.openconnect.core.whoop.WhoopDay)

    fun listWhoopDays(start: LocalDate, end: LocalDate): List<nl.tufein.openconnect.core.whoop.WhoopDay>

    /** A day as the Hume Band reported it through Health Connect, kept apart from the other devices' data (v0.50.0). */
    fun upsertHumeDay(day: nl.tufein.openconnect.core.hume.HumeDay)

    fun listHumeDays(start: LocalDate, end: LocalDate): List<nl.tufein.openconnect.core.hume.HumeDay>

    fun clearAll()
}

class InMemoryRepository : Repository {
    private val activities = LinkedHashMap<String, Activity>()
    private val trash = LinkedHashMap<String, TrashedActivity>()
    private val dailies = HashMap<LocalDate, DailySummary>()
    private val sleeps = HashMap<LocalDate, SleepSummary>()
    private val body = HashMap<LocalDate, BodyEntry>()
    private val water = HashMap<LocalDate, WaterEntry>()
    private val bloodPressure = java.util.TreeMap<Instant, BloodPressureReading>()
    private val reports = HashMap<Pair<String, String>, StoredReport>()
    private val samples = HashMap<Pair<Metric, Instant>, MetricSample>()
    private val watchFiles = HashMap<String, Long>()
    private val ouraDays = HashMap<LocalDate, nl.tufein.openconnect.core.oura.OuraDay>()
    private val whoopDays = HashMap<LocalDate, nl.tufein.openconnect.core.whoop.WhoopDay>()
    private val humeDays = HashMap<LocalDate, nl.tufein.openconnect.core.hume.HumeDay>()

    override fun upsertActivity(activity: Activity) {
        activities[activity.id] = activity
        trash.remove(activity.id)
    }

    override fun getActivity(id: String): Activity? = activities[id]

    override fun listActivities(sport: Sport?, start: Instant?, end: Instant?, limit: Int, offset: Int): List<Activity> =
        activities.values
            .filter { sport == null || it.sport == sport }
            .filter { start == null || it.startTime >= start }
            .filter { end == null || it.startTime < end }
            .sortedByDescending { it.startTime }
            .drop(offset)
            .take(limit)
            .map { it.copy(track = emptyList()) }

    override fun deleteActivity(id: String) {
        activities.remove(id)
    }

    override fun trashActivity(id: String, now: Instant): Boolean {
        val activity = activities.remove(id) ?: return false
        trash[id] = TrashedActivity(activity, now)
        return true
    }

    override fun listTrash(): List<TrashedActivity> =
        trash.values.sortedByDescending { it.trashedAt }.map { it.copy(activity = it.activity.copy(track = emptyList())) }

    override fun restoreActivity(id: String): Boolean {
        val item = trash.remove(id) ?: return false
        activities[id] = item.activity
        return true
    }

    override fun purgeTrash(before: Instant?): List<String> {
        val due = trash.values.filter { before == null || it.trashedAt < before }.map { it.activity.id }
        due.forEach(trash::remove)
        return due
    }

    override fun trashHolds(start: Instant, end: Instant): Boolean =
        trash.values.any { it.activity.startTime >= start && it.activity.startTime < end }

    override fun upsertDaily(daily: DailySummary) {
        dailies[daily.date] = daily
    }

    override fun listDaily(start: LocalDate, end: LocalDate): List<DailySummary> =
        dailies.values.filter { it.date in start..end }.sortedBy { it.date }

    override fun upsertSleep(sleep: SleepSummary) {
        sleeps[sleep.date] = sleep
    }

    override fun listSleep(start: LocalDate, end: LocalDate): List<SleepSummary> =
        sleeps.values.filter { it.date in start..end }.sortedBy { it.date }

    override fun upsertBody(entry: BodyEntry) {
        body[entry.date] = entry
    }

    override fun listBody(start: LocalDate, end: LocalDate): List<BodyEntry> =
        body.values.filter { it.date in start..end }.sortedBy { it.date }

    override fun upsertWater(entry: WaterEntry) {
        water[entry.date] = entry
    }

    override fun upsertBloodPressure(reading: BloodPressureReading) {
        bloodPressure[reading.time] = reading
    }

    override fun listBloodPressure(from: Instant, to: Instant): List<BloodPressureReading> =
        if (from > to) emptyList() else bloodPressure.subMap(from, true, to, true).values.toList()

    override fun deleteBloodPressure(time: Instant) {
        bloodPressure.remove(time)
    }

    override fun listWater(start: LocalDate, end: LocalDate): List<WaterEntry> =
        water.values.filter { it.date in start..end }.sortedBy { it.date }

    override fun upsertSamples(samples: List<MetricSample>) {
        for (sample in samples) this.samples[sample.metric to sample.time] = sample
    }

    override fun listSamples(start: LocalDate, end: LocalDate, metric: Metric?): List<MetricSample> =
        samples.values.filter { it.day in start..end && (metric == null || it.metric == metric) }.sortedBy { it.time }

    override fun watchFileSize(path: String): Long? = watchFiles[path]

    override fun markWatchFile(path: String, size: Long) {
        watchFiles[path] = size
    }

    override fun getReport(kind: String, subject: String): StoredReport? = reports[kind to subject]

    override fun saveReport(report: StoredReport) {
        reports[report.kind to report.subject] = report
    }

    override fun upsertOuraDay(day: nl.tufein.openconnect.core.oura.OuraDay) {
        ouraDays[day.date] = day
    }

    override fun listOuraDays(start: LocalDate, end: LocalDate): List<nl.tufein.openconnect.core.oura.OuraDay> =
        ouraDays.values.filter { it.date in start..end }.sortedBy { it.date }

    override fun upsertWhoopDay(day: nl.tufein.openconnect.core.whoop.WhoopDay) {
        whoopDays[day.date] = day
    }

    override fun listWhoopDays(start: LocalDate, end: LocalDate): List<nl.tufein.openconnect.core.whoop.WhoopDay> =
        whoopDays.values.filter { it.date in start..end }.sortedBy { it.date }

    override fun upsertHumeDay(day: nl.tufein.openconnect.core.hume.HumeDay) {
        humeDays[day.date] = day
    }

    override fun listHumeDays(start: LocalDate, end: LocalDate): List<nl.tufein.openconnect.core.hume.HumeDay> =
        humeDays.values.filter { it.date in start..end }.sortedBy { it.date }

    override fun clearAll() {
        trash.clear()
        ouraDays.clear()
        whoopDays.clear()
        humeDays.clear()
        activities.clear()
        dailies.clear()
        sleeps.clear()
        body.clear()
        water.clear()
        bloodPressure.clear()
        reports.clear()
        samples.clear()
        watchFiles.clear()
    }
}

/** Compact binary form of a track for storage: gzip over fixed-width fields with presence flags. */
object TrackCodec {
    private const val VERSION = 1

    /** Positions are kept to 1e-7 degrees (about a centimetre), the precision FIT and GPX carry. */
    private const val DEGREE_SCALE = 1e7
    private const val LATLON = 1
    private const val ELE = 2
    private const val HR = 4
    private const val CADENCE = 8
    private const val POWER = 16
    private const val DISTANCE = 32

    fun encode(track: List<TrackPoint>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(bytes)).use { out ->
            out.writeByte(VERSION)
            out.writeInt(track.size)
            var previous = 0L
            for ((index, p) in track.withIndex()) {
                val millis = p.time.toEpochMilli()
                if (index == 0) out.writeLong(millis) else out.writeInt((millis - previous).toInt())
                previous = millis
                var flags = 0
                if (p.lat != null && p.lon != null) flags = flags or LATLON
                if (p.ele != null) flags = flags or ELE
                if (p.hr != null) flags = flags or HR
                if (p.cadence != null) flags = flags or CADENCE
                if (p.power != null) flags = flags or POWER
                if (p.distanceM != null) flags = flags or DISTANCE
                out.writeByte(flags)
                if (flags and LATLON != 0) {
                    out.writeInt(Math.rint(p.lat!! * DEGREE_SCALE).toInt())
                    out.writeInt(Math.rint(p.lon!! * DEGREE_SCALE).toInt())
                }
                if (flags and ELE != 0) out.writeFloat(p.ele!!.toFloat())
                if (flags and HR != 0) out.writeShort(p.hr!!)
                if (flags and CADENCE != 0) out.writeShort(p.cadence!!)
                if (flags and POWER != 0) out.writeShort(p.power!!)
                if (flags and DISTANCE != 0) out.writeDouble(p.distanceM!!)
            }
        }
        return bytes.toByteArray()
    }

    fun decode(data: ByteArray): List<TrackPoint> {
        if (data.isEmpty()) return emptyList()
        DataInputStream(GZIPInputStream(ByteArrayInputStream(data))).use { input ->
            val version = input.readUnsignedByte()
            require(version == VERSION) { "Unknown track encoding version $version" }
            val count = input.readInt()
            val points = ArrayList<TrackPoint>(count)
            var millis = 0L
            repeat(count) { index ->
                millis = if (index == 0) input.readLong() else millis + input.readInt()
                val flags = input.readUnsignedByte()
                val hasPos = flags and LATLON != 0
                val lat = if (hasPos) input.readInt() / DEGREE_SCALE else null
                val lon = if (hasPos) input.readInt() / DEGREE_SCALE else null
                points.add(
                    TrackPoint(
                        time = Instant.ofEpochMilli(millis),
                        lat = lat,
                        lon = lon,
                        ele = if (flags and ELE != 0) input.readFloat().toDouble() else null,
                        hr = if (flags and HR != 0) input.readShort().toInt() else null,
                        cadence = if (flags and CADENCE != 0) input.readShort().toInt() else null,
                        power = if (flags and POWER != 0) input.readShort().toInt() else null,
                        distanceM = if (flags and DISTANCE != 0) input.readDouble() else null,
                    ),
                )
            }
            return points
        }
    }
}
