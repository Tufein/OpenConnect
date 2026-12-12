// Cercis iOS Phase 0 spike - throwaway app.
// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
//
// The smallest screen that lets the user do the Mac test: scan, connect, watch
// the log. Nothing here belongs in the product app.

import SwiftUI

@main
struct CercisSpikeApp: App {
    @StateObject private var spike = GarminSpike()

    init() {
        SpikeLog.shared.log("=== app started ===")
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(spike)
                .onAppear {
                    // start() is idempotent (zie GarminSpike.start()):
                    // opnieuw verschijnen hergebruikt dezelfde
                    // CBCentralManager in plaats van een nieuwe te maken.
                    spike.start()
                }
        }
    }
}

struct ContentView: View {
    @EnvironmentObject private var spike: GarminSpike

    var body: some View {
        NavigationStack {
            Form {
                Section("Bluetooth") {
                    LabeledContent("State", value: spike.centralState)
                    LabeledContent("Notifications", value: spike.notificationsOn)
                    LabeledContent("Log file", value: spike.logFileName)
                    if !spike.connectedName.isEmpty {
                        LabeledContent("Connected", value: spike.connectedName)
                    }
                    if !spike.lastError.isEmpty {
                        Text(spike.lastError)
                            .font(.footnote)
                            .foregroundStyle(.red)
                    }
                }

                Section("Scan") {
                    Button(spike.scanning ? "Stop scanning" : "Scan for the watch") {
                        if spike.scanning { spike.stopScan() } else { spike.startScan(filtered: true) }
                    }
                    .disabled(spike.centralState != "poweredOn")

                    Button("Scan without a filter") {
                        spike.stopScan()
                        spike.startScan(filtered: false)
                    }
                    .disabled(spike.centralState != "poweredOn" || spike.scanning)
                    .font(.footnote)

                    if spike.found.isEmpty {
                        Text("Nothing found yet. Keep the watch nearby and awake. If the watch is not found, try the scan without a filter.")
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    } else {
                        ForEach(spike.found) { item in
                            Button("Connect to \(item.name)") {
                                if let uuid = UUID(uuidString: item.id) {
                                    spike.connect(to: uuid)
                                }
                            }
                        }
                    }

                    if !spike.connectedName.isEmpty {
                        Button("Disconnect", role: .destructive) {
                            spike.disconnect()
                        }
                    }
                }

                Section("Log") {
                    Text(spike.logFileName)
                        .font(.footnote)
                    Text("The whole log is in the app's Documents folder as \(spike.logFileName). Share it from the Files app (On My iPhone > Cercis Spike), or copy the console output from Xcode.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Cercis spike")
        }
    }
}
