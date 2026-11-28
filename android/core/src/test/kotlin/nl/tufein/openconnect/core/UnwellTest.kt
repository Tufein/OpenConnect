// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.26.0 (D4): ill or injured as a day in the journal. The plan and today's advice stop pushing instead of
 * punishing: a week with several such days is excused rather than "missed", no proposal is made for it, the coach
 * does not scold it, and today's advice is rest.
 */
class UnwellTest {
    private val today = LocalDate.now(ZoneOffset.UTC)

    private fun config() = PlanConfig(
        goal = PlanGoal.FIVE_K,
        runsPerWeek = 3,
        weeks = 12,
        start = TrainingPlans.mondayOf(today).minusWeeks(3).toString(),
        baselineKm = 15.0,
    )

    private fun book(vararg days: Pair<LocalDate, JournalTag>) =
        days.fold(JournalBook()) { b, (date, tag) -> b.toggle(date, tag) }

    private fun plannedProgress(): Pair<TrainingPlan, PlanProgress> {
        val plan = TrainingPlans.build(config())
        return plan to TrainingPlans.progress(plan, emptyList(), today)
    }

    @Test
    fun `injured is a tag of its own and survives writing and reading`() {
        val saved = book(today to JournalTag.INJURED, today.minusDays(1) to JournalTag.ILL)
        val back = JournalBook.decode(saved.encode())
        assertEquals(setOf(JournalTag.INJURED), back.tags(today))
        assertEquals(setOf(JournalTag.ILL), back.tags(today.minusDays(1)))
        assertEquals("injured", JournalTag.INJURED.key)
        assertEquals(JournalTag.INJURED, JournalTag.of("injured"))
    }

    @Test
    fun `only ill and injured pause training`() {
        assertEquals(setOf(JournalTag.ILL, JournalTag.INJURED), JournalTag.entries.filter { it.pausesTraining }.toSet())
    }

    @Test
    fun `an older reader skips a tag it does not know and keeps the rest of the line`() {
        val newer = "${today}|ill,something_from_the_future\n"
        assertEquals(setOf(JournalTag.ILL), JournalBook.decode(newer).tags(today))
    }

    @Test
    fun `days of being unwell are counted inside the range, ends included`() {
        val monday = TrainingPlans.mondayOf(today)
        val b = book(
            monday to JournalTag.ILL,
            monday.plusDays(1) to JournalTag.INJURED,
            monday.plusDays(6) to JournalTag.ILL,
            monday.minusDays(1) to JournalTag.ILL,
            monday.plusDays(7) to JournalTag.ILL,
            monday.plusDays(2) to JournalTag.STRESS,
        )
        assertEquals(3, b.unwellDays(monday, monday.plusDays(6)))
    }

    @Test
    fun `a day with both tags counts once`() {
        val b = book(today to JournalTag.ILL, today to JournalTag.INJURED)
        assertEquals(1, b.unwellDays(today, today))
    }

    @Test
    fun `a week that was missed is excused when three days were unwell`() {
        val (plan, progress) = plannedProgress()
        val behind = progress.weeks.first { it.state == WeekState.BEHIND }
        val days = (0L until PlanAdaptation.EXCUSE_DAYS.toLong()).map { behind.week.start.plusDays(it) to JournalTag.ILL }
        val assessment = PlanAdaptation.assess(plan, progress.weeks, book(*days.toTypedArray()))
        assertTrue(assessment.behind.none { it.week.number == behind.week.number }, "no longer counted as missed")
        val excused = assessment.excused.single { it.progress.week.number == behind.week.number }
        assertEquals(PlanAdaptation.EXCUSE_DAYS, excused.days)
    }

    @Test
    fun `two unwell days are not enough`() {
        val (plan, progress) = plannedProgress()
        val behind = progress.weeks.first { it.state == WeekState.BEHIND }
        val days = (0L until 2L).map { behind.week.start.plusDays(it) to JournalTag.INJURED }
        val assessment = PlanAdaptation.assess(plan, progress.weeks, book(*days.toTypedArray()))
        assertTrue(assessment.behind.any { it.week.number == behind.week.number })
        assertTrue(assessment.excused.isEmpty())
    }

    @Test
    fun `without a journal nothing changes`() {
        val (plan, progress) = plannedProgress()
        val plain = PlanAdaptation.assess(plan, progress.weeks)
        assertEquals(progress.weeks.filter { it.state == WeekState.BEHIND }, plain.behind)
        assertTrue(plain.excused.isEmpty())
    }

    @Test
    fun `an excused week brings no proposal`() {
        val (plan, progress) = plannedProgress()
        val everyBehindWeekUnwell = progress.weeks.filter { it.state == WeekState.BEHIND }
            .flatMap { w -> (0L until 7L).map { w.week.start.plusDays(it) to JournalTag.ILL } }
        val before = PlanAdaptation.assess(plan, progress.weeks)
        assertNotNull(PlanAdaptation.propose(plan, before, emptyList(), today), "the plain assessment does propose something")
        val after = PlanAdaptation.assess(plan, progress.weeks, book(*everyBehindWeekUnwell.toTypedArray()))
        assertNull(PlanAdaptation.propose(plan, after, emptyList(), today), "being ill is not a reason to move the plan")
    }

    @Test
    fun `being unwell today or yesterday makes the advice rest, and says why`() {
        val well = TodayAdviceCalculator.compute(Readiness(90, ReadinessLevel.EXCELLENT, emptyList()), FormStatus.FRESH)
        assertEquals(AdviceLevel.PUSH, well?.level)
        val ill = TodayAdviceCalculator.compute(Readiness(90, ReadinessLevel.EXCELLENT, emptyList()), FormStatus.FRESH, unwell = true)
        assertEquals(TodayAdvice(AdviceLevel.REST, AdviceLimit.ILLNESS), ill)
        assertEquals(TodayAdvice(AdviceLevel.REST, AdviceLimit.ILLNESS), TodayAdviceCalculator.compute(null, null, unwell = true), "even with no numbers at all")
    }

    @Test
    fun `unwell recently means today or yesterday and not before`() {
        assertTrue(book(today to JournalTag.ILL).unwellRecently(today))
        assertTrue(book(today.minusDays(1) to JournalTag.INJURED).unwellRecently(today))
        assertTrue(!book(today.minusDays(2) to JournalTag.ILL).unwellRecently(today))
        assertTrue(!book(today to JournalTag.TRAVEL).unwellRecently(today))
    }

    @Test
    fun `the coach does not scold a week that was excused`() {
        val (_, progress) = plannedProgress()
        val last = progress.weeks.last { (it.state == WeekState.DONE || it.state == WeekState.BEHIND) && it.week.volumeKm > 0 }
        assertNotNull(OfflineCoach.review(progress = progress).lookBack.firstOrNull { it is CoachNote.Plan })
        val quiet = OfflineCoach.review(progress = progress, excusedWeeks = setOf(last.week.number))
        assertTrue(quiet.lookBack.none { it is CoachNote.Plan }, "no verdict for an excused week")
    }
}
