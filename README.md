<p align="center"><img src="docs/img/logo.png" alt="Cercis logo" width="96"></p>

# Cercis

An open-source, **private alternative to Garmin Connect**: an Android app (and a self-hosted server) that keeps your
activities and daily health data on your own device, with charts, insights, a coach and reports, optionally written by
an AI with your own key. It reads a Garmin watch directly, your Garmin account with a key you make yourself, an Oura
Ring, and FIT, GPX and TCX files. Built test-first, AGPL-3.0.

> **Status: v2.0.0-rc.3.** **New in v2.0.0-rc.3:** when a sync finds the watch's message layer stuck (a known fenix 8 behaviour), the shared Bluetooth connection is now dropped and automatically rebuilt, so the next sync reads through a fresh connection; no new feature and no data-format change ([release notes](docs/releases/v2.0.0-rc.3.md)). **Since v2.0.0-rc.2:** a damaged backup header is now refused cleanly instead of causing an internal error ([release notes](docs/releases/v2.0.0-rc.2.md)). **Since v2.0.0-rc.1:** the first release candidate for 2.0 freezes the code: no new features, only evidence and repairs; 2.0 is the sum of everything from v0.1.0 through v1.71.0, and the seven gates are tracked in the roadmap ([release notes](docs/releases/v2.0.0-rc.1.md)). **Since v1.71.0:** the app and core build with all warnings as errors, so a new compiler warning fails the build; no screen, setting, backup or export changes ([release notes](docs/releases/v1.71.0.md)). **Since v1.70.0:** your AI, Garmin and Oura keys now live in the app's own Android Keystore
> vault instead of the deprecated `EncryptedSharedPreferences`; existing keys move once, with the old store as a
> fallback until a real-phone test; no setting, backup or export changes
> ([release notes](docs/releases/v1.70.0.md)). **Since v1.69.0:** more of what your watch writes for an activity, on a *Stats* card like Garmin Connect's: the elapsed time when you paused, the time in motion with its pace or speed, the best pace or top
> speed, the descent and the temperature at the wrist; read from the activity file, kept in the database, the backup
> and a FIT export; not yet seen with a fenix 8 file
> ([release notes](docs/releases/v1.69.0.md)). **Since v1.68.0:** the laps your watch recorded (the lap button, auto lap or the steps of a
> workout) on a card with the activity, like Garmin Connect: per lap the distance and time, then the pace or speed,
> heart rate, power and climb, and for a workout what each step was; read from the activity file, kept in the database,
> the backup and a FIT export; not yet seen with a fenix 8 file
> ([release notes](docs/releases/v1.68.0.md)). **Since v1.67.0:** a pool swim from your watch lists its lengths like Garmin Connect: per
> interval between two rests the stroke, the lengths, the distance, the time, the SWOLF and the rest after it, with the
> totals, the strokes per length, the pace per 100 m and the pool's length; read from the activity file, kept in the
> database, the backup and a FIT export; not yet seen with a fenix 8 file
> ([release notes](docs/releases/v1.67.0.md)). **Since v1.66.0:** a strength workout from your watch lists its sets like Garmin Connect: the
> exercise, the repetitions and weight or the time, the rest after each set, and the totals; read from the activity
> file, kept in the database, the backup and a FIT export; not yet seen with a fenix 8 file
> ([release notes](docs/releases/v1.66.0.md)). **Since v1.65.0:** the Training Effect your watch works out for an activity (aerobic and anaerobic,
> 0 to 5, in Garmin's words), its exercise load, and how hard it felt and how you felt, when you answered that on the
> watch, on a card with the activity; read from the activity file's session, kept in the database, the backup and a FIT export; nothing
> leaves the phone; not yet seen with a fenix 8 file ([release notes](docs/releases/v1.65.0.md)).
> **Since v1.64.0:** the watch's maximum heart rate on the Zones tab: each sync reads the heart-rate
> settings your watch writes into every activity file (its maximum, threshold and resting heart rate, and how it works out
> its zones), and the Zones tab offers the newest maximum with one button and says when the watch counts its zones
> differently; nothing changes without that button and nothing leaves the phone; not yet seen with a fenix 8 file
> ([release notes](docs/releases/v1.64.0.md)). **Since v1.63.0:** the phone's settings reach the watch: after each connection the watch
> hears whether it may upload new files by itself (on while *Sync when the watch asks* is on), whether the phone gives
> weather and that no weather alerts come, as Garmin Connect and Gadgetbridge tell it (DEVICE_SETTINGS); switching
> *Sync when the watch asks* tells an open connection at once, and the watch check has a line for it; nothing leaves the
> phone; not yet seen on a real fenix 8 ([release notes](docs/releases/v1.63.0.md)). **Since v1.62.0:** the watch keeps the phone's time and time zone: when the phone's clock or
> time zone changes (travel, or set by hand) and each time the notification connection comes up, the watch is told and
> asks for the time, as with Garmin Connect; no switch, nothing leaves the phone, and the log names only the offset from
> UTC. Also fixed: *Undo* after merging appears only once the merge is written; not yet seen on a real fenix 8
> ([release notes](docs/releases/v1.62.0.md)). **Since v1.61.0:** sync when the watch asks: after an activity, after the night or when you
> choose *Sync* on the watch, the watch tells the phone it has something new and Cercis now syncs it, as Garmin Connect
> does; it works while notifications keep the connection to the watch open, is on by default (*Sync when the watch asks*
> on the Watch card), keeps at least two minutes between automatic syncs (longer while they find nothing new) and shows
> when the watch last asked and what came of it; not yet seen on a real fenix 8
> ([release notes](docs/releases/v1.61.0.md)). **Since v1.60.0:** the Connect IQ apps on your watch: a folded *Connect IQ apps on the watch* card on
> the Watch screen asks the watch over Bluetooth which watch faces, apps, activities, widgets, data fields and music providers
> it holds, with their version and size and the free space, grouped as Garmin Connect shows them; the watch's own built-in apps
> are counted and shown on request; only reading (nothing is deleted, started or installed), the list stays in memory and the
> log only counts the apps; not yet seen on a real fenix 8 ([release notes](docs/releases/v1.60.0.md)). **Since v1.59.0:** a watch check: a folded *Watch check* card on the Watch screen lists, for each of
> the app's watch features (notifications, calendar, music, weather, find my phone and find my watch, the live values, routes
> and workouts over Bluetooth), whether your watch really took part, how far it got and when, read from what the Bluetooth
> side already writes down; *Copy the check* puts the list on the clipboard to send, and it holds only the watch's model and
> software and those states, in memory ([release notes](docs/releases/v1.59.0.md)). **Since v1.58.0:** more live values: with the new *More live values* switch on the Watch card, the
> calories burnt today, the floors climbed, the Body Battery charge and the breathing rate your watch reports show up live
> while the watch is connected; they only come in from the watch, stay in memory and go nowhere, the switch is off until you
> turn it on, and a value only appears if your watch gives it; not yet seen on a real fenix 8
> ([release notes](docs/releases/v1.58.0.md)). **Since v1.57.0:** live steps: with the new *Live steps* switch on the Watch card, the steps your watch
> has counted today (and its goal) show up live while the watch is connected, as in Garmin Connect; the count only comes in
> from the watch, stays in memory and goes nowhere, and the switch is off until you turn it on; not yet seen on a real
> fenix 8 ([release notes](docs/releases/v1.57.0.md)). **Since v1.56.0:** a place for the weather: under *Weather on the watch* you can search a place by
> name and choose it, and the phone uses it when the watch asks for weather without naming a place (a watch without a position
> fix does that); the place the watch names always wins, only the name you typed goes to Open-Meteo's search, and nothing is
> chosen until you choose ([release notes](docs/releases/v1.56.0.md)). **Since v1.55.0:** workouts to the watch over Bluetooth: the planned runs of the next seven days and the
> workouts you made in the app go to the watch as workout files without a cable, with one progress bar for the whole batch; not
> yet seen on a real fenix 8 ([release notes](docs/releases/v1.55.0.md)). **Since v1.54.0:** routes to the watch over Bluetooth: a
> picked GPX route or the track of a recorded run goes to the watch as a course without a cable, the first file the app sends
> *to* the watch over Bluetooth; not yet seen on a real fenix 8 ([release notes](docs/releases/v1.54.0.md)). **Since v1.53.0:** *Find my watch*: a button on the Watch card makes the
> watch ring and vibrate, over the connection the app already has or one of its own, and stops it again; not yet seen on a real
> fenix 8 ([release notes](docs/releases/v1.53.0.md)). **Since v1.52.0:** the watch's music screen shows the name of the app that plays, and
> [docs/CONNECT-PARITY.md](docs/CONNECT-PARITY.md) lists everything Garmin Connect does on a paired watch next to what
> Cercis does ([release notes](docs/releases/v1.52.0.md)). **Since v1.51.0:** weather on the watch: the watch's weather widget gets its weather from the phone
> (the watch names the place, the phone looks it up at Open-Meteo, rounded to about a kilometre, and answers as FIT records or
> as the JSON of Garmin's weather server); off until you switch it on, and not yet seen on a real fenix 8
> ([release notes](docs/releases/v1.51.0.md)). **Since v1.50.0:** a reproducible build: the same source gives the same APK, the signature
> aside, and `tools/apk_diff.py` lets anyone check a release against their own build; the nightly workflow builds twice
> in two places and compares ([release notes](docs/releases/v1.50.0.md)). **Since v1.49.0:** tests that bite: mutation tests (PIT) on the insight calculations run on
> every pull request with a minimum score of 88, and [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) now starts with the
> Android app ([release notes](docs/releases/v1.49.0.md)). **Since v1.48.0:** the night watch, for the project rather than the app: a nightly workflow
> fuzzes the parsers with a new seed, says per workflow whether `main` is three times green and which runs only went
> green on a re-run, and wobbly tests have a register in [docs/FLAKES.md](docs/FLAKES.md)
> ([release notes](docs/releases/v1.48.0.md)). **Since v1.47.0:** more than one watch: the app remembers the Garmins you synced before and
> switches between them with one tap, without pairing again; sync, notifications, music and the battery on Home follow
> the current watch ([release notes](docs/releases/v1.47.0.md)). **Since v1.46.0:** sleep regularity: nights now keep when they began and ended (from the watch,
> the Garmin account and Health Connect), and the sleep rhythm card on Home shows the Sleep Regularity Index with your
> usual bedtime and wake time ([release notes](docs/releases/v1.46.0.md)). **Since v1.45.0:** music controls on the Garmin watch: switch it on and the watch's music buttons
> play, pause, skip and change the volume of the music on the phone; with notification access the watch also shows the
> title, artist and album ([release notes](docs/releases/v1.45.0.md)). **Since v1.44.0:** easier to take part: [CONTRIBUTING.md](CONTRIBUTING.md) says per kind of
> addition what to change and which test guards it, three issue forms ask exactly what helps, and the plan is here in
> short in English ([release notes](docs/releases/v1.44.0.md)). **Since v1.43.0:** each activity's heart rate goes to Health Connect with it, if you allow
> that (optional) ([release notes](docs/releases/v1.43.0.md)). **Since v1.42.0:** your calendar on the Garmin watch: switch it on, allow calendar access, and
> when the watch asks it gets the title, place and times of today's and tomorrow's appointments over Bluetooth
> ([release notes](docs/releases/v1.42.0.md)). **Since v1.41.0:** blood pressure on the Health tab, typed in or read from Health Connect, with the
> ESC 2024 categories, the 30-day average and mornings and evenings apart; schema 9 ([release notes](docs/releases/v1.41.0.md)).
> **Since v1.40.0:** "Why does the app say this?" under every chart: where the number comes from,
> the limits of *good*, *fair* and *worth watching* next to your own average, the days it was worked out from and what
> the trend compares ([release notes](docs/releases/v1.40.0.md)).
> **Since v1.39.0:** routes to the watch: a GPX route from a route planner or a race website, or the
> route of one of your own activities, becomes a FIT course your watch can follow, sent over USB or saved as a file
> ([release notes](docs/releases/v1.39.0.md)).
> **Since v1.38.0:** the server as a ready Docker image for amd64 and arm64 (a Raspberry Pi) on
> every release, and every pull request builds and starts it on arm64 too ([release notes](docs/releases/v1.38.0.md)).
> **Since v1.36.0:** the home screen widget follows the app's look: the pixel letters with readiness
> as an arcade score (`072`), a square frame in the accent colour in the Retro style, and the palette's colours, LCD too
> ([release notes](docs/releases/v1.36.0.md)).
> **Since v1.35.0:** a deleted activity goes to a trash at the bottom of Activities for 30 days and
> can be put back with its track, name and note; while it is there no sync or import brings it back
> ([release notes](docs/releases/v1.35.0.md)).
> **Since v1.34.0:** change the name, the sport and a note of an activity afterwards; the source,
> times and measurements stay as recorded and the source stays visible, a new sync never overwrites the change, and the
> notes are in the backup ([release notes](docs/releases/v1.34.0.md)).
> **Since v1.33.0:** *Find my phone* on the Garmin watch makes the phone play its alarm sound,
> also on silent, until you tap Stop, the watch stops looking or two minutes have passed
> ([docs/NOTIFICATIONS.md](docs/NOTIFICATIONS.md#find-my-phone-v1330), [release notes](docs/releases/v1.33.0.md)).
> **Since v1.32.0:** every release carries a bill of materials
> (`openconnect-vX.Y.Z.cdx.json`, CycloneDX) of every library in the APK and every package of the server, every
> GitHub Action is pinned to a commit, and a test fails when code opens a network connection the privacy register does
> not know ([SECURITY.md](SECURITY.md), [release notes](docs/releases/v1.32.0.md)).
> **Since v1.31.0:** the phone app can write to your own OpenConnect server (activities with
> their routes, days and nights, after every sync, HTTPS only, with a token), and the server can POST a signed message
> without the route to your own address for each new activity, for Home Assistant or n8n
> ([docs/HOME-SERVER.md](docs/HOME-SERVER.md), [release notes](docs/releases/v1.31.0.md)).
> **Since v1.30.0:** Tasker and Home Assistant can read a short summary (steps, readiness, sleep,
> today's advice, this week, your last activity) when you switch it on, read-only and documented in
> [docs/AUTOMATION.md](docs/AUTOMATION.md); `openconnect import export.zip` on the server reads a whole Garmin or Strava
> export with the app's rules; and the server is tested on Python 3.14 too ([release notes](docs/releases/v1.30.0.md)).
> **Since v1.29.0:** the Activities tab lists trainings that were recorded twice (two starts within
> 90 seconds, across the watch, your account, files and manual entries) and merges them in one tap, keeping the recording
> with GPS and filling in what it lacks; and an activity whose recording went on after you stopped offers to cut that
> part off. Both can be undone ([release notes](docs/releases/v1.29.0.md)).
> **Since v1.28.0:** each answer of the coach says how many tokens it took and the chat adds them up
> (tokens, never a price), and the newest Claude model is offered first in Settings
> ([release notes](docs/releases/v1.28.0.md)).
> **Since v1.27.0:** in the Retro style the heatmap of all your routes is a map of chunky blocks in four
> solid shades with a frame, and the install guide has an `obtainium://` link that opens Obtainium with the repository filled in
> ([release notes](docs/releases/v1.27.0.md)).
> **Since v1.26.0:** marking days *Ill* or *Injured* in the journal now pauses the plan instead of
> punishing you: a plan week with three or more such days is excused (no "missed" verdict, no proposal to move the plan),
> and today's advice is rest ([release notes](docs/releases/v1.26.0.md)).
> **Since v1.25.0:** a backup with a password: sealed with AES-256-GCM, the key from PBKDF2-HMAC-SHA256,
> asked for again on restore and described byte for byte in [docs/OPEN-FORMAT.md](docs/OPEN-FORMAT.md)
> ([release notes](docs/releases/v1.25.0.md)).
> **Since v1.24.0:** the retro pack's level-up now also cheers a new personal record and a weekly goal
> you just reached, and in the Retro style a missed week's plan proposal is asked as "CONTINUE?" with the same two choices
> ([release notes](docs/releases/v1.24.0.md)).
> **Since v1.23.0:** your data in an open format: everything the app holds as plain, documented JSON
> with one record per line (read it without the app, [docs/OPEN-FORMAT.md](docs/OPEN-FORMAT.md)), and your training plan as a
> calendar file you can open in any calendar app ([release notes](docs/releases/v1.23.0.md)).
> **Since v1.22.0:** a coach that needs no AI, each note with its source, and "What goes to the AI?" which shows the exact
> text the next coach question sends ([release notes](docs/releases/v1.22.0.md)).
> **Before that, v1.21.0:** on the Health tab, your HRV against your own normal band, breathing and blood oxygen as a trend, and
> your steps, sleep and resting heart rate year after year ([release notes](docs/releases/v1.21.0.md)).
> **Before that, v1.20.0:** your threshold heart rate from your own best 20 minutes, pace zones and training paces from your
> VO2max, the time a run spent in each pace zone, and a training status ([release notes](docs/releases/v1.20.0.md)).
> **Since v1.19.0:** running form on every run: grade-adjusted pace (what your pace is worth on flat
> ground), cadence and stride length, your kilometres against your best and your last run on the same route, and fast and
> slow blocks found in an interval session ([release notes](docs/releases/v1.19.0.md)).
> **Since v1.18.0:** every trophy is a 16 by 16 pixel coin with a little picture of its own (gold once won, a dim outline
> until then), drawn from text so the APK does not grow, and the front page has an *On this day* card
> ([release notes](docs/releases/v1.18.0.md)).
> **Since v1.17.0:** a hall of fame on the Trophies tab: your five fastest runs over each distance, with three
> initials you pick on an arcade-style name entry. Backups now also keep the work-outs you made in the app, which they
> silently left out since v1.6.0 ([release notes](docs/releases/v1.17.0.md)).
> **Since v1.16.0:** level-up messages. When new data unlocks a trophy or a new level, the app says
> so in a short message, with its own 8-bit tune when the sounds are on. Off until you switch it on; a big import stays
> quiet ([release notes](docs/releases/v1.16.0.md)).
> **Since v1.15.0:** the first part of the retro pack, all of it off until you switch it on: an
> LCD green theme in four shades, scanlines like an old CRT over the Retro style, and a short 8-bit tune when a sync
> brings something new while the app is open. Our own design, computed on the phone, no image or sound files
> ([release notes](docs/releases/v1.15.0.md)).
> **Since v1.14.0:** a clean foundation. The APK is 6.4 MB instead of 13.3 MB because the
> code (dex files) is now compressed inside it, and the size budget went from 14 to 8 MiB. One scroll helper steadies
> the screen tests, a pre-push check catches formatting, a stale changelog and a version that differs between files,
> and the view model is split into smaller files without changing behaviour. A new, much larger roadmap (twelve
> tracks, a ladder to 2.0 and a direction for 3.0) replaces the old one, which is kept as `docs/ROADMAP-HISTORIE.md`
> ([release notes](docs/releases/v1.14.0.md)).
> **Since v1.13.13:** confirmed on real hardware: Bluetooth sync, watch battery, phone
> notifications on the watch and live heart rate work on Stefan's fenix 8 and phone, and the app now labels those two
> sources *Tested on a real device*. Fuzz tests found and fixed seven ways a damaged FIT, GPX or TCX file, a watch file
> with an impossible time zone or a Garmin answer with `NaN` could crash the import or store nonsense
> ([release notes](docs/releases/v1.13.13.md)).
> **Since v1.13.12:** **Look back** under Insights. This year against last year to the same day,
> a grid of every month of every year, each year on its own (sports, busiest week, quiet weeks) and a timeline of the
> records you broke, for one sport or all of them, worked out on the phone from the activities you have stored. On an
> empty install it can load three years of demo data to show how it looks.
> **Since v1.13.11:** the Oura tab has its own heart-rate card with the average and lowest
> heart rate of the last night. Oura measures during sleep and its API gives no live heart rate; the card says so.
> **Since v1.13.10:** the Oura tab syncs by itself when you open it and the last sync is due;
> the Sync now button stays for a sync you want immediately.
> **Since v1.13.9:** live heart rate starts by itself when Cercis opens. The app remembers the
> last sensor, or looks for one, and keeps the recording running when you switch tabs; stop it from the card or the
> notification. It is on by default and can be switched off under Watch → Live heart rate.
> **Since v1.13.8:** live heart rate has its own card on the front page: start, pick a watch, see the bpm and
> lowest/average/highest, stop and save without opening Watch first.
> **Since v1.13.7:** the live heart rate from a Garmin watch really starts: the app asks Garmin's real-time service
> only after the watch has sent its configuration, instead of during the first handshake. The Watch screen offers the
> watch next to a chest strap and the standard broadcast; beats per minute, min/avg/max and the recording work as
> before. Garmin's real-time service has no beat-to-beat intervals, so HRV stays empty for this source.
> **Since v1.13.5:** the watch’s charge no longer gets stuck on an old value: the app accepts battery reports the
> watch sends by itself, asks again when a sync starts, and waits briefly after `SYNC_COMPLETE` for a late answer.
> **Since v1.13.4:** the four scores on Health are the same quiet ring instead of separate horizontal bars, and a
> battery answer that arrives after the sync status still updates the card at once.
> **Since v1.13.3:** the screens are drawn with Jetpack Compose 1.13 (BOM 2026.11.01, compiled against Android
> 37.1; targetSdk 36 and minSdk 28 stay). With it, the screen tests hung at random on an empty Home; the cause was the
> old Compose test rule running the screens' coroutines on background threads, so the tests now use the v2 rule, which
> runs them on the main thread as a phone does. Nothing in the app was changed on purpose.
> **Since v1.13.2:** the emulator smoke test stops a release when it fails (the walk uses `swangle_indirect`), and the
> APK has a 14 MiB budget checked on every pull request.
> **Since v1.13.1:** the app is called **Cercis**, so it no longer shares its name with the OpenConnect VPN
> client. Only the display name changed: the Android package id `nl.tufein.openconnect`, the GitHub repository and the
> release asset names (`openconnect-vX.Y.Z.apk`) stay the same, and the GitHub build keeps its updater. A phone on
> v1.13.0 therefore updates to later releases normally, with the same signing key and no data migration. The two
> channels from v1.13.0 stay; the **store build is not published**: Google Play and F-Droid remain blocked until the
> name is legally cleared, and an account, testers, real screenshots and store declarations are still missing.
> Everything from v1.12.0 stays, including the privacy register and the four languages; the German and French texts
> remain machine-drafted, not native-reviewed.
> [Release notes](docs/releases/v1.13.12.md).
> It runs end to end on demo data with no account. **Only the Garmin account route has been tried live; nothing else has been tried on a real phone, watch, ring
> or band yet** (see [what is tested](#what-is-tested)). The checks that remain are listed in
> [docs/PUBLIC_RELEASE.md](docs/PUBLIC_RELEASE.md); the plan is in [docs/ROADMAP.md](docs/ROADMAP.md).
> Not affiliated with or endorsed by Garmin or Oura.

## Install the Android app

Needs **Android 9 or newer**. No server, no account, no store listing: your data stays on the phone. The full guide, with checking the
download, the "install unknown apps" switch, updating and Obtainium, is [docs/INSTALL.md](docs/INSTALL.md).

1. Open the [latest release](https://github.com/Tufein/OpenConnect/releases/latest) on your phone and download
   `openconnect-vX.Y.Z.apk` (and `openconnect-vX.Y.Z.apk.sha256` if you want to check it).
2. Open the file. Android asks once to allow installing apps from your browser or file manager; allow it.
3. Open **Cercis**, answer the first-start questions and press **Load demo data** to look around.

Check the download with `sha256sum -c openconnect-vX.Y.Z.apk.sha256`. Every GitHub release is signed with the same key, so
an update installs over the old app and keeps your data; *Settings, Updates* (GitHub build) can fetch and verify the next
one for you. The signing certificate is listed in [SECURITY.md](SECURITY.md). A phone with Android 8 stays on v0.51.0.

Then connect what you have, all optional: a Garmin watch, bike computer or golf device (any family, see
[docs/GARMIN_DEVICES.md](docs/GARMIN_DEVICES.md)) over USB or Bluetooth ([docs/WATCH.md](docs/WATCH.md),
[docs/BLUETOOTH.md](docs/BLUETOOTH.md)), your Garmin account with your own key ([docs/GARMIN.md](docs/GARMIN.md)), an
Oura Ring ([docs/OURA.md](docs/OURA.md)), Claude or Gemini for reports and the coach ([docs/AI.md](docs/AI.md)).
Everything about
the app, its limits and how to build it: [docs/ANDROID.md](docs/ANDROID.md).

## What it does

Today and insights per day, activities with maps, heart-rate zones and splits, form, readiness and training load,
race predictions and a season plan, sleep and heart-rate trends, shoes, a journal, a calendar and streaks, hi-scores,
a training plan that can go to the watch as FIT workouts, a coach chat, widgets and nudges, backup and CSV export, a
look of its own ([docs/DESIGN.md](docs/DESIGN.md)) in Dutch and English. The whole inventory, with what each number
means, is in [docs/INSIGHTS.md](docs/INSIGHTS.md) and [docs/FEATURES.md](docs/FEATURES.md); every release's story is in
the [changelog](CHANGELOG.md).

## What is tested

Everything has automated tests that run without a network, an account or a key (more than 970 of them). **Real
hardware is another matter.** The register of what has and has not been checked is in
[docs/ROADMAP.md](docs/ROADMAP.md#7-wat-nog-niet-is-gecontroleerd-register):

| Source | State |
|--------|-------|
| Garmin account with your own key (daily data, sleep, HRV, SpO2, Body Battery) | tried once against a real account |
| Garmin watch over USB, over Bluetooth, live heart rate with the screen off, workouts and routes to the watch | **not tried on a real watch or phone** |
| Health Connect | **not tried on a real phone** |
| Oura Ring | **never run against the real service** |
| Claude and Gemini | **no live calls with a real key** |
| In-app updater (GitHub build), key vault, app lock | **not tried on a real phone** |

Release notes say what was not checked, every time.

## Privacy

The Android app has no server of ours and sends nothing anywhere you did not switch on. If you add an AI key, a short
JSON summary of your numbers and activity names (never the GPS track) goes to that provider for a report or the coach;
keys are kept in the Android Keystore. *Settings, About and licences* in the app lists every licence and says, per source,
whether it was ever tried on a real device and lists every address the app can send data to; *Share diagnostics* shows the
exact report (no keys, tokens, names, health values or routes) before anything is shared. The full statement, in English and
Dutch, is [docs/PRIVACY.md](docs/PRIVACY.md); a test fails when the code mentions an address that is not in it. More in
[docs/ANDROID.md](docs/ANDROID.md) and [SECURITY.md](SECURITY.md).

## The server (self-hosted)

The Python server is the original OpenConnect code; the package and command stay `openconnect`: FastAPI, one SQLite
file, a web dashboard, a JSON API (`/api/docs`) and a CLI. Requires Python 3.11 or newer.

```bash
git clone https://github.com/Tufein/OpenConnect.git
cd OpenConnect
python -m venv .venv && . .venv/bin/activate
pip install -e ".[dev]"

openconnect sync --days 60     # loads demo data (mock mode is the default)
openconnect serve              # http://127.0.0.1:8000
```

Or `docker compose up --build` (published on localhost only; set `OPENCONNECT_PASSWORD` before exposing it, see
[SECURITY.md](SECURITY.md)).

**On a Raspberry Pi (or any server) without building:** every release since v1.38.0 has the server as a ready Docker image
for `amd64` and for `arm64` (a Raspberry Pi 4 or 5 with a 64-bit system). Download the one for your machine from the
release page, check it and load it; `docker compose up -d` in a checkout of the same tag then uses it instead of building:

```bash
sha256sum -c openconnect-server-v1.38.0-arm64.tar.gz.sha256
docker load -i openconnect-server-v1.38.0-arm64.tar.gz    # gives openconnect:1.38.0 and openconnect:latest
docker run -d --name openconnect -p 127.0.0.1:8000:8000 -v openconnect-data:/data openconnect:1.38.0
```

The images are attached a few minutes after the APK, by the *Server images* workflow.

```bash
openconnect sync [--days N]                    # pull from Garmin (or the demo source)
openconnect activities [--limit N]             # list stored activities with their ids
openconnect export ID --format fit|gpx|tcx [-o FILE]
openconnect import run.fit ride.gpx ...        # FIT, GPX or TCX
openconnect report weekly [--week YYYY-MM-DD]  # AI (or template) report
openconnect report activity ID [--force]
openconnect serve [--host H] [--port P]
```

Settings come from environment variables, all optional (see [`.env.example`](.env.example)):

| Variable | Default | Purpose |
|----------|---------|---------|
| `OPENCONNECT_DB` | `data/openconnect.db` | SQLite file |
| `OPENCONNECT_HOST` / `OPENCONNECT_PORT` | `127.0.0.1` / `8000` | Listen address |
| `OPENCONNECT_BASE_URL` | `http://localhost:8000` | Public URL (OAuth redirect URI, Host allow-list) |
| `OPENCONNECT_ALLOWED_HOSTS` | | Extra accepted `Host` names, comma separated |
| `OPENCONNECT_GARMIN_MODE` | `mock` | `mock` (offline demo data), `personal` (your own key) or `live` (Developer API) |
| `GARMIN_PERSONAL_KEY` | | Required in `personal` mode; create it on the Garmin Connect website |
| `GARMIN_CLIENT_ID` / `GARMIN_CLIENT_SECRET` | | Required in `live` mode |
| `OPENCONNECT_WEBHOOK_TOKEN` | | Shared secret for `POST /api/garmin/webhook?token=…` |
| `OPENCONNECT_CALLBACK_HOSTS` | `apis.garmin.com` | HTTPS hosts allowed for Ping/Pull callbacks |
| `OPENCONNECT_PASSWORD` | | Enables sign-in with a signed seven-day cookie |
| `OPENCONNECT_PHONE_TOKEN` | | Lets the phone app write to `POST /api/phone/push` (at least 24 characters, see [docs/HOME-SERVER.md](docs/HOME-SERVER.md)) |
| `OPENCONNECT_ACTIVITY_WEBHOOK_URL` / `_SECRET` | | POSTs `activity.created` there for each new activity of the last seven days, signed with the secret |
| `OPENCONNECT_AI_PROVIDER` | `auto` | `auto`, `anthropic` or `template` |
| `ANTHROPIC_API_KEY` | | Enables Claude-written reports in `auto` mode |
| `OPENCONNECT_AI_MODEL` / `OPENCONNECT_AI_EFFORT` | `claude-opus-5-5` / `medium` | Model and effort for reports |
| `OPENCONNECT_LANGUAGE` | `en` | Report language (`en`, `nl`; Claude supports more) |

### Garmin access

Garmin's data APIs are not open to everyone. The **personal key** route (your own data, pull only, key made on the
Garmin Connect website, no developer agreement) works in the app and the server
(`OPENCONNECT_GARMIN_MODE=personal`). The business tiers (Starter, Enterprise: OAuth 2.0 with PKCE, push or pull) are
what `live` mode implements, and need Garmin's approval. Endpoints and field names come from Garmin's public
documentation and are marked **verify** until exercised with real credentials; details in
[docs/GARMIN.md](docs/GARMIN.md) and [docs/FEATURES.md](docs/FEATURES.md). Check Garmin's Developer Program Agreement
before sending Garmin-derived data to any third party.

## Development

The project is developed test first: each layer's tests were written before its code, and nothing in the suite needs
the network, a Garmin account or an API key.

```bash
pytest                                  # Python unit + integration tests
ruff check src tests && ruff format --check src tests
cd android && ./gradlew :core:test :app:testGithubDebugUnitTest :app:testStoreDebugUnitTest :app:lintGithubDebug :app:lintStoreDebug   # the Android app
python tools/changelog.py               # after adding docs/releases/vX.Y.Z.md
```

```
src/openconnect/   the Python server: domain, garmin/, formats/, services/, ai/, web/, storage/, cli.py
android/core/      the app's pure Kotlin logic (JUnit)
android/app/       the Jetpack Compose app (Robolectric UI tests)
watch/             Connect IQ source for watch faces (never compiled)
docs/              guides, design, roadmap, release notes
```

CI (GitHub Actions) tests the server on Python 3.11 to 3.14, builds the wheel and the Docker image (on amd64 and on
arm64), and tests, lints and builds the Android app, and starts the shrunk APK on an Android emulator and walks through
it. A release is the *Release* workflow run on `main`: it tests everything again, signs the APK, starts the signed APK
on an emulator and only then publishes it with the wheel. Versions mean what [docs/VERSIONING.md](docs/VERSIONING.md)
says. See [CONTRIBUTING.md](CONTRIBUTING.md).

## The plan in short

The full plan is in Dutch in [docs/ROADMAP.md](docs/ROADMAP.md); this is the short English version (since v1.44.0).

- **Now (1.x):** one feature per release, each test first, built and checked in CI, with release notes that say what
  was tried on a real device and what was not. Recent ones: music controls, the calendar and find my phone on the Garmin watch, routes to
  the watch, blood pressure, heart rate to Health Connect, a trash for deleted activities, and a Docker image for a Pi.
- **Waiting on a real device or file:** Training Effect and recovery from a real fenix 8 activity, the Garmin and Strava
  export confirmed on real exports, swimming and strength from real FIT files, and the watch features confirmed on a real fenix 8.
- **Waiting on the owner:** moving the signing key into GitHub secrets, private vulnerability reporting, the store name
  check, a Play developer account with testers, and native speakers for German and French.
- **2.0:** no new features in the release candidate, only proof and repairs, until the seven gates in the plan are green.
- **After 2.0:** routes and the newer file sync over Bluetooth, the watch's own profile and zones, weather on the watch
  if the owner chooses it, and end-to-end encrypted sync between your own devices.

## License

[AGPL-3.0-or-later](LICENSE) since v0.6.0 (MIT up to v0.5.0). The Garmin Bluetooth sync is ported from
[Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge) (AGPL-3.0), see [NOTICE](NOTICE).
Garmin and Garmin Connect are trademarks of Garmin Ltd.

## Documentation

[Changelog](CHANGELOG.md) · [Roadmap](docs/ROADMAP.md) · [Release checklist](docs/PUBLIC_RELEASE.md) ·
[Install](docs/INSTALL.md) · [Privacy](docs/PRIVACY.md) · [Performance](docs/PERFORMANCE.md) ·
[Versioning](docs/VERSIONING.md) · [Security](SECURITY.md) · [Contributing](CONTRIBUTING.md) ·
[Release notes](docs/releases)
