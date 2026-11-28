package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.formats.Formats
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.35.0 (E4): the trash keeps a deleted activity 30 days, puts it back whole, and keeps syncs from fetching it again. */
class TrashTest {
    private val start = Instant.parse("2026-11-20T07:00:00Z")
    private val now = Instant.parse("2026-11-28T20:00:00Z")
    private val run = TestData.activity(id = "garmin:1", start = start, n = 60, track = TestData.track(60, start))
    private val ride = TestData.activity(id = "watch:2", start = start.plusSeconds(86_400), n = 30, track = TestData.track(30, start.plusSeconds(86_400)))

    @Test
    fun aTrashedActivityLeavesTheListAndComesBackWholeWithItsTrack() {
        val repo = InMemoryRepository()
        repo.upsertActivity(run)
        assertTrue(repo.trashActivity("garmin:1", now))
        assertNull(repo.getActivity("garmin:1"))
        assertTrue(repo.listActivities().isEmpty())
        val listed = repo.listTrash().single()
        assertEquals("garmin:1", listed.activity.id)
        assertEquals(now, listed.trashedAt)
        assertTrue(listed.activity.track.isEmpty(), "listings leave the track out")

        assertTrue(repo.restoreActivity("garmin:1"))
        assertEquals(run, repo.getActivity("garmin:1"), "track, name and sport as they were")
        assertTrue(repo.listTrash().isEmpty())
        assertFalse(repo.restoreActivity("garmin:1"), "it is no longer in the trash")
        assertFalse(repo.trashActivity("nothing", now), "there is no such activity")
    }

    @Test
    fun theTrashListsTheMostRecentlyDeletedFirst() {
        val repo = InMemoryRepository()
        repo.upsertActivity(run)
        repo.upsertActivity(ride)
        repo.trashActivity("watch:2", now.minusSeconds(3600))
        repo.trashActivity("garmin:1", now)
        assertEquals(listOf("garmin:1", "watch:2"), repo.listTrash().map { it.activity.id })
    }

    @Test
    fun purgingRemovesOnlyWhatIsDueAndNullEmptiesTheTrash() {
        val repo = InMemoryRepository()
        repo.upsertActivity(run)
        repo.upsertActivity(ride)
        repo.trashActivity("garmin:1", now.minus(Duration.ofDays(31)))
        repo.trashActivity("watch:2", now.minus(Duration.ofDays(2)))
        assertEquals(listOf("garmin:1"), repo.purgeTrash(Trash.dueBefore(now)))
        assertEquals(listOf("watch:2"), repo.listTrash().map { it.activity.id })
        assertEquals(listOf("watch:2"), repo.purgeTrash(null))
        assertTrue(repo.listTrash().isEmpty())
        assertTrue(repo.purgeTrash(null).isEmpty())
    }

    @Test
    fun storingTheSameIdAgainTakesItOutOfTheTrash() {
        val repo = InMemoryRepository()
        repo.upsertActivity(run)
        repo.trashActivity("garmin:1", now)
        repo.upsertActivity(run.copy(name = "From a backup"))
        assertTrue(repo.listTrash().isEmpty(), "an id is in one place only")
        assertEquals("From a backup", repo.getActivity("garmin:1")?.name)
    }

    @Test
    fun daysLeftRoundsUpAndStopsAtZero() {
        val item = TrashedActivity(run, now)
        assertEquals(30, Trash.daysLeft(item, now))
        assertEquals(30, Trash.daysLeft(item, now.plusSeconds(60)), "29 days and some hours is still day 30")
        assertEquals(1, Trash.daysLeft(item, now.plus(Duration.ofDays(29)).plusSeconds(1)))
        assertEquals(0, Trash.daysLeft(item, now.plus(Duration.ofDays(30))))
        assertEquals(0, Trash.daysLeft(item, now.plus(Duration.ofDays(40))))
        assertEquals(now.plus(Duration.ofDays(30)), item.goneAt)
    }

    @Test
    fun anActivityNearbyCountsWhetherItIsHereOrInTheTrash() {
        val repo = InMemoryRepository()
        assertFalse(repo.hasActivityNear(start.plusSeconds(30), 120))
        repo.upsertActivity(run)
        assertTrue(repo.hasActivityNear(start.plusSeconds(30), 120))
        repo.trashActivity("garmin:1", now)
        assertTrue(repo.hasActivityNear(start.plusSeconds(30), 120), "the trash counts")
        assertFalse(repo.hasActivityNear(start.plusSeconds(600), 120), "ten minutes later is another activity")
        repo.purgeTrash(null)
        assertFalse(repo.hasActivityNear(start.plusSeconds(30), 120), "gone for good is as if it was never there")
    }

    @Test
    fun clearingEverythingEmptiesTheTrashToo() {
        val repo = InMemoryRepository()
        repo.upsertActivity(run)
        repo.trashActivity("garmin:1", now)
        repo.clearAll()
        assertTrue(repo.listTrash().isEmpty())
    }

    @Test
    fun anArchiveImportLeavesATrashedActivityInTheTrash() {
        val repo = InMemoryRepository()
        val file = Formats.export(run, "fit").bytes
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("activities/1.fit"))
            z.write(file)
            z.closeEntry()
        }
        val first = ArchiveImport.import(ByteArrayInputStream(out.toByteArray()), "export.zip", repo, ArchiveImport.Limits())
        assertEquals(1, first.imported)
        val id = repo.listActivities().single().id
        repo.trashActivity(id, now)

        val again = ArchiveImport.import(ByteArrayInputStream(out.toByteArray()), "export.zip", repo, ArchiveImport.Limits())
        assertEquals(0, again.imported)
        assertEquals(1, again.alreadyThere)
        assertTrue(repo.listActivities().isEmpty(), "still deleted")
        assertNotNull(repo.listTrash().singleOrNull { it.activity.id == id })
    }
}
