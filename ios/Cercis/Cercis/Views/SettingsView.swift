import SwiftUI

/// Settings-tab (ScrollView + Panels, geen List — ontwerp §8.2):
/// taal, weergave (EDITORIAL/OLIVE, systeem/donker/licht), demodata,
/// import, "over sync" en "over dit concept" met de beperkingenlijst.
struct SettingsView: View {
    @Environment(\.theme) private var theme
    let model: AppModel

    private var demoBinding: Binding<Bool> {
        Binding(
            get: { model.demoEnabled },
            set: { model.setDemoEnabled($0) }
        )
    }

    private var languageBinding: Binding<LanguageChoice> {
        Binding(
            get: { model.languageChoice },
            set: { model.setLanguageChoice($0) }
        )
    }

    private var appearanceBinding: Binding<ThemeMode> {
        Binding(
            get: { model.appearanceMode },
            set: { model.setAppearanceMode($0) }
        )
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: theme.spacing.sectionGap) {
                Text("tab_settings")
                    .font(theme.type.headlineMedium)
                    .foregroundStyle(theme.colors.text)

                Panel {
                    VStack(alignment: .leading, spacing: 8) {
                        SectionTitle(text: String(localized: "settings_language"))
                        Picker(String(localized: "settings_language"), selection: languageBinding) {
                            Text("settings_language_system").tag(LanguageChoice.system)
                            Text("English").tag(LanguageChoice.en)
                            Text("Nederlands").tag(LanguageChoice.nl)
                            Text("Deutsch").tag(LanguageChoice.de)
                            Text("Français").tag(LanguageChoice.fr)
                        }
                        .accessibilityIdentifier("settings-language")
                    }
                }

                Panel {
                    VStack(alignment: .leading, spacing: 8) {
                        SectionTitle(text: String(localized: "settings_appearance"))
                        Picker(String(localized: "settings_appearance"), selection: appearanceBinding) {
                            Text("settings_language_system").tag(ThemeMode.system)
                            Text("settings_appearance_light").tag(ThemeMode.light)
                            Text("settings_appearance_dark").tag(ThemeMode.dark)
                        }
                        .pickerStyle(.segmented)
                        .accessibilityIdentifier("settings-appearance")
                        Text("Olive · Editorial")
                            .font(theme.type.bodySmall)
                            .foregroundStyle(theme.colors.textSecondary)
                    }
                }

                Panel {
                    ToggleRow(
                        title: String(localized: "settings_demo_title"),
                        note: model.demoEnabled ? String(localized: "settings_demo") : nil,
                        isOn: demoBinding,
                        accessibilityID: "settings-demo"
                    )
                }

                Panel {
                    VStack(alignment: .leading, spacing: 8) {
                        PrimaryButton(
                            title: String(localized: "action_import"),
                            accessibilityID: "settings-import-button"
                        ) {
                            model.isImporterPresented = true
                        }
                        Text("settings_import_footer")
                            .font(theme.type.bodySmall)
                            .foregroundStyle(theme.colors.textSecondary)
                        if let last = model.lastImport {
                            Text(String(
                                format: String(localized: "settings_import_result"),
                                last.added, last.replaced, last.skipped
                            ))
                            .font(theme.type.bodyMedium)
                            .foregroundStyle(theme.colors.text)
                        }
                        if let error = model.lastImportError {
                            Text(error)
                                .font(theme.type.bodyMedium)
                                .foregroundStyle(theme.metrics.heart)
                        }
                    }
                }

                Panel {
                    VStack(alignment: .leading, spacing: 6) {
                        SectionTitle(text: String(localized: "settings_about_sync"))
                        if let snapshot = model.snapshot {
                            Text(String(
                                format: String(localized: "today_activities"),
                                snapshot.activityCount
                            ))
                            .font(theme.type.bodyMedium)
                            .foregroundStyle(theme.colors.text)
                            if snapshot.isEmpty {
                                Text("settings_not_synced")
                                    .font(theme.type.bodySmall)
                                    .foregroundStyle(theme.colors.textSecondary)
                            }
                        } else {
                            Text("settings_not_synced")
                                .font(theme.type.bodyMedium)
                                .foregroundStyle(theme.colors.textSecondary)
                        }
                        if model.demoEnabled {
                            Text("settings_demo")
                                .font(theme.type.bodySmall)
                                .foregroundStyle(theme.colors.textSecondary)
                        }
                    }
                }
                .accessibilityIdentifier("settings-about-sync")

                Panel {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(String(
                            format: String(localized: "settings_version"),
                            "0.1.0-concept", 1
                        ))
                        .font(theme.type.titleMedium)
                        .foregroundStyle(theme.colors.text)
                        Text("about_licence_line")
                            .font(theme.type.bodySmall)
                            .foregroundStyle(theme.colors.textSecondary)
                        SectionTitle(text: String(localized: "settings_licences"))
                        Text("settings_about_limitations")
                            .font(theme.type.bodySmall)
                            .foregroundStyle(theme.colors.textSecondary)
                    }
                }
            }
            .padding(.horizontal, theme.spacing.gutter)
            .padding(.vertical, 12)
        }
        .background(theme.colors.background)
        .navigationTitle(Text("tab_settings"))
        .navigationBarTitleDisplayMode(.large)
    }
}
