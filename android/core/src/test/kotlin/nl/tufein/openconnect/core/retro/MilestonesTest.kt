@file:Suppress("UNNECESSARY_NOT_NULL_ASSERTION")
// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.retro

import nl.tufein.openconnect.core.Achievements
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.GoalKind
import nl.tufein.openconnect.core.PlayerLevel
import nl.tufein.openconnect.core.RecordKind
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.Trophy
import nl.tufein.openconnect.core.TrophyKey
import nl.tufein.openconnect.core.WeeklyGoals
import nl.tufein.openconnect.core.WeeklySummary
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.24.0: the rest of the level-up. Besides a trophy or a level, a new record and a weekly goal that has just been
 * reached are announced, once, when new data arrives while the app is open. History arriving (an import, a restore)
 * and an old run that turns up late stay quiet, like the trophies.
 */
class MilestonesTest {
    private val today = LocalDate.of(2026, 11, 28) // a Saturday
    private val monday = LocalDate.of(2026, 11, 23)
    private val goals = WeeklyGoals(intensityMinutes = 150, distanceKm = 20, activities = 3)

    private fun achievements(xp: Int = 100, vararg unlocked: TrophyKey) = Achievements(
        TrophyKey.entries.map { key -> if (key in unlocked) Trophy(key, key.target, today) else Trophy(key, 0.0, null) },
        PlayerLevel.of(xp),
    )

    private fun run(id: String, daysAgo: Long, km: Double, minutes: Int = 30, climb: Double = 0.0, sport: Sport = Sport.RUNNING) = Activity(
        id = id,
        source = "test",
        name = id,
        sport = sport,
        startTime = today.minusDays(daysAgo).atTime(8, 0).toInstant(ZoneOffset.UTC),
        durationS = minutes * 60.0,
        distanceM = km * 1000,
        elevationGainM = climb,
    )

    private fun thisWeek(count: Int = 0, km: Double = 0.0, intensity: Int = 0) = WeeklySummary(
        weekStart = monday,
        weekEnd = monday.plusDays(6),
        activityCount = count,
        totalDistanceM = km * 1000,
        intensityMinutes = intensity,
    )

    private fun milestones(
        activities: List<Activity>,
        week: WeeklySummary = thisWeek(),
        xp: Int = 100,
        goals: WeeklyGoals = this.goals,
        today: LocalDate = this.today,
    ) = Milestones.of(achievements(xp), activities, week, goals, today)

    @Test
    fun `the first look after opening the app is never a record or a goal`() {
        val after = milestones(listOf(run("a", 9, 10.0), run("b", 0, 12.0)), thisWeek(count = 3, km = 30.0, intensity = 200))
        assertNull(LevelUp.next(null, after))
    }

    @Test
    fun `nothing new, nothing to say`() {
        val now = milestones(listOf(run("a", 9, 10.0), run("b", 0, 12.0)))
        assertNull(LevelUp.next(now, now))
    }

    @Test
    fun `a longer run than ever is a new record and says which`() {
        val before = milestones(listOf(run("a", 9, 10.0)))
        val after = milestones(listOf(run("a", 9, 10.0), run("b", 0, 12.0, minutes = 40)))
        val up = LevelUp.next(before, after)
        val record = assertIs<LevelUp.Records>(up)
        assertEquals(listOf(RecordKind.LONGEST_DISTANCE, RecordKind.LONGEST_DURATION), record.events.map { it.kind })
        assertEquals(setOf("b"), record.events.map { it.activityId }.toSet())
        assertEquals(Chiptune.RECORD, record.tune)
    }

    @Test
    fun `the first activity of a kind only sets the mark`() {
        val before = milestones(emptyList())
        val after = milestones(listOf(run("a", 0, 12.0)))
        assertNull(LevelUp.next(before, after))
    }

    @Test
    fun `one run can beat several records and they come together, most important first`() {
        val before = milestones(listOf(run("a", 9, 10.0, minutes = 60, climb = 20.0)))
        val after = milestones(listOf(run("a", 9, 10.0, minutes = 60, climb = 20.0), run("b", 0, 12.0, minutes = 80, climb = 90.0)))
        val record = assertIs<LevelUp.Records>(LevelUp.next(before, after))
        assertEquals(
            listOf(RecordKind.LONGEST_DISTANCE, RecordKind.LONGEST_DURATION, RecordKind.MOST_ELEVATION),
            record.events.map { it.kind },
        )
    }

    @Test
    fun `a run that does not beat anything is quiet`() {
        val before = milestones(listOf(run("a", 9, 10.0)))
        val after = milestones(listOf(run("a", 9, 10.0), run("b", 0, 8.0)))
        assertNull(LevelUp.next(before, after))
    }

    @Test
    fun `a tie is not a record`() {
        val before = milestones(listOf(run("a", 9, 10.0)))
        val after = milestones(listOf(run("a", 9, 10.0), run("b", 0, 10.0)))
        assertNull(LevelUp.next(before, after))
    }

    @Test
    fun `a faster pace over a kilometre or more is a record, a sprint of 800 metres is not`() {
        val before = milestones(listOf(run("a", 9, 10.0, minutes = 60)))
        val quick = milestones(listOf(run("a", 9, 10.0, minutes = 60), run("b", 0, 5.0, minutes = 25)))
        val fast = assertIs<LevelUp.Records>(LevelUp.next(before, quick))
        assertEquals(listOf(RecordKind.FASTEST_PACE), fast.events.map { it.kind })
        val sprint = milestones(listOf(run("a", 9, 10.0, minutes = 60), run("c", 0, 0.8, minutes = 2)))
        assertNull(LevelUp.next(before, sprint))
    }

    @Test
    fun `an old run that turns up late stays quiet`() {
        val before = milestones(listOf(run("a", 20, 10.0)))
        val after = milestones(listOf(run("a", 20, 10.0), run("late", 10, 15.0)))
        assertNull(LevelUp.next(before, after), "ten days old: that is history, not a workout")
    }

    @Test
    fun `deleting the best run does not make the next one a record`() {
        val before = milestones(listOf(run("a", 9, 10.0), run("big", 3, 21.0), run("c", 1, 15.0)))
        val after = milestones(listOf(run("a", 9, 10.0), run("c", 1, 15.0)))
        assertNull(LevelUp.next(before, after), "c was there before: nothing new happened")
    }

    @Test
    fun `a big import stays quiet even when it holds records`() {
        val many = arrayOf(TrophyKey.FIRST_ACTIVITY, TrophyKey.RUN_5K, TrophyKey.RUN_10K, TrophyKey.VARIETY_3)
        val before = Milestones.of(achievements(0), listOf(run("a", 9, 10.0)), thisWeek(), goals, today)
        val after = Milestones.of(achievements(50, *many), listOf(run("a", 9, 10.0), run("b", 0, 30.0)), thisWeek(count = 3, km = 40.0, intensity = 200), goals, today)
        assertNull(LevelUp.next(before, after))
    }

    @Test
    fun `a trophy still wins over a record`() {
        val before = Milestones.of(achievements(150), listOf(run("a", 9, 10.0)), thisWeek(), goals, today)
        val after = Milestones.of(achievements(180, TrophyKey.RUN_5K), listOf(run("a", 9, 10.0), run("b", 0, 12.0)), thisWeek(), goals, today)
        assertEquals(LevelUp.Trophies(listOf(TrophyKey.RUN_5K)), LevelUp.next(before, after))
    }

    @Test
    fun `a record wins over a goal`() {
        val before = milestones(listOf(run("a", 9, 10.0)), thisWeek(count = 2, km = 18.0))
        val after = milestones(listOf(run("a", 9, 10.0), run("b", 0, 12.0)), thisWeek(count = 3, km = 30.0))
        assertIs<LevelUp.Records>(LevelUp.next(before, after))
    }

    @Test
    fun `the third activity of the week reaches that goal`() {
        val acts = listOf(run("a", 9, 10.0))
        val before = milestones(acts, thisWeek(count = 2, km = 8.0))
        val after = milestones(acts, thisWeek(count = 3, km = 8.0))
        val up = assertIs<LevelUp.GoalsReached>(LevelUp.next(before, after))
        assertEquals(listOf(GoalKind.ACTIVITIES), up.kinds)
        assertEquals(Chiptune.GOAL, up.tune)
    }

    @Test
    fun `a goal that was reached before is not announced again`() {
        val acts = listOf(run("a", 9, 10.0))
        val before = milestones(acts, thisWeek(count = 3, km = 8.0))
        val after = milestones(acts, thisWeek(count = 4, km = 12.0))
        assertNull(LevelUp.next(before, after), "4 of 3 is still the same goal")
    }

    @Test
    fun `two goals reached by one run come together in the order of the cards`() {
        val acts = listOf(run("a", 9, 10.0))
        val before = milestones(acts, thisWeek(count = 2, km = 15.0, intensity = 120))
        val after = milestones(acts, thisWeek(count = 3, km = 25.0, intensity = 160))
        val up = assertIs<LevelUp.GoalsReached>(LevelUp.next(before, after))
        assertEquals(listOf(GoalKind.INTENSITY, GoalKind.DISTANCE, GoalKind.ACTIVITIES), up.kinds)
    }

    @Test
    fun `a new week starts from nothing, so a goal reached in it counts again`() {
        val acts = listOf(run("a", 9, 10.0))
        val lastWeek = WeeklySummary(weekStart = monday.minusWeeks(1), weekEnd = monday.minusDays(1), activityCount = 5, totalDistanceM = 50_000.0, intensityMinutes = 300)
        val before = Milestones.of(achievements(), acts, lastWeek, goals, monday.minusDays(1))
        val after = Milestones.of(achievements(), acts, thisWeek(count = 3, km = 25.0, intensity = 170), goals, today)
        val up = assertIs<LevelUp.GoalsReached>(LevelUp.next(before, after))
        assertEquals(3, up.kinds.size)
    }

    @Test
    fun `lowering a goal in the settings is not a workout`() {
        val acts = listOf(run("a", 9, 10.0))
        val before = milestones(acts, thisWeek(count = 2, km = 8.0))
        val after = milestones(acts, thisWeek(count = 2, km = 8.0), goals = goals.copy(activities = 2))
        assertNull(LevelUp.next(before, after))
    }

    @Test
    fun `a goal that is switched off is never reached`() {
        val acts = listOf(run("a", 9, 10.0))
        val off = WeeklyGoals(intensityMinutes = 0, distanceKm = 0, activities = 0)
        val before = milestones(acts, thisWeek(), goals = off)
        val after = milestones(acts, thisWeek(count = 5, km = 90.0, intensity = 400), goals = off)
        assertNull(LevelUp.next(before, after))
    }

    @Test
    fun `only recent records are kept, so the snapshot stays small`() {
        val activities = (0..400L).map { run("r$it", it, 5.0 + (400 - it) * 0.01) }
        val snapshot = milestones(activities)
        assertTrue(snapshot.recentActivityIds.size <= 8, "a week of ids, not ${snapshot.recentActivityIds.size}")
        assertTrue(snapshot.recentRecords.all { it.date >= today.minusDays(Milestones.RECENT_DAYS) })
    }

    @Test
    fun `a trophy or a level on their own still work through next`() {
        val before = Milestones.of(achievements(390), emptyList(), thisWeek(), goals, today)
        val after = Milestones.of(achievements(410), emptyList(), thisWeek(), goals, today)
        assertEquals(LevelUp.Level(3), LevelUp.next(before, after))
    }

    private inline fun <reified T : LevelUp> assertIs(value: LevelUp?): T {
        assertTrue(value is T, "expected ${T::class.simpleName}, got $value")
        return value
    }
}
