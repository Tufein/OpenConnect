# Cercis op iOS — concept (SwiftUI-fundament, december 2026)

Een persoonlijke concept-app: de waarneembare schil van Cercis op de
iPhone, mét echte lokale opslag en import, maar **zonder**
horloge-sync. De Bluetooth-spike (`ios/Spike/`, `docs/IOS-PHASE0.md`)
blijft apart staan en wordt in een latere taak gekoppeld. De
spike-code is daarvoor eerst gerepareerd (foutclassificatie
`CBError` vs `CBATTError` gescheiden, idempotente `start()`), want de
oorspronkelijke versie was niet compile-ready; `MultiLink.swift`
(UUID's) is ongewijzigd en komt 1-op-1 overeen met
`android/core/.../watch/ble/MultiLink.kt`.

> **Niet geverifieerd op een iPhone.** Deze code is geschreven en
> statisch gecontroleerd in een Linux-omgeving zonder Xcode of
> Swift-toolchain. Compileren en draaien kan alleen op de Mac van de
> eigenaar. Zie "Bekende beperkingen" onderaan.

## Genereren en draaien op de Mac

Vereist: een Mac met Xcode 15+ (iOS 17-SDK) en een iPhone of simulator
met iOS 17+.

```sh
brew install xcodegen     # eenmalig
cd ios/Cercis
xcodegen generate         # maakt Cercis.xcodeproj uit project.yml
open Cercis.xcodeproj
```

1. In Xcode: selecteer het `Cercis`-doel, tab **Signing & Capabilities**.
2. Zet **Automatically manage signing** aan en kies je eigen Apple-ID
   als het team (gratis persoonlijk team is genoeg). Xcode > Settings >
   Accounts > + als je Apple-ID er nog niet in staat.
3. Bundle-ID staat al goed (`nl.tufein.cercis`, zie `project.yml`).
   Bestaat die al elders, pas hem dan in `project.yml` aan en genereer
   opnieuw.
4. Kies je iPhone als run-bestemming (kabel + _Trust_) en druk op **⌘R**
   — of kies een iOS 17+-simulator om de schil te bekijken (Bluetooth
   doet in dit concept niets, dus de simulator volstaat voor Today,
   import en demo).
5. Met een gratis Apple-ID moet de app minstens elke **7 dagen**
   opnieuw gesigneerd/geïnstalleerd worden vanuit Xcode, anders start
   hij niet meer. Dat is een beperking van het gratis team, niet van
   de app.

Tests draaien met **⌘U** (werkt ook in de simulator): ze gebruiken een
in-memory database, dus ze raken geen echte gegevens.

## Open in Xcode as a package

`ios/Package.swift` beschrijft naast `project.yml` een Swift Package
`CercisKit` voor de gedeelde app-code en de XCTests. Dat is handig om
alleen de tests snel te draaien, zonder de app te bouwen:

```sh
open ios/Package.swift      # of: xed ios/  (vanuit de repo-root)
```

Kies in Xcode het scheme **CercisKitTests** en druk op **⌘U**. Op de
command line (vanuit de repo-root, op de Mac):

```sh
swift test --package-path ios
```

De library-target `CercisKit` gebruikt `Cercis/Cercis` en sluit
`CercisApp.swift` (`@main`) en `Resources/Info.plist` uit; die horen
bij de app-target in `project.yml`. `Localizable.xcstrings`,
`Assets.xcassets` en `PrivacyInfo.xcprivacy` zijn resources van de
package, en `Fixtures/backup-sample.json` is een testresource (via
`Bundle.module`). De tests vallen terug op `@testable import Cercis` /
`Bundle(for:)` wanneer ze via het XcodeGen-project draaien.

**De app op de iPhone draaien blijft via `project.yml` / `xcodegen
generate` en ⌘R**, zoals hierboven beschreven; de package-route is
alleen voor het openen en testen van de code. Package-testen zijn in
deze Linux-omgeving niet uitgevoerd (geen Swift-toolchain); de
compilatie en `swift test` moeten op de Mac gebeuren.

## Wat het concept wél is

- **Drie tabs** (Today / Watch / Settings), elk een `NavigationStack`;
  activiteitdetail is een push vanuit Today, geen vierde tab.
- **EDITORIAL-stijl, OLIVE-palet** volgens `docs/IOS-DESIGN.md`:
  vooraf berekende tokens (dark/light), `Theme`/`Theme.make(mode:)`
  via `@Environment(\.theme)`, 16 typografie-slots met systeem-fallback,
  en de componentvertalingen uit Android: `StatusPill` (was SyncPill),
  `DisclosureCard` (was FoldSection; eigen hairline-kaart, géén
  `DisclosureGroup`), `ToggleRow` + `EditorialToggleStyle`,
  `RingGauge`/`MetricRing` op `Canvas`, `EmptyState`, `Panel`,
  `PrimaryButton`/`SecondaryButton`/`QuietButton`.
- **Watch-tab is een eerlijke placeholder**: kaart met "nog geen
  horloge-sync op iOS", de drie `GarminStep`-stappen
  (pairing/connecting/handshake) als preview, multi-link-info
  (service `6a4e2800-…`, kenmerken `6a4e281X`/`6a4e282X`, client-ID 2,
  little-endian) en de achtergrond-sync-schakelaar **disabled** met
  altijd zichtbare notitie "alleen voorgrond". Er wordt geen scan
  gedaan en er worden geen Garmin-protocolbytes gestuurd.
- **Lokale SQLite** via een dunne eigen `sqlite3`-C-wrapper
  (`Storage/SqliteWrapper.swift`, systeem-`libsqlite3`, geen
  SPM-dependencies), WAL, in Application Support.
- **Open-format-import** (`docs/OPEN-FORMAT.md`): JSON met
  `format: "openconnect-backup"`, `version: 1`. Weigert bij ander
  formaat of hogere versie; records worden **toegevoegd en op
  identiteit vervangen** (activiteit-id, dag-datum, nacht-datum),
  nooit verwijderd, alles van één bestand in één transactie.
- **GPX/TCX-samenvatting**: een GPX- of TCX-bestand levert één
  samenvattende activiteit (naam/start/duur/afstand/hoogte) met
  stabiele id, dus opnieuw importeren vervangt in plaats van te
  verdubbelen. **FIT** wordt alleen aan de header herkend en geeft
  een eerlijke "nog niet ondersteund"-melding — vandaar dat de
  lege-staat-tekst FIT niet als ondersteund noemt.
- **Demo-seed**: 12 herkenbare voorbeeldactiviteiten + 14 dagen
  daily/sleep (bronnen te herkennen aan het "Voorbeelddata"-label;
  uitzetten verwijdert alleen de demorijen).
- **Strings**: één `Localizable.xcstrings` met 75 sleutels — EN en NL
  volledig (`translated`), DE en FR als machine-draft gemarkeerd
  (`needs_review`). De 46 sleutels uit het ontwerp zijn overgenomen;
  29 aanvullingen dekken wat het concept extra nodig heeft
  (importfouten, bronlabels, detailvelden).
- **Privacy**: `PrivacyInfo.xcprivacy` — geen tracking, geen
  dataverzameling, geen netwerk; UserDefaults (CA92.1) en
  file-timestamp (35F9.1) als required-reason API's.

## Datamodel (bewuste subset, géén schema-16-pariteit)

| Tabel | Sleutel | Kolommen (bron: OPEN-FORMAT.md) |
|---|---|---|
| `activity_summary` | `id` | source, external_id, name, sport, start_time, duration_s, distance_m, elevation_gain_m, avg_hr, max_hr, calories, device_name, aerobic_effect, anaerobic_effect, training_load, perceived_effort, feel |
| `daily` | `date` | source *(lokaal)*, steps, steps_goal, distance_m, active_kcal, floors_climbed, moderate/vigorous_intensity_min, resting_hr, min/max_hr, avg/max_stress, body_battery_high/low, hrv_ms, spo2_avg/min, respiration_avg |
| `sleep` | `date` | source *(lokaal)*, duration_s, deep_s, light_s, rem_s, awake_s, score, start_time, end_time |
| `meta` | `key` | migratie-marker `schema_subset=1` |

Trackpunten, sets, laps en de overige recordsoorten uit het open
formaat (`body`, `water`, `samples`, …) worden bij import bewust
genegeerd — de importer leest alleen wat hierboven staat.

## Structuur

```
ios/
├── README.md                  ← dit bestand
├── Package.swift              ← Swift Package-manifest (CercisKit + CercisKitTests)
├── Spike/                     ← Phase 0-BLE-spike (apart, zie spike-README)
└── Cercis/
    ├── project.yml            ← XcodeGen-projectdefinitie (bron van waarheid)
    ├── Cercis/
    │   ├── CercisApp.swift    ← @main + RootView (TabView, thema, fileImporter)
    │   ├── AppModel.swift     ← @Observable centrale state
    │   ├── Theme/             ← Theme, Theme+Colors, Theme+Typography
    │   ├── Components/        ← Panel, StatusPill, DisclosureCard, ToggleRow, …
    │   ├── Models/            ← ActivitySummary, Daily, Sleep
    │   ├── Storage/           ← SqliteWrapper, TodayStore
    │   ├── Import/            ← OpenFormatImporter, FileSummaryImporter, DemoSeed
    │   ├── Views/             ← TodayView, WatchView, SettingsView, ActivityDetailView
    │   └── Resources/         ← Assets.xcassets, Localizable.xcstrings,
    │                            PrivacyInfo.xcprivacy, Info.plist, Fonts/
    └── CercisTests/           ← importer-, bestand- en demotests + fixture
```

Het gegenereerde `Cercis.xcodeproj/` wordt **niet** gecommit
(`ios/Cercis/.gitignore`); `project.yml` is de bron van waarheid.

## Bekende beperkingen

Uit het ontwerp (`docs/IOS-DESIGN.md` §10, de 14 risico's), beknopt:

1. **Custom fonts niet gebundeld** — Instrument Serif en IBM Plex Sans
   ontbreken nog; de app valt terug op systeem-serif/-sans (zie
   `Resources/Fonts/README.md`).
2. **Serif heeft één weight** — geen gesimuleerd vet in koppen.
3. **CoreBluetooth-states** — `.poweredOff`/`.unauthorized` vragen een
   foutmelding zodra de BLE-koppeling er is (nu niet van toepassing).
4. **Geen achtergrond-sync** — iOS heeft geen CompanionDeviceManager,
   geen presence-signaal en geen periodieke timer; de app synct
   alleen in de voorgrond en de schakelaar staat daarom disabled.
5. **State restoration** moet de centrale identifier bewaren, anders
   start de app 's nachts opnieuw zonder verbinding (BLE-taak).
6. **BLE scantimeout ~30 s** — de zoekknop moet dit later afhandelen.
7. **`ContentUnavailableView`** bestaat op iOS 17, maar het eigen
   `EmptyState` (met knoppen) past beter bij het ontwerp.
8. **Dynamic Type** — alle fonts gebruiken `relativeTo:`; bij 200%
   moet de componentkeuze meeverhuizen (rietjeloos schalen).
9. **Toolbars** volgen het iOS-uiterlijk; alleen de achtergrond/tint
   is afgestemd op het thema.
10. **Geen HealthKit-entitlement** — bewust: geen import, geen
    `NSHealthShareUsageDescription`; de gegevens komen uit import.
11. **AltStore/SideStore hertekent** de bundle-ID bij elke installatie;
    `UserDefaults` overleeft dat hier, BLE-identiteit hoort later in
    de Keychain.
12. **Sideload zonder App Store-keuring** — achtergrondgedrag blijft
    systeemafhankelijk; de tekst in de app zegt dat eerlijk.
13. **Vier talen** (EN/NL/DE/FR) + systeemtaal, zoals Android.
14. **DE/FR zijn machine-drafts** (`needs_review` in de catalogus) en
    moeten door een moedertaalspreker worden nagekeken vóór release.

Verder, specifiek voor dit concept:

- **Geen KMP-code vandaag.** De gedeelde kern is JVM-only (java.time
  en BouncyCastle: 126 van de 168 core-bestanden leunen op JVM-API's); een
  KMP-slice is later werk en hangt af van de Mac-proef (ROADMAP O2),
  niet van dit concept.
- **Geen schema-16-pariteit.** De database is bewust de
  drie-tabellen-subset hierboven; pariteit met het Android-schema is
  geen doel van dit concept.
- **Gratis Apple-ID en Background Modes:** de capability kan in Xcode
  ogenschijnlijk aangevinkt worden, maar het provisioning-profiel van
  een gratis team geeft geen recht op echt gedrag in de achtergrond
  (geen `bluetooth-central`-achtergrondsessies). Daarom is er in dit
  concept bewust géén background mode gedeclareerd: voorgrond-only,
  zoals de Watch-tab eerlijk zegt. Plus de 7-dagen-signering hierboven.
- Geen BLE-protocolverkeer vandaag; FIT-import is alleen
  header-herkenning met een weigering; GPX/TCX leveren alleen een
  samenvatting (geen trackpunten in de database); track/sets/laps uit
  een open-format backup worden genegeerd; de readiness-ring toont
  "–" omdat readiness geen veld in de subset is; en de taalkeuze in
  de app geldt direct voor datums/getallen, terwijl de
  catalogusteksten pas na een herstart volledig meeschakelen
  (`AppleLanguages`).

## Tests

`CercisTests/OpenFormatImporterTests.swift` (open-format: toevoegen,
vervangen-op-identiteit, verkeerd formaat/versie, corrupt bestand,
record zonder identiteit, gebundelde fixture, demo-seed) en
`FileImportTests.swift` (GPX-/TCX-samenvatting, FIT-headerweigering,
lege GPX) en `WatchDiagnosticsModelTests.swift` (BLE-diagnostiek met een
fake centrale). Draaien op de Mac met **⌘U** (XcodeGen-scheme) of via
het package-scheme **CercisKitTests** / `swift test --package-path ios`;
in deze omgeving is alleen statisch gecontroleerd (JSON/fixture-logica
in Python nagekrekend) — de XCTest-code zelf is hier niet gecompileerd.
