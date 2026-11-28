package nl.tufein.openconnect

import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.core.AutomationSummary
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertTrue

/** v1.30.0 (K3) in the real Settings screen: the card says who can read the summary, and the switch sends it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class SettingsAutomationTest : AppTestBase() {
    @Test
    fun theCardSaysWhoCanReadItAndTheSwitchSendsTheSummary() {
        val app = ApplicationProvider.getApplicationContext<OpenConnectApp>()
        launchFresh()
        shadowOf(app).clearBroadcastIntents()
        tab("Settings").performClick()
        scrollToText("Tasker and Home Assistant")
        // Folded at first: nothing about it shows until it is opened.
        if (!hasText("Share the summary", substring = false)) clickText("Tasker and Home Assistant")
        scrollToText("Any app on this phone that listens for it can read it", substring = true)
        assertTrue(hasText(AutomationSummary.ACTION, substring = true))
        assertTrue(shadowOf(app).broadcastIntents.none { it.action == AutomationSummary.ACTION }, "off until switched on")

        clickTag("automation-switch")
        rule.waitUntil(15_000) { shadowOf(app).broadcastIntents.any { it.action == AutomationSummary.ACTION } }
        val intent = shadowOf(app).broadcastIntents.last { it.action == AutomationSummary.ACTION }
        assertTrue(intent.getIntExtra("version", -1) == AutomationSummary.VERSION)
    }
}
