import Foundation

/// Wat het Today-scherm in één keer nodig heeft.
struct TodaySnapshot: Equatable {
    var daily: Daily?
    var sleep: Sleep?
    var lastActivity: ActivitySummary?
    var recentActivities: [ActivitySummary] = []
    var activityCount: Int = 0
    var dailyCount: Int = 0
    var sleepCount: Int = 0

    var isEmpty: Bool { activityCount == 0 && dailyCount == 0 && sleepCount == 0 }
}

/// De lokale opslag van het concept: drie tabellen, bewust géén
/// schema-16-pariteit met Android.
///
/// Tabellen (kolommen gespiegeld aan docs/OPEN-FORMAT.md):
/// - `activity_summary` — PK `id` (de activiteit-id uit het bestand),
///   verder de velden uit `Models/ActivitySummary.swift`;
/// - `daily` — PK `date` ("YYYY-MM-DD"), plus een lokale `source`-kolom;
/// - `sleep` — PK `date` (de einddag van de nacht), plus een lokale
///   `source`-kolom;
/// - `meta` — migratie-markers; `schema_subset=1` zegt dat dit de
///   bewuste drie-tabellen-subset is en niet het Android-schema.
///
/// Vervangen bij import = INSERT OR REPLACE op de primaire sleutel;
/// verwijderen doet deze laag nooit (behalve expliciet de demodata).
final class TodayStore {
    let db: SqliteWrapper

    init(db: SqliteWrapper) throws {
        self.db = db
        try migrate()
    }

    /// Maakt de tabellen aan als ze er nog niet zijn en zet de
    /// subset-marker. Idempotent: opnieuw aanroepen doet niets stuk.
    func migrate() throws {
        try db.execute("""
            CREATE TABLE IF NOT EXISTS meta (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );
            """)
        try db.execute("""
            CREATE TABLE IF NOT EXISTS activity_summary (
                id TEXT PRIMARY KEY,
                source TEXT NOT NULL,
                external_id TEXT,
                name TEXT NOT NULL,
                sport TEXT NOT NULL,
                start_time TEXT NOT NULL,
                duration_s REAL NOT NULL,
                distance_m REAL NOT NULL,
                elevation_gain_m REAL NOT NULL,
                avg_hr INTEGER,
                max_hr INTEGER,
                calories INTEGER,
                device_name TEXT,
                aerobic_effect REAL,
                anaerobic_effect REAL,
                training_load REAL,
                perceived_effort INTEGER,
                feel INTEGER
            );
            """)
        try db.execute("""
            CREATE INDEX IF NOT EXISTS idx_activity_start
                ON activity_summary(start_time);
            """)
        try db.execute("""
            CREATE TABLE IF NOT EXISTS daily (
                date TEXT PRIMARY KEY,
                source TEXT NOT NULL DEFAULT 'import',
                steps INTEGER NOT NULL,
                steps_goal INTEGER,
                distance_m REAL NOT NULL,
                active_kcal INTEGER NOT NULL,
                floors_climbed INTEGER NOT NULL,
                moderate_intensity_min INTEGER NOT NULL,
                vigorous_intensity_min INTEGER NOT NULL,
                resting_hr INTEGER,
                min_hr INTEGER,
                max_hr INTEGER,
                avg_stress INTEGER,
                max_stress INTEGER,
                body_battery_high INTEGER,
                body_battery_low INTEGER,
                hrv_ms INTEGER,
                spo2_avg INTEGER,
                spo2_min INTEGER,
                respiration_avg REAL
            );
            """)
        try db.execute("""
            CREATE TABLE IF NOT EXISTS sleep (
                date TEXT PRIMARY KEY,
                source TEXT NOT NULL DEFAULT 'import',
                duration_s REAL NOT NULL,
                deep_s REAL NOT NULL,
                light_s REAL NOT NULL,
                rem_s REAL NOT NULL,
                awake_s REAL NOT NULL,
                score INTEGER,
                start_time TEXT,
                end_time TEXT
            );
            """)
        try db.execute(
            "INSERT OR IGNORE INTO meta(key, value) VALUES('schema_subset', '1');"
        )
    }

    func schemaSubsetMarker() throws -> String? {
        let rows = try db.query("SELECT value FROM meta WHERE key = 'schema_subset';")
        return rows.first.flatMap { rowString($0, "value") }
    }

    // MARK: - Tellingen en bestaan (voor import-telling)

    func counts() throws -> (activities: Int, daily: Int, sleep: Int) {
        (
            activities: try count("activity_summary"),
            daily: try count("daily"),
            sleep: try count("sleep")
        )
    }

    private func count(_ table: String) throws -> Int {
        let rows = try db.query("SELECT COUNT(*) AS n FROM \(table);")
        guard let first = rows.first, let value = first["n"] else { return 0 }
        if let int64 = value as? Int64 { return Int(int64) }
        return 0
    }

    func activityExists(id: String) throws -> Bool {
        try db.exists("SELECT 1 FROM activity_summary WHERE id = ?;", bindings: [id])
    }

    func dailyExists(date: String) throws -> Bool {
        try db.exists("SELECT 1 FROM daily WHERE date = ?;", bindings: [date])
    }

    func sleepExists(date: String) throws -> Bool {
        try db.exists("SELECT 1 FROM sleep WHERE date = ?;", bindings: [date])
    }

    // MARK: - Upserts (identiteit = primaire sleutel)

    func upsertActivity(_ activity: ActivitySummary) throws {
        try db.execute("""
            INSERT OR REPLACE INTO activity_summary (
                id, source, external_id, name, sport, start_time,
                duration_s, distance_m, elevation_gain_m,
                avg_hr, max_hr, calories, device_name,
                aerobic_effect, anaerobic_effect, training_load,
                perceived_effort, feel
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);
            """, bindings: [
                activity.id,
                activity.source,
                activity.externalId,
                activity.name,
                activity.sport,
                activity.startTime,
                activity.durationS,
                activity.distanceM,
                activity.elevationGainM,
                activity.avgHr,
                activity.maxHr,
                activity.calories,
                activity.deviceName,
                activity.aerobicEffect,
                activity.anaerobicEffect,
                activity.trainingLoad,
                activity.perceivedEffort,
                activity.feel,
            ])
    }

    func upsertDaily(_ entry: Daily) throws {
        try db.execute("""
            INSERT OR REPLACE INTO daily (
                date, source, steps, steps_goal, distance_m, active_kcal,
                floors_climbed, moderate_intensity_min, vigorous_intensity_min,
                resting_hr, min_hr, max_hr, avg_stress, max_stress,
                body_battery_high, body_battery_low, hrv_ms,
                spo2_avg, spo2_min, respiration_avg
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?);
            """, bindings: [
                entry.date,
                entry.source,
                entry.steps,
                entry.stepsGoal,
                entry.distanceM,
                entry.activeKcal,
                entry.floorsClimbed,
                entry.moderateIntensityMin,
                entry.vigorousIntensityMin,
                entry.restingHr,
                entry.minHr,
                entry.maxHr,
                entry.avgStress,
                entry.maxStress,
                entry.bodyBatteryHigh,
                entry.bodyBatteryLow,
                entry.hrvMs,
                entry.spo2Avg,
                entry.spo2Min,
                entry.respirationAvg,
            ])
    }

    func upsertSleep(_ night: Sleep) throws {
        try db.execute("""
            INSERT OR REPLACE INTO sleep (
                date, source, duration_s, deep_s, light_s, rem_s, awake_s,
                score, start_time, end_time
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?);
            """, bindings: [
                night.date,
                night.source,
                night.durationS,
                night.deepS,
                night.lightS,
                night.remS,
                night.awakeS,
                night.score,
                night.startTime,
                night.endTime,
            ])
    }

    // MARK: - Today-query's

    /// Alles voor één datum ("YYYY-MM-DD"): die dag, die nacht (slaap is
    /// gedateerd op de einddag) en de laatste activiteit tot en met die
    /// dag. Ontbrekende stukken blijven nil; het scherm toont dan een
    /// lege of gedeeltelijke kaart.
    func snapshot(today date: String) throws -> TodaySnapshot {
        var snapshot = TodaySnapshot()
        let counts = try counts()
        snapshot.activityCount = counts.activities
        snapshot.dailyCount = counts.daily
        snapshot.sleepCount = counts.sleep

        let dailyRows = try db.query("SELECT * FROM daily WHERE date = ?;", bindings: [date])
        if let row = dailyRows.first { snapshot.daily = mapDaily(row) }

        let sleepRows = try db.query("SELECT * FROM sleep WHERE date = ?;", bindings: [date])
        if let row = sleepRows.first { snapshot.sleep = mapSleep(row) }

        snapshot.lastActivity = try latestActivity(onOrBefore: date)
        snapshot.recentActivities = try recentActivities(limit: 10)
        return snapshot
    }

    func latestActivity(onOrBefore date: String) throws -> ActivitySummary? {
        // start_time is ISO 8601 UTC; lexicografisch vergelijken werkt voor
        // datums in dezelfde schrijfwijze (YYYY-MM-DD...). De grens op de
        // dag zelf pakken we ruim: alles tot en met de volgende dag 00:00.
        let rows = try db.query("""
            SELECT * FROM activity_summary
            WHERE substr(start_time, 1, 10) <= ?
            ORDER BY start_time DESC
            LIMIT 1;
            """, bindings: [date])
        guard let row = rows.first else { return nil }
        return mapActivity(row)
    }

    /// De laatste activiteiten, nieuwste eerst (voor de Today-lijst en
    /// de push naar het activiteitdetail).
    func recentActivities(limit: Int = 10) throws -> [ActivitySummary] {
        let rows = try db.query(
            "SELECT * FROM activity_summary ORDER BY start_time DESC LIMIT ?;",
            bindings: [limit]
        )
        return rows.map { mapActivity($0) }
    }

    /// Verwijdert alleen de rijen met bron "demo" (demodata uitzetten).
    func deleteDemoData() throws {
        try db.transaction {
            try db.execute("DELETE FROM activity_summary WHERE source = 'demo';")
            try db.execute("DELETE FROM daily WHERE source = 'demo';")
            try db.execute("DELETE FROM sleep WHERE source = 'demo';")
        }
    }

    // MARK: - Rij → model

    private func mapActivity(_ row: [String: Any?]) -> ActivitySummary {
        ActivitySummary(
            id: rowString(row, "id") ?? "",
            source: rowString(row, "source") ?? "import",
            externalId: rowString(row, "external_id"),
            name: rowString(row, "name") ?? "",
            sport: rowString(row, "sport") ?? "other",
            startTime: rowString(row, "start_time") ?? "",
            durationS: rowDouble(row, "duration_s") ?? 0,
            distanceM: rowDouble(row, "distance_m") ?? 0,
            elevationGainM: rowDouble(row, "elevation_gain_m") ?? 0,
            avgHr: rowInt(row, "avg_hr"),
            maxHr: rowInt(row, "max_hr"),
            calories: rowInt(row, "calories"),
            deviceName: rowString(row, "device_name"),
            aerobicEffect: rowDouble(row, "aerobic_effect"),
            anaerobicEffect: rowDouble(row, "anaerobic_effect"),
            trainingLoad: rowDouble(row, "training_load"),
            perceivedEffort: rowInt(row, "perceived_effort"),
            feel: rowInt(row, "feel")
        )
    }

    private func mapDaily(_ row: [String: Any?]) -> Daily {
        Daily(
            date: rowString(row, "date") ?? "",
            source: rowString(row, "source") ?? "import",
            steps: rowInt(row, "steps") ?? 0,
            stepsGoal: rowInt(row, "steps_goal"),
            distanceM: rowDouble(row, "distance_m") ?? 0,
            activeKcal: rowInt(row, "active_kcal") ?? 0,
            floorsClimbed: rowInt(row, "floors_climbed") ?? 0,
            moderateIntensityMin: rowInt(row, "moderate_intensity_min") ?? 0,
            vigorousIntensityMin: rowInt(row, "vigorous_intensity_min") ?? 0,
            restingHr: rowInt(row, "resting_hr"),
            minHr: rowInt(row, "min_hr"),
            maxHr: rowInt(row, "max_hr"),
            avgStress: rowInt(row, "avg_stress"),
            maxStress: rowInt(row, "max_stress"),
            bodyBatteryHigh: rowInt(row, "body_battery_high"),
            bodyBatteryLow: rowInt(row, "body_battery_low"),
            hrvMs: rowInt(row, "hrv_ms"),
            spo2Avg: rowInt(row, "spo2_avg"),
            spo2Min: rowInt(row, "spo2_min"),
            respirationAvg: rowDouble(row, "respiration_avg")
        )
    }

    private func mapSleep(_ row: [String: Any?]) -> Sleep {
        Sleep(
            date: rowString(row, "date") ?? "",
            source: rowString(row, "source") ?? "import",
            durationS: rowDouble(row, "duration_s") ?? 0,
            deepS: rowDouble(row, "deep_s") ?? 0,
            lightS: rowDouble(row, "light_s") ?? 0,
            remS: rowDouble(row, "rem_s") ?? 0,
            awakeS: rowDouble(row, "awake_s") ?? 0,
            score: rowInt(row, "score"),
            startTime: rowString(row, "start_time"),
            endTime: rowString(row, "end_time")
        )
    }

    private func rowString(_ row: [String: Any?], _ key: String) -> String? {
        guard let value = row[key], let unwrapped = value else { return nil }
        return unwrapped as? String
    }

    private func rowInt(_ row: [String: Any?], _ key: String) -> Int? {
        guard let value = row[key], let unwrapped = value else { return nil }
        if let int64 = unwrapped as? Int64 { return Int(int64) }
        if let double = unwrapped as? Double { return Int(double) }
        return nil
    }

    private func rowDouble(_ row: [String: Any?], _ key: String) -> Double? {
        guard let value = row[key], let unwrapped = value else { return nil }
        if let double = unwrapped as? Double { return double }
        if let int64 = unwrapped as? Int64 { return Double(int64) }
        return nil
    }
}
