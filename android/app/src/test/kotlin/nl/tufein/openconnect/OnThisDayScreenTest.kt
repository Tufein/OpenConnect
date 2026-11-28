package nl.tufein.openconnect

import android.content.Context
import androidx.compose.ui.test.performClick
import nl.tufein.openconnect.core.ManualActivity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** v1.18.0 (E7): the front page shows what you did on this date in earlier years, and the switch under Appearance hides it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class OnThisDayScreenTest : AppTestBase() {
    private fun container(app: OpenConnectApp) = AppContainer(
        SqliteRepository(app),
        SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) }),
        FakeUsb { error("no watch in this test") },
        FakeBle(),
    )

    @Test
    fun homeShowsTheSameDateInAnEarlierYearUntilTheSwitchIsOff() {
        launchFresh { app -> app.containerOverride = container(app) }
        waitForText("Load demo data")
        val today = LocalDate.now()
        // On the 29th of February the same date only exists four years back.
        val years = if (today.monthValue == 2 && today.dayOfMonth == 29) 4 else 1
        scenario.onActivity {
            it.viewModel.addManualActivity(
                ManualActivity(Sport.RUNNING, today.minusYears(years.toLong()), minutes = 30, distanceKm = 5.0, name = "Same day, other year"),
            )
        }
        // The card sits below the first screenful of Home, and a lazy list only composes what is visible.
        scrollToText("On this day")
        scrollToText("Same day, other year")
        assertTrue(hasText("$years year", substring = true), "the card says how long ago it was")
        shot("92-home-on-this-day")

        tab("Settings").performClick()
        openAppearance()
        assertEquals(true, app().container.settings.homeOnThisDay, "on by default")
        clickText("On this day")
        rule.waitUntil(5_000) { !app().container.settings.homeOnThisDay }
        tab("Home").performClick()
        // Home keeps its scroll position; "Recent activities" is the section below where the card sat.
        scrollToText("Recent activities")
        rule.waitForIdle()
        assertTrue(!hasText("On this day", substring = false), "switched off, the card is gone")
    }

    private fun app() = androidx.test.core.app.ApplicationProvider.getApplicationContext<OpenConnectApp>()
}
