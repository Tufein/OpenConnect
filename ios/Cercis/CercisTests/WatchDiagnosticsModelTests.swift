import CoreBluetooth
import XCTest
#if canImport(CercisKit)
@testable import CercisKit
#else
@testable import Cercis
#endif

/// Fake centrale laag met dezelfde contracten als
/// `CoreBluetoothWatchCentral`: `start()` is idempotent en alle
/// events komen via de delegate naar het model. Zo is de model-logica
/// (scan/connect/disconnect, state-mapping, badge, log-cap) te testen
/// zonder Bluetooth-hardware of simulator-peripheral.
final class FakeWatchCentral: WatchCentralControlling {
    weak var delegate: WatchCentralDelegate?

    private(set) var bluetoothState: BluetoothState = .unknown
    private(set) var startCallCount = 0
    private(set) var scanCallCount = 0
    private(set) var stopScanCallCount = 0
    private(set) var connectCallCount = 0
    private(set) var disconnectCallCount = 0
    private(set) var connectedIDs: [UUID] = []
    private var started = false

    func start() {
        // Idempotent contract, gespiegeld aan de echte adapter:
        // een tweede aanroep maakt geen tweede centrale manager.
        guard !started else { return }
        started = true
        startCallCount += 1
    }

    func scan() { scanCallCount += 1 }
    func stopScan() { stopScanCallCount += 1 }

    func connect(to id: UUID) {
        connectCallCount += 1
        connectedIDs.append(id)
    }

    func disconnect() { disconnectCallCount += 1 }

    // MARK: - Simulatie-helpers (sturen events zoals CoreBluetooth dat doet)

    func simulateState(_ state: BluetoothState) {
        bluetoothState = state
        delegate?.watchCentral(self, didUpdateBluetoothState: state)
    }

    func simulateDiscover(id: UUID, name: String, rssi: Int, summary: String = "") {
        delegate?.watchCentral(self, didDiscover: id, name: name, rssi: rssi, summary: summary)
    }

    func simulateConnect(id: UUID, name: String) {
        delegate?.watchCentral(self, didConnect: id, name: name)
    }

    func simulateFailToConnect(id: UUID, message: String) {
        delegate?.watchCentral(self, didFailToConnect: id, message: message)
    }

    func simulateDisconnect(id: UUID, message: String?) {
        delegate?.watchCentral(self, didDisconnect: id, message: message)
    }

    func simulateLog(_ message: String) {
        delegate?.watchCentral(self, didLog: message)
    }
}

/// Model-tests voor de Watch-diagnostiek. Een WatchView-UI-test is
/// hier niet vereist: BLE is zonder hardware niet unit-testbaar, de
/// logica eronder wel.
final class WatchDiagnosticsModelTests: XCTestCase {
    var fake: FakeWatchCentral!
    var model: WatchDiagnosticsModel!

    private let watchID = UUID(uuidString: "12345678-1234-1234-1234-123456789ABC")!
    private let otherID = UUID(uuidString: "12345678-1234-1234-1234-123456789ABD")!

    override func setUpWithError() throws {
        try super.setUpWithError()
        fake = FakeWatchCentral()
        model = WatchDiagnosticsModel(central: fake)
        model.start()
        fake.simulateState(.poweredOn)
    }

    // MARK: - Start / idempotentie

    func testStartForwardsToCentralOnce() {
        model.start()
        model.start()
        XCTAssertEqual(fake.startCallCount, 1)
    }

    // MARK: - Bluetooth-state-mapping

    func testBluetoothStateMappingFromCBManagerState() {
        XCTAssertEqual(BluetoothState.make(from: .poweredOn), .poweredOn)
        XCTAssertEqual(BluetoothState.make(from: .poweredOff), .poweredOff)
        XCTAssertEqual(BluetoothState.make(from: .unauthorized), .unauthorized)
        XCTAssertEqual(BluetoothState.make(from: .unsupported), .unsupported)
        XCTAssertEqual(BluetoothState.make(from: .resetting), .resetting)
        XCTAssertEqual(BluetoothState.make(from: .unknown), .unknown)
    }

    func testBluetoothStateLocalizationKeysAreDistinctAndStable() {
        let states: [BluetoothState] = [.unknown, .resetting, .unsupported, .unauthorized, .poweredOff, .poweredOn]
        let keys = states.map(\.localizationKey)
        XCTAssertEqual(Set(keys).count, states.count)
        XCTAssertEqual(BluetoothState.poweredOn.localizationKey, "watch_bluetooth_on")
        XCTAssertEqual(BluetoothState.poweredOff.localizationKey, "watch_bluetooth_powered_off")
        XCTAssertEqual(BluetoothState.unauthorized.localizationKey, "watch_bluetooth_unauthorized")
        XCTAssertEqual(BluetoothState.unsupported.localizationKey, "watch_bluetooth_unsupported")
        XCTAssertEqual(BluetoothState.poweredOn.logName, "poweredOn")
    }

    // MARK: - Scan

    func testScanSetsIsScanningAndForwards() {
        model.scan()
        XCTAssertTrue(model.isScanning)
        XCTAssertEqual(fake.scanCallCount, 1)
        XCTAssertEqual(model.badge, .searching)
    }

    func testSecondScanWhileScanningIsIgnored() {
        model.scan()
        model.scan()
        XCTAssertEqual(fake.scanCallCount, 1)
    }

    func testScanRefusedWhenBluetoothIsOff() {
        fake.simulateState(.poweredOff)
        model.scan()
        XCTAssertFalse(model.isScanning)
        XCTAssertEqual(fake.scanCallCount, 0)
        XCTAssertTrue(model.logLines.contains { $0.contains("scan refused") })
        XCTAssertEqual(model.badge, .noWatch)
    }

    func testStopScanForwardsAndClearsFlag() {
        model.scan()
        model.stopScan()
        XCTAssertFalse(model.isScanning)
        XCTAssertEqual(fake.stopScanCallCount, 1)
        XCTAssertEqual(model.badge, .noWatch)
    }

    func testBluetoothTurningOffClearsScanningFlag() {
        model.scan()
        fake.simulateState(.poweredOff)
        XCTAssertFalse(model.isScanning)
        XCTAssertEqual(model.bluetoothState, .poweredOff)
    }

    // MARK: - Discover

    func testDiscoverAddsWatchWithRSSIAndLogsAdvertisement() {
        fake.simulateDiscover(id: watchID, name: "fenix 8", rssi: -60, summary: "services=6A4E2800-667B-11E3-949A-0800200C9A66")
        XCTAssertEqual(model.foundWatches, [FoundWatch(id: watchID, name: "fenix 8", rssi: -60)])
        XCTAssertTrue(model.logLines.contains { $0.contains("advertisement: fenix 8") && $0.contains("rssi=-60") })
    }

    func testDiscoverSameIDUpgradesNoNameAndRefreshesRSSI() {
        fake.simulateDiscover(id: watchID, name: "(no name)", rssi: -80)
        fake.simulateDiscover(id: watchID, name: "fenix 8", rssi: -55)
        XCTAssertEqual(model.foundWatches.count, 1)
        XCTAssertEqual(model.foundWatches.first?.name, "fenix 8")
        XCTAssertEqual(model.foundWatches.first?.rssi, -55)
        // Een latere "(no name)" overschrijft de echte naam niet.
        fake.simulateDiscover(id: watchID, name: "(no name)", rssi: -70)
        XCTAssertEqual(model.foundWatches.first?.name, "fenix 8")
    }

    func testDiscoverDifferentIDsAreKeptSeparately() {
        fake.simulateDiscover(id: watchID, name: "fenix 8", rssi: -60)
        fake.simulateDiscover(id: otherID, name: "Forerunner 965", rssi: -61)
        XCTAssertEqual(model.foundWatches.count, 2)
    }

    // MARK: - Connect / disconnect

    func testConnectStopsScanForwardsIDAndSetsConnecting() {
        fake.simulateDiscover(id: watchID, name: "fenix 8", rssi: -60)
        model.scan()
        model.connect(to: watchID)
        XCTAssertEqual(fake.stopScanCallCount, 1)
        XCTAssertFalse(model.isScanning)
        XCTAssertTrue(model.isConnecting)
        XCTAssertEqual(fake.connectedIDs, [watchID])
        XCTAssertEqual(model.badge, .connecting)
    }

    func testDidConnectSetsConnectedNameAndNeverSyncedBadge() {
        fake.simulateDiscover(id: watchID, name: "fenix 8", rssi: -60)
        model.connect(to: watchID)
        fake.simulateConnect(id: watchID, name: "fenix 8")
        XCTAssertEqual(model.connectedWatchName, "fenix 8")
        XCTAssertFalse(model.isConnecting)
        XCTAssertTrue(model.isConnected)
        // BLE-verbinding zonder sync is eerlijk "nog niet gesynct".
        XCTAssertEqual(model.badge, .neverSynced)
    }

    func testFailedConnectClearsConnectingSetsErrorAndFailedBadge() {
        fake.simulateDiscover(id: watchID, name: "fenix 8", rssi: -60)
        model.connect(to: watchID)
        fake.simulateFailToConnect(id: watchID, message: "CBError code 6: timeout")
        XCTAssertFalse(model.isConnecting)
        XCTAssertNil(model.connectedWatchName)
        XCTAssertEqual(model.lastError, "CBError code 6: timeout")
        XCTAssertEqual(model.badge, .failed(lastGood: nil))
    }

    func testDisconnectForwardsAndDelegateClearsConnectedName() {
        fake.simulateDiscover(id: watchID, name: "fenix 8", rssi: -60)
        model.connect(to: watchID)
        fake.simulateConnect(id: watchID, name: "fenix 8")
        model.disconnect()
        XCTAssertEqual(fake.disconnectCallCount, 1)
        fake.simulateDisconnect(id: watchID, message: nil)
        XCTAssertNil(model.connectedWatchName)
        XCTAssertEqual(model.badge, .noWatch)
    }

    func testDisconnectWithErrorKeepsLastError() {
        fake.simulateDiscover(id: watchID, name: "fenix 8", rssi: -60)
        model.connect(to: watchID)
        fake.simulateConnect(id: watchID, name: "fenix 8")
        fake.simulateDisconnect(id: watchID, message: "CBError code 6: timeout")
        XCTAssertEqual(model.lastError, "CBError code 6: timeout")
        XCTAssertNil(model.connectedWatchName)
    }

    func testScanAfterFailureClearsLastError() {
        fake.simulateDiscover(id: watchID, name: "fenix 8", rssi: -60)
        model.connect(to: watchID)
        fake.simulateFailToConnect(id: watchID, message: "boom")
        model.scan()
        XCTAssertNil(model.lastError)
        XCTAssertEqual(model.badge, .searching)
    }

    // MARK: - Log-cap

    func testLogCapKeepsOnlyLast40Lines() {
        // Vers model zonder setUp-ruis, zodat de telling exact is.
        let localFake = FakeWatchCentral()
        let localModel = WatchDiagnosticsModel(central: localFake)
        for i in 1...55 {
            localFake.simulateLog("line \(i)")
        }
        XCTAssertEqual(localModel.logLines.count, WatchDiagnosticsModel.maxLogLines)
        XCTAssertEqual(localModel.logLines.first, "line 16")
        XCTAssertEqual(localModel.logLines.last, "line 55")
    }

    func testLogLinesFromEventsAreCappedToo() {
        for i in 1...45 {
            fake.simulateDiscover(id: watchID, name: "fenix 8", rssi: -i)
        }
        XCTAssertEqual(model.logLines.count, WatchDiagnosticsModel.maxLogLines)
        XCTAssertTrue(model.logLines.last?.contains("rssi=-45") == true)
    }
}
