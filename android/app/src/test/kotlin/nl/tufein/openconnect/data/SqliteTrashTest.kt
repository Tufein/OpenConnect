package nl.tufein.openconnect.data

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.TrackPoint
import nl.tufein.openconnect.core.Trash
import nl.tufein.openconnect.core.hasActivityNear
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.35.0 (E4): the trash on the real SQLite database: rows move whole, purge by age, and an id lives in one place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SqliteTrashTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "trash-test.db"
    private val start = Instant.parse("2026-11-20T07:00:00Z")
    private val now = Instant.parse("2026-11-28T20:00:00Z")

    private fun run(id: String, offset: Long = 0) = Activity(
        id = id, source = "garmin", externalId = "99", name = "Morning run", sport = Sport.RUNNING,
        startTime = start.plusSeconds(offset), durationS = 1800.0, distanceM = 7200.0, elevationGainM = 31.0,
        avgHr = 150, maxHr = 175, calories = 420, deviceName = "fenix 8",
        track = (0 until 30).map { TrackPoint(time = start.plusSeconds(offset + it * 10L), lat = 52.0 + it * 1e-4, lon = 5.0, hr = 140 + it) },
    )

    @After
    fun clean() {
        context.deleteDatabase(name)
    }

    @Test
    fun anActivityGoesToTheTrashAndComesBackByteForByte() {
        val repo = SqliteRepository(context, name)
        repo.upsertActivity(run("garmin:1"))
        val before = repo.getActivity("garmin:1")
        assertTrue(repo.trashActivity("garmin:1", now))
        assertNull(repo.getActivity("garmin:1"))
        assertEquals(0, repo.countActivities())
        val listed = repo.listTrash().single()
        assertEquals(now, listed.trashedAt)
        assertEquals("fenix 8", listed.activity.deviceName)
        assertTrue(listed.activity.track.isEmpty())
        assertTrue(repo.hasActivityNear(start.plusSeconds(60), 120), "a sync sees it")

        assertTrue(repo.restoreActivity("garmin:1"))
        assertEquals(before, repo.getActivity("garmin:1"))
        assertTrue(repo.listTrash().isEmpty())
        assertFalse(repo.restoreActivity("garmin:1"))
        assertFalse(repo.trashActivity("missing", now))
        repo.close()
    }

    @Test
    fun purgeRemovesWhatIsDueAndReturnsTheIds() {
        val repo = SqliteRepository(context, name)
        repo.upsertActivity(run("old", 0))
        repo.upsertActivity(run("new", 86_400))
        repo.trashActivity("old", now.minus(Duration.ofDays(31)))
        repo.trashActivity("new", now.minus(Duration.ofDays(1)))
        assertEquals(listOf("new", "old"), repo.listTrash().map { it.activity.id }, "most recently deleted first")
        assertEquals(listOf("old"), repo.purgeTrash(Trash.dueBefore(now)))
        assertEquals(listOf("new"), repo.listTrash().map { it.activity.id })
        assertFalse(repo.trashHolds(start.minusSeconds(60), start.plusSeconds(60)), "gone for good")
        assertEquals(listOf("new"), repo.purgeTrash(null))
        assertTrue(repo.listTrash().isEmpty())
        repo.close()
    }

    @Test
    fun storingTheIdAgainTakesItOutOfTheTrashAndClearAllEmptiesIt() {
        val repo = SqliteRepository(context, name)
        repo.upsertActivity(run("garmin:1"))
        repo.trashActivity("garmin:1", now)
        repo.upsertActivity(run("garmin:1").copy(name = "From a backup"))
        assertTrue(repo.listTrash().isEmpty())
        assertEquals("From a backup", repo.getActivity("garmin:1")?.name)

        repo.trashActivity("garmin:1", now)
        repo.clearAll()
        assertTrue(repo.listTrash().isEmpty())
        repo.close()
    }
}
