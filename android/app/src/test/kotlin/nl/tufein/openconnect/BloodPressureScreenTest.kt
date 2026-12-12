package nl.tufein.openconnect

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import nl.tufein.openconnect.core.BloodPressure
import nl.tufein.openconnect.core.BloodPressureReading
import nl.tufein.openconnect.core.BpProblem
import nl.tufein.openconnect.ui.BloodPressureCard
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.bpDeleteTag
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals

/** v1.41.0 (D5): the Blood pressure card on the Health tab. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class BloodPressureScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private fun has(text: String, substring: Boolean = true) = rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun theLatestTheAverageAndTheLastReadingsAreShownAndARowCanBeRemoved() {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val morning = today.atTime(7, 0).atZone(zone).toInstant().let { if (it > now) it.minusSeconds(86_400) else it }
        val evening = morning.minusSeconds(11 * 3600L) // 20:00 the evening before
        val readings = listOf(
            BloodPressureReading(evening, 122, 78, null, BloodPressureReading.SOURCE_HEALTH_CONNECT),
            BloodPressureReading(morning, 142, 88, 70),
        )
        val removed = mutableListOf<Instant>()
        rule.setContent {
            OpenConnectTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BloodPressureCard(BloodPressure.summary(readings, now, zone), readings.sortedByDescending { it.time }, null, { _, _, _ -> }, { removed += it })
                }
            }
        }
        rule.waitUntil(10_000) { has("Blood pressure") }
        rule.waitUntil(10_000) { has("142/88", substring = false) }
        rule.waitUntil(10_000) { has("High · pulse 70") }
        rule.waitUntil(10_000) { has("Last 30 days: 2 readings, on average 132/83 (Raised)") }
        rule.waitUntil(10_000) { has("mornings 142/88 · evenings 122/78") }
        rule.waitUntil(10_000) { has("122/78 · Health Connect") }
        rule.waitUntil(10_000) { has("ESC 2024") && has("not a diagnosis") }
        rule.onNodeWithTag(bpDeleteTag(evening)).performClick()
        rule.waitUntil(10_000) { removed == listOf(evening) }
    }

    @Test
    fun typingAReadingSavesTheThreeNumbersAndARefusalSaysWhy() {
        val saved = mutableListOf<Triple<Int, Int, Int?>>()
        rule.setContent {
            OpenConnectTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    BloodPressureCard(null, emptyList(), BpProblem.SYSTOLIC_NOT_ABOVE_DIASTOLIC, { s, d, p -> saved += Triple(s, d, p) }, {})
                }
            }
        }
        rule.waitUntil(10_000) { has("Type a reading below") }
        rule.waitUntil(10_000) { has("The upper number must be higher than the lower one. Nothing was saved.") }
        rule.onNodeWithTag("bp-systolic").performTextInput("12a8")
        rule.onNodeWithTag("bp-diastolic").performTextInput("82")
        rule.onNodeWithTag("bp-save").performClick()
        rule.waitUntil(10_000) { saved.isNotEmpty() }
        assertEquals(listOf(Triple<Int, Int, Int?>(128, 82, null)), saved, "letters are left out and the pulse is optional")
    }
}
