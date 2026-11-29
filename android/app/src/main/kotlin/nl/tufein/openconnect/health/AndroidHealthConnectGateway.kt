package nl.tufein.openconnect.health

import nl.tufein.openconnect.core.runCatchingUnlessCancelled
import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import kotlinx.coroutines.CancellationException
import nl.tufein.openconnect.core.BloodPressureReading
import nl.tufein.openconnect.core.health.HealthAccess
import nl.tufein.openconnect.core.health.HealthConnectGateway
import nl.tufein.openconnect.core.health.HealthSession
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.Period
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * The phone's Health Connect. Like the Bluetooth and USB links it can only really be tried on a phone that has Health
 * Connect (built into Android 14 and newer, an app from Google Play before that); the rules around it are tested with a fake.
 */
class AndroidHealthConnectGateway(private val context: Context, private val zone: () -> ZoneId = { ZoneId.systemDefault() }) : HealthConnectGateway {
    companion object {
        /** What the card needs to be ready: write sessions, distance and calories; read steps and sleep. */
        val PERMISSIONS: Set<String> = setOf(
            HealthPermission.getWritePermission(ExerciseSessionRecord::class),
            HealthPermission.getWritePermission(DistanceRecord::class),
            HealthPermission.getWritePermission(TotalCaloriesBurnedRecord::class),
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(SleepSessionRecord::class),
        )

        /**
         * Asked together with [PERMISSIONS], but not needed for the card to work: weight only fills the Body card where
         * OpenConnect has no weight yet. Someone who declines it keeps steps, sleep and the export.
         */
        val WEIGHT_PERMISSION: String = HealthPermission.getReadPermission(WeightRecord::class)

        /** v1.41.0: optional like weight; it fills the Blood pressure card with what a monitor wrote. */
        val BLOOD_PRESSURE_PERMISSION: String = HealthPermission.getReadPermission(BloodPressureRecord::class)

        /** v1.43.0 (D7): optional too; with it each activity's heart rate goes along with the session. */
        val HEART_RATE_WRITE_PERMISSION: String = HealthPermission.getWritePermission(HeartRateRecord::class)

        val OPTIONAL_PERMISSIONS: Set<String> = setOf(WEIGHT_PERMISSION, BLOOD_PRESSURE_PERMISSION, HEART_RATE_WRITE_PERMISSION)

        /** Everything the permission screen asks for. */
        val ASKED_PERMISSIONS: Set<String> = PERMISSIONS + OPTIONAL_PERMISSIONS

        fun exerciseType(sportKey: String): Int = when (sportKey) {
            "running" -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
            "cycling" -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
            "swimming" -> ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL
            "walking" -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
            "hiking" -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
            "strength" -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
            "yoga" -> ExerciseSessionRecord.EXERCISE_TYPE_YOGA
            else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
        }
    }

    private val client: HealthConnectClient by lazy { HealthConnectClient.getOrCreate(context) }

    override suspend fun access(): HealthAccess {
        val status = runCatchingUnlessCancelled { HealthConnectClient.getSdkStatus(context) }.getOrDefault(HealthConnectClient.SDK_UNAVAILABLE)
        if (status != HealthConnectClient.SDK_AVAILABLE) return HealthAccess.UNAVAILABLE
        return try {
            if (client.permissionController.getGrantedPermissions().containsAll(PERMISSIONS)) HealthAccess.READY else HealthAccess.NEEDS_PERMISSION
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            HealthAccess.UNAVAILABLE
        }
    }

    override suspend fun canWriteHeartRate(): Boolean = try {
        HEART_RATE_WRITE_PERMISSION in client.permissionController.getGrantedPermissions()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false // cannot tell: the sessions go without heart rate, as before
    }

    private inline fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw e
    } catch (e: CancellationException) {
        throw e // a cancelled coroutine is not a Health Connect failure
    } catch (e: Exception) {
        throw IOException(e.message ?: "Health Connect refused", e)
    }

    override suspend fun write(sessions: List<HealthSession>): Int = guarded {
        val z = zone()
        // Health Connect only replaces a record with the same client id when the version is higher (an edited activity
        // would otherwise be ignored); Android's own guide suggests the time as the version of data that has none.
        val version = System.currentTimeMillis()
        // Health Connect 1.2 wants to know which device measured the record; these sessions come from the watch.
        val device = Device(type = Device.TYPE_WATCH, manufacturer = "Garmin", model = "Garmin watch")
        val records = ArrayList<androidx.health.connect.client.records.Record>()
        for (s in sessions) {
            val startOffset = z.rules.getOffset(s.start)
            val endOffset = z.rules.getOffset(s.end)
            records += ExerciseSessionRecord(
                startTime = s.start, startZoneOffset = startOffset, endTime = s.end, endZoneOffset = endOffset,
                metadata = Metadata.autoRecorded(device = device, clientRecordId = s.clientId, clientRecordVersion = version),
                exerciseType = exerciseType(s.sportKey), title = s.name.ifBlank { null },
            )
            if (s.distanceM > 0) {
                records += DistanceRecord(
                    startTime = s.start, startZoneOffset = startOffset, endTime = s.end, endZoneOffset = endOffset,
                    distance = Length.meters(s.distanceM), metadata = Metadata.autoRecorded(device = device, clientRecordId = s.clientId + "-distance", clientRecordVersion = version),
                )
            }
            // v1.43.0 (D7): the samples are already inside the session and within Health Connect's 1..300 bpm
            if (s.heartRate.isNotEmpty()) {
                records += HeartRateRecord(
                    startTime = s.start, startZoneOffset = startOffset, endTime = s.end, endZoneOffset = endOffset,
                    samples = s.heartRate.map { HeartRateRecord.Sample(time = it.time, beatsPerMinute = it.bpm.toLong()) },
                    metadata = Metadata.autoRecorded(device = device, clientRecordId = s.clientId + "-heartrate", clientRecordVersion = version),
                )
            }
            val kcal = s.calories
            if (kcal != null && kcal > 0) {
                records += TotalCaloriesBurnedRecord(
                    startTime = s.start, startZoneOffset = startOffset, endTime = s.end, endZoneOffset = endOffset,
                    energy = Energy.kilocalories(kcal.toDouble()), metadata = Metadata.autoRecorded(device = device, clientRecordId = s.clientId + "-energy", clientRecordVersion = version),
                )
            }
        }
        client.insertRecords(records)
        sessions.size
    }

    override suspend fun steps(from: LocalDate, to: LocalDate): Map<LocalDate, Int> = guarded {
        val buckets = client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(
                metrics = setOf<AggregateMetric<Long>>(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(from.atStartOfDay(), to.plusDays(1).atStartOfDay()),
                timeRangeSlicer = Period.ofDays(1),
            ),
        )
        buckets.mapNotNull { b ->
            val count = b.result[StepsRecord.COUNT_TOTAL] ?: return@mapNotNull null
            b.startTime.toLocalDate() to count.toInt()
        }.toMap()
    }

    override suspend fun sleep(from: LocalDate, to: LocalDate): Map<LocalDate, Int> = guarded {
        val z = zone()
        val filter = TimeRangeFilter.between(from.minusDays(1).atStartOfDay(z).toInstant(), to.plusDays(1).atTime(LocalTime.MIN).atZone(z).toInstant())
        val byNight = HashMap<LocalDate, Long>()
        var token: String? = null
        do {
            val page = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, filter, pageToken = token))
            for (r in page.records) {
                val woke = r.endTime.atZone(z).toLocalDate()
                if (woke in from..to) byNight.merge(woke, Duration.between(r.startTime, r.endTime).seconds, Long::plus)
            }
            token = page.pageToken
        } while (token != null)
        byNight.mapValues { it.value.toInt() }
    }

    /** v1.46.0 (D3): the start and end of each night's longest sleep session, by the day the person woke up. */
    override suspend fun sleepTimes(from: LocalDate, to: LocalDate): Map<LocalDate, Pair<java.time.Instant, java.time.Instant>> = guarded {
        val z = zone()
        val filter = TimeRangeFilter.between(from.minusDays(1).atStartOfDay(z).toInstant(), to.plusDays(1).atTime(LocalTime.MIN).atZone(z).toInstant())
        val byNight = HashMap<LocalDate, Pair<java.time.Instant, java.time.Instant>>()
        var token: String? = null
        do {
            val page = client.readRecords(ReadRecordsRequest(SleepSessionRecord::class, filter, pageToken = token))
            for (r in page.records) {
                val woke = r.endTime.atZone(z).toLocalDate()
                if (woke !in from..to) continue
                val longest = byNight[woke]
                if (longest == null || Duration.between(r.startTime, r.endTime) > Duration.between(longest.first, longest.second)) {
                    byNight[woke] = r.startTime to r.endTime
                }
            }
            token = page.pageToken
        } while (token != null)
        byNight
    }

    override suspend fun weight(from: LocalDate, to: LocalDate): Map<LocalDate, Int> = guarded {
        // Weight is the optional permission: without it the Body card simply stays empty instead of the import failing.
        if (WEIGHT_PERMISSION !in client.permissionController.getGrantedPermissions()) return@guarded emptyMap()
        val z = zone()
        val filter = TimeRangeFilter.between(from.atStartOfDay(z).toInstant(), to.plusDays(1).atStartOfDay(z).toInstant())
        val byDay = HashMap<LocalDate, Int>()
        var token: String? = null
        do {
            val page = client.readRecords(ReadRecordsRequest(WeightRecord::class, filter, pageToken = token))
            for (r in page.records) {
                val day = r.time.atZone(z).toLocalDate()
                // A smart scale can write more than one reading a day; the last one is the weight that counts.
                if (day in from..to) byDay[day] = r.weight.inGrams.roundToInt()
            }
            token = page.pageToken
        } while (token != null)
        byDay
    }

    override suspend fun bloodPressure(from: LocalDate, to: LocalDate): List<BloodPressureReading> = guarded {
        // Optional, like weight: without it the card keeps what was typed in and the import does not fail.
        if (BLOOD_PRESSURE_PERMISSION !in client.permissionController.getGrantedPermissions()) return@guarded emptyList()
        val z = zone()
        val filter = TimeRangeFilter.between(from.atStartOfDay(z).toInstant(), to.plusDays(1).atStartOfDay(z).toInstant())
        val out = ArrayList<BloodPressureReading>()
        var token: String? = null
        do {
            val page = client.readRecords(ReadRecordsRequest(BloodPressureRecord::class, filter, pageToken = token))
            for (r in page.records) {
                out += BloodPressureReading(
                    // Whole seconds, so reading the same record again lands on the same moment.
                    time = r.time.truncatedTo(java.time.temporal.ChronoUnit.SECONDS),
                    systolic = r.systolic.inMillimetersOfMercury.roundToInt(),
                    diastolic = r.diastolic.inMillimetersOfMercury.roundToInt(),
                    source = BloodPressureReading.SOURCE_HEALTH_CONNECT,
                )
            }
            token = page.pageToken
        } while (token != null)
        out
    }
}
