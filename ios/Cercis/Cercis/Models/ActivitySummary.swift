import Foundation

/// Eén activiteit, gespiegeld aan `activities[]` in het open formaat
/// (docs/OPEN-FORMAT.md).
///
/// Bewuste subset voor het iOS-concept: alleen de velden hieronder worden
/// gelezen en in SQLite opgeslagen. `track`, `sets`, `lengths`, `laps` en
/// `stats` uit het bestand worden bewust genegeerd — de JSONDecoder laat
/// onbekende sleutels liggen, dus een volledige Android-backup importeert
/// hier toch.
struct ActivitySummary: Codable, Identifiable, Equatable {
    /// Identiteit in Cercis. Vervanging bij import gebeurt op deze id.
    var id: String
    /// Waar het record vandaan kwam: "import", "garmin", "demo", vrije tekst.
    var source: String
    var externalId: String?
    var name: String
    /// "running", "cycling", "swimming", "walking", "hiking", "strength",
    /// "yoga" of "other" (vrije tekst wordt niet geweigerd).
    var sport: String
    /// ISO 8601-instant in UTC, zoals in het bestand ("2026-12-12T07:00:00Z").
    var startTime: String
    var durationS: Double
    var distanceM: Double
    var elevationGainM: Double
    var avgHr: Int?
    var maxHr: Int?
    var calories: Int?
    var deviceName: String?
    var aerobicEffect: Double?
    var anaerobicEffect: Double?
    var trainingLoad: Double?
    var perceivedEffort: Int?
    var feel: Int?
}
