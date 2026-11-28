package nl.tufein.openconnect

import android.content.Context
import androidx.compose.ui.test.performClick
import nl.tufein.openconnect.core.DailySummary
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertFalse

/**
 * v1.21.0 (D1, D2, D6) on the JVM: under the charts of the Health tab, your own normal HRV band, breathing and blood oxygen as a
 * trend, and steps, sleep and resting heart rate year after year. The days are made here, so every number is known.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class HealthYearsScreenTest : AppTestBase() {
    private val today = LocalDate.now(ZoneOffset.UTC)
    private val year = today.year

    private fun block(y: Int, steps: Int, resting: Int) =
        (0 until 30).map { DailySummary(LocalDate.of(y, 1, 1).plusDays(it.toLong()), steps = steps, restingHr = resting) }

    /** Three years of 30 days each (steps 5,000, 7,000 and 9,000), and 56 recent days with HRV, breathing and oxygen. */
    private fun launchWithHistory(sensors: Boolean = true) = launchFresh { app ->
        val container = AppContainer(
            SqliteRepository(app),
            SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) }),
            FakeUsb { error("no watch in this test") },
            FakeBle(),
        )
        app.containerOverride = container
        val repo = container.repository
        (block(year - 2, 5000, 64) + block(year - 1, 7000, 60) + block(year, 9000, 58)).forEach { repo.upsertDaily(it) }
        for (offset in 0..55) {
            val day = today.minusDays(offset.toLong())
            repo.upsertDaily(
                if (!sensors) {
                    // A watch that reports steps only: the Health tab has days, but no HRV, breathing or oxygen to judge.
                    DailySummary(day, steps = 8000)
                } else {
                    val sensor = offset < 7
                    DailySummary(
                        day,
                        hrvMs = if (offset >= 14) 60 + (if (offset % 2 == 0) 5 else -5) else 40,
                        spo2Avg = if (sensor) 94 else 96,
                        spo2Min = if (offset == 3) 85 else if (sensor) 92 else null,
                        respirationAvg = if (sensor) 15.5 else 14.0,
                    )
                },
            )
        }
    }

    @Test
    fun theHealthTabShowsTheNormalHrvBandBreathingAndTheYears() {
        launchWithHistory()
        tab("Health").performClick()

        scrollToText("HRV against your normal")
        scrollToText("Your normal band: 55 to 65 ms")
        scrollToText("Last night: 40 ms, below your band.")
        scrollToText("Of the last 14 nights: 14 below, 0 in, 0 above.")
        shot("99-hrv-band")

        scrollToText("Breathing and blood oxygen")
        scrollToText("Breathing: 15.5 breaths a minute over the last week; normal is 14.0: higher.")
        scrollToText("Blood oxygen: 94.0 percent over the last week; normal is 96.0: lower.")
        scrollToText("Lowest blood oxygen this week: 85 percent.")
        scrollToText("Days this week with a reading under 90 percent: 1.")
        shot("100-breathing")

        scrollToText("Health through the years")
        scrollToText("$year: 9,000 steps a day", substring = true)
        scrollToText("${year - 1}: 7,000 steps a day", substring = true)
        scrollToText("${year - 2}: 5,000 steps a day", substring = true)
        scrollToText("$year against ${year - 1}: +2,000 steps a day", substring = true)
        scrollToText("-2.0 bpm resting", substring = true)
        shot("101-health-years")
    }

    @Test
    fun withoutEnoughNightsThereIsNoBandAndNoGuess() {
        launchWithHistory(sensors = false)
        tab("Health").performClick()
        // Steps alone: the years show, and there is no band and no breathing card to guess at.
        scrollToText("Health through the years")
        assertFalse(hasText("HRV against your normal", substring = false))
        assertFalse(hasText("Breathing and blood oxygen", substring = false))
    }
}
