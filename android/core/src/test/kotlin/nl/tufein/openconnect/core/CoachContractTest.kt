package nl.tufein.openconnect.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * F7: the coach contract of `docs/COACH-CONTRACT.md`, pinned in code. Every offline note has exactly one source
 * ([NoteSource]/[CoachNote.source], fixed per subtype in production code) and every window lives in an upstream
 * calculator, never on the note itself. These tests pin both: a new subtype, a moved source or a changed upstream
 * window must fail here first, and the failure messages point at the contract document.
 */
class CoachContractTest {
    private val config = PlanConfig(PlanGoal.TEN_K, runsPerWeek = 3, weeks = 8, start = "2026-11-02", baselineKm = 30.0)
    private val trainingPlan = TrainingPlans.build(config)

    /** The real plan seen from the middle of week 4 (the fixture pattern of [OfflineCoachTest]). */
    private fun progress(vararg doneShare: Double): PlanProgress {
        val today = trainingPlan.weeks[3].start.plusDays(2)
        val base = TrainingPlans.progress(trainingPlan, emptyList(), today)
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

    /** One minimal note per subtype: the contract rows of `docs/COACH-CONTRACT.md`. */
    private fun contractRows(): Map<NoteSource, CoachNote> = mapOf(
        NoteSource.PLAN to CoachNote.Plan(week = 1, plannedKm = 10.0, actualKm = 10.0, verdict = PlanVerdict.ON_PLAN),
        NoteSource.GOALS to CoachNote.Goals(reached = 0, total = 3),
        NoteSource.LOAD to CoachNote.Load(status = LoadStatus.STEADY, ratio = 1.0),
        NoteSource.RAMP to CoachNote.Ramp(level = RampLevel.STEADY, ratio = 1.0),
        NoteSource.ADVICE to CoachNote.Advice(level = AdviceLevel.NORMAL, limitedBy = AdviceLimit.NONE),
        NoteSource.STATUS to CoachNote.Status(state = TrainingState.PRODUCTIVE, loadRatio = 1.0, vo2Change = null),
        NoteSource.WARNING to CoachNote.Warning(level = WarningLevel.MILD, days = 2),
    )

    /**
     * The upstream window of every note kind, as a label. This `when` is exhaustive over the sealed [CoachNote]
     * and has no `else`: an eighth subtype is a compile error here, which is exactly the sentinel the contract
     * wants (see `docs/COACH-CONTRACT.md`). The window itself stays with the calculators named per row.
     */
    private fun windowOf(note: CoachNote): String = when (note) {
        is CoachNote.Plan -> "last finished plan week (excused weeks excluded)"
        is CoachNote.Goals -> "this week, count out of 3"
        is CoachNote.Load ->
            "last 7 days / average week of the last 28 days, at least ${TrainingLoadCalculator.MIN_HISTORY_DAYS} days of history"
        is CoachNote.Ramp ->
            "last 7 days / average of the previous ${RampRateCalculator.WEEKS_BEFORE} weeks, " +
                "at least ${RampRateCalculator.MIN_HISTORY_DAYS} days of history"
        is CoachNote.Advice ->
            "today; readiness on a ${ReadinessCalculator.BASELINE_DAYS}-day baseline (at least " +
                "${ReadinessCalculator.MIN_BASELINE_DAYS} days), form over ${FormCalculator.FITNESS_DAYS} days " +
                "(fitness) and ${FormCalculator.FATIGUE_DAYS} days (fatigue)"
        is CoachNote.Status ->
            "load as LOAD plus VO2max trend over the last ${Vo2Max.WINDOW_DAYS / 7} weeks " +
                "(${Vo2Max.WINDOW_DAYS} days), at least ${TrainingStatusCalculator.MIN_ESTIMATES} estimates"
        is CoachNote.Warning ->
            "last up to ${EarlyWarning.RECENT_DAYS} days against the ${EarlyWarning.BASELINE_DAYS} days before, " +
                "at least ${EarlyWarning.MIN_BASELINE} baseline values"
    }

    @Test
    fun everyNoteSourceHasExactlyOneContractRow() {
        val rows = contractRows()
        // One row per source, and no source left over: a new NoteSource without a row fails here.
        assertEquals(
            NoteSource.entries.toSet(),
            rows.keys,
            "docs/COACH-CONTRACT.md: every NoteSource must have exactly one contract row",
        )
        assertEquals(rows.size, rows.values.distinct().size, "docs/COACH-CONTRACT.md: one note kind per source (injectivity)")
        assertEquals(
            rows.size,
            rows.values.map { it::class }.toSet().size,
            "docs/COACH-CONTRACT.md: one note subtype per source (injectivity)",
        )
        for ((source, note) in rows) {
            assertEquals(
                source,
                note.source,
                "docs/COACH-CONTRACT.md: $note must report its own row ($source) as its source",
            )
        }
        assertTrue(rows.values.toSet().size == NoteSource.entries.size)
    }

    @Test
    fun theWindowOfEveryNoteKindIsPinnedByItsUpstreamConstants() {
        // The constants are the window: change one and this contract is wrong until the doc changes with it.
        assertEquals(14, TrainingLoadCalculator.MIN_HISTORY_DAYS, "docs/COACH-CONTRACT.md LOAD: at least 14 days of history")
        assertEquals(4, RampRateCalculator.WEEKS_BEFORE, "docs/COACH-CONTRACT.md RAMP: average of the previous 4 weeks")
        assertEquals(35, RampRateCalculator.MIN_HISTORY_DAYS, "docs/COACH-CONTRACT.md RAMP: at least 35 days of history")
        assertEquals(28, EarlyWarning.BASELINE_DAYS, "docs/COACH-CONTRACT.md WARNING: 28-day baseline before the recent days")
        assertEquals(3, EarlyWarning.RECENT_DAYS, "docs/COACH-CONTRACT.md WARNING: last up to 3 days")
        assertEquals(7, EarlyWarning.MIN_BASELINE, "docs/COACH-CONTRACT.md WARNING: at least 7 baseline values")
        assertEquals(28, ReadinessCalculator.BASELINE_DAYS, "docs/COACH-CONTRACT.md ADVICE: readiness on a 28-day baseline")
        assertEquals(5, ReadinessCalculator.MIN_BASELINE_DAYS, "docs/COACH-CONTRACT.md ADVICE: at least 5 baseline days")
        assertEquals(42, FormCalculator.FITNESS_DAYS, "docs/COACH-CONTRACT.md ADVICE: form fitness over 42 days")
        assertEquals(7, FormCalculator.FATIGUE_DAYS, "docs/COACH-CONTRACT.md ADVICE: form fatigue over 7 days")
        assertEquals(4, TrainingStatusCalculator.MIN_ESTIMATES, "docs/COACH-CONTRACT.md STATUS: trend needs at least 4 estimates")
        assertEquals(56, Vo2Max.WINDOW_DAYS, "docs/COACH-CONTRACT.md STATUS: VO2max trend over the last 8 weeks (56 days)")
        assertEquals(2, Vo2Max.MIN_ESTIMATES, "docs/COACH-CONTRACT.md STATUS: a VO2max summary needs at least 2 estimates")

        val expectedWindow = mapOf(
            NoteSource.PLAN to "last finished plan week (excused weeks excluded)",
            NoteSource.GOALS to "this week, count out of 3",
            NoteSource.LOAD to "last 7 days / average week of the last 28 days, at least 14 days of history",
            NoteSource.RAMP to "last 7 days / average of the previous 4 weeks, at least 35 days of history",
            NoteSource.ADVICE to
                "today; readiness on a 28-day baseline (at least 5 days), form over 42 days (fitness) and 7 days (fatigue)",
            NoteSource.STATUS to "load as LOAD plus VO2max trend over the last 8 weeks (56 days), at least 4 estimates",
            NoteSource.WARNING to "last up to 3 days against the 28 days before, at least 7 baseline values",
        )
        for ((source, note) in contractRows()) {
            assertEquals(
                expectedWindow[source],
                windowOf(note),
                "docs/COACH-CONTRACT.md $source: the window label must match the contract row",
            )
        }
    }

    @Test
    fun notesCarryTheNumbersTheirContractRowPromises() {
        val plannedKm = trainingPlan.weeks[2].volumeKm
        val notes = OfflineCoach.review(
            progress = progress(1.0, 1.0, 1.0),
            goals = WeeklyGoalProgress(GoalProgress(150, 160.0), GoalProgress(20, 12.0), GoalProgress(3, 3.0)),
            load = TrainingLoad(emptyList(), acute = 300.0, chronicWeekly = 250.0, ratio = 1.2, status = LoadStatus.HEAVY),
            ramp = RampRate(1.45, 362.5, 250.0, RampLevel.HIGH),
            advice = TodayAdvice(AdviceLevel.NORMAL, AdviceLimit.NONE),
            status = TrainingStatus(TrainingState.PRODUCTIVE, LoadStatus.HEAVY, 1.44, Vo2Trend.UP, 1.5),
            warning = BodyWarning(WarningLevel.MILD, 2, 4.0, null),
        )
        val bySource = notes.all.associateBy { it.source }
        assertEquals(NoteSource.entries.toSet(), bySource.keys)

        val plan = bySource.getValue(NoteSource.PLAN) as CoachNote.Plan
        assertEquals(3, plan.week)
        assertEquals(plannedKm, plan.plannedKm, 1e-9)
        assertEquals(plannedKm, plan.actualKm, 1e-9)

        val goals = bySource.getValue(NoteSource.GOALS) as CoachNote.Goals
        assertEquals(2, goals.reached)
        assertEquals(3, goals.total)

        assertEquals(1.2, (bySource.getValue(NoteSource.LOAD) as CoachNote.Load).ratio, 1e-9)
        assertEquals(1.45, (bySource.getValue(NoteSource.RAMP) as CoachNote.Ramp).ratio, 1e-9)

        val status = bySource.getValue(NoteSource.STATUS) as CoachNote.Status
        assertEquals(1.44, status.loadRatio, 1e-9)
        assertEquals(1.5, status.vo2Change)

        assertEquals(2, (bySource.getValue(NoteSource.WARNING) as CoachNote.Warning).days)
    }
}
