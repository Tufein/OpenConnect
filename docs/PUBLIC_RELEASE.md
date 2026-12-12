# De weg naar 1.0: afvinklijst, proefronde en terugdraaiplan

> **Historische lijst, nog steeds de bewijslijst.** Dit bestand is geschreven voor 1.0 en blijft de go/no-go van die
> release en de proefronde T1 tot en met T17. Sinds v2.0.0 is 1.0 allang uit; dezelfde proefstappen en het uitgevoerde
> register zijn de bewijslijst voor de poorten van 2.0 en 3.0 in [ROADMAP.md](ROADMAP.md). De vakjes hieronder zijn niet
> met terugwerkende kracht aangevinkt.

Het plan van nu staat in [ROADMAP.md](ROADMAP.md). Dit bestand is de lijst die je afvinkt. **1.0 ging uit op verzoek van
de eigenaar, voordat elk vakje van de zeven poorten (paragraaf 1) groen was; de vakjes zijn niet met terugwerkende kracht
aangevinkt.** Een vakje gaat pas aan met bewijs: een link naar de pull request, een testnaam, of een regel in de
proefronde (paragraaf 2) met datum en versie.

Stand op 2026-12-12, na v2.9.1: op 2026-12-03 en 2026-12-04 heeft de maker de proefronde van tien onderdelen op kandidaat v2.0.0-rc.5 gedaan, met een echte fenix 8 (software 24.20, protocol 151), een Oura Ring 4 Ceramic en een telefoon SM-G938B/DS op Android 17; alle tien onderdelen zijn geslaagd (zie paragraaf 2). Die tien onderdelen zijn **smaller dan de volledige T1-T17-lijst**: T1, T2, T3, T5, T6, T8, T11, T13 (alles wissen), T14 (thema's, iconen, lettergrootte, TalkBack) en T15 (USB) zaten er niet of maar deels in. Daarna zijn v2.0.0, v2.1.0, v2.2.0, v2.3.0, v2.4.0 (uitgebracht 2026-12-11), v2.4.1, v2.5.0, v2.6.0, v2.7.0, v2.9.0 en v2.9.1 als stabiele releases uitgekomen; de huidige lijn is **v2.9.1 (stabiel)**. v2.9.1 is een patchrelease die alleen de OWN_APP-logruis dempt (#220): eigen meldingen (live hartslag, ongeveer 1× per seconde) krijgen nog één samenvattingsregel en tellen niet meer mee als held back, zodat de echte redenen zichtbaar blijven; het doorsturen zelf verandert niet. Het syncfundament dat sinds v2.9.0 op main groeide (M2 PR-A/PR-B/C1–C3/D1, #216/#217/#219/#221/#222 en C1 3f39095) zit meegebundeld maar staat standaard uit en heeft nog geen bediening in de app (D2-UI volgt); de B3-nachtproef (T18) blijft open en B3 blijft *Experimenteel*. v2.9.0 is een 3.0-fundamentrelease zonder nieuwe functies en zonder gedragswijziging: het syncprotocol en dreigingsmodel (M1, #211, PROPOSED-spec, nog geen sync in de app), het bevroren proefcorpus voor de coach (F8, #213) en de gouden kernset van 17 analyses (N2, #212) leggen vast wat er later gebouwd en niet stil veranderd mag worden, met nul productiecode-diff in alle drie de PR's; de B3-nachtproef (T18) blijft open en B3 blijft *Experimenteel*. De 2.x-kandidaten blijven concept en alleen de 1.x- en stabiele releases zijn openbaar. Open blijven nog USB-import (T6), scherm uit (T8), TalkBack, thema's en iconen (T14), de batterijproef (T16), een installatie uit de winkel, de controle door moedertaalsprekers (DE/FR) en de laatste echte bestanden voor kracht, zwemmen, ronden, statistieken en Training Effect. Aangevinkt is verder wat het werk van Claude alleen was: minimum Android 9 (v0.52.0), de README, `SECURITY.md`, `docs/VERSIONING.md` en het changelog (v0.53.0), plus de migratie-, back-up- en exporttests en de updaterweigering (v0.56.0). De store-variant bestaat sinds v1.13.0 als code, maar is niet gepubliceerd.

## 1. Go/no-go per poort

### G1 Echt getest
- [ ] Installeren van de APK en controle van de SHA-256 (T1)
- [ ] Eerste start, demodata, wissen (T2)
- [ ] Bestanden importeren, hetzelfde bestand twee keer geeft geen dubbele activiteit (T3)
- [x] Bijwerken over een oudere versie heen, gegevens blijven staan, en de updater onder Instellingen (T4) — **bevestigd op 2026-12-03/04 met v2.0.0-rc.5**: installatie over v1.71.0 heen met behoud van gegevens, daarna de updater gecontroleerd
- [ ] Garmin-account met een eigen sleutel (T5)
- [ ] Een Garmin-horloge over USB, bij Stefan de fenix 8 (T6)
- [x] Een Garmin-horloge over Bluetooth, bij Stefan de fenix 8 (T7) — **bevestigd door Stefan op 2026-11-28 met v1.13.12** (sync, batterij, live hartslag en meldingen: "werkt allemaal heel goed")
- [ ] Live hartslag met het scherm uit (T8)
- [x] Health Connect lezen en schrijven (T9) — **bevestigd op 2026-12-03/04 met v2.0.0-rc.5**, samen met de widgets
- [ ] Back-up, alles wissen, terugzetten (T13)
- [ ] App-vergrendeling, thema's en iconen op een echte telefoon (T14) — **deels bevestigd op 2026-12-03/04 met v2.0.0-rc.5**: app-vergrendeling werkt; thema's, iconen, lettergrootte en TalkBack zijn niet gedaan
- [ ] Een training naar het horloge via USB, `GARMIN/NewFiles` (T15) — **het Bluetooth-deel is bevestigd op 2026-12-03/04 met v2.0.0-rc.5** (training en route naar de fenix 8); de USB-route is nooit geprobeerd
- [ ] De batterijproef over een dag (T16) — **niet gemeten**; zie [PERFORMANCE.md](PERFORMANCE.md)
- [x] Meldingen van de telefoon op het horloge (T17) — **bevestigd op 2026-12-03/04 met v2.0.0-rc.5**: meldingen kwamen door; de testknop, wegvegen en een niet-gekozen app zijn niet apart genoteerd
- [ ] Oura, Claude en Gemini: elke bron is **getest** (T10 en T11) of draagt het label *Experimenteel* in de app en in de docs
- [ ] Het register in ROADMAP.md, paragraaf 7, is bijgewerkt: geen 🧪 meer zonder label in de app

### G2 Gegevens veilig
- [x] Migratietest vanaf elke uitgebrachte schemaversie (v0.56.0: `SchemaMigrationTest`, schema 1 tot en met 5, plus een bewaker voor de volgende)
- [x] Terugzettest per bron (v0.56.0: `BackupOnRealDatabaseTest` en `UserDataBackupTest`)
- [x] Volledige export (ZIP) en een test die hem weer inleest (v0.56.0: `ExportAllTest`)
- [x] De updater weigert een afwijkende SHA-256, een release zonder checksum en een andere ondertekenaar met een duidelijke melding (v0.56.0, `UpdateControllerTest`; de controle van de handtekening van een echte APK is nog niet op een toestel geprobeerd)

### G3 Sleutel en beveiliging
- [ ] De sleutel staat in GitHub-secrets (`OPENCONNECT_KEYSTORE_BASE64` en `OPENCONNECT_KEYSTORE_PASSWORD`), één release heeft ze gebruikt
- [ ] Een offline kopie van het sleutelbestand en het wachtwoord ligt bij Stefan (niet in de repository, niet in een issue)
- [ ] Het privé-conceptrelease "Signing key" is verwijderd, ná de vorige twee
- [x] `SECURITY.md` klopt met de code (herschreven in v0.53.0: optionele aanmelding, Ping/Pull-allowlist, Android-app, ondertekening)
- [ ] Privé melden van kwetsbaarheden staat aan (Stefan: Settings, Security, *Private vulnerability reporting*)
- [ ] Geen openstaande beveiligingsmeldingen van afhankelijkheden
- [x] Minimum Android op 9 gezet (Stefan, 2026-11-18, v0.52.0): sleutelwissel met een bewijsketen werkt daardoor op elke ondersteunde telefoon (zie paragraaf 4)

### G4 Kwaliteit
- [x] De 13 Dependabot-voorstellen zijn samengevoegd of met reden gesloten (v0.58.0; de gereedschapssprong naar AGP 9 en Kotlin 2.4 is een aparte klus na 1.0, zie M1 in [ROADMAP-HISTORIE.md](ROADMAP-HISTORIE.md))
- [ ] Drie CI-runs op rij groen zonder opnieuw starten, op `main`
- [x] Prestatiebudget gehaald (vijf jaar aan gegevens, openingstijd per tabblad; v0.58.0, `docs/PERFORMANCE.md`; op een telefoon nog niet gemeten)
- [x] Toegankelijkheidstests en taalpariteit staan in CI (v0.57.0: `AccessibilityAuditTest`, `LanguageParityTest`; een echte TalkBack-ronde op een telefoon blijft nodig, T14)
- [ ] Geen bekende crash of dataverlies in de issues

### G5 Begrijpelijk
- [x] README opnieuw (kort, actueel, wat is getest), met `CHANGELOG.md` en `docs/VERSIONING.md` (v0.53.0)
- [x] Installatiegids (APK, "apps installeren toestaan", controle van de SHA-256, bijwerken, ook met Obtainium): `docs/INSTALL.md`, v0.58.0
- [x] Privacyverklaring in het Nederlands en Engels, ook in de app (v0.58.0: `docs/PRIVACY.md` en Over, *Waar gegevens heen kunnen*; een test controleert elk adres in de code)
- [ ] Schermafbeeldingen van een echte telefoon
- [x] Uitleg bij de eerste start (v0.55.0)

### G6 Juridisch en naam
- [x] Alle licenties van gebruikte onderdelen zijn zichtbaar in de app (Instellingen, Over en licenties, v0.55.0)
- [x] De Garmin-disclaimer staat in de app en in de README (v0.55.0)
- [x] **Naamkeuze: Cercis** (2026-11-25, na de beschikbaarheidscontrole in [NAME.md](store/android/NAME.md); geen juridische clearance, dus voor de winkels blijft dit een voorwaarde). De pakketnaam `nl.tufein.openconnect` blijft

### G7 Verspreiding
- [x] Besluit welke kanalen: **alleen GitHub** (Stefan, 2026-11-18). Winkels komen na 1.0
- [x] De release met APK, SHA-256 en uitleg werkt (v0.58.0: vaste kop op de releasepagina met installeren, controleren en wat is getest)
- [ ] **Winkelpublicatie.** De store-variant bestaat sinds v1.13.0 als code: dezelfde app-id, zonder updater, zonder `REQUEST_INSTALL_PACKAGES` en zonder FileProvider; CI bouwt en controleert de AAB en APK. Er is **niets ingediend** bij Google Play of F-Droid. Geblokkeerd door: de juridische clearance van de naam, een Play-ontwikkelaarsaccount met testers (12 testers, 14 dagen voor een nieuw persoonlijk account), echte schermafbeeldingen en een feature graphic, en de verklaringen (gegevensveiligheid, Health Connect, voorgrondservice); voor F-Droid ook de ontbrekende `v1.13.0`-tag, de toolchain en de ondertekening. Zie [docs/store/android/](store/android/)
- [ ] Iemand die het project niet kent kan de installatiegids volgen tot een draaiende app (T1)

## 2. Proefronde op echte apparaten

Voor Stefan. Doe de stappen op je eigen telefoon en horloge, in deze volgorde (de belangrijkste eerst), en schrijf per stap het
resultaat op. Sinds v0.55.0 (mijlpaal M2, zie [ROADMAP-HISTORIE.md](ROADMAP-HISTORIE.md)) geeft Instellingen een knop **Diagnose delen**: die toont eerst de tekst
en laat sleutels, tokens, namen, gezondheidswaarden en routes weg. Plak die in een nieuwe GitHub-melding met het sjabloon
"Hardwaretest" (*Issues, New issue, Hardware trial*) en lees hem eerst zelf na.

Noteer bij elke stap de **versie van de app** (die staat in Instellingen) en de **datum**.

| ID | Stap | Verwacht | Als het misgaat |
|----|------|----------|-----------------|
| T1 | Download `openconnect-vX.Y.Z.apk` en het `.sha256`-bestand van de releasepagina. Controleer: `sha256sum -c openconnect-vX.Y.Z.apk.sha256`. Installeer en open | "OK" bij de controle, de app start, de eerste start vraagt welke apparaten je gebruikt | Schermafbeelding van de melding van Android |
| T2 | Kies je toestellen, tik **Demodata laden**, loop alle tabbladen door, wis daarna alle gegevens (Instellingen, Jouw gegevens) | Alles heeft inhoud na het laden en is leeg na het wissen, geen crash | Welk tabblad, wat je zag |
| T3 | Deel een FIT-, GPX- of TCX-bestand met Cercis (of kies het onder Jouw gegevens). Doe het **twee keer** met hetzelfde bestand | De activiteit staat er één keer, met route en grafieken | Naam van het bestand en wat er misging |
| T4 | Installeer een nieuwere release **over** de oudere heen. Daarna Instellingen, Updates: laat de updater zoeken | Gegevens en sleutels staan er nog, de updater zegt dat je bij bent of biedt de nieuwere aan | Schermafbeelding, versies voor en na |
| T5 | Maak je eigen Garmin-sleutel (zie [GARMIN.md](GARMIN.md)), plak hem onder Je toestellen, synchroniseer. Vergelijk de stappen en de slaap van **één dag** met de Garmin Connect-app | Dezelfde stappen en slaaptijd (kleine verschillen in afronding mogen), activiteiten met hun FIT-bestand | Welk getal verschilt, voor welke dag |
| T6 | Sluit je Garmin-horloge (Stefan: de fenix 8) met de kabel aan, onder Horloge: **Horloge uitlezen met een USB-kabel** | Telling van gelezen bestanden en nieuwe activiteiten, de laatste activiteit klopt met het horloge | De melding (bijvoorbeeld "antwoordde niet als opslagapparaat") |
| T7 | Koppel het horloge over Bluetooth en synchroniseer ([BLUETOOTH.md](BLUETOOTH.md)). Kijk ook of de lijst *Zoek horloge* het horloge onder zijn eigen naam toont en wat het Synclogboek bij "recognised as" zegt ([GARMIN_DEVICES.md](GARMIN_DEVICES.md)) | Activiteiten, stappen, slaap en hartslag komen binnen, het Synclogboek noemt "Horloge (Bluetooth)" | Het Synclogboek en of het horloge om een koppelcode vroeg |
| T8 | Zet op het horloge hartslag uitzenden aan, start onder Horloge **Live hartslag**, zet het scherm uit en loop tien minuten. Open daarna de app en sla op als activiteit | De melding bleef staan en telde door, de opgeslagen activiteit heeft de tien minuten | Of de melding verdween en na hoeveel minuten |
| T9 | Zet Health Connect aan (Instellingen, Health Connect), sta de rechten toe. Schrijf een activiteit weg en lees stappen en slaap terug | De activiteit staat in Health Connect, geen dubbel geteld, de dagen zijn aangevuld | Welke rechten Android toonde en weigerde |
| T10 | **Alleen met een Oura Ring:** log in met je eigen Oura-toepassing, synchroniseer, open het Oura-tabblad en het Dag-tabblad van Inzichten. Vergelijk paraatheid en slaapscore met de Oura-app voor dezelfde dag | Dezelfde scores | De foutmelding en op welke stap |
| T11 | Voeg een eigen Claude- of Gemini-sleutel toe, vraag een weekverslag en één vraag aan de coach | Een antwoord in je taal; de coach ziet alleen planweken met geplande/werkelijk gelopen afstand en het huidige voorstel, nooit GPS, notities of werk-outteksten | De foutmelding |
| ~~T12~~ | **Vervallen sinds v1.8.3**: de WHOOP-band en de Hume Band zijn uit de app; eerder opgeslagen dagen blijven leesbaar | — | — |
| T13 | Maak een back-up (Back-up en herstel), wis alle gegevens, zet de back-up terug | Alle activiteiten, dagen en nachten zijn terug, de sleutels niet (die moet je opnieuw invoeren) | Wat ontbreekt |
| T14 | Zet App-vergrendeling aan, kies een ander app-icoon, wissel twee thema's, zet de lettergrootte van Android op de grootste stand | De vergrendeling vraagt om je vinger of schermcode, het icoon wisselt, geen afgesneden tekst | Schermafbeelding waar het knelt |
| T15 | Kopieer een training van je plan naar het horloge (USB, `GARMIN/NewFiles`) en open hem op het horloge | De training staat in de lijst en start | Of het horloge hem weigert, met de naam van het bestand |
| T16 | Laat de app een dag draaien met je bronnen aan (Garmin, eventueel Oura) en een uur *Live hartslag*. Open daarna Android, Instellingen, Batterij, Cercis | Een batterijverbruik dat je niet hoeft op te merken (Android toont het in procenten en per uur) | Het percentage en wat je aan had staan |
| T17 | Zet *Watch, Meldingen op het horloge* aan, geef toegang tot meldingen (op Android 13 of nieuwer eerst *Beperkte instellingen toestaan* in de app-info), kies één chat-app en druk op *Stuur een test naar het horloge*. Stuur jezelf daarna een bericht in die app | De test en het bericht staan op het horloge, met titel en tekst; wegvegen op het horloge veegt het ook op de telefoon weg; een app die je niet koos komt niet door | Wat het horloge toont (of niets), het stappenlijstje en het logboek onder *Wat gebeurt er?* (kopieer het), de regel *Laatste melding niet verstuurd* in de app, en of de Garmin Connect-app daarna nog verbinding kreeg |
| T18 | B3-nachtproef (CompanionDeviceManager): achtergrondschakelaar aan, systeemvenster goedgekeurd, app een nacht dicht; 's ochtends aanwezigheidsstatus/logregel controleren | ❓ open — vereist echte telefoon + fenix 8; nog geen datum/versie | — |

**Uitgevoerd:**

| Datum | Versie | Stap | Uitkomst |
|-------|--------|------|----------|
| 2026-11-12 | 0.4.0 | T5 | Garmin-account met eigen sleutel live geprobeerd: token, alle dagtypes, één activiteit. Niet vergeleken met de Garmin Connect-app; daarmee blijft T5 🟡 |
| 2026-11-28 | 1.13.12 | T7, T17, live hartslag | Stefan op zijn fenix 8 en eigen telefoon: Bluetooth-sync, horlogebatterij, meldingen op het horloge en de live hartslag uit de eigen Garmin-dienst "werken allemaal heel goed". Er is geen logboek per stap bij; T6 (USB), T8 (scherm uit, tien minuten), T9 en verder zijn met die ronde niet afgevinkt, en er is niet naast Garmin Connect vergeleken |
| 2026-12-03/04 | 2.0.0-rc.5 | T4 | Over v1.71.0 heen geïnstalleerd met behoud van gegevens; de updater onder Instellingen gecontroleerd. Een volledige installatie via de updater is niet apart vastgelegd |
| 2026-12-03/04 | 2.0.0-rc.5 | T7 | fenix 8 (software 24.20, protocol 151): koppelen en synchroniseren via Bluetooth; herhaald synchroniseren, inclusief herstel van een vastgelopen verbinding. De horlogebatterij is niet apart genoteerd en er is niet naast Garmin Connect vergeleken |
| 2026-12-03/04 | 2.0.0-rc.5 | T17, weer, zoek mijn telefoon, zoek mijn horloge, agenda, muziek | Weer, meldingen, agenda en muziek kwamen door; zoek mijn telefoon en zoek mijn horloge werkten. De testknop, wegvegen op het horloge en een niet-gekozen app zijn niet apart genoteerd |
| 2026-12-03/04 | 2.0.0-rc.5 | training en route | Een training en een route **via Bluetooth** naar het horloge gestuurd en daar geopend; de USB-route (`GARMIN/NewFiles`, T15) is niet geprobeerd |
| 2026-12-03/04 | 2.0.0-rc.5 | T10 | Oura Ring 4 Ceramic: opnieuw toestemming gegeven, de nieuwste hartslag, slaap en paraatheid gesynchroniseerd, daarna een herstart. Niet naast de Oura-app vergeleken, dus T10 blijft 🟡 |
| 2026-12-03/04 | 2.0.0-rc.5 | sleutels | De sleutels overleefden een herstart |
| 2026-12-03/04 | 2.0.0-rc.5 | T13 (deels) | Back-up met wachtwoord gemaakt en hersteld; alles wissen is niet apart genoteerd |
| 2026-12-03/04 | 2.0.0-rc.5 | T14 (deels) | App-vergrendeling werkt op de telefoon; thema's, iconen, lettergrootte en TalkBack zijn niet gedaan |
| 2026-12-03/04 | 2.0.0-rc.5 | T9 | Health Connect en de widgets werkten op de telefoon (SM-G938B/DS, Android 17); niet elke geschreven en gelezen waarde is apart vergeleken |
| 2026-12-04 | 2.0.0 | — | v2.0.0 als volledige release uitgebracht, na de geslaagde proefronde op rc.5. Geen nieuwe hardwareproef; v2.2.0 voegde er ook geen toe |

Een stap die niet kan (geen ring, geen band) hoef je niet te doen: die bron blijft dan *Experimenteel* in 1.0, en dat staat in de app.

## 3. De kandidaat (release candidate)

**Winkelstatus (2026-11-25, v1.13.0):** de `store`-code is klaar en CI bouwt en controleert de AAB en APK zonder updater, `REQUEST_INSTALL_PACKAGES` of FileProvider, maar er is geen Play- of F-Droid-publicatie. Zie G7 en [docs/store/android/](store/android/).

**Stand:** `v1.0.4` is op 2026-11-20 op verzoek van Stefan uitgebracht als volledige release: de tien Health-grafieken staan niet meer onder elkaar maar in tabs onder de scores. `v1.0.3` bracht scores open met grafieken in ingeklapte secties, `v1.0.2` de sportieve pas en `v1.0.1` de meldingenreparaties van `v1.0.1-rc.1`. Daarvoor is `v1.0.0` op uitdrukkelijk verzoek van Stefan uitgebracht als eerste volledige release, na de kandidaat `v1.0.0-rc.7`. De apparaatproeven en go/no-go-vakjes hieronder zijn **niet** allemaal groen en blijven daarom zichtbaar; zie de [releasenotes](releases/v1.0.0.md). `rc.6` tot en met `rc.1` gingen aan rc.7 vooraf. De code is bevroren, op zes uitzonderingen na, alle op Stefans verzoek (`rc.4` laat per stap zien waarom een melding niet aankomt, `rc.5` herkent een stil gevallen Bluetooth-verbinding, `rc.6` laat het horloge niet meer wachten op onbeantwoorde vragen, zie [NOTIFICATIONS.md](NOTIFICATIONS.md), en `rc.7` repareert wat een doorloop van alle code vond, zonder nieuwe functie, zie [de notities](releases/v1.0.0-rc.7.md)): `rc.2` herkent **alle** Garmin-families in plaats van vooral de fenix 8 ([GARMIN_DEVICES.md](GARMIN_DEVICES.md)) en `rc.3` stuurt meldingen van de telefoon naar het horloge ([NOTIFICATIONS.md](NOTIFICATIONS.md)). Allebei raken ze Bluetooth, dus **de wachttijd van 7 dagen begint opnieuw** voor het horloge (T6, T7), en vanaf rc.3 komt er een stap bij: *Meldingen op het horloge, Stuur een test naar het horloge*, met bij rc.4 de knop *Wat gebeurt er?*. **Historisch (stand 2026-11-20, v1.0.4):** er was toen niets op een echt horloge geprobeerd, ook niet op de fenix 8. Sinds de proefronde van 2026-12-03/04 op v2.0.0-rc.5 is er wél op een echte fenix 8 getest; zie paragraaf 2. De wachttijd van 7 dagen en de proefstappen T1 tot en met T17 zijn aan Stefan.

1. **Bevriezen:** vanaf de eerste kandidaat alleen reparaties en teksten. Een nieuwe functie wacht op 1.1.
2. **Voorlopige uitgave:** `release.yml` krijgt een voorlopig-optie, zodat `v1.0.0-rc.1` als **GitHub pre-release** uitkomt. De updater vraagt `releases/latest` van GitHub, dat voorlopige uitgaven overslaat, dus een kandidaat wordt niemand opgedrongen; een test bewijst dat. De versiecontrole in de workflow moet `1.0.0-rc.1` (tag), `1.0.0rc1` (Python) en `1.0.0-rc.1` (Android) aan elkaar koppelen.
3. **Wachttijd:** minstens 7 dagen dagelijks gebruik van de kandidaat op Stefans eigen telefoon met het horloge erbij. Elke afwijking wordt een melding met het diagnose-rapport.
4. **Nieuwe kandidaat** bij elke reparatie (`rc.2` tot en met `rc.7`); de wachttijd begint opnieuw voor wat de reparatie raakt.
5. **Go/no-go:** paragraaf 1 helemaal aangevinkt. Eén ontbrekend vakje is een "nee", tenzij Stefan het schriftelijk uitstelt met een reden.
6. **v1.0.0** via dezelfde workflow, daarna de gewone controle: SHA-256 gelijk aan het `.sha256`-bestand, dezelfde handtekening, en installeren over de laatste kandidaat heen met behoud van gegevens.

## 4. Terugdraaiplan

Android laat een app niet terug naar een lager versienummer gaan, dus **terugdraaien betekent vooruit repareren**.

- **Fout in 1.0.0, geen gegevensverlies:** zet de release in GitHub op *pre-release* (dan biedt de updater hem niet meer aan), publiceer `1.0.1` met de reparatie en zet er in de release-notities bij wat er mis was.
- **Fout die gegevens beschadigt of wist:** eerst een release die het schrijven stopt of er een export voor aanbiedt, met in de notities hoe iemand uit een back-up terugkeert; daarna de echte reparatie. Het vorige schema blijft leesbaar (dat is het belang van de migratietests).
- **Sleutel verloren:** zonder de sleutel kan geen update meer over bestaande installaties heen; iedereen zou eerst een export moeten maken en opnieuw installeren. Daarom ligt er een offline kopie (G3).
- **Sleutel gelekt of gecompromitteerd:** Android kent sleutelwissel met een bewijsketen (APK Signature Scheme v3). Die werkt vanaf Android 9, en sinds v0.52.0 is dat het minimum, dus de nieuwe sleutel kan over bestaande installaties heen zonder dat iemand opnieuw hoeft te installeren. Het vraagt wel een ondertekeningsstap met `apksigner rotate` en een test dat de keten klopt; die staat nog niet klaar.
- **Na 1.0, als er winkels zijn:** de GitHub-release blijft het referentiepunt. De store-variant bestaat sinds v1.13.0 als code, maar is niet gepubliceerd. Een winkelbuild heeft dezelfde app-id en een andere sleutel; terugdraaien betekent daar: back-up, verwijderen, installeren, terugzetten (sleutels zitten niet in de back-up).

## 5. Aankondigen

Alleen met Stefans uitdrukkelijke akkoord, niets gaat vanzelf de wereld in:

- [ ] Releasenotes van 1.0.0 in het Nederlands en Engels, met wat is getest en wat *Experimenteel* is
- [ ] README en `CHANGELOG.md` kloppen met 1.0.0
- [ ] De uitleg bij het installeren en het controleren van de SHA-256 staat bovenaan de release
- [ ] Waar het bericht heen gaat (eigen kanalen, forums, een lijst met open-source Garmin-alternatieven) kiest Stefan
