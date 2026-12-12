# Cercis for Android

A standalone Android app (`android/`). It needs **no server**: storage, FIT/GPX/TCX handling, the
dashboard and the reports all run on the phone, and your data stays in the app's private storage.
The Python server from v0.1.0 is unchanged and stays available for people who prefer to self-host.

![Cercis on Android](img/v050-home.png)

*These images are rendered on a computer by the app's own UI tests (Robolectric), not captured on a
phone, so fonts and spacing on a real device can differ slightly.*

## What the app does (v0.5.0)

| Screen | Contents |
|--------|----------|
| **Home** | A greeting, your level and a **sync status pill** ("Synced 5 min ago"); the **charge of the watch and the Oura Ring** with when each last reported (since v1.8.1); since v1.13.8 a **live heart-rate card** with start/scan/source choice, bpm, min/avg/max, duration, stop and save, or a quiet start link when nothing runs (on by default, switch under Appearance → Front page); since v1.13.9 the recording starts by itself when the app opens, using the remembered sensor or the first one found, and keeps running when you switch tabs; a **readiness** ring; today's steps ring with distance, floors, calories and intensity minutes; resting heart rate, Body Battery, stress and sleep tiles with 7-day lines; last 7 days; 30-day steps chart; recent activities. Pull down to sync. Since v1.8.2 every section folds under its title, cards without a title get their own arrow, and the three bottom buttons to Garmin, Watch and Coach are gone |
| **Activities** | List with **search** (name, sport, date) and **sorting**, a sport filter and an import button; since v1.5.0 an **Add** button that opens a form for a workout no device recorded (sport, date, minutes, kilometres, average heart rate; saved with source `manual`); detail with route map, heart-rate and elevation charts, kilometre splits, AI report, export as FIT, GPX or TCX, delete |
| **Health** | Four ring scores for readiness, sleep, Body Battery and stress, with the HRV status, the night’s sleep stages and a Body card (weight, optional body fat) and since v1.41.0 a Blood pressure card (typed in or from Health Connect, with the ESC 2024 categories); below them one trend chart at a time, picked with tabs: steps, sleep, resting heart rate, Body Battery, HRV, blood oxygen and respiration. A Water card logs today’s total |
| **Insights** | **Week** (totals, AI report, personal records), **Day** (one day against your own last four weeks, from the watch or the ring, chosen in dropdowns), **Trophies** (17 trophies and a level), **Coach** (chat about your numbers) and since v1.9.3 **Year** (twelve months of steps, sleep, resting heart rate and trainings with the same honest "no data" rules), and **Plan** with the race goal, the week plan and since v1.6.0 **Your own workouts** (a builder that turns name, repeats, fast/rest, warm-up and cool-down into a FIT workout for the watch; since v1.8.0 the fast repeat can also be a **distance with a pace range** and a saved workout can be edited). See [INSIGHTS.md](INSIGHTS.md) and [AI.md](AI.md) |
| **Watch** | Read a Garmin watch over a USB cable or a folder of watch files (activities, steps, sleep, heart rate, stress, Body Battery, SpO2, HRV, ...) and follow live heart rate over Bluetooth, which reconnects by itself. Since v1.13.6 the live card also reads the watch's own heart rate over its Bluetooth connection, without `Broadcast Heart Rate`; since v1.13.7 that service is requested only after the watch has sent its configuration, because a Fenix 8 ignores the earlier request. Since v1.13.8 the same live session has a card on Home (start, source choice, bpm, min/avg/max, duration, stop and save; on by default, switch under Appearance → Front page); since v1.13.9 it starts by itself when the app opens and keeps running when you switch tabs. That service has no beat-to-beat intervals, so HRV stays empty for this source. Since v1.8.0 a **battery card** shows the charge of the watch (asked over Bluetooth) and of the Oura Ring (from your Oura account) with when each last reported; since v1.8.1 the same card sits high on Home, and since v1.13.5 the watch's own later charge reports are accepted too. See [WATCH.md](WATCH.md) |
| **Garmin account** | Paste your personal Garmin key and pull steps, heart rate, stress, Body Battery, sleep, HRV and activities (with their original FIT files) from your Garmin account; syncs by itself too. See [GARMIN.md](GARMIN.md) |
| **Settings** | **App language** (phone, English, Nederlands, Deutsch or Français, since v1.11.0; separate from report language), theme (follow phone, dark, light), import files, load or delete all data, **CSV export**, who writes the reports and the coach (automatic, offline, Claude, Gemini), report language, a key and model per provider, **Health Connect** (send, read, and since v1.2.0 fill missing days in the background), **front page** (which metric card and which cards show, since v1.9.2), an **updater** that checks GitHub, verifies the APK's SHA-256 and installs it (**GitHub build only**; the store build hides it), and **What leaves your phone** (one page per privacy subject, since v1.12.0) |

The look is editorial by default (see [DESIGN.md](DESIGN.md)): a calm page with Instrument Serif display type, IBM Plex Sans running text, very large rounded cards, hairline borders and a floating tab bar with smooth line icons. Olive, the default, is warm cream with deep olive in light mode and warm charcoal-green with soft sage in dark mode. The colour choice is deliberately small: Olive, Sand, Forest, Graphite, High contrast and the phone's Wallpaper, grouped as Calm, Neutral and Phone; an old saved key that is no theme any more opens as Olive. The sporty Sleek style is compact Plex Sans with rectangular controls; the original Handheld console look is still available as Retro (with its pixel icons and letters), as is a formal Classic style. All six themes work in every style; the first start offers a choice of style and theme with a live preview, and *Settings → Appearance* shows that same preview above the choices. The front page is yours: the card under the battery shows calories, steps, resting heart rate, stress, sleep, readiness or activity, and *Settings → Appearance → Front page* also switches the battery card, the journal and *Last 7 days* on or off. The five orbs, the photo header, the serif readiness and sleep cards and the journal check-in stay; the day's key numbers stay open, while the 7-day lines, the month chart and the recent-activity list fold away on Home. Health shows one chart at a time in tabs under the scores, and Insights keeps six everyday tabs with the rest behind *More*. The home-screen widget and the start-up background follow the chosen palette, and since v1.7.0 the widget comes in three sizes — a small cell with readiness and steps, the usual card with the weekly goal, and a large card that adds last night's sleep and the resting heart rate — redrawing itself when you resize it. The launcher icon is one of eight smooth vector variants (six hearts with a pulse and a rounded star and stopwatch), each in a calm palette and with a themed single-colour version for Android 13 and later. Since v1.9.1 *Settings → Appearance* also sets the signal colours (soft or clear), the ring weight (thin or bold) and the front-page light (following the hour or fixed); the choice applies across the whole app, including the Oura tab.

### Where the data comes from

1. **Demo data**: about 45 days of Garmin-like activities, sleep and daily health, generated on the phone.
2. **File import**: pick FIT, GPX or TCX files from the phone, or share or open a file with Cercis.
   Importing the same file again does not create a duplicate (the activity id is derived from the content).
   **Archives (v1.3.0):** the same button takes a whole ZIP (also a ZIP inside a ZIP) or a gzip file, so Garmin Connect's
   export, Strava's archive and Cercis's own *Export everything* go in as they are. The archive is streamed
   (`core/ArchiveImport.kt`), an activity that is already there (same id, or another activity starting within 90
   seconds) is never overwritten, files that are not activities are skipped and counted, and Settings shows the report.
   Since v1.4.0 the names in Strava's `activities.csv` and Garmin's `summarizedActivities.json` are applied, and the report can be
   copied (counts, file name patterns and key names of the JSON files that are not read; never values or addresses).
   Steps, limits and what is not verified: **[MIGRATING.md](MIGRATING.md)**.
3. **A Garmin watch, directly** (new in v0.3.0): USB cable for everything the watch stores, Bluetooth for live
   heart rate. No server and no Garmin account. How it works and what is not tested yet: **[WATCH.md](WATCH.md)**.
4. **Your Garmin account** (new in v0.4.0): with a personal key that you make yourself, no server in between. **[GARMIN.md](GARMIN.md)**.
5. **Health Connect**: steps, sleep and (since v1.2.0) weight from the phone, filled by Garmin Connect, Oura or
   another app. The app can also send activities back, and since v1.2.0 fill missing days, nights and weights itself in
   the background. Card under *Settings → Health Connect*.

### AI reports, the coach and privacy

- By default reports are written **offline by rules**; nothing leaves the phone, and the coach is not available.
- With your own **Claude** or **Gemini** key (Settings), reports and the coach are written by that AI. The request
  carries a short JSON summary of the numbers and the activity names, **never the GPS track**. Keys are kept in
  the app's own AES-256-GCM vault on the Android Keystore (since v1.70.0; the old `EncryptedSharedPreferences` is only
  a migration fallback), only ever entered in the app, sent only to their own provider and
  never in a web address. If secure storage is unavailable a key is not stored at all. Details: **[AI.md](AI.md)**.
- Permissions: `INTERNET` is used for Garmin and for the AI calls. The Bluetooth permissions (Android 12 and newer: scan,
  flagged as not used for location, and connect) are only used for the live heart rate sensor, and USB access is asked by
  Android when you plug a watch in. Since v0.5.0 the background sync adds four permissions through WorkManager:
  `ACCESS_NETWORK_STATE` and `WAKE_LOCK` (to run when there is a connection), `RECEIVE_BOOT_COMPLETED` (to schedule
  again after a restart) and `FOREGROUND_SERVICE` (declared by the library, not used by the app). Backups and device
  transfer are off (`allowBackup=false` plus data-extraction rules that exclude everything).
- `READ_CALENDAR` (since v1.42.0) is asked only when you switch on *Calendar on the watch* on the Watch screen. When the
  connected Garmin watch asks for the calendar, `watch/AndroidCalendarReader.kt` reads today's and tomorrow's occurrences
  (title, place, start, end, all day) from visible calendars, leaving out declined ones, and `core/watch/ble/GarminCalendar.kt`
  answers the watch in one protobuf chunk. Nothing is stored. Refuse it and the watch gets an empty calendar, as before.
- *Music controls on the watch* (since v1.45.0, off by default) asks no permission. `watch/AndroidPhoneMusic.kt` turns
  the watch's buttons into media keys (`AudioManager.dispatchMediaKeyEvent`) and the media volume; when notification
  access is already given it uses the playing app's media session instead (`MediaSessionManager.getActiveSessions` with
  the notification listener) and passes title, artist, album, length, playing or paused and the position to
  `core/watch/ble/GarminMusic.kt`, which sends the watch only what changed. Nothing is stored.
- *Routes to the watch over Bluetooth* (since v1.54.0) are a second button next to the USB one on the route card and on an
  activity's detail screen, there only while the app remembers a Garmin watch. Tapping it asks for Bluetooth permission when
  needed (`ui/BluetoothGate.kt`), then `AppViewModel.sendRouteOverBluetooth` turns the route into a FIT course
  (`Courses.file`) and `WatchController.sendFiles` puts it on the watch through `GarminBleLink.upload`, over the
  notification connection when one is open and otherwise a connection of its own that is let go afterwards. One send at
  a time, and none during a sync or a find-my-watch round: the watch has room for one phone. The route goes to the
  watch and nowhere else; the log says size, percentage and outcome, never what is in the file.
- *Workouts over Bluetooth* (since v1.55.0) are a second button on the work-outs card of the Plan tab, next to the USB one, there only
  while the app remembers a Garmin watch. `AppViewModel.workoutFilesToSend` picks the files (the planned runs of the next seven days and
  the work-outs made in the app) for both ways; `sendPlanOverBluetooth` puts them on the watch through `WatchController.sendFiles` as
  workout files, all over one connection with one progress bar. The USB way skips files already on the watch; the Bluetooth way
  leaves that to the watch. A batch that stops half way says why and how many had arrived. Nothing is stored and nothing leaves the
  phone but the files to the watch.
- *Find my watch* (since v1.53.0) is a button on the Watch card for the remembered watch; it needs no switch and no
  permission beyond Bluetooth. `WatchController.findMyWatch` asks through `GarminBleLink.findWatch`, which uses the
  notification connection when one is open and otherwise opens one of its own, and `core/watch/ble/GarminFindWatch.kt`
  builds the question. The card says *asking*, *ringing* or why it did not work; the connection is let go afterwards.
  Nothing is stored and nothing leaves the phone but the command to the watch.
- *Weather on the watch* (since v1.51.0, off by default) asks no permission: the watch names the place it wants weather
  for, in its own question. The phone looks that place up at Open-Meteo (`core/weather/OpenMeteo.kt`, no account, no key,
  the place rounded to two decimals, at most one request per place per ten minutes) and answers the watch in the way
  it asked, as FIT records (`core/watch/ble/GarminWeather.kt`) or as the JSON of Garmin's weather server
  (`core/watch/ble/GarminWeatherHttp.kt`). The last weather sent (temperature, sky, time) is the only thing stored.
- *Place for the weather* (since v1.56.0) sits under that switch. A watch without a position fix asks for weather without
  naming a place; with a place chosen here the phone answers anyway. The person types a name, `core/weather/PlaceSearch.kt`
  asks Open-Meteo's search for it (only the name, at most 80 characters, and the app language go out; at most five answers
  come back and each is cut, checked and rounded to two decimals), and the answer they pick is stored by `SettingsStore`
  as a name, a region and a position in hundredths of a degree (`weather_place_*`) until they forget it.
  `GarminBleSession.weatherPlace` is read at every question and used only when the watch names no valid place, in the FIT
  path and in the web path; the place itself is never logged. Nothing is chosen by default, and without a choice the
  behaviour is that of v1.55.0.
- *Live steps* (since v1.57.0, off by default) asks no permission and sends nothing anywhere. When it is on and the
  connection to the watch is open, `GarminBleSession` asks the watch for Garmin's real-time steps service (multi-link
  service 7, registered once the handshake is done, like the heart-rate service) and the watch sends the steps counted
  today and the day's goal by itself each time they change (`core/watch/ble/GarminLiveSteps.kt` reads the packet). The last
  count is a plain field of `SettingsStore.garminBle`, so it lives in memory only and never reaches the settings file or the
  database; the Watch card shows it with the time it was heard. Like music and weather, the switch takes effect at the next
  connection, and switching it off forgets the count at once.
- *More live values* (since v1.58.0, off by default, apart from *Live steps*) works the same way for four more services
  of the same multi-link link: calories (8: total and active, two unsigned 32-bit numbers), floors (9: climbed, descended
  and the climbing goal, three unsigned 16-bit numbers), Body Battery (20: one byte, 127 means not known) and breathing (21:
  one signed byte, below zero means not known). `core/watch/ble/GarminLiveStats.kt` reads the packets as Gadgetbridge does and
  drops what no body can have; `GarminBleSession` registers each service once the handshake is done and only when the app
  asks, and a refusal of one service costs nothing for the others. The newest of each value (`LiveStats`, each with its own
  time) is a plain field of `SettingsStore.garminBle`: memory only, forgotten at once when the switch goes off.
- The *Watch check* card (since v1.59.0, folded until opened) says per watch feature whether the connected watch really
  took part: `core/watch/ble/WatchFeatureCheck.kt` reads each line the Bluetooth side writes to the forwarding trail (the
  trail hands every line to `watch/WatchCheck.kt` through `ForwardTrail.onLine`) and maps the few that matter to a feature
  and a state (asked, works, refused, went wrong); everything else is ignored. A new question does not hide a feature that
  already worked. `GarminBleSession` logs `real-time <name>: the first reading arrived` once per live service and
  connection, without the value, so a live service can count as working. Only the states, their times and the watch's
  introduction line are kept, in memory; *Copy the check* puts them on the clipboard as English text with fixed keys.
- The *Connect IQ apps on the watch* card (since v1.60.0, folded until opened) asks the current watch which Connect IQ
  apps it holds, the way Garmin Connect lists them under the device: `core/watch/ble/GarminInstalledApps.kt` sends
  `get_installed_apps_request { app_type: ALL }` in the Smart protobuf (service field 3) and reads the answer, which may come
  in several chunks (`ChunkJoiner`). It goes over the notification connection when there is one, or over a short connection
  of its own (log prefix `apps: `), and waits 20 seconds. `WatchController.listWatchApps` asks one question at a time under
  the same lock as sending files and *Find my watch*, keeps the list in memory with the time it came, and drops an answer
  for a watch that is no longer the current one. Apps without a file name are the watch's own (built-in) apps; they are
  counted and shown on request. Only reading: nothing is deleted, started, switched off or installed.
- *Sync when the watch asks* (since v1.61.0, on by default) syncs the current watch when it says it has something new,
  the way Garmin Connect fetches an activity as soon as it is saved. Only the notification connection is open long enough
  to hear it: `AndroidGarminBleLink` sets `GarminBleSession.onSyncWanted` once that connection is in `LiveWatchRegistry`,
  and the registry hands the request to `WatchController.watchAsksSync`. The controller waits 2 seconds so that requests
  close together make one sync, keeps at least 2 minutes between automatic syncs (doubled after each sync that found
  nothing new, up to an hour; *Sync* chosen on the watch does not wait), runs the same sync as the button over the open
  connection, tries once more after a minute when the connection is busy, and writes `auto sync: ...` lines to the
  forwarding trail, where the watch check reads them. The card keeps only when the watch last asked and what came of it.
- The watch keeps the phone's time and time zone (since v1.62.0): `OpenConnectApp` registers a receiver for
  `ACTION_TIME_CHANGED` and `ACTION_TIMEZONE_CHANGED` (not exported) that acts only once the container exists, and
  `watch/WatchClock.kt` tells the watch over the open notification connection (`LiveWatchRegistry.current()`) two seconds
  after a change, and each time that connection comes up (`LiveWatchRegistry.onPublished`). The session sends
  TIME_UPDATED; the watch asks for the time and gets the zone the phone has at that moment.
- The watch hears the phone's settings (since v1.63.0): each Bluetooth session gets `autoUpload` from the switch
  `ble_auto_sync` and sends DEVICE_SETTINGS at the end of the handshake; switching it calls
  `WatchController.onAutoSyncChanged`, and the container tells the open notification connection
  (`LiveWatchRegistry.Live.changeAutoUpload`), or writes a line to the forwarding trail when it could not.
- The Zones tab offers the watch's maximum heart rate (since v1.64.0): `WatchSyncService` reads the heart-rate settings
  of each activity file it reads (`WatchHeartProfiles.read`: `zones_target`, `user_profile`, the session's
  `time_in_zone`), `WatchController.onHeartProfile` hands the newest to the container, `SettingsStore.keepWatchHeartProfile`
  keeps it only when it is newer, and *Use … bpm* (`ZonesAction.UseWatch`) is the only way it becomes `maxHr`.
- An activity shows the watch's Training Effect (since v1.65.0): `Fit.kt` reads session fields 24, 137, 168, 192 and
  193 into `Activity.aerobicEffect`, `anaerobicEffect`, `trainingLoad`, `feel` and `perceivedEffort` (`TrainingEffects`
  checks each range), and schema 11 keeps them in five columns of `activities` and `trash` (`te_aerobic`,
  `te_anaerobic`, `te_load`, `effort`, `feel`); the upgrade adds only the columns that are missing. `TrainingEffectCard` shows them in Garmin's words.
- A strength workout lists its sets (since v1.66.0): `Fit.kt` reads the FIT `set` messages (225) into `Activity.sets`
  (`StrengthSets.fromFit`, at most 500), schema 12 keeps them as JSON in a `sets` column of `activities` and `trash`
  (read only for one activity, like the track), and `StrengthSetsCard` shows them with the totals.
- A pool swim lists its lengths (since v1.67.0): `Fit.kt` reads the FIT `length` messages (101) into `Activity.lengths`
  (`Swimming.fromFit`, at most 2000) and the session's pool length (field 44) into `Activity.poolLengthM`; schema 13 keeps
  them in the columns `lengths` (JSON, read only for one activity) and `pool_m` of `activities` and `trash`, and
  `SwimLengthsCard` shows them per interval between two rests, with SWOLF, strokes per length and pace per 100 m.
- An activity lists the watch's own laps (since v1.68.0): `Fit.kt` reads the FIT `lap` messages (19) into
  `Activity.laps` (`WatchLaps.fromFit`; one lap is the whole activity and is kept as none), schema 14 keeps them as JSON
  in a `laps` column of `activities` and `trash` (read only for one activity), and `WatchLapsCard` shows them under the
  splits, with the kind of step for a workout.
- An activity shows the watch's stats (since v1.69.0): `Fit.kt` reads the session's elapsed time, moving time, top speed,
  descent and temperature into `Activity.stats` (`ActivityStats.fromFit`), schema 15 keeps them as JSON in a `stats`
  column of `activities` and `trash` (read only for one activity), and `WatchStatsCard` shows them under the Training
  Effect.
- Health Connect is reached through the system service, never over the network: reading needs `health.READ_STEPS` and
  `health.READ_SLEEP`, weight is the optional `health.READ_WEIGHT` and blood pressure the optional `health.READ_BLOOD_PRESSURE` (since v1.41.0; refuse them and everything else still works), and
  sending activities needs the three write permissions; the optional `health.WRITE_HEART_RATE` (since v1.43.0) adds each
  activity's heart rate from its track, one reading per five seconds, at most 3000 per activity (`HeartRateSamples`). Since v1.2.0 a WorkManager job tops up missing days when you
  turn that on; it asks for no network and waits until the battery is not low.
- Text from imported files (activity names) only travels inside the data block of the prompt.

### About, source labels and diagnostics (v0.55.0)

- **Label per source.** `core/SourceLabels.kt` is the one list: every data source (17 of them) is either *Tested on a real
  device (date, version)* or *Experimental*. A test forces every source to have a label. A source only moves to tested with
  a real trial to point at, and a line in the register in [ROADMAP.md](ROADMAP.md) (section 7). The labels show under
  *Settings, Your devices*, on the first-start screen and on the About screen. As of v2.3.0, seven sources are tested: the
  Garmin account (2026-11-12, v0.4.0), Bluetooth sync and live heart rate (2026-11-28, v1.13.12), and workouts/routes to
  the watch, Health Connect, Oura and the key vault with app lock (2026-12-03, v2.0.0-rc.5). Everything else is
  *Experimental*; the honest current list is section 7 of the [roadmap](ROADMAP.md).
- **About and licences** (`ui/AboutScreen.kt`, a sub-screen of Settings): version, AGPL-3.0, link to the source, what has
  been tried on a real device, a short privacy note, **What leaves your phone** (an index and a detail page per source from
  `core/privacy/PrivacyRegister.kt`), every licence (`core/Licences.kt`; a test compares it with the libraries in the build
  files) and the Garmin disclaimer.
- **Share diagnostics** (`core/Diagnostics.kt`): a text with the app, Android and device versions, what is switched on, the
  stored counts, the label of every source and the last 20 sync lines. The dialog shows the exact text and only then
  offers Share. Keys, tokens, long hex or base64 strings, e-mail addresses and the query part of web addresses are
  removed; names, health values and routes are never put in. Tests feed it fake secrets in several shapes.
- The GitHub issue template *Hardware trial* asks for this report.

### Your data is safe (v0.56.0)

- **Schema migrations** are proved by `SchemaMigrationTest`: the database of every released schema (1 to 5) is rebuilt as
  that release made it, filled, and opened by the current code; nothing is lost, and the result has the same tables,
  columns and indexes as a fresh install. A last test fails when `SqliteRepository.VERSION` goes up without a new fixture.
  The only thing a migration ever deleted is the Oura Ring's workouts among the activities (schema 3).
- **Backup** (`core/Backup.kt`): the database (activities with tracks, daily, sleep, samples, the days of the Oura Ring,
  plus, since v0.56.0, `UserData`: the journal, shoes, training plan, race, maximum heart rate and
  weekly goals, which live outside the database. Restoring never deletes or overwrites: journal days are joined, shoes are
  added by id, and the plan, race, maximum heart rate and goals are only taken when this phone has none of its own. Keys,
  tokens and passwords are never in the file (a test lists the allowed top-level parts). A guard test fails when a table
  is added that is neither in the backup nor listed as left out with a reason.
- **Export everything** (`core/ExportAll.kt`): one ZIP with `daily.csv`, `activities.csv`, every activity as FIT (and GPX
  when it has a position), the backup file and a `README.txt`. The FIT and GPX files are written from what the app stored,
  because the watch's original files are not kept.
- **The updater** (GitHub build only) refuses a release without a checksum file, a download that does not match it, and
  an APK signed with another key than the installed app (`updates/ApkSigners.kt`).

### Accessible and bilingual (v0.57.0)

- **`AccessibilityAuditTest`** walks Home, Activities, Health, Insights, Settings, About and an activity, with demo data, in
  three set-ups (a normal phone, letters at 200 percent, a tablet width), scrolling each list, and fails on: a tappable
  thing with no label for a screen reader, a tappable thing under 48 by 48 dp, and text cut off at the bottom. It found and
  fixed: switches that had no label of their own (`SwitchRow` now makes the whole row one switch, with the words as its
  label), buttons and tiles under 48 dp, and an unlabelled text field.
- **Charts are read as words:** each chart's description is its name plus how many values it has and the lowest, highest
  and latest (`core/ChartSummary.kt`).
- **Wide screens:** the screens stop at a reading width of 640 dp in the middle, instead of stretching across a tablet.
- **`LanguageParityTest`:** every text exists in Dutch and English with the same placeholders, plurals and list lengths, and
  no long Dutch text is identical to the English one.
- Not done by a test: a real TalkBack run on a phone, reading order, and focus order (step T14 in PUBLIC_RELEASE.md).

## How it is built

```
android/
  core/   pure Kotlin/JVM, no Android dependency, JUnit tests
    Domain, Repository (+ in-memory and track codec), Stats, Demo
    formats/  FIT (encoder + decoder + CRC + generic reader), GPX, TCX, safe XML parsing
    watch/    watch FIT files -> readings, daily aggregation, sync, MTP folder logic, Bluetooth heart rate parser
    reports/  facts, prompts, template + Claude + Gemini providers, coach, cached ReportService
    Readiness, Achievements, ActivityQuery, Csv   (v0.5.0)
  app/    Jetpack Compose UI, SQLite storage, settings, view model
    ai/       AiController (keys and providers) and CoachController
    sync/     the WorkManager job that syncs Garmin in the background
    garmin/   the Garmin account controller and the sync status badge
    watch/    USB (MtpDevice) and Bluetooth (GATT) links, and the controller behind the Watch screen
```

- **Core ported from the server.** The Kotlin FIT, GPX and TCX exporters produce files that are
  byte-identical to the Python server's (checked against fixtures the server generated), and the Kotlin
  importer reads the server's files back to the same activity.
- **Storage.** SQLite. Tracks are stored compressed, one blob per activity, and list queries never load
  them. Since v0.3.0 (database version 2) there are also tables for the watch's readings and for the watch
  files that were already read; an update from v0.2.0 migrates in place and keeps your data.
- **Safe parsing.** XML with a DOCTYPE or ENTITY is refused (no XXE), FIT files are CRC-checked, and
  imports are capped at 25 MB per file.
- **Reports.** `ReportService` caches a report by a hash of the input facts, language, provider and
  model, so unchanged data is not regenerated or billed twice.

## Build it

Requirements: JDK 17 or newer and an Android SDK with **platform 37.1** (compileSdk 37.1, which Compose 1.13 asks for; targetSdk 36, minSdk 28). Set
`ANDROID_HOME`.

The app has two channels from one code base: `github` keeps the updater, the install permission and the FileProvider;
`store` leaves those out. Build and test each channel with its own task:

```bash
cd android
./gradlew :core:test                                                             # core unit tests
./gradlew :app:testGithubDebugUnitTest :app:testStoreDebugUnitTest               # app tests per channel
./gradlew :app:lintGithubDebug :app:lintStoreDebug                               # lint per channel
./gradlew :app:assembleGithubRelease :app:assembleStoreRelease                   # both release APKs
./gradlew :app:bundleStoreRelease                                                # store AAB for a store upload
```

Outputs (debug-signed unless `OPENCONNECT_KEYSTORE` is set):

- `app/build/outputs/apk/github/release/app-github-release.apk`
- `app/build/outputs/apk/store/release/app-store-release.apk`
- `app/build/outputs/bundle/storeRelease/app-store-release.aab`

CI runs the tests and lint for both channels and builds both APKs on every pull request. Debug builds run StrictMode (`StrictModeSetup` in `OpenConnectApp.onCreate`): disk and network work on the main thread is detected and logged to logcat (tag `StrictMode`) and reported to the listener installed there — deliberately logged rather than fatal for now, because building the container does one-time wiring I/O on the main thread, so a fatal penalty would crash a debug build at first start until the container is built off the main thread. The **release workflow builds
only the GitHub APK** (`:app:assembleGithubRelease`) and attaches it, signed with the release key, to the GitHub release
(`openconnect-vX.Y.Z.apk` with a `.sha256`). A separate **store workflow** builds the store AAB and APK, verifies that
they contain neither `REQUEST_INSTALL_PACKAGES` nor the FileProvider, and keeps them as CI artifacts. It publishes
nothing to Play or F-Droid, and the AAB is not part of a GitHub release.

## Install it (sideload)

1. Download `openconnect-vX.Y.Z.apk` from the [releases page](https://github.com/Tufein/OpenConnect/releases).
2. On the phone, allow installing from the browser or file manager when Android asks.
3. Open the APK. Needs Android 9 or newer (v0.52.0 raised the minimum from Android 8.0; a phone with Android 8 stays on v0.51.0). The app targets Android 16 (API 36). The store build is not available from Play or F-Droid yet.

### About the signing key

Android only installs an update over an existing app when both APKs are signed with the same key, so the
release key matters: lose it and everyone has to uninstall (losing their local data) before updating.
The key is **not in this repository**.

- The first release creates the key inside GitHub Actions (`android/scripts/signing-key.sh`), so nobody
  ever has to see or paste it. It is kept in a **private draft release** named "Signing key (private, never
  publish)". Draft releases and their assets are visible only to people with write access to the repository.
  Later releases reuse it, and `verify-apk-signer.sh` checks that every released APK really is signed with it.
- If the key is ever missing but an APK was released before, the release stops instead of silently making a
  new key (set `ALLOW_NEW_SIGNING_KEY=true` to accept that on purpose).
- **Back it up.** Open the draft release (Releases, then "Drafts"), download `openconnect-release.p12` and
  save it with the `password=` line from the release text somewhere safe. Never publish that draft.
- **Better home (recommended when convenient):** GitHub secrets. Add `OPENCONNECT_KEYSTORE_BASE64` (the
  `.p12` as base64) and `OPENCONNECT_KEYSTORE_PASSWORD`; the release workflow prefers them over the draft
  release. Then delete the draft. Alias is `openconnect` and the key password equals the store password.
- Local builds and pull-request CI have no release key and sign with the throw-away Android debug key. Those
  APKs are fine for trying out but are not releases, and cannot be updated by a release APK.
- Using another key, for example for a Play Store build: set `OPENCONNECT_KEYSTORE` (path),
  `OPENCONNECT_KEYSTORE_PASSWORD` and optionally `OPENCONNECT_KEY_ALIAS` in the build environment. The store channel uses
  the same signing config when those variables are set; a real Play/F-Droid upload needs its own upload key. Because the
  app id stays `nl.tufein.openconnect`, a store build signed with another key cannot install over the GitHub APK. Back
  up, uninstall the old app, install the store build and restore; keys are never in a backup.

## Garmin

The app cannot reuse the server's Garmin integration: Garmin's business-tier APIs push data to a server
endpoint and use a client secret, which cannot live inside an APK. What fits a standalone app is Garmin's
**Personal API** (your own data, your own key, pulled by the app, no approval needed), and that is what the
**Garmin account** screen uses since v0.4.0. The key is entered by the person using the app and kept encrypted on the
phone; it is never part of the APK. Besides that there is the **Watch screen** (USB cable, a folder of watch files,
live heart rate over Bluetooth), file import, Garmin Connect's own export, or any app that writes FIT, GPX or TCX.
Garmin's Health SDK would read the watch over Bluetooth but is limited to approved enterprise partners. Android
Health Connect is a source as well (steps, sleep and weight; another app such as Garmin Connect has to fill it), and
since v1.2.0 the app tops up missing days from it in the background. All of it, with
what is verified, is in [GARMIN.md](GARMIN.md) and [WATCH.md](WATCH.md).

## What has and has not been verified

| Verified by automated tests | Not verified (needs a real phone or credentials) |
|-----------------------------|--------------------------------------------------|
| Core logic, formats, reports, both AI providers, the coach, readiness, trophies, the watch readers and the Garmin account client (the `core` tests) | Behaviour on real devices and Android versions other than the emulated API 34 |
| SQLite storage on the JVM (Robolectric), including the upgrade from v0.2.0 | File pickers, share and open-with intents, the save dialog |
| The real app driven through every tab: demo data, activity detail, offline reports, English dark and Dutch light, the Watch screen with a fake USB link, folder and Bluetooth sensor, the Garmin screen with a fake Garmin, and the v0.5.0 screens (keys, coach, trophies, readiness, sync pill, search, theme) with a fake AI (the `app` tests) | Android Keystore encryption of the API key (the JVM tests have no Keystore) |
| Watch FIT files written by Garmin's own encoder: steps, distance, calories, heart rate, stress, Body Battery, SpO2, respiration, HRV, sleep stages | **Live Claude and Gemini calls** (no key was available) and how the background job behaves on a real phone (timing is decided by Android) |
| The release APK builds, is not debuggable, and is signed with the release key from v0.2.0 on | **USB permission and `MtpDevice` on a real phone, and real Garmin files** (only synthetic files so far) |
| Lint has no errors | **Bluetooth scan and connection to a real watch or strap**, the folder picker on a phone |
| The Garmin account sync ran live against a real account on 2026-11-12 (token, all data types, one activity download) | Other accounts and watch models, the key's storage in Android Keystore |

## Roadmap

Trying the watch routes and the background job on real devices and fixing what that turns up, a live Claude and Gemini
check with real keys, the watch's `Metrics` folder (VO2 max, training status),
Health Connect on a real phone, a home-screen widget, laps and zoomable charts, and publishing the store build (the code
exists since v1.13.0, but Play and F-Droid are not available yet).
