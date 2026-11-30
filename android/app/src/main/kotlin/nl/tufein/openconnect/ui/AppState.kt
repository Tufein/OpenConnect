package nl.tufein.openconnect.ui

import nl.tufein.openconnect.core.Achievements
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.ActivityAround
import nl.tufein.openconnect.core.BodyEntry
import nl.tufein.openconnect.core.LookBackReport
import nl.tufein.openconnect.core.Breathing
import nl.tufein.openconnect.core.DanielsPace
import nl.tufein.openconnect.core.HrvBand
import nl.tufein.openconnect.core.YearChange
import nl.tufein.openconnect.core.YearHealth
import nl.tufein.openconnect.core.Intervals
import nl.tufein.openconnect.core.PaceZoneRange
import nl.tufein.openconnect.core.PaceZoneTimes
import nl.tufein.openconnect.core.ThresholdEstimate
import nl.tufein.openconnect.core.TrainingStatus
import nl.tufein.openconnect.core.WeekPaceZones
import nl.tufein.openconnect.core.OnThisDayYear
import nl.tufein.openconnect.core.RunningForm
import nl.tufein.openconnect.core.SplitComparison
import nl.tufein.openconnect.core.WaterEntry
import nl.tufein.openconnect.core.Effort
import nl.tufein.openconnect.core.Lap
import nl.tufein.openconnect.core.OwnWorkout
import nl.tufein.openconnect.core.PlanAssessment
import nl.tufein.openconnect.core.RaceResult
import nl.tufein.openconnect.core.RaceWeek
import nl.tufein.openconnect.core.PlanProgress
import nl.tufein.openconnect.core.PlanProposal
import nl.tufein.openconnect.core.RaceState
import nl.tufein.openconnect.core.TrainingPlan
import nl.tufein.openconnect.core.ArchiveImport
import nl.tufein.openconnect.core.DailySummary
import nl.tufein.openconnect.core.DaySeries
import nl.tufein.openconnect.core.Overview
import nl.tufein.openconnect.core.PlayerLevel
import nl.tufein.openconnect.core.Readiness
import nl.tufein.openconnect.core.MonthView
import nl.tufein.openconnect.core.StreakSummary
import nl.tufein.openconnect.core.StreakRun
import nl.tufein.openconnect.core.Shoe
import nl.tufein.openconnect.core.ShoeUsage
import nl.tufein.openconnect.core.ActivityZones
import nl.tufein.openconnect.core.MaxHr
import nl.tufein.openconnect.core.MaxHrSource
import nl.tufein.openconnect.core.ZoneOverview
import nl.tufein.openconnect.core.ZoneVerdict
import nl.tufein.openconnect.core.TrainingLoad
import nl.tufein.openconnect.core.BodyWarning
import nl.tufein.openconnect.core.FormSeries
import nl.tufein.openconnect.core.HeatGrid
import nl.tufein.openconnect.core.JournalBook
import nl.tufein.openconnect.core.MonotonyResult
import nl.tufein.openconnect.core.RampRate
import nl.tufein.openconnect.core.RestingHrTrend
import nl.tufein.openconnect.core.SleepConsistency
import nl.tufein.openconnect.core.StepGoalWeek
import nl.tufein.openconnect.core.SleepNeed
import nl.tufein.openconnect.core.RouteHistory
import nl.tufein.openconnect.core.SeasonPlan
import nl.tufein.openconnect.core.YearScore
import nl.tufein.openconnect.core.YearOverview
import nl.tufein.openconnect.core.TagEffect
import nl.tufein.openconnect.core.TodayAdvice
import nl.tufein.openconnect.core.RaceShape
import nl.tufein.openconnect.core.Vo2Summary
import nl.tufein.openconnect.core.WeeklyGoalProgress
import nl.tufein.openconnect.core.WeeklyGoals
import nl.tufein.openconnect.core.RecordEntry
import nl.tufein.openconnect.core.SleepSummary
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.StoredReport
import nl.tufein.openconnect.core.TrendRow
import nl.tufein.openconnect.core.WeeklySummary
import nl.tufein.openconnect.core.reports.ReportPeriod
import nl.tufein.openconnect.core.weekStart
import java.time.LocalDate
import java.time.ZoneOffset

// The screen states the ViewModel publishes, one immutable value per screen. Moved here from AppViewModel.kt in
// v1.14.0 so that file holds behaviour only; nothing in them changed.

data class HomeState(
    val loaded: Boolean = false,
    val overview: Overview? = null,
    val hasData: Boolean = false,
    /** OpenConnect's own 0 to 100 estimate for the day, null while fewer than two signals are known. */
    val readiness: Readiness? = null,
    /** The night that ended on the day shown, if the watch reported it. */
    val sleep: SleepSummary? = null,
    val level: PlayerLevel? = null,
    val goals: WeeklyGoals = WeeklyGoals(),
    /** This week against [goals]. */
    val goalProgress: WeeklyGoalProgress? = null,
    /** This week's training load against your four-week average; null until there are two weeks of activities. */
    val load: TrainingLoad? = null,
    /** Fitness, fatigue and form over the last 90 days; null until there are two weeks of activities. */
    val form: FormSeries? = null,
    /** How hard today should be, from readiness and form; null when neither is known. */
    val advice: TodayAdvice? = null,
    /** The days marked in the journal. */
    val journal: JournalBook = JournalBook(),
    /** Resting heart rate or HRV off for days in a row compared with your own last four weeks; null when all is as usual. */
    val warning: BodyWarning? = null,
    /** How alike the last seven days of training were, and the strain; null until there are two weeks of activities. */
    val monotony: MonotonyResult? = null,
    val ramp: RampRate? = null,
    /** How long to sleep tonight; null while fewer than four of the last seven nights are known. */
    val sleepNeed: SleepNeed? = null,
    val sleepConsistency: SleepConsistency? = null,
    val stepGoalWeek: StepGoalWeek? = null,
    val restingHrTrend: RestingHrTrend? = null,
    /** What was done on today's date in earlier years, nearest first; empty when nothing was. */
    val onThisDay: List<OnThisDayYear> = emptyList(),
    /** What the last weeks of training did for you (v1.20.0): load against fitness trend; null until there are two weeks of activities. */
    val trainingStatus: TrainingStatus? = null,
)

data class TrophiesState(val loaded: Boolean = false, val achievements: Achievements? = null)

data class ActivitiesState(
    val loaded: Boolean = false,
    val sport: Sport? = null,
    val sports: List<Sport> = emptyList(),
    val items: List<Activity> = emptyList(),
    /** Activities that are probably the same training recorded twice (v1.29.0), newest first; groups kept apart are left out. */
    val doubles: List<nl.tufein.openconnect.core.DuplicateGroup> = emptyList(),
    /** v1.35.0 (E4): deleted activities that can still be put back, most recently deleted first. */
    val trash: List<nl.tufein.openconnect.core.TrashedActivity> = emptyList(),
)

/** What the last repair to the history did (v1.29.0), so it can be undone until the next one or until the app closes. */
enum class HistoryEdit { MERGED, TRIMMED }

data class HistoryUndo(
    val edit: HistoryEdit,
    /** The activities exactly as they were before, track and all. */
    val before: List<Activity>,
    /** The shoes as they were before, because a merge moves a hand-made shoe choice onto the activity that stays. */
    val gearBefore: String,
    /** The activity the repair left (the merged or trimmed one). */
    val resultId: String,
    /** v1.34.0: the activity notes as they were, because a merge moves a note onto the activity that stays. */
    val notesBefore: String? = null,
)

data class DetailState(
    val loaded: Boolean = false,
    val activity: Activity? = null,
    /** v1.34.0 (E5): the note written on this activity, if any. */
    val note: String? = null,
    val laps: List<Lap> = emptyList(),
    val efforts: List<Effort> = emptyList(),
    /** Pace on the flat, cadence and stride of a run (v1.19.0); null for other sports and for tracks without distance. */
    val form: RunningForm? = null,
    /** Fast and slow blocks found in a run, when it was an interval session (v1.19.0). */
    val intervals: Intervals? = null,
    /** This run's kilometres against your best on the same route and against the run before it (v1.19.0). */
    val splitsBest: SplitComparison? = null,
    val splitsPrevious: SplitComparison? = null,
    val report: StoredReport? = null,
    /** Time per heart-rate zone of this activity, and the maximum the zones were worked out from. */
    val zones: ActivityZones? = null,
    val zonesMaxHr: Int = 0,
    /** Time per pace zone of this run and the threshold pace (s/km) the zones came from (v1.20.0); null without a VO2max estimate or a track. */
    val paceZones: PaceZoneTimes? = null,
    val paceThreshold: Double? = null,
    /** The other runs on the same route, when there are any. */
    val route: RouteHistory? = null,
    /** The pair of shoes this activity went on, the pairs it could be put on, and whether it was chosen by hand. */
    val shoe: Shoe? = null,
    val shoeChoices: List<Shoe> = emptyList(),
    val shoeByHand: Boolean = false,
    /** What the watch and the Oura Ring measured around this activity (v0.43.0); null when neither has anything to say. */
    val around: ActivityAround? = null,
    /** True for a workout that only the Oura Ring recorded: it is not stored as an activity, so it cannot be deleted, exported or reported on. */
    val fromRing: Boolean = false,
    /** The end of the recording where nobody moved (v1.29.0): a stop that was forgotten, offered to be cut off. */
    val idleTail: nl.tufein.openconnect.core.IdleTail? = null,
)

data class HealthState(
    val loaded: Boolean = false,
    val trend: List<TrendRow> = emptyList(),
    val sleeps: List<SleepSummary> = emptyList(),
    val dailies: List<DailySummary> = emptyList(),
    /** The weight the person entered by hand, oldest first, at most the last 30 days. */
    val body: List<BodyEntry> = emptyList(),
    /** The water the person logged by hand, oldest first, at most the last 30 days. */
    val water: List<WaterEntry> = emptyList(),
    /** v1.41.0: blood pressure readings of the last 30 days, newest first, and what the card says about them. */
    val bloodPressure: List<nl.tufein.openconnect.core.BloodPressureReading> = emptyList(),
    val bloodPressureSummary: nl.tufein.openconnect.core.BpSummary? = null,
    /** Why the last typed reading was refused; null after a good one. */
    val bloodPressureProblem: nl.tufein.openconnect.core.BpProblem? = null,
    /** Readiness per day (OpenConnect's estimate) and the watch's sleep score per night, for the score charts. */
    val readiness: List<Pair<LocalDate, Int?>> = emptyList(),
    val sleepScores: List<Pair<LocalDate, Double?>> = emptyList(),
    /** Steps, sleep and resting heart rate per year, oldest first, and the change from the year before (v1.21.0). */
    val years: List<YearHealth> = emptyList(),
    val yearChange: YearChange? = null,
    /** Heart-rate variability of the last two weeks against your own normal band; null with too few nights. */
    val hrvBand: HrvBand? = null,
    /** Breathing and blood oxygen as a trend; null without any reading in the last weeks. */
    val breathing: Breathing? = null,
)

/**
 * What the Insights "Day" tab picks from (v0.44.0): the last stretch of days of each device the person uses, read once. The day,
 * the source and the measure are chosen on screen, so they cost no new read. A source is null when its device is not in use.
 */
data class DayState(
    val loaded: Boolean = false,
    val today: LocalDate = LocalDate.now(),
    val garmin: DaySeries? = null,
    val oura: DaySeries? = null,
    val whoop: DaySeries? = null,
    val hume: DaySeries? = null,
)

data class ReportsState(
    val loaded: Boolean = false,
    /** The first day of the week, month or year on screen (the name is from when only weeks existed). */
    val weekStart: LocalDate = weekStart(LocalDate.now(ZoneOffset.UTC)),
    val period: ReportPeriod = ReportPeriod.WEEK,
    val summary: WeeklySummary? = null,
    val report: StoredReport? = null,
    val records: Map<Sport, Map<String, RecordEntry>> = emptyMap(),
    /** The best times over 1 km, 5 km, 10 km and up, over all runs. */
    val efforts: List<Effort> = emptyList(),
    /** The hi-score table (v1.17.0): the five fastest runs per distance, fastest first. */
    val hiScores: Map<Double, List<Effort>> = emptyMap(),
    /** The three letters on that table, AAA until chosen. */
    val initials: String = nl.tufein.openconnect.core.retro.Initials.DEFAULT,
)

/**
 * The colour theme ([Palette] key), the letters ([Letters] key), the style ([Style] key), signal colours, ring weight
 * and photo tone; since v1.15.0 also the retro pack: [scanlines] over the Retro style and 8-bit [sounds], and since
 * v1.16.0 [levelUps], a message when new data unlocks a trophy or a level.
 */
data class Look(
    val palette: String = "olive",
    val letters: String = "clear",
    val style: String = "editorial",
    val signals: String = "soft",
    val rings: String = "thin",
    val hero: String = "auto",
    val scanlines: Boolean = false,
    val sounds: Boolean = false,
    val levelUps: Boolean = false,
)

/**
 * What the front page shows: the card under the battery ([metric], a [HomeMetric] key) and whether the battery card,
 * the journal and the "Last 7 days" section are drawn. Everything is on by default, and calories keep the old page.
 */
data class HomePrefs(
    val metric: String = HomeMetric.DEFAULT,
    val battery: Boolean = true,
    val journal: Boolean = true,
    val last7: Boolean = true,
    /** The card that starts and shows a live heart rate from the Garmin watch. On by default. */
    val live: Boolean = true,
    /** The "On this day" card with the same date in earlier years. On by default; it only shows when there is something. */
    val onThisDay: Boolean = true,
)

/** Which devices the person uses. [onboarded] is false until the first-start questions are answered. */
data class SourcesUi(val onboarded: Boolean = true, val garmin: Boolean = true, val oura: Boolean = false)
const val CSV_DAILY = "daily"
const val CSV_ACTIVITIES = "activities"

/** The file import: [running] with how far it is, or the [report] of the last one. */
data class ImportUi(
    val running: Boolean = false,
    val entries: Int = 0,
    val imported: Int = 0,
    val alreadyThere: Int = 0,
    val report: ArchiveImport.Report? = null,
)

/** The Calendar tab: a month with its activities, and the streaks. [view] is null until loaded. */
data class CalendarState(
    val loaded: Boolean = false,
    val view: MonthView? = null,
    val streaks: StreakSummary = StreakSummary(StreakRun.NONE, StreakRun.NONE, StreakRun.NONE, StreakRun.NONE, false),
    val canGoPrevious: Boolean = false,
    val canGoNext: Boolean = false,
)

/** The Shoes tab: every pair with what it has done so far. */
data class ScoreState(val loaded: Boolean = false, val years: List<Int> = emptyList(), val selected: Int? = null, val score: YearScore? = null)

data class YearState(val loaded: Boolean = false, val years: List<Int> = emptyList(), val selected: Int? = null, val overview: YearOverview? = null)

/** The Look back tab: the report for the chosen sport, or null until it was first worked out. */
data class LookBackState(val loaded: Boolean = false, val report: LookBackReport? = null)

data class MapState(val loaded: Boolean = false, val grid: HeatGrid? = null)

data class JournalState(val loaded: Boolean = false, val loggedDays: Int = 0, val effects: List<TagEffect> = emptyList())

data class GearState(val loaded: Boolean = false, val usage: List<ShoeUsage> = emptyList())

/** The Zones tab: nothing to show until [loaded]; without any heart rate the overview has no zones. */
data class ZonesState(
    val loaded: Boolean = false,
    val overview: ZoneOverview = ZoneOverview(MaxHr(0, MaxHrSource.NONE), emptyList(), emptyList(), null, ZoneVerdict.NO_DATA),
    /** The heart rate at threshold from the hardest 20 minutes of the last 90 days (v1.20.0); null without such a run. */
    val threshold: ThresholdEstimate? = null,
    /** The VO2max estimate the paces below come from; null with fewer than two suitable runs. */
    val vo2max: Double? = null,
    /** Threshold pace in seconds per kilometre, the five pace zones, the training paces and the last four weeks in the pace zones. */
    val thresholdPace: Double? = null,
    val paceRanges: List<PaceZoneRange> = emptyList(),
    val paces: List<DanielsPace> = emptyList(),
    val paceWeeks: List<WeekPaceZones> = emptyList(),
    /** v1.64.0 (B10): the heart-rate settings in the newest activity file from the watch; null before a sync found them. */
    val watch: nl.tufein.openconnect.core.watch.WatchHeartProfile? = null,
)

/** The training plan on the Plan tab: nothing chosen yet ([plan] is null) or the plan and how far it has got. */
data class PlanState(
    val loaded: Boolean = false,
    val plan: TrainingPlan? = null,
    val progress: PlanProgress? = null,
    val assessment: PlanAssessment = PlanAssessment(emptyList()),
    val proposal: PlanProposal? = null,
    /** UI-only identity for this plan proposal; never the persisted core proposal id. */
    val proposalActionId: String? = null,
    val actionBusy: Boolean = false,
    val actionFailed: Boolean = false,
    /** What you run in a week now, which the next plan starts from. */
    val baselineKm: Double = 0.0,
    val today: LocalDate = LocalDate.now(ZoneOffset.UTC),
    /** Predicted race times and the race goal, if there is one. */
    val race: RaceState = RaceState(),
    /** How well the last six weeks of running fit each distance; empty without a run in that time. */
    val shapes: List<RaceShape> = emptyList(),
    /** VO2max worked out from the pace and heart rate of recent runs; null with fewer than two such runs. */
    val vo2: Vo2Summary? = null,
    /** The phases from now to the race goal; null without a goal or when the race is not in the future. */
    val season: SeasonPlan? = null,
    /** The last seven days before the race goal and race day itself, with the pace band (v1.37.0); null otherwise. */
    val raceWeek: RaceWeek? = null,
    /** The week after the race goal: the run on race day against the target (v1.37.0); null otherwise. */
    val raceResult: RaceResult? = null,
    /** A GPX route picked to go to the watch as a course (v1.39.0); null until one is picked. */
    val route: nl.tufein.openconnect.core.Course? = null,
    /** v1.54.0 (B15): the percentage of the route (or a stored activity's track) the watch has confirmed while it goes over Bluetooth; null otherwise. */
    val routeSending: Int? = null,
    /** v1.55.0 (B16): the percentage of the work-outs the watch has confirmed while they go over Bluetooth; null otherwise. */
    val workoutsSending: Int? = null,
    /** Work-outs made in the app; they go to the watch together with the plan. */
    val ownWorkouts: List<OwnWorkout> = emptyList(),
)

/** Whether the app is locked right now (and whether the lock is on at all). */
data class LockUi(val enabled: Boolean = false, val locked: Boolean = false)
