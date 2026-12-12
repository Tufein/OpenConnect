package nl.tufein.openconnect.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * F8: the frozen coach corpus. Nine fixed week scenarios, each with its full expected [CoachNote] lists, so a
 * rule change in [OfflineCoach.review] shows up as a scenario that stops matching. The scenarios and their
 * pinned notes are described in `docs/COACH-CONTRACT.md` (Proefcorpus F8); the ids are frozen by the Python pin
 * in `tests/unit/test_coach_contract.py` (doc ids == ids here == the frozen set there), so adding a scenario
 * is a deliberate change in all three places. AI answers are outside this corpus: `CoachService`/`coachFacts`
 * are an input contract (F9 is later work), and no live keys are involved here.
 *
 * The expected `Plan` kilometres use the same expression as the progress builder below
 * (`volumeKm * share`), so the full-list data-class equality in the runner is exact; the 1e-9 field tolerance
 * lives only in [assertNoteEquals], whose exhaustive `when` over the sealed [CoachNote] also fails to compile
 * if a new subtype appears (the precedent of `CoachContractTest`).
 */
class OfflineCoachCorpusTest {
    private val config = PlanConfig(PlanGoal.TEN_K, runsPerWeek = 3, weeks = 8, start = "2026-11-02", baselineKm = 30.0)
    private val trainingPlan = TrainingPlans.build(config)

    /** Planned kilometres of week 3, the last finished week in every scenario below. */
    private val plannedKmWeek3 = trainingPlan.weeks[2].volumeKm

    // The progress builder is copied from CoachContractTest.progress (there lines 18-31, the fixture pattern of
    // OfflineCoachTest): the real plan seen from the middle of week 4, weeks 1-3 overwritten by done-share.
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

    /** The expected Plan note for week 3 at [share] of the plan, with the builder's own kilometre expression. */
    private fun expectedPlan(share: Double, verdict: PlanVerdict): CoachNote.Plan =
        CoachNote.Plan(week = 3, plannedKm = plannedKmWeek3, actualKm = plannedKmWeek3 * share, verdict = verdict)

    /** One frozen scenario: the inputs of [OfflineCoach.review] and the exact notes they must produce. */
    private data class Scenario(
        val id: String,
        val progress: PlanProgress? = null,
        val goals: WeeklyGoalProgress? = null,
        val load: TrainingLoad? = null,
        val ramp: RampRate? = null,
        val advice: TodayAdvice? = null,
        val status: TrainingStatus? = null,
        val warning: BodyWarning? = null,
        val excusedWeeks: Set<Int> = emptySet(),
        val expectedLookBack: List<CoachNote>,
        val expectedToday: List<CoachNote>,
    )

    private fun scenarios(): List<Scenario> {
        // The moderate base every scenario starts from unless its story says otherwise: all three goals reached,
        // a heavy (not overreaching) load, a steady ramp, normal advice, a productive status and a mild warning.
        val goalsInput = WeeklyGoalProgress(GoalProgress(150, 160.0), GoalProgress(20, 25.0), GoalProgress(3, 3.0))
        val goalsNote = CoachNote.Goals(reached = 3, total = 3)
        val loadInput = TrainingLoad(emptyList(), acute = 300.0, chronicWeekly = 250.0, ratio = 1.2, status = LoadStatus.HEAVY)
        val loadNote = CoachNote.Load(status = LoadStatus.HEAVY, ratio = 1.2)
        val rampInput = RampRate(1.2, 300.0, 250.0, RampLevel.STEADY)
        val rampNote = CoachNote.Ramp(level = RampLevel.STEADY, ratio = 1.2)
        val adviceInput = TodayAdvice(AdviceLevel.NORMAL, AdviceLimit.NONE)
        val adviceNote = CoachNote.Advice(level = AdviceLevel.NORMAL, limitedBy = AdviceLimit.NONE)
        val statusInput = TrainingStatus(TrainingState.PRODUCTIVE, LoadStatus.HEAVY, 1.2, Vo2Trend.UP, 1.5)
        val statusNote = CoachNote.Status(state = TrainingState.PRODUCTIVE, loadRatio = 1.2, vo2Change = 1.5)
        val warningInput = BodyWarning(WarningLevel.MILD, 2, 4.0, null)
        val warningNote = CoachNote.Warning(level = WarningLevel.MILD, days = 2)
        val todayModerate = listOf<CoachNote>(warningNote, adviceNote, statusNote)

        return listOf(
            // The base week: on plan, everything present and moderate, all seven notes.
            Scenario(
                id = "steady-base-week",
                progress = progress(1.0, 1.0, 1.0),
                goals = goalsInput,
                load = loadInput,
                ramp = rampInput,
                advice = adviceInput,
                status = statusInput,
                warning = warningInput,
                expectedLookBack = listOf(expectedPlan(1.0, PlanVerdict.ON_PLAN), goalsNote, loadNote, rampNote),
                expectedToday = todayModerate,
            ),
            // Ill in the last finished week: it is excused, so no Plan verdict at all. Crucially there is no
            // fallback to week 2 (which finished on plan): excused suppresses the Plan note, it does not rewind.
            // The rest of the notes stay exactly as in the base week.
            Scenario(
                id = "ill-week-excused",
                progress = progress(1.0, 1.0, 0.3),
                goals = goalsInput,
                load = loadInput,
                ramp = rampInput,
                advice = adviceInput,
                status = statusInput,
                warning = warningInput,
                excusedWeeks = setOf(3),
                expectedLookBack = listOf(goalsNote, loadNote, rampNote),
                expectedToday = todayModerate,
            ),
            // Nothing of the plan run at all: far behind, and the one Plan verdict that is careful.
            Scenario(
                id = "missed-week-far-behind",
                progress = progress(1.0, 1.0, 0.0),
                goals = goalsInput,
                load = loadInput,
                ramp = rampInput,
                advice = adviceInput,
                status = statusInput,
                warning = warningInput,
                expectedLookBack = listOf(expectedPlan(0.0, PlanVerdict.FAR_BEHIND), goalsNote, loadNote, rampNote),
                expectedToday = todayModerate,
            ),
            // 60 percent of the plan: slightly behind, and explicitly not careful.
            Scenario(
                id = "slightly-behind-not-careful",
                progress = progress(1.0, 1.0, 0.6),
                goals = goalsInput,
                load = loadInput,
                ramp = rampInput,
                advice = adviceInput,
                status = statusInput,
                warning = warningInput,
                expectedLookBack = listOf(expectedPlan(0.6, PlanVerdict.SLIGHTLY_BEHIND), goalsNote, loadNote, rampNote),
                expectedToday = todayModerate,
            ),
            // 125 percent of the plan and a push day: ahead, with the one advice level that is never careful.
            Scenario(
                id = "ahead-and-push",
                progress = progress(1.0, 1.0, 1.25),
                goals = goalsInput,
                load = loadInput,
                ramp = rampInput,
                advice = TodayAdvice(AdviceLevel.PUSH, AdviceLimit.NONE),
                status = statusInput,
                warning = warningInput,
                expectedLookBack = listOf(expectedPlan(1.25, PlanVerdict.AHEAD), goalsNote, loadNote, rampNote),
                expectedToday = listOf(
                    warningNote,
                    CoachNote.Advice(level = AdviceLevel.PUSH, limitedBy = AdviceLimit.NONE),
                    statusNote,
                ),
            ),
            // Marked ill today: rest, limited by illness, and careful.
            Scenario(
                id = "ill-today-rest",
                progress = progress(1.0, 1.0, 1.0),
                goals = goalsInput,
                load = loadInput,
                ramp = rampInput,
                advice = TodayAdvice(AdviceLevel.REST, AdviceLimit.ILLNESS),
                status = statusInput,
                warning = warningInput,
                expectedLookBack = listOf(expectedPlan(1.0, PlanVerdict.ON_PLAN), goalsNote, loadNote, rampNote),
                expectedToday = listOf(
                    warningNote,
                    CoachNote.Advice(level = AdviceLevel.REST, limitedBy = AdviceLimit.ILLNESS),
                    statusNote,
                ),
            ),
            // Race-week taper: a light load and a steady (slightly lower) ramp. There is no race note to pin:
            // review() takes no race input, so a taper week can only show up as these ordinary numbers, and the
            // exhaustive when in assertNoteEquals is what keeps a future race subtype from slipping in unnoticed.
            Scenario(
                id = "race-week-taper",
                progress = progress(1.0, 1.0, 1.0),
                goals = goalsInput,
                load = TrainingLoad(emptyList(), acute = 150.0, chronicWeekly = 250.0, ratio = 0.6, status = LoadStatus.LIGHT),
                ramp = RampRate(0.9, 225.0, 250.0, RampLevel.STEADY),
                advice = adviceInput,
                status = TrainingStatus(TrainingState.RECOVERY, LoadStatus.LIGHT, 0.6, Vo2Trend.FLAT, -0.3),
                expectedLookBack = listOf(
                    expectedPlan(1.0, PlanVerdict.ON_PLAN),
                    goalsNote,
                    CoachNote.Load(status = LoadStatus.LIGHT, ratio = 0.6),
                    CoachNote.Ramp(level = RampLevel.STEADY, ratio = 0.9),
                ),
                expectedToday = listOf(
                    adviceNote,
                    CoachNote.Status(state = TrainingState.RECOVERY, loadRatio = 0.6, vo2Change = -0.3),
                ),
            ),
            // The body warning comes first today, ahead of an easy day and an unproductive trend. The spiked
            // load and ramp behind it are also the corpus's careful LOAD and RAMP notes.
            Scenario(
                id = "body-warning-first",
                progress = progress(1.0, 1.0, 1.0),
                goals = goalsInput,
                load = TrainingLoad(emptyList(), acute = 412.5, chronicWeekly = 250.0, ratio = 1.65, status = LoadStatus.OVERREACHING),
                ramp = RampRate(1.65, 412.5, 250.0, RampLevel.SPIKE),
                advice = TodayAdvice(AdviceLevel.EASY, AdviceLimit.READINESS),
                status = TrainingStatus(TrainingState.UNPRODUCTIVE, LoadStatus.OVERREACHING, 1.65, Vo2Trend.DOWN, -1.2),
                warning = BodyWarning(WarningLevel.STRONG, 3, 6.0, 25.0),
                expectedLookBack = listOf(
                    expectedPlan(1.0, PlanVerdict.ON_PLAN),
                    goalsNote,
                    CoachNote.Load(status = LoadStatus.OVERREACHING, ratio = 1.65),
                    CoachNote.Ramp(level = RampLevel.SPIKE, ratio = 1.65),
                ),
                expectedToday = listOf(
                    CoachNote.Warning(level = WarningLevel.STRONG, days = 3),
                    CoachNote.Advice(level = AdviceLevel.EASY, limitedBy = AdviceLimit.READINESS),
                    CoachNote.Status(state = TrainingState.UNPRODUCTIVE, loadRatio = 1.65, vo2Change = -1.2),
                ),
            ),
            // The baseline: no numbers at all, so no notes at all.
            Scenario(
                id = "empty-input",
                expectedLookBack = emptyList(),
                expectedToday = emptyList(),
            ),
        )
    }

    /**
     * Field-by-field note equality with a 1e-9 tolerance on the Double fields, the only place tolerance is used.
     * The `when` is exhaustive over the sealed [CoachNote] and has no `else`: a new subtype does not compile.
     */
    private fun assertNoteEquals(expected: CoachNote, actual: CoachNote, scenarioId: String) {
        assertEquals(expected.source, actual.source, "$scenarioId: source of $actual")
        assertEquals(expected.careful, actual.careful, "$scenarioId: careful of $actual")
        when (expected) {
            is CoachNote.Plan -> {
                assertTrue(actual is CoachNote.Plan, "$scenarioId: expected a Plan note but got $actual")
                assertEquals(expected.week, actual.week, "$scenarioId: Plan.week")
                assertEquals(expected.plannedKm, actual.plannedKm, 1e-9)
                assertEquals(expected.actualKm, actual.actualKm, 1e-9)
                assertEquals(expected.verdict, actual.verdict, "$scenarioId: Plan.verdict")
            }
            is CoachNote.Goals -> {
                assertTrue(actual is CoachNote.Goals, "$scenarioId: expected a Goals note but got $actual")
                assertEquals(expected.reached, actual.reached, "$scenarioId: Goals.reached")
                assertEquals(expected.total, actual.total, "$scenarioId: Goals.total")
            }
            is CoachNote.Load -> {
                assertTrue(actual is CoachNote.Load, "$scenarioId: expected a Load note but got $actual")
                assertEquals(expected.status, actual.status, "$scenarioId: Load.status")
                assertEquals(expected.ratio, actual.ratio, 1e-9)
            }
            is CoachNote.Ramp -> {
                assertTrue(actual is CoachNote.Ramp, "$scenarioId: expected a Ramp note but got $actual")
                assertEquals(expected.level, actual.level, "$scenarioId: Ramp.level")
                assertEquals(expected.ratio, actual.ratio, 1e-9)
            }
            is CoachNote.Advice -> {
                assertTrue(actual is CoachNote.Advice, "$scenarioId: expected an Advice note but got $actual")
                assertEquals(expected.level, actual.level, "$scenarioId: Advice.level")
                assertEquals(expected.limitedBy, actual.limitedBy, "$scenarioId: Advice.limitedBy")
            }
            is CoachNote.Status -> {
                assertTrue(actual is CoachNote.Status, "$scenarioId: expected a Status note but got $actual")
                assertEquals(expected.state, actual.state, "$scenarioId: Status.state")
                assertEquals(expected.loadRatio, actual.loadRatio, 1e-9)
                val expectedChange = expected.vo2Change
                val actualChange = actual.vo2Change
                if (expectedChange == null || actualChange == null) {
                    assertEquals(expectedChange, actualChange, "$scenarioId: Status.vo2Change")
                } else {
                    assertEquals(expectedChange, actualChange, 1e-9)
                }
            }
            is CoachNote.Warning -> {
                assertTrue(actual is CoachNote.Warning, "$scenarioId: expected a Warning note but got $actual")
                assertEquals(expected.level, actual.level, "$scenarioId: Warning.level")
                assertEquals(expected.days, actual.days, "$scenarioId: Warning.days")
            }
        }
    }

    @Test
    fun everyScenarioProducesItsPinnedNotes() {
        for (scenario in scenarios()) {
            val actual = OfflineCoach.review(
                progress = scenario.progress,
                goals = scenario.goals,
                load = scenario.load,
                ramp = scenario.ramp,
                advice = scenario.advice,
                status = scenario.status,
                warning = scenario.warning,
                excusedWeeks = scenario.excusedWeeks,
            )
            // The full lists, in order: data-class equality pins every field (and with it, through the subtypes,
            // the careful flag); assertNoteEquals then re-checks field by field with its 1e-9 tolerance.
            assertEquals(scenario.expectedLookBack, actual.lookBack, "${scenario.id}: lookBack")
            assertEquals(scenario.expectedToday, actual.today, "${scenario.id}: today")
            assertEquals(scenario.expectedLookBack.size, actual.lookBack.size, "${scenario.id}: lookBack size")
            assertEquals(scenario.expectedToday.size, actual.today.size, "${scenario.id}: today size")
            for ((expected, note) in scenario.expectedLookBack.zip(actual.lookBack)) {
                assertNoteEquals(expected, note, scenario.id)
            }
            for ((expected, note) in scenario.expectedToday.zip(actual.today)) {
                assertNoteEquals(expected, note, scenario.id)
            }
        }
    }

    @Test
    fun scenarioIdsAreUnique() {
        val ids = scenarios().map { it.id }
        assertEquals(ids.size, ids.toSet().size, "docs/COACH-CONTRACT.md Proefcorpus (F8): scenario ids must be unique: $ids")
    }

    @Test
    fun theCorpusCoversEverySourceAndCarefulCombination() {
        val expected = scenarios().flatMap { it.expectedLookBack + it.expectedToday }
        assertEquals(
            NoteSource.entries.toSet(),
            expected.map { it.source }.toSet(),
            "docs/COACH-CONTRACT.md Proefcorpus (F8): the expected notes must cover every NoteSource",
        )
        val carefulBySource = expected.groupBy({ it.source }, { it.careful }).mapValues { it.value.toSet() }
        // Where the subtype allows both, the corpus must show a careful and a not-careful note.
        for (source in listOf(NoteSource.PLAN, NoteSource.LOAD, NoteSource.RAMP, NoteSource.ADVICE, NoteSource.STATUS)) {
            assertEquals(
                setOf(true, false),
                carefulBySource[source],
                "docs/COACH-CONTRACT.md Proefcorpus (F8): $source must appear careful and not careful",
            )
        }
        // The two exceptions fixed by the subtypes themselves, pinned as they are.
        assertEquals(setOf(false), carefulBySource.getValue(NoteSource.GOALS), "docs/COACH-CONTRACT.md: GOALS is always not careful")
        assertEquals(setOf(true), carefulBySource.getValue(NoteSource.WARNING), "docs/COACH-CONTRACT.md: WARNING is always careful")
    }
}
