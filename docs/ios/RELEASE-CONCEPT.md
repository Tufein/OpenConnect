# iOS-concept — wat deze "release" is (en niet is)

Dit document hoort bij de concept-branch `feat/ios-concept-2026-12-12`
(PR #224, **draft**, niet mergen). Het is een eerlijke routebeschrijving
voor een concept dat als **bouwbaar-beoogd op de Mac** in de repo
staat — niet als gebouwde of bewezen app.

De stand per onderdeel staat in [STATUS.md](STATUS.md); de exacte
Mac-stappen staan in [MAC-CHECKLIST.md](MAC-CHECKLIST.md) en
[ios/README.md](../../ios/README.md).

## Wat dit concept wél is

- Een complete, op de Mac te genereren en (hopelijk) te bouwen
  SwiftUI-app: XcodeGen-project (`project.yml`, bundle-id tijdelijk
  `com.tufein.tube.app.uitests` — hergebruikt bestaand App ID van Personal
  Team `87AUAV66A3` wegens de App-ID-limiet; testbundle
  `com.tufein.tube.app.uitests.cercistests`; later terug naar
  `nl.tufein.cercis` zodra er ruimte is, via `project.yml` +
  `xcodegen generate` — iOS 17), drie tabs (Today / Watch / Settings),
  EDITORIAL-thema met OLIVE-palet, en alle componenten uit de codebase.
- Echte lokale werking in de code: SQLite-opslag (drie-tabellen-
  subset), open-format-import (JSON v1), GPX/TCX-samenvattingen,
  FIT-headerherkenning met eerlijke weigering, en een demo-seed.
- Watch-**diagnostiek**: scannen, verbinden, Bluetooth-state en een
  kopieerbaar log. De gerepareerde spike (`ios/Spike/`) blijft apart
  staan voor de Phase 0-proef.
- 95 lokalisatiekeys (EN/NL vertaald; DE/FR als `needs_review`-draft),
  een privacy-manifest, 32 XCTest-functies in code (waarvan 19
  Watch-diagnostiekmodtests), en `tools/check_ios_concept.py` als
  statische controle die ook in deze omgeving groen draait.

## Wat dit concept níét is

- **Geen geïnstalleerde app.** Er is niets gecompileerd, ondertekend
  of geïnstalleerd; er is geen IPA in de repo en geen bewijs dat de
  code compileert. De eerste build gebeurt op de Mac van de eigenaar
  (checklist stap ④).
- **Geen bewezen Garmin-handshake of sync.** Er worden geen
  Garmin-protocolbytes gestuurd; er is geen discovery, geen
  notificaties aanzetten en geen bestandsoverdracht in de
  productiediagnostiek. Of het horloge een niet-Garmin-centrale
  accepteert, moet de Phase 0-proef (`docs/IOS-PHASE0.md` §3) nog
  uitwijzen.
- **Geen KMP** en geen gedeelde kern met Android. De concept-app is
  Swift-only; een KMP-slice is pas aan de orde na de Mac-proef.
- **Geen volledige pariteit** met de Android-app: geen schema-16,
  geen trackpunten/sets/laps, geen FIT-parse, geen achtergrond-sync,
  geen HealthKit, geen netwerk, geen notificaties, DE/FR nog door
  een moedertaalspreker na te kijken.

## Installatie- en testroute

1. Statisch, overal: `python3 tools/check_ios_concept.py` moet PASS
   geven (repo-root of worktree-root).
2. Op de Mac: [MAC-CHECKLIST.md](MAC-CHECKLIST.md) stap voor stap —
   `brew install xcodegen` → `xcodegen generate` → Xcode + eigen
   Apple ID → ⌘R op een echte iPhone → ⌘U voor de XCTests →
   Watch-diagnostiek met de Fenix 8 → Phase 0-proef §3.3–3.9 →
   logs terugsturen. Optioneel daarna IPA + AltStore/SideStore
   (7-dagen-signering, herinstallatie nodig).
3. Pas met de uitkomsten van die Mac-run kan iets als "werkt" gezegd
   worden — en alleen voor precies het stuk dat dan groen was.

## Scope-indeling: a / b / c

Kort, op basis van de fasering in `docs/IOS-PHASE0.md` en
`docs/IOS-DESIGN.md`:

- **a — vandaag (dit concept):** de waarneembare schil plus echte
  lokale opslag en import, Watch-diagnostiek in plaats van sync,
  eerlijke teksten over alles wat níét kan, statische verificatie en
  de Mac-checklist. Niets hiervan beweert een bewezen horloge-sync.
- **b — binnenkort / deze week, ná de Mac-proef:** de Phase
  0-poort openen of juist sluiten op basis van echte logs
  (koppelroutes A/B, CBError-codes, Background-Modes-uitkomst).
  Als de poort opengaat: de kleinste KMP-slice uit Fase 0 §2 bouwen
  (`suspend`-richting, zone-seam) en een echte CoreBluetooth-pipe
  met handshake; pas dan heeft "sync" betekenis. Als de poort
  sluit: concept blijft een schil-met-import en de bevinding gaat
  naar de planning.
- **c — later:** volledige pariteit (schema-16, trackpunten, FIT-
  parse), eventueel achtergrondgedrag (dan met een betaald team en
  Background Modes/state-restoration), DE/FR-review door
  moedertaalsprekers, gebundelde fonts, en pas daarna
  distributievorm-keuzes (AltStore/SideStore versus ooit een
  keuringstraject).

De iOS-app is foreground-only; geen Background Modes, geen state restoration.
