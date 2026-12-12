# iOS-concept — Mac-checklist voor de eigenaar

Exacte stappen om het concept (`feat/ios-concept-2026-12-12`, PR #224,
draft) voor het eerst echt te bouwen en draaien op je Mac. Je hebt
alleen nog niets van dit alles gezien tot je deze stappen doet: er is
hier **niets gecompileerd**.

Achtergrond en uitleg: [../../ios/README.md](../../ios/README.md) en
[../IOS-PHASE0.md](../IOS-PHASE0.md). De eerlijke stand per onderdeel
staat in [STATUS.md](STATUS.md).

Bereid voor: een Mac met Xcode 15+ (iOS 17-SDK), je eigen Apple ID
(gratis persoonlijk team is genoeg), een iPhone met iOS 17+ (kabel +
*Trust*), en — vanaf stap 6 — een Garmin Fenix 8 in de buurt, wakker,
met Bluetooth aan.

## Stappen

### ① XcodeGen installeren

```sh
brew install xcodegen
```

- **Verwacht:** `xcodegen` is beschikbaar (`xcodegen --version` werkt).
- **Bij falen:** de volledige foutregel van Terminal terugsturen.

### ② Project genereren

```sh
cd ios/Cercis
xcodegen generate
```

- **Verwacht:** `Cercis.xcodeproj` verschijnt naast `project.yml`
  (bewust niet gecommit; genereren hoort dus bij elke verse clone).
- **Bij falen:** volledige foutregel terugsturen. Controleer eerst of
  je echt in `ios/Cercis/` staat.

### ③ Openen in Xcode en signing zetten

```sh
open Cercis.xcodeproj
```

1. Selecteer het doel **Cercis**, tab **Signing & Capabilities**.
2. **Automatically manage signing** aan; kies je eigen Apple ID als
   team (gratis persoonlijk team volstaat).
3. Bundle-ID staat al goed: `nl.tufein.cercis`; deployment target:
   iOS 17 (zie `project.yml`). Bestaat die bundle-ID al bij een ander
   project, pas hem dan in `project.yml` aan en herhaal stap ②.
4. Xcode > Settings > Accounts > + als je Apple ID er nog niet in
   staat.

- **Verwacht:** geen rode signing-fout in Xcode; het doel heeft een
  geldig (gratis) team.
- **Bij falen:** screenshot of de volledige foutregel terugsturen
  (zeker als Xcode om een betaald programma vraagt — dat hoort niet
  nodig te zijn).

### ④ Draaien op een echte iPhone (⌘R)

1. Kies je iPhone als run-bestemming.
2. Druk op **⌘R**.
3. Sta de Bluetooth-permissie toe als iOS daarom vraagt ("Cercis uses
   Bluetooth to find and connect to your Garmin watch for
   diagnostics…" — die tekst hoort eerlijk te zijn: diagnostiek wél,
   sync nog niet).

- **Verwacht:** de app start met drie tabs (Today / Watch /
  Settings). De simulator volstaat voor de schil, maar Bluetooth doet
  op een simulator niets — voor stap ⑥ is een echte iPhone nodig.
- **Bij een compileerfout:** stuur de **volledige foutregel**
  terug (bestand + regel + melding), niet alleen een screenshot van
  het rode kruis. Dat is het enige waardevolle van deze stap.
- **Wat zeker níét werkt:** achtergrond-sync. Er is bewust geen
  Background Modes-capability gedeclareerd en een gratis team geeft
  er ook geen recht op. De app is voorgrond-only en de
  achtergrond-schakelaar in de Watch-tab staat daarom disabled.
  Met een gratis Apple ID moet de app minstens elke **7 dagen**
  opnieuw gesigneerd/geïnstalleerd worden vanuit Xcode, anders start
  hij niet meer.

### ⑤ Tests draaien (⌘U)

Druk op **⌘U** in Xcode (simulator volstaat; de tests gebruiken een
in-memory database).

- **Verwacht:** alle tests groen, waaronder `OpenFormatImporterTests`
  (8), `FileImportTests` (5) en `WatchDiagnosticsModelTests` (19).
- **Bij falen:** stuur de naam van de falende test(s) plus de
  volledige foutregel/assertion terug. Eén rode test is informatie,
  geen ramp — maar zonder de exacte melding kunnen we er niets mee.

### ⑥ Watch-diagnostiek: scannen en verbinden met de Fenix 8

1. Open de **Watch**-tab in de app.
2. Zorg dat de Fenix 8 binnen een meter ligt, wakker is (scherm aan)
   en Bluetooth aan heeft. Gekoppeld aan de Android-telefoon mag,
   maar die bepaalt mede wat er gebeurt (zie stap ⑦).
3. Tik op zoeken/scannen, wacht tot het horloge in de lijst staat
   (RSSI zichtbaar), en tik op verbinden.
4. Kopieer het diagnostieklog uit de app (knop in de Watch-tab).

- **Verwacht:** scan vindt (of vindt niet — dat is ook een uitkomst)
  het horloge; verbinden lukt of geeft een foutregel met reden in
  het log. Er worden **geen Garmin-protocolbytes** gestuurd en er
  vindt geen sync plaats; dit is diagnostiek, geen koppeling.
- **Bij falen:** het volledige log kopiëren en terugsturen, plus wat
  er op het horlogescherm stond (foto als er een prompt/code is).

### ⑦ Phase 0-proef (§3.3–3.9 van docs/IOS-PHASE0.md)

Voer nu volgens [../IOS-PHASE0.md](../IOS-PHASE0.md) §3.3 t/m §3.9
uit: route A (horloge vraagt de telefoon) en route B (telefoon vraagt
het horloge), de uitkomst van de Background Modes-capability met een
gratis team, alle `CBError`- én `CBATTError`-codes met domein en
nummer (nooit mengen — zie de twee tabellen in §3.5), en foto's van
het horlogescherm bij koppelprompts.

- **Verwacht:** een ingevulde beslisboom (§3.7): scan gezien of niet,
  verbinding wel/niet, services/characteristics, MultiLink-paren,
  notificaties — of een eerlijke "hier stopte het" met logs.
- **Bij falen:** niet blijven proberen met andere instellingen;
  logs + foto's + uitkomst van stap 0 (§3.2) terugsturen. §3.8 zegt
  precies wat er terug moet, §3.9 wat níét.

### ⑧ Logs en uitkomsten terugsturen

Stuur terug: het diagnostiek-/spike-log, de ⌘U-uitslag (stap ⑤),
eventuele compileerfouten als volledige regel (stap ④), de
Background-Modes-uitkomst en de Phase 0-notities uit §3.8, inclusief
foto's van het horlogescherm. Zonder persoonlijke gegevens: als er
toch iets gevoeligs in een log staat, plak dat stuk eerst weg
(§3.9).

### ⑨ Optioneel: IPA + AltStore/SideStore

Alleen als stappen ④–⑥ werken en je wilt sideloaden in plaats van
via Xcode installeren:

- Bouw een IPA vanuit Xcode (Product > Archive / export) of via de
  AltStore/SideStore-route uit `ios/README.md`.
- **Verwacht:** installatie lukt, maar met een gratis team/signering
  geldt opnieuw: **7-dagen-signering** — herinstallatie/hertekening
  is nodig vóórdat de app niet meer start.
- **Beperking:** AltStore/SideStore hertekent de bundle-ID bij elke
  installatie. `UserDefaults` overleeft dat hier; BLE-identiteit
  hoort later in de Keychain (bekende beperking, zie
  [STATUS.md](STATUS.md)).
- **Bij falen:** volledige foutmelding van AltStore/SideStore
  terugsturen, inclusief welke stap (exporteren, tekenen,
  installeren) faalde.
