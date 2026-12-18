import Foundation

/// Herkenbare voorbeelddata voor het concept: 12 activiteiten en 14 dagen
/// daily + sleep, eindigend op vandaag.
///
/// De datums schuiven mee met vandaag, zodat het Today-scherm altijd iets
/// zinnigs toont. Alles krijgt bron "demo": het scherm toont "Voorbeelddata"
/// en demodata uitzetten verwijdert precies deze rijen (zie
/// TodayStore.deleteDemoData). Een echte import met dezelfde identiteit
/// vervangt een demorecord — dat is de bedoelde import-semantiek.
enum DemoSeed {

    static func loadDemoData(store: TodayStore, today: Date = Date()) throws -> ImportResult {
        var result = ImportResult()
        try store.db.transaction {
            for activity in makeActivities(today: today) {
                if try store.activityExists(id: activity.id) {
                    result.replaced += 1
                } else {
                    result.added += 1
                }
                try store.upsertActivity(activity)
            }
            for entry in makeDaily(today: today) {
                if try store.dailyExists(date: entry.date) {
                    result.replaced += 1
                } else {
                    result.added += 1
                }
                try store.upsertDaily(entry)
            }
            for night in makeSleep(today: today) {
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

    // MARK: - Voorbeelddata (deterministisch, alleen de datums bewegen)

    static func makeActivities(today: Date) -> [ActivitySummary] {
        // (dagen geleden, uur, naam, sport, afstand m, duur s, hoogtemeters, gem. hartslag)
        let templates: [(Int, Int, String, String, Double, Double, Double, Int?)] = [
            (0, 7, "Demo — ochtendloop", "running", 5200, 1740, 35, 148),
            (1, 18, "Demo — avondrit", "cycling", 24300, 2700, 120, 132),
            (2, 12, "Demo — rustige wandeling", "walking", 3800, 2400, 15, 96),
            (3, 7, "Demo — intervaltraining", "running", 8000, 2400, 40, 162),
            (4, 19, "Demo — baantjes zwemmen", "swimming", 1500, 1800, 0, 118),
            (5, 12, "Demo — lunchwandeling", "walking", 2600, 1800, 10, 94),
            (6, 8, "Demo — lange duurloop", "running", 18000, 5400, 85, 144),
            (8, 17, "Demo — krachttraining", "strength", 0, 3600, 0, 108),
            (9, 9, "Demo — trailrun", "running", 12500, 4500, 320, 151),
            (11, 10, "Demo — fietstocht", "cycling", 42000, 5400, 210, 128),
            (12, 7, "Demo — herstelloop", "running", 6000, 2100, 25, 138),
            (13, 20, "Demo — avondwandeling", "walking", 3400, 2100, 18, 92),
        ]
        return templates.enumerated().map { index, template in
            let (daysAgo, hour, name, sport, distance, duration, elevation, avgHr) = template
            return ActivitySummary(
                id: String(format: "demo-activity-%02d", index + 1),
                source: "demo",
                externalId: nil,
                name: name,
                sport: sport,
                startTime: isoString(today: today, daysAgo: daysAgo, hour: hour),
                durationS: duration,
                distanceM: distance,
                elevationGainM: elevation,
                avgHr: avgHr,
                maxHr: avgHr.map { $0 + 18 },
                calories: demoCalories(sport: sport, distanceM: distance, durationS: duration),
                deviceName: "voorbeeldhorloge",
                aerobicEffect: nil,
                anaerobicEffect: nil,
                trainingLoad: nil,
                perceivedEffort: nil,
                feel: nil
            )
        }
    }

    static func makeDaily(today: Date) -> [Daily] {
        // 14 waarden, oudste eerst; stappen rond een doel van 10.000.
        let steps = [8400, 11200, 9600, 13100, 7200, 10400, 14800,
                     8900, 12100, 10300, 7600, 11800, 9900, 10700]
        return steps.enumerated().map { index, stepCount in
            let daysAgo = 13 - index
            let date = dayString(today: today, daysAgo: daysAgo)
            return Daily(
                date: date,
                source: "demo",
                steps: stepCount,
                stepsGoal: 10000,
                distanceM: Double(stepCount) * 0.75,
                activeKcal: stepCount / 22,
                floorsClimbed: 4 + (index % 7),
                moderateIntensityMin: 20 + (index * 3) % 40,
                vigorousIntensityMin: index % 4 == 0 ? 25 : 8,
                restingHr: 54 + (index % 5) - 2,
                minHr: 46,
                maxHr: 138 + (index % 6) * 4,
                avgStress: 28 + (index % 9),
                maxStress: 62 + (index % 11),
                bodyBatteryHigh: 78 - (index % 8) * 2,
                bodyBatteryLow: 24 + (index % 6),
                hrvMs: 42 + (index % 7) * 2,
                spo2Avg: 97,
                spo2Min: 94,
                respirationAvg: 14.5
            )
        }
    }

    static func makeSleep(today: Date) -> [Sleep] {
        // Duur in seconden (6,5 tot 8,5 uur), scores tussen 72 en 93.
        let hours = [7.4, 6.8, 7.9, 7.1, 8.2, 6.5, 7.7,
                     8.0, 7.2, 6.9, 7.8, 8.5, 7.0, 7.6]
        let scores = [82, 76, 88, 79, 91, 72, 85, 89, 80, 77, 86, 93, 78, 84]
        return hours.enumerated().map { index, durationHours in
            let daysAgo = 13 - index
            let durationS = durationHours * 3600
            return Sleep(
                date: dayString(today: today, daysAgo: daysAgo),
                source: "demo",
                durationS: durationS,
                deepS: durationS * 0.20,
                lightS: durationS * 0.52,
                remS: durationS * 0.20,
                awakeS: durationS * 0.08,
                score: scores[index],
                startTime: isoString(today: today, daysAgo: daysAgo + 1, hour: 23),
                endTime: isoString(today: today, daysAgo: daysAgo, hour: 7)
            )
        }
    }

    // MARK: - Datumnotatie

    static func dayString(today: Date, daysAgo: Int) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.current
        let date = calendar.date(byAdding: .day, value: -daysAgo, to: calendar.startOfDay(for: today)) ?? today
        return Self.dayFormatter.string(from: date)
    }

    static func isoString(today: Date, daysAgo: Int, hour: Int) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.current
        let base = calendar.startOfDay(for: today)
        let shifted = calendar.date(byAdding: .day, value: -daysAgo, to: base) ?? base
        let withHour = calendar.date(byAdding: .hour, value: hour, to: shifted) ?? shifted
        return Self.isoFormatter.string(from: withHour)
    }

    private static let dayFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone.current
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter
    }()

    private static let isoFormatter: ISO8601DateFormatter = {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime]
        formatter.timeZone = TimeZone.current
        return formatter
    }()

    private static func demoCalories(sport: String, distanceM: Double, durationS: Double) -> Int {
        switch sport {
        case "running": return Int(distanceM / 1000 * 62)
        case "cycling": return Int(durationS / 60 * 11)
        case "swimming": return Int(durationS / 60 * 12)
        case "strength": return Int(durationS / 60 * 6)
        default: return Int(distanceM / 1000 * 45)
        }
    }
}
