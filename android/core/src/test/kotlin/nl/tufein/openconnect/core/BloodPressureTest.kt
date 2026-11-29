package nl.tufein.openconnect.core

import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** v1.41.0 (D5): blood pressure categories, the check on typed readings, and the summary of the last 30 days. */
class BloodPressureTest {
    @Test
    fun aReadingCountsInTheHigherCategoryOfItsTwoNumbers() {
        assertEquals(BpCategory.NOT_RAISED, BloodPressure.category(115, 68))
        assertEquals(BpCategory.RAISED, BloodPressure.category(120, 65), "systolic 120 is raised")
        assertEquals(BpCategory.RAISED, BloodPressure.category(110, 70), "diastolic 70 is raised")
        assertEquals(BpCategory.RAISED, BloodPressure.category(139, 89))
        assertEquals(BpCategory.HIGH, BloodPressure.category(140, 70))
        assertEquals(BpCategory.HIGH, BloodPressure.category(118, 90))
        assertEquals(BpCategory.LOW, BloodPressure.category(88, 58))
        assertEquals(BpCategory.LOW, BloodPressure.category(100, 55))
    }

    @Test
    fun aTypedReadingMustBePlausible() {
        assertNull(BloodPressure.check(128, 82, null))
        assertNull(BloodPressure.check(128, 82, 64))
        assertEquals(BpProblem.SYSTOLIC_NOT_ABOVE_DIASTOLIC, BloodPressure.check(82, 128, null))
        assertEquals(BpProblem.SYSTOLIC_NOT_ABOVE_DIASTOLIC, BloodPressure.check(90, 90, null))
        assertEquals(BpProblem.OUT_OF_RANGE, BloodPressure.check(1280, 82, null), "a typo with one zero too many")
        assertEquals(BpProblem.OUT_OF_RANGE, BloodPressure.check(128, 8, null))
        assertEquals(BpProblem.OUT_OF_RANGE, BloodPressure.check(128, 82, 640))
    }

    @Test
    fun theSummaryHasTheLatestTheAverageAndMorningAndEveningOfTheLast30Days() {
        val now = Instant.parse("2026-11-29T22:00:00Z")
        val readings = listOf(
            BloodPressureReading(Instant.parse("2026-10-01T07:00:00Z"), 170, 100), // older than 30 days: left out
            BloodPressureReading(Instant.parse("2026-11-28T07:00:00Z"), 130, 84, 66),
            BloodPressureReading(Instant.parse("2026-11-28T20:00:00Z"), 120, 78),
            BloodPressureReading(Instant.parse("2026-11-29T07:30:00Z"), 126, 80, 64),
            BloodPressureReading(Instant.parse("2026-11-29T14:00:00Z"), 118, 72),
        )
        val s = assertNotNull(BloodPressure.summary(readings.shuffled(), now, ZoneOffset.UTC))
        assertEquals(118, s.latest.systolic)
        assertEquals(BpCategory.RAISED, s.latestCategory)
        assertEquals(4, s.count)
        assertEquals(BpPair(124, 79), s.average)
        assertEquals(BpCategory.RAISED, s.averageCategory)
        assertEquals(BpPair(128, 82), s.morning)
        assertEquals(BpPair(120, 78), s.evening)
    }

    @Test
    fun withoutARecentReadingThereIsNoSummary() {
        val now = Instant.parse("2026-11-29T22:00:00Z")
        assertNull(BloodPressure.summary(emptyList(), now))
        assertNull(BloodPressure.summary(listOf(BloodPressureReading(Instant.parse("2026-10-01T07:00:00Z"), 120, 80)), now))
        val one = assertNotNull(BloodPressure.summary(listOf(BloodPressureReading(Instant.parse("2026-11-29T15:00:00Z"), 120, 80)), now, ZoneOffset.UTC))
        assertNull(one.morning)
        assertNull(one.evening)
    }

    @Test
    fun theInMemoryStoreKeepsOneReadingPerMomentInOrder() {
        val repo = InMemoryRepository()
        val t = Instant.parse("2026-11-29T07:00:00Z")
        repo.upsertBloodPressure(BloodPressureReading(t.plusSeconds(60), 120, 80))
        repo.upsertBloodPressure(BloodPressureReading(t, 130, 85))
        repo.upsertBloodPressure(BloodPressureReading(t, 131, 86))
        assertEquals(listOf(131, 120), repo.listBloodPressure(t, t.plusSeconds(60)).map { it.systolic })
        repo.deleteBloodPressure(t)
        assertEquals(listOf(120), repo.listBloodPressure(Instant.EPOCH, t.plusSeconds(3600)).map { it.systolic })
    }
}
