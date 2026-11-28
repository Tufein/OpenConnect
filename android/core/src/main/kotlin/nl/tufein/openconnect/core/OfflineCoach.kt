package nl.tufein.openconnect.core

/** Which of your own numbers a coach sentence comes from. Every note has one: the app shows it under the sentence. */
enum class NoteSource { PLAN, GOALS, LOAD, RAMP, ADVICE, STATUS, WARNING }

/** How a finished plan week went, by the plan's own rule (80 percent of the planned distance is "done"). */
enum class PlanVerdict { AHEAD, ON_PLAN, SLIGHTLY_BEHIND, FAR_BEHIND }

/**
 * One sentence of the coach that needs no AI (v1.22.0). A note carries the kind and the numbers behind it, never
 * finished text: the screen words it in the language of the app, and the same numbers go into its source line.
 * [careful] is true when the note asks you to slow down or look at something, false for good news or plain facts.
 */
sealed interface CoachNote {
    val source: NoteSource
    val careful: Boolean

    /** A finished plan week: [actualKm] run of [plannedKm]. */
    data class Plan(val week: Int, val plannedKm: Double, val actualKm: Double, val verdict: PlanVerdict) : CoachNote {
        override val source get() = NoteSource.PLAN
        override val careful get() = verdict == PlanVerdict.FAR_BEHIND
    }

    /** This week's goals: [reached] of [total]. */
    data class Goals(val reached: Int, val total: Int) : CoachNote {
        override val source get() = NoteSource.GOALS
        override val careful get() = false
    }

    /** This week's training load against your four-week average ([ratio] 1.0 is the same). */
    data class Load(val status: LoadStatus, val ratio: Double) : CoachNote {
        override val source get() = NoteSource.LOAD
        override val careful get() = status == LoadStatus.OVERREACHING
    }

    /** This week against your usual week, the speed of the climb. */
    data class Ramp(val level: RampLevel, val ratio: Double) : CoachNote {
        override val source get() = NoteSource.RAMP
        override val careful get() = level == RampLevel.SPIKE
    }

    /** How hard today should be. */
    data class Advice(val level: AdviceLevel, val limitedBy: AdviceLimit) : CoachNote {
        override val source get() = NoteSource.ADVICE
        override val careful get() = level == AdviceLevel.REST || level == AdviceLevel.EASY
    }

    /** What the last weeks of training did for your fitness. */
    data class Status(val state: TrainingState, val loadRatio: Double, val vo2Change: Double?) : CoachNote {
        override val source get() = NoteSource.STATUS
        override val careful get() = state == TrainingState.OVERREACHING || state == TrainingState.UNPRODUCTIVE
    }

    /** Resting heart rate or HRV off for [days] days in a row. */
    data class Warning(val level: WarningLevel, val days: Int) : CoachNote {
        override val source get() = NoteSource.WARNING
        override val careful get() = true
    }
}

/** The coach's two parts: a look back on the week, and what to do today. Either can be empty. */
data class OfflineCoachNotes(val lookBack: List<CoachNote>, val today: List<CoachNote>) {
    val isEmpty: Boolean get() = lookBack.isEmpty() && today.isEmpty()
    val all: List<CoachNote> get() = lookBack + today
}

/**
 * The coach without an AI (F1): a week review and advice for today, from rules over numbers the app has already
 * worked out. Nothing leaves the phone and nothing is invented: a note exists only when the number behind it does, and
 * the order of the notes is fixed (a warning from your body always comes first, then the advice for today).
 *
 * It repeats what the cards on Home, Insights and Form already say, in one place and with the source named, so the
 * tests are tables of rules: given these numbers, these notes.
 */
object OfflineCoach {
    /** A finished plan week at 110 percent of the plan or more counts as ahead. */
    const val AHEAD_FROM = 1.10

    /** Under half of the plan, a week is far behind rather than slightly behind. */
    const val FAR_BEHIND_BELOW = 0.50

    fun review(
        progress: PlanProgress? = null,
        goals: WeeklyGoalProgress? = null,
        load: TrainingLoad? = null,
        ramp: RampRate? = null,
        advice: TodayAdvice? = null,
        status: TrainingStatus? = null,
        warning: BodyWarning? = null,
        /** Plan weeks that were missed while ill or injured (v1.26.0): no verdict is given for them. */
        excusedWeeks: Set<Int> = emptySet(),
    ): OfflineCoachNotes {
        val lookBack = buildList {
            lastFinishedWeek(progress, excusedWeeks)?.let(::add)
            goals?.let { add(CoachNote.Goals(it.reachedCount, GOAL_COUNT)) }
            load?.let { add(CoachNote.Load(it.status, it.ratio)) }
            ramp?.let { add(CoachNote.Ramp(it.level, it.ratio)) }
        }
        val today = buildList {
            warning?.let { add(CoachNote.Warning(it.level, it.days)) }
            advice?.let { add(CoachNote.Advice(it.level, it.limitedBy)) }
            status?.let { add(CoachNote.Status(it.state, it.loadRatio, it.vo2Change)) }
        }
        return OfflineCoachNotes(lookBack, today)
    }

    /** The most recent plan week that is over, with a plan to measure it against. */
    internal fun lastFinishedWeek(progress: PlanProgress?, excused: Set<Int> = emptySet()): CoachNote.Plan? {
        val week = progress?.weeks?.lastOrNull { (it.state == WeekState.DONE || it.state == WeekState.BEHIND) && it.week.volumeKm > 0 } ?: return null
        if (week.week.number in excused) return null
        val planned = week.week.volumeKm
        val ratio = week.doneKm / planned
        val verdict = when {
            week.state == WeekState.DONE && ratio >= AHEAD_FROM -> PlanVerdict.AHEAD
            week.state == WeekState.DONE -> PlanVerdict.ON_PLAN
            ratio >= FAR_BEHIND_BELOW -> PlanVerdict.SLIGHTLY_BEHIND
            else -> PlanVerdict.FAR_BEHIND
        }
        return CoachNote.Plan(week.week.number, planned, week.doneKm, verdict)
    }

    private const val GOAL_COUNT = 3
}
