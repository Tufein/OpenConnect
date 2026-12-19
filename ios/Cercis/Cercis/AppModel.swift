import Foundation
import Observation
import SwiftUI

/// Taalkeuze uit Settings (systeem of een van de vier catalogustalen).
enum LanguageChoice: String, CaseIterable, Sendable {
    case system
    case en
    case nl
    case de
    case fr

    var locale: Locale {
        switch self {
        case .system: return Locale.current
        case .en, .nl, .de, .fr: return Locale(identifier: rawValue)
        }
    }
}

/// Samenvatting van de laatste import, voor Settings/Today.
struct ImportSummary: Equatable, Sendable {
    var added: Int
    var replaced: Int
    var skipped: Int
    var errorCount: Int
}

/// Centrale app-state (iOS 17 `@Observable`). Eén model voor het hele
/// concept: database, momentopname voor Today, importstatus en de drie
/// instellingen (taal, weergave, demodata).
///
/// De database zit in Application Support; bij een openingsfout blijft
/// `store` nil, `dataStatus` wordt `.failed` en de schermen tonen een
/// lege staat in plaats van te crashen.
@MainActor
@Observable
final class AppModel {
    enum DataStatus: Sendable {
        case loading
        case ready
        case failed(String)
    }

    var dataStatus: DataStatus = .loading
    var snapshot: TodaySnapshot?
    var lastImport: ImportSummary?
    var lastImportError: String?
    var lastImportDate: Date?

    var demoEnabled: Bool
    var languageChoice: LanguageChoice
    var appearanceMode: ThemeMode

    /// Wordt door RootView aan de fileImporter gebonden.
    var isImporterPresented = false

    private(set) var store: TodayStore?

    private enum DefaultsKey {
        static let demo = "cercis.demoEnabled"
        static let language = "cercis.languageChoice"
        static let appearance = "cercis.appearanceMode"
    }

    init() {
        let defaults = UserDefaults.standard
        demoEnabled = defaults.bool(forKey: DefaultsKey.demo)
        languageChoice = LanguageChoice(rawValue: defaults.string(forKey: DefaultsKey.language) ?? "")
            ?? .system
        appearanceMode = ThemeMode(rawValue: defaults.string(forKey: DefaultsKey.appearance) ?? "")
            ?? .system

        do {
            let db = try SqliteWrapper(path: SqliteDatabaseLocation.defaultPath())
            let store = try TodayStore(db: db)
            self.store = store
            dataStatus = .ready
            refresh()
            if demoEnabled {
                _ = try? DemoSeed.loadDemoData(store: store)
                refresh()
            }
        } catch {
            dataStatus = .failed(error.localizedDescription)
        }
    }

    // MARK: - Verven

    func refresh() {
        guard let store else { return }
        snapshot = try? store.snapshot(today: Self.todayString())
    }

    /// Vandaag als "YYYY-MM-DD" in de tijdzone van het toestel.
    static func todayString() -> String {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone.current
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: Date())
    }

    /// De datum van de laatste dag in de database, voor de StatusPill
    /// ("gesynct … geleden" in de concept-app: de datum van de data).
    var lastDataDate: Date? {
        guard let dateString = snapshot?.daily?.date ?? snapshot?.sleep?.date else { return nil }
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.date(from: dateString)
    }

    /// Het horloge bestaat in dit concept nog niet: de pil zegt dat
    /// eerlijk, behalve dat demo/import de data-status bepaalt.
    var todayBadge: SyncBadge {
        if case .failed = dataStatus { return .failed(lastGood: lastImportDate) }
        guard let snapshot, !snapshot.isEmpty else { return .noWatch }
        if demoEnabled, snapshot.lastActivity?.source == "demo" { return .demo }
        if let date = lastImportDate ?? lastDataDate { return .fresh(since: date) }
        return .neverSynced
    }

    // MARK: - Instellingen

    func setDemoEnabled(_ enabled: Bool) {
        demoEnabled = enabled
        UserDefaults.standard.set(enabled, forKey: DefaultsKey.demo)
        guard let store else { return }
        do {
            if enabled {
                _ = try DemoSeed.loadDemoData(store: store)
            } else {
                try store.deleteDemoData()
            }
        } catch {
            lastImportError = error.localizedDescription
        }
        refresh()
    }

    func setLanguageChoice(_ choice: LanguageChoice) {
        languageChoice = choice
        UserDefaults.standard.set(choice.rawValue, forKey: DefaultsKey.language)
        if choice == .system {
            UserDefaults.standard.removeObject(forKey: "AppleLanguages")
        } else {
            UserDefaults.standard.set([choice.rawValue], forKey: "AppleLanguages")
        }
        // De catalogusteksten volgen de taal van de app pas volledig na
        // een herstart; datums/getallen schakelen direct via
        // `.environment(\.locale)`. Settings zegt dat er ook bij.
    }

    func setAppearanceMode(_ mode: ThemeMode) {
        appearanceMode = mode
        UserDefaults.standard.set(mode.rawValue, forKey: DefaultsKey.appearance)
    }

    var effectiveLocale: Locale { languageChoice.locale }

    var preferredColorScheme: ColorScheme? {
        switch appearanceMode {
        case .system: return nil
        case .dark: return .dark
        case .light: return .light
        }
    }

    /// De daadwerkelijk gebruikte theme-modus, ook bij `.system`.
    func resolvedThemeMode(colorScheme: ColorScheme) -> ThemeMode {
        switch appearanceMode {
        case .dark: return .dark
        case .light: return .light
        case .system: return colorScheme == .dark ? .dark : .light
        }
    }

    // MARK: - Importeren

    /// Importeert het gekozen bestand: open-format JSON, GPX/TCX-
    /// samenvatting, of FIT (header → eerlijke weigering). De
    /// security-scoped toegang wordt hier geopend en gesloten;
    /// RootView levert alleen de URL uit fileImporter.
    func importBackup(from url: URL) {
        guard let store else {
            lastImportError = String(localized: "error_import_corrupt")
            return
        }
        let secured = url.startAccessingSecurityScopedResource()
        defer {
            if secured { url.stopAccessingSecurityScopedResource() }
        }
        do {
            let data = try Data(contentsOf: url)
            let result = try Self.importData(data, pathExtension: url.pathExtension.lowercased(), store: store)
            lastImport = ImportSummary(
                added: result.added,
                replaced: result.replaced,
                skipped: result.skipped,
                errorCount: result.errors.count
            )
            lastImportError = result.errors.first
            lastImportDate = Date()
        } catch {
            lastImportError = error.localizedDescription
        }
        refresh()
    }

    static func importData(_ data: Data, pathExtension: String, store: TodayStore) throws -> ImportResult {
        switch pathExtension {
        case "json":
            return try OpenFormatImporter(store: store).importBackup(data: data)
        case "gpx":
            return try FileSummaryImporter.importSummary(data: data, format: "gpx", store: store)
        case "tcx":
            return try FileSummaryImporter.importSummary(data: data, format: "tcx", store: store)
        case "fit":
            return try FileSummaryImporter.importFIT(data: data)
        default:
            return try importBySniffing(data, store: store)
        }
    }

    /// Bestanden zonder bruikbare extensie: kijk naar de inhoud.
    private static func importBySniffing(_ data: Data, store: TodayStore) throws -> ImportResult {
        let text = String(decoding: data.prefix(4096), as: UTF8.self)
        if text.contains("<TrainingCenterDatabase") {
            return try FileSummaryImporter.importSummary(data: data, format: "tcx", store: store)
        }
        if text.contains("<gpx") || text.contains("<GPX") {
            return try FileSummaryImporter.importSummary(data: data, format: "gpx", store: store)
        }
        if text.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("{") {
            return try OpenFormatImporter(store: store).importBackup(data: data)
        }
        if data.count >= 14, data.subdata(in: 8..<12) == Data(".FIT".utf8) {
            return try FileSummaryImporter.importFIT(data: data)
        }
        throw ImportError.corrupt("onbekend bestandstype")
    }
}
