package nl.tufein.openconnect.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** F2/F1: the coach without an AI is a table of rules, so these tests are tables too. */
class OfflineCoachTest {
    private val config = PlanConfig(PlanGoal.TEN_K, runsPerWeek = 3, weeks = 8, start = "2026-11-02", baselineKm = 30.0)
    private val plan = TrainingPlans.build(config)

    /** The real plan seen from the middle of week 4: weeks 1-3 are over, week 4 is current, the rest upcoming. */
    private fun progress(vararg doneShare: Double): PlanProgress {
        val today = plan.weeks[3].start.plusDays(2)
        val base = TrainingPlans.progress(plan, emptyList(), today)
        val weeks = base.weeks.mapIndexed { i, w ->
            if (i < doneShare.size) {
                val km = w.week.volumeKm * doneShare[i]
                // The plan's own rule: 80 percent of the planned distance is done.
                w.copy(doneKm = km, state = if (doneShare[i] >= 0.8) WeekState.DONE else WeekState.BEHIND)
            } else {
                w
            }
        }
        return base.copy(weeks = weeks)
    }

    private fun plan(share: Double) = OfflineCoach.lastFinishedWeek(progress(1.0, 1.0, share))

    @Test
    fun aFinishedWeekIsJudgedByThePlansOwnRule() {
        assertEquals(PlanVerdict.AHEAD, plan(1.25)?.verdict)
        assertEquals(PlanVerdict.AHEAD, plan(1.10)?.verdict) // the edge counts as ahead
        assertEquals(PlanVerdict.ON_PLAN, plan(1.09)?.verdict)
        assertEquals(PlanVerdict.ON_PLAN, plan(0.80)?.verdict) // 80 percent is "done" in the plan
        assertEquals(PlanVerdict.SLIGHTLY_BEHIND, plan(0.79)?.verdict)
        assertEquals(PlanVerdict.SLIGHTLY_BEHIND, plan(0.50)?.verdict)
        assertEquals(PlanVerdict.FAR_BEHIND, plan(0.49)?.verdict)
        assertEquals(PlanVerdict.FAR_BEHIND, plan(0.0)?.verdict)
    }

    @Test
    fun theNoteCarriesTheNumbersThatItsSourceLineShows() {
        val note = plan(0.6)!!
        assertEquals(3, note.week)
        assertEquals(plan.weeks[2].volumeKm, note.plannedKm, 1e-9)
        assertEquals(plan.weeks[2].volumeKm * 0.6, note.actualKm, 1e-9)
    }

    @Test
    fun theLatestFinishedWeekIsTheOneThatCounts() {
        val note = OfflineCoach.lastFinishedWeek(progress(1.0, 0.3, 0.9))
        assertEquals(3, note?.week)
        assertEquals(PlanVerdict.ON_PLAN, note?.verdict)
    }

    @Test
    fun withoutAPlanThereIsNothingToSay() {
        assertNull(OfflineCoach.lastFinishedWeek(null))
    }

    @Test
    fun aWeekWithNoRunsAtAllIsFarBehindNotMissing() {
        // Nothing run in weeks 1 to 3 is an answer too: the coach says so rather than staying quiet.
        val note = OfflineCoach.lastFinishedWeek(progress())
        assertEquals(PlanVerdict.FAR_BEHIND, note?.verdict)
        assertEquals(3, note?.week)
    }

    @Test
    fun aPlanThatHasNotStartedHasNoFinishedWeek() {
        val early = TrainingPlans.progress(plan, emptyList(), LocalDate.parse("2026-10-20"))
        assertTrue(early.notStarted)
        assertNull(OfflineCoach.lastFinishedWeek(early))
    }

    @Test
    fun noNumbersMeansNoNotes() {
        val notes = OfflineCoach.review()
        assertTrue(notes.isEmpty)
        assertEquals(emptyList(), notes.all)
    }

    @Test
    fun aNoteExistsOnlyWhenItsNumberDoes() {
        val ramp = RampRate(ratio = 1.6, weekLoad = 480.0, usualWeekLoad = 300.0, level = RampLevel.SPIKE)
        val notes = OfflineCoach.review(ramp = ramp)
        assertEquals(listOf<CoachNote>(CoachNote.Ramp(RampLevel.SPIKE, 1.6)), notes.lookBack)
        assertEquals(emptyList(), notes.today)

        val advice = TodayAdvice(AdviceLevel.EASY, AdviceLimit.READINESS)
        val today = OfflineCoach.review(advice = advice)
        assertEquals(listOf<CoachNote>(CoachNote.Advice(AdviceLevel.EASY, AdviceLimit.READINESS)), today.today)
        assertEquals(emptyList(), today.lookBack)
    }

    @Test
    fun theOrderIsFixedAWarningFromYourBodyComesFirst() {
        val everything = OfflineCoach.review(
            progress = progress(1.0, 1.0, 0.9),
            goals = WeeklyGoalProgress(GoalProgress(150, 160.0), GoalProgress(20, 12.0), GoalProgress(3, 3.0)),
            load = TrainingLoad(emptyList(), acute = 300.0, chronicWeekly = 250.0, ratio = 1.2, status = LoadStatus.HEAVY),
            ramp = RampRate(1.2, 300.0, 250.0, RampLevel.STEADY),
            advice = TodayAdvice(AdviceLevel.NORMAL, AdviceLimit.NONE),
            status = TrainingStatus(TrainingState.PRODUCTIVE, LoadStatus.HEAVY, 1.2, Vo2Trend.UP, 1.5),
            warning = BodyWarning(WarningLevel.MILD, 2, 4.0, null),
        )
        assertEquals(
            listOf(NoteSource.PLAN, NoteSource.GOALS, NoteSource.LOAD, NoteSource.RAMP),
            everything.lookBack.map { it.source },
        )
        assertEquals(listOf(NoteSource.WARNING, NoteSource.ADVICE, NoteSource.STATUS), everything.today.map { it.source })
        assertEquals(2, (everything.lookBack[1] as CoachNote.Goals).reached) // intensity and activities reached, distance not
        assertEquals(3, (everything.lookBack[1] as CoachNote.Goals).total)
    }

    @Test
    fun everyNoteNamesItsSourceAndKnowsWhenToBeCareful() {
        val rows: List<Triple<CoachNote, NoteSource, Boolean>> = listOf(
            Triple(CoachNote.Plan(3, 30.0, 10.0, PlanVerdict.FAR_BEHIND), NoteSource.PLAN, true),
            Triple(CoachNote.Plan(3, 30.0, 20.0, PlanVerdict.SLIGHTLY_BEHIND), NoteSource.PLAN, false),
            Triple(CoachNote.Plan(3, 30.0, 33.0, PlanVerdict.AHEAD), NoteSource.PLAN, false),
            Triple(CoachNote.Goals(1, 3), NoteSource.GOALS, false),
            Triple(CoachNote.Load(LoadStatus.OVERREACHING, 1.6), NoteSource.LOAD, true),
            Triple(CoachNote.Load(LoadStatus.HEAVY, 1.3), NoteSource.LOAD, false),
            Triple(CoachNote.Ramp(RampLevel.SPIKE, 1.6), NoteSource.RAMP, true),
            Triple(CoachNote.Ramp(RampLevel.HIGH, 1.35), NoteSource.RAMP, false),
            Triple(CoachNote.Advice(AdviceLevel.REST, AdviceLimit.BOTH), NoteSource.ADVICE, true),
            Triple(CoachNote.Advice(AdviceLevel.EASY, AdviceLimit.FORM), NoteSource.ADVICE, true),
            Triple(CoachNote.Advice(AdviceLevel.NORMAL, AdviceLimit.NONE), NoteSource.ADVICE, false),
            Triple(CoachNote.Advice(AdviceLevel.PUSH, AdviceLimit.NONE), NoteSource.ADVICE, false),
            Triple(CoachNote.Status(TrainingState.OVERREACHING, 1.6, null), NoteSource.STATUS, true),
            Triple(CoachNote.Status(TrainingState.UNPRODUCTIVE, 1.0, -1.2), NoteSource.STATUS, true),
            Triple(CoachNote.Status(TrainingState.PRODUCTIVE, 1.1, 1.5), NoteSource.STATUS, false),
            Triple(CoachNote.Warning(WarningLevel.MILD, 2), NoteSource.WARNING, true),
            Triple(CoachNote.Warning(WarningLevel.STRONG, 3), NoteSource.WARNING, true),
        )
        for ((note, source, careful) in rows) {
            assertEquals(source, note.source, "$note")
            assertEquals(careful, note.careful, "$note")
        }
        // Every kind of source is used by at least one kind of note: none is left over.
        assertEquals(NoteSource.values().toSet(), rows.map { it.second }.toSet())
    }

    @Test
    fun theWordingNeverClaimsMoreThanTheNumbersAllow() {
        // The review holds only what was passed in: with just a load, there is no plan note, no goal note, no advice.
        val load = TrainingLoad(emptyList(), 100.0, 200.0, 0.5, LoadStatus.LIGHT)
        val notes = OfflineCoach.review(load = load)
        assertEquals(1, notes.all.size)
        assertFalse(notes.all.any { it is CoachNote.Plan || it is CoachNote.Advice })
    }
}
