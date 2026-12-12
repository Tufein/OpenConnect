package nl.tufein.openconnect

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import nl.tufein.openconnect.core.SleepConsistency
import nl.tufein.openconnect.core.SleepRegularity
import nl.tufein.openconnect.core.SleepRegularityLevel
import nl.tufein.openconnect.core.SleepRhythm
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.SleepConsistencyCard
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** v1.46.0 (D3): the sleep rhythm card on Home shows the regularity when the nights know their times, and not otherwise. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class SleepRegularityCardTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val lengths = SleepConsistency(7.5, 20, 7.0, 8.0, 14, SleepRhythm.STEADY)

    @Test
    fun theCardShowsTheRegularityWithTheUsualTimes() {
        val regular = lengths.copy(regularity = SleepRegularity(84, 12, LocalTime.of(23, 15), LocalTime.of(7, 5), SleepRegularityLevel.REGULAR))
        rule.setContent { OpenConnectTheme { SleepConsistencyCard(regular) } }
        assertTrue(rule.onAllNodesWithText("Regularity 84 of 100: regular.", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("11:15", substring = true).fetchSemanticsNodes().isNotEmpty(), "the usual bedtime on the phone's clock")
        assertTrue(rule.onAllNodesWithText("12 pairs of days", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("not a medical norm", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun withoutTimesTheCardKeepsToLength() {
        rule.setContent { OpenConnectTheme { SleepConsistencyCard(lengths) } }
        assertEquals(0, rule.onAllNodesWithTag("sleep-regularity").fetchSemanticsNodes().size)
        assertTrue(rule.onAllNodesWithText("Steady", substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty())
    }
}
