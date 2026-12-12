// Cercis iOS Phase 0 spike - throwaway logger.
// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
//
// Garmin's "multi-link" (ML) service, as CoreBluetooth sees it:
//   service  6a4e2800-667b-11e3-949a-0800200c9a66
//   receive  6a4e281<i>-667b-11e3-949a-0800200c9a66   (the watch sends to us)
//   send     6a4e282<i>-667b-11e3-949a-0800200c9a66   (we send to the watch)
//
// The receive/send pair is "the send one is the receive one plus 0x10", for
// i = 0..4, exactly as android/core/.../watch/ble/MultiLink.kt builds it.
//
// The client configuration descriptor (the one that turns notifications on) is
// the standard Bluetooth one: 00002902-0000-1000-8000-00805f9b34fb.

import CoreBluetooth
import Foundation

enum MultiLink {
    static let service = CBUUID(string: "6a4e2800-667b-11e3-949a-0800200c9a66")

    /// The characteristic pairs a watch may offer: (receive, send).
    static let pairs: [(receive: CBUUID, send: CBUUID)] = (0...4).map { i in
        (
            receive: CBUUID(string: "6a4e281\(i)-667b-11e3-949a-0800200c9a66"),
            send: CBUUID(string: "6a4e282\(i)-667b-11e3-949a-0800200c9a66")
        )
    }

    static let clientConfig = CBUUID(string: "00002902-0000-1000-8000-00805f9b34fb")

    /// Garmin's company id in the Bluetooth list of company ids (0x0087).
    static let garminCompanyId: Int = 0x0087
}
