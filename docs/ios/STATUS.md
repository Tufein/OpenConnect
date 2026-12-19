# iOS-concept — status (eerlijk, per onderdeel)

Stand van het iOS-concept in deze branch (`feat/ios-concept-2026-12-12`,
PR #224, **draft**). Base is `origin/main` (`5ccf58d`); het concept telt
40 bestanden onder `ios/` (samen met de overige conceptbestanden 47
paden ten opzichte van `origin/main`). Zie ook `ios/README.md`,
`docs/IOS-PHASE0.md` en `docs/IOS-DESIGN.md`.

> **Niets hier is gecompileerd of op een iPhone gedraaid.** Deze
> omgeving heeft geen Swift/Xcode. "Hier geverifieerd" betekent dus
> uitsluitend: code gelezen en statisch gecontroleerd met scripts
> (`python3 tools/check_ios_concept.py`, `plistlib`, grep). Alles onder
> "Mac-only" is nog echt te doen — zie [MAC-CHECKLIST.md](MAC-CHECKLIST.md).

De statische controle (`tools/check_ios_concept.py`) rapporteert onder
meer: alle paden uit `ios/Cercis/project.yml` én `ios/Package.swift`
bestaan (en `CercisApp.swift`/`Resources/Info.plist` zijn uitgesloten
van de `CercisKit`-package-target); de `Localizable.xcstrings` heeft 95
sleutels met identieke EN/NL-sets en dezelfde sleutels in DE/FR; alle
85 in de Swift-code gebruikte lokalisatiekeys staan in de catalogus;
geen verboden imports/aanroepen (HealthKit, UserNotifications, MusicKit,
URLSession) in de productiecode; geen `android/`-pad in de diff ten
opzichte van `origin/main...HEAD`; `Info.plist` en
`PrivacyInfo.xcprivacy` parsen met `plistlib` en
`NSBluetoothAlwaysUsageDescription` is aanwezig.

## Getest / niet getest

| Onderdeel | Hier geverifieerd (statisch/scripts) | Mac-only te verifiëren | Bekende beperking |
| --- | --- | --- | --- |
| Project-config | `project.yml` gelezen; checker: de genoemde paden (`Cercis`, `Cercis/Resources/Info.plist`, `CercisTests`) bestaan; bundle-id tijdelijk `com.tufein.tube.app.uitests` (testbundle `com.tufein.tube.app.uitests.cercistests`), hergebruik van bestaand App ID van team `87AUAV66A3` wegens de Personal Team-limiet, met terugkeer naar `nl.tufein.cercis` zodra er ruimte is (`project.yml` + `xcodegen generate`); deployment iOS 17.0 in de tekst; SDK-verwijzing `libsqlite3.tbd` is geen repo-pad | `xcodegen generate`, project openen in Xcode, signing met eigen Apple ID: of Xcode het bestaande App ID zonder nieuw slot hergebruikt en of terugkeer naar `nl.tufein.cercis` daarna lukt | Gegenereerde `Cercis.xcodeproj` is bewust niet gecommit; `project.yml` is de bron van waarheid |
| Shell / tabs | Structuur gelezen: `CercisApp`/`RootView` met drie tabs (Today, Watch, Settings), elk een `NavigationStack`; activiteitdetail als push vanuit Today | ⌘R op een echte iPhone (of simulator voor de schil), navigatie aantikken | Niet gecompileerd; een type- of API-fout kan pas op de Mac zichtbaar worden |
| Thema | Theme-tokens (EDITORIAL/OLIVE, dark/light) en typografie-slots in code gelezen; componenten zijn vertalingen van de Android-componenten | Visueel beoordelen op apparaat/simulator, Dynamic Type op 200% | Eigen fonts (Instrument Serif, IBM Plex Sans) zijn nog niet gebundeld; systeem-fallback |
| SQLite-wrapper | `SqliteWrapper`/`TodayStore` gelezen: dunne `sqlite3`-C-wrapper op systeem-`libsqlite3`, WAL, `schema_subset=1`-marker | Compilatie/linken, database openen en schrijven op het apparaat | Bewuste subset van drie tabellen (`activity_summary`, `daily`, `sleep`); **geen schema-16-pariteit** met Android |
| Open-format-import | Importercode en fixture (`CercisTests/Fixtures/backup-sample.json`) aanwezig; weigerlogica (ander formaat/hogere versie) in code gelezen; transactie- en vervang-op-identiteit-gedrag in code beschreven | ⌘U (`OpenFormatImporterTests`), daarna een echte backup importeren via de app | Leest alleen de drie subset-tabellen; overige recordsoorten uit het open formaat worden bewust genegeerd |
| GPX/TCX-summary | Importercode gelezen: één samenvattende activiteit met stabiele id | ⌘U (`FileImportTests`), echte GPX/TCX-bestanden importeren | Alleen samenvatting (naam/start/duur/afstand/hoogte); geen trackpunten in de database |
| FIT-melding | Headerherkenning en de "nog niet ondersteund"-melding in code en catalogus | FIT-case in ⌘U en met een echt FIT-bestand | **Geen FIT-parse**; FIT wordt alleen herkend en geweigerd |
| Demo-seed | Seedcode gelezen (12 voorbeeldactiviteiten + 14 dagen daily/sleep); README beschrijft dat uitzetten alleen demorijen verwijdert | Demo aanzetten, Today bekijken, demo uitzetten | Demodata is als "Voorbeelddata" gelabeld en moet als zodanig herkenbaar blijven |
| Today | Views/code gelezen; alle gebruikte keys staan volgens de checker in de catalogus | Visueel op apparaat, vullen via demo/import, grote Dynamic Type | Readiness-ring toont "–" (readiness is geen veld in de subset); catalogusteksten schakelen pas na een herstart volledig mee (`AppleLanguages`) |
| Settings | Views/code gelezen (taal, uiterlijk, demo, import, licenties, over sync); keys gecontroleerd door de checker | Taal- en uiterlijkkeuze wisselen en herstarten | Idem taalherstart-hierboven; achtergrond-sync-schakelaar bewust disabled |
| Watch-diagnostiek BLE | `WatchDiagnostics`/`MultiLink` gelezen: scan, connect/disconnect, state-mapping, log (max 40 regels); expliciet **geen** service-discovery, geen notificaties aanzetten, **geen writes en geen Garmin-protocolbytes**; geen HealthKit/netwerk/notificaties in de productcode | Echte proef met Fenix 8: Bluetooth-permissie, scannen, verbinden, log kopiëren; daarna `docs/IOS-PHASE0.md` §3.3–3.9 | Alleen diagnostiek — **geen bewezen Garmin-handshake, geen sync**. Achtergrond-sync is op een gratis team niet beschikbaar (voorgrond-only; geen Background Modes, geen state restoration) |
| Lokalisatie, 4 talen | Checker: 95 sleutels; EN en NL volledig (`translated`), DE en FR met dezelfde 95 sleutels maar `needs_review`; 85 gebruikte keys allemaal in de catalogus | Taalwissel op apparaat (incl. herstart), DE/FR nalezen door een moedertaalspreker | **DE/FR zijn machine-drafts** (`needs_review`) en mogen zo niet als definitief gepresenteerd worden |
| XCTest-cases | Code aanwezig en geteld: `OpenFormatImporterTests` (8), `FileImportTests` (5), `WatchDiagnosticsModelTests` (**19**); totaal 32 testfuncties; fixture gebundeld | ⌘U op de Mac; uitkomsten terugsturen | **Niet hier gedraaid** — er is geen Swift-toolchain; groen/rood is onbekend tot de Mac-run |
| Privacy-manifest | `PrivacyInfo.xcprivacy` en `Info.plist` parsen met `plistlib` (checker); geen tracking, geen dataverzameling, geen netwerk in het manifest | Xcode-privacyrapport / tegenlezen bij een eventuele distributie | Manifest beschrijft de bedoeling; zegt niets over gedrag dat alleen op een apparaat zichtbaar is |
| Spike-reparaties | Gerapporteerde reparaties in `ios/Spike/` nagelopen: `CBError` vs. `CBATTError` gescheiden, idempotente `start()`; `MultiLink.swift`-UUID's ongewijzigd t.o.v. de Kotlin-versie | Spike bouwen/draaien volgens `ios/Spike/README.md` en het Phase 0-protocol | Spike blijft een aparte wegwerp-app; de productiediagnostiek is bewust kleiner (geen discovery/notificaties/writes) |

## Expliciet níét waar, hoe verleidelijk ook

- **Geen KMP-code.** Er is geen gedeelde Kotlin-code voor iOS; de
  concept-app is Swift. Een KMP-slice hangt af van de Mac-proef
  (`docs/IOS-PHASE0.md` §2), niet van dit concept.
- **Geen schema-16-pariteit.** De database is de drie-tabellen-subset.
- **Geen BLE-protocolbytes, geen handshake, geen sync.** De
  Watch-tab doet diagnostiek (scan/connect/log) en verder niets.
- **Geen achtergrond-sync** in dit concept: de iOS-app is
  foreground-only; geen Background Modes, geen state restoration. Met
  een gratis Apple-ID geeft het provisioning-profiel daar toch geen
  echt achtergrondgedrag bij. App moet minstens elke 7 dagen opnieuw
  gesigneerd/geïnstalleerd worden.
- **Niets gecompileerd, niets op een iPhone gezien.** Zie de
  Mac-checklist voor de eerste echte run.
