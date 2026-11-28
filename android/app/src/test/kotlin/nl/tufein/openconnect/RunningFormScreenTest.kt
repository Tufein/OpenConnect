package nl.tufein.openconnect

import android.content.Context
import androidx.compose.ui.test.performClick
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.data.SettingsStore
import nl.tufein.openconnect.data.SqliteRepository
import nl.tufein.openconnect.watch.FakeBle
import nl.tufein.openconnect.watch.FakeUsb
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.sin
import kotlin.test.assertTrue

/**
 * v1.19.0 on the JVM: the running-form card (grade-adjusted pace, cadence, stride), the kilometres set against your other
 * runs on the same route, and the intervals found in an interval session.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class RunningFormScreenTest : AppTestBase() {
    private val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)

    /** A 5 km run east along a gentle hill, one point every 10 m, taking [minutes], with a cadence of 86 per foot. */
    private fun hillRun(id: String, name: String, daysAgo: Long, minutes: Int): Activity {
        val start = now.minus(daysAgo, ChronoUnit.DAYS)
        val total = 500
        val track = (0..total).map {
            TrackPoint(
                time = start.plusMillis((minutes * 60_000L * it / total)),
                lat = 52.0,
                lon = 5.0 + 5000.0 / 68_000.0 * it / total,
                ele = 10.0 + 8.0 * sin(it * Math.PI / total),
                hr = 150,
                cadence = 86,
            )
        }
        return Activity(id = id, name = name, sport = Sport.RUNNING, startTime = start, durationS = minutes * 60.0, distanceM = 5000.0, track = track)
    }

    /** Warm-up, five 3-minute efforts with 2-minute jogs and a cool-down, from distances only (no positions). */
    private fun intervalRun(): Activity {
        val start = now.minus(2, ChronoUnit.DAYS)
        val pieces = listOf(3.0 to 600) + (1..5).flatMap { listOf(4.5 to 180, 2.5 to 120) } + listOf(2.8 to 300)
        val track = ArrayList<TrackPoint>()
        var d = 0.0
        var s = 0
        track += TrackPoint(time = start, distanceM = 0.0, hr = 150)
        for ((speed, seconds) in pieces) repeat(seconds) {
            s++
            d += speed
            track += TrackPoint(time = start.plusSeconds(s.toLong()), distanceM = d, hr = if (speed > 4) 175 else 150)
        }
        return Activity(id = "iv", name = "Track night", sport = Sport.RUNNING, startTime = start, durationS = s.toDouble(), distanceM = d, track = track)
    }

    private fun launchWithRuns() = launchFresh { app ->
        val container = AppContainer(
            SqliteRepository(app),
            SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) }),
            FakeUsb { error("no watch in this test") },
            FakeBle(),
        )
        app.containerOverride = container
        container.repository.upsertActivity(hillRun("a", "Park loop A", 9, 26))
        container.repository.upsertActivity(hillRun("b", "Park loop B", 5, 31))
        container.repository.upsertActivity(hillRun("c", "Park loop C", 1, 28))
        container.repository.upsertActivity(intervalRun())
    }

    @Test
    fun aRunShowsItsFlatPaceCadenceAndStrideAndHowItWentAgainstTheSameRoute() {
        launchWithRuns()
        tab("Activities").performClick()
        waitForText("Park loop C")
        clickText("Park loop C")
        scrollToText("Running form")
        scrollToText("Grade-adjusted pace")
        // 86 per foot is 172 steps a minute.
        scrollToText("172 spm")
        scrollToText("Stride length")
        shot("93-running-form")
        scrollToText("Against your other runs here")
        scrollToText("Your best on this route", substring = true)
        scrollToText("The run before this one", substring = true)
        shot("94-splits-vs")
    }

    @Test
    fun anIntervalSessionIsRecognisedAndASteadyRunIsNot() {
        launchWithRuns()
        tab("Activities").performClick()
        waitForText("Track night")
        clickText("Track night")
        scrollToText("Intervals found")
        scrollToText("5 hard efforts", substring = true)
        scrollToText("Warm-up")
        scrollToText("Cool-down")
        shot("95-intervals")
    }

    @Test
    fun aSteadyRunHasNoIntervalCard() {
        launchWithRuns()
        tab("Activities").performClick()
        waitForText("Park loop A")
        clickText("Park loop A")
        scrollToText("Running form")
        assertTrue(!hasText("Intervals found", substring = false))
    }
}
