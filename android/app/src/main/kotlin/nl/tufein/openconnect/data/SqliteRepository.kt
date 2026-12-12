package nl.tufein.openconnect.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import nl.tufein.openconnect.core.Activity
import nl.tufein.openconnect.core.ActivityStats
import nl.tufein.openconnect.core.BloodPressureReading
import nl.tufein.openconnect.core.BodyEntry
import nl.tufein.openconnect.core.DailySummary
import nl.tufein.openconnect.core.Repository
import nl.tufein.openconnect.core.SleepSummary
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.StoredReport
import nl.tufein.openconnect.core.TrackCodec
import nl.tufein.openconnect.core.StrengthSets
import nl.tufein.openconnect.core.Swimming
import nl.tufein.openconnect.core.WatchLaps
import nl.tufein.openconnect.core.TrainingEffects
import nl.tufein.openconnect.core.TrashedActivity
import nl.tufein.openconnect.core.WaterEntry
import nl.tufein.openconnect.core.watch.Metric
import nl.tufein.openconnect.core.watch.MetricSample
import java.time.Instant
import java.time.LocalDate

/** SQLite storage for everything the app keeps. Health data never leaves this file. */
class SqliteRepository(context: Context, name: String? = "openconnect.db") :
    SQLiteOpenHelper(context, name, null, VERSION),
    Repository {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE activities (
                id TEXT PRIMARY KEY, source TEXT NOT NULL, external_id TEXT, name TEXT NOT NULL,
                sport TEXT NOT NULL, start_ms INTEGER NOT NULL, duration_s REAL NOT NULL,
                distance_m REAL NOT NULL, elevation_m REAL NOT NULL, avg_hr INTEGER, max_hr INTEGER,
                calories INTEGER, device TEXT, track BLOB NOT NULL,
                te_aerobic REAL, te_anaerobic REAL, effort INTEGER, feel INTEGER, te_load REAL, sets TEXT, pool_m REAL, lengths TEXT, laps TEXT, stats TEXT)""",
        )
        db.execSQL("CREATE INDEX idx_activities_start ON activities(start_ms)")
        db.execSQL(
            """CREATE TABLE daily (
                date TEXT PRIMARY KEY, steps INTEGER NOT NULL, steps_goal INTEGER, distance_m REAL NOT NULL,
                active_kcal INTEGER NOT NULL, floors INTEGER NOT NULL, moderate_min INTEGER NOT NULL,
                vigorous_min INTEGER NOT NULL, resting_hr INTEGER, min_hr INTEGER, max_hr INTEGER,
                avg_stress INTEGER, max_stress INTEGER, bb_high INTEGER, bb_low INTEGER,
                hrv_ms INTEGER, spo2_avg INTEGER, spo2_min INTEGER, resp_avg REAL)""",
        )
        db.execSQL(
            """CREATE TABLE sleep (
                date TEXT PRIMARY KEY, duration_s INTEGER NOT NULL, deep_s INTEGER NOT NULL,
                light_s INTEGER NOT NULL, rem_s INTEGER NOT NULL, awake_s INTEGER NOT NULL, score INTEGER,
                start_ms INTEGER, end_ms INTEGER)""",
        )
        db.execSQL("CREATE TABLE body_weight (date TEXT PRIMARY KEY, grams INTEGER NOT NULL, body_fat REAL)")
        db.execSQL("CREATE TABLE water_log (date TEXT PRIMARY KEY, ml INTEGER NOT NULL)")
        db.execSQL(
            """CREATE TABLE reports (
                kind TEXT NOT NULL, subject TEXT NOT NULL, text TEXT NOT NULL, provider TEXT NOT NULL,
                model TEXT, facts_hash TEXT NOT NULL, created_ms INTEGER NOT NULL,
                PRIMARY KEY (kind, subject))""",
        )
        createWatchTables(db)
        createOuraTable(db)
        createWhoopTable(db)
        createHumeTable(db)
        createTrashTable(db)
        createBloodPressureTable(db)
        createSyncTables(db)
    }

    /**
     * M2 PR-C2 (schema 16): the encrypted device-sync engine's durable state, in this same database file (no
     * separate sync database). The ledger, the applied-message ids and the small state values all live here so
     * that applying one pulled envelope — repository write, ledger entry, applied message and cursor — is one
     * transaction on one connection (see SqliteSyncStore). Nothing here is user data worth a backup: the state
     * rebuilds by re-walking the relay, and key material never enters these tables at all.
     */
    private fun createSyncTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_messages (message_id BLOB PRIMARY KEY, applied_ms INTEGER NOT NULL)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS sync_records (
                kind TEXT, record_id TEXT, stamp_ms INTEGER, sender_id BLOB, message_id BLOB,
                deleted INTEGER, hash BLOB, PRIMARY KEY (kind, record_id))""",
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_state (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
    }

    /** v1.41.0 (D5): blood pressure readings, one row per moment, typed in or read from Health Connect. */
    private fun createBloodPressureTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS blood_pressure (
                time_ms INTEGER PRIMARY KEY, systolic INTEGER NOT NULL, diastolic INTEGER NOT NULL,
                pulse INTEGER, source TEXT NOT NULL)""",
        )
    }

    /**
     * v1.35.0 (E4): deleted activities, kept 30 days. The same columns as `activities` (so a row moves across whole, track
     * and all, without being decoded) plus the moment it was deleted.
     */
    private fun createTrashTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS trash (
                id TEXT PRIMARY KEY, source TEXT NOT NULL, external_id TEXT, name TEXT NOT NULL,
                sport TEXT NOT NULL, start_ms INTEGER NOT NULL, duration_s REAL NOT NULL,
                distance_m REAL NOT NULL, elevation_m REAL NOT NULL, avg_hr INTEGER, max_hr INTEGER,
                calories INTEGER, device TEXT, track BLOB NOT NULL, deleted_ms INTEGER NOT NULL,
                te_aerobic REAL, te_anaerobic REAL, effort INTEGER, feel INTEGER, te_load REAL, sets TEXT, pool_m REAL, lengths TEXT, laps TEXT, stats TEXT)""",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_trash_start ON trash(start_ms)")
    }

    /** v0.50.0: the Hume Band's days (read from Health Connect), one JSON row per day, kept apart from the other devices' tables. */
    private fun createHumeTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE hume_days (date TEXT PRIMARY KEY, json TEXT NOT NULL)")
    }

    /** v0.49.0: the WHOOP band's days, one JSON row per day, kept apart from the watch's and the ring's tables. */
    private fun createWhoopTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE whoop_days (date TEXT PRIMARY KEY, json TEXT NOT NULL)")
    }

    /** v1.0.6: the weight the person entered by hand, one row per day, body fat optional. */
    private fun createBodyTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS body_weight (date TEXT PRIMARY KEY, grams INTEGER NOT NULL, body_fat REAL)")
    }

    /** v1.1.0: the water the person logged, a running total per day. Garmin's API has no water, so it stays local. */
    private fun createWaterTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS water_log (date TEXT PRIMARY KEY, ml INTEGER NOT NULL)")
    }

    /** v0.17.0: the Oura Ring's days, one JSON row per day, kept apart from the watch's tables. */
    private fun createOuraTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE oura_days (date TEXT PRIMARY KEY, json TEXT NOT NULL)")
    }

    /** Readings from a watch, one row per metric and moment, and the watch files that were already read. */
    private fun createWatchTables(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE samples (
                metric INTEGER NOT NULL, ts INTEGER NOT NULL, day TEXT NOT NULL, value REAL NOT NULL,
                PRIMARY KEY (metric, ts)) WITHOUT ROWID""",
        )
        db.execSQL("CREATE INDEX idx_samples_day ON samples(day)")
        db.execSQL("CREATE TABLE watch_files (path TEXT PRIMARY KEY, size INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // v0.3.0: watch data. Existing rows keep working: the new daily columns are nullable.
            for (column in listOf("hrv_ms INTEGER", "spo2_avg INTEGER", "spo2_min INTEGER", "resp_avg REAL")) {
                db.execSQL("ALTER TABLE daily ADD COLUMN $column")
            }
            createWatchTables(db)
        }
        if (oldVersion < 3) {
            createOuraTable(db)
            // v0.16.0 put ring workouts among the activities; from now on the ring keeps its own data. The ring's
            // numbers it filled into empty fields of the watch's days cannot be told apart and stay.
            db.delete("activities", "source = ?", arrayOf("oura"))
        }
        if (oldVersion < 4) createWhoopTable(db)
        if (oldVersion < 5) createHumeTable(db)
        if (oldVersion < 6) {
            // v1.0.6: the weight the person entered by hand, one row per day, body fat optional.
            createBodyTable(db)
        }
        if (oldVersion < 7) {
            // v1.1.0: the water the person logged, a running total per day.
            createWaterTable(db)
        }
        if (oldVersion < 8) {
            // v1.35.0: the trash. Nothing existing changes.
            createTrashTable(db)
        }
        if (oldVersion < 9) {
            // v1.41.0: blood pressure. Nothing existing changes.
            createBloodPressureTable(db)
        }
        if (oldVersion < 10) {
            // v1.46.0 (D3): when a night began and ended. Existing nights keep null: their sources never said.
            // only what is missing: a database that already has a column (a half-finished upgrade, a test) keeps it
            val have = db.rawQuery("PRAGMA table_info(sleep)", null).use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
            }
            if ("start_ms" !in have) db.execSQL("ALTER TABLE sleep ADD COLUMN start_ms INTEGER")
            if ("end_ms" !in have) db.execSQL("ALTER TABLE sleep ADD COLUMN end_ms INTEGER")
        }
        if (oldVersion < 11) {
            // v1.65.0 (B2): the watch's Training Effect and load, and the effort and feel answered on it. Existing activities keep
            // null; a trash made by the step to 8 above already has the columns, so only what is missing is added.
            for (table in listOf("activities", "trash")) {
                val have = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
                }
                for ((column, type) in EFFECT_COLUMNS) {
                    if (column !in have) db.execSQL("ALTER TABLE $table ADD COLUMN $column $type")
                }
            }
        }
        if (oldVersion < 12) {
            // v1.66.0 (C8): the sets of a strength workout, as JSON. Existing activities keep null: no sets were read.
            for (table in listOf("activities", "trash")) {
                val have = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
                }
                if ("sets" !in have) db.execSQL("ALTER TABLE $table ADD COLUMN sets TEXT")
            }
        }
        if (oldVersion < 13) {
            // v1.67.0 (C7): the pool's length and the lengths of a pool swim, as JSON. Existing activities keep null.
            for (table in listOf("activities", "trash")) {
                val have = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
                }
                if ("pool_m" !in have) db.execSQL("ALTER TABLE $table ADD COLUMN pool_m REAL")
                if ("lengths" !in have) db.execSQL("ALTER TABLE $table ADD COLUMN lengths TEXT")
            }
        }
        if (oldVersion < 14) {
            // v1.68.0: the laps the watch recorded, as JSON. Existing activities keep null: no laps were read.
            for (table in listOf("activities", "trash")) {
                val have = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
                }
                if ("laps" !in have) db.execSQL("ALTER TABLE $table ADD COLUMN laps TEXT")
            }
        }
        if (oldVersion < 15) {
            // v1.69.0: the watch's stats of an activity, as JSON. Existing activities keep null: none were read.
            for (table in listOf("activities", "trash")) {
                val have = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
                }
                if ("stats" !in have) db.execSQL("ALTER TABLE $table ADD COLUMN stats TEXT")
            }
        }
        if (oldVersion < 16) {
            // M2 PR-C2: the device-sync tables. Nothing existing changes; the new tables start empty and the
            // first sync walks the relay from seq 0 (the durable state rebuilds itself, see createSyncTables).
            createSyncTables(db)
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    // ------------------------------------------------------------------------- activities

    override fun upsertActivity(activity: Activity) {
        val values = ContentValues().apply {
            put("id", activity.id)
            put("source", activity.source)
            put("external_id", activity.externalId)
            put("name", activity.name)
            put("sport", activity.sport.key)
            put("start_ms", activity.startTime.toEpochMilli())
            put("duration_s", activity.durationS)
            put("distance_m", activity.distanceM)
            put("elevation_m", activity.elevationGainM)
            put("avg_hr", activity.avgHr)
            put("max_hr", activity.maxHr)
            put("calories", activity.calories)
            put("device", activity.deviceName)
            put("track", TrackCodec.encode(activity.track))
            put("te_aerobic", TrainingEffects.effect(activity.aerobicEffect))
            put("te_anaerobic", TrainingEffects.effect(activity.anaerobicEffect))
            put("effort", TrainingEffects.effort(activity.perceivedEffort))
            put("feel", TrainingEffects.feel(activity.feel))
            put("te_load", TrainingEffects.load(activity.trainingLoad))
            put("sets", StrengthSets.encode(activity.sets))
            put("pool_m", Swimming.pool(activity.poolLengthM))
            put("lengths", Swimming.encode(activity.lengths))
            put("laps", WatchLaps.encode(activity.laps))
            put("stats", ActivityStats.encode(activity.stats))
        }
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict("activities", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            // an id lives in one place: storing it again (a restore from a backup, say) takes it out of the trash
            db.delete("trash", "id = ?", arrayOf(activity.id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun Cursor.activity(withTrack: Boolean): Activity = Activity(
        id = getString(getColumnIndexOrThrow("id")),
        source = getString(getColumnIndexOrThrow("source")),
        externalId = stringOrNull("external_id"),
        name = getString(getColumnIndexOrThrow("name")),
        sport = Sport.fromKey(getString(getColumnIndexOrThrow("sport"))),
        startTime = Instant.ofEpochMilli(getLong(getColumnIndexOrThrow("start_ms"))),
        durationS = getDouble(getColumnIndexOrThrow("duration_s")),
        distanceM = getDouble(getColumnIndexOrThrow("distance_m")),
        elevationGainM = getDouble(getColumnIndexOrThrow("elevation_m")),
        avgHr = intOrNull("avg_hr"),
        maxHr = intOrNull("max_hr"),
        calories = intOrNull("calories"),
        deviceName = stringOrNull("device"),
        track = if (withTrack) TrackCodec.decode(getBlob(getColumnIndexOrThrow("track"))) else emptyList(),
        aerobicEffect = TrainingEffects.effect(doubleOrNull("te_aerobic")),
        anaerobicEffect = TrainingEffects.effect(doubleOrNull("te_anaerobic")),
        perceivedEffort = TrainingEffects.effort(intOrNull("effort")),
        feel = TrainingEffects.feel(intOrNull("feel")),
        trainingLoad = TrainingEffects.load(doubleOrNull("te_load")),
        // like the track, only for one activity: listings do not select the column
        sets = if (withTrack) StrengthSets.decode(stringOrNull("sets")) else emptyList(),
        poolLengthM = Swimming.pool(doubleOrNull("pool_m")),
        lengths = if (withTrack) Swimming.decode(stringOrNull("lengths")) else emptyList(),
        laps = if (withTrack) WatchLaps.decode(stringOrNull("laps")) else emptyList(),
        stats = if (withTrack) ActivityStats.decode(stringOrNull("stats")) else null,
    )

    override fun getActivity(id: String): Activity? =
        readableDatabase.query("activities", null, "id = ?", arrayOf(id), null, null, null).use {
            if (it.moveToFirst()) it.activity(withTrack = true) else null
        }

    override fun listActivities(sport: Sport?, start: Instant?, end: Instant?, limit: Int, offset: Int): List<Activity> {
        val where = ArrayList<String>()
        val args = ArrayList<String>()
        if (sport != null) {
            where.add("sport = ?")
            args.add(sport.key)
        }
        if (start != null) {
            where.add("start_ms >= ?")
            args.add(start.toEpochMilli().toString())
        }
        if (end != null) {
            where.add("start_ms < ?")
            args.add(end.toEpochMilli().toString())
        }
        // The track blob is deliberately not selected: listings only need the summary.
        val columns = arrayOf(
            "id", "source", "external_id", "name", "sport", "start_ms", "duration_s", "distance_m",
            "elevation_m", "avg_hr", "max_hr", "calories", "device", "te_aerobic", "te_anaerobic", "effort", "feel", "te_load",
            "pool_m",
        )
        readableDatabase.query(
            "activities", columns, where.joinToString(" AND ").ifEmpty { null }, args.toTypedArray().ifEmpty { null },
            null, null, "start_ms DESC", "$offset, $limit",
        ).use { cursor ->
            val out = ArrayList<Activity>(cursor.count)
            while (cursor.moveToNext()) out.add(cursor.activity(withTrack = false))
            return out
        }
    }

    override fun deleteActivity(id: String) {
        writableDatabase.delete("activities", "id = ?", arrayOf(id))
    }

    // ------------------------------------------------------------------------------ trash

    override fun trashActivity(id: String, now: Instant): Boolean = moveRow("activities", "trash", id, deletedMs = now.toEpochMilli())

    override fun restoreActivity(id: String): Boolean = moveRow("trash", "activities", id, deletedMs = null)

    /** Moves one row between `activities` and `trash` in one transaction, the track as stored. False when it is not there. */
    private fun moveRow(from: String, to: String, id: String, deletedMs: Long?): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val columns = ACTIVITY_COLUMNS.joinToString(", ")
            if (deletedMs != null) {
                db.execSQL(
                    "INSERT OR REPLACE INTO $to ($columns, deleted_ms) SELECT $columns, ? FROM $from WHERE id = ?",
                    arrayOf<Any?>(deletedMs, id),
                )
            } else {
                db.execSQL("INSERT OR REPLACE INTO $to ($columns) SELECT $columns FROM $from WHERE id = ?", arrayOf<Any?>(id))
            }
            val moved = db.delete(from, "id = ?", arrayOf(id)) > 0
            db.setTransactionSuccessful()
            return moved
        } finally {
            db.endTransaction()
        }
    }

    override fun listTrash(): List<TrashedActivity> =
        readableDatabase.query(
            "trash", (ACTIVITY_COLUMNS - "track" - "sets" - "lengths" - "laps" - "stats").toTypedArray() + "deleted_ms", null, null, null, null, "deleted_ms DESC, id",
        ).use { cursor ->
            val out = ArrayList<TrashedActivity>(cursor.count)
            while (cursor.moveToNext()) {
                out.add(TrashedActivity(cursor.activity(withTrack = false), Instant.ofEpochMilli(cursor.getLong(cursor.getColumnIndexOrThrow("deleted_ms")))))
            }
            out
        }

    override fun purgeTrash(before: Instant?): List<String> {
        val where = before?.let { "deleted_ms < ?" }
        val args = before?.let { arrayOf(it.toEpochMilli().toString()) }
        val db = writableDatabase
        db.beginTransaction()
        try {
            val ids = db.query("trash", arrayOf("id"), where, args, null, null, "id").use { c ->
                val out = ArrayList<String>(c.count)
                while (c.moveToNext()) out.add(c.getString(0))
                out
            }
            db.delete("trash", where, args)
            db.setTransactionSuccessful()
            return ids
        } finally {
            db.endTransaction()
        }
    }

    override fun trashHolds(start: Instant, end: Instant): Boolean =
        readableDatabase.rawQuery(
            "SELECT 1 FROM trash WHERE start_ms >= ? AND start_ms < ? LIMIT 1",
            arrayOf(start.toEpochMilli().toString(), end.toEpochMilli().toString()),
        ).use { it.moveToFirst() }

    fun countActivities(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM activities", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    // ------------------------------------------------------------------------------- health

    override fun upsertDaily(daily: DailySummary) {
        val values = ContentValues().apply {
            put("date", daily.date.toString())
            put("steps", daily.steps)
            put("steps_goal", daily.stepsGoal)
            put("distance_m", daily.distanceM)
            put("active_kcal", daily.activeKcal)
            put("floors", daily.floorsClimbed)
            put("moderate_min", daily.moderateIntensityMin)
            put("vigorous_min", daily.vigorousIntensityMin)
            put("resting_hr", daily.restingHr)
            put("min_hr", daily.minHr)
            put("max_hr", daily.maxHr)
            put("avg_stress", daily.avgStress)
            put("max_stress", daily.maxStress)
            put("bb_high", daily.bodyBatteryHigh)
            put("bb_low", daily.bodyBatteryLow)
            put("hrv_ms", daily.hrvMs)
            put("spo2_avg", daily.spo2Avg)
            put("spo2_min", daily.spo2Min)
            put("resp_avg", daily.respirationAvg)
        }
        writableDatabase.insertWithOnConflict("daily", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun listDaily(start: LocalDate, end: LocalDate): List<DailySummary> =
        readableDatabase.query("daily", null, "date >= ? AND date <= ?", arrayOf(start.toString(), end.toString()), null, null, "date ASC")
            .use { c ->
                val out = ArrayList<DailySummary>(c.count)
                while (c.moveToNext()) {
                    out.add(
                        DailySummary(
                            date = LocalDate.parse(c.getString(c.getColumnIndexOrThrow("date"))),
                            steps = c.getInt(c.getColumnIndexOrThrow("steps")),
                            stepsGoal = c.intOrNull("steps_goal"),
                            distanceM = c.getDouble(c.getColumnIndexOrThrow("distance_m")),
                            activeKcal = c.getInt(c.getColumnIndexOrThrow("active_kcal")),
                            floorsClimbed = c.getInt(c.getColumnIndexOrThrow("floors")),
                            moderateIntensityMin = c.getInt(c.getColumnIndexOrThrow("moderate_min")),
                            vigorousIntensityMin = c.getInt(c.getColumnIndexOrThrow("vigorous_min")),
                            restingHr = c.intOrNull("resting_hr"),
                            minHr = c.intOrNull("min_hr"),
                            maxHr = c.intOrNull("max_hr"),
                            avgStress = c.intOrNull("avg_stress"),
                            maxStress = c.intOrNull("max_stress"),
                            bodyBatteryHigh = c.intOrNull("bb_high"),
                            bodyBatteryLow = c.intOrNull("bb_low"),
                            hrvMs = c.intOrNull("hrv_ms"),
                            spo2Avg = c.intOrNull("spo2_avg"),
                            spo2Min = c.intOrNull("spo2_min"),
                            respirationAvg = c.doubleOrNull("resp_avg"),
                        ),
                    )
                }
                out
            }

    override fun upsertSleep(sleep: SleepSummary) {
        val values = ContentValues().apply {
            put("date", sleep.date.toString())
            put("duration_s", sleep.durationS)
            put("deep_s", sleep.deepS)
            put("light_s", sleep.lightS)
            put("rem_s", sleep.remS)
            put("awake_s", sleep.awakeS)
            put("score", sleep.score)
            put("start_ms", sleep.start?.toEpochMilli())
            put("end_ms", sleep.end?.toEpochMilli())
        }
        writableDatabase.insertWithOnConflict("sleep", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun listSleep(start: LocalDate, end: LocalDate): List<SleepSummary> =
        readableDatabase.query("sleep", null, "date >= ? AND date <= ?", arrayOf(start.toString(), end.toString()), null, null, "date ASC")
            .use { c ->
                val out = ArrayList<SleepSummary>(c.count)
                while (c.moveToNext()) {
                    out.add(
                        SleepSummary(
                            date = LocalDate.parse(c.getString(c.getColumnIndexOrThrow("date"))),
                            durationS = c.getInt(c.getColumnIndexOrThrow("duration_s")),
                            deepS = c.getInt(c.getColumnIndexOrThrow("deep_s")),
                            lightS = c.getInt(c.getColumnIndexOrThrow("light_s")),
                            remS = c.getInt(c.getColumnIndexOrThrow("rem_s")),
                            awakeS = c.getInt(c.getColumnIndexOrThrow("awake_s")),
                            score = c.intOrNull("score"),
                            start = c.longOrNull("start_ms")?.let(Instant::ofEpochMilli),
                            end = c.longOrNull("end_ms")?.let(Instant::ofEpochMilli),
                        ),
                    )
                }
                out
            }

    // ---------------------------------------------------------------------------- watch data

    // ------------------------------------------------------------------------- body (weight entered by hand)

    override fun upsertBody(entry: BodyEntry) {
        val values = ContentValues().apply {
            put("date", entry.date.toString())
            put("grams", entry.grams)
            put("body_fat", entry.bodyFatPct)
        }
        writableDatabase.insertWithOnConflict("body_weight", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun listBody(start: LocalDate, end: LocalDate): List<BodyEntry> =
        readableDatabase.query("body_weight", null, "date >= ? AND date <= ?", arrayOf(start.toString(), end.toString()), null, null, "date ASC")
            .use { c ->
                val out = ArrayList<BodyEntry>(c.count)
                while (c.moveToNext()) {
                    out.add(
                        BodyEntry(
                            date = LocalDate.parse(c.getString(c.getColumnIndexOrThrow("date"))),
                            grams = c.getInt(c.getColumnIndexOrThrow("grams")),
                            bodyFatPct = c.getDouble(c.getColumnIndexOrThrow("body_fat")).takeIf { !c.isNull(c.getColumnIndexOrThrow("body_fat")) },
                        ),
                    )
                }
                out
            }

    // ------------------------------------------------------------------------- blood pressure (v1.41.0)

    override fun upsertBloodPressure(reading: BloodPressureReading) {
        val values = ContentValues().apply {
            put("time_ms", reading.time.toEpochMilli())
            put("systolic", reading.systolic)
            put("diastolic", reading.diastolic)
            put("pulse", reading.pulse)
            put("source", reading.source)
        }
        writableDatabase.insertWithOnConflict("blood_pressure", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun listBloodPressure(from: Instant, to: Instant): List<BloodPressureReading> =
        readableDatabase.query(
            "blood_pressure", null, "time_ms >= ? AND time_ms <= ?",
            arrayOf(from.toEpochMilli().toString(), to.toEpochMilli().toString()), null, null, "time_ms ASC",
        ).use { c ->
            val out = ArrayList<BloodPressureReading>(c.count)
            val pulse = c.getColumnIndexOrThrow("pulse")
            while (c.moveToNext()) {
                out.add(
                    BloodPressureReading(
                        time = Instant.ofEpochMilli(c.getLong(c.getColumnIndexOrThrow("time_ms"))),
                        systolic = c.getInt(c.getColumnIndexOrThrow("systolic")),
                        diastolic = c.getInt(c.getColumnIndexOrThrow("diastolic")),
                        pulse = if (c.isNull(pulse)) null else c.getInt(pulse),
                        source = c.getString(c.getColumnIndexOrThrow("source")),
                    ),
                )
            }
            out
        }

    override fun deleteBloodPressure(time: Instant) {
        writableDatabase.delete("blood_pressure", "time_ms = ?", arrayOf(time.toEpochMilli().toString()))
    }

    // ------------------------------------------------------------------------- water (logged by hand)

    override fun upsertWater(entry: WaterEntry) {
        val values = ContentValues().apply {
            put("date", entry.date.toString())
            put("ml", entry.millilitres)
        }
        writableDatabase.insertWithOnConflict("water_log", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun listWater(start: LocalDate, end: LocalDate): List<WaterEntry> =
        readableDatabase.query("water_log", null, "date >= ? AND date <= ?", arrayOf(start.toString(), end.toString()), null, null, "date ASC")
            .use { c ->
                val out = ArrayList<WaterEntry>(c.count)
                while (c.moveToNext()) {
                    out.add(
                        WaterEntry(
                            date = LocalDate.parse(c.getString(c.getColumnIndexOrThrow("date"))),
                            millilitres = c.getInt(c.getColumnIndexOrThrow("ml")),
                        ),
                    )
                }
                out
            }

    // ------------------------------------------------------------------------- watch samples

    override fun upsertSamples(samples: List<MetricSample>) {
        if (samples.isEmpty()) return
        inTransaction {
            val db = writableDatabase
            val statement = db.compileStatement("INSERT OR REPLACE INTO samples (metric, ts, day, value) VALUES (?, ?, ?, ?)")
            for (sample in samples) {
                statement.clearBindings()
                statement.bindLong(1, sample.metric.code.toLong())
                statement.bindLong(2, sample.time.epochSecond)
                statement.bindString(3, sample.day.toString())
                statement.bindDouble(4, sample.value)
                statement.executeInsert()
            }
        }
    }

    override fun listSamples(start: LocalDate, end: LocalDate, metric: Metric?): List<MetricSample> {
        val where = StringBuilder("day >= ? AND day <= ?")
        val args = arrayListOf(start.toString(), end.toString())
        if (metric != null) {
            where.append(" AND metric = ?")
            args.add(metric.code.toString())
        }
        readableDatabase.query("samples", null, where.toString(), args.toTypedArray(), null, null, "ts ASC, metric ASC").use { c ->
            val out = ArrayList<MetricSample>(c.count)
            while (c.moveToNext()) {
                val kind = Metric.fromCode(c.getInt(c.getColumnIndexOrThrow("metric"))) ?: continue
                out.add(
                    MetricSample(
                        metric = kind,
                        time = Instant.ofEpochSecond(c.getLong(c.getColumnIndexOrThrow("ts"))),
                        day = LocalDate.parse(c.getString(c.getColumnIndexOrThrow("day"))),
                        value = c.getDouble(c.getColumnIndexOrThrow("value")),
                    ),
                )
            }
            return out
        }
    }

    override fun watchFileSize(path: String): Long? =
        readableDatabase.query("watch_files", arrayOf("size"), "path = ?", arrayOf(path), null, null, null).use {
            if (it.moveToFirst()) it.getLong(0) else null
        }

    override fun markWatchFile(path: String, size: Long) {
        val values = ContentValues().apply {
            put("path", path)
            put("size", size)
        }
        writableDatabase.insertWithOnConflict("watch_files", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ------------------------------------------------------------------------------ reports

    override fun getReport(kind: String, subject: String): StoredReport? =
        readableDatabase.query("reports", null, "kind = ? AND subject = ?", arrayOf(kind, subject), null, null, null).use { c ->
            if (!c.moveToFirst()) {
                null
            } else {
                StoredReport(
                    kind = kind,
                    subject = subject,
                    text = c.getString(c.getColumnIndexOrThrow("text")),
                    provider = c.getString(c.getColumnIndexOrThrow("provider")),
                    model = c.stringOrNull("model"),
                    factsHash = c.getString(c.getColumnIndexOrThrow("facts_hash")),
                    createdAt = Instant.ofEpochMilli(c.getLong(c.getColumnIndexOrThrow("created_ms"))),
                )
            }
        }

    override fun saveReport(report: StoredReport) {
        val values = ContentValues().apply {
            put("kind", report.kind)
            put("subject", report.subject)
            put("text", report.text)
            put("provider", report.provider)
            put("model", report.model)
            put("facts_hash", report.factsHash)
            put("created_ms", report.createdAt.toEpochMilli())
        }
        writableDatabase.insertWithOnConflict("reports", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun upsertOuraDay(day: nl.tufein.openconnect.core.oura.OuraDay) {
        val values = ContentValues().apply {
            put("date", day.day)
            put("json", day.toJson())
        }
        writableDatabase.insertWithOnConflict("oura_days", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun listOuraDays(start: LocalDate, end: LocalDate): List<nl.tufein.openconnect.core.oura.OuraDay> =
        readableDatabase.query("oura_days", arrayOf("json"), "date >= ? AND date <= ?", arrayOf(start.toString(), end.toString()), null, null, "date").use { c ->
            buildList {
                while (c.moveToNext()) {
                    runCatching { nl.tufein.openconnect.core.oura.OuraDay.fromJson(c.getString(0)) }.getOrNull()?.let(::add)
                }
            }
        }

    override fun upsertWhoopDay(day: nl.tufein.openconnect.core.whoop.WhoopDay) {
        val values = ContentValues().apply {
            put("date", day.day)
            put("json", day.toJson())
        }
        writableDatabase.insertWithOnConflict("whoop_days", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun listWhoopDays(start: LocalDate, end: LocalDate): List<nl.tufein.openconnect.core.whoop.WhoopDay> =
        readableDatabase.query("whoop_days", arrayOf("json"), "date >= ? AND date <= ?", arrayOf(start.toString(), end.toString()), null, null, "date").use { c ->
            buildList {
                while (c.moveToNext()) {
                    runCatching { nl.tufein.openconnect.core.whoop.WhoopDay.fromJson(c.getString(0)) }.getOrNull()?.let(::add)
                }
            }
        }

    override fun upsertHumeDay(day: nl.tufein.openconnect.core.hume.HumeDay) {
        val values = ContentValues().apply {
            put("date", day.day)
            put("json", day.toJson())
        }
        writableDatabase.insertWithOnConflict("hume_days", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun listHumeDays(start: LocalDate, end: LocalDate): List<nl.tufein.openconnect.core.hume.HumeDay> =
        readableDatabase.query("hume_days", arrayOf("json"), "date >= ? AND date <= ?", arrayOf(start.toString(), end.toString()), null, null, "date").use { c ->
            buildList {
                while (c.moveToNext()) {
                    runCatching { nl.tufein.openconnect.core.hume.HumeDay.fromJson(c.getString(0)) }.getOrNull()?.let(::add)
                }
            }
        }

    override fun clearAll() {
        writableDatabase.beginTransaction()
        try {
            for (table in listOf(
                "activities", "trash", "daily", "sleep", "body_weight", "water_log", "blood_pressure", "reports", "samples", "watch_files",
                "oura_days", "whoop_days", "hume_days", "sync_messages", "sync_records", "sync_state",
            )) writableDatabase.delete(table, null, null)
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    /** Run many writes in one transaction (a demo load is thousands of rows). */
    fun <T> inTransaction(block: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val result = block()
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        /** The schema version. Raise it with a migration in [onUpgrade] and a fixture in SchemaMigrationTest. */
        const val VERSION = 16

        /** The columns `activities` and `trash` share (the trash adds `deleted_ms`); copied by name, so their order does not matter. */
        private val ACTIVITY_COLUMNS = listOf(
            "id", "source", "external_id", "name", "sport", "start_ms", "duration_s", "distance_m",
            "elevation_m", "avg_hr", "max_hr", "calories", "device", "track",
            "te_aerobic", "te_anaerobic", "effort", "feel", "te_load", "sets", "pool_m", "lengths", "laps", "stats",
        )

        /** v1.65.0 (B2): the columns schema 11 added to `activities` and `trash`, with their types. */
        private val EFFECT_COLUMNS = listOf(
            "te_aerobic" to "REAL", "te_anaerobic" to "REAL", "effort" to "INTEGER", "feel" to "INTEGER", "te_load" to "REAL",
        )
    }
}

private fun Cursor.intOrNull(column: String): Int? =
    getColumnIndexOrThrow(column).let { if (isNull(it)) null else getInt(it) }

private fun Cursor.longOrNull(column: String): Long? =
    getColumnIndexOrThrow(column).let { if (isNull(it)) null else getLong(it) }

private fun Cursor.doubleOrNull(column: String): Double? =
    getColumnIndexOrThrow(column).let { if (isNull(it)) null else getDouble(it) }

private fun Cursor.stringOrNull(column: String): String? =
    getColumnIndexOrThrow(column).let { if (isNull(it)) null else getString(it) }
