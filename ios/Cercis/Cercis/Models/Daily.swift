import Foundation

/// Eén kalenderdag aan all-day-data, gespiegeld aan `daily[]` in het open
/// formaat (docs/OPEN-FORMAT.md).
///
/// Bewuste subset: de velden hieronder. `source` staat niet in het JSON-
/// bestand; het is een lokale kolom ("import" of "demo") zodat het
/// Today-scherm de bron kan tonen. Identiteit bij import: `date`.
struct Daily: Codable, Equatable {
    /// "YYYY-MM-DD".
    var date: String
    var source: String = "import"
    var steps: Int
    var stepsGoal: Int?
    var distanceM: Double
    var activeKcal: Int
    var floorsClimbed: Int
    var moderateIntensityMin: Int
    var vigorousIntensityMin: Int
    var restingHr: Int?
    var minHr: Int?
    var maxHr: Int?
    var avgStress: Int?
    var maxStress: Int?
    var bodyBatteryHigh: Int?
    var bodyBatteryLow: Int?
    var hrvMs: Int?
    var spo2Avg: Int?
    var spo2Min: Int?
    var respirationAvg: Double?
}
