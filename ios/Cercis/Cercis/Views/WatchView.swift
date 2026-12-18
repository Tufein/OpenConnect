import SwiftUI
import UIKit

/// Watch-tab — echte BLE-diagnostiek in dit concept
/// (`WatchDiagnosticsModel`, `Cercis/Watch/WatchDiagnostics.swift`,
/// geport uit de Phase 0-spike; docs/IOS-DESIGN.md §5/§6.2 W1-W14):
///
/// - rij "Bluetooth" met de `CBManagerState` uit de diagnostieklaag,
///   gelokaliseerd via `BluetoothState.localizationKey`;
/// - "Zoek horloge" / "Stop met zoeken" stuurt `scan()`/`stopScan()`
///   op de MultiLink-servicefilter; gevonden horloges krijgen een
///   Verbinden-knop, een verbonden horloge een Verbreken-knop;
/// - de `StatusPill` volgt `WatchDiagnosticsModel.badge`
///   (`.noWatch`/`.searching`/`.connecting`/`.neverSynced`/`.failed`);
/// - logsectie met de laatste 40 regels (monospace) + kopieerknop.
///
/// Eerlijke grenzen: deze laag stuurt **geen Garmin-protocolbytes**,
/// ontdekt geen kenmerken en synct niets — een BLE-verbinding zonder
/// sync heet daarom "verbonden, nog niet gesynct", nooit "gesynct".
/// Achtergrond-sync blijft een disabled rij met altijd zichtbare
/// notitie "alleen voorgrond": op een gratis team zijn Background
/// Modes niet echt toegestaan en iOS heeft geen
/// CompanionDeviceManager/presence en geen periodieke timer (§5.3).
struct WatchView: View {
    @Environment(\.theme) private var theme
    let model: AppModel
    @State private var diagnostics = WatchDiagnosticsModel()
    @State private var logCopied = false

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: theme.spacing.sectionGap) {
                ScreenTitle(title: String(localized: "tab_watch")) {
                    StatusPill(badge: diagnostics.badge, accessibilityID: "watch-pill")
                }

                diagnosticsCard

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
        .onAppear {
            // Idempotent in de centrale laag: opnieuw verschijnen
            // hergebruikt dezelfde CBCentralManager.
            diagnostics.start()
        }
    }

    // MARK: - Diagnostiekkaart

    private var diagnosticsCard: some View {
        Panel {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 10) {
                    Image(systemName: "applewatch")
                        .font(.system(size: 28))
                        .foregroundStyle(theme.colors.primary)
                        .accessibilityHidden(true)
                    Text(diagnostics.connectedWatchName ?? String(localized: "sync_status_none"))
                        .font(theme.type.headlineSmall)
                        .foregroundStyle(theme.colors.text)
                        .lineLimit(1)
                }

                Text("watch_diag_intro")
                    .font(theme.type.bodyMedium)
                    .foregroundStyle(theme.colors.textSecondary)

                bluetoothRow

                if diagnostics.isScanning {
                    searchingRow
                }

                SecondaryButton(
                    title: diagnostics.isScanning
                        ? String(localized: "watch_stop_find")
                        : String(localized: "watch_find"),
                    enabled: diagnostics.bluetoothState == .poweredOn || diagnostics.isScanning,
                    accessibilityID: "watch-scan"
                ) {
                    if diagnostics.isScanning {
                        diagnostics.stopScan()
                    } else {
                        diagnostics.scan()
                    }
                }

                if diagnostics.bluetoothState == .poweredOff {
                    Text("watch_bluetooth_off")
                        .font(theme.type.caption)
                        .foregroundStyle(theme.colors.textSecondary)
                }

                foundSection

                if let error = diagnostics.lastError {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(String(localized: "watch_diag_error"))
                            .font(theme.type.caption)
                            .foregroundStyle(theme.colors.textSecondary)
                        Text(error)
                            .font(theme.type.caption)
                            .foregroundStyle(theme.metrics.heart)
                    }
                    .accessibilityIdentifier("watch-error")
                }

                if let name = diagnostics.connectedWatchName {
                    Text(String(format: String(localized: "watch_connected_to"), name))
                        .font(theme.type.bodySmall)
                        .foregroundStyle(theme.colors.textSecondary)
                    QuietButton(
                        title: String(localized: "watch_disconnect"),
                        accessibilityID: "watch-disconnect"
                    ) {
                        diagnostics.disconnect()
                    }
                } else if diagnostics.isConnecting {
                    Text("watch_connecting")
                        .font(theme.type.caption)
                        .foregroundStyle(theme.colors.textSecondary)
                        .accessibilityIdentifier("watch-connecting")
                }

                Text("watch_phone_switch_hint")
                    .font(theme.type.caption)
                    .foregroundStyle(theme.colors.textSecondary)

                logSection
            }
        }
        .accessibilityIdentifier("watch-card")
    }

    /// "Bluetooth" + gelokaliseerde centrale-state (W13).
    private var bluetoothRow: some View {
        HStack(spacing: 8) {
            Text(String(localized: "watch_bluetooth_label"))
                .font(theme.type.bodySmall)
                .foregroundStyle(theme.colors.textSecondary)
            Spacer()
            Text(LocalizedStringKey(diagnostics.bluetoothState.localizationKey))
                .font(theme.type.bodySmall)
                .foregroundStyle(theme.colors.text)
        }
        .accessibilityIdentifier("watch-bluetooth-state")
    }

    /// Zoek-voortgang (W2): lineaire balk + regel. De identifier
    /// `watch-step` blijft de voortgangsmarker van dit scherm.
    private var searchingRow: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("watch_searching")
                .font(theme.type.bodySmall)
                .foregroundStyle(theme.colors.textSecondary)
            ProgressView(value: 0, total: 1)
                .progressViewStyle(.linear)
                .tint(theme.colors.primary)
        }
        .accessibilityIdentifier("watch-step")
    }

    /// Gevonden horloges (W3): één rij per apparaat met Verbinden.
    /// Zonder vondsten tijdens het zoeken de korte hint uit de spike.
    @ViewBuilder
    private var foundSection: some View {
        if !diagnostics.foundWatches.isEmpty {
            SectionTitle(text: String(localized: "watch_diag_found"))
            ForEach(diagnostics.foundWatches) { watch in
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(watch.name)
                            .font(theme.type.titleSmall)
                            .foregroundStyle(theme.colors.text)
                            .lineLimit(1)
                        Text("rssi \(watch.rssi) dBm")
                            .font(theme.type.caption)
                            .foregroundStyle(theme.colors.textSecondary)
                    }
                    Spacer()
                    if diagnostics.connectedWatchName == nil && !diagnostics.isConnecting {
                        SecondaryButton(
                            title: String(localized: "watch_connect"),
                            enabled: diagnostics.bluetoothState == .poweredOn,
                            accessibilityID: "watch-connect"
                        ) {
                            diagnostics.connect(to: watch.id)
                        }
                        .frame(maxWidth: 140)
                    }
                }
                .accessibilityIdentifier("watch-found-\(watch.id.uuidString)")
            }
        } else if diagnostics.isScanning {
            Text("watch_diag_none")
                .font(theme.type.caption)
                .foregroundStyle(theme.colors.textSecondary)
        }
    }

    /// Uitklapbaar logboek: laatste 40 regels, monospace, kopieerbaar.
    private var logSection: some View {
        DisclosureCard(
            title: String(localized: "watch_diag_log_title"),
            summary: "\(diagnostics.logLines.count)",
            accessibilityID: "watch-log"
        ) {
            if diagnostics.logLines.isEmpty {
                Text("watch_diag_log_empty")
                    .font(theme.type.caption)
                    .foregroundStyle(theme.colors.textSecondary)
            } else {
                VStack(alignment: .leading, spacing: 2) {
                    ForEach(diagnostics.logLines.indices, id: \.self) { index in
                        Text(diagnostics.logLines[index])
                            .font(.system(.caption, design: .monospaced))
                            .foregroundStyle(theme.colors.textSecondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .textSelection(.enabled)

                SecondaryButton(
                    title: logCopied
                        ? String(localized: "watch_copied")
                        : String(localized: "watch_copy_log"),
                    accessibilityID: "watch-copy-log"
                ) {
                    UIPasteboard.general.string = diagnostics.logLines.joined(separator: "\n")
                    logCopied = true
                }
            }
        }
    }
}
