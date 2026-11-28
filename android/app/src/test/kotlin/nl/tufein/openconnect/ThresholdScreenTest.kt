package nl.tufein.openconnect

import android.content.Context
import androidx.compose.ui.test.onNodeWithText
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
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * v1.20.0 (C3, C4, C5) on the JVM: the threshold heart rate, the pace zones and the training paces on the Zones tab, the
 * pace zones of one run, and the training status on the Form tab. The runs are made here, so every number is known: four
 * runs of 30 minutes at 3.4 m/s and 165 bpm over the last three weeks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class ThresholdScreenTest : AppTestBase() {
    /** A run that started [daysAgo] days ago at six in the morning, one sample every five seconds. */
    private fun run(name: String, daysAgo: Long, seconds: Int, hr: Int = 165, speed: Double = 3.4): Activity {
        val start = LocalDate.now(ZoneOffset.UTC).minusDays(daysAgo).atTime(6, 0).toInstant(ZoneOffset.UTC)
        val track = (0..seconds step 5).map { s -> TrackPoint(time = start.plusSeconds(s.toLong()), hr = hr, distanceM = s * speed) }
        return Activity(
            id = name,
            source = "test",
            name = name,
            sport = Sport.RUNNING,
            startTime = start,
            durationS = seconds.toDouble(),
            distanceM = seconds * speed,
            avgHr = hr,
            maxHr = 185,
            track = track,
        )
    }

    private fun launchWith(vararg runs: Activity) = launchFresh { app ->
        val container = AppContainer(
            SqliteRepository(app),
            SettingsStore(app, secure = { app.getSharedPreferences("secure-test", Context.MODE_PRIVATE) }),
            FakeUsb { error("no watch in this test") },
            FakeBle(),
        )
        app.containerOverride = container
        for (r in runs) container.repository.upsertActivity(r)
    }

    private val fourRuns = arrayOf(run("Tempo run A", 2, 1800), run("Tempo run B", 9, 1800), run("Tempo run C", 16, 1800), run("Tempo run D", 23, 1800))

    private fun openZones() {
        tab("Insights").performClick()
        waitForText("More")
        clickChip("More")
        clickChip("Zones")
        waitForText("Maximum heart rate")
    }

    @Test
    fun theZonesTabShowsTheThresholdThePaceZonesAndThePaces() {
        launchWith(*fourRuns)
        openZones()

        scrollToText("Threshold heart rate")
        scrollToText("157 bpm") // 95 percent of the 165 bpm the runs held
        scrollToText("From your best 20 minutes: 165 bpm on average", substring = true)
        assertFalse(hasText("That run was not hard", substring = true), "165 of 185 is a hard effort, so there is no floor warning")
        scrollToText("Zone 5: 157 bpm and up")
        shot("94-threshold")

        scrollToText("Pace zones")
        scrollToText("Threshold pace", substring = true)
        scrollToText("Zone 1, Recovery: slower than", substring = true)
        scrollToText("Zone 5, Hard: faster than", substring = true)
        scrollToText("P3") // the runs were at 94 percent of threshold speed: steady, zone 3
        shot("95-pace-zones")

        scrollToText("Training paces")
        scrollToText("From your VO2max of", substring = true)
        scrollToText("Marathon:", substring = true)
        scrollToText("Repetitions:", substring = true)
        scrollToText("Jack Daniels", substring = true)
        shot("96-training-paces")
    }

    @Test
    fun withoutALongHardRunTheThresholdSaysWhatIsNeeded() {
        launchWith(run("Short run", 2, 600))
        openZones()

        scrollToText("Threshold heart rate")
        scrollToText("No estimate yet", substring = true)
        assertFalse(hasText("Pace zones", substring = false), "one short run is not enough for a VO2max, so no pace zones either")
        assertFalse(hasText("Training paces", substring = false))
    }

    @Test
    fun aRunShowsItsTimeInThePaceZones() {
        launchWith(*fourRuns)
        tab("Activities").performClick()
        waitForText("Tempo run A")
        clickText("Tempo run A")
        waitForText("Distance")
        scrollToText("Time in pace zones")
        scrollToText("Zones from a threshold pace of", substring = true)
        assertTrue(hasText("P1", substring = false))
        shot("97-activity-pace-zones")
    }

    @Test
    fun theFormTabShowsTheTrainingStatusWithItsReasons() {
        launchWith(*fourRuns)
        tab("Insights").performClick()
        waitForText("Form")
        rule.onNodeWithText("Form").performClick()
        scrollToText("Training status")
        // Four equal weeks of load against four equal VO2max estimates: a normal load and a fitness that holds.
        scrollToText("Maintaining")
        scrollToText("This week's load is", substring = true)
        scrollToText("Your VO2max estimate is about the same as eight weeks ago.")
        scrollToText("Not Garmin's Training Status", substring = true)
        shot("98-training-status")
    }
}
