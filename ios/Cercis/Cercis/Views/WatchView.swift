import SwiftUI

/// Watch-tab — in dit concept bewust een placeholder met de echte
/// terminologie van het ontwerp (docs/IOS-DESIGN.md §5):
///
/// - Garmin multi-link service `6a4e2800-…`, kenmerken
///   `6a4e281X`/`6a4e282X`, client-ID 2, little-endian;
/// - de drie stappen `pairing → connecting → handshake`
///   (`GarminStep` op Android);
/// - achtergrond-sync als **disabled** ToggleRow met altijd zichtbare
///   notitie "alleen voorgrond": iOS heeft geen
///   CompanionDeviceManager/presence en geen periodieke timer (§5.3).
///
/// De BLE-diagnostiekkoppeling (CoreBluetooth-spike) volgt in een
/// latere taak; deze kaart stuurt geen protocolbytes en doet geen
/// scan. Er staan daarom ook geen inert uitziende werkende knoppen:
/// de enige schakelaar is de eerlijk-disabled achtergrondrij.
struct WatchView: View {
    @Environment(\.theme) private var theme
    let model: AppModel

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: theme.spacing.sectionGap) {
                ScreenTitle(title: String(localized: "tab_watch")) {
                    StatusPill(badge: .noWatch, accessibilityID: "watch-pill")
                }

                Panel {
                    VStack(alignment: .leading, spacing: 10) {
                        HStack(spacing: 10) {
                            Image(systemName: "applewatch")
                                .font(.system(size: 28))
                                .foregroundStyle(theme.colors.primary)
                                .accessibilityHidden(true)
                            Text("sync_status_none")
                                .font(theme.type.headlineSmall)
                                .foregroundStyle(theme.colors.text)
                        }
                        Text("watch_placeholder_body")
                            .font(theme.type.bodyMedium)
                            .foregroundStyle(theme.colors.textSecondary)
                        stepsPreview
                    }
                }
                .accessibilityIdentifier("watch-card")

                DisclosureCard(
                    title: String(localized: "watch_section_ble"),
                    summary: String(localized: "sync_status_none"),
                    accessibilityID: "watch-background-row"
                ) {
                    ToggleRow(
                        title: String(localized: "watch_bg_title"),
                        note: String(localized: "watch_bg_unavailable"),
                        isOn: Binding.constant(false),
                        enabled: false,
                        accessibilityID: "watch-auto-sync"
                    )
                    Text("watch_ble_info")
                        .font(theme.type.caption)
                        .foregroundStyle(theme.colors.textSecondary)
                }
            }
            .padding(.horizontal, theme.spacing.gutter)
            .padding(.vertical, 12)
        }
        .background(theme.colors.background)
        .navigationTitle(Text("tab_watch"))
        .navigationBarTitleDisplayMode(.large)
    }

    /// De drie GarminStep-stappen als statische preview (lineaire
    /// voortgangsbalk, BleProgress uit het ontwerp). Inert in dit
    /// concept: er loopt geen echte scan/sync achter.
    private var stepsPreview: some View {
        VStack(alignment: .leading, spacing: 8) {
            stepRow("watch_step_pairing")
            stepRow("watch_step_connecting")
            stepRow("watch_step_handshake")
            ProgressView(value: 0, total: 1)
                .progressViewStyle(.linear)
                .tint(theme.colors.primary)
        }
        .accessibilityIdentifier("watch-step")
    }

    private func stepRow(_ key: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "circle.dashed")
                .foregroundStyle(theme.colors.textSecondary)
                .accessibilityHidden(true)
            Text(key)
                .font(theme.type.bodySmall)
                .foregroundStyle(theme.colors.textSecondary)
        }
    }
}
