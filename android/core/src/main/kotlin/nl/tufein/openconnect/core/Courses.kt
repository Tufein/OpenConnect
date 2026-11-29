package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.formats.Fit
import nl.tufein.openconnect.core.formats.FormatError
import nl.tufein.openconnect.core.formats.childText
import nl.tufein.openconnect.core.formats.descendantsAndSelf
import nl.tufein.openconnect.core.formats.elements
import nl.tufein.openconnect.core.formats.finiteNumber
import nl.tufein.openconnect.core.formats.local
import nl.tufein.openconnect.core.formats.parseXml
import nl.tufein.openconnect.core.formats.validLatLon
import java.time.Instant

/** One point of a route: a place and, when known, its height in metres. */
data class CoursePoint(val lat: Double, val lon: Double, val ele: Double? = null)

/** A route to follow on the watch (v1.39.0, B8). [distanceM] is measured along the points. */
data class Course(val name: String, val sport: Sport, val points: List<CoursePoint>) {
    val distanceM: Double by lazy { Courses.cumulative(points).last() }
}

/**
 * Routes for the watch: a stored activity with a track, or a GPX route planned elsewhere (with or without times), becomes a
 * FIT course that a Garmin follows with its map and turn alerts. The file goes into `GARMIN/NewFiles` over USB, like the
 * workouts, or is saved as a file. A course has no real times, so each point gets the time it would be reached at an easy
 * pace for the sport; the watch uses that only for its virtual partner.
 */
object Courses {
    /** Garmin watches take long courses, but a few thousand points is plenty and keeps the file small. */
    const val MAX_POINTS = 3000

    /** The name field of a course holds 15 bytes and a closing zero. */
    const val NAME_BYTES = 15

    /** Metres per second of the virtual partner: an easy pace for the sport. */
    fun paceMps(sport: Sport): Double = when (sport) {
        Sport.CYCLING -> 6.94 // 25 km/h
        Sport.WALKING, Sport.HIKING -> 1.39 // 5 km/h
        else -> 2.78 // 10 km/h, 6:00 per km
    }

    fun fromActivity(activity: Activity): Course? {
        val points = activity.track.mapNotNull { p ->
            val lat = p.lat
            val lon = p.lon
            if (lat != null && lon != null && validLatLon(lat, lon)) CoursePoint(lat, lon, p.ele) else null
        }
        if (points.size < 2) return null
        return Course(activity.name.ifBlank { activity.sport.key }, activity.sport, points)
    }

    /**
     * The points of a GPX route: the track points of its tracks, or else the route points of its routes. Times are not
     * needed. The name comes from the track or route, then the metadata, then [fallbackName].
     */
    fun fromGpx(data: ByteArray, fallbackName: String, sport: Sport = Sport.RUNNING): Course {
        val root = parseXml(data, "GPX")
        if (root.local != "gpx") throw FormatError("Not a GPX file (root element is not <gpx>)")
        fun read(container: String, point: String): Pair<String?, List<CoursePoint>> {
            var name: String? = null
            val points = ArrayList<CoursePoint>()
            for (c in root.descendantsAndSelf().filter { it.local == container }) {
                name = name ?: c.childText("name")
                for (pt in c.descendantsAndSelf().filter { it.local == point }) {
                    val lat = finiteNumber(pt.getAttribute("lat"))
                    val lon = finiteNumber(pt.getAttribute("lon"))
                    if (lat == null || lon == null || !validLatLon(lat, lon)) throw FormatError("Malformed route point: missing or invalid lat/lon")
                    points += CoursePoint(lat, lon, finiteNumber(pt.childText("ele")))
                }
            }
            return name to points
        }
        val (trackName, trackPoints) = read("trk", "trkpt")
        val (routeName, routePoints) = read("rte", "rtept")
        val points = if (trackPoints.size >= 2) trackPoints else routePoints
        if (points.size < 2) throw FormatError("The GPX file has no route: fewer than two points")
        val metaName = root.elements().firstOrNull { it.local == "metadata" }?.childText("name")
        val name = (if (trackPoints.size >= 2) trackName else routeName) ?: metaName
        return Course(name?.trim()?.ifBlank { null } ?: fallbackName, sport, points)
    }

    /** Distance from the start at every point, in metres. */
    fun cumulative(points: List<CoursePoint>): List<Double> {
        val out = ArrayList<Double>(points.size)
        var total = 0.0
        points.forEachIndexed { i, p ->
            if (i > 0) total += haversineM(points[i - 1].lat, points[i - 1].lon, p.lat, p.lon)
            out += total
        }
        return out
    }

    /** At most [max] points, evenly spread, always with the first and the last. */
    fun thin(points: List<CoursePoint>, max: Int = MAX_POINTS): List<CoursePoint> {
        if (points.size <= max) return points
        val step = (points.size - 1).toDouble() / (max - 1)
        return (0 until max).map { points[Math.round(it * step).toInt().coerceAtMost(points.lastIndex)] }
    }

    /** The name as the watch shows it: at most [NAME_BYTES] bytes of UTF-8, never a broken character. */
    fun watchName(name: String): String {
        val clean = name.trim().replace(Regex("\\s+"), " ").ifBlank { "Route" }
        var out = clean
        while (out.toByteArray(Charsets.UTF_8).size > NAME_BYTES) out = out.dropLast(1)
        return out.trimEnd()
    }

    fun toFit(course: Course, created: Instant): ByteArray {
        val points = thin(course.points)
        val distances = cumulative(points)
        val pace = paceMps(course.sport)
        val records = points.mapIndexed { i, p ->
            Fit.CourseRecord(created.plusMillis(Math.round(distances[i] / pace * 1000)), p.lat, p.lon, p.ele, distances[i])
        }
        return Fit.exportCourse(watchName(course.name), course.sport, records, created)
    }

    /** `OC_ROUTE_Rondje_Bos.fit`: only letters, digits and underscores, so any watch file system takes it. */
    fun fileName(course: Course): String {
        val safe = watchName(course.name).map { if (it.isLetterOrDigit() && it.code < 128) it else '_' }.joinToString("")
            .replace(Regex("_+"), "_").trim('_').ifEmpty { "route" }
        return "OC_ROUTE_$safe.fit"
    }

    fun file(course: Course, created: Instant): WorkoutFile = WorkoutFile(fileName(course), toFit(course, created))
}
