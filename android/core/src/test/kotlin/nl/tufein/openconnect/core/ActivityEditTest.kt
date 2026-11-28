package nl.tufein.openconnect.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.34.0 (E5): an activity's name, sport and note changed afterwards; where it came from stays. */
class ActivityEditTest {
    private val run = Activity(
        id = "garmin:42", source = "garmin", externalId = "42", name = "Morning Run", sport = Sport.RUNNING,
        startTime = Instant.parse("2026-11-28T07:00:00Z"), durationS = 1800.0, distanceM = 5000.0, avgHr = 140,
        deviceName = "fenix 8", track = listOf(TrackPoint(Instant.parse("2026-11-28T07:00:00Z"), 52.0, 4.0)),
    )

    @Test
    fun nameAndSportChangeAndEverythingElseStays() {
        val edited = ActivityEdit.apply(run, "  Hill   repeats ", Sport.HIKING)!!
        assertEquals("Hill repeats", edited.name, "spaces tidied")
        assertEquals(Sport.HIKING, edited.sport)
        assertEquals(run.copy(name = edited.name, sport = edited.sport), edited, "id, source, device, numbers and track stay")
    }

    @Test
    fun aBlankNameIsRefusedAndALongOneIsCut() {
        assertNull(ActivityEdit.apply(run, "   ", Sport.RUNNING), "an activity always keeps a name")
        assertEquals(ActivityEdit.MAX_NAME, ActivityEdit.apply(run, "x".repeat(500), Sport.RUNNING)!!.name.length)
    }

    @Test
    fun notesAreKeptPerActivityAndABlankNoteRemovesIt() {
        val notes = ActivityNotes().with("a", "  Legs heavy after the long ride  ").with("b", "PR!")
        assertEquals("Legs heavy after the long ride", notes.of("a"))
        assertEquals(null, notes.with("a", "   ").of("a"))
        assertEquals(ActivityNotes.MAX_LENGTH, ActivityNotes().with("a", "y".repeat(5000)).of("a")!!.length)
        assertEquals(notes, notes.without("nothing-here"))
        assertEquals(setOf("b"), notes.without("a").notes.keys)
    }

    @Test
    fun notesGoThereAndBackAndADamagedTextIsEmpty() {
        val notes = ActivityNotes().with("garmin:42", "Windy, \"quotes\" and\nnew lines").with("watch:1", "Easy")
        assertEquals(notes, ActivityNotes.decode(notes.encode()))
        assertEquals(ActivityNotes(), ActivityNotes.decode(""))
        assertEquals(ActivityNotes(), ActivityNotes.decode(null))
        assertEquals(ActivityNotes(), ActivityNotes.decode("{not json"))
        assertEquals(ActivityNotes(), ActivityNotes.decode("[1,2]"))
    }

    @Test
    fun aMergeMovesTheNoteOntoTheActivityThatStays() {
        val notes = ActivityNotes().with("keep", "Felt strong").with("gone", "Shoes: old pair")
        val moved = notes.move(from = "gone", to = "keep")
        assertEquals("Felt strong\n\nShoes: old pair", moved.of("keep"))
        assertNull(moved.of("gone"))
        assertEquals("Only one", ActivityNotes().with("gone", "Only one").move("gone", "keep").of("keep"))
        assertEquals(notes, notes.move("absent", "keep"), "nothing to move, nothing changes")
    }

    @Test
    fun theBackupKeepsTheNotesAndAnOlderBackupHasNone() {
        val repo = InMemoryRepository()
        repo.upsertActivity(run)
        val notes = ActivityNotes().with(run.id, "Rain").encode()
        val bytes = Backup.write(repo, Instant.parse("2026-11-28T09:00:00Z"), UserData(activityNotes = notes))
        val restored = Backup.restore(bytes, InMemoryRepository())
        assertEquals("Rain", ActivityNotes.decode(restored.userData.activityNotes).of(run.id))
        assertTrue(Backup.writeJson(repo, Instant.parse("2026-11-28T09:00:00Z"), UserData()).contains("\"activityNotes\":\"\""))
    }

    @Test
    fun aRestoreAddsTheBackupsNotesWithoutOverwritingThisPhones() {
        val mine = UserData(activityNotes = ActivityNotes().with("a", "mine").encode())
        val theirs = UserData(activityNotes = ActivityNotes().with("a", "theirs").with("b", "only in the backup").encode())
        val merged = ActivityNotes.decode(mine.mergedWith(theirs).activityNotes)
        assertEquals("mine", merged.of("a"))
        assertEquals("only in the backup", merged.of("b"))
    }
}
