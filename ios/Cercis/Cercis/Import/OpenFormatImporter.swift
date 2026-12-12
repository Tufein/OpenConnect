import Foundation

/// Fouten die de gebruiker mag zien. Het bericht komt uit de
/// String Catalog (Localizable.xcstrings), sleutels error_import_*.
enum ImportError: Error, LocalizedError, Equatable {
    case wrongFormat(String)
    case unsupportedVersion(Int)
    case corrupt(String)
    /// FIT-bestanden herkent deze laag aan de header, maar decodeert ze
    /// (nog) niet. Eerlijke melding in plaats van een halve import.
    case fitUnsupported

    var errorDescription: String? {
        switch self {
        case .wrongFormat:
            return String(localized: "error_import_wrong_format")
        case .unsupportedVersion(let version):
            return String(format: String(localized: "error_import_version"), version)
        case .corrupt:
            return String(localized: "error_import_corrupt")
        case .fitUnsupported:
            return String(localized: "error_import_fit_unsupported")
        }
    }
}

/// Uitkomst van één import, over activiteiten + dagen + nachten samen.
/// `added` = identiteit was nieuw, `replaced` = identiteit bestond al en
/// is vervangen, `skipped` = record onbruikbaar (reden in `errors`).
struct ImportResult: Equatable {
    var added: Int = 0
    var replaced: Int = 0
    var skipped: Int = 0
    var errors: [String] = []
}

/// Leest een backup in open formaat (docs/OPEN-FORMAT.md) en schrijft de
/// subset die dit concept kent (activiteiten, daily, sleep) naar SQLite.
///
/// Contract uit OPEN-FORMAT.md: "adds and replaces by identity (the same
/// activity id, the same day, the same reading) and never deletes".
/// - `format` moet "openconnect-backup" zijn, `version` moet 1 zijn;
///   anders weigert de importer vóór er iets is geschreven.
/// - Records zonder identiteit (activiteit zonder id, dag/nacht zonder
///   date) worden overgeslagen met een foutmelding; de rest gaat door.
/// - Alle records van één bestand gaan in één transactie: het hele
///   bestand zit erin, of niets (behalve dan de overgeslagen records,
///   die bewust niets veranderen).
/// - Onbekende sleutels en onbekende recordsoorten (body, water, ...)
///   worden genegeerd, zoals het formaat voorschrijft.
struct OpenFormatImporter {
    let store: TodayStore

    /// Verwacht formaat en de versie die dit concept leest.
    static let expectedFormat = "openconnect-backup"
    static let supportedVersion = 1

    func importBackup(data: Data) throws -> ImportResult {
        let file: BackupFile
        do {
            file = try JSONDecoder().decode(BackupFile.self, from: data)
        } catch {
            throw ImportError.corrupt("\(error)")
        }
        guard file.format == Self.expectedFormat else {
            throw ImportError.wrongFormat(file.format)
        }
        guard file.version == Self.supportedVersion else {
            throw ImportError.unsupportedVersion(file.version)
        }

        var result = ImportResult()
        try store.db.transaction {
            for dto in file.activities ?? [] {
                guard let activity = dto.validatedActivity() else {
                    result.skipped += 1
                    result.errors.append("activiteit zonder geldige id/naam/sport/startTime overgeslagen")
                    continue
                }
                if try store.activityExists(id: activity.id) {
                    result.replaced += 1
                } else {
                    result.added += 1
                }
                try store.upsertActivity(activity)
            }
            for dto in file.daily ?? [] {
                guard let entry = dto.validatedDaily() else {
                    result.skipped += 1
                    result.errors.append("dag zonder geldige date overgeslagen")
                    continue
                }
                if try store.dailyExists(date: entry.date) {
                    result.replaced += 1
                } else {
                    result.added += 1
                }
                try store.upsertDaily(entry)
            }
            for dto in file.sleep ?? [] {
                guard let night = dto.validatedSleep() else {
                    result.skipped += 1
                    result.errors.append("nacht zonder geldige date overgeslagen")
                    continue
                }
                if try store.sleepExists(date: night.date) {
                    result.replaced += 1
                } else {
                    result.added += 1
                }
                try store.upsertSleep(night)
            }
        }
        return result
    }

    /// Leest een bestand van schijf en importeert het. De aanroeper is
    /// verantwoordelijk voor security-scoped toegang (zie AppModel).
    func importBackup(from url: URL) throws -> ImportResult {
        let data = try Data(contentsOf: url)
        return try importBackup(data: data)
    }

    // MARK: - Decodering van het open formaat

    /// Alle velden optioneel bij het decoderen: één onvolledig record mag
    /// niet het hele bestand laten stranden (dat is `ImportError.corrupt`
    /// alleen voor echt onleesbare JSON of een verkeerde bestandsvorm).
    private struct BackupFile: Decodable {
        let format: String
        let version: Int
        let createdAt: String?
        let activities: [ActivityDTO]?
        let daily: [DailyDTO]?
        let sleep: [SleepDTO]?
    }

    private struct ActivityDTO: Decodable {
        let id: String?
        let source: String?
        let externalId: String?
        let name: String?
        let sport: String?
        let startTime: String?
        let durationS: Double?
        let distanceM: Double?
        let elevationGainM: Double?
        let avgHr: Int?
        let maxHr: Int?
        let calories: Int?
        let deviceName: String?
        let aerobicEffect: Double?
        let anaerobicEffect: Double?
        let trainingLoad: Double?
        let perceivedEffort: Int?
        let feel: Int?
        // Bewust níét gedeclareerd (wordt genegeerd): track, sets,
        // lengths, laps, stats.

        func validatedActivity() -> ActivitySummary? {
            guard let id, !id.isEmpty,
                  let name, !name.isEmpty,
                  let sport, !sport.isEmpty,
                  let startTime, !startTime.isEmpty
            else { return nil }
            return ActivitySummary(
                id: id,
                source: source ?? "import",
                externalId: externalId,
                name: name,
                sport: sport,
                startTime: startTime,
                durationS: durationS ?? 0,
                distanceM: distanceM ?? 0,
                elevationGainM: elevationGainM ?? 0,
                avgHr: avgHr,
                maxHr: maxHr,
                calories: calories,
                deviceName: deviceName,
                aerobicEffect: aerobicEffect,
                anaerobicEffect: anaerobicEffect,
                trainingLoad: trainingLoad,
                perceivedEffort: perceivedEffort,
                feel: feel
            )
        }
    }

    private struct DailyDTO: Decodable {
        let date: String?
        let steps: Int?
        let stepsGoal: Int?
        let distanceM: Double?
        let activeKcal: Int?
        let floorsClimbed: Int?
        let moderateIntensityMin: Int?
        let vigorousIntensityMin: Int?
        let restingHr: Int?
        let minHr: Int?
        let maxHr: Int?
        let avgStress: Int?
        let maxStress: Int?
        let bodyBatteryHigh: Int?
        let bodyBatteryLow: Int?
        let hrvMs: Int?
        let spo2Avg: Int?
        let spo2Min: Int?
        let respirationAvg: Double?

        func validatedDaily() -> Daily? {
            guard let date, !date.isEmpty else { return nil }
            return Daily(
                date: date,
                source: "import",
                steps: steps ?? 0,
                stepsGoal: stepsGoal,
                distanceM: distanceM ?? 0,
                activeKcal: activeKcal ?? 0,
                floorsClimbed: floorsClimbed ?? 0,
                moderateIntensityMin: moderateIntensityMin ?? 0,
                vigorousIntensityMin: vigorousIntensityMin ?? 0,
                restingHr: restingHr,
                minHr: minHr,
                maxHr: maxHr,
                avgStress: avgStress,
                maxStress: maxStress,
                bodyBatteryHigh: bodyBatteryHigh,
                bodyBatteryLow: bodyBatteryLow,
                hrvMs: hrvMs,
                spo2Avg: spo2Avg,
                spo2Min: spo2Min,
                respirationAvg: respirationAvg
            )
        }
    }

    private struct SleepDTO: Decodable {
        let date: String?
        let durationS: Double?
        let deepS: Double?
        let lightS: Double?
        let remS: Double?
        let awakeS: Double?
        let score: Int?
        let startTime: String?
        let endTime: String?

        func validatedSleep() -> Sleep? {
            guard let date, !date.isEmpty else { return nil }
            return Sleep(
                date: date,
                source: "import",
                durationS: durationS ?? 0,
                deepS: deepS ?? 0,
                lightS: lightS ?? 0,
                remS: remS ?? 0,
                awakeS: awakeS ?? 0,
                score: score,
                startTime: startTime,
                endTime: endTime
            )
        }
    }
}
