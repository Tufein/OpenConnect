package nl.tufein.openconnect.core.health

import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.BloodPressure
import nl.tufein.openconnect.core.BloodPressureReading
import nl.tufein.openconnect.core.BodyEntry
import nl.tufein.openconnect.core.DailySummary
import nl.tufein.openconnect.core.Repository
import nl.tufein.openconnect.core.SleepSummary
import nl.tufein.openconnect.core.TrackPoint
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** An activity as Health Connect needs it. [clientId] is stable, so sending the same activity again replaces it instead of duplicating it. */
data class HealthSession(
    val clientId: String,
    val sportKey: String,
    val name: String,
    val start: Instant,
    val end: Instant,
    val distanceM: Double,
    val calories: Int?,
    /**
     * v1.43.0 (D7): true when the heart rate goes along: Health Connect lets this app write it and the activity has a
     * heart rate. Part of the fingerprint, so granting the permission later sends those activities once more.
     */
    val withHeartRate: Boolean = false,
    /** The heart rate during the activity, filled just before sending ([HeartRateSamples.from]); empty otherwise. */
    val heartRate: List<HeartRateSample> = emptyList(),
)

/** One heart-rate reading for Health Connect. */
data class HeartRateSample(val time: Instant, val bpm: Int)

/**
 * v1.43.0 (D7): the heart rate of an activity as Health Connect takes it: readings Health Connect accepts (1 to 300 bpm;
 * a wrist reading outside [MIN_BPM]..[MAX_BPM] is left out as a misreading), inside the session, at least [STEP_S]
 * seconds apart and at most [MAX] of them, evenly thinned, so a long ride does not become one enormous record.
 */
object HeartRateSamples {
    const val MIN_BPM = 25
    const val MAX_BPM = 250
    const val STEP_S = 5L
    const val MAX = 3000

    fun from(track: List<TrackPoint>, start: Instant, end: Instant): List<HeartRateSample> {
        val out = ArrayList<HeartRateSample>()
        var last: Instant? = null
        for (p in track.sortedBy { it.time }) {
            val bpm = p.hr ?: continue
            if (bpm !in MIN_BPM..MAX_BPM || p.time.isBefore(start) || !p.time.isBefore(end)) continue
            if (last != null && p.time.isBefore(last.plusSeconds(STEP_S))) continue
            out += HeartRateSample(p.time, bpm)
            last = p.time
        }
        if (out.size <= MAX) return out
        return List(MAX) { i -> out[(i.toLong() * (out.size - 1) / (MAX - 1)).toInt()] }
    }
}

/** What this phone says about Health Connect. */
enum class HealthAccess {
    /** Health Connect is not on this phone, or must be updated first. */
    UNAVAILABLE,

    /** It is there, but the person has not allowed OpenConnect to use it yet. */
    NEEDS_PERMISSION,

    READY,
}

/** The phone's Health Connect. The real one is in the app module; tests use a fake. Errors are thrown as [java.io.IOException]. */
interface HealthConnectGateway {
    suspend fun access(): HealthAccess

    /** Writes the sessions, replacing earlier copies with the same client id. Returns how many were accepted. */
    suspend fun write(sessions: List<HealthSession>): Int

    /** Steps per day from [from] to [to] inclusive, for days that have any. */
    suspend fun steps(from: LocalDate, to: LocalDate): Map<LocalDate, Int>

    /** Seconds slept per night from [from] to [to] inclusive, by the day the person woke up. */
    suspend fun sleep(from: LocalDate, to: LocalDate): Map<LocalDate, Int>

    /**
     * v1.46.0 (D3): when the longest sleep session of each night began and ended, by the day the person woke up. The
     * default knows none, so a gateway without it fills nights without times as before.
     */
    suspend fun sleepTimes(from: LocalDate, to: LocalDate): Map<LocalDate, Pair<java.time.Instant, java.time.Instant>> = emptyMap()

    /**
     * Body weight in grams per day from [from] to [to] inclusive, for days that have one: the last measurement of the day
     * (a smart scale may write more than one). Empty when the phone does not allow reading weight, which is not an error.
     */
    suspend fun weight(from: LocalDate, to: LocalDate): Map<LocalDate, Int>

    /**
     * v1.41.0: blood pressure readings from [from] to [to] inclusive, as a monitor or another app wrote them. Empty when the
     * phone does not allow reading blood pressure, which is not an error, and for a gateway that has none.
     */
    suspend fun bloodPressure(from: LocalDate, to: LocalDate): List<BloodPressureReading> = emptyList()

    /**
     * v1.43.0 (D7): true when the person allowed this app to write heart rate. Optional: without it the sessions go
     * without their heart rate, as before. A gateway that cannot tell says no.
     */
    suspend fun canWriteHeartRate(): Boolean = false
}

/** [skipped] could not be sent at all (no duration); [unchanged] were left out of an automatic export because Health Connect already has them. */
data class HealthExportReport(val sent: Int, val skipped: Int, val unchanged: Int = 0)

data class HealthImportReport(val daysFilled: Int, val nightsFilled: Int, val weightsFilled: Int = 0, val bloodPressureFilled: Int = 0) {
    val total: Int get() = daysFilled + nightsFilled + weightsFilled + bloodPressureFilled
}

/**
 * Moves data between OpenConnect and Health Connect, in a way that cannot make a mess:
 *  - **Out:** every activity that did not itself come from Health Connect, under a stable id, so repeating it is harmless.
 *    The button sends all of them; the automatic export after a sync sends only those that are new or edited since the
 *    last time (the [ledger] remembers what went out), so a long history is not resent after every sync.
 *  - **In:** only steps, sleep, weight and blood pressure, and only where OpenConnect has nothing yet. What your watch gave stays; Health Connect
 *    fills the gaps. Activities are not read back, because the same run could then exist twice.
 */
class HealthConnectSync(
    private val repo: Repository,
    private val gateway: HealthConnectGateway,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val ledger: ExportLedger = InMemoryExportLedger(),
) {
    companion object {
        const val SOURCE = "healthconnect"
        const val BATCH = 100
        private const val CLIENT_PREFIX = "openconnect-"
        private const val MIN_DURATION_S = 1.0
    }

    /**
     * Sends the activities to Health Connect. With [onlyNew] only those the ledger does not know in this form. Every batch
     * that went through is remembered at once, so a failure halfway costs only the batches after it.
     */
    suspend fun export(onlyNew: Boolean = false): HealthExportReport {
        val all = repo.listActivities(limit = Int.MAX_VALUE).filter { it.source != SOURCE }
        val heartRate = gateway.canWriteHeartRate()
        val sessions = all.mapNotNull { session(it, heartRate) }
        val known = if (onlyNew) ledger.fingerprints() else emptyMap()
        val prints = sessions.associate { it.clientId to ExportLedger.fingerprint(it) }
        val due = sessions.filter { known[it.clientId] != prints.getValue(it.clientId) }
        var sent = 0
        for (chunk in due.chunked(BATCH)) {
            // the track is read only for what goes out now, one batch at a time, never for the whole history at once
            val batch = chunk.map(::withSamples)
            val accepted = gateway.write(batch)
            sent += accepted
            if (accepted == batch.size) ledger.remember(batch.associate { it.clientId to prints.getValue(it.clientId) })
        }
        return HealthExportReport(sent, all.size - sessions.size, sessions.size - due.size)
    }

    private fun withSamples(s: HealthSession): HealthSession {
        if (!s.withHeartRate) return s
        val track = repo.getActivity(s.clientId.removePrefix(CLIENT_PREFIX))?.track.orEmpty()
        return s.copy(heartRate = HeartRateSamples.from(track, s.start, s.end))
    }

    private fun session(a: Activity, heartRate: Boolean): HealthSession? {
        if (a.durationS < MIN_DURATION_S) return null // Health Connect refuses a session that ends when it starts
        return HealthSession(
            clientId = CLIENT_PREFIX + a.id,
            sportKey = a.sport.key,
            name = a.name,
            start = a.startTime,
            end = a.startTime.plusMillis((a.durationS * 1000).toLong()),
            distanceM = a.distanceM,
            calories = a.calories,
            withHeartRate = heartRate && (a.avgHr != null || a.maxHr != null),
        )
    }

    suspend fun import(days: Int = 30, today: LocalDate = LocalDate.now(zone)): HealthImportReport {
        val from = today.minusDays(days.toLong() - 1)
        var daysFilled = 0
        for ((date, steps) in gateway.steps(from, today)) {
            if (steps <= 0) continue
            val existing = repo.listDaily(date, date).firstOrNull()
            if (existing == null) {
                repo.upsertDaily(DailySummary(date = date, steps = steps))
                daysFilled++
            } else if (existing.steps == 0) {
                repo.upsertDaily(existing.copy(steps = steps))
                daysFilled++
            }
        }
        var nightsFilled = 0
        val sleep = gateway.sleep(from, today)
        val times = if (sleep.isEmpty()) emptyMap() else gateway.sleepTimes(from, today)
        for ((date, seconds) in sleep) {
            if (seconds <= 0) continue
            if (repo.listSleep(date, date).isEmpty()) {
                val (start, end) = times[date] ?: (null to null)
                repo.upsertSleep(SleepSummary(date = date, durationS = seconds, start = start, end = end))
                nightsFilled++
            }
        }
        var weightsFilled = 0
        for ((date, grams) in gateway.weight(from, today)) {
            if (grams <= 0) continue
            // Only where there is no weight yet: a number the person typed themselves stays.
            if (repo.listBody(date, date).isEmpty()) {
                repo.upsertBody(BodyEntry(date = date, grams = grams))
                weightsFilled++
            }
        }
        var bloodPressureFilled = 0
        for (reading in gateway.bloodPressure(from, today)) {
            if (BloodPressure.check(reading.systolic, reading.diastolic, reading.pulse) != null) continue
            // A reading is its moment: one already there (typed in, or read before) stays as it is.
            if (repo.listBloodPressure(reading.time, reading.time).isEmpty()) {
                repo.upsertBloodPressure(reading.copy(source = BloodPressureReading.SOURCE_HEALTH_CONNECT))
                bloodPressureFilled++
            }
        }
        return HealthImportReport(daysFilled, nightsFilled, weightsFilled, bloodPressureFilled)
    }
}

/** For phones without Health Connect and for tests that do not care. */
object NoHealthConnect : HealthConnectGateway {
    override suspend fun access() = HealthAccess.UNAVAILABLE

    override suspend fun write(sessions: List<HealthSession>) = 0

    override suspend fun steps(from: LocalDate, to: LocalDate) = emptyMap<LocalDate, Int>()

    override suspend fun sleep(from: LocalDate, to: LocalDate) = emptyMap<LocalDate, Int>()

    override suspend fun weight(from: LocalDate, to: LocalDate) = emptyMap<LocalDate, Int>()
}
