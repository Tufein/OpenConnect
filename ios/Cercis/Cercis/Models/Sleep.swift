import Foundation

/// Eén nacht slaap, gespiegeld aan `sleep[]` in het open formaat
/// (docs/OPEN-FORMAT.md). Gedateerd op de dag waarop de slaap eindigt.
///
/// Bewuste subset: de velden hieronder. `source` staat niet in het JSON-
/// bestand; het is een lokale kolom ("import" of "demo") zodat het
/// Today-scherm de bron kan tonen. Identiteit bij import: `date`.
struct Sleep: Codable, Equatable {
    /// "YYYY-MM-DD" (de dag waarop de nacht eindigt).
    var date: String
    var source: String = "import"
    var durationS: Double
    var deepS: Double
    var lightS: Double
    var remS: Double
    var awakeS: Double
    var score: Int?
    /// ISO 8601-momenten, alleen als de bron ze gaf.
    var startTime: String?
    var endTime: String?
}
