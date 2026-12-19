// Cercis iOS-concept — tests voor CBCentralManager state restoration.
// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
//
// Zonder CoreBluetooth-hardware is er geen `CBCentralManager`/`CBPeripheral`
// te maken. Bewezen wordt daarom (1) dat de delegate het exacte
// Objective-C-selector `centralManager:willRestoreState:` implementeert —
// het ontbreken daarvan gaf de `NSInternalInconsistencyException` bij
// `CBCentralManager.init` — en (2) dat de pure verwerking van de
// restore-dictionary lege en gevulde dictionaries correct samenvat.

import CoreBluetooth
import XCTest
#if canImport(CercisKit)
@testable import CercisKit
#else
@testable import Cercis
#endif

final class WatchDiagnosticsRestoreTests: XCTestCase {
    private let willRestoreStateSelector = NSSelectorFromString("centralManager:willRestoreState:")

    func testCoreBluetoothWatchCentralImplementsWillRestoreState() {
        XCTAssertTrue(CoreBluetoothWatchCentral.instancesRespond(to: willRestoreStateSelector))
        let central = CoreBluetoothWatchCentral()
        XCTAssertTrue(central.responds(to: willRestoreStateSelector))
    }

    func testRestoreSummaryFromEmptyDictionary() {
        let summary = CoreBluetoothWatchCentral.summarizeRestoreState([:])
        XCTAssertEqual(
            summary,
            WatchRestoreSummary(peripheralCount: 0, serviceUUIDs: [], scanOptionKeys: [])
        )
    }

    func testRestoreSummaryFromFilledDictionary() {
        let service = CBUUID(string: "6a4e2800-667b-11e3-949a-0800200c9a66")
        let options: [String: Any] = [CBCentralManagerScanOptionAllowDuplicatesKey: true]
        // CoreBluetooth levert hier [CBPeripheral]; dat type is zonder
        // hardware niet te construeren. De samenvatting telt de elementen,
        // de selector-test hierboven bewijst de echte delegate-methode.
        let dict: [String: Any] = [
            CBCentralManagerRestoredStatePeripheralsKey: [NSObject()],
            CBCentralManagerRestoredStateScanServicesKey: [service],
            CBCentralManagerRestoredStateScanOptionsKey: options
        ]
        let summary = CoreBluetoothWatchCentral.summarizeRestoreState(dict)
        XCTAssertEqual(summary.peripheralCount, 1)
        XCTAssertEqual(summary.serviceUUIDs, [service.uuidString])
        XCTAssertEqual(summary.scanOptionKeys, [CBCentralManagerScanOptionAllowDuplicatesKey])
    }
}
