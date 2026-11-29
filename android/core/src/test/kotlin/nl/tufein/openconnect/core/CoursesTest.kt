package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.formats.FitReader
import nl.tufein.openconnect.core.formats.FormatError
import java.time.Instant
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** v1.39.0 (B8): an activity or a GPX route becomes a FIT course for the watch. */
class CoursesTest {
    private val created = Instant.parse("2026-11-29T08:00:00Z")

    /** A straight line north from Utrecht, one point every ~111 m. */
    private fun line(n: Int) = (0 until n).map { CoursePoint(52.0 + it * 0.001, 5.0, 10.0 + it) }

    private fun messages(fit: ByteArray): Map<Int, List<FitReader.Values>> {
        val out = HashMap<Int, MutableList<FitReader.Values>>()
        FitReader.read(fit, { setOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9) }) { global, values -> out.getOrPut(global) { ArrayList() } += values }
        return out
    }

    @Test
    fun aCourseFileIsAValidFitCourseWithLapEventsAndOneRecordPerPoint() {
        val course = Course("Rondje Bos", Sport.RUNNING, line(11))
        val fit = Courses.toFit(course, created)
        val msgs = messages(fit) // also checks both CRCs
        assertEquals(6L, msgs.getValue(0).single()[0], "file_id type 6 is a course")
        assertEquals(1L, msgs.getValue(31).single()[4], "sport running")
        assertTrue(String(fit, Charsets.UTF_8).contains("Rondje Bos"), "the name is in the course message")
        val records = msgs.getValue(20)
        assertEquals(11, records.size)
        val lastCm = records.last()[5]!!
        assertTrue(abs(lastCm / 100.0 - course.distanceM) < 0.02, "distance of the last record is the course length")
        assertTrue(abs(course.distanceM - 1112.0) < 2.0, "ten steps of 0.001 degree north")
        val lap = msgs.getValue(19).single()
        assertEquals(lastCm, lap[9], "the lap's total distance")
        val events = msgs.getValue(21)
        assertEquals(listOf(0L, 9L), events.map { it[1] }, "a timer start and a stop at the end")
    }

    @Test
    fun eachPointGetsTheTimeOfAnEasyPaceForTheSport() {
        val run = messages(Courses.toFit(Course("Run", Sport.RUNNING, line(11)), created)).getValue(20)
        val ride = messages(Courses.toFit(Course("Ride", Sport.CYCLING, line(11)), created)).getValue(20)
        val runSeconds = run.last()[253]!! - run.first()[253]!!
        val rideSeconds = ride.last()[253]!! - ride.first()[253]!!
        assertTrue(runSeconds in 399L..400L, "1.1 km at 10 km/h is about 400 seconds, was $runSeconds")
        assertTrue(rideSeconds in 159L..160L, "and at 25 km/h about 160 seconds, was $rideSeconds")
    }

    @Test
    fun aLongRouteIsThinnedEvenlyAndKeepsItsEnds() {
        val points = line(10_001)
        val thin = Courses.thin(points)
        assertEquals(Courses.MAX_POINTS, thin.size)
        assertEquals(points.first(), thin.first())
        assertEquals(points.last(), thin.last())
        assertEquals(Courses.MAX_POINTS, messages(Courses.toFit(Course("Long", Sport.CYCLING, points), created)).getValue(20).size)
        assertEquals(line(5), Courses.thin(line(5)), "a short route stays as it is")
    }

    @Test
    fun anActivityWithATrackBecomesACourseAndOneWithoutDoesNot() {
        val track = line(4).mapIndexed { i, p -> TrackPoint(time = created.plusSeconds(i * 30L), lat = p.lat, lon = p.lon, ele = p.ele) } +
            TrackPoint(time = created.plusSeconds(200), hr = 150) // a point without a place is skipped
        val activity = Activity("a", name = "Zondagloop", sport = Sport.RUNNING, startTime = created, track = track)
        val course = assertNotNull(Courses.fromActivity(activity))
        assertEquals("Zondagloop", course.name)
        assertEquals(4, course.points.size)
        assertNull(Courses.fromActivity(activity.copy(track = track.take(1))))
    }

    @Test
    fun aGpxRouteWithoutTimesFromTracksOrRoutePointsIsRead() {
        val trk = """<?xml version="1.0"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><metadata><name>Meta</name></metadata>
            <trk><name>Heuvelrug</name><trkseg><trkpt lat="52.0" lon="5.0"><ele>12</ele></trkpt><trkpt lat="52.01" lon="5.0"/></trkseg></trk></gpx>"""
        val fromTrack = Courses.fromGpx(trk.toByteArray(), "route.gpx")
        assertEquals("Heuvelrug", fromTrack.name)
        assertEquals(listOf(CoursePoint(52.0, 5.0, 12.0), CoursePoint(52.01, 5.0, null)), fromTrack.points)

        val rte = """<gpx version="1.1"><rte><rtept lat="52.0" lon="5.0"/><rtept lat="52.0" lon="5.01"/><rtept lat="52.0" lon="5.02"/></rte></gpx>"""
        val fromRoute = Courses.fromGpx(rte.toByteArray(), "Mijn route", Sport.CYCLING)
        assertEquals("Mijn route", fromRoute.name, "no name in the file: the file name")
        assertEquals(3, fromRoute.points.size)
        assertEquals(Sport.CYCLING, fromRoute.sport)

        assertFailsWith<FormatError> { Courses.fromGpx("""<gpx><trk><trkseg><trkpt lat="52" lon="5"/></trkseg></trk></gpx>""".toByteArray(), "x") }
        assertFailsWith<FormatError> { Courses.fromGpx("""<gpx><rte><rtept lat="952" lon="5"/><rtept lat="52" lon="5"/></rte></gpx>""".toByteArray(), "x") }
        assertFailsWith<FormatError> { Courses.fromGpx("<tcx/>".toByteArray(), "x") }
    }

    @Test
    fun theNameFitsTheWatchAndTheFileNameAnyFileSystem() {
        assertEquals("Rondje Bos", Courses.watchName("  Rondje   Bos "))
        assertEquals("Een hele lange", Courses.watchName("Een hele lange naam voor een route"))
        assertEquals(14, Courses.watchName("ééééééééééé").toByteArray().size, "never half a character: seven é are 14 bytes")
        assertEquals("Route", Courses.watchName("   "))
        assertEquals("OC_ROUTE_Rondje_Bos.fit", Courses.fileName(Course("Rondje Bos!", Sport.RUNNING, line(2))))
        assertEquals("OC_ROUTE_route.fit", Courses.fileName(Course("ééé", Sport.RUNNING, line(2))))
    }

    @Test
    fun theActivityExportHasARouteFormatThatIsAFitCourse() {
        val track = line(5).mapIndexed { i, p -> TrackPoint(time = created.plusSeconds(i * 30L), lat = p.lat, lon = p.lon, ele = p.ele) }
        val activity = Activity("a", name = "Zondagloop", sport = Sport.RUNNING, startTime = Instant.parse("2026-05-02T07:00:00Z"), track = track)
        val exported = nl.tufein.openconnect.core.formats.Formats.export(activity, "course")
        assertEquals("running-20260502-070000-route.fit", exported.filename)
        assertEquals("application/vnd.ant.fit", exported.contentType)
        assertEquals(6L, messages(exported.bytes).getValue(0).single()[0], "a course, not an activity")
        assertFailsWith<FormatError> { nl.tufein.openconnect.core.formats.Formats.export(activity.copy(track = emptyList()), "course") }
    }
}
