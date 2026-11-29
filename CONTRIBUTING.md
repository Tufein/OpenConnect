# Contributing to OpenConnect

OpenConnect is a self-hosted Garmin Connect alternative: a Python server (FastAPI + SQLite) and a
Companion Android app in the same repository, developed test first.

## Get oriented

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — layers, the security model, what is deliberately simple.
- [docs/FEATURES.md](docs/FEATURES.md) — the Garmin function inventory and what the Developer API exposes.
- [docs/SYNC.md](docs/SYNC.md), [docs/DESIGN.md](docs/DESIGN.md), [docs/releases/](docs/releases) —
  per-version notes; every release gets one of these files.

## Server: setup and checks

```sh
python -m venv .venv && . .venv/bin/activate
pip install -e ".[dev]"
ruff check src tests
ruff format --check src tests
pytest --cov=openconnect --cov-report=term-missing --cov-fail-under=85
```

Before a push, `tools/prepush.sh` runs in seconds what most often turned CI red after a push: ruff (lint and
format, including `tools/`), `CHANGELOG.md` against `docs/releases`, and one version in `pyproject.toml`, the server,
the API test and `android/app/build.gradle.kts` (with its release note). Let git run it on every push with
`git config core.hooksPath .githooks`; `git push --no-verify` skips it once.

CI runs exactly these on Python 3.11, 3.12 and 3.13, then builds a wheel, smoke-tests the CLI
(`openconnect sync --days 14`) and a Docker image. Coverage may not drop below 85%.

The project is written test first: add the failing test for a behaviour before its implementation,
and keep the mock Garmin source (`GARMIN_MODES = ("mock", "live")`) usable — demos and tests run
against it without credentials.

## Android app

The app lives in `android/` with its own workflow (`android.yml`). Build and test from that
directory; sync, backup and Health Connect paths have their own test suites, and anything touching a
real watch is verified manually and recorded in the release notes.

## Adding something (since v1.44.0)

Each kind of addition has one place to change and one test that tells you when you forgot something. Start with the
test: add the case, see it fail, then make it pass.

| You add | Change | The test that guards it | More |
|---|---|---|---|
| **A Garmin watch model** | a row in `android/core/.../core/watch/GarminModels.kt` (name as advertised without the size, FIT product numbers, `gb` when Gadgetbridge knows it) | `GarminDevicesTest` (two models may not share a name or a number) | [docs/GARMIN_DEVICES.md](docs/GARMIN_DEVICES.md#adding-or-fixing-a-model) |
| **A colour theme** | an entry in `Palette` and `PaletteKeys` (`android/app/.../ui/Theme.kt`) and its name in every `strings.xml` | `ThemesLettersAndIconTest.everyThemeIsReadableInDarkAndInLight` (WCAG contrast in dark and light) and `PaletteContrastTest` | [docs/DESIGN.md](docs/DESIGN.md) |
| **A language** | `values-<language>/strings.xml`, `AppLocale.SUPPORTED`, `res/xml/locales_config.xml` | `LanguageParityTest` (every key, placeholder and plural shape), `FmtTest`, `LocaleSwitchTest` | [docs/LANGUAGES.md](docs/LANGUAGES.md#adding-or-correcting-a-language) |
| **A data source** (a watch path, a ring, an account, an export) | a `DataSourceKind` and its label in `core/SourceLabels.kt`, a subject or operation in `core/privacy/PrivacyRegister.kt` (every field it sends, with its wire path) | `SourceLabelsTest` (every source says whether it was tried on a real device), `PrivacyRegisterTest` (every source has a privacy subject), `NetworkSeamTest` and `PrivacyStatementTest` (no host the register does not name) | [docs/PRIVACY.md](docs/PRIVACY.md) |
| **A table in the app's database** | `SqliteRepository` (raise `VERSION`, `CREATE TABLE IF NOT EXISTS`, `onUpgrade`, `clearAll`) | `SchemaMigrationTest` (a fixture per version), `BackupOnRealDatabaseTest` (in the backup, or left out with a reason) | [docs/OPEN-FORMAT.md](docs/OPEN-FORMAT.md) when it goes in the backup |
| **A screen or card** | a composable in `android/app/.../ui/`, its texts in all four languages | a Compose test with the v2 rule (`createComposeRule` from `junit4.v2`), in its own class | [docs/DESIGN.md](docs/DESIGN.md#adding-a-screen) |

Found a problem on a real device? The issue forms ask for what helps: **Hardware trial** for a source, **Watch over
Bluetooth** for a feature on the watch (with the log from the watch card), and **Export import** for the report of a
Garmin or Strava export. None of them ever asks for health values, a database or a route.

## Releases

One tag drives both artifacts: it must equal `v<version>` in `pyproject.toml` **and** `versionName`
in `android/app/build.gradle.kts`. `release.yml` verifies this, builds the signed APK, checks the
signer (`android/scripts/verify-apk-signer.sh`) and publishes checksums.

## Pull requests

State which Garmin mode your change affects (mock, OAuth live, Personal API in the app) and
which checks you ran. Health data is personal: never attach a real database, FIT file or token to an
issue — use the mock Garmin source (`OPENCONNECT_GARMIN_MODE=mock`, the default) or a synthetic
fixture.
