// Cercis iOS-concept — Garmin multi-link UUID's voor de BLE-diagnostiek.
// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
//
// Alleen wat de diagnostieklaag nodig heeft: de service-UUID als
// scanfilter en Garmin's bedrijfs-id (0x0087) om de advertisement-data
// te herkennen. Dat is exact de waarde uit
// `ios/Spike/CercisSpike/MultiLink.swift` en `android/core/.../MultiLink.kt`.
//
// De characteristic-paren (`6a4e281X`/`6a4e282X`) en het client-config-
// descriptor staan bewust níet hier: deze laag ontdekt geen kenmerken,
// zet geen notificaties aan en stuurt geen bytes. Dat hoort bij de
// latere sync-slice, niet bij "scan/verbind/log".

import CoreBluetooth
import Foundation

enum MultiLink {
    static let service = CBUUID(string: "6a4e2800-667b-11e3-949a-0800200c9a66")

    /// Garmin's company id in de Bluetooth-lijst van company ids (0x0087).
    static let garminCompanyId: Int = 0x0087
}
