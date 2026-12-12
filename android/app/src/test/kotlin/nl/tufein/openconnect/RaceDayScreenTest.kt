package nl.tufein.openconnect

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText as hasTextMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToNode
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.RaceDay
import nl.tufein.openconnect.core.RaceDistance
import nl.tufein.openconnect.core.RaceGoal
import nl.tufein.openconnect.core.RaceResult
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.PlanContent
import nl.tufein.openconnect.ui.PlanState
import nl.tufein.openconnect.ui.RACE_RESULT_TAG
import nl.tufein.openconnect.ui.RACE_WEEK_TAG
import nl.tufein.openconnect.ui.RaceResultCard
import nl.tufein.openconnect.ui.RaceWeekCard
import nl.tufein.openconnect.ui.raceBandTag
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** v1.37.0 (C9): the race week card with countdown and pace band, race day, and the result card. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class RaceDayScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val raceDay = LocalDate.parse("2026-12-06")
    private val tenK = RaceGoal(raceDay, RaceDistance.K10, 50 * 60)
    private val half = RaceGoal(raceDay, RaceDistance.HALF, 2 * 3600)

    private fun race(km: Double, seconds: Double) =
        Activity("watch:race", "watch", name = "Race", sport = Sport.RUNNING, startTime = Instant.parse("2026-12-06T09:00:00Z"), durationS = seconds, distanceM = km * 1000)

    private fun scrolling(content: @androidx.compose.runtime.Composable () -> Unit) = rule.setContent {
        OpenConnectTheme { Column(Modifier.verticalScroll(rememberScrollState())) { content() } }
    }

    @Test
    fun theRaceWeekCountsDownAndShowsTheTargetHalfwayAndAMarkEveryKilometre() {
        scrolling { RaceWeekCard(assertNotNull(RaceDay.week(tenK, raceDay.minusDays(3)))) }
        waitForText("Race week")
        waitForText("3 days to your 10 km")
        waitForText("Target 50:00, 5:00 per km. Halfway at 25:00.")
        waitForText("1 km")
        waitForText("5:00")
        waitForText("9 km")
        waitForText("45:00")
        waitForText("Finish")
        waitForText("50:00")
        waitForText("rest the day before", substring = true)
        waitForText("moves no missed training into your taper", substring = true)
        assertTrue(has(raceBandTag(9)) && !has(raceBandTag(10)), "ten marks for ten kilometres")
    }

    @Test
    fun theDayBeforeSaysTomorrowAndRaceDaySaysGoodLuck() {
        scrolling {
            RaceWeekCard(assertNotNull(RaceDay.week(half, raceDay.minusDays(1))))
            RaceWeekCard(assertNotNull(RaceDay.week(tenK, raceDay)))
        }
        waitForText("Tomorrow: your Half marathon")
        waitForText("Halfway at 1:00:00", substring = true)
        waitForText("20 km")
        waitForText("Today: your 10 km. Good luck!")
    }

    @Test
    fun theResultSaysHowMuchFasterOrSlowerOrHowToGetTheRunHere() {
        scrolling {
            RaceResultCard(RaceResult(tenK, race(10.08, 2952.0), 2952, -48))
            RaceResultCard(RaceResult(half, race(21.3, 7350.0), 7350, 150))
            RaceResultCard(RaceResult(tenK.copy(distance = RaceDistance.K5, targetSeconds = 1500), null, null, null))
        }
        waitForText("10 km on Dec 6, 2026: 49:12 for 10.08 km (target 50:00)")
        waitForText("0:48 faster than your target. Well run!")
        waitForText("2:30 slower than your target", substring = true)
        waitForText("No run of about 5 km on Dec 6, 2026 yet", substring = true)
    }

    @Test
    fun onThePlanTabTheRaceCardComesFirstAndTheResultReplacesTheRaceWeek() {
        val state = androidx.compose.runtime.mutableStateOf(PlanState(loaded = true, raceWeek = RaceDay.week(tenK, raceDay)))
        rule.setContent {
            OpenConnectTheme { PlanContent(state.value, { _, _, _ -> }, {}, {}, {}, {}, {}, PaddingValues()) }
        }
        rule.waitUntil(10_000) { has(RACE_WEEK_TAG) }
        state.value = state.value.copy(raceResult = RaceResult(tenK, race(10.0, 3000.0), 3000, 0))
        rule.waitUntil(10_000) { has(RACE_RESULT_TAG) && !has(RACE_WEEK_TAG) }
        waitForText("Exactly on your target. Well run!")
    }

    private fun has(tag: String): Boolean = rule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun hasText(text: String, substring: Boolean = false): Boolean =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun waitForText(text: String, substring: Boolean = false) {
        if (!hasText(text, substring)) {
            val scrollers = rule.onAllNodes(hasScrollAction()).fetchSemanticsNodes()
            if (scrollers.isNotEmpty()) runCatching { rule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasTextMatcher(text, substring)) }.onFailure { }
        }
        rule.waitUntil(10_000) { hasText(text, substring) }
    }
}
