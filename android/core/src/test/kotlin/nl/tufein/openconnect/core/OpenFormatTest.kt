package nl.tufein.openconnect.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import nl.tufein.openconnect.core.watch.Metric
import nl.tufein.openconnect.core.watch.MetricSample
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** K1: the backup as plain, documented JSON, and the promise that old files keep reading and the doc keeps being true. */
class OpenFormatTest {
    private val day = LocalDate.parse("2026-06-10")
    private val now = Instant.parse("2026-11-28T16:30:15Z")
    private val userData = UserData(journal = "{\"j\":1}", gear = "{\"g\":1}", trainingPlan = "{\"p\":1}", raceGoal = "{\"r\":1}", maxHr = 190, workouts = "{\"w\":1}", initials = "ABC")

    private fun filled(): InMemoryRepository {
        val repo = InMemoryRepository()
        repo.upsertActivity(
            Activity(
                id = "a1", source = "garmin", externalId = "99", name = "Morning \"run\" ünïcode, with; odd\\chars", sport = Sport.RUNNING,
                startTime = Instant.parse("2026-06-10T06:00:00Z"), durationS = 1800.5, distanceM = 5000.25, elevationGainM = 31.0,
                avgHr = 150, maxHr = 175, calories = 420, deviceName = "fenix 8",
                aerobicEffect = 3.2, anaerobicEffect = 1.1, perceivedEffort = 7, feel = 75, trainingLoad = 144.0,
                sets = listOf(StrengthSet(Instant.parse("2026-06-10T06:00:00Z"), 45.0, reps = 10, weightKg = 60.0, exercise = ExerciseCategory.SQUAT)),
                poolLengthM = 25.0,
                lengths = listOf(SwimLength(Instant.parse("2026-06-10T06:00:00Z"), 31.0, strokes = 16, stroke = SwimStroke.FREESTYLE)),
                laps = listOf(
                    WatchLap(Instant.parse("2026-06-10T06:00:00Z"), 900.0, 2500.0, avgHr = 140, intensity = LapIntensity.WARMUP),
                    WatchLap(Instant.parse("2026-06-10T06:15:00Z"), 900.5, 2500.25, avgHr = 160, avgPower = 280, ascentM = 31, intensity = LapIntensity.ACTIVE),
                ),
                stats = ActivityStats(elapsedS = 1900.0, movingS = 1750.5, maxSpeedMps = 5.25, descentM = 28, avgTempC = 4, minTempC = -2, maxTempC = 9),
                track = listOf(
                    TrackPoint(Instant.parse("2026-06-10T06:00:00Z"), 52.1, 5.1, 10.5, 120, 80, 200, 0.0),
                    TrackPoint(Instant.parse("2026-06-10T06:00:01Z"), 52.1001, 5.1001, 10.6, 121, 81, 201, 3.2),
                ),
            ),
        )
        repo.upsertActivity(Activity(id = "a2", startTime = Instant.parse("2026-06-11T06:00:00Z")))
        repo.upsertDaily(
            DailySummary(
                date = day, steps = 9000, stepsGoal = 10000, distanceM = 7000.0, activeKcal = 400, floorsClimbed = 8,
                moderateIntensityMin = 20, vigorousIntensityMin = 10, restingHr = 52, minHr = 45, maxHr = 160, avgStress = 30,
                maxStress = 80, bodyBatteryHigh = 90, bodyBatteryLow = 20, hrvMs = 55, spo2Avg = 96, spo2Min = 91, respirationAvg = 14.5,
            ),
        )
        repo.upsertSleep(SleepSummary(date = day, durationS = 27000, deepS = 5000, lightS = 14000, remS = 6000, awakeS = 2000, score = 84))
        repo.upsertBody(BodyEntry(date = day, grams = 81500, bodyFatPct = 17.0))
        repo.upsertWater(WaterEntry(date = day, millilitres = 1750))
        repo.upsertBloodPressure(BloodPressureReading(Instant.parse("2026-06-10T07:00:00Z"), 128, 82, 64))
        repo.upsertBloodPressure(BloodPressureReading(Instant.parse("2026-06-10T21:00:00Z"), 121, 79, null, BloodPressureReading.SOURCE_HEALTH_CONNECT))
        repo.upsertSamples(
            Metric.entries.mapIndexed { i, m -> MetricSample(m, Instant.parse("2026-06-10T08:00:00Z").plusSeconds(i * 60L), day, 50.0 + i) },
        )
        return repo
    }

    private fun same(a: Repository, b: Repository) {
        val far = LocalDate.of(1970, 1, 1) to LocalDate.of(2200, 1, 1)
        assertEquals(a.listActivities(limit = 100).map { a.getActivity(it.id) }, b.listActivities(limit = 100).map { b.getActivity(it.id) })
        assertEquals(a.listDaily(far.first, far.second), b.listDaily(far.first, far.second))
        assertEquals(a.listSleep(far.first, far.second), b.listSleep(far.first, far.second))
        assertEquals(a.listBody(far.first, far.second), b.listBody(far.first, far.second))
        assertEquals(a.listWater(far.first, far.second), b.listWater(far.first, far.second))
        assertEquals(a.listBloodPressure(Instant.EPOCH, Instant.parse("2200-01-01T00:00:00Z")), b.listBloodPressure(Instant.EPOCH, Instant.parse("2200-01-01T00:00:00Z")))
        assertEquals(a.listSamples(far.first, far.second), b.listSamples(far.first, far.second))
    }

    @Test
    fun theFileRestoresLikeTheCompressedBackupAndGivesBackEverything() {
        val source = filled()
        val json = Backup.writeJson(source, now, userData)

        val fromJson = InMemoryRepository()
        val report = Backup.restore(json.toByteArray(Charsets.UTF_8), fromJson)
        same(source, fromJson)
        assertEquals(2, report.activities)
        assertEquals(now, report.createdAt)
        assertEquals(userData.initials, report.userData.initials)
        assertEquals(190, report.userData.maxHr)

        val fromGzip = InMemoryRepository()
        Backup.restore(Backup.write(source, now, userData), fromGzip)
        same(fromJson, fromGzip) // the two ways to write a file say the same thing
    }

    @Test
    fun theFileIsValidJsonWithOneRecordPerLine() {
        val text = Backup.writeJson(filled(), now, userData)
        val root = Json.parseToJsonElement(text).jsonObject
        assertEquals(listOf("format", "version", "createdAt"), root.keys.take(3), "the first three keys identify the file")
        assertEquals("openconnect-backup", root.getValue("format").jsonPrimitive.content)
        assertEquals(Backup.VERSION, root.getValue("version").jsonPrimitive.content.toInt())
        assertTrue(text.startsWith("{\n") && text.endsWith("}\n"))
        val lines = text.lines()
        // The two activities are two lines, the track of the first one stays on its line.
        assertEquals(2, lines.count { it.startsWith("    {\"id\":") })
        assertTrue(lines.none { it.length > 4 && it.startsWith("      ") }, "nothing is indented deeper than a record")
        // Quotes, commas, semicolons, a backslash and non-ASCII letters in a name survive the trip.
        assertEquals("Morning \"run\" ünïcode, with; odd\\chars", root.getValue("activities").jsonArray.map { it.jsonObject }.first { it.getValue("id").jsonPrimitive.content == "a1" }.getValue("name").jsonPrimitive.content)
    }

    @Test
    fun aFileWrittenByVersion1StillReadsAndUnknownKeysAreIgnored() {
        // Frozen text of a version 1 file: if this ever stops restoring, old files stopped working.
        val golden = """
            {
              "format": "openconnect-backup",
              "version": 1,
              "createdAt": "2026-06-10T20:00:00Z",
              "futureField": {"ignored": true},
              "activities": [
                {"id":"g1","source":"garmin","externalId":"7","name":"Old run","sport":"running","startTime":"2026-06-10T06:00:00Z","durationS":1800.0,"distanceM":5000.0,"elevationGainM":12.0,"avgHr":150,"track":[["2026-06-10T06:00:00Z",52.1,5.1,10.5,120,null,null,0.0],["2026-06-10T06:00:10Z",null,null,null,null,null,null,null]]}
              ],
              "daily": [
                {"date":"2026-06-10","steps":8000,"distanceM":6000.0,"activeKcal":300,"floorsClimbed":5,"moderateIntensityMin":10,"vigorousIntensityMin":5,"restingHr":51}
              ],
              "sleep": [
                {"date":"2026-06-10","durationS":25200,"deepS":4000,"lightS":15000,"remS":5000,"awakeS":1200}
              ],
              "body": [{"date":"2026-06-10","grams":80000}],
              "water": [{"date":"2026-06-10","ml":2000}],
              "samples": [[1,"2026-06-10T08:00:00Z","2026-06-10",61.0]],
              "oura": [],
              "userData": {"maxHr": 188, "goals": [150, 20, 3], "initials": "XYZ"}
            }
        """.trimIndent()
        val repo = InMemoryRepository()
        val report = Backup.restore(golden.toByteArray(Charsets.UTF_8), repo)
        assertEquals(1, report.activities)
        val run = assertNotNull(repo.getActivity("g1"))
        assertEquals("Old run", run.name)
        assertEquals(Sport.RUNNING, run.sport)
        assertEquals(5000.0, run.distanceM)
        assertEquals(150, run.avgHr)
        assertEquals(null, run.maxHr)
        assertEquals(2, run.track.size)
        assertEquals(120, run.track[0].hr)
        assertEquals(null, run.track[1].lat)
        assertEquals(8000, repo.listDaily(day, day).single().steps)
        assertEquals(51, repo.listDaily(day, day).single().restingHr)
        assertEquals(25200, repo.listSleep(day, day).single().durationS)
        assertEquals(80000, repo.listBody(day, day).single().grams)
        assertEquals(2000, repo.listWater(day, day).single().millilitres)
        assertEquals(61.0, repo.listSamples(day, day).single().value)
        assertEquals(188, report.userData.maxHr)
        assertEquals("XYZ", report.userData.initials)
    }

    @Test
    fun aFileFromANewerVersionOrAnotherProgramIsRefusedClearly() {
        fun refused(text: String): String = assertFailsWith<BackupException> { Backup.restore(text.toByteArray(Charsets.UTF_8), InMemoryRepository()) }.message.orEmpty()
        assertContains(refused("""{"format":"openconnect-backup","version":2,"createdAt":"2026-06-10T20:00:00Z"}"""), "newer version")
        assertContains(refused("""{"format":"openconnect-backup","createdAt":"2026-06-10T20:00:00Z"}"""), "no version")
        assertContains(refused("""{"format":"something-else","version":1}"""), "not a Cercis backup")
        assertContains(refused("""[1,2,3]"""), "not a Cercis backup")
        assertContains(refused("not json at all"), "not a Cercis backup")
        assertContains(refused(""), "not a Cercis backup")
        assertContains(refused("""{"format":"openconnect-backup","version":1}"""), "no date")
        assertContains(refused("""{"format":"openconnect-backup","version":1,"createdAt":"yesterday"}"""), "damaged date")
    }

    @Test
    fun aDamagedRecordChangesNothing() {
        val repo = filled()
        val before = repo.listActivities(limit = 100).size
        val broken = """{"format":"openconnect-backup","version":1,"createdAt":"2026-06-10T20:00:00Z","activities":[{"id":"x","startTime":"2026-06-10T06:00:00Z"},{"id":"y","startTime":"not a time"}]}"""
        assertFailsWith<BackupException> { Backup.restore(broken.toByteArray(Charsets.UTF_8), repo) }
        assertEquals(before, repo.listActivities(limit = 100).size)
        assertEquals(null, repo.getActivity("x"), "the good record before the bad one was not written either")
    }

    @Test
    fun aByteOrderMarkInFrontDoesNotMatter() {
        val text = "﻿" + Backup.writeJson(filled(), now, userData)
        val repo = InMemoryRepository()
        Backup.restore(text.toByteArray(Charsets.UTF_8), repo)
        assertEquals(2, repo.listActivities(limit = 100).size)
    }

    // --------------------------------------------------------------------------------------- the document

    private fun document(): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, "docs/OPEN-FORMAT.md")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("docs/OPEN-FORMAT.md not found from ${System.getProperty("user.dir")}")
    }

    @Test
    fun everyKeyOfAWrittenFileIsDescribedInTheDocument() {
        val doc = document()
        val root = Json.parseToJsonElement(Backup.writeJson(filled(), now, userData)).jsonObject
        val keys = LinkedHashSet<String>()
        keys += root.keys
        // every record, not only the first: optional keys are left out where a record has no value
        for (section in listOf("activities", "daily", "sleep", "body", "water", "bloodPressure")) keys += (root.getValue(section) as JsonArray).flatMap { it.jsonObject.keys }
        keys += root.getValue("userData").jsonObject.keys
        val missing = keys.filter { !doc.contains("`$it`") }
        assertTrue(missing.isEmpty(), "not described in docs/OPEN-FORMAT.md: $missing")
    }

    @Test
    fun theDocumentNamesEveryMetricSportAndTheCurrentVersion() {
        val doc = document()
        for (metric in Metric.entries) assertTrue(doc.contains("`${metric.code}`"), "metric ${metric.name} (${metric.code}) is not in the document")
        for (sport in Sport.entries) assertTrue(doc.contains("`${sport.key}`"), "sport ${sport.key} is not in the document")
        assertContains(doc, "now `${Backup.VERSION}`")
        assertContains(doc, "`\"${Backup.FORMAT}\"`")
    }

    @Test
    fun theDocumentDescribesTheProtectedEnvelopeAsTheCodeWritesIt() {
        val doc = document()
        for (word in listOf("OCENC", "PBKDF2-HMAC-SHA256", "AES-256-GCM", "NFKC", "associated data")) assertContains(doc, word)
        assertContains(doc, "now ${BackupCrypto.ITERATIONS}")
        assertContains(doc, "above ${BackupCrypto.MAX_ITERATIONS / 1_000_000} million")
        assertContains(doc, "at least ${BackupCrypto.MIN_PASSWORD_LENGTH} characters")
        assertContains(doc, "The first ${BackupCrypto.HEADER_SIZE} bytes")
        assertContains(doc, "${BackupCrypto.HEADER_SIZE}      n+16")
    }
}
