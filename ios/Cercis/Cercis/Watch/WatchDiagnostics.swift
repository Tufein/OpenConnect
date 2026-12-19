// Cercis iOS-concept — BLE-diagnostieklaag voor het Watch-scherm.
// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
//
// Koppelbare port van de Phase 0-spike (`ios/Spike/.../GarminSpike.swift`):
// zoeken met de MultiLink-servicefilter, verbinden, alles loggen en elke
// fout met domein + code tonen. Bewust níet meer dan dat:
//
// - geen service-/kenmerk-discovery, geen notify-aanzetten en al
//   helemaal geen write-aanroep: er gaan **geen Garmin-protocolbytes**
//   uit en er wordt geen handshake nagebootst;
// - de reparaties uit de spike blijven intact: idempotente `start()`
//   (een tweede `CBCentralManager` zou scanstatus weggooien),
//   CBATTError/CBError apart geclassificeerd, RSSI uit de aparte
//   `didDiscover`-parameter gelogd;
// - de laag is protocol-geabstraheerd (`WatchCentralControlling`), zodat
//   `WatchDiagnosticsModelTests` scan/connect/disconnect/state-mapping
//   en de log-cap met een fake kan testen zonder hardware.

import CoreBluetooth
import Foundation
import Observation

/// Bluetooth-state van de centrale manager, los van `CBManagerState`
/// zodat de model-logica en tests niet aan CoreBluetooth hangen.
enum BluetoothState: Equatable, Sendable {
    case unknown
    case resetting
    case unsupported
    case unauthorized
    case poweredOff
    case poweredOn

    static func make(from state: CBManagerState) -> BluetoothState {
        switch state {
        case .poweredOn: return .poweredOn
        case .poweredOff: return .poweredOff
        case .unauthorized: return .unauthorized
        case .unsupported: return .unsupported
        case .resetting: return .resetting
        case .unknown: return .unknown
        @unknown default: return .unknown
        }
    }

    /// Sleutel in `Localizable.xcstrings` voor de WatchView-rij.
    var localizationKey: String {
        switch self {
        case .poweredOn: return "watch_bluetooth_on"
        case .poweredOff: return "watch_bluetooth_powered_off"
        case .unauthorized: return "watch_bluetooth_unauthorized"
        case .unsupported: return "watch_bluetooth_unsupported"
        case .resetting: return "watch_bluetooth_resetting"
        case .unknown: return "watch_bluetooth_unknown"
        }
    }

    /// Woordvorm zoals de spike ze logde (`describe(state:)`).
    var logName: String {
        switch self {
        case .poweredOn: return "poweredOn"
        case .poweredOff: return "poweredOff"
        case .unauthorized: return "unauthorized"
        case .unsupported: return "unsupported"
        case .resetting: return "resetting"
        case .unknown: return "unknown"
        }
    }
}

/// Eén gevonden horloge uit de scan.
struct FoundWatch: Identifiable, Equatable {
    let id: UUID
    var name: String
    var rssi: Int
}

/// Structuur-events van de centrale laag naar het model. De adapter
/// formatteert geen UI-tekst behalve via `didLog`; het model maakt de
/// logregels uit de gestructureerde events.
protocol WatchCentralDelegate: AnyObject {
    func watchCentral(_ central: WatchCentralControlling, didUpdateBluetoothState state: BluetoothState)
    func watchCentral(_ central: WatchCentralControlling, didDiscover id: UUID, name: String, rssi: Int, summary: String)
    func watchCentral(_ central: WatchCentralControlling, didConnect id: UUID, name: String)
    func watchCentral(_ central: WatchCentralControlling, didFailToConnect id: UUID, message: String)
    func watchCentral(_ central: WatchCentralControlling, didDisconnect id: UUID, message: String?)
    func watchCentral(_ central: WatchCentralControlling, didLog message: String)
}

/// Dunne abstractie rond `CBCentralManager`: alles wat het model mag
/// aanroepen. De echte implementatie is `CoreBluetoothWatchCentral`;
/// tests gebruiken een fake met dezelfde contracten (o.a. idempotente
/// `start()`).
protocol WatchCentralControlling: AnyObject {
    var delegate: WatchCentralDelegate? { get set }
    var bluetoothState: BluetoothState { get }
    /// Idempotent: een tweede aanroep maakt géén tweede centrale manager.
    func start()
    func scan()
    func stopScan()
    func connect(to id: UUID)
    func disconnect()
}

/// Observerbare diagnostiek-state voor `WatchView` (iOS 17 `@Observable`,
/// zelfde patroon als `AppModel`).
///
/// Geen `@MainActor`: zoals in de spike komen alle callbacks op de
/// main-queue van de centrale manager binnen en werkt de laag vanuit
/// de hoofdthread — tests draaien ook op de hoofdthread. De gepubliceerde
/// state is bewust klein: bluetooth-state, scanning/connecting, gevonden
/// horloges, verbonden naam, laatste fout en de laatste 40 logregels.
@Observable
final class WatchDiagnosticsModel {
    /// Meer logregels bewaart het model niet: genoeg om een run te
    /// kopiëren, weinig genoeg om het scherm leesbaar te houden.
    static let maxLogLines = 40

    private(set) var bluetoothState: BluetoothState = .unknown
    private(set) var isScanning = false
    private(set) var isConnecting = false
    private(set) var foundWatches: [FoundWatch] = []
    private(set) var connectedWatchName: String?
    private(set) var lastError: String?
    private(set) var logLines: [String] = []

    private let central: WatchCentralControlling

    init(central: WatchCentralControlling) {
        self.central = central
        central.delegate = self
    }

    convenience init() {
        self.init(central: CoreBluetoothWatchCentral())
    }

    var isConnected: Bool { connectedWatchName != nil }

    /// StatusPill-badge volgens dezelfde `SyncBadge`-staten als het
    /// ontwerp (docs/IOS-DESIGN.md §6.2): zoeken/verbinden krijgen de
    /// spinner-pil, een BLE-verbinding zonder sync is eerlijk
    /// `.neverSynced` — de diagnostiek synct niets.
    var badge: SyncBadge {
        if connectedWatchName != nil { return .neverSynced }
        if isConnecting { return .connecting }
        if isScanning { return .searching }
        if lastError != nil, bluetoothState == .poweredOn { return .failed(lastGood: nil) }
        return .noWatch
    }

    // MARK: - Acties (WatchView)

    /// Maakt (eenmalig) de centrale manager aan. Idempotent via de
    /// centrale laag: WatchView mag dit bij elke verschijning roepen.
    func start() {
        central.start()
    }

    func scan() {
        guard bluetoothState == .poweredOn else {
            appendLog("scan refused: Bluetooth is not on (\(bluetoothState.logName))")
            return
        }
        guard !isScanning else { return }
        lastError = nil
        central.scan()
        isScanning = true
    }

    func stopScan() {
        guard isScanning else { return }
        central.stopScan()
        isScanning = false
        appendLog("scan stops")
    }

    func connect(to id: UUID) {
        guard bluetoothState == .poweredOn else {
            appendLog("connect refused: Bluetooth is not on (\(bluetoothState.logName))")
            return
        }
        guard connectedWatchName == nil, !isConnecting else { return }
        if isScanning {
            central.stopScan()
            isScanning = false
        }
        isConnecting = true
        lastError = nil
        let name = foundWatches.first(where: { $0.id == id })?.name ?? "(no name)"
        appendLog("connecting to \(name) \(id.uuidString)")
        central.connect(to: id)
    }

    func disconnect() {
        guard connectedWatchName != nil || isConnecting else { return }
        appendLog("disconnecting")
        central.disconnect()
    }

    /// Voegt een regel toe en houdt alleen de laatste `maxLogLines`
    /// over. Intern (en via `@testable`) bereikbaar voor de fake-tests.
    func appendLog(_ message: String) {
        logLines.append(message)
        if logLines.count > Self.maxLogLines {
            logLines.removeFirst(logLines.count - Self.maxLogLines)
        }
    }
}

// MARK: - WatchCentralDelegate

extension WatchDiagnosticsModel: WatchCentralDelegate {
    func watchCentral(_ central: WatchCentralControlling, didUpdateBluetoothState state: BluetoothState) {
        bluetoothState = state
        appendLog("central state: \(state.logName)")
        // Verklarende regels zoals de spike ze logde.
        switch state {
        case .poweredOn:
            appendLog("Bluetooth is on; the permission prompt should have appeared already")
        case .unauthorized:
            appendLog("the user did not allow Bluetooth (unauthorized)")
        case .unsupported:
            appendLog("this device has no Bluetooth Low Energy")
        case .poweredOff:
            appendLog("Bluetooth is off")
        case .resetting:
            appendLog("Bluetooth is resetting; the connection will be lost")
        case .unknown:
            appendLog("Bluetooth state is not known yet")
        }
        if state != .poweredOn {
            isScanning = false
        }
    }

    func watchCentral(_ central: WatchCentralControlling, didDiscover id: UUID, name: String, rssi: Int, summary: String) {
        appendLog("advertisement: \(name) [\(id.uuidString)] rssi=\(rssi) \(summary)")
        if let index = foundWatches.firstIndex(where: { $0.id == id }) {
            // Zelfde horloge opnieuw: alleen een echte naam vervangt
            // "(no name)" (spike-gedrag), RSSI altijd verversen.
            if foundWatches[index].name == "(no name)" && name != "(no name)" {
                foundWatches[index].name = name
            }
            foundWatches[index].rssi = rssi
        } else {
            foundWatches.append(FoundWatch(id: id, name: name, rssi: rssi))
        }
    }

    func watchCentral(_ central: WatchCentralControlling, didConnect id: UUID, name: String) {
        appendLog("connected to \(name)")
        connectedWatchName = name
        isConnecting = false
        isScanning = false
    }

    func watchCentral(_ central: WatchCentralControlling, didFailToConnect id: UUID, message: String) {
        appendLog("could not connect: \(message)")
        lastError = message
        isConnecting = false
    }

    func watchCentral(_ central: WatchCentralControlling, didDisconnect id: UUID, message: String?) {
        appendLog("disconnected: \(message ?? "no error given")")
        if let message {
            lastError = message
        }
        connectedWatchName = nil
        isConnecting = false
    }

    func watchCentral(_ central: WatchCentralControlling, didLog message: String) {
        appendLog(message)
    }
}

// MARK: - Echte centrale laag (CoreBluetooth)

/// Samenvatting van de dictionary die CoreBluetooth bij state restoration
/// meegeeft (`centralManager(_:willRestoreState:)`). Puur data, zodat de
/// restore-verwerking zonder CoreBluetooth-hardware te testen is.
struct WatchRestoreSummary: Equatable {
    let peripheralCount: Int
    let serviceUUIDs: [String]
    let scanOptionKeys: [String]
}

/// `CBCentralManager`-adapter met het spike-gedrag: restore-identifier en
/// power-alert zoals in `GarminSpike.start()`, scanfilter op de
/// MultiLink-service, duplicaten toegestaan zodat elke advertisement
/// gelogd wordt. Na `didConnect` gebeurt er bewust niets meer: geen
/// service-discovery, geen notificaties, geen writes.
final class CoreBluetoothWatchCentral: NSObject, WatchCentralControlling {
    weak var delegate: WatchCentralDelegate?

    private var central: CBCentralManager!
    private var peripheral: CBPeripheral?

    var bluetoothState: BluetoothState {
        guard central != nil else { return .unknown }
        return BluetoothState.make(from: central.state)
    }

    override init() {
        super.init()
    }

    /// Leest de restore-dictionary zonder daar `CBPeripheral`-objecten bij
    /// nodig te hebben: alleen de aantallen/keys die de diagnostiek logt.
    static func summarizeRestoreState(_ dict: [String: Any]) -> WatchRestoreSummary {
        let peripherals = dict[CBCentralManagerRestoredStatePeripheralsKey] as? [Any] ?? []
        let services = dict[CBCentralManagerRestoredStateScanServicesKey] as? [CBUUID] ?? []
        let options = dict[CBCentralManagerRestoredStateScanOptionsKey] as? [String: Any] ?? [:]
        return WatchRestoreSummary(
            peripheralCount: peripherals.count,
            serviceUUIDs: services.map(\.uuidString).sorted(),
            scanOptionKeys: options.keys.sorted()
        )
    }

    func start() {
        // Idempotent, zoals de spike: ContentView/WatchView roept dit
        // vanuit .onAppear aan, en dat vuurt bij elke verschijning.
        guard central == nil else {
            delegate?.watchCentral(self, didLog: "central manager already exists; keeping it")
            return
        }
        delegate?.watchCentral(self, didLog: "=== central manager created (restore identifier: nl.tufein.cercis.watch) ===")
        central = CBCentralManager(
            delegate: self,
            queue: .main,
            options: [
                CBCentralManagerOptionRestoreIdentifierKey: "nl.tufein.cercis.watch",
                CBCentralManagerOptionShowPowerAlertKey: true
            ]
        )
    }

    func scan() {
        guard central != nil else {
            delegate?.watchCentral(self, didLog: "scan refused: central manager is not started")
            return
        }
        guard central.state == .poweredOn else {
            delegate?.watchCentral(self, didLog: "scan refused: Bluetooth is not on (state \(central.state.rawValue))")
            return
        }
        delegate?.watchCentral(self, didLog: "scan starts with the MultiLink service filter \(MultiLink.service)")
        central.scanForPeripherals(
            withServices: [MultiLink.service],
            options: [CBCentralManagerScanOptionAllowDuplicatesKey: true]
        )
    }

    func stopScan() {
        guard central != nil else { return }
        central.stopScan()
    }

    func connect(to id: UUID) {
        guard central != nil else { return }
        guard let p = central.retrievePeripherals(withIdentifiers: [id]).first else {
            delegate?.watchCentral(self, didFailToConnect: id, message: "connect: the peripheral is not known any more")
            return
        }
        // Geen auto-connect: een schone, zichtbare poging (spike-gedrag).
        central.connect(p, options: [CBConnectPeripheralOptionNotifyOnDisconnectionKey: true])
    }

    func disconnect() {
        guard central != nil, let peripheral else { return }
        central.cancelPeripheralConnection(peripheral)
    }

    /// Foutbeschrijving met de spike-classificatie: ATT-fouten
    /// (`CBATTErrorDomain`, o.a. `insufficientEncryption`) apart van
    /// verbindingsfouten (`CBError`, o.a. `peerRemovedPairingInformation`).
    static func describe(error: Error) -> String {
        let ns = error as NSError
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

    /// Advertisement-samenvatting zoals de spike ze logde. Geen RSSI
    /// hier: die komt als aparte parameter binnen in `didDiscover`
    /// en wordt daar gelogd.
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
        return parts.isEmpty ? "no advertisement data" : parts.joined(separator: " ")
    }
}

// MARK: - CBCentralManagerDelegate

extension CoreBluetoothWatchCentral: CBCentralManagerDelegate {
    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        delegate?.watchCentral(self, didUpdateBluetoothState: BluetoothState.make(from: central.state))
    }

    /// Verplicht zodra `CBCentralManagerOptionRestoreIdentifierKey` aan de
    /// centrale manager is meegegeven: zonder deze delegate-methode crasht
    /// `CBCentralManager.init` met een `NSInternalInconsistencyException`.
    /// Herstel is veilig en minimaal: de restore-dictionary wordt gelogd en
    /// een eventueel herstelde peripheral wordt overgenomen zodat
    /// `disconnect()` die kan annuleren. Er wordt niets opnieuw verbonden of
    /// gediscoverd (dezelfde diagnostiek-scope als de rest van deze laag).
    /// Bewust expliciet `@objc`: de crash was dat de ObjC-runtime de
    /// selector `centralManager:willRestoreState:` niet op de delegate vond.
    @objc
    func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        let restored = dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral] ?? []
        let summary = Self.summarizeRestoreState(dict)
        delegate?.watchCentral(
            self,
            didLog: "state restoration: \(summary.peripheralCount) peripheral(s), \(summary.serviceUUIDs.count) scan service(s)"
        )
        for p in restored {
            delegate?.watchCentral(
                self,
                didLog: "restored peripheral: \(p.name ?? "(no name)") [\(p.identifier.uuidString)]"
            )
        }
        if let first = restored.first {
            peripheral = first
        }
    }

    func centralManager(
        _ central: CBCentralManager,
        didDiscover peripheral: CBPeripheral,
        advertisementData: [String: Any],
        rssi RSSI: NSNumber
    ) {
        let name = peripheral.name ?? "(no name)"
        delegate?.watchCentral(
            self,
            didDiscover: peripheral.identifier,
            name: name,
            rssi: RSSI.intValue,
            summary: describeAdvertisement(advertisementData)
        )
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        self.peripheral = peripheral
        // Bewust géén service-discovery hier (anders dan de spike):
        // de diagnostiek bewijst het radiopad en stopt daar.
        delegate?.watchCentral(self, didConnect: peripheral.identifier, name: peripheral.name ?? "(no name)")
    }

    func centralManager(
        _ central: CBCentralManager,
        didFailToConnect peripheral: CBPeripheral,
        error: Error?
    ) {
        self.peripheral = nil
        delegate?.watchCentral(
            self,
            didFailToConnect: peripheral.identifier,
            message: error.map(Self.describe) ?? "no error given"
        )
    }

    func centralManager(
        _ central: CBCentralManager,
        didDisconnectPeripheral peripheral: CBPeripheral,
        error: Error?
    ) {
        self.peripheral = nil
        delegate?.watchCentral(
            self,
            didDisconnect: peripheral.identifier,
            message: error.map(Self.describe)
        )
    }
}
