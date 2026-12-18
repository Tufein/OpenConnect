import Foundation

/// Minimale samenvattende import voor losse sportbestanden:
///
/// - **GPX** (XML): naam, eerste/laatste tijdstip, aantal punten,
///   afstand (som van de segmenten), hoogtemeters uit `ele`.
/// - **TCX** (XML): sport uit het `Sport`-attribuut, start (`Id`),
///   totale tijd en afstand over de lapsen, hoogste hartslag.
/// - **FIT** (binair): alleen de header wordt gecontroleerd
///   (`.FIT`-handtekening op offset 8). Een geldige FIT-header geeft
///   een eerlijke "nog niet ondersteund"-fout; de volledige
///   record-decodering is bewust een latere stap. Zo liegt de
///   lege-staat-tekst niet: hij noemt FIT niet als ondersteund.
///
/// GPX/TCX leveren elk één `ActivitySummary` met een stabiele id
/// (FNV-1a over naam + start + afstand), zodat dezelfde import twee
/// keer "vervangt op identiteit" in plaats van te verdubbelen —
/// dezelfde semantiek als de open-format-importer.
enum FileSummaryImporter {

    // MARK: - DEKEPUNT

    /// Importeert GPX- of TCX-bytes als samenvattende activiteit.
    static func importSummary(data: Data, format: String, store: TodayStore) throws -> ImportResult {
        let parser = XMLParser(data: data)
        let delegate = SummaryDelegate()
        parser.delegate = delegate
        guard parser.parse(), delegate.parseError == nil else {
            throw ImportError.corrupt("XML kon niet worden gelezen")
        }
        guard let activity = delegate.makeActivity(format: format) else {
            return ImportResult(
                added: 0,
                replaced: 0,
                skipped: 1,
                errors: ["geen activiteitssamenvatting in dit bestand gevonden"]
            )
        }
        var result = ImportResult()
        try store.db.transaction {
            if try store.activityExists(id: activity.id) {
                result.replaced = 1
            } else {
                result.added = 1
            }
            try store.upsertActivity(activity)
        }
        return result
    }

    /// FIT: valideert de 14-byte-header. Geldig → eerlijk geweigerd
    /// (`fitUnsupported`); ongeldig → `corrupt`. Nooit een halve import.
    static func importFIT(data: Data) throws -> ImportResult {
        guard data.count >= 14 else {
            throw ImportError.corrupt("bestand te klein voor een FIT-header")
        }
        let signature = data.subdata(in: 8..<12)
        guard signature == Data(".FIT".utf8) else {
            throw ImportError.corrupt("geen FIT-handtekening in de header")
        }
        throw ImportError.fitUnsupported
    }

    // MARK: - Stabiele identiteit (FNV-1a, geen Hasher: die is per proces willekeurig)

    static func stableID(prefix: String, name: String, start: String, distanceM: Double) -> String {
        let basis: UInt64 = 0xcbf29ce484222325
        let prime: UInt64 = 0x100000001b3
        var hash = basis
        let text = "\(name)|\(start)|\(Int(distanceM.rounded()))"
        for byte in text.utf8 {
            hash ^= UInt64(byte)
            hash = hash &* prime
        }
        return "\(prefix)-\(String(format: "%016llx", hash))"
    }

    // MARK: - XML-parser (GPX + TCX, één delegate)

    final class SummaryDelegate: NSObject, XMLParserDelegate {
        var parseError: Error?
        private var element = ""
        private var parentElement = ""
        private var text = ""
        private var previousPoint: (lat: Double, lon: Double)?
        private var previousEle: Double?

        // GPX-vaarden
        var trackName: String?
        var firstTime: String?
        var lastTime: String?
        var pointCount = 0
        var gpxDistanceM = 0.0
        var gpxElevationGainM = 0.0

        // TCX-waarden
        var tcxSport: String?
        var tcxStart: String?
        var tcxDurationS = 0.0
        var tcxDistanceM = 0.0
        var tcxMaxHr: Int?

        func parser(
            _ parser: XMLParser,
            didStartElement elementName: String,
            namespaceURI: String?,
            qualifiedName qName: String?,
            attributes attributeDict: [String: String] = [:]
        ) {
            parentElement = element
            element = elementName
            text = ""
            switch elementName {
            case "Activity":
                tcxSport = attributeDict["Sport"]
            case "trkpt":
                pointCount += 1
                if let lat = Double(attributeDict["lat"] ?? ""),
                   let lon = Double(attributeDict["lon"] ?? "") {
                    if let previous = previousPoint {
                        gpxDistanceM += Self.haversineM(lat1: previous.lat, lon1: previous.lon, lat2: lat, lon2: lon)
                    }
                    previousPoint = (lat, lon)
                }
            default:
                break
            }
        }

        func parser(_ parser: XMLParser, foundCharacters string: String) {
            text += string
        }

        func parser(
            _ parser: XMLParser,
            didEndElement elementName: String,
            namespaceURI: String?,
            qualifiedName qName: String?
        ) {
            let value = text.trimmingCharacters(in: .whitespacesAndNewlines)
            switch elementName {
            case "name" where trackName == nil:
                trackName = value.isEmpty ? nil : value
            case "time":
                if firstTime == nil { firstTime = value }
                lastTime = value
            case "ele":
                if let ele = Double(value) {
                    if let previous = previousEle, ele > previous {
                        gpxElevationGainM += ele - previous
                    }
                    previousEle = ele
                }
            case "Id":
                tcxStart = value.isEmpty ? tcxStart : value
            case "TotalTimeSeconds":
                tcxDurationS += Double(value) ?? 0
            case "DistanceMeters":
                tcxDistanceM += Double(value) ?? 0
            case "Value" where parentElement == "MaximumHeartRateBpm":
                // TCX: <MaximumHeartRateBpm><Value>152</Value></MaximumHeartRateBpm>
                if let hr = Int(value) { tcxMaxHr = max(tcxMaxHr ?? 0, hr) }
            default:
                break
            }
            element = parentElement
            text = ""
        }

        func parser(_ parser: XMLParser, parseErrorOccurred parseError: Error) {
            self.parseError = parseError
        }

        func makeActivity(format: String) -> ActivitySummary? {
            if format == "tcx" {
                guard let start = tcxStart, !start.isEmpty else { return nil }
                let name = "TCX-activiteit"
                return ActivitySummary(
                    id: FileSummaryImporter.stableID(prefix: "tcx", name: name, start: start, distanceM: tcxDistanceM),
                    source: "tcx-import",
                    externalId: nil,
                    name: name,
                    sport: Self.tcxSportName(tcxSport),
                    startTime: start,
                    durationS: tcxDurationS,
                    distanceM: tcxDistanceM,
                    elevationGainM: 0,
                    avgHr: nil,
                    maxHr: tcxMaxHr,
                    calories: nil,
                    deviceName: nil,
                    aerobicEffect: nil,
                    anaerobicEffect: nil,
                    trainingLoad: nil,
                    perceivedEffort: nil,
                    feel: nil
                )
            }
            // GPX: zonder één enkel punt is er geen activiteit om samen te vatten.
            guard pointCount > 0, let start = firstTime, !start.isEmpty else { return nil }
            let name = trackName ?? "GPX-track"
            let duration = Self.durationS(from: firstTime, to: lastTime)
            return ActivitySummary(
                id: FileSummaryImporter.stableID(prefix: "gpx", name: name, start: start, distanceM: gpxDistanceM),
                source: "gpx-import",
                externalId: nil,
                name: name,
                sport: "other",
                startTime: start,
                durationS: duration,
                distanceM: gpxDistanceM,
                elevationGainM: gpxElevationGainM,
                avgHr: nil,
                maxHr: nil,
                calories: nil,
                deviceName: nil,
                aerobicEffect: nil,
                anaerobicEffect: nil,
                trainingLoad: nil,
                perceivedEffort: nil,
                feel: nil
            )
        }

        static func tcxSportName(_ sport: String?) -> String {
            switch sport {
            case "Running": return "running"
            case "Biking", "Cycling": return "cycling"
            case "Hiking": return "hiking"
            case "Walking": return "walking"
            default: return "other"
            }
        }

        static func durationS(from start: String?, to end: String?) -> Double {
            guard let start, let end,
                  let startDate = ISO8601DateFormatter().date(from: start),
                  let endDate = ISO8601DateFormatter().date(from: end)
            else { return 0 }
            return max(0, endDate.timeIntervalSince(startDate))
        }

        static func haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double) -> Double {
            let radius = 6_371_000.0
            let dLat = (lat2 - lat1) * Double.pi / 180
            let dLon = (lon2 - lon1) * Double.pi / 180
            let a = sin(dLat / 2) * sin(dLat / 2)
                + cos(lat1 * Double.pi / 180) * cos(lat2 * Double.pi / 180)
                * sin(dLon / 2) * sin(dLon / 2)
            return 2 * radius * asin(min(1, sqrt(a)))
        }
    }
}
