# Cercis: roadmap van v2.3.0 naar 3.0

Waar Cercis staat, waar het heen gaat en in welke volgorde. **Opnieuw geschreven op 2026-12-09, direct na v2.3.0.**
Deze roadmap vervangt het plan van v1.14.0 tot en met v2.3.0; dat staat ongewijzigd in
**[ROADMAP-2.0-ARCHIEF.md](ROADMAP-2.0-ARCHIEF.md)**. De roadmaps daarvoor (tot en met v1.13.13) staan in
**[ROADMAP-HISTORIE.md](ROADMAP-HISTORIE.md)**. Oude release notes en meldingen die naar een nummer of paragraaf
verwijzen, vinden in die twee archieven de betekenis van dat moment.

Dit plan houdt dezelfde **sporen A tot en met L** en dezelfde nummers. Wat loopt, houdt zijn nummer; wat klaar is,
staat niet opnieuw in de tabellen maar is per spoor in één regel samengevat en in het archief en de release notes
terug te vinden. Voor 3.0 komen daar **M** (eigen apparaten), **N** (analyses als bouwstenen) en **F7 tot en met F9**
(de eerlijke coach) bij. Een onderdeel kan van plaats wisselen op de ladder; het nummer blijft, zodat een release note
of een melding er altijd naar kan wijzen.

Alles blijft **test-first**: eerst de test, dan de code, en niets gaat uit zonder groene CI. Wat zonder horloge, ring,
telefoon, account of export niet te controleren is, staat er eerlijk bij. Een versie krijgt geen datum omdat ze in dit
bestand staat; ze komt uit als haar poorten groen zijn.

**Legenda:** ✅ klaar · 🟡 op echte hardware geprobeerd, maar de proef is niet compleet · 🔜 volgende · 🧪 gebouwd en
getest met nepgegevens, nog nooit op echte hardware of tegen de echte dienst · ❓ heeft iets nodig dat alleen de
eigenaar (of iemand buiten het project) kan geven · **S/M/L/XL** = klein (een sessie), middel, groot (meerdere
releases), heel groot

De plek om af te vinken blijft **[PUBLIC_RELEASE.md](PUBLIC_RELEASE.md)**: de proefstappen T1 tot en met T17 en het
register van wat op echte apparaten is gedaan. Dit bestand is het plan; dat bestand is de bewijslijst.

## 1. Waar we staan (v2.9.0, 2026-12-12)

- **Wat Cercis is.** Een Android-app die je Garmin-horloge, je Garmin-account, een Oura Ring, Health Connect en je
  eigen bestanden (FIT, GPX, TCX, hele archieven van Garmin en Strava) op je eigen telefoon samenbrengt, zonder server
  en zonder abonnement. Daarnaast een Python-server voor wie liever zelf host. AGPL-3.0, openbare repository,
  Nederlands, Engels, Duits en Frans (de laatste twee machine-draft, niet native nagekeken).
- **Op echte hardware bevestigd.** Dit is de eerlijke lijst, met datum en versie:
  - **Garmin-account met eigen sleutel** (2026-11-12, v0.4.0): token, alle dagtypes en één activiteit. Niet naast
    Garmin Connect vergeleken; activiteiten via de sleutel blijven *Experimenteel*.
  - **Bluetooth-sync en horlogebatterij** (2026-11-28, v1.13.12; opnieuw 2026-12-03/04, v2.0.0-rc.5): koppelen,
    herhaald synchroniseren en het herstel van een vastgelopen verbinding op een fenix 8 (software 24.20, protocol
    151). De horlogebatterij is niet apart genoteerd.
  - **Live hartslag uit de eigen Garmin-dienst** (2026-11-28, v1.13.12; opnieuw 2026-12-03/04, v2.0.0-rc.5): bleef
    actief tijdens een sync over de gedeelde GATT-verbinding. De proef met het scherm tien minuten uit (T8) is niet
    gedaan.
  - **Meldingen, weer, zoek mijn telefoon, zoek mijn horloge, agenda en muziek** (2026-12-03/04, v2.0.0-rc.5): kwamen
    door op de fenix 8. De testknop, wegvegen op het horloge en een niet-gekozen app zijn niet apart genoteerd.
  - **Een training en een route naar het horloge over Bluetooth** (2026-12-03/04, v2.0.0-rc.5): gestuurd en op het
    horloge geopend. De USB-route via `GARMIN/NewFiles` (T6/T15) is nooit geprobeerd.
  - **Health Connect** (2026-12-03/04, v2.0.0-rc.5, telefoon SM-G938B/DS op Android 17): lezen en schrijven, samen
    met de widgets. Niet elke geschreven en gelezen waarde is apart vergeleken.
  - **Oura Ring** (2026-12-03/04, v2.0.0-rc.5, Oura Ring 4 Ceramic): opnieuw toestemming, hartslag, slaap en
    paraatheid, daarna een herstart. Niet naast de Oura-app vergeleken (T10).
  - **Sleutelkluis en app-vergrendeling** (2026-12-03/04, v2.0.0-rc.5): de sleutels overleefden een herstart en de
    vergrendeling werkt. *Alles wissen* is niet apart genoteerd.
- **Wat daar niet bij zit.** USB (T6), de map met horlogebestanden, de archief-import met een echte Garmin- of
  Strava-export (E2), de AI-sleutels (F6), een volledige installatie via de updater, de winkelvariant, de native
  controle van Duits en Frans (I4), de batterijproef (T16), TalkBack, thema's, iconen en lettergrootte (T14), de
  schermafbeeldingen van een echte telefoon (G10), de maximale hartslag uit een fenix 8-activiteit (B10), de live
  stappen en live waarden (B17/B18), de horlogecontrole (B19), de Connect IQ-lijst (B20), synchroniseren op verzoek
  (B21), tijd en tijdzone (B22) en de telefooninstellingen op het horloge (B23). Ook de achtergrond-sync bij nabijheid
  (B3, gebouwd in v2.4.0 en met een nepwatch getest) staat nog zonder nachtproef. Die staan als *Experimenteel* in de
  app of wachten in paragraaf 7 op een gedateerde proef.
- **Kwaliteit.** De Python-suite telt 476 tests (`pytest --collect-only`, 2026-12-09); de Kotlin-tests draaien in CI.
  Sinds v1.13.13 fuzzen nachtelijke runs elke bestands- en Bluetooth-lezer; PIT muteert de inzichtberekeningen met een
  drempel van 88% (nu 91%); de app en de core bouwen met `allWarningsAsErrors`; de APK blijft binnen 8 MiB; de build
  is reproduceerbaar op de handtekening na (H8). De pre-push-controle (`tools/prepush.sh`) vangt opmaak, een
  verouderde CHANGELOG en een versienummer dat niet overal gelijk is.
- **Wat nog rommelig is.** Het 3.0-fundament ligt nu vast (v2.9.0): het toekomstige eigen-apparaten-syncprotocol
  staat als PROPOSED-spec met dreigingsmodel in [SYNC-PROTOCOL.md](SYNC-PROTOCOL.md) (M1, #211) — nog geen sync in
  de app, de bestaande telefoon-push blijft ongewijzigd en is géén E2E —; de coach heeft een bevroren proefcorpus
  van negen scenario's (F8, #213, AI buiten het corpus); en 17 kernanalyses hebben gouden getallen (N2, #212),
  terwijl 27 analyses bewust zijn uitgesteld met reden-categorie. Daarop voortbouwen de contracten uit v2.7.0
  (F7, #207; N1, #208): de bron per coachnoot is type-afgedwongen, de vensters staan upstream gepind en alle 44
  analyseberekeningen hebben een contractrij. De bevindingen daarbij zijn open punten, geen fixes in v2.9.0: de
  bronregels van Goals, Advice en Status zeggen minder dan hun contractrij, vrije AI-antwoorden vallen buiten het
  coachcontract (F9), en Android- en Python-analyses kunnen bewust uiteenlopen. Elk scherm heeft sinds v2.6.0 een
  eigen ViewModel (A5, #200-#205) en `AppViewModel` blijft bewust de coördinator. Het fundamentwerk uit de ladder —
  A14, H6-rest, A13, A12-rest, A10 en de parallelle Android-CI-split — is in v2.5.0 gebouwd. De B3-nachtproef is
  niet gerapporteerd en blijft open, dus B3 blijft *Experimenteel*; de koude CI-tijdmeting loopt nog: de
  ≤12-minuten-mediaan over tien geslaagde koude runs is niet gemeten en de baselinemeting was alleen een dry-run.

**Vier correcties op het oude plan.** De nieuwe roadmap neemt geen verouderde claim over:

1. **B3 kwam niet in v2.3.0, wel in v2.4.0 (experimenteel).** Wat in v2.2.0 wel gebeurde, is het bestaande
   WorkManager-pad harden met één atomaire syncclaim. In v2.4.0 kwam daar de `CompanionDeviceManager`-associatie bij;
   de nachtproef op een echte telefoon staat nog open, dus B3 blijft Experimenteel tot die proef.
2. **B8, B15 en B16 zijn verder dan het oude plan zei.** De rc.5-ronde van 2026-12-03/04 bevestigde een training en
   een route over Bluetooth op de fenix 8. Wat open blijft, is de USB-weg (T6/T15), niet de Bluetooth-route.
3. **D9 is geen open punt meer.** Health Connect is op 2026-12-03/04 op een echte telefoon bevestigd. De oude regel
   "Health Connect op een echte telefoon proberen" is daarmee klaar. De notitie in de v2.3.0-release die bronregels
   **F4** noemt, verwijst naar het werk van F3/P4; **F4 blijft de modellenlijst** uit v1.28.0.
4. **Het fundament gaat eerst.** De ladder begint nu met ongeblokkeerd fundamentwerk dat zonder Stefan kan, en
   bewijs dat op Stefan wacht houdt de rest niet op.

## 2. Richting

### Wat 1.0 beloofde (gehaald op 2026-11-20)

Het werkt op een echte telefoon en wat niet getest is staat er in de app bij; je gegevens blijven van jou en gaan niet
verloren bij een update; een vreemde kan het zelf installeren, begrijpen en vertrouwen.

### Wat 2.0 belooft: je hebt geen tweede app nodig

1. **Compleet.** Van je eerste run tot de training van gisteren staat erin, uit elke bron die je gebruikt, zonder gaten
   en zonder dubbelen. Wat er niet in staat, zegt de app eerlijk.
2. **Het denkt mee.** De app zegt wat je vandaag het beste kunt doen en waarom, uit jouw cijfers, en durft te zeggen
   dat hij het niet weet. Ook zonder AI.
3. **Het is uit te leggen.** Van elke tegel is te herleiden welke bron en welke berekening erachter zit, en van elk
   veld dat de telefoon verlaat staat erbij waar het heen gaat en waarom.
4. **Het is gezond gebouwd.** Geen afgeschreven beveiligings-API's, geen compilerwaarschuwingen, elke lezer gefuzzd,
   en een sleutel die veilig bewaard is.
5. **Het is leuk.** Cercis heeft een eigen gezicht, met een retro-hart: pixelletters, trofeeën, een CRT- en een
   LCD-look, en kleine beloningen die je zelf aan- of uitzet. Allemaal eigen ontwerp.

2.0 is sinds 2026-12-04 stabiel, maar niet elke belofte is met bewijs dicht. De poorten in paragraaf 3 zeggen precies
wat daar nog voor nodig is; deze roadmap doet niet alsof dat al klaar is.

### Waar 3.0 heen gaat: je eigen sportlab

Na 2.0 is de vraag niet meer "kan ik zonder Garmin Connect", maar "kan ik met mijn eigen gegevens alles wat ik wil".
De richting, nog zonder belofte en zonder datum:

- **Al je eigen apparaten, niemand ertussen.** Telefoon, tablet en een eigen server houden elkaar bij, eind-tot-eind
  versleuteld, met het open formaat (K1) als contract. De server is dan een versleuteld doorgeefluik en opslagpunt,
  geen plek die je gezondheidsgegevens kan lezen. Geen cloud van ons.
- **Analyses als bouwstenen.** Elke berekening (vorm, VO2max, drempel, slaapritme) is nu al een zuivere functie met
  tests. In 3.0 wordt dat een gedocumenteerde laag met een vaste invoer, uitvoer, eenheid en bekende grenzen, waar
  iemand anders een eigen analyse aan kan toevoegen met dezelfde testregels.
- **Een eerlijke coach die op de telefoon blijft.** Regelgebaseerd waar dat kan, AI alleen als jij een sleutel geeft,
  en altijd met de bron en het venster erbij. De coach stelt geen diagnose en verzint geen cijfers.
- **Beslissingen die bij Stefan liggen (❓):** een eigen Connect IQ-dataveld op het horloge (botst met *geen
  horlogecompanion* uit paragraaf 10), synchroniseren tussen telefoons in één huishouden, en of de server een eigen
  webweergave krijgt. Paragraaf 6 legt per beslissing uit wat ze wel en niet verandert.

## 3. De zeven poorten van 2.0

2.0 is op 2026-12-04 als stabiele release uitgekomen op verzoek van de eigenaar. De zeven poorten hieronder blijven de
afspraak waarmee we 2.0 als **af** beschouwen: een poort gaat pas op groen als het bewijs in de repository staat (een
test, een release note of een gedateerde proef), niet omdat het idee goed klinkt. Twee poorten zijn sinds het oude plan
dichtgegaan; vier wachten nog op bewijs van buiten het project.

| Poort | Stand | Bewijs nu | Wat nog nodig is |
|-------|-------|-----------|------------------|
| **P1 Geschiedenis** | 🧪 | Import, back-up en migratie zijn met nepgegevens en zelfgemaakte archieven getest; een tweede import verdubbelt niets | Eén echte Garmin- of Strava-export één keer importeren en het rapport delen (E2), daarna de rij in het register |
| **P2 Echt** | ✅ v2.3.0 | Alle 18 bronnen in `SourceLabels` dragen een label: 7 met datum en versie, 11 *Experimenteel*. `SourceLabelsTest` faalt op een bron zonder label of een datum zonder proef | Niets meer voor de poort; nieuwe bronnen krijgen vanaf hun eerste release hetzelfde label |
| **P3 Talen** | 🧪 | Nederlands en Engels zijn compleet; Duits en Frans zijn machine-draft. De taalpariteitstest faalt op een ontbrekende regel | I4: Duits en Frans door moedertaalsprekers laten nalezen, met de nagekeken schermen in `LANGUAGES.md` |
| **P4 Uitleg** | ✅ v2.2.0 | F3 staat sinds v2.1.0 op elke meettegel met een datumreeks; `NetworkUrlRegisterTest` (v2.2.0) controleert elke netwerkgrens tegen *Wat verlaat je telefoon* | Niets meer voor de poort; een nieuwe netwerkverbinding of tegel moet dezelfde tests halen |
| **P5 Bereik** | 🧪 | De app werkt zonder server en account; netwerk en updater zijn optioneel. CI bouwt de GitHub- en store-variant apart, maar een echte winkelinstallatie is niet geprobeerd | Minstens één echte winkelinstallatie (I2) of een reproduceerbare F-Droid-build (I3). De F-Droid-route is het minst afhankelijk van Stefan |
| **P6 Fundament** | ✅ v2.0.0-rc.3 | Nul compilerwaarschuwingen, fuzz-tests over elke lezer, drie CI-runs op rij groen zonder herkansing, APK binnen budget | Niets meer voor de poort; elke release moet dit opnieuw halen |
| **P7 Sleutel** | ❓ | De release-workflow kan met secrets ondertekenen, maar de sleutel staat nog in een privé-conceptrelease en er is geen offline kopie | H1 en H2: sleutel naar GitHub-secrets met een offline kopie, de conceptrelease weg, privé melden van kwetsbaarheden aan. **Vervang de sleutel niet** |

**Wat 2.0 nog scheidt van af:** P1, P3, P5 en P7. P1 en P5 kunnen voor een groot deel door het project zelf worden
voorbereid; de laatste stap is een echte export, een echte winkelinstallatie of een F-Droid-build. P3 en P7 vragen
mensen buiten het project. P2, P4 en P6 zijn dicht en moeten dicht blijven.

## 4. De sporen

Elk onderdeel heeft een nummer, wat het is, hoe we weten dat het klopt, een maat en waar het op wacht. Een ✅ noemt de
versie waarin het uitkwam. Wat klaar is staat per spoor in één regel; de volledige geschiedenis staat in
**[ROADMAP-2.0-ARCHIEF.md](ROADMAP-2.0-ARCHIEF.md)** en in `docs/releases/`.

### A. Kwaliteit en fundament

**Klaar:** A1 (fuzz), A2 (APK-budget), A3 (pre-push), A4 (scroll-helper), A6 (nul waarschuwingen), A7 (nachtelijke
fuzz), A8 (PIT), A9 (opstartprofiel), A11 (drie keer groen meten) en A14 (Dependabot per familie). A9 ligt vast op
`app/src/main/baselineProfiles/baseline-prof.txt` en wordt door `tests/unit/test_baseline_profile.py` bewaakt.

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| A5 | **AppViewModel per scherm:** eigen ViewModels voor Home, Gezondheid, Inzichten, Activiteiten, Horloge en Instellingen, gedeelde toestand in de repository. Stap 1 (toestanden en doorgeefluiken naar eigen bestanden) is ✅ v1.14.0; `AppViewModel` is nu 2.006 regels | Elke schermtest blijft groen zonder aanpassing van de verwachting | M | — |
| A10 | **Gradle-configuratiecache en buildcache in CI** | CI-tijd per job vóór en na in de release note; de build blijft reproduceerbaar (H8) | S | — |
| A12 | 🟡 v1.48.0 (deels) **Register van wiebelende tests:** elke herkansing komt in een bestand, doel nul. De rooktest schrijft zijn herkansing weg; de schermtests nog niet | De schermtests schrijven hun herkansing zelf weg; `tools/ci_health.py` ziet geen wiebel meer | S | — |
| A13 | **StrictMode in debug-builds:** schijf of netwerk op de hoofdthread is een fout | Robolectric-test die een overtreding opvangt | S | — |

### B. Het horloge (fenix 8 en andere Garmins)

**Bevestigd in de rc.5-ronde (2026-12-03/04, v2.0.0-rc.5):** B4 (agenda), B5 (zoek mijn telefoon), B6 (muziek),
B7 (weer), B8 (route over Bluetooth), B13 (zoek mijn horloge), B15 (routes over Bluetooth) en B16 (trainingen over
Bluetooth). B1 was al bevestigd op 2026-11-28 (v1.13.12). Die rijen blijven ✅; ze staan niet opnieuw in de tabel.

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| B2 | 🟡 v1.65.0 (deels) **Training Effect**, de belasting en hoe zwaar het voelde en hoe je je voelde, uit de FIT van een activiteit. **Hersteltijd** en **Performance Condition** nog niet: die staan niet in de beschreven velden van het FIT-profiel | Eigen FIT-exports heen en terug, back-up, samenvoegen, schema 11 vanaf elke versie; later een echte fenix 8-FIT als vast bestand | L | ❓ één echte activiteit van Stefans fenix 8 (voor hersteltijd en Performance Condition) |
| B3 | 🧪 v2.4.0 **Synchroniseren zonder de app te openen:** de bestaande achtergrondschakelaar vraagt bij aanzetten via Android's CompanionDeviceManager de associatie van het onthouden horloge (systeemvenster, Android 12+; op Android 9 tot 11 blijft alleen de periodieke job), en een aanwezigheidsmelding plant één run van dezelfde `GarminBleSyncWorker` met de bestaande atomaire claim, afkoelcheck en "batterij niet laag"-beperking. De drieturenjob uit v2.2.0 blijft ongewijzigd als terugval; uitzetten, vergeten of vervangen disassocieert. Geen scan, geen pairing, geen netwerk | Robolectric met een nep-CompanionDeviceManager en een nepwatch: associatie bij aanzetten (met en zonder horloge), disassociatie, één run bij aanwezigheid zonder stapelen, en de periodieke job ernaast. **Echt: de nachtproef op Stefans telefoon staat nog open**; daarom blijft dit Experimenteel | L | ❓ nachtproef van Stefan |
| B9 | Garmin's nieuwere **protobuf-bestandssync** naast de bestaande GFDI-sync | Nepwatch met opgenomen berichten | L | ❓ een opname van Stefans horloge |
| B10 | 🟡 v1.64.0 **Maximale hartslag uit het horloge:** de synchronisatie leest `zones_target`, `user_profile` en de `time_in_zone` van de sessie; het tabblad Zones biedt het maximum aan met één knop. Gewicht en de eigen zonegrenzen van het horloge niet | Eigen export met de berichten erbij zoals een horloge ze schrijft; de nieuwste wint; nooit stil overschrijven | M | een activiteit van de fenix 8 (het tabblad Zones na de eerste synchronisatie) |
| B11 | 🟡 v1.47.0 **Meer dan één horloge:** wisselen zonder opnieuw te koppelen, met per horloge een eigen batterij | Twee nepwatches in één test; op echte hardware nog niet met twee horloges samen geprobeerd | M | ❓ twee echte horloges bij Stefan |
| B12 | **Hardwareproeven uit `PUBLIC_RELEASE.md`:** USB (T6), scherm tien minuten uit (T8) en de batterijproef (T16) | Gedateerde rij in het register | S | ❓ Stefan |
| B14 | 🟡 v1.56.0 **Weer als het horloge geen plek noemt:** een zelf gekozen plek vult het gat; de plek van het horloge wint altijd. Weer kwam in rc.5 door, maar of de fenix 8 echt zonder plek vraagt is niet apart bevestigd | Nepwatch en nep-Open-Meteo; privacytest op velden en netwerkgrens; het logboek zegt *the watch named no place* | S/M | één blik in het logboek op de fenix 8 |
| B17 | 🟡 v1.57.0 **Live stappen:** de stappen van vandaag en het dagdoel, live op de horlogekaart, alleen in het geheugen | Nepwatch dat de dienst geeft, weigert of onleesbare pakketten stuurt; test dat er niets in de instellingen komt | S | bevestiging op fenix 8 |
| B18 | 🟡 v1.58.0 **Meer live waarden:** calorieën, verdiepingen, Body Battery en ademhaling, elk met zijn eigen tijdstip en alleen als het horloge ze geeft | Nepwatch dat de vier diensten geeft, er één weigert, er één sluit en onleesbare pakketten stuurt | S | bevestiging op fenix 8 |
| B19 | 🟡 v1.59.0 **Horlogecontrole:** per horlogefunctie of het echte horloge meedeed en wanneer, met een kopieerknop; alleen standen in het geheugen | Regels uit de code; een sessie met de nepwatch waarvan het echte logboek door de controle gaat | S | Stefans gekopieerde controle van de fenix 8 |
| B20 | 🟡 v1.60.0 **Connect IQ-apps op het horloge:** de lijst die Garmin Connect onder het toestel toont, met versie, grootte en vrije ruimte; alleen lezen | Nepwatch dat de lijst in stukken geeft, onleesbaar antwoordt of zwijgt | S | bevestiging op fenix 8 |
| B21 | 🟡 v1.61.0 **Synchroniseren als het horloge erom vraagt:** het SYNCHRONIZATION-bericht lezen en dezelfde sync starten over de open verbinding, met pauze tussen automatische keren | Nepwatch dat het bericht in elke vorm stuurt; de controller met een nagemaakte klok | S | bevestiging op fenix 8 |
| B22 | 🟡 v1.62.0 **Tijd en tijdzone naar het horloge:** bij een nieuwe klok of tijdzone en bij elke verbinding; het horloge vraagt en krijgt de zone van de telefoon | Nepwatch met een zone die tijdens de test verandert; de broadcast door de echte app | S | bevestiging op fenix 8 |
| B23 | 🟡 v1.63.0 **Instellingen van de telefoon naar het horloge:** automatisch uploaden, weer en weerwaarschuwingen na elke handdruk | Nepwatch dat de bytes, het moment en het antwoord laat zien; omzetten voor, tijdens en na een verbinding | S | bevestiging op fenix 8 (*phone_settings: works* in de horlogecontrole) |

### C. Training en analyse

**Klaar:** C1 (GAP), C3 (drempel), C4 (tempozones), C5 (trainingsstatus), C6 (cadans en paslengte), C9 (racedag) en
C10 (splits op dezelfde route). De features van C2, C7, C8 en C11 zijn gebouwd en met eigen FIT-exports getest; het
echte bewijs uit een fenix 8-bestand ontbreekt nog.

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| C2 | 🟡 v1.19.0 (intervallen) en v1.68.0 (ronden van het horloge) **Rondes en intervallen:** de rondes uit de FIT tonen, en snelle en rustige blokken herkennen als er geen rondes zijn | Vaste FIT-bestanden met en zonder rondes; nog geen activiteit met de rondeknop van de fenix 8 | M | een activiteit van Stefans fenix 8 met ronden |
| C7 | 🟡 v1.67.0 **Zwemmen:** banen, slagen, rust en badlengte, in intervallen met SWOLF, slagen per baan en tempo per 100 m | Eigen FIT-exports heen en terug, een baan zoals een horloge hem schrijft, back-up, samenvoegen, schema 13 | M | een zwemtraining van Stefans fenix 8 |
| C8 | 🟡 v1.66.0 **Kracht:** sets, herhalingen, gewicht, tijd en rust, met de soort oefening in vier talen en de totalen | Eigen FIT-exports heen en terug, een set zoals een horloge hem schrijft, back-up, samenvoegen, schema 12 | M | een krachttraining van Stefans fenix 8 |
| C11 | 🟡 v1.69.0 **Statistieken van het horloge:** verstreken tijd, tijd en tempo in beweging, snelste tempo of topsnelheid, daling en temperatuur uit de samenvatting | Eigen FIT-exports heen en terug, een samenvatting zoals een horloge hem schrijft, back-up, samenvoegen, schema 15 | S | een activiteit van Stefans fenix 8 |

### D. Gezondheid

**Klaar:** D1 (gezondheid door de jaren), D2 (HRV-nacht), D3 (slaapregelmaat), D4 (ziek of geblesseerd), D5
(bloeddruk), D6 (ademhaling en SpO2), D7 (hartslag naar Health Connect) en **D9** (Health Connect op een echte
telefoon, bevestigd op 2026-12-03/04 met v2.0.0-rc.5). D9 is dus geen open punt meer.

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| D8 | **Dagen uit de Garmin-export** (het oude M14b): stappen, rusthartslag en slaap waar de app nog niets heeft | Lezer pas na een echt rapport | M | ❓ Stefans export en *Rapport kopiëren* |

### E. Je geschiedenis

**Klaar:** E1 (archief-import, namen, Terugblik), E3 (samenvoegen en splitsen), E4 (prullenbak), E5 (achteraf
bewerken), E6 (dubbelen-rapport) en E7 (Op deze dag).

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| E2 | **Echte export bevestigen:** een Garmin- en een Strava-export één keer importeren en het rapport delen | Rapport in een melding, zonder waarden | S | ❓ Stefan |

### F. Coach en AI

**Klaar:** F1 (coach zonder AI), F2 (zien wat er weggaat), F3 (uitleg op elke meettegel), F4 (modellenlijst), F5
(kosten per vraag), F7 (coachcontract, [COACH-CONTRACT.md](COACH-CONTRACT.md), #207; bron per noot
type-afgedwongen, vensters upstream gepind, AI alleen als invoercontract; de beperkingen van de Goals-, Advice-
en Status-bronregels en de vrije AI-antwoorden zijn daar als open punten benoemd voor F8/F9) en F8 (proefcorpus
voor de coach, #213: `OfflineCoachCorpusTest` met negen bevroren weekscenario's, elk met verwachte notenlijst en
reden in [COACH-CONTRACT.md](COACH-CONTRACT.md), sectie Proefcorpus (F8); de dekkingsregels dwingen bronnen- en
careful-dekking af, en AI blijft buiten het corpus — dat is F9). De bronregels op kaarten zonder grafiek uit
v2.3.0 horen bij F3/P4, niet bij F4.

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| F6 | **AI met echte sleutels proberen** | Gedateerde rij in het register | S | ❓ Stefan |
| F9 | **AI-schil met dezelfde regels:** de exacte payload blijft zichtbaar, alleen gedocumenteerde feiten gaan mee, en zonder sleutel verandert er niets | Test dat het voorbeeld en het verzoek gelijk zijn; test op een payload met een Canary die er niet in mag | M | F6, F7 |

### G. Uiterlijk en gevoel, met een retro-hart

**Klaar:** G1 tot en met G9. Eigen ontwerp, geen namaak van een bestaand spel; elke beweging volgt de systeeminstelling
*Animaties verwijderen*, elk geluid staat standaard uit, en elk nieuw thema haalt de contrasttest.

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| G10 | **Echte schermafbeeldingen en een TalkBack-proef** (T14) | Gedateerde rij in `PUBLIC_RELEASE.md` | S | ❓ Stefan |

### H. Privacy en beveiliging

**Klaar:** H3 (eigen sleutelkluis), H4 (versleutelde back-up), H5 (netwerktest), H7 (SBOM) en H8 (reproduceerbare
build). H8 blijft staan; de Gradle-verificatie van afhankelijkheden valt onder H6.

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| H1 | **Sleutel naar GitHub-secrets** met een offline kopie, en de privé-conceptrelease `signing-key` weg. **Niet vervangen:** een nieuwe sleutel betekent dat geen geïnstalleerde app meer bijwerkt | De release-workflow leest de sleutel alleen nog uit secrets | S | ❓ Stefan |
| H2 | **Privé melden van kwetsbaarheden** aanzetten (Settings, Security) | Link in `SECURITY.md` werkt | S | ❓ Stefan |
| H6 | 🟡 v1.32.0 **Herkomst:** GitHub Actions vastgepind op commit (✅), Gradle-verificatie van afhankelijkheden (nog niet) | CI faalt op een gewijzigde afhankelijkheid | S/M | — |

### I. Bereik en verspreiding

**Klaar:** I6 (Obtainium in één tik) en I7 (Engelse korte versie van het plan in de README).

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| I1 | Juridische controle van de naam **Cercis** | Gedateerde regel in `PUBLIC_RELEASE.md` | S | ❓ Stefan |
| I2 | Play-ontwikkelaarsaccount met testers (12 testers, 14 dagen bij een nieuw persoonlijk account) | Gesloten test loopt | M | ❓ Stefan |
| I3 | **F-Droid:** metadata en een reproduceerbare build | F-Droid-build slaagt; de voorbereiding staat in `docs/store/android/FDROID.md` | M/L | H8 (klaar) en de F-Droid-toolchain |
| I4 | Duits en Frans **native nagekeken** | Lijst met nagekeken schermen in `LANGUAGES.md` | M | ❓ moedertaalsprekers |
| I5 | Installatiegids met schermafbeeldingen van een echte telefoon | `INSTALL.md` met echte beelden | S | ❓ Stefan |

### J. De server

**Klaar:** J1 tot en met J5 (fuzz, archief-import, telefoon naar eigen server, Python 3.14 en het Docker-image voor
amd64 en arm64).

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| J6 | Zakelijke Garmin-OAuth (Developer Program) | Proef tegen Garmin | M | ❓ goedkeuring van Garmin |

### K. Open en koppelbaar

**Klaar:** K1 (open formaat), K2 (schema als agenda), K3 (Tasker en Home Assistant) en K4 (webhook naar je eigen
server). Het open formaat blijft het contract voor de sync van 3.0.

### L. Documentatie en community

**Klaar:** L1 (zo werk je verder), L2 (architectuur), L3 (bijdragersgids per onderwerp) en L4 (meldingssjablonen).

### M. Eigen apparaten, eind-tot-eind versleuteld (nieuw voor 3.0)

Deze sporen beginnen pas na de 2.x-ladder, maar de keuzes en testregels staan hier al vast. De server mag in 3.0
ciphertext bewaren en doorgeven; hij mag geen gezondheidsgegevens kunnen lezen. Het open formaat (K1) blijft het
contract, met een versie erbij.

**Klaar:** M1 (protocol en dreigingsmodel, [SYNC-PROTOCOL.md](SYNC-PROTOCOL.md), #211): PROPOSED-spec vóór er code
is — envelop v1 met offsets en 198 bytes overhead, eisen R1–R9, dreigingsmodel, eenpersoons-QR-pairing als
trustmodel-default en intrekking die alleen vooruit werkt (forward-only epoch-rotatie). Expliciet nog géén sync in
de app: de bestaande `/phone/push` blijft ongewijzigd en is géén E2E. Een Python-doc-pariteitstest bewaakt dat de
spec niet stilletjes van de bevroren velden afdrijft.

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| M2 | **Syncmotor:** wijzigingen bijhouden, idempotent toepassen, tombstones voor verwijderen en een vaste conflictregel per record | Property-test: elke volgorde van dezelfde wijzigingen geeft dezelfde uitkomst; een half afgebroken sync laat niets half achter | L | M1 |
| M3 | **Eigen server als versleuteld doorgeefluik:** uploaden, ophalen en bewaren zonder de sleutel; de bestaande serverfuncties blijven gescheiden | Integratietest met een nepserver die alleen ciphertext ziet; een test dat de sleutel nooit in een verzoek zit | L | M1, M2 |
| M4 | **Sleutelverlies en apparaat intrekken:** een herstelroute die geen operator nodig heeft, en een ingetrokken apparaat dat niets meer kan lezen | Test met een verloren en een ingetrokken apparaat; de herstelroute staat in de gebruikersdocumentatie | M | M1 |
| M5 | **Twee apparaten in CI:** een telefoon en een tablet die via een nep-relay hetzelfde krijgen, met een echte tweerichtingsproef op Stefans apparaten als sluitstuk | Integratietest in CI; gedateerde proef in het register | XL | M2, M3, ❓ Stefans tweede apparaat |

### N. Analyses als bouwstenen (nieuw voor 3.0)

**Klaar:** N1 (analysecontract, [ANALYSIS-CONTRACT.md](ANALYSIS-CONTRACT.md), #208): 44 rijen — 25 calculators,
15 extras, GAP en 4 Python-rijen — met invoer, uitvoer, eenheid, venster en bekende grenzen per berekening;
uitsluitingen, Android↔Python-divergenties en "as reported"-eenheden zijn daar eerlijk benoemd. Geen
gedragswijziging. N2 (gouden datasets, #212): `GoldenDatasetsTest` pint de kernset van 17 analyses, elk met een
normale en een grens/null-gouden, plus [GOLDEN-DATASETS.md](GOLDEN-DATASETS.md) met de tolerantietabel (onder meer
form 1e-6, vo2 0.01); de andere 27 zijn uitgesteld met reden-categorieën (repository 6, track/GPS 8, zone 2,
custom-input 3, aggregaten 6, tranche-2 2) en `test_golden_datasets.py` dwingt kern ∩ uitgesteld = ∅ en
unie = 44 af.

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| N3 | **Bijdragepad:** iemand anders kan een analyse toevoegen met dezelfde testregels en zonder de app te hoeven uitbreiden | `CONTRIBUTING.md` noemt de stappen; een voorbeeldanalyse in de tests | M | N1, N2 |
| N4 | **De app gebruikt alleen de bouwstenen:** geen verborgen formule in een scherm; de uitleg verwijst naar het contract | Test dat elke `ChartInsight` naar een contract verwijst; geen dubbele formule in de UI | M | N1 |

## 5. De ladder

Een voorstel, geen wet en geen datum of belofte: elke release staat op zichzelf en mag van plaats wisselen als een
proef op echte hardware daarom vraagt. Versienummers worden pas bij het uitbrengen gegeven; een versie komt uit als
haar werk en bewijs klaar zijn. Wat op Stefan wacht (❓) staat bewust apart, zodat het de rest niet ophoudt; komt
het eerder binnen, dan schuift het naar voren en komt het binnen als gedateerde label of rij.

### De volgende 2.x-releases

| Versie | Naam | Wat erin zit | Maat |
|--------|------|--------------|------|
| **v2.4.0** 🧪 | Nabijheid | Synchroniseren zonder de app te openen (B3), met een nepwatch getest; de nachtproef op een echt horloge staat nog open. Het fundament-werk (A5 stap 2, A10, A13, A12-rest en H6) schuift door naar de volgende 2.x | L |
| **v2.4.1** 🧪 | B3 zichtbaar maken | Vóór de nachtproef en vóór v2.5.0. Verplicht: (1) aanwezigheids- en associatiestatus zichtbaar op het Watch-scherm, met *opnieuw koppelen* (S–M, strings in 4 talen); (2) associatiefouten zichtbaar met een herkans-knop (S; de systeemfouttekst is niet gelokaliseerd, met een eigen gelokaliseerde regel erboven); (4) de 3-uurs BLE-job en de 15-minuten Garmin-account-job in de UI onderscheiden, met de intervallen uit `BackgroundSync.kt` als bron van waarheid en de bestaande strings `garmin_auto`/`watch_ble_background_note` gecorrigeerd in 4 talen (S). Daarnaast (3) een logregel voor een aanwezigheids-sync — een nieuwe SyncLog-bron `SOURCE_PRESENCE` is expliciet een **dataformaatwijziging** (gedeeld contract met de Python-kern, geen alleen-UI); een melding daarbij alleen als die instelbaar of lage-prioriteit binnen dezelfde release past, anders als expliciet restpunt (M). Versiebump alleen 2.4.0 → 2.4.1 (`versionCode` 175) zodra dit gebouwd is | M |
| **v2.5.0** ✅ | Fundament afmaken | Gebouwd in deze volgorde: A14 Dependabot per familie → H6-rest Gradle dependency verification (SHA-256, strict) → A13 StrictMode in debug met test (alleen loggen en luisteren, geen `penaltyDeath`) → A12-rest: schermtests schrijven hun herkansing zelf weg → A10 configuratiecache in CI en een parallelle Android-job (tests/lint/assemble). Geen gedrag-, schema- of netwerkwijziging; de nachtelijke H8-build blijft bewust `--no-build-cache --no-configuration-cache`. De koude CI-tijdmediaan na deze wijzigingen is nog niet over tien runs gemeten (zie de release note) | M |
| **v2.6.0** ✅ | AppViewModel per scherm | Gebouwd in deze volgorde: Instellingen (#200) → Activiteiten (#201) → Home (#202) → Gezondheid (#203) → Inzichten (#204) → Horloge (#205); elk scherm heeft nu een eigen ViewModel en alle schermtests bleven groen zonder de verwachtingen aan te passen. `AppViewModel` (1.290 regels) blijft bewust de coördinator voor plan/routes, import/backup/export, init en de gedeelde orkestratie; de niet-Horloge-delen in `AppViewModelDevices.kt` zijn als latere opruiming benoemd. Geen gedrag-, schema- of netwerkwijziging | L |
| **v2.7.0** ✅ | Coach- en analysecontracten | Gebouwd: F7 coachcontract (#207, [COACH-CONTRACT.md](COACH-CONTRACT.md)) en N1 analysecontract (#208, [ANALYSIS-CONTRACT.md](ANALYSIS-CONTRACT.md)); nul productiecode-diff in beide PR's en geen gedragswijziging. De B3-nachtproef is niet gerapporteerd en blijft open, dus het label *Experimenteel* blijft staan (switchtekst en docs ongewijzigd); binnengekomen bewijs kan nog steeds als gedateerde rij volgen | M |
| **v2.8.0** | Poorten en bereik | P1 tot en met P7 opnieuw nalopen en alleen claimen wat echt dicht is. De metadata-voorbereiding voor I3/I5 mag de builder doen; I1/I2/I4/H1/H2 alleen als ze geleverd zijn | L |
| **v2.9.0** ✅ | 3.0-fundament | Gebouwd: M1 (protocol en dreigingsmodel, [SYNC-PROTOCOL.md](SYNC-PROTOCOL.md), #211; PROPOSED-spec, nog geen sync in de app), F8 (proefcorpus voor de coach, #213) en N2 (gouden kernset van 17 analyses, #212; 27 uitgesteld met reden-categorie). F7 en N1 zijn al in v2.7.0 gedaan. Documentatie en tests, nul productiecode-diff in #211–#213; de B3-nachtproef is niet gerapporteerd en blijft open, dus het label *Experimenteel* blijft staan | L |
| **Daarna** | Sync-proef | M2 tot en met M5 (syncmotor, versleuteld doorgeefluik, sleutelverlies, twee apparaten), N3, N4 en F9. De sync staat optioneel en experimenteel aan tot de proef op twee echte apparaten slaagt | XL |
| **v3.0.0** | Je eigen sportlab | De poorten Q1 tot en met Q5 hieronder zijn groen; de app, de server en de documentatie zijn samen één sportlab | XL |

Zonder de zichtbaarheid uit v2.4.1 is de B3-nachtproef niet betrouwbaar te beoordelen: nu is er alleen één schakelaar,
de aanwezigheidsstatus leest geen enkel scherm, associatiefouten worden stilzwijgend geslikt en een aanwezigheids-run
is in de UI en het logboek niet te onderscheiden van de periodieke job. Daarom komt deze patch vóór de nachtproef en
vóór het fundament van v2.5.0.

### Waarom deze volgorde

Het fundament gaat eerst omdat het ongeblokkeerd is en in v2.4.0 aan *de volgende 2.x* is beloofd; geen enkel
onderdeel ervan wacht op hardware, een export of een account. Bewijs definieert daarna geen release meer: wat
binnenkomt, komt binnen als gedateerde labels en rijen, en wat uitblijft houdt de rest niet op. De B3-zichtbaarheid
komt nog vóór dat fundament, omdat de nachtproef zonder zichtbare status en logregel niet te beoordelen is; een
herstel na een mislukte nachtproef volgt daarna als patchrelease tussendoor, met een nieuw nummer als nodig.

### Daarna, klein UI-werk

Losse UI-punten die de nachtproef niet blokkeren. Het bestaande designsysteem (thema's, kaarten en testtags) volstaat;
er komt geen nieuw designsystem bij.

| # | Wat | Maat |
|---|-----|------|
| U1 | Importstatus op Home, met het formaat (FIT/GPX/TCX) in de knop | M |
| U2 | Gelokaliseerde, getypeerde fouten met een herstelactie, in plaats van de ruwe backendstring `GarminBleUi.error` | M |
| U3 | Taalkeuze-chips lokaliseren, met een systeem-fallbackregel | S |
| U4 | De BLE-sectie opsplitsen in subkaarten Verbinding / Achtergrond / Horlogefuncties / Live, met B3 bovenin (weinig nieuwe strings) | M |

### Wat op bewijs wacht (❓)

Deze onderdelen houden hun nummer en schuiven in de eerstvolgende release die past zodra het bewijs er is. Ze zijn
geen voorwaarde voor elke tussenrelease, maar wel voor de poort waarbij ze horen.

| Onderdeel | Nodig voor | Bewijs dat binnen moet komen |
|-----------|------------|------------------------------|
| E2, D8 | P1 | Een echte Garmin- of Strava-export, één keer geïmporteerd, met het rapport |
| I4 | P3 | Native controle van Duits en Frans |
| I2, I3 | P5 | Een echte winkelinstallatie of een F-Droid-build |
| H1, H2 | P7 | Sleutel in secrets met offline kopie; privé melden van kwetsbaarheden |
| B2, B10, C2, C7, C8, C11 | bewijs per onderdeel | Een echte fenix 8-FIT, -activiteit of -training |
| B3, B9, B11, B14, B17-B23 | bewijs per onderdeel | Een nacht echte sync (ná v2.4.1, met zichtbare status en logregel), een protocolopname, twee horloges of een blik in het logboek |
| T6, T8, T14, T16, G10 | de proeflijst en Q5 | De hardwareproeven uit `PUBLIC_RELEASE.md` |
| F6 | bewijs per onderdeel | Een echte AI-sleutel (Claude of Gemini) |

D9 (Health Connect op een echte telefoon) is geen open punt meer: het staat sinds 2026-12-03/04 met v2.0.0-rc.5 in
paragraaf 1 en in `PUBLIC_RELEASE.md`.

### Een apart spoor: iOS (spoor O)

Een persoonlijke proef op de eigen telefoon van de gebruiker, geen tweede product en geen winkelapp. De eerdere spike
is nooit gecompileerd en niet gepusht. Dit spoor verandert niets aan de Android-ladder hierboven; de gegevensbron
blijft dezelfde.

| # | Wat | Maat | Voorwaarde |
|---|-----|------|-----------|
| O1 | Phase 0: Mac met Xcode, een iPhone op iOS 17 of nieuwer en een fenix 8. Go = 3 schone volledige syncs op horlogesoftware 24.20, ook met een multi-MB-bestand | M | ❓ wacht op de gebruiker |
| O2 | KMP-kern voor de gedeelde logica | L | Alleen als O1 slaagt |
| O3 | SwiftUI-schermen Watch en Vandaag | L | — |
| O4 | Fallback: FIT/GPX/TCX importeren via Files | M | Als O1 faalt |

### De poorten van 3.0

3.0 is geen datum en geen verzameling schermen. Het is dit: je eigen gegevens op je eigen apparaten, met analyses die
je kan navertellen en een coach die niets verzint. Vijf poorten, alle vijf groen:

| Poort | Moet waar zijn |
|-------|----------------|
| **Q1 Sync** | Twee apparaten houden dezelfde gegevens bij via een eigen server of rechtstreeks, eind-tot-eind versleuteld; de relay ziet geen leesbare gezondheidsgegevens. Verwijderen en terugzetten werken, een conflict heeft een vaste regel, een verloren apparaat kan worden ingetrokken en er is een herstelroute zonder operator. Bewijs: M1 tot en met M5, inclusief een integratietest met twee apparaten en een gedateerde proef op Stefans apparaten |
| **Q2 Analyses** | Elke analyse heeft een gedocumenteerd contract met invoer, uitvoer, eenheid, venster en grenzen; gouden datasets bewaken de uitkomst; de app gebruikt alleen die bouwstenen en de uitleg verwijst ernaar. Bewijs: N1 tot en met N4 en de bestaande PIT-drempel |
| **Q3 Coach** | De coach werkt offline met een bron per zin, verzint geen cijfers en stelt geen diagnose; met een sleutel gaat alleen de getoonde, gedocumenteerde payload mee en verandert er zonder sleutel niets. Bewijs: F7 tot en met F9 en een vaste set scenario's |
| **Q4 Formaat en data** | Het open formaat is versiebeheerd en de sync gebruikt het als contract; een back-up van elke 2.x komt terug; een oudere app kan een nieuwer bestand netjes weigeren; alle lezers blijven gefuzzd. Bewijs: K1, M1, de migratie- en back-uptests en de nachtelijke fuzz |
| **Q5 Bewijs en kwaliteit** | De zeven poorten van 2.0 zijn groen of door de eigenaar gedateerd uitgesteld met een reden; alle 3.0-onderdelen hebben hun test of gedateerde proef; CI is groen, de app bouwt zonder waarschuwingen en binnen budget, en de sync is op echte apparaten geprobeerd terwijl de coach met en zonder sleutel werkt. Bewijs: de poortentabel, `PUBLIC_RELEASE.md` en de release note |

## 6. Wat alleen Stefan kan

| Voor | Wat | Waarom het niet zonder jou kan |
|------|-----|--------------------------------|
| **P7, zo snel mogelijk** | De ondertekeningssleutel in GitHub-secrets zetten, een offline kopie bewaren en de privé-conceptrelease `signing-key` verwijderen (H1). **Vervang de sleutel niet** | Alleen de eigenaar beheert secrets en bewaart een kopie; een nieuwe sleutel breekt het bijwerken van elke geïnstalleerde app |
| P7 | Privé melden van kwetsbaarheden aanzetten (H2) | Instelling van de eigenaar |
| P1 | Je export bij Garmin Connect en eventueel Strava aanvragen, één keer importeren en *Rapport kopiëren* in een melding plakken (E2, D8) | De veldnamen van die exporten staan nergens beschreven |
| P3 | Moedertaalsprekers voor Duits en Frans vinden en de nagekeken schermen in `LANGUAGES.md` laten vastleggen (I4) | Alleen moedertaalsprekers kunnen dit beoordelen |
| P5 | De juridische naamcontrole, een Play-account met testers, of de F-Droid-aanmelding (I1, I2, I3) | Account-, merk- en bewijsstukken |
| De proeflijst | De proeven T6 (USB), T8 (scherm tien minuten uit), T14 (TalkBack, thema's, iconen, lettergrootte) en T16 (batterij) uit `PUBLIC_RELEASE.md`; G10 (echte schermafbeeldingen) | Alleen jij hebt de apparaten |
| Bewijs per horlogeonderdeel | Eén echte fenix 8-activiteit als FIT (B2, B10, C2, C7, C8, C11), een nacht sync (B3), een protocolopname (B9), twee horloges (B11), het weerlogboek (B14) en de bevestiging van B17 tot en met B23 | Het protocol en de FIT-velden zijn alleen op een echt horloge te bevestigen |
| B3 (v2.4.0) | De nachtproef: zet *Op de achtergrond naar het horloge zoeken* aan, keur het systeemvenster goed en laat de app een nacht dicht; kijk of de sync vanzelf liep toen je het horloge in de buurt bracht | Alleen jij hebt de telefoon en het horloge; zonder die proef blijft B3 Experimenteel |
| F6 | De AI-sleutels een keer echt proberen; Oura en Health Connect zijn al bevestigd | Alleen jij hebt de accounts en sleutels |
| **Voor 3.0** | Kiezen over een eigen Connect IQ-dataveld, delen binnen een huishouden en een webweergave op de server | Richtingkeuzes; ze veranderen wat 3.0 wel en niet bouwt |
| **Voor 3.0** | Een tweede eigen apparaat (tablet of telefoon) en een eigen server voor de tweerichtingsproef (M5) | De sync moet op meer dan één echt apparaat werken |
| **Vóór iOS Phase 0 (O1)** | De Mac-spike compileren en de proef met iPhone en fenix 8 doen | Alleen de gebruiker heeft een Mac, iPhone en horloge bij elkaar |
| **Iedere release** | De gebouwde release openen, een echte sync doen en de B3-nachtproef rapporteren; de nachtproef pas doen vanaf v2.4.1, met zichtbare status en logregel | Alleen jij hebt de telefoon en het horloge om de release echt te proberen |

## 7. Wat nog niet is gecontroleerd (register)

De bron van waarheid voor poort P2. Een regel gaat pas naar ✅ als er een echte proef op staat met datum en versie.
Deze tabel noemt alleen wat nog niet rond is; de bevestigde bronnen staan in paragraaf 1 en in
**[PUBLIC_RELEASE.md](PUBLIC_RELEASE.md)** paragraaf 2.

| Bron of onderdeel | Stand | Waar staat het |
|-------------------|-------|----------------|
| Garmin-account: activiteiten via de sleutel | 🟡 2026-11-12, v0.4.0: één activiteit gedownload; niet met het horloge of Garmin Connect vergeleken | [GARMIN.md](GARMIN.md) |
| Ping/Pull-callbacks, snapshots, epoch summaries | 🧪 veldnamen en callbacklayouts niet tegen een echt account | [GARMIN.md](GARMIN.md) |
| Server met zakelijke OAuth (Garmin Developer Program) | 🧪 ❓ nooit, vraagt goedkeuring van Garmin | [GARMIN.md](GARMIN.md) |
| Horloge over USB (fenix 8) | 🧪 nooit op een echt horloge geprobeerd (T6) | [WATCH.md](WATCH.md) |
| Een map met horlogebestanden | 🧪 niet met bestanden van een echt horloge | [WATCH.md](WATCH.md) |
| Trainingen naar `GARMIN/NewFiles` via USB (T15) | 🧪 ❓ nooit geprobeerd; of een fenix 8 de bestanden accepteert is onbekend | [WATCH.md](WATCH.md) |
| Voorgrondservice met melding bij live hartslag (T8) | 🧪 live hartslag bleef tijdens de sync actief (rc.5), maar de proef met het scherm tien minuten uit is niet gedaan | [WATCH.md](WATCH.md) |
| Training Effect, hersteltijd en Performance Condition (B2) | 🟡 Training Effect, belasting en gevoel zijn gebouwd en met eigen FIT's getest; hersteltijd en Performance Condition wachten op een echt bestand | [WATCH.md](WATCH.md) |
| Maximale hartslag uit het horloge (B10) | 🟡 gebouwd en getest met eigen exports; nog geen fenix 8-activiteit | [WATCH.md](WATCH.md) |
| Live stappen, live waarden, horlogecontrole, Connect IQ-lijst, sync op verzoek, tijd en instellingen (B17-B23) | 🟡 gebouwd en met de nepwatch getest; de fenix 8 heeft het nog niet allemaal bevestigd | [BLUETOOTH.md](BLUETOOTH.md) |
| Meer dan één horloge (B11) | 🟡 twee nepwatches in de test; nog niet met twee echte horloges | [BLUETOOTH.md](BLUETOOTH.md) |
| Protobuf-bestandssync (B9) | 🧪 ❓ nog geen opname van een echt horloge | [BLUETOOTH.md](BLUETOOTH.md) |
| Achtergrondsync via CompanionDeviceManager (B3) | 🧪 v2.4.0 gebouwd en met een nep-CompanionDeviceManager en een nepwatch getest; v2.4.1 maakte koppelstatus, fouten en de presence-logregel zichtbaar; v2.7.0 verandert daaraan niets (alleen de contracten F7+N1, geen productiecode); de nachtproef op een echte telefoon en een echt horloge (T18) staat nog open, dus B3 blijft *Experimenteel* | [BLUETOOTH.md](BLUETOOTH.md) |
| Oura Ring | 🟡 2026-12-03/04, v2.0.0-rc.5, Oura Ring 4 Ceramic: opnieuw toestemming, hartslag, slaap en paraatheid, daarna een herstart; niet naast de Oura-app vergeleken (T10) | [OURA.md](OURA.md) |
| Claude en Gemini voor rapporten en coach (T11/F6) | 🧪 geen live aanroepen met eigen sleutels | [AI.md](AI.md) |
| Archief-import (Strava- en Garmin-export, ZIP en `.gz`) | 🧪 gebouwd met zelf gemaakte archieven; nooit met een echte export (E2) | [MIGRATING.md](MIGRATING.md) |
| In-app-updater (GitHub-versie) (T4) | 🟡 2026-12-03/04, v2.0.0-rc.5: de updater gecontroleerd; een volledige installatie via de updater is niet apart vastgelegd | [ANDROID.md](ANDROID.md) |
| Winkelvariant (`store`) | 🧪 gebouwd en per kanaal getest; niet gepubliceerd, geen echte winkelinstallatie | [PUBLIC_RELEASE.md](PUBLIC_RELEASE.md) |
| Iconen, thema's, lettergrootte en TalkBack (T14) | 🟡 alleen de app-vergrendeling is gedaan; een ander icoon, twee thema's, de grootste lettergrootte en TalkBack zijn niet geprobeerd | [ANDROID.md](ANDROID.md) |
| Batterijverbruik over een dag (T16) | ❓ nooit gemeten; de proef vraagt een echte telefoon over een dag | [PERFORMANCE.md](PERFORMANCE.md) |
| Automatisering (Tasker/Home Assistant) en de eigen server | 🧪 met nepservers en tests; nog geen echte Tasker- of Home Assistant-koppeling en geen echte serverpush | [AUTOMATION.md](AUTOMATION.md), [HOME-SERVER.md](HOME-SERVER.md) |

De drempels en afbakeningen van de inzichten (vorm, vroege waarschuwing, slaapbehoefte, seizoensfases, scores van de
ring) zijn vuistregels die door tests vastliggen, niet door een studie.

## 8. Klaar (in het kort)

De volledige lijst per versie staat in **[ROADMAP-2.0-ARCHIEF.md](ROADMAP-2.0-ARCHIEF.md)** paragraaf 8; elke versie
heeft daarnaast een eigen note in `docs/releases/` en een regel in [CHANGELOG.md](../CHANGELOG.md).

| Periode | Wat er in grote lijnen bij kwam |
|---------|---------------------------------|
| v0.1.0 - v0.4.0 | Python-server, zelfstandige Android-app, horloge via USB, live hartslag en de Garmin-account met eigen sleutel |
| v0.5.0 - v0.15.0 | Coach, Gemini en Claude, Bluetooth-sync, uitleg bij grafieken, weekdoelen, back-up, Health Connect, trainingsplan en app-vergrendeling |
| v0.16.0 - v0.30.0 | Oura, thema's en ontwerpen, watchfaces, racevoorspelling, FIT-trainingen, zones, schoenen, kalender en rustiger synchroniseren |
| v0.31.0 - v0.58.0 | Eigen ontwerp, 24 thema's, inzichten uit de app-vergelijking, de updater, toegankelijkheid, privacyverklaring en de voorbereiding op 1.0 |
| v1.0.0 - v1.13.13 | De eerste stabiele reeks: meldingen, het editorial-ontwerp, geschiedenis importeren, Health-slices, Terugblik en de fenix 8-bevestiging |
| v1.14.0 - v1.39.0 | Retro-pakket, looptechniek, drempel, gezondheid door de jaren, eerlijke coach, open formaat, back-up met wachtwoord, ziek of geblesseerd, racedag en routes naar het horloge |
| v1.40.0 - v1.71.0 | Uitleg op elke grafiek, bloeddruk, agenda en muziek, meer horloges, nachtwacht, mutatietests, reproduceerbare build, weer, live waarden, horlogecontrole, sync op verzoek, tijd, instellingen, Training Effect, kracht, zwemmen, ronden, statistieken en de sleutelkluis |
| v2.0.0 | De eerste stabiele 2.0: de som van v0.1.0 tot en met v1.71.0 plus de rc-reparaties; de hardware-acceptatie op fenix 8, Oura Ring 4 Ceramic en een Android-telefoon |
| v2.1.0 - v2.3.0 | Uitleg op kaarten zonder grafiek, de netwerk- en synccontrole, het opstartprofiel en de eerlijke bronregels en labels |
| v2.4.0 | Sync als het horloge in de buurt komt (B3, Experimenteel): CompanionDeviceManager-associatie bij de achtergrondschakelaar en een aanwezigheidsrun naast de drieturenjob; met een nepwatch getest, nachtproef nog open |
| v2.4.1 | B3 zichtbaar maken: koppelstatus en associatiefouten op het Watch-scherm, een eigen presence-logregel en de twee achtergrondintervallen uit één bron; nachtproef nog open |
| v2.5.0 | Fundament afmaken, zonder nieuwe functies: nieuwere afhankelijkheden (o.a. Kotlin 2.5.0, androidx BOM 2026.12.00), Gradle-verificatie SHA-256 strict, StrictMode alleen in debug (loggen/luisteren), flake-register voor schermtests, configuratiecache en een parallelle Android-CI-split; koude CI-tijdmediaan nog niet gemeten |
| v2.6.0 | AppViewModel per scherm (A5), zonder nieuwe functies: elk van de zes schermen heeft nu een eigen ViewModel (#200-#205); `AppViewModel` blijft bewust de coördinator (plan/routes, import/backup, init), de niet-Horloge-delen in `AppViewModelDevices.kt` als latere opruiming; koude CI-tijdmediaan nog niet gemeten, B3-nachtproef nog open |
| v2.7.0 | Coach- en analysecontracten (F7+N1), zonder gedragswijziging: bron en venster per coachnoot en invoer/uitvoer/eenheid/venster per analyse mechanisch bevroren (#207/#208), nul productiecode-diff; bekende beperkingen als open bevindingen genoteerd, koude CI-tijdmediaan nog niet gemeten, B3-nachtproef nog open en B3 blijft *Experimenteel* |
| v2.9.0 | 3.0-fundament (M1+F8+N2), zonder gedragswijziging: syncprotocol als PROPOSED-spec met dreigingsmodel vastgelegd (#211, nog geen sync in de app), coach-proefcorpus van negen scenario's bevroren (#213) en gouden kernset van 17 analyses gepind (#212, 27 uitgesteld met reden), nul productiecode-diff; koude CI-tijdmediaan nog niet gemeten (baseline alleen dry-run), B3-nachtproef nog open en B3 blijft *Experimenteel* |
| v2.9.1 | OWN_APP-logruis gedempt (patchrelease, #220): eigen meldingen (live hartslag, ~1×/s) krijgen nog één samenvattingsregel per forwarder-levensduur en tellen niet meer mee in skippedBy/lastSkipped (seen telt nog), zodat echte redenen (bv. niet-gekozen app) zichtbaar blijven; doorsturen zelf, permissies en netwerk ongewijzigd. Meegebundeld syncfundament (M2 PR-A/PR-B/C1–C3/D1, #216/#217/#219/#221/#222) staat standaard uit, nog geen D2-bediening; B3-nachtproef nog open en B3 blijft *Experimenteel* |

## 9. Hoe releases werken

Elke versie is een pull request, daarna een GitHub-release met de ondertekende APK (zelfde sleutel, dus de nieuwe versie
installeert over de oude en houdt je gegevens). Er gaat niets uit zonder groene CI. Elke release legt in het Nederlands
uit wat er veranderd is, wat er in de code veranderd is en wat **niet** is gecontroleerd. Een documentatie-PR zonder
release verandert geen versienummer; de pre-push-controle controleert alleen dat de bestaande versie overal gelijk is.

### Zo werk je verder (stap voor stap)

1. **Bouwen en testen.** Python: `pip install -e '.[dev]'` en `pytest`. Android: in `android/`,
   `./gradlew :core:test :app:testGithubDebugUnitTest` (zie [ANDROID.md](ANDROID.md); draai nooit twee Gradle-builds
   tegelijk, dan raken de tussenbestanden van `core` beschadigd).
2. **De pre-push-controle aanzetten:** `git config core.hooksPath .githooks`. Daarna draait `tools/prepush.sh` bij elke
   push: ruff, de CHANGELOG en de versie op vier plekken.
3. **Een nieuwe versie** staat op vier plekken die gelijk moeten zijn: `pyproject.toml`, `src/openconnect/__init__.py`,
   `tests/integration/test_api.py` en `android/app/build.gradle.kts` (`versionName`, en `versionCode` één hoger). De
   statusregel in `README.md` noemt hem ook.
4. **De release note** schrijf je in `docs/releases/vX.Y.Z.md` (Nederlands; vaste kopjes *Wat je merkt*, *Wat er in de
   code veranderd is*, *Getest en niet getest*, *Installeren*). Daarna `python3 tools/changelog.py` voor `CHANGELOG.md`,
   en een regel in de klaar-lijst van het archief of, voor een nieuwe release, in de ladder hierboven.
5. **Pull request**, wachten tot alle checks groen zijn (Python 3.11 tot en met 3.14, de Android-build met alle tests,
   de store-variant, vier emulator-rooktests, het APK-budget), dan samenvoegen.
6. **Publiceren:** start de workflow *Release* (`release.yml`) op `main` met als invoer de tag, bijvoorbeeld `v2.4.0`.
   De tag moet gelijk zijn aan de versie in `pyproject.toml` en in `build.gradle.kts`. De workflow bouwt, test, draait de
   rooktest, ondertekent, controleert de handtekening en zet `openconnect-vX.Y.Z.apk` met zijn `.sha256` in de release.
   Een tag pushen werkt ook.
7. **Controleren:** download de APK, vergelijk de SHA-256 en kijk met `apksigner verify --print-certs` of de
   ondertekenaar dezelfde is als bij de vorige release. De updater in de app weigert een APK met een andere
   ondertekenaar of zonder checksum.

## 10. Bewust niet

- Geen abonnement, advertenties of cloudopslag van gezondheidsgegevens.
- Geen medische uitspraken of diagnose; de app legt uit wat je cijfers zijn, niet wat je moet doen alsof hij je arts is.
- Geen tweede app naast deze, geen horlogecompanion en geen Wear OS-versie. Een eigen Connect IQ-dataveld is een open
  vraag voor 3.0 (paragraaf 6); het is geen horlogecompanion en geen tweede app. De enige uitzondering is het iOS-spoor
  (O): een persoonlijke, niet-winkelversie op de eigen telefoon met dezelfde gegevensbron; dat verandert niets aan dit
  uitgangspunt voor andere gebruikers.
- Geen vermogensanalyse, segmenten of sociaal netwerk, geen upload naar Intervals.icu of Strava (hun voorwaarden),
  geen labuitslagen en geen biologische leeftijd.
- Geen AI-model op de telefoon zelf: te groot voor het APK-budget en te zwaar voor de batterij.
- Geen nieuwe machinevertaalde talen zolang Duits en Frans niet native zijn nagekeken.
- **De ondertekeningssleutel niet vervangen.** Hij moet naar een veiliger plek (H1), maar een nieuwe sleutel zou elke
  geïnstalleerde Cercis van updates afsnijden.
- Geen namaak van bestaande spellen in de retro-look: eigen tekeningen, kleuren en geluiden.
- Geen sync via een cloud van ons, en geen server die in 3.0 je gezondheidsgegevens kan lezen. De server bewaart en
  geeft door wat versleuteld is; de sleutel blijft bij jou.
- Geen datum of belofte in deze roadmap. Een versie komt uit als haar poorten groen zijn, niet omdat de kalender opschuift.
