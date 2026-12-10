# Cercis: roadmap van v1.14 naar 2.0 en verder

Waar Cercis staat, waar het heen gaat en in welke volgorde. **Opnieuw geschreven op 2026-11-28, bij v1.14.0**, nadat
Stefan bevestigde dat de app op zijn fenix 8 en zijn telefoon "allemaal heel goed" werkt. De vorige roadmap (de weg
naar 1.0, de mijlpalen M1 tot en met M16, het 1.1-programma en de eerste koers naar 2.0) staat ongewijzigd in
**[ROADMAP-HISTORIE.md](ROADMAP-HISTORIE.md)**. Het register van wat niet is gecontroleerd (paragraaf 7), de lijst
*Klaar per versie* (paragraaf 8) en de uitleg over releases (paragraaf 9) zijn meegegaan.

Dit plan heeft twaalf **sporen** (A tot en met L) met genummerde onderdelen, een **ladder** die die onderdelen in
releases giet, zeven **poorten** voor 2.0 en een **richting voor 3.0**. Een onderdeel kan van plaats wisselen op de
ladder; het nummer blijft, zodat een release note of een melding er altijd naar kan wijzen (bijvoorbeeld "B4").

Alles blijft **test-first**: eerst de test, dan de code, en niets gaat uit zonder groene CI. Wat zonder horloge, ring,
telefoon of account niet te controleren is, staat er eerlijk bij.

De afvinklijst voor proeven op echte apparaten en het terugdraaiplan staan in
**[PUBLIC_RELEASE.md](PUBLIC_RELEASE.md)**. Dit bestand is het plan; dat bestand is de lijst die je afvinkt.

**Legenda:** ✅ klaar · 🟡 op echte hardware geprobeerd, maar de proef is niet compleet · 🔜 volgende · 🧪 gebouwd en getest met nepgegevens, nog nooit op echte hardware of tegen de
echte dienst · ❓ heeft iets nodig dat alleen de eigenaar (of iemand buiten het project) kan geven · **S/M/L/XL** =
klein (een sessie), middel, groot (meerdere releases), heel groot

## 1. Waar we staan (v2.4.0, 2026-12-10)

- **Wat Cercis is.** Een Android-app die je Garmin-horloge, je Garmin-account, een Oura Ring, Health Connect en je
  eigen bestanden (FIT, GPX, TCX, hele archieven van Garmin en Strava) op je eigen telefoon samenbrengt, zonder server
  en zonder abonnement. Daarnaast een Python-server voor wie liever zelf host. AGPL-3.0, openbare repository,
  Nederlands, Engels, Duits en Frans (de laatste twee machine-draft, niet native nagekeken).
- **Op echte hardware bevestigd (ronde van 2026-12-03/04, v2.0.0-rc.5):** op een **fenix 8** (software 24.20, protocol
  151), een **Oura Ring 4 Ceramic** en een telefoon SM-G938B/DS op Android 17: Bluetooth-sync (herhaald, inclusief het
  herstel van een vastgelopen verbinding), live hartslag tijdens de sync, meldingen, weer, zoek mijn telefoon en horloge,
  agenda en muziek, een training en een route over Bluetooth, Health Connect met de widgets, Oura na opnieuw toestemming,
  en de sleutelkluis met app-vergrendeling. De updater is gecontroleerd, maar een volledige installatie via de updater is
  niet apart vastgelegd. Eerder al: de Garmin-account met eigen sleutel (2026-11-12,
  v0.4.0) en Bluetooth-sync met horlogebatterij en live hartslag (2026-11-28, v1.13.12). In de app dragen die bronnen het
  label *Getest op echt apparaat* met datum en versie; de rest draagt *Experimenteel*. **Nog open:** USB (T6), scherm tien
  minuten uit (T8), TalkBack, thema's, iconen en lettergrootte (T14), de batterijproef (T16), een winkelinstallatie en de
  native controle van Duits en Frans. Zie het register in paragraaf 7.
- **Kwaliteit:** ruim 1.400 tests over app, `core` en server, waarvan sinds v1.13.13 **fuzz-tests** die elke
  bestandslezer en elke Bluetooth-lezer met tienduizenden beschadigde invoeren bestoken; dat vond zeven echte fouten,
  die in v1.13.13 zijn gerepareerd. Een emulator-rooktest houdt elke release tegen.
- **Klein:** sinds v1.14.0 is de APK **6,4 MB** in plaats van 13,3 MB, omdat de code (de dex-bestanden) gecomprimeerd
  in de APK zit. Het budget ging van 14 naar **8 MiB**, met bijna 1,9 MB over.
- **Onderhoudbaar:** sinds v1.14.0 staan de schermtoestanden in een eigen bestand (`ui/AppState.kt`) en de
  doorgeefluiken naar horloge, Health Connect, meldingen, Garmin, Oura en AI in `ui/AppViewModelDevices.kt`;
  `AppViewModel.kt` ging van 1.754 naar 1.402 regels, zonder gedragswijziging. Een **pre-push-controle**
  (`tools/prepush.sh`) vangt opmaakfouten, een verouderde CHANGELOG en een versienummer dat niet overal gelijk is
  voordat CI dat doet.
- **Sinds v1.15.0: het retro-pakket, deel 1.** Een LCD-palet in vier tinten groen, scanlijnen over de stijl Retro en
  korte 8-bit-deuntjes als een sync iets nieuws binnenhaalt. Alles eigen ontwerp, alles standaard uit, en geen enkel
  beeld- of geluidsbestand erbij: de lijnen worden getekend en de deuntjes op de telefoon uitgerekend.
- **Sinds v1.16.0: level-up.** Speelt nieuwe data een trofee of een nieuw level vrij, dan zegt de app dat in een korte
  melding, met een eigen deuntje als de 8-bit-geluiden aan staan. Standaard uit; een grote import of de demo blijft
  stil, zodat je niet twintig felicitaties achter elkaar krijgt.
- **Sinds v1.17.0: de eregalerij.** Op de tab Trofeeën staan per afstand je vijf snelste runs, met de drie letters die
  je zelf kiest, zoals de tabel op een arcadekast. Bij het bouwen bleek dat de back-up je zelfgemaakte workouts nooit
  bewaarde (sinds v1.6.0); dat is gerepareerd.
- **Sinds v1.18.0: pixelmunten en "Op deze dag".** Elke trofee is een munt van 16 bij 16 pixels met een eigen plaatje,
  goud als je hem hebt en een dof silhouet als je hem nog moet halen (uit tekst getekend, dus geen APK-groei). Op Home
  staat wat je op deze datum in eerdere jaren deed.
- **Sinds v1.19.0: looptechniek.** Elke run toont tempo op vlak (GAP), cadans en paslengte, je kilometers naast je beste
  en je vorige run op dezelfde route, en herkende intervallen.
- **Sinds v1.20.0: drempel.** Op de tab Zones staan je drempel-hartslag (uit je beste 20 minuten van de laatste 90 dagen),
  tempozones en trainingstempo's (uit je VO2max); een run toont zijn tijd per tempozone en de tab Vorm geeft een
  trainingsstatus (productief, onderhoud, herstel, onproductief, te veel, te weinig).
- **Sinds v1.21.0: gezondheid door de jaren.** Onder de grafieken van Gezondheid: je HRV tegenover je eigen normale band,
  ademhaling en bloedzuurstof als trend (met een "te weinig metingen"-regel) en stappen, slaap en rusthartslag jaar op jaar.
- **Sinds v1.22.0: eerlijke coach.** De Coach-tab werkt ook zonder AI-sleutel: een terugblik op je laatste afgeronde
  planweek, je weekdoelen, je belasting en je stijging, en advies voor vandaag, elke zin met de bron en de cijfers eronder.
  Met een sleutel staat er een ingeklapte kaart *Wat gaat er naar de AI?* met de exacte tekst van de volgende vraag.
- **Sinds v1.23.0: open formaat.** Onder Instellingen staat *Alle gegevens (JSON)*: dezelfde inhoud als de back-up als gewone
  tekst met één record per regel, beschreven in `docs/OPEN-FORMAT.md` en door Herstellen weer in te lezen; en je trainingsplan
  is als agendabestand (`.ics`) te bewaren, met vaste identiteiten zodat opnieuw importeren bijwerkt in plaats van verdubbelt.
- **Sinds v1.24.0: Retro, deel 5.** Een level-up-melding ook bij een nieuw persoonlijk record (met sport, soort en waarde)
  en bij een weekdoel dat net gehaald is; en in de stijl Retro vraagt het plan na een gemiste week "CONTINUE?", met
  dezelfde twee keuzes (Toepassen, Niet nu) als altijd.
- **Sinds v1.25.0: back-up met wachtwoord.** Instellingen, Back-up en herstellen heeft *Back-up met wachtwoord*: het bestand zit
  in een AES-256-GCM-envelop met een sleutel uit PBKDF2-HMAC-SHA256, herstellen vraagt om het wachtwoord en doet niets zolang
  het niet klopt, en de envelop staat byte voor byte in `docs/OPEN-FORMAT.md` (een test opent een bestand dat met Python
  is gemaakt).
- **Sinds v1.26.0: ziek of geblesseerd.** Het dagboek kent *Geblesseerd* naast *Ziek*. Een planweek met drie of meer van die
  dagen telt niet als gemist (geen voorstel om te verschuiven, de coach zwijgt erover), en het advies voor vandaag is rust zolang
  vandaag of gisteren zo gemarkeerd staat.
- **Sinds v1.27.0: Retro-heatmap en Obtainium.** In de stijl Retro is de heatmap van al je routes een blokjeskaart (drie bij drie
  vierkantjes per blok, vier vaste tinten, een kader); de andere stijlen houden de vierkantjes. De installatiegids heeft een
  `obtainium://`-link die Obtainium met de repository al ingevuld opent, en een test bewaakt dat het filter alleen de APK pakt.
- **Sinds v1.28.0: eerlijke coach, deel 2.** Elk antwoord van de coach zegt hoeveel tokens het kostte (erin en eruit, zoals de
  aanbieder het meldt, ook het denkwerk van Gemini) en de kaart bovenaan telt het gesprek op; nooit een prijs, want die
  verschilt per account. Bij Claude staat het nieuwste model (`claude-fable-5-2`) vooraan in de keuze; de standaard blijft
  `claude-opus-5-5`, en een test bewaakt dat de app en de server dezelfde standaard houden.
- **Sinds v1.29.0: geschiedenis heel.** De tab Activiteiten toont *Mogelijk dubbel*: trainingen die binnen 90 seconden van
  elkaar beginnen, over alle bronnen heen (horloge, account, bestanden, met de hand). Eén tik voegt ze samen (de opname met
  GPS blijft en vult aan wat hij mist, ook hartslag per punt uit de andere opname) of houdt ze apart. Een activiteit waarvan
  de opname na afloop doorliep (vijf minuten of meer binnen 30 m van het eind) biedt aan dat stuk eraf te knippen. Beide
  kunnen ongedaan worden gemaakt.
- **Sinds v1.30.0: koppelbaar.** Tasker en Home Assistant kunnen een korte samenvatting lezen (stappen, rusthartslag,
  HRV, Body Battery, paraatheid, slaap, het advies, deze week, de laatste activiteit) als je dat aanzet: een broadcast
  `nl.tufein.openconnect.SUMMARY`, alleen lezen, alleen bij een verandering, beschreven in `docs/AUTOMATION.md` en op de
  privacypagina. Op de server leest `openconnect import export.zip` een hele Garmin- of Strava-export met de regels van de
  app (nooit overschrijven of verdubbelen), en de server wordt ook op Python 3.14 getest.
- **Sinds v1.31.0: thuisbasis.** De app kan naar je eigen OpenConnect-server schrijven (Instellingen, *Je eigen server*):
  activiteiten met routes, dagen en nachten, na elke synchronisatie, alleen over HTTPS met een token
  (`OPENCONNECT_PHONE_TOKEN`); de server overschrijft of verdubbelt nooit een training die hij al heeft. En de server kan
  bij elke nieuwe activiteit van de laatste zeven dagen een ondertekend bericht zonder route naar je eigen adres sturen
  (`OPENCONNECT_ACTIVITY_WEBHOOK_URL`). Beschreven in `docs/HOME-SERVER.md`.
- **Sinds v1.32.0: herkomst.** Elke release heeft een stuklijst (`openconnect-vX.Y.Z.cdx.json`, CycloneDX) van alles
  wat in de APK en de server zit, elke GitHub Action is vastgepind op een commit, en een test kent elk bestand dat het
  netwerk opgaat en faalt op een nieuw bestand zonder regel in het privacyregister. De reproduceerbare build kwam in
  v1.50.0; Gradle-verificatie van de afhankelijkheden staat nog open.
- **Sinds v1.33.0: zoek mijn telefoon.** Kies *Find my phone* op het horloge en de telefoon speelt zijn alarmgeluid, ook op
  stil, tot je op *Stop* tikt, het horloge stopt met zoeken of er twee minuten voorbij zijn (B5). Werkt zolang het horloge
  met de app verbonden is; met een nepwatch getest, op de fenix 8 nog te bevestigen.
- **Sinds v1.34.0: achteraf bewerken.** Naam, sport en een notitie van een activiteit zijn achteraf aan te passen; de bron,
  de tijden en de metingen blijven wat het horloge of de dienst opnam, en de bron staat zichtbaar op het scherm (E5). Een
  nieuwe synchronisatie overschrijft niets, een samenvoeging neemt de notitie mee, en de notities zitten in de back-up.
- **Sinds v1.35.0: prullenbak.** Een verwijderde activiteit gaat 30 dagen naar de prullenbak onderaan Activiteiten en is
  met spoor, naam en notitie terug te zetten (E4). Zolang ze daar staat, haalt geen synchronisatie of archief-import haar
  terug. Schema 8 (een tabel `trash`), met een migratietest vanaf elke eerdere versie.
- **Sinds v1.36.0: de widget in elke stijl.** De widget op het beginscherm volgt de pixelletters (readiness als
  arcadescore `072`) en krijgt in de stijl Retro een vierkant kader in de accentkleur; de kleuren komen uit het palet, ook
  LCD (G8). Spoor G is daarmee klaar op de echte schermafbeeldingen na (G10).
- **Sinds v1.37.0: racedag.** Een week vóór het racedoel staat er een raceweekkaart met aftellen, doeltijd en een
  tempoband per kilometer; in de week erna de loop van racedag naast het doel. Het schema dat meedenkt schuift geen gemiste
  training naar de afbouw of de week na de race (C9).
- **Sinds v1.38.0: de server als image, ook voor een Raspberry Pi.** Bij elke release staat de server als Docker-image
  voor amd64 en arm64 met checksum; elke pull-request bouwt en start het ook op arm64 (J5).
- **Sinds v1.39.0: routes naar het horloge.** Een GPX-route (uit een routeplanner of van een wedstrijdsite) of de route
  van een eigen activiteit wordt een FIT-parcours; via USB in `GARMIN/NewFiles` of als bestand om zelf te kopiëren.
  Over Bluetooth kan het sinds v1.54.0 ook (B15), en een echte fenix 8 moet het parcours nog accepteren (B8).
- **Sinds v1.40.0: waarom zegt de app dit?** Onder elke grafiek klapt een uitleg open: waar het getal vandaan komt (een
  apparaat zoals het binnenkwam, of de eigen schatting van de app), de grenzen van *goed*, *redelijk* en *let op* naast
  je eigen gemiddelde, uit welke dagen het komt en wat de trend vergelijkt (F3).
- **Sinds v2.4.0: sync als het horloge in de buurt komt.** Zet je *Op de achtergrond naar het horloge zoeken* aan, dan
  vraagt Android één keer om het onthouden horloge te koppelen en synchroniseert Cercis het zodra het in de buurt komt,
  ook met de app dicht. De drieturenjob blijft als terugval, en uitzetten of het horloge vergeten maakt de koppeling weer
  los. Het is met een nepwatch en een nep-CompanionDeviceManager getest; de nachtproef op Stefans telefoon staat nog open,
  dus het blijft **Experimenteel** (B3).
- **Sinds v2.3.0: opstartprofiel en eerlijke status.** Het appprofiel voor de
  eerste start is in CI op een emulator opgewekt en ligt nu op
  `app/src/main/baselineProfiles/baseline-prof.txt`, gedeeld door github en store
  (A9 ✅). Kaarten zonder datumreeks noemen kort of het getal op de telefoon is
  geteld, een eigen schatting is of live van het horloge komt (F4). Het register
  van echte-apparaatbewijs is bijgewerkt: Oura, Health Connect, trainingen naar
  het horloge en de sleutelkluis dragen datum en versie, de rest blijft
  experimenteel; tokens in de synchronisatielog worden ook in de instellingen
  gemaskeerd.
- **Sinds v2.2.0: netwerk, sync en opstart gecontroleerd.** De privacyverklaring
  wordt nu tegen elke netwerkverbinding getest: elke host die de app opent moet in
  het register staan, inclusief de updater-omleiding, en de eigen-server-kaart
  toont het adres dat je zelf invulde (P4). Handmatige, horloge-verzoek- en
  achtergrondsync delen één atomaire claim, met afkoelcheck en een nette reset als
  een worker stopt (B3). De emulatorwandeling meet de koude start (beste van
  drie, 20 s grens); het eigen opstartprofiel is inmiddels vastgelegd (zie v2.3.0).
- **Sinds v2.1.0: uitleg ook op kaarten zonder grafiek.** De uitleg *Waarom zegt
  de app dit?* uit v1.40.0 staat nu ook op de meetkaarten zonder grafiek op
  *Vandaag* (rusthartslag, Body Battery, stress, slaap en gemiddelde stappen) en
  *Gezondheid* (paraatheid, slaapscore, Body Battery en stress). Elke kaart met
  een datumreeks toont bron, berekening, grenzen en trend in een dichtgeklapte
  uitleg; kaarten zonder `ChartMetric`-reeks (activiteiten, afstand, duur)
  blijven zonder uitleg (F3).
- **Sinds v2.0.0: de eerste stabiele release.** De eigenaar vroeg om 2.0 nu als volle release uit te brengen. De
  tien onderdelen van de acceptatieronde zijn met de hand op echte apparaten doorlopen (fenix 8 met software 24.20 en
  protocol 151, telefoon SM-G938B/DS met Android 17, Oura-ring 4 Ceramic); dat is smaller dan de volledige T1-T17-lijst,
  zie paragraaf 7. P6 is groen; P1, P2, P5 en P7 wachten nog op bewijs van
  Stefan of van buiten het project, P3 op native controle van Duits en Frans en P4 is deels open.
- **Sinds v2.0.0-rc.5: één GATT-verbinding voor hartslag en sync.** De Watch-log van een echte fenix 8 liet zien dat
  een sync een tweede Bluetooth-verbinding opende terwijl de live-hartslagverbinding actief bleef; het horloge sloot
  daarop zijn handles en de sync-handshake liep vast. Sync leent nu dezelfde geregistreerde verbinding en alle
  horloge-openingen reserveren de enkele GATT-plek. De maker bevestigde de tien onderdelen van de acceptatieronde op echte
  apparaten (fenix 8, Oura-ring en Android-telefoon), met live hartslag actief tijdens sync; dit onderdeel werkt goed.
- **Sinds v2.0.0-rc.4: agenda en muziek op het horloge.** Agenda-afspraken zonder antwoord op de uitnodiging werden
  overgeslagen; de query laat een lege `SELF_ATTENDEE_STATUS` nu toe. De muziekschakelaar werkt meteen op een open
  verbinding in plaats van pas na opnieuw verbinden, en het horloge krijgt de nieuwe capabilities en track direct.
  Het agenda-antwoord volgt het `include_all_day`-veld van het horloge. Geen nieuwe functie en geen schemawijziging.
- **Sinds v2.0.0-rc.3: sync herstelt een vastgelopen horlogeverbinding.** Liep de berichtenlaag van het horloge vast
  terwijl de bluetoothverbinding bleef leven (bekend fenix 8-gedrag), dan verbreekt de sync nu de gedeelde verbinding
  en bouwt de meldingendienst hem automatisch opnieuw op; de volgende sync leest over een verse verbinding. Geen
  nieuwe functie en geen schemawijziging.
- **Sinds v2.0.0-rc.2: een beschadigde back-up wordt netjes geweigerd.** Een back-upkop met een lijst of object op de
  plaats van `format` of `version` gaf een interne fout; de app zegt nu dat de back-up niet klopt en laat je gegevens
  staan. Geen nieuwe functie en geen schemawijziging.
- **Sinds v2.0.0-rc.1: de code staat stil.** De eerste release candidate voor 2.0 brengt geen nieuwe functie; alleen
  bewijs, reparaties en de zeven poorten tellen nog. 2.0 is de som van alles vanaf v0.1.0 tot en met v1.71.0. De poorten
  staan in paragraaf 3; P6 mist nog drie CI-runs op rij.
- **Sinds v1.71.0: nul compilerwaarschuwingen.** De app en de core bouwen met `allWarningsAsErrors`; een nieuwe
  waarschuwing laat de build falen. De vijf wachtwoordvelden delen één kleine functie en de twee oude
  Bluetooth-aanroepen hebben een gerichte onderdrukking voor Android 9 (A6).
- **Sinds v1.70.0: een eigen sleutelkluis.** AI-, Garmin- en Oura-sleutels staan in een eigen AES-256-GCM-kluis op de
  Android Keystore in plaats van in het afgeschreven `EncryptedSharedPreferences`; de oude waarden worden één keer
  overgezet en de oude opslag blijft als terugval staan (H3).
- **Sinds v1.69.0: statistieken van het horloge.** Een activiteit van je horloge toont een kaart *Statistieken* zoals
  Garmin Connect: de verstreken tijd als je pauzeerde, de tijd en het tempo in beweging, het snelste tempo of de
  topsnelheid, de daling en de temperatuur aan de pols. Het staat in de samenvatting van het activiteitsbestand;
  Cercis bewaart het in de database (schema 15), de back-up en een FIT-export (C11).
- **Sinds v1.68.0: ronden van het horloge.** Een activiteit van je horloge toont de ronden die het vastlegde (de
  rondeknop, automatische ronden of de stappen van een training) zoals Garmin Connect: per ronde de afstand, de tijd,
  het tempo of de snelheid, de hartslag, het vermogen en de klim, en bij een training wat de stap was. Het staat in het
  activiteitsbestand zelf; Cercis bewaart het in de database (schema 14), de back-up en een FIT-export (C2).
- **Sinds v1.67.0: banen zwemmen.** Een zwembadtraining van je horloge toont zijn banen zoals Garmin Connect: per
  interval tussen twee pauzes de slag, de banen, de afstand, de tijd, de SWOLF en de rust, met de totalen, de slagen per
  baan, het tempo per 100 m en de lengte van het bad. Het staat in het activiteitsbestand zelf; Cercis bewaart het in de
  database (schema 13), de back-up en een FIT-export (C7).
- **Sinds v1.66.0: sets van een krachttraining.** Een krachttraining van je horloge toont zijn sets zoals Garmin Connect:
  de oefening, de herhalingen en het gewicht of de tijd, de rust na elke set en de totalen. Het staat in het
  activiteitsbestand zelf; Cercis bewaart het in de database (schema 12), de back-up en een FIT-export (C8).
- **Sinds v1.65.0: Training Effect bij een activiteit.** Een activiteit van je horloge toont het Training Effect dat
  het horloge uitrekende (aeroob en anaeroob, 0 tot 5, in Garmins woorden), de belasting en, als je dat op het horloge beantwoordde,
  hoe zwaar het voelde en hoe je je voelde. Het staat in het activiteitsbestand zelf; Cercis bewaart het in de database
  (schema 11), de back-up en een FIT-export. Hersteltijd en Performance Condition nog niet (B2).
- **Sinds v1.64.0: maximale hartslag van het horloge.** De synchronisatie leest wat het horloge in elk activiteitsbestand
  schrijft (zijn maximum, drempel en rusthartslag en hoe het zijn zones uitrekent). Het tabblad *Zones* biedt dat maximum
  aan met één knop en zegt het als het horloge zijn zones anders uitrekent; zonder die knop verandert er niets (B10).
- **Sinds v1.63.0: instellingen van de telefoon naar het horloge.** Na elke verbinding hoort het horloge of het nieuwe
  bestanden zelf mag uploaden (aan zolang *Synchroniseren als het horloge erom vraagt* aan staat), of de telefoon weer
  geeft en dat er geen weerwaarschuwingen komen, zoals Garmin Connect en Gadgetbridge het vertellen. Omzetten vertelt een
  open verbinding het meteen; niets gaat de telefoon uit (B23).
- **Sinds v1.62.0: tijd en tijdzone naar het horloge.** Verandert de klok of de tijdzone van de telefoon (op reis, of met
  de hand), en elke keer dat de verbinding van de meldingen opkomt, vertelt de telefoon het horloge dat de tijd veranderd
  is; het horloge vraagt dan de tijd en krijgt de zone van de telefoon, zoals bij Garmin Connect. Geen schakelaar, niets
  gaat de telefoon uit (B22).
- **Sinds v1.61.0: synchroniseren als het horloge erom vraagt.** Na een activiteit, na de nacht of als je op het
  horloge *Synchroniseren* kiest, zegt het horloge dat het iets nieuws heeft, en de app synchroniseert dan zelf, zoals
  Garmin Connect. Dat werkt terwijl de meldingen de verbinding openhouden, staat standaard aan, houdt minstens twee
  minuten tussen twee automatische keren (langer zolang ze niets nieuws vinden) en zegt op de kaart wanneer het horloge
  het laatst vroeg en wat ermee gebeurde (B21).
- **Sinds v1.60.0: Connect IQ-apps op het horloge.** Een dichtgeklapte kaart op het horlogescherm vraagt het horloge via
  Bluetooth welke wijzerplaten, apps, activiteiten, widgets, gegevensvelden en muziekaanbieders erop staan, met versie,
  grootte en de vrije ruimte, gegroepeerd zoals Garmin Connect ze toont; de eigen apps van het horloge worden geteld en op
  verzoek getoond. Alleen lezen, alleen in het geheugen, het logboek telt alleen (B20).
- **Sinds v1.59.0: horlogecontrole.** Een dichtgeklapte kaart op het horlogescherm zegt per horlogefunctie (meldingen,
  agenda, muziek, weer, zoek mijn telefoon en horloge, de live waarden, routes en trainingen via Bluetooth) of het
  verbonden horloge echt meedeed, hoe ver het kwam en wanneer, gelezen uit wat de Bluetooth-kant toch al opschrijft. Met
  één knop staat de lijst op het klembord om door te sturen: zo kan Stefan in één keer laten zien wat op de fenix 8 werkt.
  Alleen standen en tijden, in het geheugen (B19).
- **Sinds v1.58.0: meer live waarden.** Met de schakelaar *Meer live waarden* op de horlogekaart laat de app ook de
  calorieën van vandaag (totaal en actief), de verdiepingen, de Body Battery-lading en de ademhaling zien die het horloge
  doorgeeft, elk met zijn eigen tijdstip en alleen als het horloge ze geeft. Vier diensten van dezelfde multi-link-verbinding
  als de stappen, apart van die schakelaar omdat elke dienst iets is wat het horloge moet beantwoorden; alleen in het
  geheugen (B18). Nog niet op een echte fenix 8 gezien.
- **Sinds v1.57.0: live stappen.** Met de schakelaar *Live stappen* op de horlogekaart laat de app de stappen zien die het
  horloge vandaag telde, met het dagdoel, terwijl het verbonden is, zoals Garmin Connect doet. Het horloge stuurt ze zelf
  zodra de realtime-stappendienst een handvat heeft; het getal blijft in het geheugen, wordt nergens bewaard en gaat nergens
  heen (B17). Nog niet op een echte fenix 8 gezien.
- **Sinds v1.56.0: een plek voor het weer.** Vraagt het horloge om weer zonder een plek te noemen (een horloge zonder
  positiebepaling doet dat), dan gebruikt de telefoon de plek die je zelf koos: onder *Weer op het horloge* zoek je een plaats
  op naam bij Open-Meteo (alleen de getypte naam gaat mee), kies je er een van hooguit vijf en blijft die staan tot je hem
  vergeet. De plek die het horloge zelf noemt wint altijd, en zonder keuze doet de app wat hij deed (B14). Nog niet op een
  echte fenix 8 gezien.
- **Sinds v1.55.0: trainingen naar het horloge zonder kabel.** De geplande lopen van de komende 7 dagen en je eigen
  trainingen gaan over Bluetooth naar het onthouden horloge, bestand na bestand over één verbinding met één voortgangsbalk
  en, als het horloge halverwege stopt, de reden en hoeveel er al was aangekomen. Dezelfde bestanden als via USB; de
  uploadmotor van v1.54.0 deed al alles. Nog niet op een echte fenix 8 gezien (B16).
- **Sinds v1.54.0: routes naar het horloge zonder kabel.** Een GPX-route of de route van een eigen activiteit gaat over
  Bluetooth als parcours naar het onthouden horloge, met een voortgangsregel en een reden als het niet lukt. Het is het
  eerste bestand dat de app *naar* het horloge stuurt (`core/watch/ble/GarminUpload.kt`); trainingen namen daarna dezelfde
  weg (B16). Nog niet op een echte fenix 8 gezien (B15).
- **Sinds v1.53.0: zoek mijn horloge.** Een knop op de Watch-kaart laat het horloge bellen en trillen (de andere kant van
  *Zoek mijn telefoon*), over de verbinding die er al is of een eigen, met stoppen en een regel die zegt wat er gebeurt of
  waarom het niet lukte. Nog niet op een echte fenix 8 gezien (B13).
- **Sinds v1.52.0: de naam van de muziekspeler, en een lijst naast Garmin Connect.** Het muziekscherm van het horloge toont
  welke app speelt (met toegang tot meldingen, standaard uit zoals de rest van de muziek); `docs/CONNECT-PARITY.md` zet
  alles wat de Connect-app op een gekoppeld horloge doet naast wat Cercis doet, met per regel of het te bouwen is (B6, B13).
- **Sinds v1.51.0: weer op het horloge.** De weerwidget van het horloge krijgt weer van de telefoon: het horloge noemt
  zijn plek, de telefoon zoekt hem (op een kilometer afgerond) op bij Open-Meteo en antwoordt als FIT-records of als de JSON
  van Garmins weerserver, wat het horloge ook vraagt; standaard uit, met een regel van het laatst gestuurde weer. Nog niet op
  een echte fenix 8 gezien (B7).
- **Sinds v1.50.0: reproduceerbare build.** Dezelfde bron geeft dezelfde APK op de handtekening na (428 van 428
  bestanden gelijk, ook vanuit een andere map); `tools/apk_diff.py` vergelijkt twee APK's en de nachtwacht bouwt elke
  nacht twee keer en vergelijkt (H8).
- **Sinds v1.49.0: tests die bijten.** PIT verandert de inzichtberekeningen op kleine punten en elke pull request
  faalt als de tests minder dan 88% van die veranderingen merken (nu 91%, na randtests op elke grens die onbewaakt bleek);
  `docs/ARCHITECTURE.md` beschrijft nu ook de Android-app (A8, L2).
- **Sinds v1.48.0: nachtwacht.** Elke nacht fuzzt de workflow *Nightly* de parsers met een nieuwe seed en tien keer
  zoveel gevallen (de seed staat in de samenvatting, één commando herhaalt de run), en `tools/ci_health.py` zegt per
  workflow of `main` drie keer groen is en welke runs pas na een herkansing groen werden; wiebels staan in
  `docs/FLAKES.md` (A7, A11, A12).
- **Sinds v1.47.0: meer dan één horloge.** De app onthoudt de drie horloges die je laatst synchroniseerde; met één tik
  wordt een ervan het huidige horloge, zonder opnieuw te koppelen. Synchroniseren, meldingen, muziek en de batterij op
  Home volgen het huidige horloge, en elk horloge houdt zijn eigen batterijmeting (B11).
- **Sinds v1.46.0: slaapregelmaat.** Nachten bewaren nu wanneer ze begonnen en eindigden (horloge, Garmin-account,
  Health Connect; schema 10), en de kaart *Slaapritme* toont naast de spreiding in lengte de Sleep Regularity Index
  (0 tot 100) met je gewone bedtijd en opstaantijd, uit minstens vijf paren van opeenvolgende dagen (D3).
- **Sinds v1.45.0: muziekbediening op het horloge.** Met de schakelaar aan (standaard uit) spelen, pauzeren en
  verspringen de muziekknoppen van het horloge de muziek op de telefoon en zetten ze het volume harder of zachter; met
  toegang tot meldingen ziet het horloge ook titel, artiest en album. Met nepwatch getest, op de fenix 8 te bevestigen (B6).
- **Sinds v1.44.0: meedoen is makkelijker.** `CONTRIBUTING.md` zegt per soort toevoeging (horlogemodel, thema, taal,
  bron, tabel, scherm) wat je verandert en welke test je tegenhoudt; drie meldingsformulieren (hardwareproef, horloge via
  Bluetooth, export-import) vragen precies wat helpt en nooit gezondheidswaarden; de README heeft dit plan kort in het
  Engels (L3, L4, I7).
- **Sinds v1.43.0: hartslag naar Health Connect.** Sta je het (optioneel) toe, dan gaat de hartslag van elke activiteit
  mee met de training: één meting per vijf seconden, alleen tijdens de activiteit, hoogstens 3000. Wat al verstuurd was,
  gaat één keer opnieuw met hartslag (D7, deel 1).
- **Sinds v1.42.0: agenda op het horloge.** Een schakelaar op de horlogekaart (standaard uit, Android vraagt eerst
  toegang tot je agenda). Vraagt het horloge om de agenda, dan krijgt het titel, plaats en tijden van de afspraken van
  vandaag en morgen; nooit beschrijving, organisator of gasten, en een eigen regel in *Wat verlaat je telefoon* (B4).
- **Sinds v1.41.0: bloeddruk.** Een kaart op Gezondheid om een meting te typen, en metingen van een bloeddrukmeter via
  Health Connect (optionele toestemming). De ESC-indeling van 2024, het gemiddelde van 30 dagen en ochtend en avond
  apart. Schema 9 (een tabel `blood_pressure`), in de back-up en het open formaat (D5).
- **Wat nog zwak is:**
  1. **De meeste bronnen zijn nooit op echte hardware geprobeerd:** USB, Health Connect, Oura, de AI-sleutels, de
     updater, de archief-import met een echte export en de winkelvariant. Dat is spoor B, D, E en F, en de rij in
     paragraaf 6.
  2. **De ondertekeningssleutel staat nog in een privé-conceptrelease** in plaats van in GitHub-secrets met een
     offline kopie (H1). Alleen Stefan kan dat veranderen; de sleutel zelf mag **niet** worden vervangen, want dan
     werkt geen enkele geïnstalleerde app nog bij.
  3. **De compilerwaarschuwingen** in eigen code moeten naar nul (A6). De waarschuwingen van de afgeschreven
     sleutelkluis zijn met H3 verdwenen; de resterende waarschuwingen zijn nog niet opgeruimd.
  4. **De naam Cercis is juridisch niet gecontroleerd** en er is geen Play-account; de winkelvariant blijft daarom
     ongepubliceerd (I1, I2).
  5. **`AppViewModel` is nog steeds één klasse voor alle schermen** (A5).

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

### Waar 3.0 heen gaat: je eigen sportlab

Na 2.0 is de vraag niet meer "kan ik zonder Garmin Connect", maar "kan ik met mijn eigen gegevens alles wat ik wil".
De richting, nog zonder belofte:

- **Al je eigen apparaten, niemand ertussen.** Telefoon, tablet en een eigen server houden elkaar bij, eind-tot-eind
  versleuteld, met het open formaat (K1) als contract. Geen cloud van ons.
- **Analyses als bouwstenen.** Elke berekening (vorm, VO2max, drempel, slaapritme) is nu al een zuivere functie met
  tests. In 3.0 wordt dat een gedocumenteerde laag waar iemand anders een eigen analyse aan kan toevoegen, met dezelfde
  testregels.
- **Een eerlijke coach die op de telefoon blijft.** Regelgebaseerd waar dat kan, AI alleen als jij een sleutel geeft,
  en altijd met de bron erbij.
- **Beslissingen die bij Stefan liggen (❓):** een eigen Connect IQ-dataveld op het horloge (botst met *geen
  horlogecompanion* uit paragraaf 10), synchroniseren tussen telefoons in één huishouden, en of de server een eigen
  webweergave krijgt.

## 3. De zeven poorten van 2.0

2.0 gaat uit als **alle zeven** poorten groen zijn. Een poort gaat pas op groen als het bewijs in de repository staat
(een test, een release note of een gedateerde proef), niet omdat het idee goed klinkt.

| Poort | Nu | Moet waar zijn | Sporen |
|-------|----|----------------|--------|
| **P1 Geschiedenis** | 🧪 | Elke bron die de app noemt importeert zonder verlies, een tweede import verdubbelt niets, alles komt terug uit een back-up, en de archief-import is met minstens één echte Garmin- of Strava-export bevestigd | E, K |
| **P2 Echt** | 🧪 | Elke bron is op echte hardware of tegen de echte dienst geprobeerd en gedateerd, of draagt in de app het label *Experimenteel* | B, D, F |
| **P3 Talen** | 🧪 | Nederlands, Engels, Duits en Frans volledig; de taaltest faalt op een ontbrekende regel; Duits en Frans native nagekeken | I |
| **P4 Uitleg** | 🧪 | Elke meettegel met een datumreeks noemt zijn bron en berekening; tegels zonder `ChartMetric`-reeks blijven bewust zonder uitleg (zie F3); *Wat verlaat je telefoon* klopt met de code en met een netwerktest | F, H |
| **P5 Bereik** | 🧪 | De app werkt zonder server, netwerk en updater; een winkelversie en de GitHub-versie botsen niet; minstens één winkelinstallatie of een reproduceerbare F-Droid-build | I |
| **P6 Fundament** | ✅ v2.0.0-rc.3 | Nul compilerwaarschuwingen in eigen code als CI-poort, geen afgeschreven beveiligings-API's, fuzz-tests over elke lezer, drie CI-runs op rij groen zonder opnieuw starten, APK binnen budget | A, H |
| **P7 Sleutel** | ❓ | De ondertekeningssleutel in GitHub-secrets met een offline kopie, de conceptrelease weg, privé melden van kwetsbaarheden aan | H |

**Wat er al groen is binnen P6:** de fuzz-tests (v1.13.13), het APK-budget (v1.14.0), de eigen sleutelkluis
(v1.70.0), nul compilerwaarschuwingen (v1.71.0) en sinds v2.0.0-rc.3 drie CI-runs op rij groen zonder opnieuw starten.
Stand 2026-12-02: alle 6 workflows zijn drie keer groen op main. `Nightly` #3/#4/#5 (46935257681, 46935261666,
46936049649) zijn verse groene runs op d60e227, alle drie attempt 1. De `branch=main`-index van de runs-API loopt
achter op workflow_dispatch: `tools/ci_health.py` ziet deze runs pas nadat GitHub de index bijwerkt (na de volgende
push naar main); de per-workflow lijst toont ze nu al. `Release` #175/#176/#177 zijn alle drie attempt 1; de oude
herkansing #163 staat gesloten in docs/FLAKES.md.

## 4. De sporen

Elk onderdeel heeft een nummer, wat het is, hoe we weten dat het klopt, een maat en waar het op wacht. Een ✅ noemt de
versie waarin het uitkwam.

### A. Kwaliteit en fundament

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| A1 | ✅ v1.13.13 Fuzz-tests over elke bestands- en Bluetooth-lezer (app, `core`, server) | Vaste seeds; elke andere uitzondering dan de eigen fout faalt | M | — |
| A2 | ✅ v1.14.0 Dex gecomprimeerd in de APK: 13,3 naar 6,4 MB, budget 8 MiB | `check_apk_size.py` in elk pull request en elke release; zipalign en apksigner groen | S | — |
| A3 | ✅ v1.14.0 Pre-push-controle: ruff, CHANGELOG, versie op vier plekken, release note bestaat | `tests/unit/test_prepush.py` | S | — |
| A4 | ✅ v1.14.0 Eén scroll-helper voor schermtests (`scrollToText`, ook in `clickText`) | De Home-tests die wisselend faalden gebruiken hem | S | — |
| A5 | AppViewModel per scherm: eigen ViewModels voor Home, Gezondheid, Inzichten, Activiteiten, Horloge en Instellingen, gedeelde toestand in de repository. Stap 1 (toestanden en doorgeefluiken naar eigen bestanden) is ✅ v1.14.0 | Elke schermtest blijft groen zonder aanpassing van de verwachting | M | — |
| A6 | ✅ v1.71.0 Nul compilerwaarschuwingen in `app` en `core`, met `allWarningsAsErrors` als CI-poort | De build faalt op een nieuwe waarschuwing | S/M | — |
| A7 | ✅ v1.48.0 Nachtelijke fuzz-run met nieuwe seeds (geplande workflow); een gevonden fout komt als test met die seed terug | De workflow draait elke nacht en bewaart de seed | S | — |
| A8 | ✅ v1.49.0 (score 91, drempel 88) Mutatietests (PIT) op de inzichtberekeningen in `core`, met een minimumscore | Rapport als CI-artefact; een daling faalt | M | — |
| A9 | ✅ v2.3.0 Opstartprofiel (baseline profile) en een opstartbudget in de prestatietest | De emulatorwalk meet de koude start (`am start -W`, beste van drie), schrijft `startup.txt` als artefact en faalt boven 20 s; `tests/unit/test_startup_budget.py` houdt het getal gelijk. Het appprofiel is opgenomen in *Emulator smoke*-run 47682843690 (2026-12-06, artefact `baseline-profile-github`, 17.190 regels) en vastgelegd in `app/src/main/baselineProfiles/baseline-prof.txt`, gedeeld door github en store; `tests/unit/test_baseline_profile.py` bewaakt pad en workflow. De benchmark-builds blijven buiten de APK en het 8 MiB-budget | M | — |
| A10 | Gradle-configuratiecache en buildcache in CI | CI-tijd per job vóór en na in de release note | S | — |
| A11 | ✅ v1.48.0 "Drie keer groen" meten: een script leest de laatste runs van `main` en zegt of G4/P6 haalbaar is | Script met een test op een opgenomen API-antwoord | S | — |
| A12 | ✅ v1.48.0 (deels: de schermtests schrijven hun herkansing nog niet zelf weg) Register van wiebelende tests: elke herkansing komt in een bestand, doel nul | De rooktest en de schermtests schrijven hun herkansing weg | S | — |
| A13 | StrictMode in debug-builds: schijf of netwerk op de hoofdthread is een fout | Robolectric-test die een overtreding opvangt | S | — |
| A14 | Afhankelijkheden bij zonder sprongen: Dependabot per familie blijft, elke grote sprong een eigen release | CI groen, rooktest groen | S per keer | — |

### B. Het horloge (fenix 8 en andere Garmins)

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| B1 | ✅ v1.13.13 Bluetooth-sync, horlogebatterij, meldingen en live hartslag bevestigd op een fenix 8 | Stefans melding van 2026-11-28 | — | — |
| B2 | 🟡 v1.65.0 (deels) **Training Effect** (aeroob en anaeroob, velden 24 en 137 van de sessie), de belasting (168) en hoe zwaar het voelde en hoe je je voelde (192 en 193) uit de FIT van een activiteit, met Garmins woorden en een uitleg; **hersteltijd** en **Performance Condition** nog niet: die staan niet in de beschreven velden van het FIT-profiel | Eigen FIT-exports heen en terug, back-up, samenvoegen, schema 11 vanaf elke versie; later een echte fenix 8-FIT als vast bestand | L | ❓ één echte activiteit van Stefans fenix 8 (voor hersteltijd en Performance Condition) |
| B3 | 🧪 v2.4.0 **Synchroniseren zonder de app te openen:** de bestaande achtergrondschakelaar vraagt bij aanzetten via Android's CompanionDeviceManager de associatie van het onthouden horloge (systeemvenster, Android 12+; op Android 9 tot 11 blijft alleen de periodieke job), en een aanwezigheidsmelding plant één run van dezelfde `GarminBleSyncWorker` met de bestaande atomaire claim, afkoelcheck en "batterij niet laag"-beperking. De drieturenjob uit v2.2.0 blijft ongewijzigd als terugval; uitzetten, vergeten of vervangen disassocieert. Geen scan, geen pairing, geen netwerk | Robolectric met een nep-CompanionDeviceManager en een nepwatch: associatie bij aanzetten (met en zonder horloge), disassociatie, één run bij aanwezigheid zonder stapelen, en de periodieke job ernaast. **Echt: de nachtproef op Stefans telefoon staat nog open**; daarom blijft dit Experimenteel | L | ❓ nachtproef van Stefan |
| B4 | ✅ v1.42.0 (op de fenix 8 te bevestigen) **Agenda op het horloge:** het horloge vraagt nu al om afspraken en krijgt "geen afspraken"; met toestemming (standaard uit) krijgt het de echte afspraken van vandaag en morgen, met een regel in *Wat verlaat je telefoon* | Nepwatch stuurt de agendavraag; het antwoord bevat de afspraken | M | bevestiging op fenix 8 |
| B5 | ✅ v1.33.0 (op de fenix 8 te bevestigen) **Zoek mijn telefoon** vanaf het horloge: de telefoon gaat over, ook op stil | Nepwatch stuurt het verzoek; de app start het geluid | S/M | protocol bevestigen op fenix 8 |
| B6 | ✅ v1.45.0 (op de fenix 8 te bevestigen) **Muziekbediening** van de telefoon vanaf het horloge (afspelen, volgende, volume), en wat er speelt op het muziekscherm van het horloge | Nepwatch; Android MediaSession in Robolectric | M | bevestiging op fenix 8 |
| B7 | ✅ v1.51.0 (op de fenix 8 te bevestigen) **Weer op het horloge** via Open-Meteo (geen sleutel), standaard uit, alleen een afgeronde plek die het horloge zelf noemt; zowel als FIT-records (GFDI 5014) als als de JSON van Garmins weerserver (protobuf) | Nepwatch en nep-Open-Meteo; privacytest op velden en netwerkgrens | M | bevestiging op fenix 8; vaste plek als het horloge er geen noemt |
| B8 | ✅ v1.39.0 (via USB en als FIT-bestand; via Bluetooth nog niet) **Routes naar het horloge:** een GPX wordt een FIT-course en gaat via Bluetooth of USB naar het horloge | Course-FIT tegen de FIT-specificatie; echte proef | L | ❓ of een fenix 8 de course accepteert |
| B9 | Garmin's nieuwere **protobuf-bestandssync** naast de bestaande GFDI-sync | Nepwatch met opgenomen berichten | L | ❓ een opname van Stefans horloge |
| B10 | ✅ v1.64.0 (met een bestand van de fenix 8 te bevestigen) **Maximale hartslag uit het horloge:** de synchronisatie leest uit elk activiteitsbestand `zones_target`, `user_profile` en de `time_in_zone` van de sessie (maximum, drempel, rusthartslag, rekenwijze); het tabblad Zones biedt het maximum van de nieuwste activiteit aan met één knop en zegt het als het horloge zijn zones uit de hartslagreserve, de drempel of eigen grenzen rekent. Gewicht en de eigen zonegrenzen van het horloge niet: Cercis heeft geen gewicht om aan te passen, en de grenzen van het horloge passen niet op zones in procenten van het maximum | Eigen export met de berichten erbij zoals een horloge ze schrijft; waarden die geen hart haalt; de nieuwste wint; nooit stil overschrijven (de instelling blijft tot de knop) | M | een activiteit van de fenix 8 (het tabblad Zones na de eerste synchronisatie) |
| B11 | ✅ v1.47.0 (met twee echte horloges te bevestigen) **Meer dan één horloge:** wisselen zonder opnieuw te koppelen, met per horloge een eigen batterij | Twee nepwatches in één test | M | — |
| B12 | USB-proef (T6) en scherm-uit-proef (T8) en batterijproef (T16) uit `PUBLIC_RELEASE.md` | Gedateerde rij in het register | S | ❓ Stefan |
| B13 | ✅ v1.53.0 (op de fenix 8 te bevestigen) **Zoek mijn horloge** vanaf de telefoon: een knop op de horlogekaart laat het horloge trillen en piepen (protobuf `find_my_watch_service`, zoals Gadgetbridge) | Nepwatch | S | bevestiging op fenix 8 |
| B15 | ✅ v1.54.0 (op de fenix 8 te bevestigen) **Routes naar het horloge over Bluetooth:** een GPX-route of de route van een activiteit als parcours (bestandssoort 128/6) via `CREATE_FILE`, `UPLOAD_REQUEST` en `FILE_TRANSFER_DATA`, zoals Gadgetbridges `FileTransferHandler` | Nepwatch dat het bestand stuk voor stuk aanneemt en terugleest | M | bevestiging op fenix 8 |
| B16 | ✅ v1.55.0 (op de fenix 8 te bevestigen) **Trainingen naar het horloge over Bluetooth:** de komende 7 dagen van het plan en de eigen trainingen als trainingsbestanden (bestandssoort 128/5) met de uploadmotor van B15 | Nepwatch dat alle bestanden aanneemt en terugleest; partiële mislukking houdt het aantal aangekomen | S | bevestiging op fenix 8 |
| B17 | ✅ v1.57.0 (op de fenix 8 te bevestigen) **Live stappen:** de stappen van vandaag en het dagdoel, live op de horlogekaart, via de multi-link-dienst *realtime steps* (7) zoals Gadgetbridge; het getal alleen in het geheugen | Nepwatch dat de dienst geeft, weigert of onleesbare pakketten stuurt; test dat er niets in de instellingen komt | S | bevestiging op fenix 8 |
| B18 | ✅ v1.58.0 (op de fenix 8 te bevestigen) **Meer live waarden:** calorieën (dienst 8), verdiepingen (9), Body Battery (20) en ademhaling (21) live op de horlogekaart, zoals Gadgetbridge de pakketten leest; elk getal alleen in het geheugen, elke dienst apart geregistreerd zodat een weigering de rest niet raakt | Nepwatch dat de vier diensten geeft, er één weigert, er één sluit, onleesbare pakketten stuurt en *niet bekend* meldt; test dat er niets in de instellingen of het logboek komt | S | bevestiging op fenix 8 |
| B19 | ✅ v1.59.0 **Horlogecontrole:** per horlogefunctie of het echte horloge meedeed (gevraagd, werkt, geweigerd, ging mis) en wanneer, gelezen uit de regels van het logboek, met een kopieerknop; de sessie logt per live dienst één keer dat de eerste meting kwam (zonder waarde). Alleen standen in het geheugen, geen logregels | Regels overgenomen uit de code die ze schrijft; een sessie met het nepwatch waarvan het echte logboek door de controle gaat; het hele scherm met regels in het spoor, kopiëren en opnieuw beginnen | S | Stefans gekopieerde controle van de fenix 8 |
| B20 | ✅ v1.60.0 (op de fenix 8 te bevestigen) **Connect IQ-apps op het horloge:** de lijst die Garmin Connect onder het toestel toont (wijzerplaten, apps, activiteiten, widgets, gegevensvelden, muziek) met versie, grootte en vrije ruimte, gevraagd met de protobuf-dienst `connect_iq_installed_apps` zoals Gadgetbridge; de eigen apps van het horloge apart. Alleen lezen: verwijderen, starten, uitzetten en installeren schrijven op het horloge en wachten op een echt horloge | Nepwatch dat de lijst in één of meer stukken geeft, onleesbaar antwoordt of zwijgt; de controller met elke reden, wisselen van horloge en wachten op elkaar; de kaart | S | bevestiging op fenix 8 |
| B21 | ✅ v1.61.0 (op de fenix 8 te bevestigen) **Synchroniseren als het horloge erom vraagt:** het SYNCHRONIZATION-bericht (GFDI 5037) dat de sessie tot nu toe alleen bevestigde, gelezen zoals Gadgetbridge (soort en bitmasker; een synchronisatie waard bij trainingen, activiteiten, een activiteitssamenvatting, slaap of *Synchroniseren* op het horloge), en dan dezelfde synchronisatie als de knop over de open verbinding van de meldingen; twee seconden wachten, minstens twee minuten tussen automatische keren (verdubbeld zolang ze niets vinden, tot een uur), één poging extra als de verbinding bezig is | Nepwatch dat het bericht in elke vorm stuurt; de controller met een nagemaakte klok voor de pauze, de schakelaar, een ander horloge, een bezette verbinding en een mislukking; de kaart | S | bevestiging op fenix 8 |
| B22 | ✅ v1.62.0 (op de fenix 8 te bevestigen) **Tijd en tijdzone naar het horloge:** bij een nieuwe klok of tijdzone van de telefoon (Android-broadcasts `TIME_SET` en `TIMEZONE_CHANGED`) en bij elke verbinding van de meldingen stuurt de telefoon de systeemgebeurtenis TIME_UPDATED, zoals Gadgetbridges `onSetTime`; het horloge vraagt dan de tijd (CURRENT_TIME_REQUEST 5052) en krijgt de zone van dat moment met de volgende twee klokwisselingen; veranderingen binnen twee seconden één keer | Nepwatch met een zone die tijdens de test verandert (Amsterdam, dan New York); de klok met een nagemaakt register; de broadcast door de echte app | S | bevestiging op fenix 8 |
| B23 | ✅ v1.63.0 (op de fenix 8 te bevestigen) **Instellingen van de telefoon naar het horloge:** het bericht DEVICE_SETTINGS (5026) dat Gadgetbridge na elke handdruk stuurt en Cercis nooit stuurde: automatisch uploaden (aan zolang *Synchroniseren als het horloge erom vraagt* aan staat; daarvan hangt af of het horloge zelf om een synchronisatie vraagt, B21), weer (aan als de telefoon weer geeft) en weerwaarschuwingen (uit). Het gaat na SYNC_READY, zodat het begin van de handdruk gelijk blijft, en opnieuw over de open verbinding als de schakelaar omgaat | Nepwatch dat de bytes, het moment en het antwoord (ja en nee) laat zien; omzetten voor, tijdens en na een verbinding; de schakelaar in de echte container | S | bevestiging op fenix 8 (*phone_settings: works* in de horlogecontrole) |
| B14 | ✅ v1.56.0 (op de fenix 8 te bevestigen) **Weer als het horloge geen plek noemt:** een plek die je zelf kiest (zoeken op naam bij Open-Meteo, hooguit vijf antwoorden, opgeslagen op een kilometer) vult het gat; de plek van het horloge wint altijd, zonder keuze blijft alles zoals het was. Een plek van de telefoon (gps) is er niet: dat vraagt locatietoestemming en blijft een keuze van Stefan | Nepwatch en nep-Open-Meteo; privacytest op velden en netwerkgrens | S/M | bevestiging op fenix 8; of de fenix 8 echt zonder plek vraagt (het logboek: *the watch named no place*) |

### C. Training en analyse

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| C1 | ✅ v1.19.0 **Grade-adjusted pace** (tempo gecorrigeerd voor helling) per activiteit en per kilometer | Zuivere functie met bekende hellingen en een gepubliceerde energiecurve | M | — |
| C2 | ✅ v1.19.0 (intervallen uit de snelheid) en v1.68.0 (de ronden van het horloge zelf, met de soort stap van een training; met een FIT van de fenix 8 te bevestigen) **Rondes en intervallen:** de rondes uit de FIT tonen, en snelle en rustige blokken automatisch herkennen als er geen rondes zijn | Vaste FIT-bestanden met en zonder rondes | M | — |
| C3 | ✅ v1.20.0 **Drempelschatting:** een lactaatdrempel-hartslag uit je eigen inspanningen van 20 tot 60 minuten, als voorstel voor de zones | Tests op gegenereerde inspanningen; het blijft een vuistregel en dat staat erbij | M | — |
| C4 | ✅ v1.20.0 (met trainingstempo's naar Daniels) **Tempozones** naast de hartslagzones, per activiteit en per week | Tests zoals bij de hartslagzones | S | C3 |
| C5 | ✅ v1.20.0 **Trainingsstatus** (productief, onderhoud, te veel, te weinig) uit je eigen belasting en de trend van VO2max | Tabeltest per toestand; uitleg bij elke uitkomst | M | — |
| C6 | ✅ v1.19.0 **Cadans en paslengte** als de FIT ze heeft, met een trend | Vaste FIT; leeg als het veld ontbreekt | S | — |
| C7 | ✅ v1.67.0 (met een zwem-FIT van de fenix 8 te bevestigen) **Zwemmen:** banen, slagen, rust en badlengte uit het FIT-bericht `length` (101) en de sessie (44), in intervallen tussen twee pauzes met SWOLF, slagen per baan en tempo per 100 m; de slagen in vier talen; yards als meters | Eigen FIT-exports heen en terug, een baan zoals een horloge hem schrijft (alleen tijdstempel, verstreken tijd, onbekende slag), back-up, samenvoegen, schema 13 vanaf elke versie | M | een zwemtraining van Stefans fenix 8 |
| C8 | ✅ v1.66.0 (met een kracht-FIT van de fenix 8 te bevestigen) **Kracht:** sets, herhalingen, gewicht, tijd en rust uit het FIT-bericht `set` (225), met de soort oefening in vier talen en de totalen; de precieze variant binnen een soort niet | Eigen FIT-exports heen en terug, een set zoals een horloge hem schrijft (alleen tijdstempel, Garmins *onbekend*), back-up, samenvoegen, schema 12 vanaf elke versie | M | een krachttraining van Stefans fenix 8 |
| C9 | ✅ v1.37.0 (raceweek met tempoband, uitslag na de race, inhalen nooit in de afbouw of de week erna) **Racedag:** een afbouwweek (taper) in het schema voor het racedoel, met het schema dat meedenkt | Tests op het plan | M | — |
| C10 | ✅ v1.19.0 **Splits vergelijken op dezelfde route:** per kilometer naast je beste en je vorige keer | Tests op twee gegenereerde routes | S | — |
| C11 | ✅ v1.69.0 (met een FIT van de fenix 8 te bevestigen; vermogen en ademhaling volgen) **Statistieken van het horloge:** verstreken tijd, tijd en tempo in beweging, snelste tempo of topsnelheid, daling en temperatuur uit de samenvatting (`session` 7, 59, 125/15, 23, 57, 58, 150) | Eigen FIT-exports heen en terug, een samenvatting zoals een horloge hem schrijft, back-up, samenvoegen, schema 15 vanaf elke versie | S | een activiteit van Stefans fenix 8 |

### D. Gezondheid

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| D1 | ✅ v1.21.0 **Gezondheid door de jaren:** stappen, slaap en rusthartslag jaar op jaar, zoals Terugblik voor training (bewust buiten M15 gelaten) | Zuivere functies met tests; schermtest op demodata | M | — |
| D2 | ✅ v1.21.0 **HRV-nacht** als grafiek met je eigen normale band | Tests op de band | S | — |
| D3 | ✅ v1.46.0 **Slaapregelmaat** (Sleep Regularity Index) naast het slaapritme, met de begin- en eindtijd van elke nacht (schema 10) | Tests op bekende patronen | S | — |
| D4 | ✅ v1.26.0 **Ziek of geblesseerd** als dag in het dagboek: het schema pauzeert (een week met drie zieke dagen telt niet als gemist) en het advies is rust; de vormberekening zelf blijft zoals ze was | Tests op plan en vorm | M | — |
| D5 | ✅ v1.41.0 (schema 9) **Bloeddruk** met de hand invoeren en uit Health Connect lezen, met schemamigratie en back-up | Migratietest vanaf elke schemaversie | M | — |
| D6 | ✅ v1.21.0 **Ademhaling en SpO2** als trend met eerlijke grenzen en een "geen meting"-regel | Tests op lege en echte reeksen | S | — |
| D7 | ✅ v1.43.0 (hartslag bij activiteiten; op een echte telefoon te bevestigen) **Health Connect schrijven:** ook trainingen en hartslag, niet alleen stappen, slaap en gewicht | Fake Health Connect-client | M | proef op een echte telefoon |
| D8 | **Dagen uit de Garmin-export** (het oude M14b): stappen, rusthartslag en slaap waar de app nog niets heeft | Lezer pas na een echt rapport | M | ❓ Stefans export en *Rapport kopiëren* |
| D9 | Health Connect op een echte telefoon proberen | Gedateerde rij in het register | S | ❓ Stefan |

### E. Je geschiedenis

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| E1 | ✅ Archief-import (v1.3.0), namen (v1.4.0), Terugblik (v1.13.12) | Zie paragraaf 8 | — | — |
| E2 | **Echte export bevestigen:** een Garmin- en een Strava-export één keer importeren en het rapport delen | Rapport in een melding, zonder waarden | S | ❓ Stefan |
| E3 | ✅ v1.29.0 **Samenvoegen en splitsen:** twee opnames van dezelfde training (horloge en ring) samenvoegen, een vergeten stop afknippen | Tests op track, tijden en totalen; terug te draaien | M | — |
| E4 | ✅ v1.35.0 **Prullenbak:** een verwijderde activiteit blijft 30 dagen terug te halen | Schematest en back-uptest | S/M | — |
| E5 | ✅ v1.34.0 **Achteraf bewerken:** sport, naam, notitie en schoen van een activiteit (de schoen kon al sinds de schoenenkaart) | Schermtest; bron blijft zichtbaar | S | — |
| E6 | ✅ v1.29.0 **Dubbelen-rapport:** over alle bronnen heen tonen wat mogelijk dubbel is, met één tik om te houden of samen te voegen | Tests op de 90-secondenregel en verschillende bronnen | S | E3 |
| E7 | ✅ v1.18.0 **Op deze dag:** wat je een, twee of vijf jaar geleden vandaag deed, als kaart op Home (uit te zetten) | Tests op schrikkeljaren en lege dagen | S | — |

### F. Coach en AI

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| F1 | ✅ v1.22.0 **Coach zonder AI:** een weekterugblik en een advies voor vandaag uit regels, offline, met de bron per zin | Tabeltests op de regels | M | — |
| F2 | ✅ v1.22.0 **Zien wat er weggaat:** vóór een AI-vraag de exacte tekst tonen die naar Claude of Gemini gaat | Test dat het voorbeeld en het verzoek gelijk zijn | S | — |
| F3 | ✅ v2.1.0 (na v1.40.0 onder elke grafiek) **"Waarom zegt de app dit?"** op elke meettegel met een datumreeks: bron, berekening en de cijfers erachter (P4) | Test op de grafiekloze tegels; tegels zonder `ChartMetric`-reeks blijven bewust zonder uitleg | M | — |
| F4 | ✅ v1.28.0 **Modellen bij:** het nieuwste Claude-model vooraan in de keuze (de standaard blijft `claude-opus-5-5`; de Gemini-lijst kon hier niet worden nagekeken), met een test die de lijst bewaakt | Unit-test op de modellijst | S | — |
| F5 | ✅ v1.28.0 **Kosten per vraag** (tokens in en uit) in de coach | Tests op het tellen | S | F4 |
| F6 | AI met echte sleutels proberen | Gedateerde rij in het register | S | ❓ Stefan |

### G. Uiterlijk en gevoel, met een retro-hart

Eigen ontwerp, geen namaak van een bestaand spel: eigen pixeltekeningen, eigen kleuren, eigen geluidjes. Elke
beweging volgt de systeeminstelling *Animaties verwijderen*, elk geluid staat standaard uit, en elk nieuw thema haalt
de contrasttest.

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| G1 | ✅ v1.18.0 **Trofeeënkast in pixels:** de bestaande trofeeën krijgen eigen 16×16-pixelbadges (als vector, dus geen APK-groei), met de datum waarop je ze haalde | Schermtest; elke trofee heeft een tekening en een TalkBack-tekst | M | — |
| G2 | ✅ v1.15.0 **CRT-look:** een optionele laag met scanlijnen voor de stijl Retro (een zachte gloed kan later) | Contrasttest en schermafbeelding in de test | S/M | — |
| G3 | ✅ v1.15.0 **LCD-palet:** vier tinten groen zoals een oud handheld-scherm, als zevende palet | Contrasttest op elke tekstkleur | S | — |
| G4 | ✅ v1.16.0 voor trofeeën en levels, v1.24.0 voor record en weekdoel **Level-up:** een korte felicitatie bij een nieuwe trofee, een nieuw level, een nieuw record of een gehaald weekdoel | Schermtest; geen animatie, dus niets uit te zetten bij *Animaties verwijderen*; TalkBack leest de melding voor | S | — |
| G5 | ✅ v1.15.0 en v1.16.0 (bij een sync, een trofee en een level) **8-bit-geluidjes** bij een record of een afgeronde sync, op de telefoon zelf opgewekt (geen geluidsbestanden), standaard uit | Test op de toongenerator; geluid alleen als het aan staat | S | — |
| G6 | ✅ v1.24.0 **"Continue?"** na een gemiste week: het voorstel van het schema dat meedenkt, als speels scherm met Toepassen of Niet nu | Schermtest op beide knoppen | S | — |
| G7 | ✅ v1.27.0 **Pixel-heatmap:** de heatmap als blokjeskaart in de stijl Retro | Schermtest | S | — |
| G8 | ✅ v1.36.0 (RemoteViews-layouts in pixelletters en een Retro-kader, geen Glance nodig) **Widgets in elke stijl,** ook Retro en LCD | Widgettest per stijl op de echte layouts | S | G3 |
| G9 | ✅ v1.17.0 (als *Eregalerij* op de tab Trofeeën; de naam Hi-score was al van de jaarkaart) **Highscore-tabel per afstand** met initialen die je zelf kiest (drie letters), naast de bestaande records | Schermtest; back-up bewaart de initialen | S | — |
| G10 | Echte schermafbeeldingen en een TalkBack-proef (T14) | Gedateerde rij in `PUBLIC_RELEASE.md` | S | ❓ Stefan |

### H. Privacy en beveiliging

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| H1 | **Sleutel naar GitHub-secrets** met een offline kopie, en de privé-conceptrelease `signing-key` weg. **Niet vervangen:** een nieuwe sleutel betekent dat geen geïnstalleerde app meer bijwerkt | De release-workflow leest de sleutel alleen nog uit secrets | S | ❓ Stefan |
| H2 | **Privé melden van kwetsbaarheden** aanzetten (Settings, Security) | Link in `SECURITY.md` werkt | S | ❓ Stefan |
| H3 | ✅ v1.70.0 **Eigen sleutelkluis** op de Android Keystore (AES-GCM) in plaats van het afgeschreven `EncryptedSharedPreferences`, met een migratie die oude sleutels meeneemt | Robolectric-test: oude kluis in, nieuwe kluis uit, niets kwijt | M | — |
| H4 | ✅ v1.25.0 **Versleutelde back-up** met een wachtwoord (optioneel) | Test: zonder wachtwoord geen inhoud; fout wachtwoord nette fout | M | — |
| H5 | ✅ v1.32.0 **Netwerktest:** een test kent elke host die de app kan aanspreken en faalt op een nieuwe, gekoppeld aan *Wat verlaat je telefoon* | Unit-test over de bronnen | S/M | — |
| H6 | 🟡 v1.32.0 **Herkomst:** GitHub Actions vastgepind op commit (✅), Gradle-verificatie van afhankelijkheden (nog niet) | CI faalt op een gewijzigde afhankelijkheid | S/M | — |
| H7 | ✅ v1.32.0 **SBOM** (CycloneDX) als bijlage bij elke release | Release-workflow controleert dat hij er is | S | — |
| H8 | ✅ v1.50.0 (Gradle-verificatie nog open) **Reproduceerbare build:** dezelfde bron geeft dezelfde APK-bytes (op de handtekening na) | Twee builds in CI vergeleken | L | — |

### I. Bereik en verspreiding

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| I1 | Juridische controle van de naam **Cercis** | Gedateerde regel in `PUBLIC_RELEASE.md` | S | ❓ Stefan |
| I2 | Play-ontwikkelaarsaccount met testers (12 testers, 14 dagen bij een nieuw persoonlijk account) | Gesloten test loopt | M | ❓ Stefan |
| I3 | **F-Droid:** metadata en een reproduceerbare build | F-Droid-build slaagt | M/L | H8 |
| I4 | Duits en Frans **native nagekeken** | Lijst met nagekeken schermen in `LANGUAGES.md` | M | ❓ moedertaalsprekers |
| I5 | Installatiegids met schermafbeeldingen van een echte telefoon | `INSTALL.md` met echte beelden | S | ❓ Stefan |
| I6 | ✅ v1.27.0 **Obtainium in één tik:** een link die de repository al invult, en een filter voor de juiste APK dat een test bewaakt (de QR-code is weggelaten: de link werkt op de telefoon zelf) | Test op de link | S | — |
| I7 | ✅ v1.44.0 Engelstalige korte versie van dit plan in de README | Linkcontrole | S | — |

### J. De server

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| J1 | ✅ v1.13.13 Fuzz-tests op de GPX-, TCX- en FIT-lezers | `tests/unit/test_formats_fuzz.py` | S | — |
| J2 | ✅ v1.30.0 **`openconnect import archief.zip`** met dezelfde regels als de app (nooit overschrijven of verdubbelen) | Dezelfde testarchieven als de app | M | — |
| J3 | ✅ v1.31.0 **De telefoon schrijft naar je eigen server** (opt-in, token, alleen HTTPS) | Integratietest app-formaat naar server | L | K1 |
| J4 | ✅ v1.30.0 Python 3.14 in de testmatrix | CI-matrix | S | — |
| J5 | ✅ v1.38.0 (als release-bijlage, gebouwd op eigen arm64-hardware) Docker-image voor arm64 (Raspberry Pi) naast amd64, als release-bijlage of in de pakketregistry van de repository | Build in CI op beide architecturen | S/M | — |
| J6 | Zakelijke Garmin-OAuth (Developer Program) | Proef tegen Garmin | M | ❓ goedkeuring van Garmin |

### K. Open en koppelbaar

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| K1 | ✅ v1.23.0 **Eigen open formaat:** gedocumenteerd, versiebeheerd JSON naast CSV, dat de app ook weer inleest | Een test per schemaversie: export, import, gelijk | M | — |
| K2 | ✅ v1.23.0 **Het schema als agenda:** het trainingsplan exporteren als iCalendar-bestand | Test tegen de iCalendar-regels | S | — |
| K3 | ✅ v1.30.0 **Koppelen met Tasker en Home Assistant:** alleen lezen, standaard uit, met een regel op de privacypagina | Robolectric-test op de koppeling en de schakelaar | M | — |
| K4 | ✅ v1.31.0 **Webhook naar je eigen server** bij een nieuwe activiteit | Test met een nepserver | S/M | J3 |

### L. Documentatie en community

| # | Wat | Hoe we weten dat het klopt | Maat | Wacht op |
|---|-----|----------------------------|------|----------|
| L1 | ✅ v1.14.0 **Zo werk je verder:** paragraaf 9 legt stap voor stap uit hoe je bouwt, test en een release maakt | Een release volgens die stappen | S | — |
| L2 | ✅ v1.49.0 `ARCHITECTURE.md` bij met de app, haar lagen en de opsplitsing van AppViewModel tot nu toe | Linkcontrole | S | — |
| L3 | ✅ v1.44.0 **Bijdragersgids per onderwerp:** een horlogemodel, een thema, een taal of een bron toevoegen | Elke gids verwijst naar de test die je moet uitbreiden | S | — |
| L4 | ✅ v1.44.0 Sjablonen voor meldingen per bron (de *Hardwaretest* bestaat) | Sjablonen in `.github/ISSUE_TEMPLATE` | S | — |

## 5. De ladder

Een voorstel, geen wet: elke release staat op zichzelf en mag van plaats wisselen als een proef op echte hardware
daarom vraagt. Wat op Stefan wacht (❓) staat bewust laat, zodat het de rest niet ophoudt; komt het eerder binnen, dan
schuift het naar voren. Versienummers worden pas bij het uitbrengen gegeven.

| Versie | Naam | Wat erin zit | Maat |
|--------|------|--------------|------|
| **v1.13.13** ✅ | Bevestigd | Fenix 8 bevestigd (B1), zeven fouten uit fuzz-tests (A1, J1), appcompat 1.8.0 | S |
| **v1.14.0** ✅ | Schoon fundament | APK 6,4 MB en budget 8 MiB (A2), pre-push (A3), scroll-helper (A4), AppViewModel stap 1 (A5), deze roadmap (L1) | M |
| **v1.15.0** ✅ | Retro, deel 1 | LCD-palet (G3), scanlijnen (G2), 8-bit-deuntjes na een sync met iets nieuws (G5) | S/M |
| **v1.16.0** ✅ | Retro, deel 2: level-up | Een melding bij een nieuwe trofee of een nieuw level (G4), met het record- of doeldeuntje als de geluiden aan staan (G5); een grote import blijft stil | S |
| **v1.17.0** ✅ | Retro, deel 3: eregalerij | Je vijf snelste runs per afstand met je eigen initialen (G9); de back-up bewaart eindelijk ook je zelfgemaakte workouts | S |
| **v1.18.0** ✅ | Retro, deel 4 | Pixeltrofeeën (G1) en Op deze dag (E7) | M |
| **v1.19.0** ✅ | Looptechniek | Grade-adjusted pace (C1), cadans en paslengte (C6), intervallen (C2), splits op dezelfde route (C10) | M |
| **later** ❓ | Zonder waarschuwingen | StrictMode (A13), configuratiecache (A10): wacht op een proef van Stefan op een echte telefoon | M |
| **v1.20.0** ✅ | Drempel | Drempelschatting (C3), tempozones en trainingstempo's (C4), trainingsstatus (C5) | M |
| **v1.21.0** ✅ | Gezondheid door de jaren | Jaar op jaar (D1), HRV-band (D2), ademhaling en SpO2 (D6) | M |
| **v1.22.0** ✅ | Eerlijke coach, deel 1 | Coach zonder AI (F1), zien wat er weggaat (F2) | M |
| **v1.23.0** ✅ | Open formaat | Open JSON (K1), schema als agenda (K2) | M |
| **v1.24.0** ✅ | Retro, deel 5 | Level-up bij een record en een gehaald weekdoel (rest van G4), "Continue?" (G6) | S |
| **v1.25.0** ✅ | Back-up met wachtwoord | Versleutelde back-up (H4) | M |
| **v1.26.0** ✅ | Ziek of geblesseerd | Dagboeklabel Geblesseerd, vrijgestelde planweek, rust als advies (D4) | M |
| **v1.27.0** ✅ | Retro heatmap en Obtainium | Pixel-heatmap als blokjeskaart (G7), Obtainium in één tik (I6) | S |
| **v1.28.0** ✅ | Eerlijke coach, deel 2 | Tokens per antwoord en per gesprek (F5), modellenlijst met het nieuwste Claude-model en een test die haar bewaakt (F4) | S |
| **v2.4.0** 🧪 | Op de achtergrond | Synchroniseren zonder de app te openen (B3), met een nepwatch getest; de nachtproef op een echt horloge staat nog open | L |
| **v1.29.0** ✅ | Geschiedenis heel | Samenvoegen en splitsen (E3), dubbelen-rapport (E6) | M |
| **v1.30.0** ✅ | Koppelbaar | Tasker en Home Assistant (K3), server-import (J2), Python 3.14 (J4) | M |
| **v1.31.0** ✅ | Thuisbasis | Telefoon naar eigen server (J3), webhook (K4) | L |
| **v1.32.0** ✅ | Herkomst | Netwerktest (H5), vastgepinde Actions (H6, deels), SBOM (H7); Gradle-verificatie en reproduceerbare build (H8) nog open | M/L |
| **v1.33.0** ✅ | Horloge zoekt telefoon | Zoek mijn telefoon (B5): met nepwatch getest, op de fenix 8 te bevestigen | S/M |
| **v1.34.0** ✅ | Achteraf bewerken | Naam, sport en notitie van een activiteit aanpassen, bron blijft zichtbaar (E5) | S |
| **v1.35.0** ✅ | Prullenbak | Verwijderen gaat 30 dagen naar de prullenbak, terugzetten met spoor en notitie, geen sync haalt haar terug (E4); schema 8 | S/M |
| **v1.36.0** ✅ | Widget in elke stijl | Pixelletters met readiness als arcadescore en het Retro-kader in de accentkleur, in alle drie de formaten, kleuren uit het palet (G8) | S |
| **v1.37.0** ✅ | Racedag | Raceweek met aftellen en tempoband, uitslag van de loop op racedag, inhalen nooit in de afbouw of de week erna (C9) | M |
| **v1.38.0** ✅ | Server op een Pi | Docker-image voor amd64 en arm64 als release-bijlage, gebouwd en gestart op eigen hardware; arm64 ook in elke pull-request (J5) | S/M |
| **v1.39.0** ✅ | Routes naar het horloge | Een GPX-route of een eigen opgenomen activiteit wordt een FIT-parcours, via USB naar het horloge of als bestand; via Bluetooth nog niet (B8) | M |
| **v1.40.0** ✅ | Waarom zegt de app dit? | Onder elke grafiek: de bron, de grenzen van het oordeel naast je eigen getal, de dagen en wat de trend vergelijkt; een test houdt de grenzen en het oordeel gelijk (F3) | M |
| **v1.41.0** ✅ | Bloeddruk | Met de hand of uit Health Connect, met de ESC-indeling van 2024, het gemiddelde van 30 dagen en ochtend en avond apart; schema 9 met migratietest, in de back-up en het open formaat (D5) | M |
| **v1.42.0** ✅ | Agenda op het horloge | Met je toestemming (standaard uit) titel, plaats en tijden van de afspraken van vandaag en morgen, in het uurwerk van het horloge, binnen één protobufdeel; met nepwatch getest (B4) | M |
| **v1.43.0** ✅ | Hartslag naar Health Connect | De hartslag van elke activiteit gaat met de training mee als je het toestaat; wat al verstuurd was één keer opnieuw (D7) | S/M |
| **v1.44.0** ✅ | Meedoen | Bijdragersgids per onderwerp met de test die je tegenhoudt (L3), meldingsformulieren per bron (L4), het plan kort in het Engels in de README (I7) | S |
| **v1.45.0** ✅ | Horloge praat terug | Muziekknoppen van het horloge bedienen de speler van de telefoon (media-toetsen, of de mediasessie met toegang tot meldingen), het volume van de telefoon, en titel, artiest, album en speeltijd op het horloge; standaard uit, met nepwatch getest (B6) | M |
| **v1.46.0** ✅ | Slaap | Begin en einde van elke nacht uit het horloge, de Garmin-account en Health Connect (schema 10, in de back-up en het open formaat), en de Sleep Regularity Index met je gewone bedtijd en opstaantijd op de kaart *Slaapritme* (D3) | S/M |
| **v1.47.0** ✅ | Meer horloges | De drie laatst gebruikte horloges onthouden en met één tik wisselen zonder opnieuw te koppelen; synchroniseren, meldingen, muziek en de batterij volgen het huidige horloge (B11) | M |
| **v1.48.0** ✅ | Nachtwacht | Nachtelijke fuzz met een nieuwe seed (A7), drie keer groen meten (A11), wiebelregister en een waarschuwing bij de tweede rooktest (A12) | S |
| **v1.49.0** ✅ | Tests die bijten | Mutatietests op de inzichtberekeningen met een minimumscore in elke pull request (A8), de app in `ARCHITECTURE.md` met een linkcontrole (L2) | S/M |
| **v1.50.0** ✅ | Reproduceerbaar | Dezelfde bron geeft dezelfde APK op de handtekening na, `tools/apk_diff.py` om het na te gaan, elke nacht twee builds vergeleken (H8) | M |
| **v1.51.0** ✅ | Weer op het horloge | De weerwidget krijgt weer van de telefoon (Open-Meteo), als FIT-records of als Garmins eigen JSON, met een schakelaar en een regel van het laatst gestuurde weer (B7) | M |
| **v1.52.0** ✅ | Muziek: spelernaam | Het muziekscherm van het horloge toont de naam van de app die speelt; `docs/CONNECT-PARITY.md`, de lijst van alles wat Garmin Connect op het horloge doet naast wat Cercis doet (B6) | S |
| **v1.53.0** ✅ | Zoek mijn horloge | Een knop op de horlogekaart laat het horloge bellen en trillen, met stoppen, een regel die zegt wat er gebeurt en een reden als het niet lukt (B13) | S |
| **v1.54.0** ✅ | Routes zonder kabel | Een GPX-route of de route van een activiteit gaat over Bluetooth als parcours naar het horloge, met voortgang en een reden als het niet lukt; de eerste upload naar het horloge (B15) | M |
| **v1.55.0** ✅ | Trainingen zonder kabel | De komende 7 dagen van het plan en je eigen trainingen gaan over Bluetooth naar het horloge, met één voortgangsbalk en het aantal dat al aankwam als het halverwege stopt (B16) | S |
| **v1.56.0** ✅ | Een plek voor het weer | Zoek een plaats op naam onder *Weer op het horloge* en kies er een; de telefoon gebruikt hem als het horloge om weer vraagt zonder een plek te noemen, de plek van het horloge wint altijd (B14) | S/M |
| **v1.57.0** ✅ | Live stappen | De stappen van vandaag en het dagdoel verschijnen live op de horlogekaart als je de schakelaar aanzet; alleen in het geheugen (B17) | S |
| **v1.58.0** ✅ | Meer live waarden | Calorieën, verdiepingen, Body Battery en ademhaling verschijnen live op de horlogekaart als je de schakelaar aanzet; alleen in het geheugen (B18) | S |
| **v1.59.0** ✅ | Horlogecontrole | Een kaart op het horlogescherm zegt per functie of je horloge echt meedeed en wanneer, en zet die lijst met één knop op het klembord; alleen in het geheugen (B19) | S |
| **v1.60.0** ✅ | Apps op het horloge | Een kaart op het horlogescherm toont welke Connect IQ-apps, wijzerplaten en widgets er op je horloge staan, met versie, grootte en vrije ruimte; alleen lezen, alleen in het geheugen (B20) | S |
| **v1.61.0** ✅ | Synchroniseren op verzoek | Na een activiteit of de nacht vraagt het horloge om te synchroniseren en de app doet het meteen, zoals Garmin Connect, terwijl de meldingen de verbinding openhouden; standaard aan, met een pauze tussen automatische keren (B21) | S |
| **v1.62.0** ✅ | Tijd en tijdzone | Op reis of na het verzetten van de klok krijgt het horloge de tijd en de tijdzone van de telefoon, ook bij elke nieuwe verbinding, zoals Garmin Connect; plus een race bij *ongedaan maken* na samenvoegen (B22) | S |
| **v1.63.0** ✅ | Instellingen naar het horloge | Na elke verbinding hoort het horloge of het zelf mag uploaden en of de telefoon weer geeft, zoals bij Garmin Connect; omzetten vertelt het meteen (B23) | S |
| **v1.64.0** ✅ | Maximum van het horloge | Het tabblad Zones biedt de maximale hartslag aan die je horloge in zijn activiteiten schrijft, met de drempel en de rusthartslag; overnemen met één knop (B10) | M |
| **v1.65.0** ✅ | Training Effect | Een activiteit van je horloge toont het Training Effect (aeroob en anaeroob), de belasting en hoe zwaar het voelde en hoe je je voelde, zoals Garmin Connect; schema 11, in de back-up en de FIT-export (B2, deels) | M |
| **v1.66.0** ✅ | Krachttraining | Een krachttraining van je horloge toont zijn sets: oefening, herhalingen, gewicht of tijd, rust en totalen, zoals Garmin Connect; schema 12, in de back-up en de FIT-export (C8) | M |
| **v1.67.0** ✅ | Zwemmen | Een zwembadtraining van je horloge toont zijn banen in intervallen: slag, banen, afstand, tijd, SWOLF en rust, met totalen en badlengte, zoals Garmin Connect; schema 13, in de back-up en de FIT-export (C7) | M |
| **v1.68.0** ✅ | Ronden | Een activiteit van je horloge toont de ronden die het vastlegde: afstand, tijd, tempo of snelheid, hartslag, vermogen en klim, en bij een training de stap, zoals Garmin Connect; schema 14, in de back-up en de FIT-export (C2) | M |
| **v1.69.0** ✅ | Statistieken | Een activiteit van je horloge toont verstreken tijd, tijd en tempo in beweging, snelste tempo of topsnelheid, daling en temperatuur, zoals Garmin Connect; schema 15, in de back-up en de FIT-export (C11) | S |
| **v1.70.0** ✅ | Sleutelkluis | AI-, Garmin- en Oura-sleutels staan in een eigen AES-256-GCM-kluis op de Android Keystore; de oude waarden worden één keer overgezet en de oude opslag blijft als terugval staan (H3) | M |
| **v1.71.0** ✅ | Nul waarschuwingen | De app en de core bouwen met `allWarningsAsErrors`; de vijf wachtwoordvelden delen één functie en de twee oude Bluetooth-aanroepen hebben een gerichte onderdrukking (A6) | S/M |
| **later** | Echte data ❓ | Hersteltijd en Performance Condition (B2), dagen uit de export (D8), bevestigde archief-import (E2): zodra Stefans opname en export er zijn | L ❓ |
| **later** | Winkelklaar ❓ | Naam (I1), Play-account (I2), F-Droid (I3), native talen (I4), echte schermafbeeldingen (I5, G10) | M ❓ |
| **v2.0.0-rc.5** ✅ | Reparatie | Live hartslag en sync delen één GATT-verbinding; verbindingen worden vooraf gereserveerd, borrowers houden de eigenaar open tot ze klaar zijn; geen nieuwe functie | M |
| **v2.0.0-rc.4** ✅ | Reparatie | Agenda-afspraken met een lege attendee-status komen mee; de muziekschakelaar werkt op een open verbinding; het agenda-antwoord volgt `include_all_day`; geen nieuwe functie | S |
| **v2.0.0-rc.3** ✅ | Reparatie | Een vastgelopen horlogeverbinding wordt door de sync verbroken en automatisch opnieuw opgebouwd; geen nieuwe functie | S |
| **v2.0.0-rc.2** ✅ | Reparatie | Een beschadigde back-upkop met een lijst of object in plaats van tekst of getal wordt netjes geweigerd; geen nieuwe functie | S |
| **v2.0.0-rc.1** ✅ | Bevriezen | De eerste release candidate voor 2.0: geen nieuwe functie, alleen versienummer en documentatie; de zeven poorten staan in paragraaf 3 en zijn nog niet allemaal groen | M |
| **v2.4.0** ✅ | Nabijheid | De achtergrondschakelaar koppelt het onthouden horloge via Android's CompanionDeviceManager en synct één keer als het in de buurt komt; de drieturenjob blijft terugval. Met een nepwatch getest, nachtproef nog open (B3, Experimenteel) | M |
| **v2.3.0** ✅ | Verdieping | Gegenereerd opstartprofiel in beide APK's, korte bronnregels op kaarten zonder grafiek en een register dat alleen echt bewezen bronnen als getest markeert | M |
| **v2.2.0** ✅ | Verdieping | Privacyverklaring tegen elke netwerkverbinding gecontroleerd, één atomaire horlogesyncclaim en een opstartmeting in de emulatorwandeling; het opstartprofiel is deels (🟡) | M |
| **v2.1.0** ✅ | Verdieping | Uitleg *Waarom zegt de app dit?* op de meetkaarten zonder grafiek op Vandaag en Gezondheid; geen schema- of protocolwijziging | M |
| **v2.0.0** ✅ | Eerste stabiele 2.0 | De som van alle eerdere releases plus de rc-reparaties; P6 groen, de overige poorten deels nog extern bewijs; de eigenaar vroeg om nu als stabiel uit te brengen | XL |

**Waarom deze volgorde:** de eerste drie delen van het retro-pakket kwamen vóór de sleutelkluis omdat ze klein zijn,
volledig in tests te controleren en niets aan je opgeslagen sleutels raken. De sleutelkluis (H3) verhuist je AI-,
Garmin- en Oura-sleutels naar een nieuwe opslag; een fout daarin kost je die sleutels, dus die release krijgt een eigen
proef op een echte telefoon voordat hij uitgaat. Daarna eerst wat de basis gezond maakt (geen
afgeschreven sleutelkluis meer onder je AI- en Garmin-sleutels), dan de rest van het leuke werk, dan analyse die alleen je
eigen bestanden nodig heeft, en daarna pas het werk dat op een echte opname, een export of een account wacht.
Tussendoor komen patchreleases als een proef of een melding daarom vraagt.

### Na 2.0

| Versie | Richting | Wat |
|--------|----------|-----|
| **v2.x** | Verdiepen | De onderdelen die op ❓ bleven wachten; routes via Bluetooth (B8, deel 2), protobuf-sync (B9), profiel uit het horloge (B10), weer (B7) als Stefan daarvoor kiest |
| **v2.3.0** ✅ | Kwaliteit | Opstartprofiel (A9), korte bronnregels (F4) en een eerlijk apparatenregister |
| **v3.0.0** | Je eigen sportlab | Eind-tot-eind versleuteld bijhouden tussen je eigen apparaten, analyses als gedocumenteerde bouwstenen, een coach die op de telefoon blijft; zie paragraaf 2 |

## 6. Wat alleen Stefan kan

| Wanneer | Wat | Waarom het niet zonder jou kan |
|---------|-----|--------------------------------|
| **Zo snel mogelijk** | De ondertekeningssleutel in GitHub-secrets zetten, een offline kopie bewaren en de privé-conceptrelease `signing-key` verwijderen (H1). **Vervang de sleutel niet** | Alleen de eigenaar beheert secrets en bewaart een kopie; een nieuwe sleutel breekt het bijwerken van elke geïnstalleerde app |
| Zo snel mogelijk | Privé melden van kwetsbaarheden aanzetten (H2) | Instelling van de eigenaar |
| Bij v1.45.0 | Eén activiteit van je fenix 8 als FIT aanleveren, liefst een harde training (B2) | Het Training Effect leest Cercis sinds v1.65.0 uit de beschreven velden; hersteltijd en Performance Condition staan alleen in berichten zonder beschrijving, en alleen een bestand van jouw horloge laat zien waar |
| Bij v1.45.0 | Je export bij Garmin Connect en eventueel Strava aanvragen, één keer importeren en *Rapport kopiëren* in een melding plakken (E2, D8) | De veldnamen van die exporten staan nergens beschreven |
| Wanneer het uitkomt | De proeven T6 (USB), T8 (scherm tien minuten uit), T14 (TalkBack) en T16 (batterij) uit `PUBLIC_RELEASE.md` | Alleen jij hebt de apparaten |
| Bij v2.4.0 | De nachtproef van B3: zet *Op de achtergrond naar het horloge zoeken* aan, keur het systeemvenster goed en laat de app een nacht dicht; kijk of de sync vanzelf liep toen je het horloge in de buurt bracht | Alleen jij hebt de telefoon en het horloge; zonder die proef blijft B3 Experimenteel |
| Wanneer het uitkomt | Oura, Health Connect en de AI-sleutels een keer echt proberen (D9, F6) | Alleen jij hebt de accounts en sleutels |
| Nu (v1.45.0) | *Find my phone* op de fenix 8 kiezen en zeggen of de telefoon overgaat en stopt (B5); het logboek op de horlogekaart noemt de berichten. Een route via USB naar het horloge sturen en zeggen of hij onder *Navigatie, Parcours* staat en te volgen is (B8). Op de horlogekaart *Agenda op het horloge* aanzetten en kijken of de afspraken van vandaag en morgen in de agenda-widget van het horloge staan, op de juiste tijd (B4). Op de horlogekaart *Muziekbediening op het horloge* aanzetten, opnieuw verbinden en de muziekknoppen van het horloge proberen: spelen, volgende, volume, en staat de titel op het horloge (B6) | Het protocol is alleen op een echt horloge te bevestigen |
| ✅ 2026-11-29 | Het weer naar het horloge mag (netwerkverkeer naar Open-Meteo): Stefan vroeg erom | Gedaan; standaard uit en in het privacyregister (B7) |
| Bij v1.46.0 | Juridische naamcontrole, Play-account met testers, echte schermafbeeldingen, moedertaalsprekers voor Duits en Frans (I1 tot en met I5) | Account-, merk- en bewijsstukken |
| Vóór 3.0 | Kiezen over een eigen Connect IQ-dataveld, delen binnen een huishouden en een webweergave op de server | Richtingkeuzes |
| ✅ 2026-11-28 | Bevestigd dat de app op de fenix 8 en je telefoon werkt | Gedaan; staat in de app en in paragraaf 7 |
| ✅ 2026-11-25 | Weergavenaam Cercis gekozen | Gedaan; de juridische controle staat nog open |
| ✅ 2026-11-18 | Alleen GitHub als verspreiding voor 1.0; minimum Android 9 | Gedaan |

## 7. Wat nog niet is gecontroleerd (register)

De bron van waarheid voor poort P2 (en vroeger G1). Een regel gaat pas naar ✅ als er een echte proef op staat met datum en versie.

| Bron of onderdeel | Stand | Waar staat het |
|-------------------|-------|----------------|
| Garmin-account met eigen sleutel (daggegevens, slaap, HRV, SpO2, Body Battery) | 🟡 2026-11-12, v0.4.0: één keer live tegen een echt account (token en alle dagtypes); geen vergelijking met Garmin Connect, dus T5 blijft 🟡. Het label in de app is *Getest op echt apparaat* | [GARMIN.md](GARMIN.md) |
| Activiteiten via de sleutel | 🟡 2026-11-12, v0.4.0: één activiteit gedownload; niet met het horloge of Garmin Connect vergeleken, dus het label blijft *Experimenteel* | [GARMIN.md](GARMIN.md) |
| Ping/Pull-callbacks, snapshots, epoch summaries | 🧪 veldnamen en callbacklayouts niet tegen een echt account | [GARMIN.md](GARMIN.md) |
| Server met zakelijke OAuth (Garmin Developer Program) | 🧪 ❓ nooit, vraagt goedkeuring van Garmin | [GARMIN.md](GARMIN.md) |
| Horloge over USB (fenix 8) | 🧪 nooit op een echt horloge geprobeerd (T6) | [WATCH.md](WATCH.md) |
| Een map met horlogebestanden | 🧪 niet met bestanden van een echt horloge | [WATCH.md](WATCH.md) |
| Bluetooth-sync en horlogebatterij | ✅ 2026-12-03/04, v2.0.0-rc.5, fenix 8 (software 24.20, protocol 151): koppelen en synchroniseren, herhaald synchroniseren inclusief herstel van een vastgelopen verbinding; eerder bevestigd op 2026-11-28 met v1.13.12; horlogebatterij niet apart genoteerd | [BLUETOOTH.md](BLUETOOTH.md) |
| Live hartslag uit de eigen Garmin-dienst | ✅ 2026-12-03/04, v2.0.0-rc.5: de gedeelde GATT-verbinding uit rc.5 is opnieuw getest met live hartslag actief tijdens de sync; eerder bevestigd op 2026-11-28 met v1.13.12 | [BLUETOOTH.md](BLUETOOTH.md) |
| Meldingen van de telefoon op het horloge (T17) | ✅ 2026-12-03/04, v2.0.0-rc.5: meldingen kwamen door; de testknop, wegvegen op het horloge en een niet-gekozen app zijn niet apart genoteerd | [NOTIFICATIONS.md](NOTIFICATIONS.md) |
| Zoek mijn telefoon vanaf het horloge | ✅ 2026-12-03/04, v2.0.0-rc.5: werkt op de fenix 8 | [NOTIFICATIONS.md](NOTIFICATIONS.md) |
| Zoek mijn horloge vanaf de telefoon | ✅ 2026-12-03/04, v2.0.0-rc.5: werkt op de fenix 8 | [NOTIFICATIONS.md](NOTIFICATIONS.md) |
| Weer op het horloge | ✅ 2026-12-03/04, v2.0.0-rc.5: weer kwam door op de fenix 8 | [WATCH.md](WATCH.md) |
| Agenda en muziek op het horloge | ✅ 2026-12-03/04, v2.0.0-rc.5: de agenda- en muziekfix uit rc.4 werkten op de fenix 8 | [WATCH.md](WATCH.md) |
| Voorgrondservice met melding bij live hartslag (T8) | 🧪 live hartslag bleef tijdens de sync actief (rc.5), maar de proef met het scherm tien minuten uit is niet gedaan | [WATCH.md](WATCH.md) |
| Training en route naar het horloge via Bluetooth | ✅ 2026-12-03/04, v2.0.0-rc.5: een training en een route naar de fenix 8 gestuurd en daar geopend | [WATCH.md](WATCH.md) |
| Trainingen naar `GARMIN/NewFiles` via USB (T15) | 🧪 ❓ nooit geprobeerd; of een fenix 8 de bestanden accepteert is onbekend | [WATCH.md](WATCH.md) |
| Health Connect (lezen en schrijven) | ✅ 2026-12-03/04, v2.0.0-rc.5, telefoon SM-G938B/DS op Android 17: samen met de widgets | [ANDROID.md](ANDROID.md) |
| Oura Ring | 🟡 2026-12-03/04, v2.0.0-rc.5, Oura Ring 4 Ceramic: opnieuw toestemming, de nieuwste hartslag, slaap en paraatheid, daarna een herstart; geen vergelijking naast de Oura-app, dus T10 blijft 🟡. Het label in de app is *Getest op echt apparaat* | [OURA.md](OURA.md) |
| Claude en Gemini voor rapporten en coach (T11) | 🧪 geen live aanroepen met eigen sleutels | [AI.md](AI.md) |
| Archief-import (Strava- en Garmin-export, ZIP en `.gz`) | 🧪 gebouwd met zelf gemaakte archieven in de indeling die de bronnen beschrijven; nooit met een echte export | [MIGRATING.md](MIGRATING.md) |
| In-app-updater (GitHub-versie) (T4) | 🟡 2026-12-03/04, v2.0.0-rc.5: de updater onder Instellingen gecontroleerd; een volledige installatie via de updater is niet apart vastgelegd, dus het label blijft *Experimenteel* | [ANDROID.md](ANDROID.md) |
| Winkelvariant (`store`) | 🧪 gebouwd en per kanaal getest; niet gepubliceerd, geen echte winkelinstallatie | [PUBLIC_RELEASE.md](PUBLIC_RELEASE.md) |
| Sleutelkluis en app-vergrendeling | ✅ 2026-12-03/04, v2.0.0-rc.5: de sleutels overleefden een herstart en de app-vergrendeling werkt; alles wissen is niet apart genoteerd (T13) | [ANDROID.md](ANDROID.md) |
| Iconen, thema's, lettergrootte en TalkBack (T14) | 🟡 alleen de app-vergrendeling is gedaan; een ander icoon, twee thema's, de grootste lettergrootte en TalkBack zijn niet geprobeerd | [ANDROID.md](ANDROID.md) |
| Batterijverbruik over een dag (T16) | ❓ nooit gemeten; de proef vraagt een echte telefoon over een dag | [PERFORMANCE.md](PERFORMANCE.md) |
| Achtergrond-sync via CompanionDeviceManager (B3) | 🧪 v2.4.0: met een nep-CompanionDeviceManager en een nepwatch getest; de nachtproef op een echte telefoon en een echt horloge staat nog open | [SYNC.md](SYNC.md) |

De drempels en afbakeningen van de inzichten (vorm, vroege waarschuwing, slaapbehoefte, seizoensfases, scores van de ring) zijn vuistregels die door tests vastliggen, niet door een studie.

## 8. Klaar (per versie)

Wat elke versie bracht staat uitgebreid in `docs/releases/`. Nieuwe versies komen onderaan de lijst, met een regel in dezelfde vorm.

| Versie | Wat |
|--------|-----|
| v0.1.0 | Python-server, FIT/GPX/TCX-import en -export, dashboard, AI-rapporten |
| v0.2.0 | Zelfstandige Android-app |
| v0.3.0 – v0.4.0 | Horloge via USB, live hartslag over Bluetooth, Garmin-account via de Personal API |
| v0.5.0 – v0.9.0 | Nieuwe look, coach, Gemini en Claude, Bluetooth-sync (uit Gadgetbridge), uitleg bij grafieken, weekdoelen, trainingsbelasting |
| v0.10.0 – v0.15.0 | Back-up, synclogboek, widget en meldingen, Health Connect, beste prestaties, trainingsplan, app-vergrendeling |
| v0.16.0 – v0.19.0 | Oura Ring, één AI tegelijk, apparaatkeuze, thema's, drie ontwerpen |
| v0.20.0 – v0.24.0 | Watchface-voorvertoning, watchfaces en widget als Connect IQ-broncode, weg naar de Connect IQ-store |
| v0.25.0 | Racevoorspelling (Riegel) en racedoel |
| v0.26.0 | Trainingsplan als FIT-trainingen, naar het horloge via USB |
| v0.27.0 | Hartslagzones per activiteit en per week |
| v0.28.0 | Schoenen en kilometers met een melding bij vervanging |
| v0.29.0 | Maandkalender en reeksen |
| v0.30.0 | Rustiger synchroniseren: opnieuw proberen, Retry-After, geen herhaald schrijven |
| v0.31.0 – v0.33.0 | Een eigen ontwerp ("Handheld"), 24 kleurthema's, letterkeuze, acht app-iconen, drie stijlen |
| v0.34.0 – v0.39.0 | Uit de app-vergelijking: vorm, conditie per afstand en VO2max, dagboek en vroege waarschuwing, eentonigheid, heatmap en dezelfde route, hi-score en seizoensplan |
| v0.40.0 | Live hartslag blijft opnemen met het scherm uit (voorgrondservice) |
| v0.41.0 – v0.42.0 | Trainingsopbouw, slaapritme, trend van de rusthartslag, stappendoel van de week |
| v0.43.0 | Uiterlijk inklapbaar, Connect IQ opent Garmins app, watchface uit de app, activiteiten aangevuld met horloge en Oura Ring |
| v0.44.0 | Inzichten per dag met keuze uit Garmin of Oura, datums onder elke grafiek |
| v0.45.0 – v0.47.0 | Server: HRV, Pulse Ox, ademhaling en lichaamssamenstelling, eigen Garmin-sleutel, activiteiten, Ping/Pull, optionele aanmelding, snapshots |
| v0.48.0 | In-app-updater met controle van de SHA-256 |
| v0.49.0 – v0.50.0 | WHOOP-band en Hume Band, elk met een eigen tabblad, gescheiden van horloge en ring |
| v0.51.0 | Apparaten naast elkaar: kaart *Apparaten vergeleken* op het Dag-tabblad |
| v0.52.0 | Minimum Android van 8.0 naar 9, dode versiecontroles opgeruimd, en dit plan naar 1.0 |
| v0.53.0 | Schoon huis: README opnieuw, `CHANGELOG.md` uit de releasenotes, `SECURITY.md` en `docs/VERSIONING.md`, GitHub Actions bij, CI-flakes aangepakt, Dependabot per familie |
| v0.54.0 | Eerste echte signaal van Stefans telefoon: Home zegt welke dag het toont (gisteren of ouder) en Body Battery is "hoogste" |
| v0.55.0 | M2: Over-scherm met licenties en Garmin-disclaimer, label per bron (getest of experimenteel), *Diagnose delen* zonder geheimen, privacy-uitleg bij de eerste start, sjabloon "Hardwaretest" |
| v0.56.0 | M3: back-up met dagboek, schoenen, plan en doelen, alles exporteren als ZIP, migratietest vanaf elke schemaversie, updater weigert een release zonder checksum en een APK met een andere ondertekenaar |
| v0.57.0 | M4: toegankelijkheidscontrole in de tests (labels, 48 dp, afgekapte tekst; gewone telefoon, 200 procent letters en tablet), grafieken in woorden, schakelaars als één bedieningselement, inhoud op leesbreedte op brede schermen, taalcontrole |
| v0.58.0 | M5, M6 en de afhankelijkheden: de APK 30 naar 10 MB door R8, prestatiebudget met vijf jaar historie, rooktest op een emulator in CI en als poort in `release.yml`, privacyverklaring (ook in de app, met een test op elk adres), installatiegids, vaste kop op de releasepagina, voorbereiding op een release candidate (voorlopige release, `1.0.0-rc.1` en `1.0.0rc1` als dezelfde versie, de updater kent voorlopige versies) |
| v1.0.0-rc.1 | M8: de kandidaat voor 1.0 als GitHub pre-release, code bevroren; changelog sorteert een eindversie boven haar kandidaten |
| v1.0.0-rc.2 | Alle Garmin-families herkend: catalogus van 265 modellen (407 productnummers), herkenning op productnummer in de Bluetooth-advertentie, op de naam en in het FIT-bestand, eerlijke notitie per model, apparaatnaam uit het FIT-bestand |
| v1.0.0-rc.3 | Meldingen van de telefoon op het Garmin-horloge: Garmins meldingsprotocol uit Gadgetbridge, Android-meldingstoegang, per app kiezen, een vaste Bluetooth-verbinding die de sync meebenut, foreground-service, eerlijk over één telefoon per horloge |
| v1.0.0-rc.4 | Meldingen die niet aankomen: de kaart toont per stap waar het stukloopt (*Wat gebeurt er?*), een kopieerbaar logboek zonder inhoud, tellers, tips, "verstuurd" telt alleen wat het horloge hoorde, terugvalroute als het horloge niet om meldingen vraagt, de luisteraar opnieuw laten binden |
| v1.0.0-rc.5 | Een stille Bluetooth-verbinding herkennen (zes keer opnieuw sturen zonder bevestiging, dan opnieuw verbinden), een kleine vraag als het horloge stil is, bewaking van een vastgelopen schrijfactie, één keer diensten zoeken, alle berichten van het horloge beantwoorden zoals Gadgetbridge, logboek met de bytes en het antwoord van het horloge, de kaart onderscheidt een stil van een negerend horloge |
| v1.0.0-rc.6 | Eerste melding kwam aan op de fenix 8, de rest niet: protobuf-vragen krijgen het antwoord van Gadgetbridge (weggegooid, onbekend verzoek) in plaats van een kale ACK, het logboek noemt de dienst, een vastgelopen horloge wordt herkend en opnieuw verbonden met de gemiste melding nog één keer, telfout in "niet beantwoord binnen 5 s" hersteld |
| v1.0.0-rc.7 | Doorloop van alle code, zonder nieuwe functie: een geannuleerde achtergrond-sync blokkeert de volgende niet meer (Oura, WHOOP, Hume Band, Garmin), annuleren wordt niet meer als fout gemeld, een kapotte sleutelkluis laat opslaan niet crashen, vergeten horloge tijdens verversen, `Retry-After` kan niet overlopen, aantikbare rijen als knop voor TalkBack; server: wachtwoord met accent, sessiecookie met afgeleide sleutel en `Secure`, beveiligingsheaders ook op weigeringen, Garmin-antwoord dat geen JSON is, opruimen van wachtende logins |
| v1.0.0 | M8: eerste volledige release, op verzoek van Stefan na rc.7. Moderne standaardstijl: afgeronde kaarten met zachte schaduw, Plex Sans, pill-vormige bediening, vloeiende grafieken en een zwevende tabbalk; Retro en Classic blijven kiesbaar, net als de 24 kleurenthema's. Robolectric-runtime wordt gecachet in CI. |
| v1.0.1-rc.1 | Niet elke melding trilde op de fenix 8: nieuwe woorden in een melding die het horloge al heeft gaan als nieuwe melding (nieuw nummer, zoals Gadgetbridge) in plaats van een stille wijziging, meldingen tijdens het opnieuw verbinden worden 2 minuten bewaard, de agendavraag krijgt "geen afspraken" en Connect IQ-webvragen "geen netwerk", het logboek vat herhaalde vragen samen |
| v1.0.1 | De meldingenreparaties van rc.1 als volledige release, plus thema: een live voorbeeld bovenin Uiterlijk en een keuze van stijl en thema bij de eerste start (op Android 12+ toen nog wallpaper als standaard) |
| v1.0.2 | Sportieve pas: Graphite (koel neutraal, één blauw accent) en Track (oranje) als nieuwe thema's, Graphite als standaard, hoeken 8–20 dp, vlakke panelen met haarlijn, rechte knoppen en een platte tabbalk, compactere typografie; op Home klappen de maandgrafiek en de activiteitenlijst in met hun waarde in de kop |
| v1.0.3 | Alleen scores open: de vier signaaltegels tonen geen lijntjes meer, die zitten met de maandgrafiek en de activiteiten in ingeklapte secties; Insights houdt zes dagelijkse tabs en zet de rest achter *Meer*; widget en startachtergrond volgen het palet |
| v1.0.4 | Op Health één grafiek tegelijk in tabs onder de scores (alleen grafieken met metingen); tikken op een score opent de bijbehorende grafiek, en een "open Health"-tegel komt op de gevraagde grafiek uit |
| v1.0.5 | Zonder Health Connect geen crash: de gatewaystatus wordt via `runCatchingUnlessCancelled` gelezen, een telefoon zonder de dienst rapporteert "niet beschikbaar" (getest). De sprong naar AGP 9/Kotlin 2.4/Compose 2026.11 kompilde en haalde alle tests lokaal, maar bleef op de CI-runner soms in een ongeladen Home hangen (13 timeouts) en is voor de release teruggedraaid; de bevindingen staan bij M12 |
| v1.0.6 | Eerste slice van het 1.1-programma: HRV-status op Health (eigen 7-vs-28-dagenvergelijking, 90/110%-grenzen, minima van 4 en 10 nachten), tikbaar naar de HRV-grafiek; het volledige 1.1-programma staat in de roadmap |
| v1.0.7 | Nachtkaart met diep/licht/REM/wakker (data die al werd ingelezen) en Body-kaart voor gewicht en vetpercentage: schema 6 met migratie vanaf elke versie, back-up, 30-daagse lijn; tweetalige teksten |
| v1.1.0 | Eerste 1.1-release: het HRV- en Body-werk van v1.0.6/v1.0.7 gebundeld plus een Water-kaart op Health (+250/+500 ml, dagtotaal lokaal omdat Garmin geen water levert), schema 7 met migratie vanaf elke versie en het water in de back-up |
| v1.2.0 | De app haalt zelf op: een schakelaar vult ontbrekende stappen, slaap en gewicht uit Health Connect aan (elke vijftien minuten en bij openen), gewicht uit de telefoon vult de Body-kaart achter een optionele leesrecht, en aanvullingen staan in het synchronisatieoverzicht |
| v1.3.0 | M13, begin van het nieuwe thema *je geschiedenis is van jou*: één importknop voor een heel archief (ZIP, ZIP in ZIP, gzip; Garmin- en Strava-export, eigen export), stromend met grenzen tegen een ZIP-bom, nooit overschrijven of verdubbelen (zelfde id of start binnen 90 s), overgeslagen bestanden geteld, rapport in Instellingen en het synchronisatieoverzicht |
| v1.4.0 | M14: namen uit het archief (Strava `activities.csv`, Garmin `summarizedActivities.json` op starttijd), een tweede import geeft eerder binnengehaalde activiteiten hun naam zolang die nog bedacht is, de vorm van niet-gelezen JSON (alleen sleutelnamen) in het rapport met *Rapport kopiëren* |
| v1.5.0 | Trainingen met de hand invoeren: op Activities opent *Toevoegen* een formulier met sport, datum, minuten, kilometers en gemiddelde hartslag; wat je typt wordt je eigen activiteit (bron `manual`), telt mee in de lijst, gaat in de back-up en er is geen schemawijziging nodig |
| v1.6.0 | Work-outbouwer: op Plan staat *Je eigen work-outs* met naam, herhalingen, snelle minuten, rust, warming-up en cooldown; de FIT-work-outs gaan met dezelfde knop naar het horloge, staan in de back-up en er is geen schemawijziging |
| v1.7.0 | Drie widgetformaten: klein toont readiness en stappen, de gewone kaart je weekdoel, groot ook de slaap van de laatste nacht en de rusthartslag; de widget hertekent zich bij het slepen en de minimale maat ging naar 110 × 70 dp |
| v1.8.0 | Batterij van horloge en ring: het Watch-tabblad toont de lading en wanneer die voor het laatst gemeld is (het horloge via een protobuf-vraag bij het verbinden, de ring uit Oura `ring_battery_level`); de work-outbouwer kent afstand en tempo per herhaling (bijv. 6 × 1 km in 5:00–5:30) en je kunt een work-out achteraf bewerken |
| v1.8.1 | De batterijkaart van horloge en ring staat nu ook bovenaan het voorblad (Home), met per device alleen een rij als je dat device hebt; de waarden verversen zodra een horloge- of Oura-sync klaar is, zonder het Watch-tabblad te openen |
| v1.8.2 | Elke sectie op elk tabblad klapt in onder zijn titel (pijltje, begint open, keuze blijft per scherm); het voorblad heeft ook voor kaarten zonder eigen titel een pijltje en de drie knoppen onderaan (Garmin, Watch, Coach) zijn weg. De ringbatterij zegt het als Oura de lading niet deelt en biedt een nieuwe Oura-login aan, met de bestaande client-configuratie |
| v1.8.3 | De WHOOP-band en de Hume Band zijn uit de app: hun tabbladen, instellingen, achtergrond-sync en netwerkcode weg; eerder opgeslagen dagen blijven leesbaar in de geschiedenis en back-ups. Het horloge krijgt kort na het verbinden een tweede batterijvraag, zodat de kaart niet een procent achterloopt |
| v1.9.0 | De editorial-look als standaard: foto-kop, vijf metrische ringen, calorie-boog, serif readiness- en slaapkaarten, journaal-check-in en het Olive-palet; Sleek, Retro en Classic blijven, en een eerdere keuze blijft staan |
| v1.9.1 | Signaalkleuren zacht of helder, ringen dun of dik, en een voorbladfoto die het uur volgt of op één licht blijft; de keuze geldt meteen overal, ook op de Oura-tab |
| v1.9.2 | Vloeiende lijniconen in de onderbalk, zes rustige thema's rond Olive, opnieuw getekende launcher-iconen en een voorblad dat je zelf samenstelt: de meetkaart onder de batterij plus schakelaars voor batterij, journaal en de laatste 7 dagen |
| v1.9.3 | Jaaroverzicht: twaalf maanden stappen, slaap, rusthartslag en trainingen naast elkaar met eerlijke "geen data"-regels; tegelijk de gereedschapsketen naar Gradle 9.6, AGP 9.5 en compileSdk 37, met Kotlin 2.4 als ingebouwde taal |
| v1.10.0 | Een schema dat meedenkt: de nieuwste afgesloten gemiste week wordt één bron voor een begrensd sessiepatroon in een latere trainingsweek; Toepassen/Niet nu blijven bewaard, dubbele of oude acties doen niets, en de coach krijgt alleen die plan- en voorstelfacts om read-only te bespreken |
| v1.11.0 | Vier talen: Engels, Nederlands, Duits en Frans, met een taalkeuze los van de rapporttaal, lokale datums/getallen, Duitse/Franse widget- en meldingsteksten, een opgeruimde Oura-tab en een voorblad dat de dag volgt; de nieuwe talen zijn machine-draft zonder native review |
| v1.12.0 | Wat je telefoon verlaat: twaalf bronpagina’s uit één PrivacyRegister, met bestemming, trigger, velden, opslag en “nooit”-regels; de oude privacytekst is gecorrigeerd en Delete all data wist nu ook lichaam, water, dagboek, schoenen, plan, race, doelen, work-outs, log en ledger |
| v1.13.0 | Twee Android-kanalen uit één codebase: GitHub met updater, installatietoestemming en FileProvider; store zonder die drie en met een verborgen updater; targetSdk 36; AAB en APK gebouwd en gecontroleerd maar niet gepubliceerd; Play/F-Droid geblokkeerd door naam, account/testers, echte schermafbeeldingen en verklaringen |
| v1.13.1 | Weergavenaam **Cercis** in plaats van OpenConnect, om verwarring met de OpenConnect-VPN-client te voorkomen; pakketnaam `nl.tufein.openconnect`, repository, APK-namen en updater blijven, dus v1.13.0 werkt gewoon bij; juridische controle en winkelpublicatie staan nog open |
| v1.13.2 | Strengere release-controles: de emulator-rooktest houdt een release weer tegen en de APK heeft een budget van 13 MiB |
| v1.13.3 | Compose 1.13 (BOM 2026.11.01, compileSdk 37.1) en schermtests op de v2-regel, zodat ze niet meer wisselend vastlopen |
| v1.13.4 | Vier ringen op Gezondheid in plaats van losse balken, met dezelfde vorm in elke stijl en tests voor 320 dp, TalkBack en ontbrekende scores; de horlogebatterij leest meteen na het batterijantwoord in plaats van te wachten op de syncstatus |
| v1.13.5 | Horlogebatterij: zelfgestuurde ladingberichten worden bewaard, bij de start van een sync wordt opnieuw gevraagd, de verbinding blijft na `SYNC_COMPLETE` vijf seconden open voor een laat antwoord en een open meldingenverbinding ververst elke vijftien minuten; gericht op de Fenix 8 51mm, nog niet op echte hardware bevestigd |
| v1.13.6 | Live hartslag via de eigen Garmin-Bluetoothverbinding: Multi-Link-service `REAL_TIME_HR` (6), abonneren met `0x01`, bpm en rusthartslag lezen zonder `Broadcast Heart Rate`; de Watch-kaart biedt het horloge als bron, met de bestaande meldingenverbinding als die open is; geen RR/HRV; nog niet op echte hardware bevestigd |
| v1.13.7 | Live hartslag start nu echt: de real-time-hartslaggienst wordt pas na de configuratie van het horloge aangevraagd, niet meer tijdens de eerste handshake; een nepwatch weigert de vroege aanvraag als regressietest; nog niet op echte hardware bevestigd |
| v1.13.8 | Live hartslag op de voorpagina: een eigen kaart start, scant en kiest dezelfde bron als Watch, toont bpm met min/avg/max en duur, stopt en bewaart de opname; standaard aan en uit te zetten onder Weergave → Voorpagina; stopt bij het verlaten van Home; nog niet op echte hardware bevestigd |
| v1.13.9 | Live hartslag start automatisch bij het openen van de app: de laatste sensor wordt onthouden, anders wordt er gezocht en de eerste sensor gekozen; de opname blijft lopen bij een tabwissel, met een schakelaar op Watch om dit uit te zetten; nog niet op echte hardware bevestigd |
| v1.13.10 | De Oura-tab synchroniseert vanzelf bij openen wanneer de laatste sync ouder is dan een minuut; de knop Sync now blijft voor een directe sync; alleen tegen een fake Oura getest |
| v1.13.11 | Een eigen hartslagkaart op de Oura-tab met de gemiddelde en laagste hartslag van de laatste nacht; Oura levert geen live hartslag via de API, en dat staat erbij; alleen tegen een fake Oura getest |
| v1.13.12 | Terugblik (M15): dit jaar tegenover vorig jaar tot dezelfde dag, een maandenraster over alle jaren, elk jaar op zich en de gebroken records; APK-budget van 13 naar 14 MiB; op de JVM getest, niet tegen een echte export |
| v1.13.13 | Fenix 8 op echte hardware bevestigd (Bluetooth-sync, batterij, meldingen, live hartslag; labels in de app); zeven fouten uit fuzz-tests gerepareerd in de FIT-, GPX-, TCX- en Garmin-lezers van app en server; appcompat 1.8.0 |
| v1.14.0 | Schoon fundament: de dex-bestanden gecomprimeerd in de APK (13,3 naar 6,4 MB, budget van 14 naar 8 MiB), één scroll-helper voor de schermtests, een pre-push-controle (ruff, CHANGELOG, versie op vier plekken), AppViewModel opgesplitst zonder gedragswijziging (toestanden en doorgeefluiken naar eigen bestanden) en een nieuwe roadmap met twaalf sporen; de oude staat in `ROADMAP-HISTORIE.md` |
| v1.15.0 | Retro, deel 1: LCD-palet in vier tinten groen (eigen tinten), scanlijnen over de stijl Retro (wisselen bouwt het scherm niet opnieuw op) en 8-bit-deuntjes na een sync met iets nieuws, alleen terwijl de app op het scherm staat; alles standaard uit en zonder beeld- of geluidsbestanden |
| v1.16.0 | Retro, deel 2: level-up-meldingen bij een nieuwe trofee (met de naam) of een nieuw level, met het record- of doeldeuntje als de 8-bit-geluiden aan staan; de eerste berekening na het openen en een sprong van meer dan drie trofeeën of twee levels (een import, de demo) blijven stil; standaard uit |
| v1.17.0 | Retro, deel 3: eregalerij op de tab Trofeeën (per afstand de vijf snelste runs, elke run één keer, met eigen initialen via een naaminvoer met pijltjes, standaard AAA); de back-up bewaart nu ook de zelfgemaakte workouts (zaten sinds v1.6.0 wel in de gegevens maar nooit in het bestand) en de initialen |
| v1.18.0 | Retro, deel 4: elke trofee is een pixelmunt van 16 bij 16 met een eigen plaatje (goud als gewonnen, een dof silhouet als nog te halen; uit tekst getekend, geen APK-groei) en Home heeft een kaart *Op deze dag* met wat je op deze datum in eerdere jaren deed (hoogstens vier jaren, schrikkeldag apart, uit te zetten) |
| v1.19.0 | Looptechniek: tempo op vlak (GAP, Minetti-kostencurve), cadans en paslengte (Garmin per voet wordt verdubbeld), je kilometers naast je beste en je vorige run op dezelfde route, en intervallen herkend uit de snelheid (warming-up, snelle blokken, rust, cooldown); alles uit het spoor, zonder schemawijziging |
| v1.20.0 | Drempel: drempel-hartslag uit je beste 20 minuten van de laatste 90 dagen (95 procent, een ondergrens als de run niet hard was), tempozones en trainingstempo's uit je VO2max (Daniels), de tijd per tempozone van een run en een trainingsstatus als regeltabel van belasting tegen VO2max-trend; alles uit de opgeslagen activiteiten |
| v1.21.0 | Gezondheid door de jaren: stappen, slaap en rusthartslag per jaar, je HRV tegenover je eigen normale band (28 nachten ervoor, een standaarddeviatie) en ademhaling en bloedzuurstof als trend met een regel voor te weinig metingen; D3 (slaapregelmaat) wacht op slaaptijden |
| v1.22.0 | Eerlijke coach, deel 1: de Coach-tab werkt zonder AI-sleutel (terugblik op je laatste planweek, weekdoelen, belasting en stijging, en advies voor vandaag uit regels, elke zin met zijn bron) en toont met een sleutel de exacte tekst die de volgende vraag naar Claude of Gemini stuurt; F3 en F4 blijven staan |
| v1.23.0 | Open formaat: *Alle gegevens (JSON)* (de back-up als gewone tekst, één record per regel, beschreven in docs/OPEN-FORMAT.md, door Herstellen weer in te lezen, met een bevroren versie-1-bestand als test) en het trainingsplan als agendabestand (RFC 5545, vaste identiteiten); E4 en E5 blijven staan omdat ze het schema raken |
| v1.24.0 | Retro, deel 5: de level-up-melding noemt ook een nieuw persoonlijk record (sport, soort en waarde; een run die al in de lijst stond of een oude run die laat binnenkomt telt niet, en een verwijderde beste run maakt de volgende geen record) en een weekdoel dat net gehaald is (alleen als de doelen zelf niet veranderd zijn en een nieuwe week begint bij nul); steeds één melding, in de volgorde trofee, level, record, weekdoel; in de stijl Retro heet de planvoorstelkaart *CONTINUE?* met dezelfde knoppen |
| v1.25.0 | Back-up met wachtwoord: de back-up kan in een AES-256-GCM-envelop met een sleutel uit PBKDF2-HMAC-SHA256 (600 000 rondes, zout en nonce per bestand, de kop als associated data, wachtwoord NFKC en UTF-8, PBKDF2 zelf uitgeschreven zodat de sleutel overal gelijk is); herstellen vraagt in de kaart om het wachtwoord en raakt niets aan tot het klopt; de envelop staat in docs/OPEN-FORMAT.md en een Python-bestand is de test; er is geen weg terug bij een vergeten wachtwoord |
| v1.26.0 | Ziek of geblesseerd: het dagboek kent Geblesseerd naast Ziek; een planweek met drie of meer van die dagen is vrijgesteld (geen gemiste week, geen voorstel om te verschuiven, de coach zonder AI zwijgt erover) en het advies voor vandaag is rust zolang vandaag of gisteren zo staat; de grens van drie dagen is een keuze in één constante; de vormberekening zelf pauzeert niet |
| v1.27.0 | Retro-heatmap en Obtainium: in de stijl Retro is de heatmap een blokjeskaart (`HeatGrid.coarsen`: drie bij drie vierkantjes worden één blok, het drukste vierkantje bepaalt de tint; vier vaste tinten, een kader); de installatiegids heeft een `obtainium://add/`-link en een test dat het filter de APK houdt en de checksum en Python-bestanden laat vallen; de QR-code is weggelaten omdat de link op de telefoon zelf te openen is |
| v1.28.0 | Eerlijke coach, deel 2: een antwoord van de coach draagt `TokenUsage` (Claude: invoer inclusief de gecachte delen en uitvoer; Gemini: prompt en kandidaat plus het denkwerk, dat ook betaald wordt), de Coach-tab toont het onder elk antwoord en bovenaan voor het hele gesprek, in tokens en nooit in geld; onleesbare of negatieve getallen geven geen telling en nooit een fout; `claude-fable-5-2` staat vooraan in de modellenkeuze, de standaard blijft `claude-opus-5-5` omdat niet elke sleutel het nieuwste model mag gebruiken; F3 blijft open |
| v1.29.0 | Geschiedenis heel: `Duplicates.find` groepeert activiteiten die binnen 90 seconden van de eerste van de groep beginnen (dezelfde regel als de archief-import), nieuwste eerst; *Niet dezelfde* onthoudt de groep op zijn sleutel tot er een derde opname bij komt; `ActivityMerge` houdt de opname met GPS (dan het langste spoor, dan hartslag, dan de langste, dan de kleinste id) en neemt van de andere alleen wat ontbreekt, hartslag, cadans en vermogen per punt op hoogstens 5 seconden; een met de hand gekozen schoen verhuist mee; `ForgottenStop` vindt een staart van minstens vijf minuten binnen 30 m van het laatste GPS-punt en knipt die eraf (duur, afstand, hartslag, calorieën opnieuw); ongedaan maken zet alles terug zoals het was, tot de volgende ingreep of tot de app sluit; geen schemawijziging |
| v1.30.0 | Koppelbaar: `AutomationSummary` bouwt de samenvatting (alleen wat bekend is, nooit nul in plaats van onbekend, nooit namen, routes, journaal of sleutels), `AutomationBridge` stuurt hem als impliciete broadcast `nl.tufein.openconnect.SUMMARY` alleen met de schakelaar aan en alleen bij een verandering, ook na een sync in de achtergrond; geen ontvanger, dus geen opdrachten terug; nieuw onderwerp in het privacyregister (andere apps op deze telefoon, telt als vertrekken omdat Home Assistant doorstuurt); `docs/AUTOMATION.md` met Tasker en Home Assistant; server: `services/archive.py` loopt door ZIP's (drie diep), gzip-leden en FIT/GPX/TCX met de 90-secondenregel, grenzen tegen een ZIP-bom en een rapport, via `openconnect import`; Python 3.14 in de CI-matrix |
| v1.31.0 | Thuisbasis: `HomeServerPush` stuurt wat de server nog niet heeft in het open formaat (`Backup.writePart`), gzip, in pakketjes van 20 (minder bij 413), met een grootboek van verstuurde ids en de laatste twee dagen opnieuw; alleen HTTPS, token versleuteld, nooit een doorverwijzing volgen; kaart *Je eigen server* met een uitkomst per antwoord; server: `POST /api/phone/push` met `OPENCONNECT_PHONE_TOKEN` (eigen token, langs de inlogcookie), zelfde id werkt bij, andere bron binnen 90 s nooit overschreven, een dag houdt wat alleen de server weet; `ActivityWebhook` met HMAC-handtekening voor nieuwe activiteiten van de laatste zeven dagen via `Repository.on_new_activity`; één voorbeeldbestand `docs/examples/phone-push-v1.json` dat beide kanten testen |
| v1.32.0 | Herkomst: `tools/sbom.py` schrijft bij elke release een CycloneDX-stuklijst (`openconnect-vX.Y.Z.cdx.json`) van de bibliotheken die Gradle voor de release-APK oplost en de pakketten die de server installeert (extra's alleen als ze gevraagd worden), en de release weigert zonder beide helften; pull-requests controleren de app-helft; elke `uses:` in de workflows vastgepind op een commit-SHA met `# vX.Y.Z` (test); `NetworkSeamTest` koppelt de vijf netwerkbestanden aan hun privacy-onderwerp en faalt op een nieuw bestand dat verbinding maakt |
| v1.33.0 | Zoek mijn telefoon: `GarminBleSession.onFindPhone` meldt GFDI 5039 en 5040 na de gewone ACK; `FindPhone` laat het alarmgeluid spelen tot het horloge stopt, je op *Stop* tikt of twee minuten voorbij zijn (opnieuw vragen geeft één geluid en begint de tijd opnieuw); `AndroidPhoneAlarm` op de alarmstroom op volle sterkte (daarna terug) met een melding met *Stop*; schakelaar op de horlogekaart, standaard aan |
| v1.34.0 | Achteraf bewerken: `ActivityEdit` maakt de naam schoon (spaties, hoogstens 80 tekens) en weigert een lege naam; `ActivityNotes` bewaart notities per activiteit (hoogstens 1000 tekens) in de instellingen en in de back-up (`userData.activityNotes`); verwijderen neemt de notitie mee, samenvoegen zet haar op de activiteit die blijft en *Ongedaan maken* zet haar terug; het detailscherm toont de bron en het apparaat en heeft een formulier zonder dialoog; geen schemawijziging, en een synchronisatie schrijft alleen activiteiten die er nog niet zijn |
| v1.35.0 | Prullenbak: schema 8 met een tabel `trash` (de kolommen van `activities` plus `deleted_ms`), zodat een rij heel verhuist zonder het spoor te ontcijferen; `Repository.trashActivity`, `restoreActivity`, `purgeTrash`, `listTrash`, `trashHolds`; `hasActivityNear` laat de Garmin-sync, de Bluetooth/USB-sync en de archief-import een activiteit in de prullenbak als bekend zien; een id staat op één plek (opnieuw opslaan haalt haar uit de prullenbak); na 30 dagen weg met de notitie; *Alles wissen* leegt de prullenbak; samenvoegen verwijdert nog steeds echt (dat heeft *Ongedaan maken*) |
| v1.36.0 | Widget in elke stijl: `WidgetLook` (pixel bij letters `pixel`, kader bij stijl `retro`) kiest een van zes RemoteViews-layouts, want een lettertype is in een widget alleen via de layout te zetten; drie pixel-layouts met Jersey; `widget_root` is het kader (accentkleur en 3 dp opvulling in Retro) rond `widget_screen`; readiness als drie cijfers met de pixelletters; `setLetters` tekent de widget opnieuw; geen schemawijziging |
| v1.37.0 | Racedag: `RaceDay.week` (0 tot 7 dagen vóór het racedoel) met een tempoband per km tot 10 km en anders per 5 km, de finish precies op de doeltijd; `RaceDay.result` neemt in de week erna de hardloopactiviteit op racedag die minstens 95% van de afstand haalde en er het dichtst bij zit, en vergelijkt de geregistreerde tijd; `RaceDay.protectedDays` (afbouw volgens `SeasonPlanner.taperWeeks` plus zeven dagen herstel) gaat naar `PlanAdaptation.propose`, dat geen doelweek kiest die die dagen raakt; beleidsversie en bestaande beslissingen ongewijzigd; geen schemawijziging |
| v1.38.0 | Server op een Pi: `docker-images.yml` (*Server images*, met de hand of vanuit de release met een tag) bouwt het image op `ubuntu-latest` en `ubuntu-24.04-arm`, controleert de architectuur, start het tot `/healthz` antwoordt en hangt `docker save` (versie en `latest`) met `sha256` aan de release; `release.yml` start het na het publiceren met `continue-on-error` en `actions: write`; `ci.yml` kreeg `docker-arm64` naast het ongewijzigde `docker` |
| v1.39.0 | Routes naar het horloge: `Fit.exportCourse` schrijft een FIT-parcours (file_id type 6, `course` met sport en naam, één lap, timer start, de punten als records met afstand en tijd, timer stop); `Courses.fromGpx` leest trk of rte, `Courses.fromActivity` neemt de punten met een plaats, `thin` houdt hoogstens 3000 punten met de uiteinden, de tijden volgen een rustig tempo per sport; exportformaat `course` op het detailscherm; `RouteCard` op het tabblad Plan met GPX-kiezer, sport, USB en opslaan; via `Workouts.send` naar `GARMIN/NewFiles`; geen schemawijziging en niets via het netwerk |
| v1.40.0 | Waarom zegt de app dit?: `Why.bands` zet de grenzen van elk oordeel als gegevens (gemiddelde, afstand tot je normaal voor de huidtemperatuur, laatste waarde tegen je eigen gemiddelde voor HRV); `WhyTest` houdt ze voor elke maat gelijk aan `ChartInsight.verdictOf`; `Why.trendWindow` is nu de enige plek voor het trendvenster; `ChartInsight` kreeg `firstDate` en `latestDate`; `WhyFold` onder `InsightCaption`, dus onder elke grafiek op Gezondheid, Dag en de ring- en bandschermen; de readiness-gewichten komen uit `ReadinessPart`; geen schemawijziging |
| v1.41.0 | Bloeddruk: schema 9 met een tabel `blood_pressure` (sleutel `time_ms`, systolisch, diastolisch, pols, bron) en een migratiefixture; `Repository.upsertBloodPressure`, `listBloodPressure`, `deleteBloodPressure`; `BloodPressure.category` (ESC 2024: onder 120/70, tot 139/89, vanaf 140/90, en laag onder 90/60), `check` weigert tikfouten en omgedraaide getallen, `summary` geeft de laatste, 30 dagen gemiddeld en ochtend en avond; `bloodPressure` in de back-up en `docs/OPEN-FORMAT.md`; `HealthConnectGateway.bloodPressure` (standaard leeg) en de optionele `READ_BLOOD_PRESSURE`, alleen waar er op dat moment nog niets is; niet in de AI-feiten |
| v1.42.0 | Agenda op het horloge: `core/watch/ble/GarminCalendar.kt` leest de agendavraag van het horloge (`calendar_service.calendar_request`, velden uit Gadgetbridges `gdi_calendar_service.proto`) en antwoordt met titel, plaats, begin, einde en hele dag, beperkt tot vandaag en morgen, de limieten van het horloge en 375 bytes; het uurwerk (1970 of Garmins 1989) volgt de vraag. `GarminBleSession.calendar` (standaard leeg, dus "geen afspraken" zoals voorheen), `AndroidCalendarReader` via `Instances` (zichtbare agenda's, geweigerde afspraken niet), `READ_CALENDAR` pas na de schakelaar, onderwerp `calendar` in het privacyregister; de log telt alleen |
| v1.43.0 | Hartslag naar Health Connect: `HealthSession.withHeartRate` en `heartRate`, `HeartRateSamples.from` (25 tot 250 bpm, binnen de training, minstens 5 s uit elkaar, hoogstens 3000, gelijkmatig uitgedund), `HealthConnectGateway.canWriteHeartRate` (standaard nee); het spoor wordt alleen gelezen voor wat nu weggaat, per batch; de vingerafdruk krijgt `|hr` alleen met hartslag, dus oude vingerafdrukken blijven gelijk; `HeartRateRecord` met eigen client-id, de optionele `WRITE_HEART_RATE`; `HealthPermissionsTest` bewaakt dat elke gevraagde toestemming in het manifest staat |
| v2.4.0 | Achtergrond-sync bij nabijheid: `CompanionSync` met `AndroidCompanionSync` op Android's CompanionDeviceManager en `GarminCompanionService`; de bestaande achtergrondschakelaar associeert het onthouden horloge (systeemvenster) en een aanwezigheidsmelding plant één `GarminBleSyncWorker` via unieke work met `KEEP`, met dezelfde claim en afkoelcheck; de drieturenjob blijft terugval, uitzetten/vergeten/vervangen disassocieert, geen runtime-machtiging of netwerk; vier talen; **met een nepwatch getest, nachtproef nog open (Experimenteel)** |
| v2.3.0 | Opstartprofiel en eerlijke status: `app/src/main/baselineProfiles/baseline-prof.txt` (17.190 regels, run 47682843690) wordt door beide flavors meegenomen en door `tests/unit/test_baseline_profile.py` bewaakt; de emulatorworkflow gebruikt één regel `./gradlew` met `working-directory: android` en `android.yml` checkt beide APK-groottes; `StatTile` kreeg een optionele `source`-regel met vier nieuwe vertalingen (F4); `SourceLabels` markeert OURA, HEALTH_CONNECT, WORKOUTS_TO_WATCH en KEY_VAULT_AND_LOCK als getest op 2026-12-03 met 2.0.0-rc.5 en `SettingsScreen` redacteert `e.detail`; geen schemawijziging |
| v2.2.0 | Netwerk, sync en opstart: `NetworkUrlRegisterTest` controleert elke seam tegen `PrivacyRegister` (inclusief de updater-omleiding naar `objects.githubusercontent.com` en de ingestelde eigen-server-adres); de OWN_SERVER-detail toont het ingevulde adres; `WatchController.claimSync` geeft handmatige, achtergrond- en horloge-sync één atomaire claim met afkoelcheck en reset in `finally`; `emulator_smoke.py` meet de koude start (beste van drie, 20 s grens, `startup.txt`) en de `:baselineprofile`-module met `BaselineProfileRule` is aangelegd; geen schemawijziging |
| v2.1.0 | Uitleg op kaarten: `whyTag` en `WhyFold` kregen een optionele kaartsleutel voor unieke tags, `ScoreTile`/`StatTile`/`MetricTile` een optionele `explanation`-slot; `HomeScreen` en `HealthScreen` voegen `WhyFold` toe met bestaande `ChartInsight.of`-reeksen en een standaard `InsightSource`; `WhyScreenTest` controleert negen grafiekloze tegels en een niet-meting; geen schemawijziging |
| v2.0.0 | Eerste stabiele 2.0: versienummer 2.0.0 (`versionCode` 170), de acceptatienota in `docs/releases/v2.0.0.md` en de bijgewerkte README/ROADMAP; geen codewijziging; stabiel en publiek; volledige acceptatie op fenix 8 (software 24.20, protocol 151), telefoon SM-G938B/DS met Android 17 en Oura-ring 4 Ceramic; P6 groen, de overige poorten deels nog extern bewijs |
| v2.0.0-rc.5 | Reparatie: `LiveWatchRegistry` reserveert de enkele GATT-plek met identity-owned tokens, deelt dezelfde sessie met HR/sync-borrowers en stelt afsluiten uit tot de borrowers klaar zijn; alle BLE-operaties lopen via acquire/publish; `AndroidGarminBleLink.openHeartRate` publiceert een standalone HR-sessie; de Live-sessie bedient ook bestaande watch-acties; registry lifecycle tests en WatchClock-tests bijgewerkt; geen schemawijziging |
| v2.0.0-rc.4 | Reparatie: `AndroidCalendarReader` laat een lege `SELF_ATTENDEE_STATUS` toe (`IS NULL` naast `!= DECLINED`), zodat afspraken zonder antwoord niet meer wegvallen; `GarminBleSession.switchMusic` wisselt de speler op een open verbinding, stopt de oude watcher en stuurt capabilities en de huidige track opnieuw; `LiveWatchRegistry.changeMusic`, `AndroidGarminBleLink.refreshMusic` en `WatchController.setGarminMusic` koppelen de schakelaar aan die verbinding; `GarminCalendar` leest `include_all_day` (veld 9) en filtert hele-dag-items; nieuwe tests in `GarminMusicTest` en `GarminCalendarTest`, `CalendarToWatchTest` bijgewerkt; geen schemawijziging |
| v2.0.0-rc.3 | Reparatie: `GarminBleWatchSource.restartOnStall` verbreekt de gedeelde horlogeverbinding wanneer het uitlezen van de bestandslijst vastloopt (time-out of disconnect); `LiveWatchRegistry.Live.restart` en `AndroidGarminBleLink` koppelen de haak aan `onDisconnected`, waarna de bestaande herkansingslus van de meldingendienst de verbinding opnieuw opbouwt; drie nieuwe core-tests; geen schemawijziging |
| v2.0.0-rc.2 | Reparatie: `Backup.parse` leest `format` en `version` met een veilige cast naar `JsonPrimitive`; een lijst of object geeft `BackupException` in plaats van `IllegalArgumentException`; `BackupTest` dekt beide koppen; geen schemawijziging |
| v2.0.0-rc.1 | Bevriezen voor 2.0: alleen versienummers en documentatie, geen nieuwe functie en geen schemawijziging; de zeven poorten staan in paragraaf 3 en zijn nog niet allemaal groen. P6 mist nog drie CI-runs op rij. |
| v1.71.0 | Nul compilerwaarschuwingen: `allWarningsAsErrors` in `android/app/build.gradle.kts` en `android/core/build.gradle.kts` voor main en test; `ui/SecurePassword.kt` met `securePasswordTransformation()` voor de vijf wachtwoordvelden; gerichte `@Suppress("DEPRECATION")` bij de twee `connectGatt`-aanroepen (minSdk 28); mechanische waarschuwingen in TrainingPlan, Release, GarminMusic, NotificationForwarder, AppViewModel en AndroidPhoneMusic weg; testbestanden met `@file:Suppress("UNNECESSARY_NOT_NULL_ASSERTION")`; `pitest` via `configurations.create`; geen schemawijziging |
| v1.70.0 | Eigen sleutelkluis: `SecretCipher` (encrypt/decrypt), `KeystoreSecretCipher` (AES-256-GCM via Android Keystore, alias `openconnect_secret_vault`, 12-byte IV, 128-bit tag), `SecretVault` (`SharedPreferences` boven `secret_vault`, één versleuteld JSON-blob, migratie met merkteken), `LegacySecretVault` (oude `EncryptedSharedPreferences` alleen als terugval), `SettingsStore` (nieuwe opslag met terugval), `SecretVaultTest` (6 tests); geen schemawijziging |
| v1.69.0 | Statistieken van het horloge: `core/ActivityStats.kt` (`ActivityStats` met verstreken tijd, tijd in beweging, topsnelheid, daling en gemiddelde, laagste en hoogste temperatuur; in de companion `fromFit` met grenzen per waarde en zonder een verstreken tijd die minder dan een seconde van de timertijd afwijkt, `toJson`/`fromJson` en `encode`/`decode`); `Activity.stats`; `Fit.kt` leest en schrijft sessievelden 7, 59, 125 (anders 15), 23, 57, 58 en 150, met het nieuwe schrijftype `sint8`; `ActivityMerge.fill` en de back-up (`stats`) houden ze; app: schema 15 met een kolom `stats` in `activities` en `trash` (alleen gelezen voor één activiteit), `WatchStatsCard` onder het Training Effect, 11 regels tekst in vier talen |
| v1.68.0 | Ronden van het horloge: `core/WatchLaps.kt` (`LapIntensity` met de zeven soorten uit Garmins `intensity`, nummer en naam; `WatchLap` met begin, timertijd, afstand, hartslag, vermogen, klim en soort, en `paceSPerKm`/`speedMps` vanaf tien meter; `WatchLaps.fromFit` met grenzen per waarde, `kept` (één ronde is de hele activiteit, hoogstens 1000), `isWorkout`, `toJson`/`fromJson` en `encode`/`decode`); `Activity.laps`; `Fit.kt` leest `lap` (19: 253 tijdstempel, 2 begin, 7 verstreken en 8 timertijd, 9 afstand, 15 hartslag, 19 vermogen, 21 klim, 23 soort) en schrijft de ronden terug in plaats van één ronde voor de hele activiteit; `ActivityMerge.fill` en de back-up (`laps`) houden ze; app: schema 14 met een kolom `laps` in `activities` en `trash` (alleen gelezen voor één activiteit), `WatchLapsCard` onder de splits (niet bij een zwembadtraining), 10 regels tekst in vier talen (één met meervoud) |
| v1.67.0 | Zwemmen: `core/Swimming.kt` (`SwimStroke` met de negen slagen uit Garmins `swim_stroke`, nummer en naam; `SwimLength` met begin, duur, rust, slagen en slag; `Swimming.fromFit` met grenzen per waarde, `poolFromFit` (10 tot 150 m), `intervals` tussen twee pauzes, `summary` met SWOLF, slagen per baan en tempo per 100 m, `toJson`/`fromJson` en `encode`/`decode`, hoogstens 2000 banen); `Activity.poolLengthM` en `Activity.lengths`; `Fit.kt` leest en schrijft `length` (101: 253 tijdstempel, 2 begin, 3 verstreken en 4 timertijd, 5 slagen, 7 slag, 12 soort) en sessieveld 44 (honderdsten van een meter, met 46 de eenheid), en schrijft een zwemtraining met bad als subsport 17; `ActivityMerge.fill` en de back-up (`poolLengthM`, `lengths`) houden ze; app: schema 13 met de kolommen `pool_m` en `lengths` in `activities` en `trash` (de banen alleen gelezen voor één activiteit), `SwimLengthsCard`, 18 regels tekst in vier talen (twee met meervoud) |
| v1.66.0 | Krachttraining: `core/StrengthSets.kt` (`ExerciseCategory` met de 52 soorten uit Garmins `exercise_category`, nummer en naam; `StrengthSet` met begin, duur, rust, herhalingen, gewicht en soort; `StrengthSets.fromFit` met grenzen per waarde, `summary`, `toJson`/`fromJson` en `encode`/`decode`, hoogstens 500 sets); `Activity.sets`; `Fit.kt` leest en schrijft `set` (225: 254 tijdstempel, 0 duur, 3 herhalingen, 4 gewicht in zestienden, 5 soort set, 6 begin, 7 categorie); `ActivityMerge.fill` en de back-up (`sets`) houden ze; app: schema 12 met een kolom `sets` in `activities` en `trash` (alleen gelezen voor één activiteit), `StrengthSetsCard`, 60 regels tekst in vier talen (twee met meervoud) |
| v1.65.0 | Training Effect: `Activity.aerobicEffect`, `anaerobicEffect`, `trainingLoad`, `perceivedEffort` en `feel` (standaard leeg); `core/TrainingEffect.kt` (`EffectLevel`, `EffortLevel`, `FeelLevel`, `TrainingEffects` met de omrekening uit FIT en de grenzen per waarde); `Fit.kt` leest en schrijft sessievelden 24 en 137 (tienden), 168 (sint32, schaal 65536), 192 (0 tot 100) en 193 (RPE maal tien), *ongeldig* als ze er niet zijn; `ActivityMerge.fill` houdt ze; `Backup.kt` vijf optionele sleutels, gekeurd bij het terugzetten; app: schema 11 met vijf kolommen in `activities` en `trash` (de upgrade voegt alleen ontbrekende kolommen toe, via `PRAGMA table_info`), `TrainingEffectCard` onder de hartslagzones, 25 regels tekst in vier talen; `OpenFormatTest` leest de sleutels van elk record, niet alleen het eerste |
| v1.64.0 | Maximale hartslag van het horloge: `core/watch/WatchHeartProfile.kt` (`WatchHeartProfile`, `HrZoneCalc` naar de FIT-soort `hr_zone_calc`; `WatchHeartProfiles.read` leest met `FitReader` `zones_target` 7 (1 maximum, 2 drempel, 5 rekenwijze), `user_profile` 3 (8 rust, 11 standaardmaximum) en `time_in_zone` 216 van de sessie (10, 11, 12, 13), in die volgorde, met grenzen per waarde; `newer`; `encode` en `decode` voor de instellingen), `WatchSyncReport.heartProfile` (de nieuwste uit deze synchronisatie; een bestand waarbij het lezen mislukt telt nog als activiteit); app: `WatchController.onHeartProfile`, `SettingsStore.watchHeartProfile` en `keepWatchHeartProfile` (alleen nieuwer, gewist met de gebruikersgegevens, niet in de back-up), `ZonesState.watch`, `ZonesAction.UseWatch`, de regels op de kaart *Maximale hartslag*, negen regels tekst in vier talen |
| v1.63.0 | Instellingen naar het horloge: `DeviceSetting` in `Gfdi.kt` (de volgorde van Gadgetbridges `GarminDeviceSetting`; de plaats in de lijst is de byte), `GfdiOut.deviceSettings` (het aantal, dan per instelling de index, lengte 1 en de waarde), `GarminBleSession.autoUpload` (standaard aan, in te stellen voor `start`), `tellSettings` aan het eind van de handdruk na SYNC_READY (weer aan als de sessie een weerbron heeft), `changeAutoUpload` (vertelt alleen een sessie die klaar en open is; de waarde blijft bewaard), het antwoord van het horloge in het logboek, `WatchFeature.SETTINGS` (`phone_settings`); app: `AndroidGarminBleLink` leest `autoUpload` uit de schakelaar `ble_auto_sync`, `LiveWatchRegistry.Live.changeAutoUpload`, `WatchController.onAutoSyncChanged` (een falende luisteraar kost de schakelaar niets), de container vertelt het over `liveRegistry.current()` |
| v1.62.0 | Tijd en tijdzone naar het horloge: `GarminBleSession.tellTimeChanged` (systeemgebeurtenis TIME_UPDATED, alleen als de sessie klaar en open is) en `answerTime` (hetzelfde antwoord als voorheen, nu met een logregel met `utcOffset`; de zone wordt gelezen bij het antwoorden), `WatchFeature.TIME` (`time`); app: `LiveWatchRegistry.Live.tellTime`, `onPublished` en `current()`, `watch/WatchClock.kt` (broadcasts en nieuwe verbindingen, binnen `settleMs` één keer, regels in het logboek van de meldingen), een ontvanger voor `ACTION_TIME_CHANGED` en `ACTION_TIMEZONE_CHANGED` in `OpenConnectApp.onCreate` die alleen iets doet als de container al bestaat (`containerLazy`); `AppViewModel.mergeDoubles` en `cutForgottenStop` zetten *ongedaan maken* pas na het schrijven; `docs/FLAKES.md` |
| v1.61.0 | Synchroniseren als het horloge erom vraagt: `core/watch/ble/GarminSyncRequest.kt` (`parse`: soort 0 handmatig, 1 automatisch, 2 overig, dan de grootte van het masker, 4 of 8, en het masker little endian zonder teken; `worthSyncing` bij handmatig of bit 3, 5, 21 of 26 zoals Gadgetbridges `shouldProceed`; `kinds` noemt de bits voor het logboek), `GarminBleSession.onSyncWanted` (eerst de ACK, dan één logregel; het laatste verzoek wacht tot iemand luistert en wordt één keer afgegeven; een falende luisteraar kost niets), `WatchFeature.AUTO_SYNC` (`sync_on_request`); app: `GarminBleOptions.autoSync` (standaard aan, `ble_auto_sync`), `LiveWatchRegistry.onSyncWanted`, de luisteraar pas na `registry.publish` zodat de synchronisatie over de open verbinding leest; `WatchController.watchAsksSync` (alleen het huidige horloge, één wachtende tegelijk, `AutoSyncTimings`: 2 s wachten, 2 min pauze verdubbeld per keer zonder iets nieuws tot 60 min, handmatig zonder pauze, 1 min tot de tweede poging), `AutoSyncSeen` en `AutoSyncOutcome` op de kaart, `startSync` met `onResult` en een antwoord of hij begon; regels `auto sync: ...` in het logboek van de meldingen; schakelaar en regel op het horlogescherm, negen regels tekst in vier talen |
| v1.60.0 | Connect IQ-apps op het horloge: `core/watch/ble/GarminInstalledApps.kt` (`question()` is `get_installed_apps_request { app_type: ALL }` in Smart-veld 3, zes bytes `1A 04 0A 02 08 05`; `read` leest vrije bytes, vrije plaatsen en per app soort, naam, uitgeschakeld, versie, of er een bestandsnaam is, grootte en favoriet, en bewaart winkelnummer en bestandsnaam niet; zonder bestandsnaam is een app van het horloge zelf (`builtIn`), versie 0 is geen versie, een app zonder naam, een onmogelijke versie of grootte en alles na 300 apps vallen weg, namen zonder stuurtekens op 60 tekens; `Kind` in de volgorde van de kaart, onbekend wordt `OTHER`; `ChunkJoiner` plakt een antwoord in stukken aan elkaar en zegt waarom het niet past), `GarminBleSession.askInstalledApps` en `onInstalledApps` (vraag pas na de handdruk, elk stuk bevestigd bij zijn positie, het logboek telt alleen), `WatchFeature.CONNECT_IQ`; app: `GarminBleLink.installedApps` en `WatchAppsException`, `Live.askApps` over de verbinding van de meldingen of anders een eigen verbinding met voorvoegsel `apps: `, 20 seconden wachten; `WatchController.listWatchApps`, `WatchAppsUi`, `AppsFailure` (één vraag tegelijk onder het slot van verzenden en zoek mijn horloge, die er nu ook op wachten; een antwoord voor een ander horloge valt weg); `ui/WatchAppsBody.kt` in een dichtgeklapte kaart, 26 regels tekst en 2 meervouden in vier talen |
| v1.59.0 | Horlogecontrole: `core/watch/ble/WatchFeatureCheck.kt` (`WatchFeature`, dertien functies met een vaste sleutel; `FeatureState` `ASKED`, `WORKS`, `REFUSED`, `PROBLEM`; `classify` leest één logregel overal in de regel, omdat de app regels voorvoegt naar de soort verbinding, en zegt welke functie en welke stand, of niets; `watchLine` pakt de voorstelregel van het horloge, hooguit 120 tekens; `merge`: een nieuwe vraag drukt *werkt* niet weg, al het andere wel), `GarminBleSession` logt `real-time <naam>: the first reading arrived` één keer per live dienst per verbinding (`firstHeard`, zonder waarde, *niet bekend* telt niet); app: `watch/WatchCheck.kt` (`note`, `Report`, `Seen`, `clear`, `text` voor het klembord in het Engels), `ForwardTrail.onLine` (elke regel, ook een herhaling, buiten het slot; vóór `now`, zodat `ForwardTrail(150) { klok }` de klok blijft zetten), `AppContainer.watchCheck` vóór `forwardTrail`, waarvan de standaardwaarde de regels doorgeeft; `ui/WatchCheckBody.kt` in een dichtgeklapte kaart op het horlogescherm, 25 regels tekst in vier talen |
| v1.58.0 | Meer live waarden: `core/watch/ble/GarminLiveStats.kt` (`Reading`: `Calories`, `Floors`, `BodyBattery`, `Breathing`, `NotKnown`; calorieën zijn twee 32-bits getallen zonder teken, verdiepingen drie 16-bits, Body Battery één byte waar 127 *niet bekend* is, ademhaling één byte met teken waar een negatief getal *niet bekend* is; een pakket dat te kort is of een getal heeft dat geen lichaam kan hebben valt weg, een onbruikbaar actief deel of doel valt apart weg), `LiveStats` en `Seen` (het nieuwste van elke soort met zijn eigen tijdstip), `MultiLink.SERVICE_REALTIME_CALORIES` (8), `_FLOORS` (9), `_BODY_BATTERY` (20) en `_RESPIRATION` (21), `GarminBleSession.liveStats` en `onStat` (elke dienst wordt na de handdruk apart geregistreerd en alleen als de app het vraagt; een weigering, een gesloten dienst, een onleesbaar pakket (één keer per dienst gelogd) of een luisteraar die faalt kost niets, wat een dienst mat wordt nooit gelogd); `GarminBleOptions.liveStats` (instelling `ble_live_stats`) en `lastStats` (een gewoon veld, dus alleen geheugen), `WatchController.setGarminLiveStats` en `refreshStats`, schakelaar en regels op de horlogekaart, vier talen; werkt vanaf de volgende verbinding, uitzetten vergeet de waarden meteen |
| v1.57.0 | Live stappen: `core/watch/ble/GarminLiveSteps.kt` (`Reading`; leest een pakket als twee 32-bits getallen, little endian: de stappen en het dagdoel; onder een miljoen stappen, een doel van nul of onzin valt weg en de stappen tellen toch), `MultiLink.SERVICE_REALTIME_STEPS` (7), `GarminBleSession.liveSteps` en `onSteps` (de dienst wordt pas geregistreerd als de handdruk klaar is en alleen als de app het vraagt; een weigering, een onleesbaar pakket of een luisteraar die faalt kost niets, het eerste onleesbare pakket wordt één keer gelogd, het aantal stappen nooit); `GarminBleOptions.liveSteps` (instelling `ble_live_steps`) en `lastSteps` (een gewoon veld, dus alleen geheugen), `WatchController.setGarminLiveSteps` en `refreshSteps`, schakelaar en regel op de horlogekaart, vier talen; de schakelaar werkt vanaf de volgende verbinding en uitzetten vergeet het getal meteen |
| v1.56.0 | Een plek voor het weer: `core/weather/PlaceSearch.kt` (`WeatherPlace`; `PlaceSearch` zoekt één GET `geocoding-api.open-meteo.com/v1/search` met alleen de getypte naam, hooguit 80 tekens en minstens 2, en de taal van de app; hooguit vijf antwoorden, namen zonder stuurtekens op 60 en 100 tekens, een plek op twee decimalen, geen dubbele, geen plek buiten de aarde of op 0,0); `GarminBleSession.weatherPlace` (wordt bij elke vraag gelezen en alleen gebruikt als het horloge geen geldige plek noemt, in de FIT-weg en in de webweg; de plek zelf komt nooit in het logboek, wel `the place chosen in the app is used`); `GarminBleOptions.weatherPlace` en `SettingsStore` (naam, regio en breedte- en lengtegraad in honderdsten graden, vier sleutels `weather_place_*`); `WatchController.searchWeatherPlace`, `chooseWeatherPlace` (rondt opnieuw af en weigert een onmogelijke plek), `forgetWeatherPlace` en `PlaceSearchUi`; `ui/WeatherPlaceBody.kt` onder de weerschakelaar; privacyregister (`PLACE_SEARCH`, tweede host bij `OPEN_METEO`), `docs/PRIVACY.md`, vier talen |
| v1.55.0 | Trainingen over Bluetooth: `AppViewModel.workoutFilesToSend` (de bestandenlijst die USB en Bluetooth delen), `sendPlanOverBluetooth` (bestandssoort `WORKOUTS` 128/5, `PlanState.workoutsSending`), `uploadSentence` (de zinnen voor elke uitkomst op één plek, met `bt_send_partial` voor het aantal dat al aankwam), knop en voortgangsregel op de trainingenkaart alleen met een onthouden horloge. Niets nieuws in `core`: de uploadmotor van v1.54.0 stuurde al een rij bestanden en onthield wat gelukt was; dat is waarom routes eerst kwamen. Bewust niet gedaan: de USB-weg slaat bestanden over die er al zijn, de Bluetooth-weg laat dat aan het horloge (`DUPLICATE`); een horloge dat dubbele trainingen neemt blijkt pas op een echte fenix 8 |
| v1.54.0 | Routes over Bluetooth: `core/watch/ble/GarminUpload.kt` (`CREATE_FILE` 5005 met grootte, soort 128/6 en een zelfbedacht id; `UPLOAD_REQUEST` 5003; `FILE_TRANSFER_DATA` 5004 in stukken van pakketgrens min 13 bytes met een lopende CRC; elke status wordt een van vier redenen), `GarminBleSession.upload` (één tegelijk, 20 s stilte is een time-out, `DUPLICATE` is *al aanwezig*, een ander startpunt wordt geweigerd), `GarminFileAccess.upload`, `GarminBleLink.upload` en `uploadFiles` (een rij bestanden, één balk over alle bytes), `WatchController.sendFiles` met `SendOutcome` en de regel *één telefoon per horloge* (geen zending tijdens synchroniseren of zoeken en omgekeerd), `BluetoothGate` voor de toestemming, en knoppen op de routekaart en het activiteitenscherm die er alleen zijn met een onthouden horloge. Reden: het horloge heeft één verbinding en een parcours is het kleinste echte bestand om de uploadroute mee te bewijzen; trainingen (B16) gebruiken hem daarna. Telefoonlocatie, live stappen en wekkers bleven liggen: ze vragen een privacykeuze of schrijven in de instellingen van het horloge |
| v1.53.0 | Zoek mijn horloge: `core/watch/ble/GarminFindWatch.kt` (`Smart.find_my_watch_service` 12 met `find_request { timeout: 60 }` of lege `cancel_request`, byte voor byte uit Gadgetbridge; `read` kent bellen, gestopt, geweigerd en *gevonden op het horloge*); `GarminBleSession.findWatch` met een eigen verzoeknummer, het antwoord bevestigd als bewaard, `onWatchRinging`; `GarminProtobuf.request`; `GarminBleLink.findWatch` en `WatchRinger` (via de meldingenverbinding als die open is, anders een eigen verbinding met `beginSync`); `WatchController.findMyWatch` met `WatchFinding`, `FindFailure` en `FindTimings` (15 s antwoord, 65 s ronde, 1,5 s loslaten na een stop); knop `watch-find-my-watch` en regel; nog niet op een echte fenix 8 gezien |
| v1.52.0 | Muziek, spelernaam: `NowPlaying.player`, `GarminMusic.update` stuurt entiteit 0 (player), attribuut 0 (name) alleen als de naam verandert (leeg als de speler weg is, op 128 bytes zonder gesplitst teken); `AndroidPhoneMusic.playerName` leest `MediaController.packageName` en `PackageManager.getApplicationLabel` (één keer per app onthouden, de bestaande launcher-`<queries>` maakt muziekapps zichtbaar, geen `QUERY_ALL_PACKAGES`); privacyveld `MUSIC_PLAYBACK` met `player.name`; shuffle en herhalen bewust niet (Gadgetbridge stuurt de *queue*-velden nooit, het horloge kent geen opdracht ervoor); `docs/CONNECT-PARITY.md` |
| v1.51.0 | Weer op het horloge: `core/weather/` (`OpenMeteo` één GET met de plek op twee decimalen, `WeatherService` met tien minuten cache en drie uur noodantwoord, `Weather` met 20 luchtsoorten en vier talen); `core/watch/ble/GarminWeather.kt` (FIT-definitie `weather_conditions` en records in stukken van het pakket, na elke bevestiging) en `GarminWeatherHttp.kt` (de JSON van Garmins weerserver voor `raw_resource_request` en `connect_iq_http_request`, gzip, `GarminJson`, data-overdracht), `ProtoWire.kt`; in de sessie een eigen werkdraad en protobuf-antwoorden in stukken; privacyonderwerp `WEATHER` met `OpenMeteo.kt` als nieuwe netwerkgrens; 47 nieuwe core-tests, 3 in de app; nog niet op een echte fenix 8 gezien |
| v1.50.0 | Reproduceerbaar: `tools/apk_diff.py` vergelijkt de bestanden van twee APK's op naam en SHA-256 zonder de v1-handtekening (de v2/v3-handtekening zit buiten de bestanden); taak *reproducible* in `nightly.yml` bouwt in `first` en `elsewhere/second` zonder cache en vergelijkt; lokaal 428 van 428 gelijk over drie builds en twee mappen; geen appwijziging buiten het versienummer |
| v1.49.0 | Tests die bijten: taak `:core:mutationTest` (PIT 1.30.2 via de opdrachtregel, zes inzichtklassen, zonder testklassen en fuzz-tests, drempel 88 via `openconnect.mutation.threshold`), stap en artefact in `android.yml`, `InsightBoundariesTest` op de grenzen van trainingsbelasting en slaapregelmaat (85 naar 91%); `docs/ARCHITECTURE.md` met *The Android app* en `tests/unit/test_docs_links.py`; geen appwijziging buiten het versienummer |
| v1.48.0 | Nachtwacht: `FuzzRun` in de core-tests (vaste seeds zonder instelling; met `-Popenconnect.fuzz.seed` en `-Popenconnect.fuzz.scale` een gemengde seed en meer gevallen), `.github/workflows/nightly.yml` met de taken *fuzz* en *health*, `tools/ci_health.py` over `actions/runs` (laatste drie afgeronde runs per workflow, `run_attempt` boven 1 als wiebel, `--strict`), `docs/FLAKES.md`, een waarschuwing *Wobbly test* in `release.yml`; geen appwijziging buiten het versienummer |
| v1.47.0 | Meer horloges: `GarminWatchMemory.others()` en `saveOthers()` (hoogstens drie, als JSON in de voorkeuren onder `garmin_ble_others`), `WatchController.useGarmin`, `forgetOtherGarmin` en een gedeelde `makeCurrent` die het vorige horloge vooraan zet; `forgetGarmin` brengt het vorige terug; `onWatchChanged` laat `SettingsStore.switchWatchBattery` de batterijmeting per adres bewaren en het doorsturen van meldingen opnieuw verbinden |
| v1.46.0 | Slaap: `SleepSummary` kreeg `start` en `end`; het horloge (eerste en laatste niveauwissel in de slaap-FIT), de Garmin-account (`sleepStartTimestampGMT`, `sleepEndTimestampGMT`) en Health Connect (de langste slaapsessie van de nacht) vullen ze; schema 10 voegt `start_ms` en `end_ms` toe aan `sleep` (oude nachten blijven zonder); back-up en open formaat schrijven `startTime` en `endTime` (optioneel, ISO-8601); `SleepRegularityCalculator` rekent de Sleep Regularity Index (Phillips 2017) per minuut over paren van opeenvolgende dagen, van middag tot middag, met een circulair gemiddelde voor de gewone tijden; grenzen 80 en 60 als eigen keuze |
| v1.45.0 | Horloge praat terug: `core/watch/ble/GarminMusic.kt` antwoordt op de vraag welke muziekopdrachten de telefoon kan (alle negen, in de volgorde van Gadgetbridge), zet een opdracht van het horloge om naar de speler en stuurt wat er speelt als entiteitsupdate (titel, artiest, album, duur, afspeelregel, volume; alleen wat veranderde, tekst hoogstens 128 bytes); `AndroidPhoneMusic` gebruikt media-toetsen en het mediavolume zonder toestemming, en de mediasessie als toegang tot meldingen er is; schakelaar standaard uit, privacyregister `music`, het logboek zegt alleen *playing* of *paused* |
| v1.44.0 | Meedoen: `CONTRIBUTING.md` met een tabel per toevoeging (horlogemodel, thema, taal, bron, tabel, scherm) en de test die haar bewaakt; `.github/ISSUE_TEMPLATE/hardware.yml` bijgewerkt (WHOOP en Hume weg, nieuwe bronnen erbij), nieuw `watch-bluetooth.yml` (functie, model en softwareversie, het logboek van de horlogekaart) en `export-import.yml` (het rapport van *Rapport kopiëren*); de README heeft *The plan in short*; geen appwijziging buiten het versienummer |

## 9. Hoe releases werken

Elke versie is een pull request, daarna een GitHub-release met de ondertekende APK (zelfde sleutel, dus de nieuwe versie
installeert over de oude en houdt je gegevens). Er gaat niets uit zonder groene CI. Elke release legt in het Nederlands
uit wat er veranderd is, wat er in de code veranderd is en wat **niet** is gecontroleerd.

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
   en een regel in paragraaf 8 hieronder.
5. **Pull request**, wachten tot alle checks groen zijn (Python 3.11 tot en met 3.13, de Android-build met alle tests,
   de store-variant, vier emulator-rooktests, het APK-budget), dan samenvoegen.
6. **Publiceren:** start de workflow *Release* (`release.yml`) op `main` met als invoer de tag, bijvoorbeeld `v1.15.0`.
   De tag moet gelijk zijn aan de versie in `pyproject.toml` en in `build.gradle.kts`. De workflow bouwt, test, draait de
   rooktest, ondertekent, controleert de handtekening en zet `openconnect-vX.Y.Z.apk` met zijn `.sha256` in de release.
   Een tag pushen werkt ook.
7. **Controleren:** download de APK, vergelijk de SHA-256 en kijk met `apksigner verify --print-certs` of de
   ondertekenaar dezelfde is als bij de vorige release. De updater in de app weigert een APK met een andere
   ondertekenaar of zonder checksum.

## 10. Bewust niet

- Geen abonnement, advertenties of cloudopslag van gezondheidsgegevens.
- Geen medische uitspraken of diagnose; de app legt uit wat je cijfers zijn, niet wat je moet doen alsof hij je arts is.
- Geen tweede app naast deze, geen horlogecompanion en geen Wear OS-versie (een eigen Connect IQ-dataveld is een
  open vraag voor 3.0, zie paragraaf 2).
- Geen vermogensanalyse, segmenten of sociaal netwerk, geen upload naar Intervals.icu of Strava (hun voorwaarden),
  geen labuitslagen en geen biologische leeftijd.
- Geen AI-model op de telefoon zelf: te groot voor het APK-budget en te zwaar voor de batterij.
- Geen nieuwe machinevertaalde talen zolang Duits en Frans niet native zijn nagekeken.
- **De ondertekeningssleutel niet vervangen.** Hij moet naar een veiliger plek (H1), maar een nieuwe sleutel zou elke
  geïnstalleerde Cercis van updates afsnijden.
- Geen namaak van bestaande spellen in de retro-look: eigen tekeningen, kleuren en geluiden.
