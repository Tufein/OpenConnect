# Syncing a Garmin watch over Bluetooth

Since v0.6.0 the Android app can pull the files from a Garmin watch **over Bluetooth**, with no cable, no Garmin
account and no Garmin Connect app. It speaks Garmin's own Bluetooth protocol, ported from
[Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge). Because Gadgetbridge is AGPL-3.0, OpenConnect is
AGPL-3.0 from this version on (see [NOTICE](../NOTICE)).

> **Not yet tried on a real watch.** It was written with the fenix 8 in mind and checked against real bytes that
> Gadgetbridge recorded from an Instinct 2S, and against a simulated watch in the tests. The first real sync, on any
> model, may well fail; the error text in the app says at which step.

**Any Garmin family.** From v1.0.0-rc.2 the search recognises every Garmin watch, golf watch and bike computer, by the
product number in the advertisement and by name (heart rate straps, lights and scales are left out). A model that is not
on the list Gadgetbridge supports, or that needs Garmin's newer sync protocol, carries a note in the list. What is
recognised and why: [GARMIN_DEVICES.md](GARMIN_DEVICES.md).

**Notifications.** From v1.0.0-rc.3 the same connection can also show your phone's notifications on the watch; see
[NOTIFICATIONS.md](NOTIFICATIONS.md). The watch has room for one phone: while that is switched on, a sync reads through the
open connection, and the Garmin Connect app cannot connect to the same watch.

## How to use it

1. On the watch: *Settings, Connectivity, Phone, Pair phone*.
2. In the app: *Watch, Sync a Garmin watch over Bluetooth, Find watch*. Allow the Bluetooth permission.
3. Tap your watch. Android asks to pair; accept on the phone and on the watch.
4. The app connects, does the handshake, lists the files on the watch and downloads the new ones. Next time a single
   *Sync <your watch>* button is enough; the watch is remembered until you tap *Forget this watch*.

## What is downloaded

| Watch file | Type | Goes to |
|------------|------|---------|
| Activities | 128/4 | Activities, like an imported FIT file |
| Monitoring | 128/32 | Steps, calories, heart rate, stress, Body Battery |
| Sleep | 128/49 | Sleep stages, overnight HRV |
| Health snapshots (HSA) | 128/70 | Heart rate, stress, SpO2, respiration |

Files that were already read are skipped, so a second sync downloads only what is new. The same FIT reader as the USB
route handles them.

## Next to the Garmin Connect app

Can both apps sync the watch over Bluetooth at the same time? **No.** A Garmin watch keeps one phone connection, and
on Android only one app can hold it. Gadgetbridge has the same limit. What does work together:

| Setup | Garmin Connect | OpenConnect gets its data from |
|-------|----------------|--------------------------------|
| **Garmin Connect stays the watch's app** (recommended if you want both) | Syncs as always | Your **Garmin account** (*Garmin account* screen, your own key; also in the background), or a USB cable or folder of FIT files |
| OpenConnect is the watch's app | Stops syncing until you pair it again | Bluetooth, straight from the watch |

Since v0.7.0 a run that arrives by more than one route (watch file and Garmin account) is recognised by its start time
and stored once, in whichever order they arrive.

## How it works in the code

All protocol code is plain Kotlin in `android/core/.../core/watch/ble/`, tested on the computer without Android:

| File | What it does |
|------|--------------|
| `Framing.kt` | Garmin's CRC-16 and COBS framing (every message is wrapped so a zero byte marks its end). |
| `MultiLink.kt` | The "multi-link" service `6a4e2800-…`: handle registration on handle 0, and **MLR**, a small TCP-like layer with sequence numbers, acknowledgements and resends. |
| `Gfdi.kt` | GFDI messages (`[length][type][payload][crc]`): device information, configuration, system events, the file directory and file transfer. Since v1.63.0 also DEVICE_SETTINGS (5026): a count, then per setting its index in Gadgetbridge's `GarminDeviceSetting` order, a length of one and the value. |
| `GarminBleSession.kt` | The conversation: close old handles, register GFDI, answer the watch's hello and configuration, then list, download and finish. Since v1.62.0 `tellTimeChanged` sends the system event TIME_UPDATED (as Gadgetbridge's `onSetTime`), after which the watch asks for the time again; each answer is logged with its offset from UTC. Since v1.63.0 the end of the handshake (after SYNC_READY) tells the watch the phone's settings as Gadgetbridge does: auto upload (the switch *Sync when the watch asks*), weather (on when the session has a weather source) and no weather alerts; `changeAutoUpload` tells an open connection again. |
| `GarminBleWatchSource.kt` | Makes the watch look like a folder of FIT files to the existing sync. |
| `GarminWeather.kt` | Weather for the watch's weather widget as FIT records (`weather_conditions`, message 128): one definition, then the records in pieces that fit the watch's packet (v1.51.0). |
| `GarminWeatherHttp.kt` | The same weather as the JSON of Garmin's weather server, for newer watches that ask with a web address inside a protobuf question; also Garmin's binary JSON and the data-transfer service (v1.51.0). |
| `ProtoWire.kt` | The little of Protocol Buffers' wire format those questions need. |
| `GarminFindWatch.kt` | *Find my watch*: the protobuf question that makes the watch ring (`find_my_watch_service`, `find_request` with a timeout) or stop, and how the watch's answers are read (v1.53.0). |
| `GarminUpload.kt` | A file from the phone to the watch (v1.54.0): `CREATE_FILE`, `UPLOAD_REQUEST` and `FILE_TRANSFER_DATA` pieces under the watch's packet limit with a running CRC, and how the watch's three answers and their statuses are read; `GarminBleSession.upload` runs the conversation. Used for courses (v1.54.0) and workouts (v1.55.0). |
| `GarminInstalledApps.kt` | *Connect IQ apps on the watch* (v1.60.0): the protobuf question for every installed app (`connect_iq_installed_apps_service`, `get_installed_apps_request` with `app_type: ALL`) and how the answer is read (free space, free slots, and per app its kind, name, version, size, favourite, switched off, and whether it has a file, which tells a Connect IQ app from the watch's own); `ChunkJoiner` puts an answer that comes in several chunks back together. Only reading. |
| `GarminSyncRequest.kt` | *Sync when the watch asks* (v1.61.0): the watch's SYNCHRONIZATION message (GFDI 5037), read as Gadgetbridge reads it: a type (manual, automatic, other), the size of a bit mask (4 or 8 bytes) and the mask, little endian, one bit per kind of file the watch has something new of. Worth a sync when the person chose *Sync* on the watch or the mask names workouts (3), activities (5), an activity summary (21) or sleep (26). The session still answers with an ACK first, then hands the request to `onSyncWanted`, holding the latest one until somebody listens. |

The Android side (`app/.../watch/AndroidGarminBleLink.kt`) does the scanning, pairing (bonding), GATT connection, MTU
request and notifications, and pushes bytes in and out of the session.

## Limits

- Not tested on real hardware yet.
- A watch is paired with one phone app at a time. **Garmin Connect on the same phone will likely stop syncing** while
  OpenConnect is paired, and the other way around.
- Files are not marked as archived on the watch, so Garmin Connect would still see them as new.
- Only the classic file sync is built, which is what Gadgetbridge uses for most watches. The newer protobuf file sync (which Gadgetbridge switches on for
  the Venu 4, Venu X1 and Cirqa Smart Band),
  Bluetooth Classic (RFCOMM), GPS updates and settings are not. Notifications, music and weather are built later and have their own switches on the Watch screen.
- The background sync job uses Bluetooth for the remembered watch only, about every three hours; since
  v2.4.0 it can also sync when the watch appears nearby, if you pair it under the background switch
  (see *Background sync* below). A manual sync is still *Sync* on the Watch screen.

## Background sync

Two triggers, one sync. The switch *Look for the watch in the background* schedules a WorkManager job
(`garmin-ble-sync`, about every three hours, battery not low) that opens only the remembered bonded address;
it never scans and never pairs. Since v2.4.0 (B3, provisional) the same switch has a separate opt-in row
under it, *Pair for background sync*, which pairs the remembered watch with Android's CompanionDeviceManager
(Android 13 or newer; older phones keep only the three-hour job). When the watch appears nearby, Android
binds `GarminCompanionService`, which runs one background sync and stops; no foreground service, no scan,
no re-bonding. Both triggers go through the one background sync in `WatchController`, guarded by the atomic
claim from v2.2.0, so a second sync cannot start while one runs and the watch's own automatic sync shares
the cooldown. Switching the background off, forgetting the watch or switching watches removes the pairing;
the three-hour job keeps running as the fallback either way. What it does *not* do: no new network
connection, no location (the system scans on the app's behalf), and no new permission the app does not
already declare for Bluetooth. Whether Garmin Connect is still installed on the phone is not known here;
a watch pairs with one phone app at a time, so the trial (T18) must say whether it still syncs.
