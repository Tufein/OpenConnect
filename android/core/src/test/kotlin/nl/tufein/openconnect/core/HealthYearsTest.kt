package nl.tufein.openconnect.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** v1.21.0 (D1): steps, sleep and resting heart rate year after year. */
class HealthYearsTest {
    private fun days(year: Int, count: Int, steps: Int = 0, resting: Int? = null) =
        (0 until count).map { DailySummary(LocalDate.of(year, 1, 1).plusDays(it.toLong()), steps = steps, restingHr = resting) }

    private fun nights(year: Int, count: Int, hours: Double) =
        (0 until count).map { SleepSummary(LocalDate.of(year, 1, 1).plusDays(it.toLong()), durationS = (hours * 3600).toInt()) }

    @Test
    fun `each year gets its averages per day, oldest first`() {
        val dailies = days(2025, 100, steps = 8000, resting = 56) + days(2024, 100, steps = 6000, resting = 60)
        val sleeps = nights(2024, 100, 7.0) + nights(2025, 100, 7.5)
        val years = HealthYearsCalculator.compute(dailies, sleeps)
        assertEquals(listOf(2024, 2025), years.map { it.year })
        assertEquals(6000, years[0].avgSteps)
        assertEquals(8000, years[1].avgSteps)
        assertEquals(60.0, assertNotNull(years[0].avgRestingHr), 1e-9)
        assertEquals(7.5, assertNotNull(years[1].avgSleepH), 1e-9)
        assertEquals(100, years[1].stepDays)
    }

    @Test
    fun `days without steps do not drag the average down`() {
        val dailies = days(2025, 20, steps = 10_000) + days(2025, 20, steps = 0).map { it.copy(date = it.date.plusDays(100)) }
        val year = HealthYearsCalculator.compute(dailies, emptyList()).single()
        assertEquals(10_000, year.avgSteps)
        assertEquals(20, year.stepDays)
    }

    @Test
    fun `a year with fewer than 14 days of a figure has no figure and a year with none is left out`() {
        val years = HealthYearsCalculator.compute(days(2023, 10, steps = 9000) + days(2024, 14, steps = 9000), emptyList())
        assertEquals(listOf(2024), years.map { it.year }, "ten days of steps are no year")
        assertNull(HealthYearsCalculator.compute(emptyList(), emptyList()).firstOrNull())
    }

    @Test
    fun `a year can have some figures and not others`() {
        val year = HealthYearsCalculator.compute(days(2025, 30, steps = 7000), nights(2025, 5, 7.0)).single()
        assertEquals(7000, year.avgSteps)
        assertNull(year.avgSleepH)
        assertEquals(5, year.sleepNights, "the count stays so the screen can say why")
        assertNull(year.avgRestingHr)
    }

    @Test
    fun `the change compares the two latest years that have each figure`() {
        val dailies = days(2023, 30, steps = 5000, resting = 62) + days(2024, 30, steps = 7000) + days(2025, 30, steps = 8000, resting = 58)
        val change = assertNotNull(HealthYearsCalculator.change(HealthYearsCalculator.compute(dailies, nights(2024, 30, 7.0) + nights(2025, 30, 6.5))))
        assertEquals(2024, change.from)
        assertEquals(2025, change.to)
        assertEquals(1000, change.steps)
        assertEquals(-0.5, assertNotNull(change.sleepH), 1e-9)
        assertEquals(-4.0, assertNotNull(change.restingHr), 1e-9, "resting rate: 2023 to 2025 because 2024 had none")
    }

    @Test
    fun `one year is no comparison`() {
        assertNull(HealthYearsCalculator.change(HealthYearsCalculator.compute(days(2025, 30, steps = 7000), emptyList())))
        assertNull(HealthYearsCalculator.change(emptyList()))
    }
}
