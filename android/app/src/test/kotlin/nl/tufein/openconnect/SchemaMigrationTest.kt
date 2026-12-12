package nl.tufein.openconnect

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import nl.tufein.openconnect.core.TrackCodec
import nl.tufein.openconnect.data.SqliteRepository
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * v0.56.0 (milestone M3, "your data is safe"): the database of every schema version that was ever released is rebuilt here
 * exactly as that release created it, filled, and opened by the current code. Nothing may be lost, the result must have
 * the same tables, columns and indexes as a fresh install, and the only thing a migration may delete is documented below.
 *
 * **When the schema changes** (`SqliteRepository.VERSION` goes up) add the next fixture here; the last test fails until
 * you do. The fixtures are written out in full and never generated from the current code, because a test that builds the
 * old database with today's code proves nothing about yesterday's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SchemaMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "migration-test.db"

    @After
    fun clean() {
        context.deleteDatabase(name)
        context.deleteDatabase("fresh-test.db")
    }

    // ----------------------------------------------------------------------------------------------- the old schemas

    private val activities = """CREATE TABLE activities (
        id TEXT PRIMARY KEY, source TEXT NOT NULL, external_id TEXT, name TEXT NOT NULL,
        sport TEXT NOT NULL, start_ms INTEGER NOT NULL, duration_s REAL NOT NULL,
        distance_m REAL NOT NULL, elevation_m REAL NOT NULL, avg_hr INTEGER, max_hr INTEGER,
        calories INTEGER, device TEXT, track BLOB NOT NULL)"""
    private val activitiesIndex = "CREATE INDEX idx_activities_start ON activities(start_ms)"

    /** v1.65.0 (B2): the watch's Training Effect, effort, feel and load, five nullable columns at the end. */
    private val activitiesV11 = """CREATE TABLE activities (
        id TEXT PRIMARY KEY, source TEXT NOT NULL, external_id TEXT, name TEXT NOT NULL,
        sport TEXT NOT NULL, start_ms INTEGER NOT NULL, duration_s REAL NOT NULL,
        distance_m REAL NOT NULL, elevation_m REAL NOT NULL, avg_hr INTEGER, max_hr INTEGER,
        calories INTEGER, device TEXT, track BLOB NOT NULL,
        te_aerobic REAL, te_anaerobic REAL, effort INTEGER, feel INTEGER, te_load REAL)"""

    /** v1.66.0 (C8): the sets of a strength workout as JSON, one nullable column at the end. */
    private val activitiesV12 = activitiesV11.removeSuffix(")") + ", sets TEXT)"

    /** v1.67.0 (C7): the pool's length and the lengths of a pool swim as JSON, two nullable columns at the end. */
    private val activitiesV13 = activitiesV12.removeSuffix(")") + ", pool_m REAL, lengths TEXT)"

    /** v1.68.0: the watch's laps as JSON, one nullable column at the end. */
    private val activitiesV14 = activitiesV13.removeSuffix(")") + ", laps TEXT)"

    /** v1.69.0: the watch's stats as JSON, one nullable column at the end. */
    private val activitiesV15 = activitiesV14.removeSuffix(")") + ", stats TEXT)"

    /** Stats with a pause, a top speed, a descent and a frosty start, as `ActivityStats.encode` writes them. */
    private val statsJson = """{"elapsedS":1900.0,"movingS":1750.5,"maxSpeedMps":5.25,"descentM":28,"avgTempC":4,"minTempC":-2,"maxTempC":9}"""

    /** A warm-up lap and an interval, as `WatchLaps.encode` writes them. */
    private val lapsJson =
        """[{"start":"2026-05-01T07:00:00Z","durationS":600.0,"distanceM":1800.0,"avgHr":128,"intensity":"warmup"},{"start":"2026-05-01T07:10:00Z","durationS":240.0,"distanceM":1000.0,"avgHr":171,"avgPower":310,"ascentM":4,"intensity":"interval"}]"""

    /** A length of freestyle and a rest at the wall after it, as `Swimming.encode` writes them. */
    private val lengthsJson =
        """[{"start":"2026-05-01T07:00:00Z","durationS":31.0,"type":"active","strokes":16,"stroke":"freestyle"},{"durationS":20.0,"type":"rest"}]"""

    /** A bench press set and a rest after it, as `StrengthSets.encode` writes them. */
    private val setsJson =
        """[{"start":"2026-05-01T07:00:00Z","durationS":45.0,"type":"active","reps":10,"weightKg":60.0,"exercise":"bench_press"},{"durationS":90.0,"type":"rest"}]"""
    private val dailyV1 = """CREATE TABLE daily (
        date TEXT PRIMARY KEY, steps INTEGER NOT NULL, steps_goal INTEGER, distance_m REAL NOT NULL,
        active_kcal INTEGER NOT NULL, floors INTEGER NOT NULL, moderate_min INTEGER NOT NULL,
        vigorous_min INTEGER NOT NULL, resting_hr INTEGER, min_hr INTEGER, max_hr INTEGER,
        avg_stress INTEGER, max_stress INTEGER, bb_high INTEGER, bb_low INTEGER)"""
    private val dailyV2 = """CREATE TABLE daily (
        date TEXT PRIMARY KEY, steps INTEGER NOT NULL, steps_goal INTEGER, distance_m REAL NOT NULL,
        active_kcal INTEGER NOT NULL, floors INTEGER NOT NULL, moderate_min INTEGER NOT NULL,
        vigorous_min INTEGER NOT NULL, resting_hr INTEGER, min_hr INTEGER, max_hr INTEGER,
        avg_stress INTEGER, max_stress INTEGER, bb_high INTEGER, bb_low INTEGER,
        hrv_ms INTEGER, spo2_avg INTEGER, spo2_min INTEGER, resp_avg REAL)"""
    private val sleep = """CREATE TABLE sleep (
        date TEXT PRIMARY KEY, duration_s INTEGER NOT NULL, deep_s INTEGER NOT NULL,
        light_s INTEGER NOT NULL, rem_s INTEGER NOT NULL, awake_s INTEGER NOT NULL, score INTEGER)"""

    /** v1.46.0 (D3): the night's start and end, added as two nullable columns. */
    private val sleepV10 = """CREATE TABLE sleep (
        date TEXT PRIMARY KEY, duration_s INTEGER NOT NULL, deep_s INTEGER NOT NULL,
        light_s INTEGER NOT NULL, rem_s INTEGER NOT NULL, awake_s INTEGER NOT NULL, score INTEGER,
        start_ms INTEGER, end_ms INTEGER)"""
    private val reports = """CREATE TABLE reports (
        kind TEXT NOT NULL, subject TEXT NOT NULL, text TEXT NOT NULL, provider TEXT NOT NULL,
        model TEXT, facts_hash TEXT NOT NULL, created_ms INTEGER NOT NULL,
        PRIMARY KEY (kind, subject))"""
    private val samples = """CREATE TABLE samples (
        metric INTEGER NOT NULL, ts INTEGER NOT NULL, day TEXT NOT NULL, value REAL NOT NULL,
        PRIMARY KEY (metric, ts)) WITHOUT ROWID"""
    private val samplesIndex = "CREATE INDEX idx_samples_day ON samples(day)"
    private val watchFiles = "CREATE TABLE watch_files (path TEXT PRIMARY KEY, size INTEGER NOT NULL)"
    private val oura = "CREATE TABLE oura_days (date TEXT PRIMARY KEY, json TEXT NOT NULL)"
    private val whoop = "CREATE TABLE whoop_days (date TEXT PRIMARY KEY, json TEXT NOT NULL)"
    private val hume = "CREATE TABLE hume_days (date TEXT PRIMARY KEY, json TEXT NOT NULL)"

    /** v1.0.6: the weight entered by hand, one row per day, body fat optional. */
    private val bodyWeight = "CREATE TABLE body_weight (date TEXT PRIMARY KEY, grams INTEGER NOT NULL, body_fat REAL)"

    /** v1.1.0: the water logged by hand, a running total per day. */
    private val water = "CREATE TABLE water_log (date TEXT PRIMARY KEY, ml INTEGER NOT NULL)"

    /** v1.35.0: deleted activities, kept 30 days; the columns of `activities` plus when it was deleted. */
    private val trash = """CREATE TABLE trash (
        id TEXT PRIMARY KEY, source TEXT NOT NULL, external_id TEXT, name TEXT NOT NULL,
        sport TEXT NOT NULL, start_ms INTEGER NOT NULL, duration_s REAL NOT NULL,
        distance_m REAL NOT NULL, elevation_m REAL NOT NULL, avg_hr INTEGER, max_hr INTEGER,
        calories INTEGER, device TEXT, track BLOB NOT NULL, deleted_ms INTEGER NOT NULL)"""
    private val trashIndex = "CREATE INDEX idx_trash_start ON trash(start_ms)"

    /** v1.65.0 (B2): the same four columns, after `deleted_ms`. */
    private val trashV11 = """CREATE TABLE trash (
        id TEXT PRIMARY KEY, source TEXT NOT NULL, external_id TEXT, name TEXT NOT NULL,
        sport TEXT NOT NULL, start_ms INTEGER NOT NULL, duration_s REAL NOT NULL,
        distance_m REAL NOT NULL, elevation_m REAL NOT NULL, avg_hr INTEGER, max_hr INTEGER,
        calories INTEGER, device TEXT, track BLOB NOT NULL, deleted_ms INTEGER NOT NULL,
        te_aerobic REAL, te_anaerobic REAL, effort INTEGER, feel INTEGER, te_load REAL)"""

    /** v1.66.0 (C8): the same column, at the end. */
    private val trashV12 = trashV11.removeSuffix(")") + ", sets TEXT)"

    /** v1.67.0 (C7): the same two columns, at the end. */
    private val trashV13 = trashV12.removeSuffix(")") + ", pool_m REAL, lengths TEXT)"

    /** v1.68.0: the same column, at the end. */
    private val trashV14 = trashV13.removeSuffix(")") + ", laps TEXT)"

    /** v1.69.0: the same column, at the end. */
    private val trashV15 = trashV14.removeSuffix(")") + ", stats TEXT)"
    private val bloodPressure = """CREATE TABLE blood_pressure (
                time_ms INTEGER PRIMARY KEY, systolic INTEGER NOT NULL, diastolic INTEGER NOT NULL,
                pulse INTEGER, source TEXT NOT NULL)"""

    /** M2 PR-C2 (schema 16): the encrypted device-sync state, three new tables and nothing else changes. */
    private val syncMessages = "CREATE TABLE sync_messages (message_id BLOB PRIMARY KEY, applied_ms INTEGER NOT NULL)"
    private val syncRecords = """CREATE TABLE sync_records (
                kind TEXT, record_id TEXT, stamp_ms INTEGER, sender_id BLOB, message_id BLOB,
                deleted INTEGER, hash BLOB, PRIMARY KEY (kind, record_id))"""
    private val syncState = "CREATE TABLE sync_state (key TEXT PRIMARY KEY, value TEXT NOT NULL)"

    /** A track of two points as `TrackCodec` wrote it in v0.2.0, frozen as bytes (gzip). */
    private val frozenTrack = (
        "1f8b08000000000000ff63646060606260609cfb483e9ec15e9ef78a033397d101470da070054300c3090638607ea12e2f2bd6c02c59cae06801e4573af0402400fcef0f4c43000000"
        ).chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Schema versions: 1 = v0.2.0, 2 = v0.3.0 (watch), 3 = v0.17.0 (Oura), 4 = v0.49.0 (WHOOP), 5 = v0.50.0 (Hume), 6 = v1.0.6 (weight), 7 = v1.1.0 (water), 8 = v1.35.0 (trash), 9 = v1.41.0 (blood pressure), 10 = v1.46.0 (night times), 11 = v1.65.0 (Training Effect), 12 = v1.66.0 (strength sets), 13 = v1.67.0 (pool lengths), 14 = v1.68.0 (watch laps), 15 = v1.69.0 (watch stats), 16 = M2 PR-C2 (device-sync tables). */
    private val versions = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)

    /** The database as that release created it, with a little of everything in it. */
    private fun build(version: Int) {
        context.deleteDatabase(name)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name), null).use { db ->
            db.execSQL(if (version >= 15) activitiesV15 else if (version >= 14) activitiesV14 else if (version >= 13) activitiesV13 else if (version >= 12) activitiesV12 else if (version >= 11) activitiesV11 else activities)
            db.execSQL(activitiesIndex)
            db.execSQL(if (version == 1) dailyV1 else dailyV2)
            db.execSQL(if (version >= 10) sleepV10 else sleep)
            db.execSQL(reports)
            if (version >= 2) {
                db.execSQL(samples)
                db.execSQL(samplesIndex)
                db.execSQL(watchFiles)
            }
            if (version >= 3) db.execSQL(oura)
            if (version >= 4) db.execSQL(whoop)
            if (version >= 5) db.execSQL(hume)
            if (version >= 6) db.execSQL(bodyWeight)
            if (version >= 7) db.execSQL(water)
            if (version >= 8) {
                db.execSQL(if (version >= 15) trashV15 else if (version >= 14) trashV14 else if (version >= 13) trashV13 else if (version >= 12) trashV12 else if (version >= 11) trashV11 else trash)
                db.execSQL(trashIndex)
            }
            if (version >= 9) db.execSQL(bloodPressure)

            db.execSQL("INSERT INTO daily (date, steps, steps_goal, distance_m, active_kcal, floors, moderate_min, vigorous_min, resting_hr, min_hr, max_hr, avg_stress, max_stress, bb_high, bb_low) VALUES ('2026-05-01', 8000, 10000, 6000.0, 300, 5, 20, 5, 52, 48, 150, 30, 80, 90, 20)")
            if (version >= 10) {
                db.execSQL("INSERT INTO sleep VALUES ('2026-05-01', 27000, 5000, 14000, 6000, 2000, 84, 1777584600000, 1777613400000)")
            } else {
                db.execSQL("INSERT INTO sleep VALUES ('2026-05-01', 27000, 5000, 14000, 6000, 2000, 84)")
            }
            if (version >= 15) {
                db.execSQL(
                    "INSERT INTO activities VALUES ('garmin-1', 'garmin', '99', 'Morning run', 'running', 1777615200000, 1800.5, 5000.25, 31.0, 150, 175, 420, 'fenix 8', ?, 3.2, 1.1, 7, 75, 144.0, ?, 25.0, ?, ?, ?)",
                    arrayOf<Any?>(frozenTrack, setsJson, lengthsJson, lapsJson, statsJson),
                )
            } else if (version >= 14) {
                db.execSQL(
                    "INSERT INTO activities VALUES ('garmin-1', 'garmin', '99', 'Morning run', 'running', 1777615200000, 1800.5, 5000.25, 31.0, 150, 175, 420, 'fenix 8', ?, 3.2, 1.1, 7, 75, 144.0, ?, 25.0, ?, ?)",
                    arrayOf<Any?>(frozenTrack, setsJson, lengthsJson, lapsJson),
                )
            } else if (version >= 13) {
                db.execSQL(
                    "INSERT INTO activities VALUES ('garmin-1', 'garmin', '99', 'Morning run', 'running', 1777615200000, 1800.5, 5000.25, 31.0, 150, 175, 420, 'fenix 8', ?, 3.2, 1.1, 7, 75, 144.0, ?, 25.0, ?)",
                    arrayOf<Any?>(frozenTrack, setsJson, lengthsJson),
                )
            } else if (version >= 12) {
                db.execSQL(
                    "INSERT INTO activities VALUES ('garmin-1', 'garmin', '99', 'Morning run', 'running', 1777615200000, 1800.5, 5000.25, 31.0, 150, 175, 420, 'fenix 8', ?, 3.2, 1.1, 7, 75, 144.0, ?)",
                    arrayOf<Any?>(frozenTrack, setsJson),
                )
            } else if (version >= 11) {
                db.execSQL(
                    "INSERT INTO activities VALUES ('garmin-1', 'garmin', '99', 'Morning run', 'running', 1777615200000, 1800.5, 5000.25, 31.0, 150, 175, 420, 'fenix 8', ?, 3.2, 1.1, 7, 75, 144.0)",
                    arrayOf<Any?>(frozenTrack),
                )
            } else {
                db.execSQL(
                    "INSERT INTO activities VALUES ('garmin-1', 'garmin', '99', 'Morning run', 'running', 1777615200000, 1800.5, 5000.25, 31.0, 150, 175, 420, 'fenix 8', ?)",
                    arrayOf<Any?>(frozenTrack),
                )
            }
            if (version < 3) {
                // Until v0.17.0 ring workouts were stored among the activities; the migration to 3 removes exactly these.
                db.execSQL("INSERT INTO activities VALUES ('oura-1', 'oura', 'w1', 'Ring workout', 'running', 1777701600000, 900.0, 2000.0, 0.0, NULL, NULL, 200, NULL, ?)", arrayOf<Any?>(frozenTrack))
            }
            db.execSQL("INSERT INTO reports VALUES ('weekly', '2026-W18', 'A good week.', 'claude', 'claude-opus-5-5', 'abc123', 1777700000000)")
            if (version >= 2) {
                db.execSQL("INSERT INTO daily (date, steps, distance_m, active_kcal, floors, moderate_min, vigorous_min, hrv_ms, spo2_avg, spo2_min, resp_avg) VALUES ('2026-05-02', 100, 80.0, 5, 0, 0, 0, 55, 96, 91, 14.5)")
                db.execSQL("INSERT INTO samples VALUES (0, 1777615200, '2026-05-01', 61.0)")
                db.execSQL("INSERT INTO samples VALUES (0, 1777615260, '2026-05-01', 62.0)")
                db.execSQL("INSERT INTO watch_files VALUES ('Monitor/A.FIT', 1234)")
            }
            if (version >= 3) db.execSQL("""INSERT INTO oura_days VALUES ('2026-05-01', '{"day":"2026-05-01","readiness":81}')""")
            if (version >= 4) db.execSQL("""INSERT INTO whoop_days VALUES ('2026-05-01', '{"day":"2026-05-01","recovery":70}')""")
            if (version >= 5) db.execSQL("""INSERT INTO hume_days VALUES ('2026-05-01', '{"day":"2026-05-01","steps":4000}')""")
            if (version >= 6) db.execSQL("INSERT INTO body_weight VALUES ('2026-05-03', 81500, 17.0)")
            if (version >= 7) db.execSQL("INSERT INTO water_log VALUES ('2026-05-03', 1250)")
            if (version >= 15) {
                db.execSQL(
                    "INSERT INTO trash VALUES ('watch-2', 'watch', NULL, 'Deleted ride', 'cycling', 1777788000000, 3600.0, 30000.0, 120.0, 140, 165, 800, 'fenix 8', ?, 1777800000000, 2.5, 0.4, 5, 50, 61.5, ?, 50.0, ?, ?, ?)",
                    arrayOf<Any?>(frozenTrack, setsJson, lengthsJson, lapsJson, statsJson),
                )
            } else if (version >= 14) {
                db.execSQL(
                    "INSERT INTO trash VALUES ('watch-2', 'watch', NULL, 'Deleted ride', 'cycling', 1777788000000, 3600.0, 30000.0, 120.0, 140, 165, 800, 'fenix 8', ?, 1777800000000, 2.5, 0.4, 5, 50, 61.5, ?, 50.0, ?, ?)",
                    arrayOf<Any?>(frozenTrack, setsJson, lengthsJson, lapsJson),
                )
            } else if (version >= 13) {
                db.execSQL(
                    "INSERT INTO trash VALUES ('watch-2', 'watch', NULL, 'Deleted ride', 'cycling', 1777788000000, 3600.0, 30000.0, 120.0, 140, 165, 800, 'fenix 8', ?, 1777800000000, 2.5, 0.4, 5, 50, 61.5, ?, 50.0, ?)",
                    arrayOf<Any?>(frozenTrack, setsJson, lengthsJson),
                )
            } else if (version >= 12) {
                db.execSQL(
                    "INSERT INTO trash VALUES ('watch-2', 'watch', NULL, 'Deleted ride', 'cycling', 1777788000000, 3600.0, 30000.0, 120.0, 140, 165, 800, 'fenix 8', ?, 1777800000000, 2.5, 0.4, 5, 50, 61.5, ?)",
                    arrayOf<Any?>(frozenTrack, setsJson),
                )
            } else if (version >= 11) {
                db.execSQL(
                    "INSERT INTO trash VALUES ('watch-2', 'watch', NULL, 'Deleted ride', 'cycling', 1777788000000, 3600.0, 30000.0, 120.0, 140, 165, 800, 'fenix 8', ?, 1777800000000, 2.5, 0.4, 5, 50, 61.5)",
                    arrayOf<Any?>(frozenTrack),
                )
            } else if (version >= 8) {
                db.execSQL(
                    "INSERT INTO trash VALUES ('watch-2', 'watch', NULL, 'Deleted ride', 'cycling', 1777788000000, 3600.0, 30000.0, 120.0, 140, 165, 800, 'fenix 8', ?, 1777800000000)",
                    arrayOf<Any?>(frozenTrack),
                )
            }
            if (version >= 9) db.execSQL("INSERT INTO blood_pressure VALUES (1777791600000, 128, 82, 64, 'hand')")
            if (version >= 16) {
                db.execSQL(syncMessages)
                db.execSQL(syncRecords)
                db.execSQL(syncState)
                db.execSQL("INSERT INTO sync_state VALUES ('workspace_id', '0123456789abcdef0123456789abcdef')")
                db.execSQL("INSERT INTO sync_messages VALUES (?, 1777800000000)", arrayOf<Any?>(ByteArray(16) { 1 }))
                db.execSQL(
                    "INSERT INTO sync_records VALUES ('activity', 'act-1', 1000, ?, ?, 0, ?)",
                    arrayOf<Any?>(ByteArray(16) { 2 }, ByteArray(16) { 1 }, ByteArray(32) { 3 }),
                )
            }
            db.version = version
        }
    }

    // -------------------------------------------------------------------------------------------------- the checks

    private fun SQLiteDatabase.scalar(sql: String): String? = rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun SQLiteDatabase.columnsOf(table: String): Set<String> = rawQuery("PRAGMA table_info($table)", null).use { c ->
        val out = HashSet<String>()
        while (c.moveToNext()) out += "${c.getString(1)} ${c.getString(2)} notnull=${c.getInt(3)} pk=${c.getInt(5)}"
        out
    }

    private fun SQLiteDatabase.names(type: String): Set<String> = rawQuery("SELECT name FROM sqlite_master WHERE type='$type' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%'", null).use { c ->
        val out = HashSet<String>()
        while (c.moveToNext()) out += c.getString(0)
        out
    }

    private fun upgraded(version: Int): SqliteRepository {
        build(version)
        return SqliteRepository(context, name = name)
    }

    @Test
    fun `a database of every released schema opens and keeps all its rows`() {
        for (version in versions) {
            val repo = upgraded(version)
            try {
                val db = repo.writableDatabase
                assertEquals("8000", db.scalar("SELECT steps FROM daily WHERE date='2026-05-01'"), "v$version: daily steps")
                assertEquals("90", db.scalar("SELECT bb_high FROM daily WHERE date='2026-05-01'"), "v$version: Body Battery")
                assertEquals("84", db.scalar("SELECT score FROM sleep WHERE date='2026-05-01'"), "v$version: sleep score")
                assertEquals("A good week.", db.scalar("SELECT text FROM reports WHERE kind='weekly'"), "v$version: report")
                assertEquals("Morning run", db.scalar("SELECT name FROM activities WHERE id='garmin-1'"), "v$version: activity")
                val track = db.rawQuery("SELECT track FROM activities WHERE id='garmin-1'", null).use { it.moveToFirst(); it.getBlob(0) }
                assertTrue(frozenTrack.contentEquals(track), "v$version: the track bytes are untouched")
                assertEquals(2, TrackCodec.decode(track).size, "v$version: the old track still decodes")
                if (version >= 2) {
                    assertEquals("55", db.scalar("SELECT hrv_ms FROM daily WHERE date='2026-05-02'"), "v$version: HRV")
                    assertEquals("2", db.scalar("SELECT COUNT(*) FROM samples"), "v$version: samples")
                    assertEquals("1234", db.scalar("SELECT size FROM watch_files WHERE path='Monitor/A.FIT'"), "v$version: watch files")
                }
                if (version >= 3) assertEquals("""{"day":"2026-05-01","readiness":81}""", db.scalar("SELECT json FROM oura_days"), "v$version: Oura")
                if (version >= 4) assertEquals("""{"day":"2026-05-01","recovery":70}""", db.scalar("SELECT json FROM whoop_days"), "v$version: WHOOP")
                if (version >= 5) assertEquals("""{"day":"2026-05-01","steps":4000}""", db.scalar("SELECT json FROM hume_days"), "v$version: Hume")
                if (version >= 8) assertEquals("Deleted ride", db.scalar("SELECT name FROM trash WHERE id='watch-2'"), "v$version: trash")
                if (version >= 9) assertEquals("128", db.scalar("SELECT systolic FROM blood_pressure WHERE time_ms=1777791600000"), "v$version: blood pressure")
                // v1.46.0: a night from before schema 10 has no times; one from schema 10 keeps them
                assertEquals(if (version >= 10) "1777584600000" else null, db.scalar("SELECT start_ms FROM sleep WHERE date='2026-05-01'"), "v$version: sleep start")
                // v1.65.0: an activity from before schema 11 has no Training Effect; one from schema 11 keeps it, in the trash too
                assertEquals(if (version >= 11) "3.2" else null, db.scalar("SELECT te_aerobic FROM activities WHERE id='garmin-1'"), "v$version: Training Effect")
                if (version >= 8) assertEquals(if (version >= 11) "5" else null, db.scalar("SELECT effort FROM trash WHERE id='watch-2'"), "v$version: effort in the trash")
                if (version >= 8) assertEquals(if (version >= 11) "61.5" else null, db.scalar("SELECT te_load FROM trash WHERE id='watch-2'"), "v$version: load in the trash")
                // v1.66.0: strength sets from schema 12 stay, in the trash too; older rows have none
                assertEquals(if (version >= 12) setsJson else null, db.scalar("SELECT sets FROM activities WHERE id='garmin-1'"), "v$version: sets")
                if (version >= 8) assertEquals(if (version >= 12) setsJson else null, db.scalar("SELECT sets FROM trash WHERE id='watch-2'"), "v$version: sets in the trash")
                // v1.67.0: the pool and its lengths from schema 13 stay, in the trash too; older rows have none
                // SQLite may hand a whole REAL back as text without its ".0", so compare the number
                assertEquals(if (version >= 13) 25.0 else null, db.scalar("SELECT pool_m FROM activities WHERE id='garmin-1'")?.toDouble(), "v$version: pool")
                assertEquals(if (version >= 13) lengthsJson else null, db.scalar("SELECT lengths FROM activities WHERE id='garmin-1'"), "v$version: lengths")
                if (version >= 8) assertEquals(if (version >= 13) 50.0 else null, db.scalar("SELECT pool_m FROM trash WHERE id='watch-2'")?.toDouble(), "v$version: pool in the trash")
                if (version >= 8) assertEquals(if (version >= 13) lengthsJson else null, db.scalar("SELECT lengths FROM trash WHERE id='watch-2'"), "v$version: lengths in the trash")
                // v1.68.0: the watch's laps from schema 14 stay, in the trash too; older rows have none
                assertEquals(if (version >= 14) lapsJson else null, db.scalar("SELECT laps FROM activities WHERE id='garmin-1'"), "v$version: laps")
                if (version >= 8) assertEquals(if (version >= 14) lapsJson else null, db.scalar("SELECT laps FROM trash WHERE id='watch-2'"), "v$version: laps in the trash")
                // v1.69.0: the watch's stats from schema 15 stay, in the trash too; older rows have none
                assertEquals(if (version >= 15) statsJson else null, db.scalar("SELECT stats FROM activities WHERE id='garmin-1'"), "v$version: stats")
                if (version >= 8) assertEquals(if (version >= 15) statsJson else null, db.scalar("SELECT stats FROM trash WHERE id='watch-2'"), "v$version: stats in the trash")
                // M2 PR-C2 (schema 16): every upgraded database has the sync tables; one built at 16 keeps its rows
                if (version >= 16) {
                    assertEquals("0123456789abcdef0123456789abcdef", db.scalar("SELECT value FROM sync_state WHERE key='workspace_id'"), "v$version: sync state")
                    assertEquals("1", db.scalar("SELECT COUNT(*) FROM sync_messages"), "v$version: sync messages")
                    assertEquals("act-1", db.scalar("SELECT record_id FROM sync_records"), "v$version: sync ledger")
                } else {
                    assertEquals("0", db.scalar("SELECT COUNT(*) FROM sync_messages"), "v$version: sync tables start empty")
                    assertEquals("0", db.scalar("SELECT COUNT(*) FROM sync_records"), "v$version: sync ledger starts empty")
                    assertEquals("0", db.scalar("SELECT COUNT(*) FROM sync_state"), "v$version: sync state starts empty")
                }
            } finally {
                repo.close()
            }
        }
    }

    @Test
    fun `the application can read and write the upgraded database`() {
        for (version in versions) {
            val repo = upgraded(version)
            try {
                val day = LocalDate.parse("2026-05-01")
                val daily = repo.listDaily(day, day).single()
                assertEquals(8000, daily.steps, "v$version")
                assertEquals(1, repo.listSleep(day, day).size, "v$version")
                val night = repo.listSleep(day, day).single()
                assertEquals(if (version >= 10) java.time.Instant.ofEpochMilli(1777613400000) else null, night.end, "v$version: sleep end")
                repo.upsertSleep(night.copy(start = java.time.Instant.parse("2026-04-30T22:00:00Z"), end = java.time.Instant.parse("2026-05-01T06:00:00Z")))
                assertEquals(java.time.Instant.parse("2026-04-30T22:00:00Z"), repo.listSleep(day, day).single().start, "v$version: times are written")
                assertEquals("Morning run", repo.getActivity("garmin-1")!!.name, "v$version")
                // v1.65.0: the Training Effect reads back, and an activity written now keeps it through the trash and back
                assertEquals(if (version >= 11) 3.2 else null, repo.getActivity("garmin-1")!!.aerobicEffect, "v$version")
                assertEquals(if (version >= 11) 144.0 else null, repo.getActivity("garmin-1")!!.trainingLoad, "v$version: load")
                val bench = nl.tufein.openconnect.core.StrengthSet(
                    start = java.time.Instant.parse("2026-05-01T07:00:00Z"), durationS = 45.0, reps = 10, weightKg = 60.0,
                    exercise = nl.tufein.openconnect.core.ExerciseCategory.BENCH_PRESS,
                )
                val rest = nl.tufein.openconnect.core.StrengthSet(durationS = 90.0, rest = true)
                assertEquals(if (version >= 12) listOf(bench, rest) else emptyList(), repo.getActivity("garmin-1")!!.sets, "v$version: sets")
                assertEquals(emptyList(), repo.listActivities().single { it.id == "garmin-1" }.sets, "v$version: a listing leaves the sets out, like the track")
                val crawl = nl.tufein.openconnect.core.SwimLength(
                    start = java.time.Instant.parse("2026-05-01T07:00:00Z"), durationS = 31.0, strokes = 16,
                    stroke = nl.tufein.openconnect.core.SwimStroke.FREESTYLE,
                )
                val wall = nl.tufein.openconnect.core.SwimLength(durationS = 20.0, rest = true)
                assertEquals(if (version >= 13) listOf(crawl, wall) else emptyList(), repo.getActivity("garmin-1")!!.lengths, "v$version: lengths")
                assertEquals(if (version >= 13) 25.0 else null, repo.getActivity("garmin-1")!!.poolLengthM, "v$version: pool")
                val listed = repo.listActivities().single { it.id == "garmin-1" }
                assertEquals(emptyList(), listed.lengths, "v$version: a listing leaves the lengths out, like the track")
                assertEquals(if (version >= 13) 25.0 else null, listed.poolLengthM, "v$version: but not the pool")
                val warmUp = nl.tufein.openconnect.core.WatchLap(
                    start = java.time.Instant.parse("2026-05-01T07:00:00Z"), durationS = 600.0, distanceM = 1800.0, avgHr = 128,
                    intensity = nl.tufein.openconnect.core.LapIntensity.WARMUP,
                )
                val hard = nl.tufein.openconnect.core.WatchLap(
                    start = java.time.Instant.parse("2026-05-01T07:10:00Z"), durationS = 240.0, distanceM = 1000.0, avgHr = 171, avgPower = 310,
                    ascentM = 4, intensity = nl.tufein.openconnect.core.LapIntensity.INTERVAL,
                )
                assertEquals(if (version >= 14) listOf(warmUp, hard) else emptyList(), repo.getActivity("garmin-1")!!.laps, "v$version: laps")
                assertEquals(emptyList(), listed.laps, "v$version: a listing leaves the laps out, like the track")
                val frosty = nl.tufein.openconnect.core.ActivityStats(
                    elapsedS = 1900.0, movingS = 1750.5, maxSpeedMps = 5.25, descentM = 28, avgTempC = 4, minTempC = -2, maxTempC = 9,
                )
                assertEquals(if (version >= 15) frosty else null, repo.getActivity("garmin-1")!!.stats, "v$version: stats")
                assertEquals(null, listed.stats, "v$version: a listing leaves the stats out")
                val squat = bench.copy(reps = 5, weightKg = 100.0, exercise = nl.tufein.openconnect.core.ExerciseCategory.SQUAT)
                val back25 = crawl.copy(durationS = 38.0, strokes = 21, stroke = nl.tufein.openconnect.core.SwimStroke.BACKSTROKE)
                repo.upsertActivity(
                    repo.getActivity("garmin-1")!!.copy(
                        aerobicEffect = 3.4, anaerobicEffect = 0.8, perceivedEffort = 6, feel = 50, trainingLoad = 98.25, sets = listOf(squat, rest),
                        poolLengthM = 33.33, lengths = listOf(back25, wall), laps = listOf(hard, warmUp),
                        stats = frosty.copy(minTempC = null, maxSpeedMps = 4.5),
                    ),
                )
                assertEquals(2, repo.getActivity("garmin-1")!!.track.size, "v$version")
                // and it still takes new data, in the tables the old schema did not have
                repo.upsertDaily(daily.copy(steps = 8001, hrvMs = 60))
                assertEquals(8001, repo.listDaily(day, day).single().steps, "v$version")
                // v1.35.0: every upgraded database has a working trash, and an activity goes there and back whole
                assertTrue(repo.trashActivity("garmin-1", java.time.Instant.parse("2026-05-04T10:00:00Z")), "v$version")
                assertTrue(repo.listTrash().any { it.activity.id == "garmin-1" }, "v$version")
                assertTrue(repo.restoreActivity("garmin-1"), "v$version")
                assertEquals(2, repo.getActivity("garmin-1")!!.track.size, "v$version: the track came back")
                val back = repo.getActivity("garmin-1")!!
                assertEquals(
                    listOf<Any?>(3.4, 0.8, 6, 50, 98.25),
                    listOf(back.aerobicEffect, back.anaerobicEffect, back.perceivedEffort, back.feel, back.trainingLoad),
                    "v$version: and its Training Effect",
                )
                assertEquals(listOf(squat, rest), back.sets, "v$version: and its sets")
                assertEquals(33.33, back.poolLengthM, "v$version: and its pool")
                assertEquals(listOf(back25, wall), back.lengths, "v$version: and its lengths")
                assertEquals(listOf(hard, warmUp), back.laps, "v$version: and its laps")
                assertEquals(frosty.copy(minTempC = null, maxSpeedMps = 4.5), back.stats, "v$version: and its stats")
            } finally {
                repo.close()
            }
        }
    }

    @Test
    fun `the only thing a migration deletes is the ring's workouts from before schema 3`() {
        for (version in versions) {
            val repo = upgraded(version)
            try {
                val ring = repo.writableDatabase.scalar("SELECT COUNT(*) FROM activities WHERE source='oura'")
                assertEquals("0", ring, "v$version: ring workouts no longer sit among the activities")
                val all = repo.writableDatabase.scalar("SELECT COUNT(*) FROM activities")
                assertEquals("1", all, "v$version: the Garmin activity stays")
            } finally {
                repo.close()
            }
        }
    }

    @Test
    fun `an upgraded database has the same tables, columns and indexes as a fresh install`() {
        context.deleteDatabase("fresh-test.db")
        val fresh = SqliteRepository(context, name = "fresh-test.db")
        val wanted = fresh.writableDatabase.let { db -> db.names("table") to db.names("index") }
        val wantedColumns = fresh.writableDatabase.let { db -> wanted.first.associateWith { t -> db.columnsOf(t) } }
        fresh.close()
        for (version in versions) {
            val repo = upgraded(version)
            try {
                val db = repo.writableDatabase
                assertEquals(wanted.first, db.names("table"), "v$version: tables")
                assertEquals(wanted.second, db.names("index"), "v$version: indexes")
                for (table in wanted.first) assertEquals(wantedColumns.getValue(table), db.columnsOf(table), "v$version: columns of $table")
            } finally {
                repo.close()
            }
        }
    }

    @Test
    fun `every schema version has a fixture here (add the next one when the schema changes)`() {
        assertEquals(SqliteRepository.VERSION, versions.max(), "SqliteRepository.VERSION changed: add a fixture for the new schema to SchemaMigrationTest")
        assertEquals((1..SqliteRepository.VERSION).toList(), versions, "no schema version may be skipped")
    }
}
