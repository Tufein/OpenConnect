// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.formats.defaultName
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * v1.29.0 (E3, E6): the duplicates report, merging two recordings of one training, and cutting off a forgotten stop.
 */
class HistoryRepairTest {
    private val t0 = Instant.parse("2026-11-20T07:00:00Z")

    private fun act(
        id: String,
        startOffset: Long = 0,
        source: String = "import",
        name: String = "",
        sport: Sport = Sport.RUNNING,
        durationS: Double = 1800.0,
        distanceM: Double = 5000.0,
        avgHr: Int? = null,
        maxHr: Int? = null,
        calories: Int? = null,
        deviceName: String? = null,
        track: List<TrackPoint> = emptyList(),
    ) = Activity(
        id = id, source = source, name = name, sport = sport, startTime = t0.plusSeconds(startOffset),
        durationS = durationS, distanceM = distanceM, avgHr = avgHr, maxHr = maxHr, calories = calories,
        deviceName = deviceName, track = track,
    )

    /** A run due north at 4 m/s (40 m between points, well outside the 30 m circle), one point every 10 seconds, then [idle] seconds standing still at the end. */
    private fun runTrack(seconds: Long, idle: Long = 0, hr: Int? = null, withDistance: Boolean = false): List<TrackPoint> {
        val out = ArrayList<TrackPoint>()
        var s = 0L
        while (s <= seconds + idle) {
            val moving = minOf(s, seconds)
            val metres = moving * 4.0
            out += TrackPoint(
                time = t0.plusSeconds(s),
                lat = 52.0 + metres / 111_195.0,
                lon = 5.0,
                hr = hr,
                distanceM = if (withDistance) metres else null,
            )
            s += 10
        }
        return out
    }

    // ------------------------------------------------------------------ duplicates (E6)

    @Test
    fun `starts within ninety seconds across sources are one group`() {
        val groups = Duplicates.find(listOf(act("garmin:1", 0, "garmin"), act("import:a", 90, "import"), act("x", 5000)))
        assertEquals(1, groups.size)
        assertEquals(setOf("garmin:1", "import:a"), groups[0].activities.map { it.id }.toSet())
    }

    @Test
    fun `ninety-one seconds apart is a different training`() {
        assertTrue(Duplicates.find(listOf(act("a", 0), act("b", 91))).isEmpty())
    }

    @Test
    fun `a group is measured from its first start so a chain does not grow without end`() {
        val groups = Duplicates.find(listOf(act("a", 0), act("b", 60), act("c", 120), act("d", 180)))
        assertEquals(listOf(listOf("a", "b"), listOf("c", "d")), groups.reversed().map { g -> g.activities.map { it.id } })
    }

    @Test
    fun `three copies of one training are one group and the newest group comes first`() {
        val groups = Duplicates.find(listOf(act("old1", 0), act("old2", 30), act("new1", 86_400), act("new2", 86_410), act("new3", 86_420)))
        assertEquals(listOf(3, 2), groups.map { it.activities.size })
    }

    @Test
    fun `a group kept apart stays away until a third copy makes it a new group`() {
        val two = listOf(act("a", 0), act("b", 30))
        val key = Duplicates.find(two).single().key
        assertTrue(Duplicates.find(two, kept = setOf(key)).isEmpty())
        assertEquals(1, Duplicates.find(two + act("c", 60), kept = setOf(key)).size)
    }

    @Test
    fun `the key does not depend on the order`() {
        assertEquals(DuplicateGroup(listOf(act("b"), act("a"))).key, DuplicateGroup(listOf(act("a"), act("b"))).key)
    }

    @Test
    fun `kept keys survive the settings round trip and blank lines are dropped`() {
        val kept = setOf("a|b", "c|d|e")
        assertEquals(kept, Duplicates.decodeKept(Duplicates.encodeKept(kept)))
        assertEquals(setOf("x|y"), Duplicates.decodeKept("\n x|y \n\n"))
        assertTrue(Duplicates.decodeKept("").isEmpty())
    }

    // ------------------------------------------------------------------ merge (E3)

    @Test
    fun `the recording with GPS stays and keeps its own id and numbers`() {
        val watch = act("garmin:1", 0, "garmin", distanceM = 5012.0, track = runTrack(600))
        val ring = act("oura:1", 40, "oura", distanceM = 4800.0, avgHr = 151, calories = 410)
        val merged = ActivityMerge.merge(listOf(ring, watch))
        assertEquals("garmin:1", merged.activity.id)
        assertEquals(listOf("oura:1"), merged.removed)
        assertEquals(5012.0, merged.activity.distanceM)
        assertEquals(t0, merged.activity.startTime)
        // What the watch did not have comes from the ring.
        assertEquals(151, merged.activity.avgHr)
        assertEquals(410, merged.activity.calories)
    }

    @Test
    fun `nothing the kept recording has is overwritten`() {
        val keep = act("a", track = runTrack(60), name = "Morning run", avgHr = 140, maxHr = 170, calories = 300, deviceName = "fenix 8")
        val other = act("b", name = "Other name", avgHr = 155, maxHr = 190, calories = 500, deviceName = "Oura")
        val merged = ActivityMerge.merge(listOf(keep, other)).activity
        assertEquals("Morning run", merged.name)
        assertEquals(140, merged.avgHr)
        assertEquals(170, merged.maxHr)
        assertEquals(300, merged.calories)
        assertEquals("fenix 8", merged.deviceName)
    }

    @Test
    fun `a made-up name gives way to a real one and other means the other sport`() {
        val keep = act("a", track = runTrack(60), sport = Sport.OTHER)
        val named = keep.copy(name = defaultName(keep))
        val other = act("b", name = "Parkrun", sport = Sport.RUNNING)
        val merged = ActivityMerge.merge(listOf(named, other)).activity
        assertEquals("Parkrun", merged.name)
        assertEquals(Sport.RUNNING, merged.sport)
    }

    @Test
    fun `heart rate from the other track fills the points within five seconds`() {
        val gps = runTrack(60) // points at 0, 10, ..., 60 without heart rate
        val strap = listOf(
            TrackPoint(t0.plusSeconds(2), hr = 120),
            TrackPoint(t0.plusSeconds(11), hr = 130),
            TrackPoint(t0.plusSeconds(26), hr = 140), // 4 s from 30, 6 s from 20
            TrackPoint(t0.plusSeconds(50), hr = 150),
        )
        val merged = ActivityMerge.merge(listOf(act("watch", track = gps), act("strap", track = strap))).activity
        assertEquals(listOf(120, 130, null, 140, null, 150, null), merged.track.map { it.hr })
        // The averages come from the track when neither recording had them.
        assertEquals(135, merged.avgHr)
        assertEquals(150, merged.maxHr)
        assertEquals(gps.map { it.lat }, merged.track.map { it.lat }, "positions are the kept recording's")
    }

    @Test
    fun `the choice is the same every time whatever the order`() {
        val a = act("b-id", durationS = 1800.0)
        val b = act("a-id", durationS = 1800.0)
        assertEquals("a-id", ActivityMerge.primary(listOf(a, b)).id)
        assertEquals("a-id", ActivityMerge.primary(listOf(b, a)).id)
        assertEquals("long", ActivityMerge.primary(listOf(act("long", durationS = 3600.0), act("a", durationS = 60.0))).id)
        assertEquals("hr", ActivityMerge.primary(listOf(act("a"), act("hr", avgHr = 140))).id)
    }

    @Test
    fun `three copies become one`() {
        val merged = ActivityMerge.merge(listOf(act("a", calories = 200), act("b", track = runTrack(60)), act("c", deviceName = "Oura")))
        assertEquals("b", merged.activity.id)
        assertEquals(setOf("a", "c"), merged.removed.toSet())
        assertEquals(200, merged.activity.calories)
        assertEquals("Oura", merged.activity.deviceName)
    }

    @Test
    fun `a merge needs two different activities`() {
        assertFailsWith<IllegalArgumentException> { ActivityMerge.merge(listOf(act("a"))) }
        assertFailsWith<IllegalArgumentException> { ActivityMerge.merge(listOf(act("a"), act("a"))) }
    }

    // ------------------------------------------------------------------ forgotten stop (E3)

    @Test
    fun `twenty minutes standing still at the end is a forgotten stop`() {
        val run = act("a", durationS = 1800.0 + 1200.0, track = runTrack(1800, idle = 1200))
        val tail = ForgottenStop.find(run)!!
        assertEquals(t0.plusSeconds(1800), tail.cutAt)
        assertEquals(1200, tail.seconds)
    }

    @Test
    fun `a minute or two still at the end is normal and left alone`() {
        assertNull(ForgottenStop.find(act("a", track = runTrack(1800, idle = 120))))
        assertNull(ForgottenStop.find(act("a", track = runTrack(1800))))
    }

    @Test
    fun `no positions or standing still the whole time is not a forgotten stop`() {
        val indoor = (0..200).map { TrackPoint(t0.plusSeconds(it * 10L), hr = 120) }
        assertNull(ForgottenStop.find(act("a", track = indoor)))
        val still = (0..200).map { TrackPoint(t0.plusSeconds(it * 10L), lat = 52.0, lon = 5.0) }
        assertNull(ForgottenStop.find(act("a", track = still)))
        assertNull(ForgottenStop.find(act("a")))
    }

    @Test
    fun `trimming ends the duration at the cut and recomputes heart rate and calories`() {
        val track = runTrack(1800, hr = 150) + runTrack(1800, idle = 1200).drop(181).map { it.copy(hr = 90) }
        val run = act("a", durationS = 3000.0, distanceM = 7420.0, avgHr = 130, maxHr = 160, calories = 600, track = track)
        val tail = ForgottenStop.find(run)!!
        val trimmed = ForgottenStop.trim(run, tail.cutAt)
        assertEquals(1800.0, trimmed.durationS)
        assertEquals(150, trimmed.avgHr)
        assertEquals(150, trimmed.maxHr)
        assertEquals(360, trimmed.calories)
        assertTrue(trimmed.track.all { !it.time.isAfter(tail.cutAt) })
        assertEquals("a", trimmed.id)
        assertEquals(7420.0, trimmed.distanceM, "GPS did not move in the cut part, so nothing comes off")
    }

    @Test
    fun `the recorded distance of the last kept point wins when the track has one`() {
        val run = act("a", durationS = 3000.0, distanceM = 7400.0, track = runTrack(1800, idle = 1200, withDistance = true))
        val trimmed = ForgottenStop.trim(run, ForgottenStop.find(run)!!.cutAt)
        assertEquals(7200.0, trimmed.distanceM, 0.001)
    }

    @Test
    fun `a cut at or after the end changes nothing`() {
        val run = act("a", track = runTrack(600))
        assertEquals(run, ForgottenStop.trim(run, t0.plusSeconds(600)))
        assertEquals(run, ForgottenStop.trim(run, t0.minusSeconds(1)))
    }
}
