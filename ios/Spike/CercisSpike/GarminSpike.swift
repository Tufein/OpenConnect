// Cercis iOS Phase 0 spike - throwaway logger.
// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
//
// The whole point of this file: find out whether an iPhone may talk to a Garmin
// Fenix 8 over Bluetooth at all. iOS has no createBond(); pairing is implicit
// on the first encrypted access, and the watch may refuse a central that is not
// Garmin Connect. Nothing here is product code.
//
// It does exactly what the Phase 0 plan asks for:
//   1. scan with the MultiLink service filter and log every advertisement;
//   2. connect, discover the services and characteristics, log all of them;
//   3. log both MultiLink characteristic pairs (which ones exist);
//   4. turn notifications on (setNotifyValue, which is how iOS switches them
//      on; the CCC descriptor 00002902-... is logged too);
//   5. log every CBError with its code and every pairing prompt the watch shows.
//
// It never sends a Garmin protocol byte: the handshake is validated later, in
// the KMP slice, over a real pipe. This file only proves the radio path.
//
// The product concept app carries a couplable version of this behaviour in
// `ios/Cercis/Cercis/Watch/WatchDiagnostics.swift` (`WatchDiagnosticsModel`,
// @Observable, protocol-abstracted central layer, log capped at 40 lines).
// This spike publishes the same surface names (`isScanning`,
// `connectedWatchName`, `bluetoothState`, `logLines`, `scan()`) so both
// screens read the same way; the spike additionally discovers services and
// switches notifications on, the product diagnostics layer does not.

import Combine
import CoreBluetooth
import Foundation

/// One thing the scan found.
struct FoundPeripheral: Identifiable {
    let id: String
    var name: String
}

final class GarminSpike: NSObject, ObservableObject {
    // MARK: - State the screen shows

    @Published var centralState: String = "unknown"
    /// Zelfde waarde als `centralState`, onder de naam die de
    /// product-diagnostieklaag (`WatchDiagnosticsModel`) gebruikt.
    @Published var bluetoothState: String = "unknown"
    @Published var scanning: Bool = false
    /// Alias op `scanning` met de productnaam; blijft synchroon omdat
    /// hij dezelfde opgeslagen waarde leest.
    var isScanning: Bool { scanning }
    /// What the scan found: the peripheral id and the name it advertised.
    @Published var found: [FoundPeripheral] = []
    @Published var connectedName: String = ""
    /// Alias op `connectedName` met de productnaam.
    var connectedWatchName: String { connectedName }
    @Published var lastError: String = ""
    @Published var notificationsOn: String = "not yet"
    /// Laatste logregels voor het scherm (max. `maxLogLines`), gevoed
    /// vanuit `log(_:)` — dezelfde cap als `WatchDiagnosticsModel`.
    /// De volledige log blijft in het SpikeLog-bestand staan.
    @Published var logLines: [String] = []
    static let maxLogLines = 40

    // MARK: - CoreBluetooth

    private var central: CBCentralManager!
    private var peripheral: CBPeripheral?
    private var writeCharacteristic: CBCharacteristic?
    private var receiveCharacteristic: CBCharacteristic?
    /// Every pair the watch actually offers, as text.
    private var foundPairs: [String] = []
    /// Whether we already asked CoreBluetooth to switch the notifications on.
    private var notifyAsked = false

    /// The log file the run is written to; shown on the screen.
    var logFileName: String { SpikeLog.shared.logFileName }

    override init() {
        super.init()
    }

    /// Creates the central. `restoreIdentifier` is what the product will use in
    /// the background; the spike sets it too so we learn whether a free personal
    /// team accepts it (see the README).
    ///
    /// The delegate queue is the main queue: every callback then arrives on the
    /// main thread, so the screen may be updated from it directly. A spike does
    /// not care that a slow callback holds up the interface.
    func start() {
        // Idempotent: ContentView roept dit vanuit .onAppear aan, en dat
        // vuurt bij élke verschijning opnieuw. Een tweede
        // CBCentralManager hier zou de scan-/verbindingsstatus van de
        // eerste stilletjes weggooien.
        guard central == nil else {
            log("central manager already exists; keeping it")
            return
        }
        log("=== central manager created (restore identifier: nl.tufein.cercis.spike) ===")
        central = CBCentralManager(
            delegate: self,
            queue: .main,
            options: [
                CBCentralManagerOptionRestoreIdentifierKey: "nl.tufein.cercis.spike",
                CBCentralManagerOptionShowPowerAlertKey: true
            ]
        )
    }

    // MARK: - Scanning

    /// Productnaam-alias voor `startScan(filtered: true)`.
    func scan() {
        startScan(filtered: true)
    }

    /// Starts the scan. `filtered` uses Garmin's multi-link service as the
    /// filter, which is what the plan asks for. `filtered == false` scans
    /// without a filter, which is the fallback if the watch does not advertise
    /// that service while it is idle (iOS gives no local name without a
    /// filter, so the log will show "(no name)").
    func startScan(filtered: Bool = true) {
        guard central.state == .poweredOn else {
            log("scan refused: Bluetooth is not on (state \(central.state.rawValue))")
            return
        }
        guard !scanning else { return }
        if filtered {
            log("scan starts with the MultiLink service filter \(MultiLink.service)")
            // allow duplicates so we see every advertisement the watch sends.
            central.scanForPeripherals(withServices: [MultiLink.service], options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
        } else {
            log("scan starts without a filter (every Bluetooth device nearby)")
            central.scanForPeripherals(withServices: nil, options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
        }
        scanning = true
    }

    func stopScan() {
        guard scanning else { return }
        central.stopScan()
        scanning = false
        log("scan stops")
    }

    func connect(to identifier: UUID) {
        guard let p = central.retrievePeripherals(withIdentifiers: [identifier]).first else {
            log("connect: the peripheral is not known any more")
            return
        }
        log("connecting to \(p.name ?? "(no name)") \(p.identifier)")
        // no auto-connect: we want a clean, visible attempt.
        central.connect(p, options: [CBConnectPeripheralOptionNotifyOnDisconnectionKey: true])
    }

    func disconnect() {
        guard let p = peripheral else { return }
        log("disconnecting")
        central.cancelPeripheralConnection(p)
    }

    // MARK: - Logging helpers

    private func log(_ message: String) {
        SpikeLog.shared.log(message)
        logLines.append(message)
        if logLines.count > Self.maxLogLines {
            logLines.removeFirst(logLines.count - Self.maxLogLines)
        }
    }

    private func describe(_ error: Error) -> String {
        let ns = error as NSError
        // CoreBluetooth kent twee foutdomeinen met eigen codetabellen.
        // ATT-fouten (de CBPeripheral-delegatecallbacks) zijn geen
        // CBError-objecten: hun domein is CBATTErrorDomain en de code
        // is een CBATTError.Code. Verbindingsfouten zijn wél CBError
        // (domein CBErrorDomain, via `.code`). De namen
        // `encryptionError` / `authenticationError` bestaan op
        // CBError.Code niet; bij ATT heten ze `insufficientEncryption`
        // en `insufficientAuthentication`.
        if ns.domain == CBATTErrorDomain, let att = CBATTError.Code(rawValue: ns.code) {
            var text = "CBATTError code \(att.rawValue) (\(att)): \(ns.localizedDescription)"
            if att == .insufficientAuthentication || att == .insufficientEncryption {
                text += " — this is the pairing/encryption error class; the watch may be paired to another phone"
            }
            return text
        }
        var text = "\(ns.domain) code \(ns.code): \(ns.localizedDescription)"
        if let cb = error as? CBError {
            text = "CBError code \(cb.code.rawValue): \(cb.localizedDescription)"
            if cb.code == .peerRemovedPairingInformation {
                text += " — the watch removed the pairing information; it is probably paired to another phone now"
            }
        }
        return text
    }

    /// The state of the central manager, in words.
    private func describe(state: CBManagerState) -> String {
        switch state {
        case .poweredOn: return "poweredOn"
        case .poweredOff: return "poweredOff"
        case .unauthorized: return "unauthorized"
        case .unsupported: return "unsupported"
        case .resetting: return "resetting"
        case .unknown: return "unknown"
        @unknown default: return "state \(state.rawValue)"
        }
    }

    /// The advertisement data, in the two forms that matter: the service list and
    /// Garmin's manufacturer data (company id 0x0087 + the product number).
    private func describeAdvertisement(_ data: [String: Any]) -> String {
        var parts: [String] = []
        if let services = data[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID] {
            parts.append("services=\(services.map(\.uuidString).joined(separator: ","))")
        }
        if let name = data[CBAdvertisementDataLocalNameKey] as? String {
            parts.append("name=\(name)")
        }
        if let mfg = data[CBAdvertisementDataManufacturerDataKey] as? Data, mfg.count >= 3 {
            let company = Int(mfg[mfg.startIndex]) | (Int(mfg[mfg.startIndex + 1]) << 8)
            var extra = ""
            if company == MultiLink.garminCompanyId && mfg.count >= 4 {
                let product = (Int(mfg[mfg.startIndex + 2]) << 8) | Int(mfg[mfg.startIndex + 3])
                extra = " garminProduct=\(product)"
            }
            parts.append("mfgCompany=0x\(String(format: "%04x", company))\(extra)")
            parts.append("mfgBytes=\(mfg.map { String(format: "%02x", $0) }.joined(separator: " "))")
        }
        // Geen RSSI hier: de advertisement-dictionary heeft geen
        // RSSI-sleutel. De sterkte komt als aparte parameter binnen
        // in centralManager(_:didDiscover:advertisementData:rssi:)
        // en wordt daar gelogd.
        return parts.isEmpty ? "no advertisement data" : parts.joined(separator: " ")
    }
}

// MARK: - CBCentralManagerDelegate

extension GarminSpike: CBCentralManagerDelegate {
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        let state = describe(state: central.state)
        centralState = state
        bluetoothState = state
        log("central state: \(state)")
        switch central.state {
        case .poweredOn:
            log("Bluetooth is on; the permission prompt should have appeared already")
        case .unauthorized:
            log("the user did not allow Bluetooth (unauthorized)")
        case .unsupported:
            log("this device has no Bluetooth Low Energy")
        case .poweredOff:
            log("Bluetooth is off")
        case .resetting:
            log("Bluetooth is resetting; the connection will be lost")
        case .unknown:
            log("Bluetooth state is not known yet")
        @unknown default:
            log("Bluetooth state \(central.state.rawValue)")
        }
    }

    func centralManager(
        _ central: CBCentralManager,
        didDiscover peripheral: CBPeripheral,
        advertisementData: [String: Any],
        rssi RSSI: NSNumber
    ) {
        let name = peripheral.name ?? "(no name)"
        let text = describeAdvertisement(advertisementData)
        log("advertisement: \(name) [\(peripheral.identifier)] rssi=\(RSSI.intValue) \(text)")
        let id = peripheral.identifier.uuidString
        if let index = found.firstIndex(where: { $0.id == id }) {
            // The same peripheral again: keep the better name.
            if found[index].name == "(no name)" && name != "(no name)" {
                found[index].name = name
            }
        } else {
            found.append(FoundPeripheral(id: id, name: name))
        }
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        log("connected to \(peripheral.name ?? "(no name)")")
        connectedName = peripheral.name ?? "(no name)"
        self.peripheral = peripheral
        peripheral.delegate = self
        // No service filter here: the spike wants to see *every* service the
        // watch offers, not only Garmin's. (The scan is filtered, because iOS
        // needs a filter to give the local name.)
        log("discovering all services")
        peripheral.discoverServices(nil)
    }

    func centralManager(
        _ central: CBCentralManager,
        didFailToConnect peripheral: CBPeripheral,
        error: Error?
    ) {
        let text = error.map(describe) ?? "no error given"
        log("could not connect: \(text)")
        lastError = text
        self.peripheral = nil
    }

    func centralManager(
        _ central: CBCentralManager,
        didDisconnectPeripheral peripheral: CBPeripheral,
        error: Error?
    ) {
        let text = error.map(describe) ?? "no error given"
        log("disconnected: \(text)")
        if let error {
            lastError = describe(error)
        }
        connectedName = ""
        writeCharacteristic = nil
        receiveCharacteristic = nil
        notifyAsked = false
        notificationsOn = "not on"
    }

    func centralManager(_ central: CBCentralManager, connectionEventDidOccur event: CBConnectionEvent, for peripheral: CBPeripheral) {
        log("connection event for \(peripheral.name ?? "(no name)"): \(event.rawValue)")
    }

    func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        let restored = dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral] ?? []
        log("state restoration: \(restored.count) peripheral(s) restored")
        for p in restored {
            log("restored peripheral: \(p.name ?? "(no name)") [\(p.identifier)] state=\(p.state.rawValue)")
            peripheral = p
            p.delegate = self
        }
    }
}

// MARK: - CBPeripheralDelegate

extension GarminSpike: CBPeripheralDelegate {
    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        if let error {
            log("service discovery failed: \(describe(error))")
            lastError = describe(error)
            return
        }
        log("services found: \(peripheral.services?.count ?? 0)")
        for service in peripheral.services ?? [] {
            log("  service \(service.uuid) \(service.isPrimary ? "(primary)" : "(secondary)")")
            // Discover every characteristic of the MultiLink service; for the
            // other services we only look at their descriptors.
            peripheral.discoverCharacteristics(nil, for: service)
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        if let error {
            log("characteristic discovery failed for \(service.uuid): \(describe(error))")
            lastError = describe(error)
            return
        }
        for c in service.characteristics ?? [] {
            let properties = describe(properties: c.properties)
            log("  characteristic \(c.uuid) \(properties) \(c.isRead ? "read" : "") \(c.isWrite ? "write" : "") \(c.isNotify ? "notify" : "") \(c.isIndicate ? "indicate" : "")")
            if service.uuid == MultiLink.service {
                if let index = MultiLink.pairs.firstIndex(where: { $0.receive == c.uuid }) {
                    receiveCharacteristic = c
                    foundPairs.append("pair \(index): receive \(c.uuid)")
                }
                if let index = MultiLink.pairs.firstIndex(where: { $0.send == c.uuid }) {
                    writeCharacteristic = c
                    foundPairs.append("pair \(index): send \(c.uuid)")
                }
            }
            peripheral.discoverDescriptors(for: c)
        }
        log("multi-link pairs seen so far: \(foundPairs.isEmpty ? "none" : foundPairs.joined(separator: ", "))")
        if service.uuid == MultiLink.service {
            if let c = receiveCharacteristic, !notifyAsked {
                // Ask CoreBluetooth to notify. The client configuration
                // descriptor is written by CoreBluetooth itself; doing it by
                // hand as well would be two writers on one descriptor.
                notifyAsked = true
                log("asking CoreBluetooth to notify for \(c.uuid)")
                peripheral.setNotifyValue(true, for: c)
            }
            if let c = writeCharacteristic {
                // The number of bytes that fit in one write is what the sync will
                // use for its packets; the plan's Phase 3 needs it.
                let withResponse = peripheral.maximumWriteValueLength(for: c)
                log("the send characteristic is \(c.uuid); at most \(withResponse) bytes per write with a response")
            }
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverDescriptorsFor characteristic: CBCharacteristic, error: Error?) {
        if let error {
            log("descriptor discovery failed for \(characteristic.uuid): \(describe(error))")
            lastError = describe(error)
            return
        }
        var hasClientConfig = false
        for d in characteristic.descriptors ?? [] {
            log("  descriptor \(d.uuid) on \(characteristic.uuid)")
            if d.uuid == MultiLink.clientConfig { hasClientConfig = true }
        }
        // Now that the client configuration descriptor is known, check whether
        // the watch really has one. The switch itself already happened when the
        // characteristics were found; this only says whether the descriptor the
        // protocol expects is there.
        if characteristic.uuid == receiveCharacteristic?.uuid {
            log("the client configuration descriptor is \(hasClientConfig ? "there" : "missing")")
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        if let error {
            log("notification failed on \(characteristic.uuid): \(describe(error))")
            lastError = describe(error)
            return
        }
        guard let value = characteristic.value else {
            log("notification on \(characteristic.uuid) with no value")
            return
        }
        log("notification on \(characteristic.uuid): \(value.count) bytes")
        SpikeLog.shared.bytes("  bytes", value)
    }

    func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: Error?) {
        if let error {
            log("write failed on \(characteristic.uuid): \(describe(error))")
            lastError = describe(error)
            return
        }
        log("write confirmed on \(characteristic.uuid)")
    }

    /// Whether notifications really are on. On iOS this is where the answer
    /// comes: the CCCD write is CoreBluetooth's own work, and it can fail.
    func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic, error: Error?) {
        if let error {
            log("switching notifications on failed for \(characteristic.uuid): \(describe(error))")
            lastError = describe(error)
            notificationsOn = "refused"
            return
        }
        let on = characteristic.isNotifying
        notificationsOn = on ? "on (\(characteristic.uuid))" : "off (\(characteristic.uuid))"
        log("notifications on \(characteristic.uuid) are now \(on ? "on" : "off")")
    }

    func peripheralIsReady(toSendWriteWithoutResponse peripheral: CBPeripheral) {
        log("the peripheral is ready for a write without response")
    }

    func peripheral(_ peripheral: CBPeripheral, didModifyServices services: [CBService]) {
        log("services changed: \(services.map(\.uuid.uuidString).joined(separator: ", "))")
    }

    private func describe(properties: CBCharacteristicProperties) -> String {
        var parts: [String] = []
        if properties.contains(.broadcast) { parts.append("broadcast") }
        if properties.contains(.read) { parts.append("read") }
        if properties.contains(.writeWithoutResponse) { parts.append("writeWithoutResponse") }
        if properties.contains(.write) { parts.append("write") }
        if properties.contains(.notify) { parts.append("notify") }
        if properties.contains(.indicate) { parts.append("indicate") }
        if properties.contains(.signedWrite) { parts.append("signedWrite") }
        if properties.contains(.extendedProperties) { parts.append("extendedProperties") }
        return parts.isEmpty ? "(no properties)" : "[\(parts.joined(separator: ","))]"
    }
}
