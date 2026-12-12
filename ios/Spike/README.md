# Cercis iOS Phase 0 spike

A throwaway CoreBluetooth logger. Its only job is to answer one question:

> Can an iPhone talk to a Garmin Fenix 8 over Bluetooth Low Energy at all?

iOS has no `createBond()`. Pairing is implicit on the first encrypted access, and
a Garmin watch may refuse a central that is not Garmin Connect. This spike does
**not** prove that: it proves the radio path (scan, connect, discover, notify).
The Garmin handshake itself is validated later, in the KMP slice (Phase 0 step 4
of the plan).

Nothing in this folder is product code. It has no dependencies, does not touch
`android/`, and may be deleted the moment Phase 0 has its answer.

## What it does

1. Scans with the MultiLink service filter `6a4e2800-667b-11e3-949a-0800200c9a66`
   and logs every advertisement (service list, local name, manufacturer data with
   Garmin's company id `0x0087` and the product number, RSSI).
2. Connects to the watch and logs every service and characteristic it finds.
3. Logs which of the five MultiLink characteristic pairs
   (`6a4e281<i>` receive / `6a4e282<i>` send) the watch actually offers.
4. Turns notifications on with `setNotifyValue(true, for:)`, which is how iOS
   does it (CoreBluetooth writes the Client Characteristic Configuration
   descriptor `00002902-...` itself); the descriptor is logged too, and the log
   says whether notifications really went on. Every notification packet is
   logged in hex.
5. Logs **every** CoreBluetooth error with its domain and numeric code, and
   every disconnect, with a note when the error belongs to the
   pairing/encryption class (CBATTError `insufficientAuthentication` /
   `insufficientEncryption`, or CBError `peerRemovedPairingInformation`).
   The two domains have separate code tables — the log names both.
6. Writes all of it to a file `spike-<timestamp>.log` in the app's Documents
   folder, and to the Xcode console.

It never sends a Garmin protocol byte. That is deliberate: the handshake is
validated in Kotlin over a real pipe, not in a throwaway sketch.

## Files

| File | What it is |
| --- | --- |
| `CercisSpike/ContentView.swift` | The app entry point (`@main`) and the screen. |
| `CercisSpike/GarminSpike.swift` | The CoreBluetooth delegate: scan, connect, discover, notify, error log. |
| `CercisSpike/MultiLink.swift` | The UUIDs of Garmin's multi-link service and its characteristic pairs. |
| `CercisSpike/Log.swift` | The append-only log (console + file). |

## Xcode steps for the user

There is **no** `.xcodeproj` in this folder on purpose: a hand-written project
file cannot be validated here (no Xcode on this machine), and a broken one costs
more time than making it in Xcode in a minute. Do this instead.

### 1. Make the project

1. Open Xcode, choose **File > New > Project**.
2. Choose **iOS > App**, product name `CercisSpike`, interface **SwiftUI**,
   language **Swift**. Do not add tests yet; do not add "Use Core Data" or any
   other checkbox that is offered.
3. Set the **deployment target** to iOS 17.0 (Project > Build Settings >
   iOS Deployment Target), or pick the scheme's target and set it there.
4. Keep the interface as **SwiftUI** and delete the generated `ContentView.swift`
   and `CercisSpikeApp.swift` — they are replaced by the files below.

### 2. Add the files

5. In the Xcode project navigator, right-click the `CercisSpike` group and choose
   **Add Files to "CercisSpike"…**.
6. Choose `ios/Spike/CercisSpike/` and select **all four** `.swift` files
   (`ContentView.swift`, `GarminSpike.swift`, `MultiLink.swift`, `Log.swift`).
   Check **Copy items if needed** off if the files were added to the group
   directly; the group must show the files with the same names as on disk.
7. Make sure the `CercisSpike` target's **Compile Sources** build phase
   (Build Phases) lists all four files. If the file names are greyed out, they
   are not a member of the target: use *Build Phases > Compile Sources > +*.

### 3. The Bluetooth permission string

8. Open `CercisSpike > TARGETS > CercisSpike > Info` (the tab is called *Info*
   in older Xcode versions; it is the tab with *General*, *Signing &
   Capabilities*, *Resources* next to it).
9. Add a new row named **exactly** `NSBluetoothAlwaysUsageDescription` (no
   leading `NS` mistakes, exact spelling).
10. Its value must be a sentence that says why. For the spike:
    `Cercis spike connects to your Garmin watch to test the Bluetooth link.`
    iOS shows this text in the permission prompt; an empty string makes the app
    crash on first use.

### 4. Signing

11. **Signing & Capabilities > Team**: choose your own Apple ID
    (Xcode > Settings > Accounts > + > Apple ID if it is not there yet). A free
    personal team is enough for the spike.
12. **Signing & Capabilities > Bundle Identifier**: set something unique that
    belongs to you, for example `nl.tufein.cercis.spike`. Xcode will refuse the
    default (`com.example.CercisSpike`) only if someone else already holds it.
13. Leave **Automatically manage signing** on.

### 5. Background Modes (this is a question the plan wants answered)

14. In **Signing & Capabilities**, click **+ Capability** and choose
    **Background Modes**.
15. Tick **Bluetooth Central** (and, if the list offers it,
    **Bluetooth Peripheral** — only the central one matters here).
16. Watch what Xcode does. With a free personal team the capability is usually
    accepted but the app is **not** allowed to run in the background for real:
    the provisioning profile of a free team has no background-mode entitlement.
    If Xcode refuses the capability, note that and stop: v1 then has to be
    foreground-only. Either way, write down what happened; the plan lists this
    as assumption 1.

### 6. Run it on the iPhone

17. Plug the iPhone into the Mac with a cable and unlock it. Trust the Mac
    (tap *Trust* on the phone). Xcode shows the device in the run destination
    selector at the top.
18. Pick the iPhone as the destination and press **Run** (or ⌘R).
19. The first time, Xcode asks for a **Developer Disk** / *"Waiting for the device
    to be unlocked"*; unlock the iPhone and accept the trust prompt.
20. On the iPhone, the app asks for **Bluetooth** permission. Tap **Allow**.
    The prompt is the system one; it only appears when the app first touches
    CoreBluetooth.
21. Put the watch within a metre, awake, and press **Scan for the watch** in
    the app. If nothing shows up after a minute, press **Scan without a
    filter** as well — iOS hides the device name when a scan has a filter, so
    the unfiltered scan tells us whether the watch advertises Garmin's
    multi-link service at all.

### 7. Getting the log back

22. The log file is `spike-<timestamp>.log` in the app's **Documents** folder.
    On the iPhone: *Files* app > *On My iPhone* > **CercisSpike** > the `.log`
    file > share > *Mail* or *Messages* to yourself. (Enable *On My iPhone*
    under *Settings > Apps > Files > Show On My iPhone* if the folder is not
    listed.)
23. The same lines are in the Xcode console: **View > Debug Area > Activate
    Console**, or *Window > Devices and Simulators*. The console text is the
    easiest thing to paste into a message.

## What to write down while testing

- The watch's **software version** (watch: Settings > System > About > Software
  version; the plan expects 24.20 on the Fenix 8) and the **protocol version**
  that the log shows after the handshake (later, in the KMP slice).
- Whether the **Android phone is still paired** to the watch, and whether it was
  removed first.
- Every CoreBluetooth error with its **domain and code number** (`CBError` and `CBATTError` have separate tables).
- Whether the watch showed a **pairing prompt** (a code, a name, "Pair?"), and
  what was on it.
- Which MultiLink characteristic pairs were found.
- The number of bytes per write (`at most N bytes per write with a response`).
- Whether the Background Modes capability was accepted.

The full protocol for the test is in `docs/IOS-PHASE0.md`, section
*Proefprotocol*.

## Troubleshooting

| Symptom | What it means |
| --- | --- |
| "This device has no Bluetooth Low Energy" | The run target is the simulator. Choose the real iPhone as the destination. |
| No permission prompt, app hangs on "unknown" state | The permission string is missing or misspelled; check step 3. |
| Scan finds nothing | The watch is asleep, or Bluetooth is off on the watch, or the watch does not advertise the MultiLink service when idle. Wake the watch and try again; the plan's phone-initiated route starts from the watch's *Settings > Phone > Pair Phone*. |
| `CBATTError code 5` (`insufficientAuthentication`), `17` (`insufficientEncryption`) or `10` (`insufficientEncryptionKeySize`), or CBError `peerRemovedPairingInformation` | The watch refused the central, or there is no (valid) pairing yet. Record the code and try the other route. |
| `CBATTError code 15` (`operationNotSupported`) | This operation is not supported by the characteristic. Record it and stop; the logs go back to the planner. |
| `peerRemovedPairingInformation` | The watch has wiped the pairing with the iPhone — usually because the Android phone took the pairing over. |
| The log says `notifications on … are now off` | CoreBluetooth could not switch the notifications on. That is a finding about the link: the characteristic may not have the notify property. |
| The app is signed out after 7 days | That is the free personal team. Reinstall from Xcode. |
