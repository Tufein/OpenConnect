package nl.tufein.openconnect.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** v1.18.0 (E7, "Op deze dag"): what you did on this date one, two, five years ago. */
class OnThisDayTest {
    private val utc: ZoneId = ZoneOffset.UTC

    private fun act(id: String, iso: String, km: Double = 5.0, sport: Sport = Sport.RUNNING) = TestData.activity(
        id = id,
        sport = sport,
        start = Instant.parse(iso),
        distanceM = km * 1000,
        durationS = km * 360,
        track = emptyList(),
    )

    private fun compute(activities: List<Activity>, today: String, zone: ZoneId = utc) =
        OnThisDayCalculator.compute(activities, LocalDate.parse(today), zone)

    @Test
    fun `nothing stored means nothing to show`() {
        assertTrue(compute(emptyList(), "2026-06-10").isEmpty())
    }

    @Test
    fun `earlier years on the same date are listed with how many years ago they were`() {
        val list = compute(
            listOf(
                act("a", "2025-06-10T07:00:00Z"),
                act("b", "2023-06-10T07:00:00Z"),
                act("c", "2025-06-11T07:00:00Z"),
                act("d", "2025-06-09T07:00:00Z"),
            ),
            "2026-06-10",
        )
        assertEquals(listOf(1, 3), list.map { it.yearsAgo })
        assertEquals(listOf("a"), list[0].activities.map { it.id })
        assertEquals(LocalDate.parse("2023-06-10"), list[1].date)
    }

    @Test
    fun `today and the future are never counted as years ago`() {
        val list = compute(listOf(act("now", "2026-06-10T07:00:00Z"), act("later", "2027-06-10T07:00:00Z")), "2026-06-10")
        assertTrue(list.isEmpty())
    }

    @Test
    fun `several workouts on one day stay together and run in the order they started`() {
        val list = compute(
            listOf(act("late", "2025-06-10T18:00:00Z", km = 8.0), act("early", "2025-06-10T06:00:00Z", km = 4.0)),
            "2026-06-10",
        )
        assertEquals(1, list.size)
        assertEquals(listOf("early", "late"), list.single().activities.map { it.id })
        assertEquals(12_000.0, list.single().distanceM, 0.001)
        assertEquals(12 * 360.0, list.single().durationS, 0.001)
    }

    @Test
    fun `only the nearest four years are shown`() {
        val activities = (1..6).map { act("y$it", "${2026 - it}-06-10T07:00:00Z") }
        val list = compute(activities, "2026-06-10")
        assertEquals(listOf(1, 2, 3, 4), list.map { it.yearsAgo })
    }

    @Test
    fun `a year without a workout on the date is skipped, not shown empty`() {
        val list = compute(listOf(act("a", "2024-06-10T07:00:00Z")), "2026-06-10")
        assertEquals(listOf(2), list.map { it.yearsAgo })
    }

    @Test
    fun `the 29th of February only matches other 29ths of February`() {
        val activities = listOf(
            act("leap", "2024-02-29T07:00:00Z"),
            act("28th", "2027-02-28T07:00:00Z"),
            act("mar1", "2027-03-01T07:00:00Z"),
        )
        val onLeapDay = compute(activities, "2028-02-29")
        assertEquals(listOf(4), onLeapDay.map { it.yearsAgo })
        assertEquals(listOf("leap"), onLeapDay.single().activities.map { it.id })
    }

    @Test
    fun `the 28th of February in an ordinary year does not pick up a leap day`() {
        val activities = listOf(act("leap", "2024-02-29T07:00:00Z"), act("28th", "2025-02-28T07:00:00Z"))
        val list = compute(activities, "2026-02-28")
        assertEquals(listOf("28th"), list.flatMap { it.activities }.map { it.id })
    }

    @Test
    fun `the day is the phone's day, so a late run counts on the next date in Amsterdam`() {
        val late = act("late", "2025-06-10T23:30:00Z")
        val amsterdam = ZoneId.of("Europe/Amsterdam")
        assertTrue(compute(listOf(late), "2026-06-10", amsterdam).isEmpty(), "23:30 UTC is already the 11th in Amsterdam")
        assertEquals(listOf(1), compute(listOf(late), "2026-06-11", amsterdam).map { it.yearsAgo })
        assertEquals(listOf(1), compute(listOf(late), "2026-06-10", utc).map { it.yearsAgo })
    }
}
