package nl.tufein.openconnect

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import nl.tufein.openconnect.core.Course
import nl.tufein.openconnect.core.CoursePoint
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.RouteActions
import nl.tufein.openconnect.ui.RouteCard
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** v1.39.0 (B8): the route card on the Plan tab, before and after a GPX route is picked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class RouteScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val calls = mutableListOf<String>()
    private val actions = RouteActions(
        onPick = { calls += "pick" },
        onSport = { calls += "sport:${it.key}" },
        onSend = { calls += "send" },
        onSave = { calls += "save" },
        onClear = { calls += "clear" },
    )

    private fun hasText(text: String, substring: Boolean = false) =
        rule.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun withoutARouteTheCardExplainsAndOffersThePicker() {
        rule.setContent { OpenConnectTheme { RouteCard(null, actions) } }
        rule.waitUntil(10_000) { hasText("Routes for your watch") }
        rule.onNodeWithTag("route-pick").performClick()
        rule.waitUntil(10_000) { calls == listOf("pick") }
        assertEquals(false, hasText("To the watch (USB)"))
    }

    @Test
    fun aPickedRouteShowsItsLengthAndEveryActionReachesTheViewModel() {
        val course = Course("Rondje Bos", Sport.RUNNING, (0 until 11).map { CoursePoint(52.0 + it * 0.001, 5.0) })
        rule.setContent { OpenConnectTheme { RouteCard(course, actions) } }
        rule.waitUntil(10_000) { hasText("Rondje Bos: 1.11 km, 11 points") }
        rule.onNodeWithTag("route-sport-cycling").performClick()
        rule.onNodeWithTag("route-send").performClick()
        rule.onNodeWithTag("route-save").performClick()
        rule.onNodeWithTag("route-clear").performClick()
        rule.waitUntil(10_000) { calls.size == 4 }
        assertEquals(listOf("sport:cycling", "send", "save", "clear"), calls)
    }
}
