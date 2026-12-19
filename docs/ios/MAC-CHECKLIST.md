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
met Bluetooth aan. Voer commando's uit vanuit de repo-root tenzij
hieronder een `cd` staat.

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
3. Bundle-ID staat tijdelijk op `com.tufein.tube.app.uitests`
   (testbundle: `com.tufein.tube.app.uitests.cercistests`), zie
   `project.yml` regel 27 en 41; deployment target: iOS 17. Dit is een
   bestaand App ID van je Personal Team (team-id `87AUAV66A3`),
   hergebruikt omdat de limiet van 10 nieuwe App IDs per rollende 7 dagen
   bereikt is; zo hoeft Xcode geen nieuw App ID aan te maken. Let op:
   installeren overschrijft de bestaande installatie/app-container van dat
   App ID. Later, zodra er weer ruimte is, terug naar het eigen id: zet in
   `ios/Cercis/project.yml` regel 27 `nl.tufein.cercis` (en regel 41
   `nl.tufein.cercis.tests`) en herhaal stap ② (`xcodegen generate`).
   Bestaat die bundle-ID al bij een ander project, pas hem dan in
   `project.yml` aan en herhaal stap ②.
4. Xcode > Settings > Accounts > + als je Apple ID er nog niet in
   staat.

- **Verwacht:** geen rode signing-fout in Xcode; het doel heeft een
  geldig (gratis) team.
- **Bij falen:** screenshot of de volledige foutregel terugsturen
  (zeker als Xcode om een betaald programma vraagt — dat hoort niet
  nodig te zijn).

### FAQ: App ID limit reached (free Apple ID)

Krijg je bij stap ③ deze meldingen?

> Communication with Apple failed. Your maximum App ID limit has been
> reached. You may create up to 10 App IDs every 7 days.
>
> No profiles for 'nl.tufein.cercis' were found: Xcode couldn't find any
> iOS App Development provisioning profiles matching 'nl.tufein.cercis'.

Die melding gaat over het eigen (toekomstige) id `nl.tufein.cercis`; met
het tijdelijke hergebruikte App ID in `project.yml`
(`com.tufein.tube.app.uitests`, zie stap ③) hoort deze specifieke
profilefout voor `nl.tufein.cercis` niet meer op te treden. Dat is één
oorzaak: je gratis Personal Team zit aan de limiet van 10 nieuwe App IDs
per rollende 7 dagen. Daardoor maakt Xcode geen nieuw App ID voor
`nl.tufein.cercis` aan en is er dus ook geen ontwikkelingsprofiel. Het is
geen fout in het project of de code.

- **Route 1 — nu testen zonder limiet (iOS-simulator):** de simulator
  heeft geen App ID of signing nodig. Open in Xcode `Cercis.xcodeproj`
  (scheme **Cercis**; na stap ②, vanuit de repo-root:
  `open ios/Cercis/Cercis.xcodeproj`) of `ios/Package.swift` (scheme
  **CercisKitTests**; vanuit de repo-root:
  `open -a Xcode ios/Package.swift`). Klik in de toolbar op de
  destination-kiezer (of menu **Product > Destination**) en kies een
  **iOS-simulator** (bijv. een iPhone met iOS 17+), niet *My Mac*. Druk
  daarna op **⌘U** (tests, beide schemes) of **⌘R** (app, scheme
  **Cercis**). Zie stap ⑤ en ④; de simulator volstaat voor schil,
  import, demo-seed en tests, maar niet voor Bluetooth-diagnostiek.
- **Route 2 — bestaand App ID hergebruiken:** zoek de bundle-ID van
  een oud project van je eigen (gratis) team waarvan het App ID al
  bestaat:
  - open het oude project in Xcode en kijk bij het target onder
    **Signing & Capabilities** naar **Bundle Identifier**; of
  - open in Xcode **Window → Devices and Simulators**, selecteer links
    je iPhone en kies **Show Provisioning Profiles…** (Xcode 15/16-vorm;
    in oudere Xcode-varianten staan profielen onder
    **Xcode → Settings → Accounts** bij je Apple ID). Kies daar een
    profiel voor je bestaande bundle-ID; of
  - bekijk in Finder het pad
    `~/Library/Developer/Xcode/UserData/Provisioning Profiles/`
    (de locatie sinds Xcode 8; de map kan leeg zijn als Xcode de
    profielen zelf beheert). De bestanden heten `<UUID>` of
    `<UUID>.mobileprovision`. De leesbare profielinhoud haal je
    bijvoorbeeld in Terminal op met
    `security cms -D -i "$HOME/Library/Developer/Xcode/UserData/Provisioning Profiles/<bestandsnaam>" | plutil -p -`
    (vul `<bestandsnaam>` in als `<UUID>` of `<UUID>.mobileprovision`);
    de bundle-ID staat in `Entitlements` onder `application-identifier`
    als `<Team-ID>.<bundle-id>` (controleer dat de Team-ID je eigen
    team is; het deel ná de Team-ID is de Bundle Identifier; een
    wildcard `*` is geen bestaande expliciete App ID).
  Nu staat in `ios/Cercis/project.yml` regel 27 al tijdelijk
  `PRODUCT_BUNDLE_IDENTIFIER: com.tufein.tube.app.uitests` (bestaand App ID
  van team `87AUAV66A3`, hergebruikt wegens de limiet), en op regel 41
  voor de testbundle `com.tufein.tube.app.uitests.cercistests`. Wil je een
  ander bestaand App ID uit je eigen team gebruiken, pas dan regel 27 (en
  zo nodig regel 41) aan en genereer opnieuw met stap ②. (In Xcode kan het
  ook onder doel **Cercis** > **Signing & Capabilities** > **Bundle
  Identifier**, maar een latere `xcodegen generate` overschrijft dat weer;
  `project.yml` is de bron.)
  **Terug naar het eigen id** zodra de Personal Team-limiet weer ruimte
  heeft: zet regel 27 terug op `nl.tufein.cercis` en regel 41 op
  `nl.tufein.cercis.tests`, en draai opnieuw `xcodegen generate`. **Let
  op:** installeren met een hergebruikt bundle-ID vervangt/overschrijft de
  bestaande installatie met die bundle-ID (inclusief diens
  app-container/opslag); kies er één die je niet meer nodig hebt.
- **Waarom opruimen via developer.apple.com hier niet werkt:** de
  webpagina voor **Certificates, Identifiers & Profiles** is voor een
  gratis Personal Team niet toegankelijk. Op
  `developer.apple.com/account/resources/identifiers/list` krijg je
  (ingelogd met je gratis Apple ID) de melding "Access Unavailable —
  This resource is only for developers enrolled in a developer program
  or members of an organization's team in a developer program."
  Web-toegang tot App IDs hebben alleen ontwikkelaars in een betaald
  Developer Program of leden van een organisatieteam in een developer
  program; voor een Personal Team beheert Xcode de App IDs uitsluitend
  via automatic signing. Oude App IDs verwijderen is via die website
  dus geen opruimroute. Wat wél kan:
  - **bestaande App IDs blijven bruikbaar** na het bereiken van de
    limiet, via hun eigen bundle-ID (automatic signing hergebruikt het
    bestaande App ID; zie Route 2);
  - **wachten:** de limiet is 10 **nieuwe** App IDs per rollende 7
    dagen; wacht tot er weer ruimte is (het oudste aanmaakmoment komt
    na 7 dagen vrij);
  - **een bestaand bundle-ID hergebruiken** (Route 2);
  - **in de simulator testen** zonder App ID of signing (Route 1).
  Wil je tóch web-toegang tot **Certificates, Identifiers & Profiles**,
  dan kan dat alleen met een betaald Apple Developer Program
  (€99/jaar; prijs kan per regio verschillen). Dat is voor dit concept
  niet nodig.
- **AltStore/SideStore:** die gebruiken hetzelfde team en dus dezelfde
  limiet; sideloaden of hertekenen lost dit niet magisch op.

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
- **Wat zeker níét werkt:** achtergrond-sync. De iOS-app is
  foreground-only; geen Background Modes, geen state restoration. Er is
  bewust geen Background Modes-capability gedeclareerd en een gratis
  team geeft er ook geen recht op. De achtergrond-schakelaar in de
  Watch-tab staat daarom disabled. Met een gratis Apple ID moet de app
  minstens elke **7 dagen** opnieuw gesigneerd/geïnstalleerd worden
  vanuit Xcode, anders start hij niet meer.

### ⑤ Tests draaien (⌘U) — app-route en package-route

**App-route (XcodeGen-scheme):** druk in Xcode op **⌘U** (simulator
volstaat; de tests gebruiken een in-memory database). Dit draait
`CercisTests` tegen de app-target uit `project.yml`.

**Package-route (alleen tests, zonder de app te bouwen):** vanuit de
repo-root (sta je na stap ② nog in `ios/Cercis`, ga dan eerst terug met
`cd ../..`):

```sh
open -a Xcode ios/Package.swift     # of: xed ios/
```

Kies in Xcode het scheme **CercisKitTests**, kies een **iOS-simulator**
als run-bestemming (niet *My Mac*: de library importeert UIKit en is
iOS-only) en druk op **⌘U**. `swift test --package-path ios` werkt hier
niet: de SwiftPM-commandoregel bouwt voor de macOS-host, waar UIKit
ontbreekt.

- **Verwacht:** alle tests groen, waaronder `OpenFormatImporterTests`
  (8), `FileImportTests` (5) en `WatchDiagnosticsModelTests` (19) —
  32 testfuncties totaal, in beide routes. De fixture
  `backup-sample.json` wordt in de app-route via `Bundle(for:)` geladen
  en in de package-route via `Bundle.module`; faalt alleen
  `testBundledFixtureImports` met "backup-sample.json moet in de
  testbundel zitten", dan mist de fixture in die testbundel.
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

- **Route:** bouw in Xcode **Product > Archive** (doel `Cercis`, echte
  iPhone of *Any iOS Device*), exporteer vanuit Organizer via
  **Distribute App > Development**, of verpak de `.app` uit de archive
  in een map `Payload/` en zip die map als `.ipa`. Installeer de `.ipa`
  via AltStore of SideStore; die tekenen de app met je eigen Apple-ID
  opnieuw op het toestel. Zie ook [../../ios/README.md](../../ios/README.md),
  sectie "Optioneel: IPA + AltStore/SideStore".
- **Verwacht:** installatie lukt, maar met een gratis team/signering
  geldt opnieuw: **7-dagen-signering** — herinstallatie/hertekening
  is nodig vóórdat de app niet meer start. AltStore/SideStore kunnen
  dat automatisch doen als ze de Mac op hetzelfde netwerk zien.
- **Beperking:** AltStore/SideStore hertekent de bundle-ID bij elke
  installatie. `UserDefaults` kan dan wegvallen; BLE-identiteit
  hoort later in de Keychain (bekende beperking, zie
  [STATUS.md](STATUS.md)).
- **Bij falen:** volledige foutmelding van AltStore/SideStore
  terugsturen, inclusief welke stap (exporteren, tekenen,
  installeren) faalde.
