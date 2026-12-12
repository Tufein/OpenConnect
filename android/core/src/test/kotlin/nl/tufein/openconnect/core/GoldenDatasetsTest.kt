package nl.tufein.openconnect.core

import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * N2 golden datasets: for each core analysis (see docs/GOLDEN-DATASETS.md) one normal case and one
 * boundary/null case with the exact field values of the ANALYSIS-CONTRACT.md row pinned. Every expected
 * value is taken from, or hand-derived from, the existing per-calculator test (named in the comment
 * above each case). Fixed today for the whole file; activities always start at 08:00 UTC.
 *
 * Tolerances: counts, dates and enums exact; km/hours/bpm/ms and ratios 1e-9; form convergence
 * points 1e-6; vo2max.current and its estimates 0.01; season-plan weeks exact.
 */
private val GOLDEN_TODAY: LocalDate = LocalDate.parse("2026-06-30")

/** The frozen N2 core set: exactly the ids with a `golden-id:` marker below (17). */
private val GOLDEN_IDS = listOf(
    "readiness",
    "training-load",
    "ramp-rate",
    "form",
    "today-advice",
    "training-status",
    "vo2max",
    "race-shape",
    "chart-insight",
    "early-warning",
    "monotony-strain",
    "sleep-need",
    "sleep-consistency",
    "resting-hr-trend",
    "hrv-status",
    "step-goal-week",
    "season-plan",
)

class GoldenDatasetsTest {
    private val today = GOLDEN_TODAY

    // ---- helpers mirroring the existing per-calculator tests ----

    /** GoalsAndLoadTest.run: an activity [minutes] long, [daysAgo] days before today at 08:00 UTC. */
    private fun loadRun(daysAgo: Long, minutes: Int, avgHr: Int? = null) = Activity(
        id = "golden-load-$daysAgo-$minutes-${avgHr ?: 0}",
        startTime = today.minusDays(daysAgo).atTime(8, 0).toInstant(ZoneOffset.UTC),
        durationS = minutes * 60.0,
        distanceM = minutes * 150.0,
        avgHr = avgHr,
    )

    /** RampRateTest/RecoveryTest.session: no heart rate, so a load of [load] takes load/2 minutes. */
    private fun loadSession(daysAgo: Long, load: Int, id: String = "golden-session-$daysAgo-$load") = Activity(
        id = id,
        startTime = today.minusDays(daysAgo).atTime(8, 0).toInstant(ZoneOffset.UTC),
        durationS = load / 2.0 * 60,
    )

    /** FormTest.session: one hour without heart rate is a load of 120. */
    private fun formSession(daysAgo: Long, minutes: Int = 60, id: String = "golden-form-$daysAgo-$minutes") = Activity(
        id = id,
        startTime = today.minusDays(daysAgo).atTime(8, 0).toInstant(ZoneOffset.UTC),
        durationS = minutes * 60.0,
    )

    /** Vo2MaxTest.run: 10 km in 60 minutes at 08:00 UTC unless told otherwise. */
    private fun vo2Run(daysAgo: Long, avgHr: Int? = 150) = Activity(
        id = "golden-vo2-$daysAgo-${avgHr ?: 0}",
        sport = Sport.RUNNING,
        startTime = today.minusDays(daysAgo).atTime(8, 0).toInstant(ZoneOffset.UTC),
        durationS = 3600.0,
        distanceM = 10_000.0,
        avgHr = avgHr,
    )

    /** RaceShapeTest.run. */
    private fun raceRun(daysAgo: Long, km: Double) = Activity(
        id = "golden-race-$daysAgo-$km",
        sport = Sport.RUNNING,
        startTime = today.minusDays(daysAgo).atTime(8, 0).toInstant(ZoneOffset.UTC),
        durationS = km * 330,
        distanceM = km * 1000,
    )

    private fun readinessOf(level: ReadinessLevel) = Readiness(
        score = when (level) {
            ReadinessLevel.LOW -> 20
            ReadinessLevel.MODERATE -> 55
            ReadinessLevel.GOOD -> 75
            ReadinessLevel.EXCELLENT -> 90
        },
        level = level,
        components = emptyList(),
    )

    private fun sleepNight(hours: Double, daysAgo: Long = 0) =
        SleepSummary(date = today.minusDays(daysAgo), durationS = (hours * 3600).toInt())

    private fun nightsEndingToday(vararg hours: Double): List<SleepSummary> =
        hours.mapIndexed { i, h -> sleepNight(h, (hours.size - 1 - i).toLong()) }

    // golden-id: readiness
    @Test
    fun `golden readiness - all five signals weighted, missing signals drop out, one signal is null`() {
        // Basis: ReadinessTest.allFiveSignalsAreWeighted (same inputs, today moved to the golden date).
        val history = (1..6).map {
            DailySummary(date = today.minusDays(it.toLong()), hrvMs = 50, restingHr = 52)
        }
        val normal = ReadinessCalculator.compute(
            DailySummary(date = today, bodyBatteryHigh = 90, hrvMs = 60, restingHr = 50, avgStress = 30),
            SleepSummary(date = today, durationS = 7 * 3600, score = 80),
            history,
        )
        assertEquals(
            Readiness(
                score = 87,
                level = ReadinessLevel.EXCELLENT,
                components = listOf(
                    ReadinessComponent(ReadinessPart.SLEEP, 80),
                    ReadinessComponent(ReadinessPart.BODY_BATTERY, 90),
                    ReadinessComponent(ReadinessPart.HRV, 100),
                    ReadinessComponent(ReadinessPart.RESTING_HR, 100),
                    ReadinessComponent(ReadinessPart.STRESS, 63),
                ),
            ),
            normal,
        )

        // Basis: ReadinessTest.missingSignalsDropOutAndTheRestCountForMore — (100*35 + 50*25)/60 = 79.17.
        val sparse = ReadinessCalculator.compute(
            DailySummary(date = today, bodyBatteryHigh = 50),
            SleepSummary(date = today, durationS = 8 * 3600, score = null),
            emptyList(),
        )
        assertEquals(
            Readiness(
                score = 79,
                level = ReadinessLevel.GOOD,
                components = listOf(
                    ReadinessComponent(ReadinessPart.SLEEP, 100),
                    ReadinessComponent(ReadinessPart.BODY_BATTERY, 50),
                ),
            ),
            sparse,
        )

        // Basis: ReadinessTest.oneSignalIsNotEnoughToSayAnything.
        assertNull(
            ReadinessCalculator.compute(
                DailySummary(date = today, bodyBatteryHigh = 80), null, emptyList(),
            ),
        )
        assertNull(ReadinessCalculator.compute(null, null, emptyList()))
    }

    // golden-id: training-load
    @Test
    fun `golden training-load - steady routine weeks acute chronic ratio, too little history null`() {
        // Basis: GoalsAndLoadTest steady routine (14 runs of 40 min at avg HR 140, seen max HR 140,
        // so each run weighs 4x: load 160). Hand-derived week totals: 0, 0, 480, 640, 480, 640.
        val acts = (0 until 28 step 2).map { loadRun(it.toLong(), 40, avgHr = 140) }
        val load = assertNotNull(TrainingLoadCalculator.compute(acts, today))
        val expectedWeeks = listOf(
            today.minusDays(41) to 0.0,
            today.minusDays(34) to 0.0,
            today.minusDays(27) to 480.0,
            today.minusDays(20) to 640.0,
            today.minusDays(13) to 480.0,
            today.minusDays(6) to 640.0,
        )
        assertEquals(expectedWeeks.size, load.weeks.size)
        expectedWeeks.zip(load.weeks).forEach { (expected, actual) ->
            assertEquals(expected.first, actual.first)
            assertEquals(expected.second, actual.second, 1e-9)
        }
        assertEquals(640.0, load.acute, 1e-9)
        assertEquals(560.0, load.chronicWeekly, 1e-9) // 14 x 160 over 28 days, averaged per week
        assertEquals(1.1428571428571428, load.ratio, 1e-9)
        assertEquals(LoadStatus.STEADY, load.status)

        // Basis: GoalsAndLoadTest.tooLittleHistoryGivesNoVerdict.
        assertNull(TrainingLoadCalculator.compute(listOf(loadRun(2, 45), loadRun(1, 30), loadRun(0, 30)), today))
        assertNull(TrainingLoadCalculator.compute(emptyList(), today))
    }

    // golden-id: ramp-rate
    @Test
    fun `golden ramp-rate - steady week and the 0_8 edge, no activities null`() {
        // Basis: RampRateTest.history / theSameLoadAsUsualIsSteady.
        fun history(thisWeek: Int, before: Int) =
            listOf(loadSession(0, thisWeek)) + (1..4).map { loadSession(it * 7L, before) } + loadSession(35, 10)

        val steady = assertNotNull(RampRateCalculator.compute(history(thisWeek = 100, before = 100), today))
        assertEquals(1.0, steady.ratio, 1e-9)
        assertEquals(100.0, steady.weekLoad, 1e-9)
        assertEquals(100.0, steady.usualWeekLoad, 1e-9)
        assertEquals(RampLevel.STEADY, steady.level)

        // Basis: RampRateTest.edges belong to the higher level (80 of 100 is exactly STEADY).
        val edge = assertNotNull(RampRateCalculator.compute(history(thisWeek = 80, before = 100), today))
        assertEquals(0.8, edge.ratio, 1e-9)
        assertEquals(80.0, edge.weekLoad, 1e-9)
        assertEquals(100.0, edge.usualWeekLoad, 1e-9)
        assertEquals(RampLevel.STEADY, edge.level)

        assertNull(RampRateCalculator.compute(emptyList(), today))
    }

    // golden-id: form
    @Test
    fun `golden form - single session decay pinned, tiny fitness has no status, short history null`() {
        // Basis: FormTest.fitnessFollowsThe42DayAverage: one session (load 120) 13 days ago, 14 points.
        // Fitness/fatigue literals are the iterated recurrence (load 120, then 13 zero days) computed
        // from the 42/7-day averages; tolerance 1e-6 for convergence points (see class doc).
        val series = assertNotNull(FormCalculator.compute(listOf(formSession(13)), today, shownDays = 14))
        assertEquals(14, series.points.size)
        val first = series.points.first()
        assertEquals(today.minusDays(13), first.date)
        assertEquals(120.0, first.load, 1e-9)
        assertEquals(2.857142857142857, first.fitness, 1e-6) // 120 / 42
        assertEquals(17.142857142857143, first.fatigue, 1e-6) // 120 / 7
        val latest = series.latest
        assertEquals(today, latest.date)
        assertEquals(0.0, latest.load, 1e-9)
        assertEquals(2.088725254816031, latest.fitness, 1e-6)
        assertEquals(2.310866947266096, latest.fatigue, 1e-6)
        assertEquals(-0.222141692450065, latest.form, 1e-6)
        assertNull(series.status) // fitness 2.09 is below MIN_FITNESS 10.0

        // Basis: FormTest.withAlmostNoFitnessThereIsNoStatus (one 1-minute session, load 2).
        val tiny = assertNotNull(FormCalculator.compute(listOf(formSession(13, minutes = 1)), today, shownDays = 14))
        assertEquals(14, tiny.points.size)
        assertEquals(2.0, tiny.points.first().load, 1e-9)
        assertEquals(0.03481208758026718, tiny.latest.fitness, 1e-6)
        assertEquals(0.03851444912110161, tiny.latest.fatigue, 1e-6)
        assertNull(tiny.status)

        // Basis: FormTest.nothingToShowWithoutActivitiesOrWithLessThanTwoWeeksOfHistory.
        assertNull(FormCalculator.compute(listOf(formSession(5)), today))
        assertNull(FormCalculator.compute(emptyList(), today))
    }

    // golden-id: today-advice
    @Test
    fun `golden today-advice - push when both strong, weakest decides, unwell and nothing-known`() {
        // Basis: TodayAdviceTest.theWeakestOfReadinessAndFormDecides / itSaysWhatHoldsYouBack.
        assertEquals(
            TodayAdvice(AdviceLevel.PUSH, AdviceLimit.NONE),
            TodayAdviceCalculator.compute(readinessOf(ReadinessLevel.EXCELLENT), FormStatus.FRESH),
        )
        assertEquals(
            TodayAdvice(AdviceLevel.REST, AdviceLimit.READINESS),
            TodayAdviceCalculator.compute(readinessOf(ReadinessLevel.LOW), FormStatus.FRESH),
        )
        assertEquals(
            TodayAdvice(AdviceLevel.NORMAL, AdviceLimit.BOTH),
            TodayAdviceCalculator.compute(readinessOf(ReadinessLevel.GOOD), FormStatus.BUILDING),
        )
        // Basis: TodayAdviceTest (unwell flag in Form.kt docs): ill means rest whatever the numbers say.
        assertEquals(
            TodayAdvice(AdviceLevel.REST, AdviceLimit.ILLNESS),
            TodayAdviceCalculator.compute(readinessOf(ReadinessLevel.EXCELLENT), FormStatus.FRESH, unwell = true),
        )
        assertNull(TodayAdviceCalculator.compute(null, null))
    }

    // golden-id: training-status
    @Test
    fun `golden training-status - heavy load rising fitness productive, no vo2 unknown, no load null`() {
        // Basis: TrainingStatusTest load()/vo2() helpers and its productive/unknown cases.
        fun trainingLoad(status: LoadStatus, ratio: Double): TrainingLoad {
            val weeks = (0 until 6).map { today.minusWeeks((5 - it).toLong()) to 100.0 }
            return TrainingLoad(weeks, acute = 100.0 * ratio, chronicWeekly = 100.0, ratio = ratio, status = status)
        }
        fun vo2Summary(vararg values: Double) = Vo2Summary(
            current = values.last(),
            estimates = values.mapIndexed { i, v -> Vo2Estimate("golden-ts-$i", today.minusDays((21 - i * 6).toLong()), v) },
        )
        val rising = vo2Summary(44.0, 44.5, 46.0, 46.5) // newer half 46.25 minus older half 44.25

        val productive = assertNotNull(TrainingStatusCalculator.compute(trainingLoad(LoadStatus.HEAVY, 1.4), rising))
        assertEquals(TrainingState.PRODUCTIVE, productive.state)
        assertEquals(LoadStatus.HEAVY, productive.load)
        assertEquals(1.4, productive.loadRatio, 1e-9)
        assertEquals(Vo2Trend.UP, productive.trend)
        assertEquals(2.0, productive.vo2Change!!, 1e-9)

        // Basis: TrainingStatusTest.withoutAVo2maxTheTrendIsUnknownAndTheLoadAloneDecides.
        val unknown = assertNotNull(TrainingStatusCalculator.compute(trainingLoad(LoadStatus.STEADY, 1.0), null))
        assertEquals(TrainingState.MAINTAINING, unknown.state)
        assertEquals(LoadStatus.STEADY, unknown.load)
        assertEquals(1.0, unknown.loadRatio, 1e-9)
        assertEquals(Vo2Trend.UNKNOWN, unknown.trend)
        assertNull(unknown.vo2Change)

        assertNull(TrainingStatusCalculator.compute(null, rising))
    }

    // golden-id: vo2max
    @Test
    fun `golden vo2max - median of last five pinned, one estimate null`() {
        // Basis: Vo2MaxTest.theCurrentVo2maxIsTheMedianOfTheLastFiveEstimates (same 7 runs, 70-day
        // run outside the 56-day window). Estimate literals are the Daniels cost / Swain share from
        // Vo2Max.kt for 10 km in 60 minutes (166.67 m/min, cost 28.66522...) at each heart rate.
        val runs = listOf(
            vo2Run(70, avgHr = 170), // outside the window
            vo2Run(50, avgHr = 140),
            vo2Run(40, avgHr = 145),
            vo2Run(30, avgHr = 150),
            vo2Run(20, avgHr = 155),
            vo2Run(10, avgHr = 160),
            vo2Run(2, avgHr = 150),
        )
        val summary = assertNotNull(Vo2Max.summary(runs, maxHr = 190, today = today))
        assertEquals(6, summary.estimates.size)
        assertEquals(
            listOf(50L, 40L, 30L, 20L, 10L, 2L).map { today.minusDays(it) },
            summary.estimates.map { it.date },
        )
        assertEquals(
            listOf(
                "golden-vo2-50-140", "golden-vo2-40-145", "golden-vo2-30-150",
                "golden-vo2-20-155", "golden-vo2-10-160", "golden-vo2-2-150",
            ),
            summary.estimates.map { it.activityId },
        )
        val expectedEstimates = listOf(
            50.009914235612946, // HR 140 of 190
            46.66253041796817, // HR 145
            43.73514456991496, // HR 150
            41.15337688574053, // HR 155
            38.859431685866475, // HR 160
            43.73514456991496, // HR 150
        )
        expectedEstimates.zip(summary.estimates).forEach { (expected, estimate) ->
            assertEquals(expected, estimate.vo2max, 0.01)
        }
        assertEquals(43.73514456991496, summary.current, 0.01) // median of the last five

        // Basis: Vo2MaxTest.oneEstimateIsNotEnoughForANumber.
        assertNull(Vo2Max.summary(listOf(vo2Run(2)), maxHr = 190, today = today))
        assertNull(Vo2Max.summary(emptyList(), maxHr = 190, today = today))
    }

    // golden-id: race-shape
    @Test
    fun `golden race-shape - marathon shape fractions pinned, no runs or outside window null`() {
        // Basis: RaceShapeTest.weeklyVolumeAndTheLongestRunAreComparedWithWhatTheDistanceAsks:
        // 120 km in six weeks is 20 km a week against a marathon's 55; longest 35 against 30 (capped).
        val runs = listOf(raceRun(30, 15.0), raceRun(20, 35.0), raceRun(10, 35.0), raceRun(2, 35.0))
        val shape = assertNotNull(RaceShapeCalculator.compute(runs, RaceDistance.MARATHON, today))
        assertEquals(RaceDistance.MARATHON, shape.distance)
        assertEquals(20.0, shape.weeklyKm, 1e-9)
        assertEquals(35.0, shape.longestRunKm, 1e-9)
        assertEquals(55.0, shape.requiredWeeklyKm, 1e-9)
        assertEquals(30.0, shape.requiredLongRunKm, 1e-9)
        assertEquals(0.36363636363636365, shape.volumeShare, 1e-9) // 20 / 55
        assertEquals(1.0, shape.longRunShare, 1e-9) // 35 / 30 capped at 1
        assertEquals(0.6818181818181819, shape.shape, 1e-9) // mean of the two shares
        assertEquals(ShapeVerdict.BUILDING, shape.verdict)

        // Basis: RaceShapeTest.noRunsInTheLastSixWeeksMeansNoShape (43 days ago is outside).
        assertNull(RaceShapeCalculator.compute(emptyList(), RaceDistance.HALF, today))
        assertNull(RaceShapeCalculator.compute(listOf(raceRun(43, 20.0)), RaceDistance.HALF, today))
    }

    // golden-id: chart-insight
    @Test
    fun `golden chart-insight - steps summary pinned, all-null series null`() {
        // Basis: ChartInsightTest.summaryHasAverageExtremesWithTheirDatesAndTheLatestValue, series
        // ending on the golden today. Four readings is too few for a trend (needs 6).
        val series = listOf(
            today.minusDays(3) to 4000.0,
            today.minusDays(2) to null,
            today.minusDays(1) to 12000.0,
            today to 8000.0,
        )
        val insight = assertNotNull(ChartInsight.of(ChartMetric.STEPS, series))
        assertEquals(ChartMetric.STEPS, insight.metric)
        assertEquals(3, insight.daysWithData)
        assertEquals(8000.0, insight.average, 1e-9)
        assertEquals(8000.0, insight.latest, 1e-9)
        assertEquals(4000.0, insight.lowest, 1e-9)
        assertEquals(today.minusDays(3), insight.lowestDate)
        assertEquals(12000.0, insight.highest, 1e-9)
        assertEquals(today.minusDays(1), insight.highestDate)
        assertEquals(Verdict.FAIR, insight.verdict) // average 8000 steps: at least 7000, below 10000
        assertNull(insight.trend)
        assertNull(insight.changePct)
        assertNull(insight.improving)
        assertEquals(1, insight.goalDays) // only the 12000 day reached 10000
        assertEquals(today.minusDays(3), insight.firstDate)
        assertEquals(today, insight.latestDate)

        // Basis: ChartInsightTest.noReadingsGivesNoInsight.
        assertNull(ChartInsight.of(ChartMetric.STEPS, listOf(today.minusDays(1) to null, today to null)))
        assertNull(ChartInsight.of(ChartMetric.STEPS, emptyList()))
    }

    // golden-id: early-warning
    @Test
    fun `golden early-warning - mild on resting hr and strong on both signals, normal days null`() {
        // Basis: EarlyWarningTest helpers: 28 normal days (HRV 60, resting 52), then three recent days.
        fun days(last3: List<Pair<Int, Int>?>): List<DailySummary> {
            val normal = (0 until 28).map { DailySummary(date = today.minusDays(3L + it), hrvMs = 60, restingHr = 52) }
            val recent = last3.mapIndexedNotNull { i, v ->
                v?.let { DailySummary(date = today.minusDays((2 - i).toLong()), hrvMs = it.first, restingHr = it.second) }
            }
            return normal + recent
        }
        val ok = 60 to 52
        val high = 60 to 57 // resting HR 5 bpm above normal, HRV normal
        val both = 45 to 57 // resting HR 5 up and HRV 25 percent down

        // Basis: EarlyWarningTest.twoOddDaysInARowOnOneSignalIsAMildWarning.
        val mild = assertNotNull(EarlyWarning.compute(days(listOf(ok, high, high)), today))
        assertEquals(WarningLevel.MILD, mild.level)
        assertEquals(2, mild.days)
        assertEquals(5.0, mild.restingHrUp!!, 1e-9)
        assertNull(mild.hrvDownPct)

        // Basis: EarlyWarningTest.bothSignalsOffOrThreeDaysInARowIsAStrongWarning.
        val strong = assertNotNull(EarlyWarning.compute(days(listOf(ok, both, both)), today))
        assertEquals(WarningLevel.STRONG, strong.level)
        assertEquals(2, strong.days)
        assertEquals(5.0, strong.restingHrUp!!, 1e-9)
        assertEquals(25.0, strong.hrvDownPct!!, 1e-9)

        // Basis: EarlyWarningTest.normalDaysGiveNoWarning.
        assertNull(EarlyWarning.compute(days(listOf(ok, ok, ok)), today))
    }

    // golden-id: monotony-strain
    @Test
    fun `golden monotony-strain - varied week fractions pinned, monotonous cap and no-history null`() {
        // Basis: RecoveryTest.week with loads 200,0,100,0,200,0,100 (plus an old base session so the
        // 14-day history rule is met; it sits outside the usual-strain weeks, so usual stays null).
        fun week(vararg loads: Int, base: Boolean = true): List<Activity> {
            val days = loads.toList().mapIndexedNotNull { i, l ->
                if (l > 0) loadSession((loads.size - 1 - i).toLong(), l, id = "golden-mono-$i-$l") else null
            }
            val old = if (base) listOf(loadSession(40, 60, id = "golden-mono-old")) else emptyList()
            return old + days
        }
        val varied = assertNotNull(MonotonyCalculator.compute(week(200, 0, 100, 0, 200, 0, 100), today))
        assertEquals(1.028991510855053, varied.monotony, 1e-9)
        assertEquals(617.3949065130317, varied.strain, 1e-9) // week load 600 times monotony
        assertEquals(600.0, varied.weekLoad, 1e-9)
        assertEquals(3, varied.restDays)
        assertEquals(MonotonyVerdict.VARIED, varied.verdict)
        assertNull(varied.usualStrain)

        // Basis: RecoveryTest.theSameLoadEveryDayIsAsMonotonousAsItGets (cap 5.0).
        val monotonous = assertNotNull(MonotonyCalculator.compute(week(120, 120, 120, 120, 120, 120, 120), today))
        assertEquals(5.0, monotonous.monotony, 1e-9)
        assertEquals(4200.0, monotonous.strain, 1e-9) // 840 times the cap
        assertEquals(840.0, monotonous.weekLoad, 1e-9)
        assertEquals(0, monotonous.restDays)
        assertEquals(MonotonyVerdict.MONOTONOUS, monotonous.verdict)
        assertNull(monotonous.usualStrain)

        // Basis: RecoveryTest.noLoadOrNotEnoughHistoryGivesNothing.
        assertNull(MonotonyCalculator.compute(emptyList(), today))
        assertNull(MonotonyCalculator.compute(week(100, 100, 100, 100, 100, 100, 100, base = false), today))
    }

    // golden-id: sleep-need
    @Test
    fun `golden sleep-need - a week of seven hours is a big debt, load threshold and too few nights`() {
        // Basis: RecoveryTest sleep-need cases (nights ending today, newest last).
        val bigDebt = assertNotNull(
            SleepNeedCalculator.compute(nightsEndingToday(7.0, 7.0, 7.0, 7.0, 7.0, 7.0, 7.0), 0.0, today),
        )
        assertEquals(9.0, bigDebt.needTonightHours, 1e-9) // base 8 + a quarter of 7 capped at 1
        assertEquals(7.0, bigDebt.lastNightHours!!, 1e-9)
        assertEquals(7.0, bigDebt.debtHours, 1e-9)
        assertEquals(7, bigDebt.nights)
        assertEquals(SleepDebtLevel.BIG, bigDebt.level)

        // Basis: RecoveryTest.aHardDayAsksForMoreSleep (150 load adds 15 minutes, no debt here).
        val afterHardDay = assertNotNull(
            SleepNeedCalculator.compute(nightsEndingToday(8.0, 8.0, 8.0, 8.0), 150.0, today),
        )
        assertEquals(8.25, afterHardDay.needTonightHours, 1e-9)
        assertEquals(8.0, afterHardDay.lastNightHours!!, 1e-9)
        assertEquals(0.0, afterHardDay.debtHours, 1e-9)
        assertEquals(4, afterHardDay.nights)
        assertEquals(SleepDebtLevel.NONE, afterHardDay.level)

        // Basis: RecoveryTest.fewerThanFourNightsSayTooLittle.
        assertNull(SleepNeedCalculator.compute(nightsEndingToday(7.0, 7.0, 7.0), 0.0, today))
    }

    // golden-id: sleep-consistency
    @Test
    fun `golden sleep-consistency - steady and the 30-minute variable edge with zone null`() {
        // Basis: SleepConsistencyTest cases. zone is passed explicitly as null: the rhythm is judged
        // on night lengths only and no regularity is computed without a zone.
        val steady = assertNotNull(
            SleepConsistencyCalculator.compute(
                nightsEndingToday(7.5, 7.5, 7.5, 7.5, 7.5, 7.5, 7.5), today, zone = null,
            ),
        )
        assertEquals(7.5, steady.averageHours, 1e-9)
        assertEquals(0, steady.spreadMinutes)
        assertEquals(7.5, steady.shortestHours, 1e-9)
        assertEquals(7.5, steady.longestHours, 1e-9)
        assertEquals(7, steady.nights)
        assertEquals(SleepRhythm.STEADY, steady.rhythm)
        assertNull(steady.regularity)

        // Basis: SleepConsistencyTest.halfAnHourEitherWayIsVariable (spread exactly 30 is the edge).
        val variable = assertNotNull(
            SleepConsistencyCalculator.compute(
                nightsEndingToday(7.0, 8.0, 7.0, 8.0, 7.0, 8.0, 7.0, 8.0), today, zone = null,
            ),
        )
        assertEquals(7.5, variable.averageHours, 1e-9)
        assertEquals(30, variable.spreadMinutes)
        assertEquals(7.0, variable.shortestHours, 1e-9)
        assertEquals(8.0, variable.longestHours, 1e-9)
        assertEquals(8, variable.nights)
        assertEquals(SleepRhythm.VARIABLE, variable.rhythm)
        assertNull(variable.regularity)

        assertNull(SleepConsistencyCalculator.compute(nightsEndingToday(8.0, 8.0, 8.0, 8.0, 8.0, 8.0), today, zone = null))
    }

    // golden-id: resting-hr-trend
    @Test
    fun `golden resting-hr-trend - stable at normal and the two-beat lower edge, empty null`() {
        // Basis: RestingHrTrendTest.history: 7 recent days against the 28 days before.
        fun history(recent: Int, normal: Int): List<DailySummary> =
            (0L..6L).map { DailySummary(date = today.minusDays(it), restingHr = recent) } +
                (7L..34L).map { DailySummary(date = today.minusDays(it), restingHr = normal) }

        val stable = assertNotNull(RestingHrTrendCalculator.compute(history(recent = 52, normal = 52), today))
        assertEquals(52.0, stable.recent, 1e-9)
        assertEquals(52.0, stable.normal, 1e-9)
        assertEquals(0.0, stable.difference, 1e-9)
        assertEquals(RestingHrDirection.STABLE, stable.direction)

        // Basis: RestingHrTrendTest.twoBeatsLowerIsLower (exactly -2.0 counts as a change).
        val lower = assertNotNull(RestingHrTrendCalculator.compute(history(recent = 50, normal = 52), today))
        assertEquals(50.0, lower.recent, 1e-9)
        assertEquals(52.0, lower.normal, 1e-9)
        assertEquals(-2.0, lower.difference, 1e-9)
        assertEquals(RestingHrDirection.LOWER, lower.direction)

        assertNull(RestingHrTrendCalculator.compute(emptyList(), today))
    }

    // golden-id: hrv-status
    @Test
    fun `golden hrv-status - balanced week and clearly low week, too few nights null`() {
        // Basis: HrvStatusTest.days with recentDays 7 and normalDays 28 on a fixed today.
        fun days(recent: Int, normal: Int, recentDays: Int = 7, normalDays: Int = 28): List<DailySummary> {
            val recentList = (0 until recentDays).map { DailySummary(date = today.minusDays(it.toLong()), hrvMs = recent) }
            val normalList = (7 until 7 + normalDays).map { DailySummary(date = today.minusDays(it.toLong()), hrvMs = normal) }
            return recentList + normalList
        }

        // Basis: HrvStatusTest.aWeekWithinATenthOfTheNormalIsBalanced.
        val balanced = assertNotNull(HrvStatusCalculator.compute(days(recent = 52, normal = 50), today))
        assertEquals(52.0, balanced.recentMs, 1e-9)
        assertEquals(50.0, balanced.normalMs, 1e-9)
        assertEquals(HrvStatusLevel.BALANCED, balanced.level)
        assertEquals(4.0, balanced.changePct, 1e-9)

        // Basis: HrvStatusTest.aWeekClearlyBelowTheNormalIsLow.
        val low = assertNotNull(HrvStatusCalculator.compute(days(recent = 40, normal = 55), today))
        assertEquals(40.0, low.recentMs, 1e-9)
        assertEquals(55.0, low.normalMs, 1e-9)
        assertEquals(HrvStatusLevel.LOW, low.level)
        assertEquals(-27.27272727272727, low.changePct, 1e-9)

        // Basis: HrvStatusTest.tooFewNightsGivesNoStatusAtAll (3 recent nights).
        assertNull(HrvStatusCalculator.compute(days(recent = 50, normal = 50, recentDays = 3), today))
        assertNull(HrvStatusCalculator.compute(emptyList(), today))
    }

    // golden-id: step-goal-week
    @Test
    fun `golden step-goal-week - goal days counted and default goal, too few days null`() {
        fun day(daysAgo: Long, steps: Int, goal: Int? = 8000) =
            DailySummary(date = today.minusDays(daysAgo), steps = steps, stepsGoal = goal)

        // Basis: StepGoalWeekTest.countsTheDaysTheGoalWasReached.
        val week = assertNotNull(
            StepGoalWeekCalculator.compute(
                listOf(day(0, 9000), day(1, 8000), day(2, 7999), day(3, 12000), day(4, 3000)), today,
            ),
        )
        assertEquals(3, week.daysReached) // 9000, exactly 8000 and 12000
        assertEquals(5, week.daysWithData)
        assertEquals(8000, week.goal)
        assertEquals(8000, week.averageSteps) // 39999 / 5 = 7999.8, rounded
        assertEquals(today.minusDays(3), week.bestDay)
        assertEquals(12000, week.bestSteps)

        // Basis: StepGoalWeekTest.aDayWithoutAGoalUsesTenThousand (a goal of 0 also counts as none).
        val defaultGoal = assertNotNull(
            StepGoalWeekCalculator.compute(
                listOf(day(0, 9999, goal = null), day(1, 10000, goal = null), day(2, 5000, goal = 0)), today,
            ),
        )
        assertEquals(1, defaultGoal.daysReached)
        assertEquals(3, defaultGoal.daysWithData)
        assertEquals(10000, defaultGoal.goal)
        assertEquals(8333, defaultGoal.averageSteps) // 24999 / 3
        assertEquals(today.minusDays(1), defaultGoal.bestDay)
        assertEquals(10000, defaultGoal.bestSteps)

        // Basis: StepGoalWeekTest.fewerThanThreeDaysWithStepsGivesNothing (0 steps is no data).
        assertNull(StepGoalWeekCalculator.compute(listOf(day(0, 9000), day(1, 9000), day(2, 0)), today))
        assertNull(StepGoalWeekCalculator.compute(emptyList(), today))
    }

    // golden-id: season-plan
    @Test
    fun `golden season-plan - twelve week marathon blocks exact, one week taper only and race today null`() {
        // Basis: SeasonPlanTest.twelveWeeksForAMarathonGiveTwoBaseFourBuildThreePeakAndThreeTaper,
        // with today on the golden date: the plan starts today, so block starts are offsets from it.
        val raceDate = today.plusWeeks(12)
        val goal = RaceGoal(raceDate, RaceDistance.MARATHON, RaceDistance.MARATHON.defaultSeconds)
        val plan = assertNotNull(SeasonPlanner.plan(goal, today))
        assertEquals(goal, plan.goal)
        assertEquals(raceDate, plan.goal.date)
        assertEquals(RaceDistance.MARATHON, plan.goal.distance)
        assertEquals(12, plan.weeksToRace)
        assertEquals(
            listOf(
                SeasonBlock(SeasonPhase.BASE, today, 2),
                SeasonBlock(SeasonPhase.BUILD, today.plusWeeks(2), 4),
                SeasonBlock(SeasonPhase.PEAK, today.plusWeeks(6), 3),
                SeasonBlock(SeasonPhase.TAPER, today.plusWeeks(9), 3),
            ),
            plan.blocks,
        )
        assertEquals(SeasonPhase.BASE, plan.current?.phase)
        assertEquals(plan.blocks.first(), plan.current)
        assertEquals(
            listOf(today.plusDays(13), today.plusDays(41), today.plusDays(62), today.plusDays(83)),
            plan.blocks.map { it.end },
        )
        assertEquals(raceDate.minusDays(1), plan.blocks.last().end)

        // Basis: SeasonPlanTest.aRaceNextWeekIsOnlyTheTaper (front phases fall away first).
        val shortGoal = RaceGoal(today.plusWeeks(1), RaceDistance.K10, RaceDistance.K10.defaultSeconds)
        val short = assertNotNull(SeasonPlanner.plan(shortGoal, today))
        assertEquals(1, short.weeksToRace)
        assertEquals(listOf(SeasonBlock(SeasonPhase.TAPER, today, 1)), short.blocks)
        assertEquals(SeasonPhase.TAPER, short.current?.phase)
        assertEquals(today.plusDays(6), short.blocks.last().end)

        // Basis: SeasonPlanTest.noPlanForARaceTodayOrInThePast.
        assertNull(SeasonPlanner.plan(RaceGoal(today, RaceDistance.K10, 3600), today))
        assertNull(SeasonPlanner.plan(RaceGoal(today.minusDays(3), RaceDistance.K10, 3600), today))
    }

    @Test
    fun `golden ids list is the frozen core set`() {
        assertEquals(17, GOLDEN_IDS.size)
        assertEquals(GOLDEN_IDS.toSet().size, GOLDEN_IDS.size)
    }
}
