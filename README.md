<p align="center">
  <img src="docs/img/logo.png" width="96" alt="Cercis">
</p>

<h1 align="center">Cercis</h1>

<p align="center">
  A private, open-source alternative to Garmin Connect.<br>
  An Android app and a self-hosted server. Your data stays yours.
</p>

<p align="center">
  <a href="https://github.com/Tufein/OpenConnect/releases/latest"><img src="https://img.shields.io/github/v/release/Tufein/OpenConnect?label=latest%20release" alt="Latest release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-AGPL--3.0--or--later-blue" alt="AGPL-3.0-or-later"></a>
  <img src="https://img.shields.io/badge/Android-9%2B-green" alt="Android 9 or newer">
</p>

**Latest public release: v2.9.1 (stable).** Stable 1.x and 2.x releases are
public; 2.x release candidates stay drafts. Cercis is test-first: each 1.x
release added one feature, 2.0 is the sum of that work plus the repair
candidates, and 2.x deepens the basics: v2.1 added explanations on cards,
v2.2 checked the network statement, watch syncs and startup, v2.3 ships the
generated startup profile, quiet source notes and an honest device register,
v2.4 syncs the watch when it comes near (experimental until the night test),
v2.4.1 makes that presence sync visible — association status and errors on the
Watch screen, and its own line in the sync log — before the night test, and
v2.5.0 finishes the foundation underneath: newer dependencies, strict
dependency verification, debug-only StrictMode, the configuration cache and
a parallel Android CI split, with no new screens or features, and
v2.6.0 gives each screen its own ViewModel underneath (A5): Settings,
Activities, Home, Health, Insights and Watch each keep their screen logic
in their own ViewModel, with no new screens or features, and
v2.7.0 pins the coach and analysis contracts underneath (F7+N1): every
offline coach note and every analysis calculation now has its source,
window and known limits frozen in one contract document, with no new
screens, features or behaviour changes, and
v2.9.0 lays the 3.0 foundation underneath (M1+F8+N2): the future
own-devices sync protocol is written down as a spec and threat model
(still no sync in the app), the offline coach has a frozen test corpus,
and 17 core analyses have golden numbers, with no new screens, features
or behaviour changes, and
v2.9.1 quiets the watch notification log (#220): the app's own notifications
(live heart rate, about once a second) now get one summary line and no
longer count as held back, so the real reasons stay visible. The bundled
own-devices sync foundation stays off by default, with no controls in the app yet.
The next phase is in the [roadmap](docs/ROADMAP.md): close the remaining 2.0
evidence gates, then build 3.0 as your own sport lab.

Cercis is the app in this repository; the repository itself keeps the historical
name OpenConnect. The app has no account and no server of ours. It reads the data
you already have — from a Garmin watch or Garmin account, an Oura ring, or
FIT/GPX/TCX files — and keeps the result on your phone. Add your own AI key if
you want the coach; without one, nothing leaves the device.

## Screenshots

| Today | Activities | Health | Insights |
| --- | --- | --- | --- |
| <img src="docs/img/screenshots/home.png" width="220" alt="Today: readiness, calories and watch status"> | <img src="docs/img/screenshots/activities.png" width="220" alt="Activities with search and filters"> | <img src="docs/img/screenshots/health.png" width="220" alt="Health: four score rings and sleep"> | <img src="docs/img/screenshots/insights.png" width="220" alt="Insights: week, day, trophies and coach"> |

These are genuine screenshots from the automated emulator walk, with demo data
and no personal information. The UI language follows the phone; Dutch and
English are complete, German and French are machine-drafted.

## What it does

- **Today and insights** — readiness, sleep, HRV, Body Battery, stress, SpO2 and
  blood pressure next to your activities. “Why does the app say this?” opens the
  source, calculation, threshold band, days and trend behind a metric. Cards
  without a dated series carry a quiet note saying whether the number was
  counted on the phone, estimated by Cercis or received live from the watch.
  Year-over-year comparisons, look-back, trophies, hi-scores and reports show
  what actually changed.
- **Activities** — maps, splits, heart-rate and power zones, running form,
  training effect, laps, pool swim and strength sets. Race predictions and a
  season plan sit on top of the same data.
- **Training and coach** — a training plan that goes to the watch as FIT,
  workouts and routes, and a coach chat. The coach uses your own AI key, or none
  at all.
- **Your watch, without the cloud** — Garmin watches over Bluetooth or USB, the
  Garmin account route with a personal API key, Oura, and FIT/GPX/TCX import.
  Notifications, music, weather, calendar and find-phone work on supported
  watches.
- **Health Connect** — read steps, sleep and heart rate from other apps on the
  same phone.
- **Your data, open** — password-protected backups, CSV and JSON export, and a
  database you can inspect. Nothing is locked behind an account.
- **Self-hosted server** — a Python/FastAPI server with SQLite, a web dashboard,
  a JSON API and a CLI, in amd64 and arm64 Docker images.
- **Your own design** — light, dark and high-contrast themes, widgets and nudges.
  The app is built with Kotlin and Jetpack Compose.

The detailed feature list is in [docs/FEATURES.md](docs/FEATURES.md); the
insight calculations are explained in [docs/INSIGHTS.md](docs/INSIGHTS.md).

## Install

1. On a phone with **Android 9 or newer**, open the
   [latest release](https://github.com/Tufein/OpenConnect/releases/latest) and
   download `openconnect-vX.Y.Z.apk`.
2. Check the download with the matching `.apk.sha256` file:
   `sha256sum -c openconnect-vX.Y.Z.apk.sha256`.
3. Open the APK and allow installation from your browser or file manager when
   Android asks. There is no Play Store listing yet.
4. Every release is signed with the same key, so a new version installs over the
   previous one and keeps your data. The signing certificate is listed in
   [SECURITY.md](SECURITY.md).
5. You can add the repository to Obtainium if you want update notifications
   without the in-app updater.

The app starts with demo data so you can look around before connecting anything.
The full walkthrough is in [docs/INSTALL.md](docs/INSTALL.md).

## What is tested

More than 1,500 Android core tests and 476 Python tests run on every change,
together with Android lint, both release builds and an emulator walk of the
signed APK. That is not the same as every real device. The automated tests run
in CI and on the emulator, not on hardware; this table says what was actually
tried by hand:

In the v2.0.0 acceptance round (2026-12-03/04, v2.0.0-rc.5) the maker
manually checked a ten-item list on real devices: a real Fenix 8 (software
24.20, protocol 151), an Oura Ring 4 Ceramic and a phone SM-G938B/DS on
Android 17. Installation over v1.71.0 with data intact, BLE pairing and repeated
sync (including the rc.3 stall recovery), weather, find phone, find watch,
notifications, agenda and music, a workout/route to the watch, Oura re-consent
with the newest heart rate, sleep and readiness plus a restart, keys surviving a
restart, password backup and restore, app lock/updater, and Health
Connect/widgets all passed. The rc.4 calendar fix (NULL attendee status) and
immediate music switch were part of that round, and the rc.5 shared-GATT fix was
retested with live heart rate active during sync and works well.

That ten-item list is **narrower than the full T1–T17 trial** in
[docs/PUBLIC_RELEASE.md](docs/PUBLIC_RELEASE.md). It did not cover: T1/T2
(APK/SHA-256 install and a first start by a stranger), T3 (double file import),
T5 (side-by-side comparison with Garmin Connect), T6 (USB), T8 (screen off for
ten minutes), T11 (live AI calls), the clear-all half of T13, the themes, icons,
font-size and TalkBack parts of T14, the USB half of T15, and T16 (battery).
Those remain open and are not claimed here.

| Area | What has been tried |
| --- | --- |
| Garmin account | One real account, once, on 2026-11-12 with v0.4.0: token, all day types, one activity. Not compared with Garmin Connect, and not every account, region or Garmin service tier. |
| Garmin watch over USB | **Never tried on a real watch.** File import is checked with sample files only; no model or firmware has been connected over the cable (T6). |
| Garmin watch over Bluetooth | Pairing and repeated sync passed on a real Fenix 8 in the rc.5 round (2026-12-03/04, v2.0.0-rc.5). The rc.3 log later showed sync and live heart rate opening competing GATT links; the shared-link fix in rc.5 was retested on the real Fenix 8 with live heart rate active during sync and works well. Watch battery was not recorded separately. |
| Watch notifications, weather, find phone/watch | Weather, find phone, find watch and notifications passed on a real Fenix 8 in the rc.5 round (2026-12-03/04, v2.0.0-rc.5). The test button, swipe-to-dismiss on the watch and an unselected app were not recorded separately (T17). |
| Calendar on the watch | Failed in the rc.3 round; the NULL-attendee filter fix in rc.4 passed on the real watch in the rc.5 round (2026-12-03/04). |
| Music control | Failed in the rc.3 round; the immediate-switch fix in rc.4 passed on the real watch in the rc.5 round (2026-12-03/04). |
| Live heart rate | Tested with a fake watch in the test suite; in the rc.5 round (2026-12-03/04) it stayed active during a real sync over the shared link and worked well. The screen-off-for-ten-minutes trial (T8) was not done. |
| Workouts and routes to the watch | Sent to a real Fenix 8 over Bluetooth and arrived in the rc.3 round; part of the rc.5 acceptance list (2026-12-03/04). The USB `GARMIN/NewFiles` route (T15) was never tried. |
| Health Connect | Passed on a real Android phone (SM-G938B/DS, Android 17) in the rc.5 round (2026-12-03/04), together with the widgets; also covered by a fake provider in the test suite. Not every written and read value was compared. |
| Oura | A real Oura Ring 4 Ceramic in the rc.5 round (2026-12-03/04): re-consent, newest heart rate, sleep, readiness and a restart. Not compared side by side with the Oura app (T10). The fake-service tests remain. |
| AI coach | No live calls to Claude or Gemini in the test suite (T11). |
| Updater, key vault, app lock | Checked on a real Android phone in the rc.5 round (2026-12-03/04); keys survived a restart and app lock works. A full install through the updater was not recorded, and themes, icons, font size and TalkBack (T14) were not tried. The automated tests remain separate. |
| Pool swim and strength sets | Parsed from real files where available; not with a real watch on every firmware. |

The honest details are in the release notes and in
[docs/ROADMAP.md](docs/ROADMAP.md). If something is not in this table, it is not
claimed.

## Privacy

Cercis has no server of ours, no account and no analytics. Everything stays on
your phone unless you explicitly connect a server or an AI provider. Keys for
AI, Garmin and Oura are stored in the app's own Android Keystore vault. The
privacy statement, including what the optional AI summary sends, is in
[docs/PRIVACY.md](docs/PRIVACY.md). A test enforces that the app contains no
unexpected network addresses.

## Self-hosted server

The optional server is for your own machine or a small home server. It needs
Python 3.11 or newer:

```bash
git clone https://github.com/Tufein/OpenConnect.git
cd OpenConnect
python3 -m venv .venv
. .venv/bin/activate
pip install -e ".[dev]"
openconnect sync --days 60
openconnect serve
```

The dashboard and the JSON API are then at `http://127.0.0.1:8000`; the API
reference is at `/api/docs`. The CLI also has `activities`, `export`, `import`,
`report` and `serve`.

There is a `docker compose` file for the server. Release pages carry separate
amd64 and arm64 server images, so a 64-bit Raspberry Pi works too. Download the
tarball and its `.sha256`, check it, `docker load` it, and run the image with the
version you downloaded. Configuration is through environment variables; the
example and the full list are in [.env.example](.env.example) and
[docs/HOME-SERVER.md](docs/HOME-SERVER.md).

The Garmin account route uses a personal API key. Garmin's business OAuth tiers
need a client ID and secret; both are supported, but the personal-key route is
the one for a single user.

## Development

The project is test-first:

```bash
pytest
ruff check .
cd android && ./gradlew test lint
python tools/changelog.py
```

The Python server lives in `src/openconnect`, the shared Kotlin code in
`android/core`, the app in `android/app`, the watch protocol in
`android/app/src/main/kotlin/nl/tufein/openconnect/watch`, and the documentation
in `docs/`.

CI runs the Python tests on 3.11 through 3.14, builds the wheel, builds both
Docker images, runs the Android tests and lint, builds the signed APK and walks
it on an emulator before a release is published. The release workflow signs the
APK, checks its signature and size, repeats the emulator walk, and publishes the
notes from `docs/releases/`.

## Releases and changelog

Stable 1.x and 2.x releases are public; 2.0 release candidates stay drafts.
Every release page is its own changelog entry, taken from
`docs/releases/vX.Y.Z.md`; the full history is in [CHANGELOG.md](CHANGELOG.md).
The release workflow refuses to publish without that note, so a release cannot
go out with an empty description.

- [Latest release](https://github.com/Tufein/OpenConnect/releases/latest)
- [All releases](https://github.com/Tufein/OpenConnect/releases)
- [Changelog](CHANGELOG.md)

## Plan

The 1.x line added one feature per release, test-first. The 2.0 line froze new
features until the seven gates in the [roadmap](docs/ROADMAP.md) were green;
only evidence and repairs went in. The 2.x line now deepens what is already
there, test-first, and closes the remaining 2.0 evidence and quality gates
before 3.0: per-screen view models, configuration cache, StrictMode, Gradle
verification, the real-device trials and the last archive, language and store
evidence. The [roadmap](docs/ROADMAP.md) has the numbered tracks, the release
ladder and the five gates for 3.0: end-to-end encrypted sync between your own
devices, analyses as documented and tested building blocks, an honest coach
that stays on the phone, and the owner decisions that remain. The plans up to
v2.3.0 are kept in [docs/ROADMAP-2.0-ARCHIEF.md](docs/ROADMAP-2.0-ARCHIEF.md)
and [docs/ROADMAP-HISTORIE.md](docs/ROADMAP-HISTORIE.md).

## License

Cercis is licensed under the GNU Affero General Public License, version 3 or
later (AGPL-3.0-or-later). Releases up to v0.5.0 were MIT. The Garmin BLE code
started as a port of Gadgetbridge. Garmin, Oura and the other names are
trademarks of their owners; Cercis is not affiliated with them.

## Documentation

- [Changelog](CHANGELOG.md)
- [Roadmap: from v2.3.0 to 3.0, with the 2.0 and 3.0 gates](docs/ROADMAP.md)
- [Installation](docs/INSTALL.md)
- [Privacy](docs/PRIVACY.md)
- [Performance](docs/PERFORMANCE.md)
- [Versioning and releases](docs/VERSIONING.md)
- [Security and reporting](SECURITY.md)
- [Contributing](CONTRIBUTING.md)
- [Release notes](docs/releases/)
