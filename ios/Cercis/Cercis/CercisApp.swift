import SwiftUI
import UniformTypeIdentifiers

@main
struct CercisApp: App {
    @State private var model = AppModel()

    var body: some Scene {
        WindowGroup {
            RootView(model: model)
        }
    }
}

/// Drie tabs (Today / Watch / Settings), elk met een eigen
/// NavigationStack; activiteitdetail is een push, geen vierde tab
/// (docs/IOS-DESIGN.md §2.1). Het thema komt uit Theme.make(mode:)
/// op basis van de instelling en de systeemkleurenschema-omgeving.
struct RootView: View {
    @Bindable var model: AppModel
    @Environment(\.colorScheme) private var colorScheme
    @State private var tab: RootTab = .today

    enum RootTab: Hashable {
        case today
        case watch
        case settings
    }

    var body: some View {
        let theme = Theme.make(mode: model.resolvedThemeMode(colorScheme: colorScheme))

        ZStack {
            theme.colors.background.ignoresSafeArea()
            TabView(selection: $tab) {
                NavigationStack {
                    TodayView(model: model)
                }
                .tabItem {
                    Label {
                        Text("tab_today")
                    } icon: {
                        Image(systemName: "sun.max")
                    }
                }
                .tag(RootTab.today)
                .accessibilityIdentifier("tab-today")

                NavigationStack {
                    WatchView(model: model)
                }
                .tabItem {
                    Label {
                        Text("tab_watch")
                    } icon: {
                        Image(systemName: "applewatch")
                    }
                }
                .tag(RootTab.watch)
                .accessibilityIdentifier("tab-watch")

                NavigationStack {
                    SettingsView(model: model)
                }
                .tabItem {
                    Label {
                        Text("tab_settings")
                    } icon: {
                        Image(systemName: "gearshape")
                    }
                }
                .tag(RootTab.settings)
                .accessibilityIdentifier("tab-settings")
            }
            .tint(theme.colors.primary)
        }
        .environment(\.theme, theme)
        .environment(\.locale, model.effectiveLocale)
        .preferredColorScheme(model.preferredColorScheme)
        .fileImporter(
            isPresented: $model.isImporterPresented,
            allowedContentTypes: Self.importContentTypes,
            allowsMultipleSelection: false
        ) { result in
            switch result {
            case .success(let urls):
                if let url = urls.first {
                    model.importBackup(from: url)
                }
            case .failure(let error):
                model.lastImportError = error.localizedDescription
            }
        }
    }

    /// JSON-backup, GPX/TCX als XML en FIT (wordt in de app eerlijk
    /// geweigerd na de headercheck, zie FileSummaryImporter).
    private static var importContentTypes: [UTType] {
        var types: [UTType] = [.json, .xml]
        if let fit = UTType(filenameExtension: "fit") {
            types.append(fit)
        }
        return types
    }
}
