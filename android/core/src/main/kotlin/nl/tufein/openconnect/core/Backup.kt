package nl.tufein.openconnect.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import nl.tufein.openconnect.core.watch.Metric
import nl.tufein.openconnect.core.watch.MetricSample
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class BackupException(message: String) : Exception(message)

/** What a restore brought in. */
data class RestoreReport(
    val activities: Int,
    val days: Int,
    val nights: Int,
    val samples: Int,
    val createdAt: Instant,
    /** This phone's own data with the backup's added (see [UserData.mergedWith]); the caller stores it. */
    val userData: UserData = UserData(),
)

/**
 * One file with everything the app holds: activities with their tracks, daily summaries, sleep, the watch's readings, the
 * days of the Oura Ring, WHOOP and Hume Band, and (since v0.56.0) the journal, shoes, training plan, race and goals (since v1.17.0 also the work-outs made in the app and the hi-score initials). No
 * key, token or password is ever in it. It is JSON, compressed with gzip. Restoring merges into what is there (same activity, day or reading is replaced by the
 * backup's copy) and never deletes anything. Since v1.23.0 the same data can also be written as plain JSON ([writeJson]) and restore reads either. AI reports and the record of which watch files were read are not part of it:
 * reports can be written again and the next sync simply reads the watch files again.
 */
object Backup {
    const val FORMAT = "openconnect-backup"
    const val VERSION = 1
    private const val MAX_UNPACKED = 400 * 1024 * 1024
    private val FAR_PAST = LocalDate.of(1970, 1, 1)
    private val FAR_FUTURE = LocalDate.of(2200, 1, 1)

    fun write(repo: Repository, now: Instant = Instant.now(), userData: UserData = UserData()): ByteArray {
        val root = root(repo, now, userData)
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(root.toString().toByteArray(Charsets.UTF_8)) }
        return out.toByteArray()
    }

    /**
     * The same file as [write] without the compression, as readable JSON (v1.23.0, K1): the open format described in
     * `docs/OPEN-FORMAT.md`, for people and tools that want to read their own data without this app. [restore] reads it back
     * exactly like the compressed file.
     */
    fun writeJson(repo: Repository, now: Instant = Instant.now(), userData: UserData = UserData()): String =
        onePerLine(root(repo, now, userData))

    /**
     * v1.31.0 (J3): the open format with only [activities], [daily] and [sleep], for the phone's push to the person's own
     * server. The same layout and the same records as a full file, so the server reads it with the same rules and
     * `docs/examples/phone-push-v1.json` is a file the app could also restore. Nothing else (body, water, readings, rings,
     * what the person wrote) is in it.
     */
    fun writePart(activities: List<Activity>, daily: List<DailySummary>, sleep: List<SleepSummary>, now: Instant): String =
        onePerLine(
            buildJsonObject {
                put("format", FORMAT)
                put("version", VERSION)
                put("createdAt", now.toString())
                put("activities", JsonArray(activities.map(::activityJson)))
                put("daily", JsonArray(daily.map(::dailyJson)))
                put("sleep", JsonArray(sleep.map(::sleepJson)))
            },
        )

    /**
     * Valid JSON with one record per line: every top-level key on its own line and every activity, day, night and reading
     * on a line of its own. Readable in any text editor, easy for `grep` and `jq`, and without the thousands of lines per run
     * that fully indented JSON would make of a track.
     */
    internal fun onePerLine(root: JsonObject): String = buildString {
        append("{\n")
        val entries = root.entries.toList()
        for ((i, entry) in entries.withIndex()) {
            val (key, value) = entry
            append("  ").append(JsonPrimitive(key)).append(": ")
            if (value is JsonArray && value.isNotEmpty()) {
                append("[\n")
                value.forEachIndexed { j, element ->
                    append("    ").append(element)
                    append(if (j < value.size - 1) ",\n" else "\n")
                }
                append("  ]")
            } else {
                append(value)
            }
            append(if (i < entries.size - 1) ",\n" else "\n")
        }
        append("}\n")
    }

    private fun root(repo: Repository, now: Instant, userData: UserData): JsonObject {
        val activities = repo.listActivities(limit = Int.MAX_VALUE).mapNotNull { repo.getActivity(it.id) }
        return buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION)
            put("createdAt", now.toString())
            put("activities", JsonArray(activities.map(::activityJson)))
            put("daily", JsonArray(repo.listDaily(FAR_PAST, FAR_FUTURE).map(::dailyJson)))
            put("sleep", JsonArray(repo.listSleep(FAR_PAST, FAR_FUTURE).map(::sleepJson)))
            put("body", JsonArray(repo.listBody(FAR_PAST, FAR_FUTURE).map(::bodyJson)))
            // v1.1.0: the water the person logged, one row per day. Older app versions simply skip it.
            put("water", JsonArray(repo.listWater(FAR_PAST, FAR_FUTURE).map(::waterJson)))
            // v1.41.0: blood pressure readings, typed in or from Health Connect. Older app versions simply skip it.
            put("bloodPressure", JsonArray(repo.listBloodPressure(Instant.EPOCH, BP_FAR_FUTURE).map(::bloodPressureJson)))
            put("samples", buildJsonArray { repo.listSamples(FAR_PAST, FAR_FUTURE).forEach { add(sampleJson(it)) } })
            // v0.17.0: the Oura Ring's days, in their own list. Older app versions simply skip it.
            put("oura", JsonArray(repo.listOuraDays(FAR_PAST, FAR_FUTURE).map { Json.parseToJsonElement(it.toJson()) }))
            // v0.49.0: the WHOOP band's days, the same way.
            put("whoop", JsonArray(repo.listWhoopDays(FAR_PAST, FAR_FUTURE).map { Json.parseToJsonElement(it.toJson()) }))
            // v0.50.0: the Hume Band's days, the same way.
            put("hume", JsonArray(repo.listHumeDays(FAR_PAST, FAR_FUTURE).map { Json.parseToJsonElement(it.toJson()) }))
            // v0.56.0: what the person wrote or chose, which lives outside the database.
            put("userData", userDataJson(userData))
        }
    }

    /** Reads and checks the whole file first; only then is anything written, so a damaged file changes nothing. */
    fun restore(bytes: ByteArray, repo: Repository, current: UserData = UserData()): RestoreReport {
        val root = parse(bytes)
        val createdAt = try {
            Instant.parse(root.str("createdAt") ?: throw BackupException("This backup has no date."))
        } catch (e: java.time.format.DateTimeParseException) {
            throw BackupException("This backup has a damaged date.")
        }
        val activities: List<Activity>
        val daily: List<DailySummary>
        val sleep: List<SleepSummary>
        val body: List<BodyEntry>
        val water: List<WaterEntry>
        val bloodPressure: List<BloodPressureReading>
        val samples: List<MetricSample>
        val oura: List<nl.tufein.openconnect.core.oura.OuraDay>
        val whoop: List<nl.tufein.openconnect.core.whoop.WhoopDay>
        val hume: List<nl.tufein.openconnect.core.hume.HumeDay>
        val theirs: UserData
        try {
            activities = root.list("activities").map { activityOf(it.jsonObject) }
            daily = root.list("daily").map { dailyOf(it.jsonObject) }
            sleep = root.list("sleep").map { sleepOf(it.jsonObject) }
            body = root.list("body").map { bodyOf(it.jsonObject) }
            water = root.list("water").map { waterOf(it.jsonObject) }
            bloodPressure = root.list("bloodPressure").map { bloodPressureOf(it.jsonObject) }
            samples = root.list("samples").map { sampleOf(it.jsonArray) }
            oura = root.list("oura").map { nl.tufein.openconnect.core.oura.OuraDay.fromJson(it.toString()) }
            whoop = root.list("whoop").map { nl.tufein.openconnect.core.whoop.WhoopDay.fromJson(it.toString()) }
            hume = root.list("hume").map { nl.tufein.openconnect.core.hume.HumeDay.fromJson(it.toString()) }
            theirs = (root["userData"] as? JsonObject)?.let(::userDataOf) ?: UserData()
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            throw BackupException("This backup is damaged and was not restored (${e.message}).")
        }
        activities.forEach(repo::upsertActivity)
        daily.forEach(repo::upsertDaily)
        sleep.forEach(repo::upsertSleep)
        body.forEach(repo::upsertBody)
        water.forEach(repo::upsertWater)
        bloodPressure.forEach(repo::upsertBloodPressure)
        repo.upsertSamples(samples)
        oura.forEach(repo::upsertOuraDay)
        whoop.forEach(repo::upsertWhoopDay)
        hume.forEach(repo::upsertHumeDay)
        return RestoreReport(activities.size, daily.size, sleep.size, samples.size, createdAt, current.mergedWith(theirs))
    }

    /**
     * The activities in a file [parse] accepts, read the same way [restore] reads them, and nothing else written.
     * For the sync payload (M2 PR-C1): the engine reads the payload's sync block itself first, then asks for the
     * activities here instead of calling [restore], which would merge a whole backup unconditionally.
     */
    internal fun activitiesOf(bytes: ByteArray): List<Activity> =
        parse(bytes).list("activities").map { activityOf(it.jsonObject) }

    /**
     * The daily summaries in a file [parse] accepts, read the same way [restore] reads them, and nothing else
     * written. For the sync payload (M2 PR-C3): the engine reads the payload's sync block itself first, then asks
     * for the daily summaries here instead of calling [restore], which would merge a whole backup unconditionally.
     */
    internal fun dailySummariesOf(bytes: ByteArray): List<DailySummary> =
        parse(bytes).list("daily").map { dailyOf(it.jsonObject) }

    /**
     * The sleep summaries in a file [parse] accepts, read the same way [restore] reads them, and nothing else
     * written. For the sync payload (M2 PR-C3): as [dailySummariesOf], for the `sleep` list.
     */
    internal fun sleepSummariesOf(bytes: ByteArray): List<SleepSummary> =
        parse(bytes).list("sleep").map { sleepOf(it.jsonObject) }

    /** The two first bytes of every gzip stream. Anything else is read as plain JSON (since v1.23.0). */
    private fun isGzip(bytes: ByteArray) = bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()

    private fun parse(bytes: ByteArray): JsonObject {
        val text = try {
            if (isGzip(bytes)) {
                GZIPInputStream(bytes.inputStream()).use {
                    val unpacked = it.readNBytes(MAX_UNPACKED + 1)
                    if (unpacked.size > MAX_UNPACKED) throw BackupException("This backup is too large to restore.")
                    String(unpacked, Charsets.UTF_8)
                }
            } else {
                if (bytes.size > MAX_UNPACKED) throw BackupException("This backup is too large to restore.")
                // A byte order mark in front (some editors add one when a file is saved) is not part of the JSON.
                String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: Exception) {
            throw BackupException("This is not a Cercis backup.")
        }
        val root = try {
            Json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            throw BackupException("This is not a Cercis backup.")
        }
        // A damaged header can hold an array or object where a string or number belongs. Read those two fields as a
        // primitive only, so such a file gets the same clear refusal instead of an internal cast error.
        if ((root["format"] as? JsonPrimitive)?.contentOrNull != FORMAT) throw BackupException("This is not a Cercis backup.")
        val version = (root["version"] as? JsonPrimitive)?.intOrNull
            ?: throw BackupException("This backup has no version.")
        if (version > VERSION) throw BackupException("This backup comes from a newer version of Cercis. Update the app first.")
        return root
    }

    // ------------------------------------------------------------------------------------------------ writing

    /** Writes [value] under [key], or nothing at all when it is null (a missing field reads back as null). */
    private fun putOptional(b: JsonObjectBuilder, key: String, value: Any?) {
        when (value) {
            null -> {}
            is String -> b.put(key, value)
            is Int -> b.put(key, value)
            is Long -> b.put(key, value)
            is Double -> b.put(key, value)
            else -> error("unsupported ${value::class}")
        }
    }

    private fun userDataJson(u: UserData) = buildJsonObject {
        put("journal", u.journal)
        put("gear", u.gear)
        put("trainingPlan", u.trainingPlan)
        put("raceGoal", u.raceGoal)
        put("maxHr", u.maxHr)
        put("goals", buildJsonArray { listOf(u.weeklyGoals.intensityMinutes, u.weeklyGoals.distanceKm, u.weeklyGoals.activities).forEach { add(JsonPrimitive(it)) } })
        // Since v1.17.0. The work-outs were in UserData from v1.6.0 but never written here, so a restore lost them.
        put("workouts", u.workouts)
        put("initials", u.initials)
        // Since v1.34.0; an older backup has no notes and reads back without any.
        put("activityNotes", u.activityNotes)
    }

    private fun userDataOf(o: JsonObject): UserData {
        val goals = (o["goals"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty()
        return UserData(
            journal = o.str("journal").orEmpty(),
            gear = o.str("gear").orEmpty(),
            trainingPlan = o.str("trainingPlan").orEmpty(),
            raceGoal = o.str("raceGoal").orEmpty(),
            maxHr = o["maxHr"]?.jsonPrimitive?.intOrNull ?: 0,
            weeklyGoals = if (goals.size == 3) WeeklyGoals(goals[0], goals[1], goals[2]).coerced() else WeeklyGoals(),
            workouts = o.str("workouts").orEmpty(),
            initials = nl.tufein.openconnect.core.retro.Initials.clean(o.str("initials")),
            activityNotes = o.str("activityNotes").orEmpty(),
        )
    }

    internal fun activityJson(a: Activity) = buildJsonObject {
        put("id", a.id)
        put("source", a.source)
        putOptional(this, "externalId", a.externalId)
        put("name", a.name)
        put("sport", a.sport.key)
        put("startTime", a.startTime.toString())
        put("durationS", a.durationS)
        put("distanceM", a.distanceM)
        put("elevationGainM", a.elevationGainM)
        putOptional(this, "avgHr", a.avgHr)
        putOptional(this, "maxHr", a.maxHr)
        putOptional(this, "calories", a.calories)
        putOptional(this, "deviceName", a.deviceName)
        // v1.65.0 (B2): only when there is one, so an older backup and a newer one without them look the same
        putOptional(this, "aerobicEffect", a.aerobicEffect)
        putOptional(this, "anaerobicEffect", a.anaerobicEffect)
        putOptional(this, "perceivedEffort", a.perceivedEffort)
        putOptional(this, "feel", a.feel)
        putOptional(this, "trainingLoad", a.trainingLoad)
        // v1.66.0 (C8): only for a workout with sets
        if (a.sets.isNotEmpty()) put("sets", StrengthSets.toJson(a.sets))
        // v1.67.0 (C7): only for a pool swim
        putOptional(this, "poolLengthM", Swimming.pool(a.poolLengthM))
        if (a.lengths.isNotEmpty()) put("lengths", Swimming.toJson(a.lengths))
        // v1.68.0: only when the watch recorded laps
        if (a.laps.isNotEmpty()) put("laps", WatchLaps.toJson(a.laps))
        // v1.69.0: only when the watch wrote any
        a.stats?.takeUnless { it.isEmpty }?.let { put("stats", ActivityStats.toJson(it)) }
        // a track point is [time, lat, lon, ele, hr, cadence, power, distance] with null for what is missing
        put("track", buildJsonArray {
            a.track.forEach { p ->
                add(buildJsonArray {
                    add(JsonPrimitive(p.time.toString()))
                    for (v in listOf(p.lat, p.lon, p.ele, p.hr, p.cadence, p.power, p.distanceM)) {
                        add(
                            when (v) {
                                null -> JsonNull
                                is Int -> JsonPrimitive(v)
                                is Double -> JsonPrimitive(v)
                                else -> JsonNull
                            },
                        )
                    }
                })
            }
        })
    }

    internal fun dailyJson(d: DailySummary) = buildJsonObject {
        put("date", d.date.toString())
        put("steps", d.steps)
        putOptional(this, "stepsGoal", d.stepsGoal)
        put("distanceM", d.distanceM)
        put("activeKcal", d.activeKcal)
        put("floorsClimbed", d.floorsClimbed)
        put("moderateIntensityMin", d.moderateIntensityMin)
        put("vigorousIntensityMin", d.vigorousIntensityMin)
        putOptional(this, "restingHr", d.restingHr)
        putOptional(this, "minHr", d.minHr)
        putOptional(this, "maxHr", d.maxHr)
        putOptional(this, "avgStress", d.avgStress)
        putOptional(this, "maxStress", d.maxStress)
        putOptional(this, "bodyBatteryHigh", d.bodyBatteryHigh)
        putOptional(this, "bodyBatteryLow", d.bodyBatteryLow)
        putOptional(this, "hrvMs", d.hrvMs)
        putOptional(this, "spo2Avg", d.spo2Avg)
        putOptional(this, "spo2Min", d.spo2Min)
        putOptional(this, "respirationAvg", d.respirationAvg)
    }

    internal fun sleepJson(s: SleepSummary) = buildJsonObject {
        put("date", s.date.toString())
        put("durationS", s.durationS)
        put("deepS", s.deepS)
        put("lightS", s.lightS)
        put("remS", s.remS)
        put("awakeS", s.awakeS)
        putOptional(this, "score", s.score)
        // v1.46.0 (D3): optional, so an older app or the server simply ignores them
        s.start?.let { put("startTime", it.toString()) }
        s.end?.let { put("endTime", it.toString()) }
    }

    /** [grams] is what the person entered; body fat is optional and missing in older backups. */
    private fun bodyOf(o: JsonObject) = BodyEntry(
        date = date(o.need("date")),
        grams = o.int("grams") ?: throw BackupException("a body entry without a weight"),
        bodyFatPct = o.dbl("bodyFat"),
    )

    private fun bodyJson(b: BodyEntry) = buildJsonObject {
        put("date", b.date.toString())
        put("grams", b.grams)
        putOptional(this, "bodyFat", b.bodyFatPct)
    }

    private fun bloodPressureOf(o: JsonObject) = BloodPressureReading(
        time = try {
            Instant.parse(o.need("time"))
        } catch (e: java.time.format.DateTimeParseException) {
            throw BackupException("a blood pressure reading with a damaged time")
        },
        systolic = o.int("systolic") ?: throw BackupException("a blood pressure reading without systolic"),
        diastolic = o.int("diastolic") ?: throw BackupException("a blood pressure reading without diastolic"),
        pulse = o.int("pulse"),
        source = o.str("source") ?: BloodPressureReading.SOURCE_HAND,
    )

    private fun bloodPressureJson(r: BloodPressureReading) = buildJsonObject {
        put("time", r.time.toString())
        put("systolic", r.systolic)
        put("diastolic", r.diastolic)
        putOptional(this, "pulse", r.pulse)
        put("source", r.source)
    }

    private val BP_FAR_FUTURE: Instant = Instant.parse("2200-01-01T00:00:00Z")

    private fun waterOf(o: JsonObject) = WaterEntry(
        date = date(o.need("date")),
        millilitres = o.int("ml") ?: throw BackupException("a water entry without an amount"),
    )

    private fun waterJson(w: WaterEntry) = buildJsonObject {
        put("date", w.date.toString())
        put("ml", w.millilitres)
    }

    /** [metric code, time, day, value] keeps the many readings small. */
    private fun sampleJson(s: MetricSample): JsonElement = buildJsonArray {
        add(JsonPrimitive(s.metric.code))
        add(JsonPrimitive(s.time.toString()))
        add(JsonPrimitive(s.day.toString()))
        add(JsonPrimitive(s.value))
    }

    // ------------------------------------------------------------------------------------------------ reading

    private fun JsonObject.str(key: String): String? = this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull

    private fun JsonObject.need(key: String): String = str(key) ?: throw BackupException("An entry is missing '$key'.")

    private fun JsonObject.int(key: String): Int? = this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull

    private fun JsonObject.dbl(key: String): Double? = this[key]?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull

    private fun JsonObject.list(key: String): JsonArray = this[key]?.jsonArray ?: JsonArray(emptyList())

    private fun instant(s: String): Instant = try {
        Instant.parse(s)
    } catch (e: java.time.format.DateTimeParseException) {
        throw BackupException("An entry has a damaged time: $s")
    }

    private fun date(s: String): LocalDate = try {
        LocalDate.parse(s)
    } catch (e: java.time.format.DateTimeParseException) {
        throw BackupException("An entry has a damaged date: $s")
    }

    private fun JsonElement.dbl(): Double? = takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull

    private fun JsonElement.int(): Int? = takeIf { it !is JsonNull }?.jsonPrimitive?.intOrNull

    private fun activityOf(o: JsonObject) = Activity(
        id = o.need("id"),
        source = o.str("source") ?: "import",
        externalId = o.str("externalId"),
        name = o.str("name") ?: "",
        sport = Sport.fromKey(o.str("sport")),
        startTime = instant(o.need("startTime")),
        durationS = o.dbl("durationS") ?: 0.0,
        distanceM = o.dbl("distanceM") ?: 0.0,
        elevationGainM = o.dbl("elevationGainM") ?: 0.0,
        avgHr = o.int("avgHr"),
        maxHr = o.int("maxHr"),
        calories = o.int("calories"),
        deviceName = o.str("deviceName"),
        aerobicEffect = TrainingEffects.effect(o.dbl("aerobicEffect")),
        anaerobicEffect = TrainingEffects.effect(o.dbl("anaerobicEffect")),
        perceivedEffort = TrainingEffects.effort(o.int("perceivedEffort")),
        feel = TrainingEffects.feel(o.int("feel")),
        trainingLoad = TrainingEffects.load(o.dbl("trainingLoad")),
        sets = (o["sets"] as? JsonArray)?.let(StrengthSets::fromJson).orEmpty(),
        poolLengthM = Swimming.pool(o.dbl("poolLengthM")),
        lengths = (o["lengths"] as? JsonArray)?.let(Swimming::fromJson).orEmpty(),
        laps = (o["laps"] as? JsonArray)?.let(WatchLaps::fromJson).orEmpty(),
        stats = (o["stats"] as? JsonObject)?.let(ActivityStats::fromJson),
        track = o.list("track").map { pt ->
            val a = pt.jsonArray
            TrackPoint(
                time = instant(a[0].jsonPrimitive.content),
                lat = a[1].dbl(), lon = a[2].dbl(), ele = a[3].dbl(),
                hr = a[4].int(), cadence = a[5].int(), power = a[6].int(), distanceM = a[7].dbl(),
            )
        },
    )

    private fun dailyOf(o: JsonObject) = DailySummary(
        date = date(o.need("date")),
        steps = o.int("steps") ?: 0,
        stepsGoal = o.int("stepsGoal"),
        distanceM = o.dbl("distanceM") ?: 0.0,
        activeKcal = o.int("activeKcal") ?: 0,
        floorsClimbed = o.int("floorsClimbed") ?: 0,
        moderateIntensityMin = o.int("moderateIntensityMin") ?: 0,
        vigorousIntensityMin = o.int("vigorousIntensityMin") ?: 0,
        restingHr = o.int("restingHr"), minHr = o.int("minHr"), maxHr = o.int("maxHr"),
        avgStress = o.int("avgStress"), maxStress = o.int("maxStress"),
        bodyBatteryHigh = o.int("bodyBatteryHigh"), bodyBatteryLow = o.int("bodyBatteryLow"),
        hrvMs = o.int("hrvMs"), spo2Avg = o.int("spo2Avg"), spo2Min = o.int("spo2Min"),
        respirationAvg = o.dbl("respirationAvg"),
    )

    private fun sleepOf(o: JsonObject) = SleepSummary(
        date = date(o.need("date")),
        durationS = o.int("durationS") ?: 0,
        deepS = o.int("deepS") ?: 0,
        lightS = o.int("lightS") ?: 0,
        remS = o.int("remS") ?: 0,
        awakeS = o.int("awakeS") ?: 0,
        score = o.int("score"),
        start = moment(o, "startTime"),
        end = moment(o, "endTime"),
    )

    /** An optional moment written as ISO-8601; a damaged one is left out rather than failing the whole restore. */
    private fun moment(o: JsonObject, key: String): java.time.Instant? =
        (o[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.let { runCatching { java.time.Instant.parse(it) }.getOrNull() }

    private fun sampleOf(a: JsonArray): MetricSample {
        val code = a[0].jsonPrimitive.intOrNull ?: throw BackupException("A reading has no metric.")
        val metric = Metric.entries.firstOrNull { it.code == code } ?: throw BackupException("A reading has an unknown metric ($code).")
        return MetricSample(metric, instant(a[1].jsonPrimitive.content), date(a[2].jsonPrimitive.content), a[3].jsonPrimitive.doubleOrNull ?: throw BackupException("A reading has no value."))
    }
}
