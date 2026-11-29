package nl.tufein.openconnect.core

/**
 * What the person wrote or chose themselves and that lives outside the database: the journal, the shoes, the training
 * plan, the race, the maximum heart rate and the weekly goals. Each field is the text the settings store keeps, so the
 * app's own formats ([JournalBook], [GearBook], PlanConfig, [RaceGoal]) stay the one source of truth.
 *
 * Added to the backup in v0.56.0; before that a new phone lost all of it.
 */
data class UserData(
    val journal: String = "",
    val gear: String = "",
    val trainingPlan: String = "",
    val raceGoal: String = "",
    val maxHr: Int = 0,
    val weeklyGoals: WeeklyGoals = WeeklyGoals(),
    /** Work-outs made in the app, as [WorkoutBook] writes them. Added in v1.6.0. */
    val workouts: String = "",
    /** The three letters on the hi-score table, empty until chosen ([nl.tufein.openconnect.core.retro.Initials]). Added in v1.17.0. */
    val initials: String = "",
    /** The notes written on activities, as [ActivityNotes] writes them. Added in v1.34.0. */
    val activityNotes: String = "",
) {
    /**
     * This phone's data with a backup's added to it, and nothing of this phone's overwritten:
     * journal days are joined (the tags of one day are united), shoes and overrides are added when this phone does not
     * have them yet, and the plan, race, maximum heart rate and goals are only taken when this phone has none of its own
     * (goals count as "own" once they differ from the defaults).
     */
    fun mergedWith(backup: UserData): UserData = UserData(
        journal = mergeJournal(journal, backup.journal),
        gear = mergeGear(gear, backup.gear),
        trainingPlan = trainingPlan.ifBlank { backup.trainingPlan },
        raceGoal = raceGoal.ifBlank { backup.raceGoal },
        maxHr = if (maxHr > 0) maxHr else backup.maxHr,
        weeklyGoals = if (weeklyGoals == WeeklyGoals()) backup.weeklyGoals else weeklyGoals,
        workouts = mergeWorkouts(workouts, backup.workouts),
        initials = initials.ifBlank { backup.initials },
        activityNotes = mergeNotes(activityNotes, backup.activityNotes),
    )

    private companion object {
        fun mergeJournal(mine: String, theirs: String): String {
            if (theirs.isBlank()) return mine
            val a = JournalBook.decode(mine).days
            val b = JournalBook.decode(theirs).days
            val days = (a.keys + b.keys).associateWith { a[it].orEmpty() + b[it].orEmpty() }
            return JournalBook(days).encode()
        }

        fun mergeGear(mine: String, theirs: String): String {
            if (theirs.isBlank()) return mine
            val a = GearBook.decode(mine)
            val b = GearBook.decode(theirs)
            val known = a.shoes.map { it.id }.toSet()
            return GearBook(a.shoes + b.shoes.filter { it.id !in known }, b.overrides + a.overrides).encode()
        }

        /** A note this phone has stays; the backup adds notes for activities this phone has none for. */
        fun mergeNotes(mine: String, theirs: String): String {
            if (theirs.isBlank()) return mine
            val a = ActivityNotes.decode(mine).notes
            val b = ActivityNotes.decode(theirs).notes
            return ActivityNotes(b + a).encode()
        }

        fun mergeWorkouts(mine: String, theirs: String): String {
            if (theirs.isBlank()) return mine
            val a = WorkoutBook.decode(mine)
            val b = WorkoutBook.decode(theirs)
            val known = a.workouts.map { it.id }.toSet()
            return WorkoutBook(a.workouts + b.workouts.filter { it.id !in known }).encode()
        }
    }
}
