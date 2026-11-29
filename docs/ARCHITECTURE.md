# Architecture

OpenConnect has two parts. The **Android app** (Cercis, `android/`) is the product: it reads the
watch, the accounts and your files on your own phone. The **server** (`src/openconnect/`) is a
small optional Python service for those who want the same data on their own machine, and was the
first part to be built. Both follow the same rule: everything that touches the outside world sits
behind a narrow interface, so the whole system runs and is tested offline.

This page describes the app first, then the server.

# The Android app

## Modules

| Module | What lives there | Android in it? |
|--------|------------------|----------------|
| `android/core` | Everything that can be decided without a phone: the domain model (`Domain.kt`), every insight calculation (training load, readiness, sleep regularity, zones, plans, records), the file formats (FIT, GPX, TCX, archives, backup), the Garmin account mapping, Oura, and the whole Garmin Bluetooth protocol (`watch/ble/`: GFDI messages, the session, file transfer, notifications, calendar, music) | No: plain Kotlin on the JVM, so its tests run in seconds |
| `android/app` | The phone around it: Compose screens, the SQLite database, the Android Bluetooth, USB and folder links, Health Connect, notifications, widgets, background work, settings | Yes |

The split is the main design decision: a calculation or a protocol message that can be tested
without an emulator belongs in `core`. `app` holds only what needs Android, and translates
between Android types and the `core` interfaces.

## Layers in the app

```
 MainActivity ─▶ Navigation (ui/Navigation.kt) ─▶ screens (ui/*Screen.kt, ui/*Card.kt)
                         │ events                         ▲ state (StateFlow)
                         ▼                                │
                AppViewModel (ui/AppViewModel.kt, + ui/AppViewModel*.kt extension files)
                         │
                AppContainer (OpenConnectApp.kt): one of each, built once per process
     ┌───────────┬───────────────┼────────────────┬────────────────────┬──────────────┐
 SqliteRepository SettingsStore WatchController  NotificationForwarder HealthConnect  sync, widgets,
 (data/)          (data/)       (watch/)         (notify/)             (health/)      updates, lock
     │                            │                   │
 core.Repository        core.watch.ble.GarminBleSession  ◀── AndroidGarminBleLink (Android Bluetooth)
```

* **Screens are functions of state.** A screen takes a `…Ui` data class and lambdas, and never
  reaches into the container. That is what lets a Robolectric test draw any screen with made-up
  state (`WatchCalendarSwitchScreenTest`, `SleepRegularityCardTest`).
* **`AppViewModel`** turns events into calls on the container and keeps the screens' state. It is
  large; the first step of splitting it (roadmap A5) moved the state classes into `ui/AppState.kt`
  and the watch and sensor actions into `ui/AppViewModelDevices.kt` as extension functions. The next
  step, one view model per screen, is still open.
* **`AppContainer`** is plain constructor wiring, no dependency-injection framework: every
  collaborator is a constructor parameter, so a test builds a container with fakes
  (`FakeGarminBle`, `InMemoryRepository`, an in-memory settings object).
* **Controllers** own one device or flow each: `WatchController` (USB, folder and Bluetooth sync,
  the remembered watches, live heart rate), `NotificationForwarder` (the long-lived notification
  link to the watch, with its own log), `HealthConnectController`, the home-server and Oura
  clients. Each publishes a `StateFlow` that the view model passes on.

## Data flow

```
Garmin watch ─Bluetooth─▶ GarminBleSession ─files─▶ WatchFit ─┐
Garmin watch ─USB/folder─▶ WatchLink ──────────────▶ WatchFit ─┤
Garmin account ─HTTPS─▶ garmin/Mapping ────────────────────────┼─▶ Repository (SQLite, schema 10)
Oura, Health Connect, FIT/GPX/TCX, Garmin and Strava archives ─┘        │
                                                                        ▼
                       core calculations (load, readiness, sleep, plans, records) ─▶ screens, widgets
                       Backup / open JSON format ◀──────────────────────────────────┘
phone notifications, calendar, music ─▶ GarminBleSession ─▶ watch
```

* Every source ends in the same `Repository` calls, so a night from the watch and a night from
  Health Connect are the same `SleepSummary`; which one wins is decided in one place per kind.
* The database schema is versioned (`SqliteRepository.VERSION`); every version has a fixture in
  `SchemaMigrationTest`, and every table a decision in `BackupOnRealDatabaseTest`.
* What leaves the phone is listed in one register (`core/privacy/PrivacyRegister.kt`), which
  `docs/PRIVACY.md` and the in-app privacy screen are tested against.

More detail: [BLUETOOTH.md](BLUETOOTH.md) (the watch protocol), [SYNC.md](SYNC.md) (sync rules),
[OPEN-FORMAT.md](OPEN-FORMAT.md) (the backup format), [PRIVACY.md](PRIVACY.md),
[DESIGN.md](DESIGN.md) (the look), [PERFORMANCE.md](PERFORMANCE.md) (budgets).

## Test strategy (app)

| Level | Where | What |
|-------|-------|------|
| Core unit | `android/core/src/test` | Calculations against known patterns, formats round-trip and fixtures, the Bluetooth session against a fake watch byte for byte |
| Fuzz | `ParserFuzzTest`, `BleFuzzTest` | Every parser and the session fed damaged input; fixed seeds on every run, a new seed each night ([FLAKES.md](FLAKES.md) and the nightly workflow) |
| Mutation | `./gradlew :core:mutationTest` | PIT on the insight calculations: are the tests checking the numbers, not just running the code (nightly, with a minimum score) |
| App unit and screens | `android/app/src/test` | Robolectric: the database, settings, controllers with fakes, and Compose screens with the v2 test rule |
| Emulator smoke | `android/scripts/emulator_smoke.py` | The signed APK walked through every tab on a real emulator, on every pull request and release |
| Release gates | `tests/unit/test_release_gates.py` and friends | APK size budget, one version everywhere, the bill of materials, pinned Actions |

## Extending the app

[CONTRIBUTING.md](../CONTRIBUTING.md) lists per kind of addition (a watch model, a theme, a
language, a data source, a table, a screen) what to change and which test guards it.

# The server

The server is a small, layered, test-driven Python application.

## Stack and why

| Choice | Why |
|--------|-----|
| **Python 3.11+** | Best ecosystem for fitness files (`fitdecode`), first-class Anthropic SDK, trivial to self-host and to script for an IT engineer. TypeScript was the alternative; Python wins on FIT/data handling. |
| **FastAPI + Pydantic v2** | Typed JSON API with free OpenAPI docs at `/api/docs`; Pydantic models double as the domain model. |
| **SQLite (stdlib `sqlite3`)** | One file, no server, easy backups. Single-user workload, so a single serialized connection is enough. Tracks are stored as compressed JSON blobs next to the activity row. |
| **Jinja2 + inline SVG** | Server-rendered pages with no JavaScript build, no CDN and a strict CSP. Charts and route maps are generated as SVG, so the dashboard works fully offline. |
| **httpx** | Garmin OAuth and data calls; `httpx.MockTransport` makes them testable without a network. |
| **Anthropic SDK** | AI reports; client is injected so tests need no key. |
| **pytest, ruff, GitHub Actions** | Tests first, lint and format gates, Python 3.11 to 3.14 matrix. |

## Layers

```
            ┌──────────────── CLI (cli.py) ────────────────┐   ┌── Web (FastAPI) ──┐
            │ serve · sync · import · export · report      │   │ JSON API + HTML UI │
            └───────────────────────┬──────────────────────┘   └─────────┬──────────┘
                                    └──────────────┬─────────────────────┘
                                         AppContext (web/context.py)
        ┌──────────────┬───────────────┬───────────┴────┬───────────────┬───────────────┐
   SyncService   DashboardService   ReportService   formats/ (FIT·GPX·TCX)   achievements/records
        │              │                │
   GarminSource    Repository      ReportProvider
   ├ HttpGarminSource  (SQLite)    ├ TemplateReportProvider (offline)
   │  └ GarminOAuth (PKCE)         └ AnthropicReportProvider (Claude)
   └ FakeGarminSource (demo/tests)
```

* `domain.py` holds the models (`Activity`, `TrackPoint`, `DailySummary`, `SleepSummary`,
  `GeneratedReport`) and pure helpers (haversine, elevation gain with noise hysteresis).
* `garmin/` is the only package that knows Garmin's JSON:
  * `mapper.py` converts Garmin summaries to domain objects (tolerant of missing fields).
  * `client.py` defines `GarminSource` and the HTTP implementation (24 h upload-time windows,
    one refresh-and-retry on 401, 429 with `Retry-After`, 403 means "data type not granted").
  * `oauth.py` implements the authorization-code flow with PKCE (S256). The verifier stays
    server-side, the `state` is single use and expires after 10 minutes, refresh tokens rotate.
  * `ingest.py` stores a payload. **Pull, push webhook and the offline fake all produce the same
    Garmin-shaped payload and share this one ingest path**, so there is no second code path to
    test or to drift.
  * `fake.py` generates deterministic Garmin-shaped data (activities with GPS tracks, dailies,
    sleep, Body Battery, HRV, Pulse Ox, respiration and weigh-ins).
    `OPENCONNECT_GARMIN_MODE=mock` (the default) uses it.
* `formats/` converts between files and the domain model. FIT export is a small hand-written
  encoder (header, CRC, `file_id`, `record`, `lap`, `session`, `activity`); tests validate it with
  the independent `fitdecode` parser. XML is parsed with `defusedxml`.
* `services/` is pure business logic over the repository: weekly summaries and trends, personal
  records and local achievements.
* `ai/` builds *facts* (structured, small, hashable) and hands them to a `ReportProvider`.
  `ReportService` stores reports with a hash of their inputs, so an unchanged activity or week is
  never sent to the model twice.
* `web/` wires everything: `app.py` (factory, security middleware), `routes_api.py` (JSON),
  `routes_ui.py` (pages and POST/redirect/GET forms), `charts.py` and `markup.py` (SVG and a
  deliberately tiny, escaping Markdown renderer).

## Data flow

```
Garmin ──pull──▶ HttpGarminSource ─┐
Garmin ──push──▶ /api/garmin/webhook ─┼─▶ ingest_payload ─▶ mapper ─▶ Repository (SQLite)
FakeGarminSource (demo) ───────────┘                                   ▲
FIT/GPX/TCX upload ─▶ formats.import_activity ─────────────────────────┘
Repository ─▶ DashboardService / facts ─▶ UI, API, ReportProvider ─▶ stored report
```

## AI reports

* The provider interface (`ReportProvider.generate(ReportRequest) -> ReportResult`) is the test
  seam. `TemplateReportProvider` is rule-based, deterministic and the default without an API key;
  `AnthropicReportProvider` calls Claude with an injected client.
* Defaults: model `claude-opus-5-5`, effort `medium`, both configurable. Adaptive thinking is on
  by model default. Requests set `fallbacks: "default"` so a safety-classifier refusal is retried
  on a fallback model server-side; a refusal that survives that becomes a clear `ReportError`.
* Prompt safety: activity names and other free text are untrusted. They travel only inside a JSON
  data block, and the system prompt states that the block is data, not instructions. The rendered
  report is HTML-escaped by the Markdown renderer.
* Privacy: only the facts for the chosen activity or week are sent, and only when the user asks.

## Security model

OpenConnect has **no login by default**: it is meant for `localhost` or a trusted network. Set
`OPENCONNECT_PASSWORD` to require a single-password sign-in (a signed, HttpOnly seven-day cookie that is also
`Secure` behind an `https://` base URL), and put a reverse proxy with HTTPS in front if it is exposed; the limits
are in [SECURITY.md](../SECURITY.md). What it does enforce:

* binds to `127.0.0.1` by default; `Host` header allow-list (DNS-rebinding defence);
* rejects cross-origin state-changing requests (an `Origin` that differs from `Host`), so another
  web page cannot trigger syncs or billed AI calls;
* strict Content-Security-Policy (no inline script or style), `nosniff`, `Referrer-Policy: same-origin`, no framing;
* uploads are size-limited, FIT files are CRC-checked, XML is parsed without entity expansion;
* the Garmin webhook can require a shared-secret token; secrets come from the environment.

OAuth tokens are stored in the SQLite file in plain text; protect the file like a password.

## Known simplifications

* **Time zones**: activity timestamps are stored in UTC and weeks/days are cut at UTC midnight, while
  Garmin's daily health summaries carry the user's local `calendarDate`. Per-user time zones
  (Garmin provides `startTimeOffsetInSeconds`) are a planned refinement.
* **De-duplication**: an activity imported from a file and the same activity synced from Garmin
  have different ids and are not merged.
* **Single user**: one SQLite connection, one set of tokens.

## Test strategy

Tests were written before the code for each layer.

| Level | Where | What |
|-------|-------|------|
| Unit | `tests/unit` | Domain maths, format round-trips (cross-checked with `fitdecode`), mapper, OAuth/PKCE (RFC 7636 vector), HTTP source with `MockTransport`, ingest, sync, services, AI providers with a fake Anthropic client, CLI |
| Integration | `tests/integration` | The whole app through FastAPI's `TestClient`: API, HTML pages, webhook, OAuth flow, request guards |

No test needs the network, a Garmin account or an API key. CI runs ruff, the format check and the
suite on Python 3.11, 3.12, 3.13 and 3.14 and builds the wheel.

## Extending

* **A new Garmin data type**: add a mapper function, store it in `ingest_payload`, add it to
  `KINDS` in `garmin/client.py`, and extend `garmin/fake.py` so demos and tests cover it.
* **A new AI provider**: implement `ReportProvider` and select it in `build_provider`.
* **A new file format**: add a module under `formats/` with `export_x`/`parse_x` and register it
  in `formats/__init__.py`.
