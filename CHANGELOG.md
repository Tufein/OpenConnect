# Changelog

Generated from [docs/releases](docs/releases) by `python tools/changelog.py`; do not edit by hand. Each entry is the title and the first paragraph of that release's notes (the notes are in Dutch from v0.43.0).

## v2.9.1: OWN_APP-logruis gedempt

Deze patchrelease dempt de logruis van de eigen meldingen in het notificatielogboek naar het horloge (#220): de eigen live-hartslagmelding (ongeveer 1× per seconde) veroorzaakt geen lange reeksen „held back, OWN_APP” meer, terwijl de echte redenen zichtbaar blijven. Verder verandert er geen gedrag aan het doorsturen zelf.

[Release notes](docs/releases/v2.9.1.md)

## v2.9.0: 3.0-fundament — syncspec, coachcorpus en gouden kernset

Deze fundamentrelease heeft eerlijk geen nieuwe functies, schermen of gedragswijziging: ze legt het toekomstige eigen-apparaten-syncprotocol vast als spec, bevriest een proefcorpus voor de coach en pint gouden getallen voor de kernanalyses. De achtergrondsync blijft **Experimenteel** tot de nachtproef.

[Release notes](docs/releases/v2.9.0.md)

## v2.7.0: coach- en analysecontracten (F7+N1)

Deze contractuele release heeft eerlijk geen nieuwe functies, schermen of gedragswijziging: ze investeert in de betrouwbaarheid van de coach- en analysecijfers door vast te leggen wat ze wel en niet beloven. De achtergrondsync blijft **Experimenteel** tot de nachtproef.

[Release notes](docs/releases/v2.7.0.md)

## v2.6.0: eigen ViewModel per scherm (A5)

Deze onderhoudsrelease splitst de app vanbinnen op per scherm: elk scherm heeft nu een eigen ViewModel (A5). Er komen geen nieuwe functies of schermen bij en er verandert geen gedrag; de achtergrondsync blijft **Experimenteel** tot de nachtproef.

[Release notes](docs/releases/v2.6.0.md)

## v2.5.0: fundament afmaken

Deze fundamentrelease vernieuwt de bouwstenen onder de app zonder nieuwe functies of schermen: nieuwere Android-componenten en Kotlin, strengere controle van afhankelijkheden, StrictMode alleen in debug-builds en een configuratiecache met een parallelle Android-CI. De achtergrondsync uit v2.4.1 blijft ongewijzigd en **Experimenteel** tot de nachtproef.

[Release notes](docs/releases/v2.5.0.md)

## v2.4.1: B3 zichtbaar maken

Deze patchrelease maakt zichtbaar wat v2.4.0 stil deed. Sinds v2.4.0 kan Cercis het onthouden horloge synchroniseren zodra het in de buurt komt, maar op het scherm stond alleen één schakelaar: de koppelstatus las geen enkel scherm, een geweigerde koppeling verdween spoorloos en een aanwezigheidsronde was in het logboek niet te onderscheiden van de periodieke job. Zonder dat is de nachtproef op …

[Release notes](docs/releases/v2.4.1.md)

## v2.4.0: sync als het horloge in de buurt komt

Deze verdiepingsrelease maakt de achtergrondsync met het horloge wakker op het moment dat het ertoe doet: komt het onthouden horloge in de buurt, dan synchroniseert Cercis één keer, ook met de app dicht. De drieturenjob blijft als terugval. Het is met een nepwatch en een nep-CompanionDeviceManager getest; de nachtproef op een echte telefoon en een echt horloge staat nog open, dus de schakelaar …

[Release notes](docs/releases/v2.4.0.md)

## v2.3.0: opstartprofiel en eerlijke status

Deze verdiepingsrelease maakt drie zaken af die in 2.2 nog open of gedeeltelijk waren: de app krijgt een eigen opstartprofiel in de APK, kaarten zonder grafiek noemen kort waar hun getal vandaan komt, en het register van echte-apparaatbewijs is bijgewerkt zonder te doen alsof alles op hardware is geprobeerd.

[Release notes](docs/releases/v2.3.0.md)

## v2.2.0: netwerk, sync en opstart onder de loep

Deze verdiepingsrelease maakt drie bestaande fundamenten aantoonbaar in plaats van alleen geloofwaardig: de privacyverklaring wordt nu tegen elke netwerkverbinding gecontroleerd, horlogesyncs kunnen elkaar niet meer dubbel starten, en de emulatorwandeling meet hoe snel de app koud start.

[Release notes](docs/releases/v2.2.0.md)

## v2.1.0: uitleg op de kaarten zonder grafiek

Sinds v1.40.0 klapt *Waarom zegt de app dit?* open onder elke grafiek. In v2.1.0 komt dezelfde uitleg ook naar de meetkaarten die geen grafiek hebben: op *Vandaag* bij rusthartslag, Body Battery, stress, slaap en gemiddelde stappen, en op *Gezondheid* bij paraatheid, slaapscore, Body Battery en stress. De uitleg geeft de bron, de berekening, de grenzen van het oordeel, de dagen erachter en wat de …

[Release notes](docs/releases/v2.1.0.md)

## v2.0.0: de eerste stabiele release

Dit is de eerste stabiele release van Cercis 2.0: de som van alles vanaf v0.1.0 tot en met v1.71.0 plus de reparaties uit rc.1 tot en met rc.5. De maker doorliep de **tien onderdelen van de acceptatieronde** op een echte Fenix 8 (software 24.20, protocol 151), een telefoon SM-G938B/DS met Android 17 en een Oura-ring 4 Ceramic; die tien slaagden. Dat is **niet de volledige T1-T17-lijst**: T1, T2 …

[Release notes](docs/releases/v2.0.0.md)

## v2.0.0-rc.5: hartslag en sync delen één horlogeverbinding, nu op echte apparaten bevestigd

Deze reparatiekandidaat laat live hartslag en sync één GATT-verbinding delen in plaats van twee. De maker doorliep de volledige acceptatielijst met de hand op echte apparaten — Fenix 8, Oura-ring en Android-telefoon — en alles slaagde, inclusief de gedeelde verbinding met live hartslag actief tijdens sync.

[Release notes](docs/releases/v2.0.0-rc.5.md)

## v2.0.0-rc.4: agenda en muziek op het horloge

Deze releasekandidaat repareert de twee onderdelen die in de acceptatieronde op echte apparaten niet werkten: de agenda op het horloge en de muziekbediening. Er komt geen nieuwe functie bij; de code staat nog steeds stil voor 2.0.

[Release notes](docs/releases/v2.0.0-rc.4.md)

## v2.0.0-rc.3: sync herstelt een vastgelopen horlogeverbinding

Soms loopt de berichtenuitwisseling met een Garmin-horloge vast terwijl de bluetoothverbinding zelf blijft leven; de fenix 8 staat daar om bekend. De sync las steeds door die vastgelopen verbinding en bleef daardoor foutmeldingen geven. Deze release verbreekt de gedeelde verbinding zodra het uitlezen van de bestandslijst vastloopt, waarna de meldingendienst hem automatisch opnieuw opbouwt.

[Release notes](docs/releases/v2.0.0-rc.3.md)

## v2.0.0-rc.2: een beschadigde back-up wordt netjes geweigerd

Deze release candidate repareert één fout die de nachtelijke fuzztest vond. Een back-up waarvan de kop geen tekst of getal maar een lijst bevat, gaf bij het terugzetten een interne fout in plaats van een duidelijke weigering. Dat is nu verholpen. Er komt geen nieuwe functie bij; de code blijft bevroren voor 2.0.

[Release notes](docs/releases/v2.0.0-rc.2.md)

## v2.0.0-rc.1: de code staat stil

Dit is de eerste release candidate voor 2.0: er komt geen nieuwe functie meer bij. De code staat stil; alleen bewijs, reparaties en de zeven poorten tellen nog. 2.0 is de som van alles vanaf v0.1.0 tot en met v1.71.0, met dezelfde app en dezelfde gegevens.

[Release notes](docs/releases/v2.0.0-rc.1.md)

## v1.71.0: nul waarschuwingen

De app en de core bouwen nu met `allWarningsAsErrors`: een nieuwe compilerwaarschuwing laat de build falen. Daarmee is de laatste voorwaarde van het fundament voor 2.0 weg die nog in onze eigen code zat. Je merkt er niets van: er is geen nieuwe functie en er verandert niets aan je gegevens.

[Release notes](docs/releases/v1.71.0.md)

## v1.70.0: een eigen sleutelkluis

De app bewaart je AI-, Garmin- en Oura-sleutels nu in een eigen kluis op de Android Keystore in plaats van in `EncryptedSharedPreferences`, dat Google heeft afgeschreven. De kluis is één versleuteld JSON-bestand in de gewone app-opslag; de sleutel om het te openen staat in de Android Keystore. Bij de eerste start na de update worden je bestaande sleutels één keer overgezet. Merk je daar niets …

[Release notes](docs/releases/v1.70.0.md)

## v1.69.0: statistieken van het horloge

Garmin Connect toont bij een activiteit meer cijfers dan de tegels bovenaan: de verstreken tijd met de pauzes erbij, de tijd in beweging, het snelste tempo of de topsnelheid, de daling en de temperatuur. Het horloge schrijft die in de samenvatting van het activiteitsbestand. Cercis las die samenvatting al, maar nam deze cijfers niet mee. Nu leest het ze, bewaart het ze en toont het ze op een …

[Release notes](docs/releases/v1.69.0.md)

## v1.68.0: ronden van het horloge

Garmin Connect toont bij een activiteit de ronden die je horloge vastlegde: elke keer dat je op de rondeknop drukte, elke automatische ronde (standaard elke kilometer) en elke stap van een training die je op het horloge volgde. Per ronde staan er de afstand, de tijd, het tempo, de hartslag en meer. Het horloge schrijft die ronden in het activiteitsbestand. Cercis las dat bestand al, maar sloeg de …

[Release notes](docs/releases/v1.68.0.md)

## v1.67.0: banen zwemmen

Garmin Connect toont bij een zwembadtraining elke baan die je horloge telde, in intervallen tussen twee pauzes: de slag, het aantal banen, de afstand, de tijd, de SWOLF en de rust. Het horloge schrijft die banen in het activiteitsbestand, in een eigen bericht, en de lengte van het bad in de samenvatting. Cercis las dat bestand al, maar sloeg beide over. Nu leest het ze, bewaart het ze en toont …

[Release notes](docs/releases/v1.67.0.md)

## v1.66.0: sets van een krachttraining

Garmin Connect toont bij een krachttraining elke set die je horloge telde: de oefening, de herhalingen, het gewicht, de tijd en de rust ertussen. Het horloge schrijft die sets in het activiteitsbestand, in een eigen bericht. Cercis las dat bestand al, maar sloeg dat bericht over. Nu leest het de sets, bewaart het ze en toont het ze op een kaart bij de activiteit (C8).

[Release notes](docs/releases/v1.66.0.md)

## v1.65.0: Training Effect, belasting en hoe zwaar het voelde

Garmin Connect toont bij elke activiteit wat je horloge uitrekende: het Training Effect, aeroob en anaeroob, van 0,0 tot 5,0, met een woord als *Verbeterend*, en de belasting van die activiteit. Beantwoordde je na afloop op het horloge hoe zwaar het was en hoe je je voelde, dan staat dat er ook bij. Het horloge schrijft dat allemaal in het sessiebericht van het activiteitsbestand. Cercis las dat …

[Release notes](docs/releases/v1.65.0.md)

## v1.64.0: maximale hartslag van het horloge

Garmin Connect kent de maximale hartslag die je horloge voor zijn zones gebruikt, omdat het horloge die in elk activiteitsbestand meeschrijft. Cercis rekende zijn zones uit een maximum dat je zelf instelde, of uit de hoogste hartslag in je activiteiten. Nu leest de synchronisatie ook wat het horloge in het bestand van een activiteit zet. Het tabblad *Zones* biedt dat maximum aan met één knop …

[Release notes](docs/releases/v1.64.0.md)

## v1.63.0: instellingen van de telefoon naar het horloge

Na de handdruk vertellen Garmin Connect en Gadgetbridge het horloge drie dingen:

[Release notes](docs/releases/v1.63.0.md)

## v1.62.0: tijd en tijdzone naar het horloge

Garmin Connect houdt de tijd van het horloge gelijk met de telefoon. Land je in een andere tijdzone, dan staat het horloge goed zodra de telefoon de nieuwe tijd heeft. Cercis gaf het horloge de tijd alleen als het horloge er zelf om vroeg. Nu vertelt de open verbinding het horloge dat de tijd veranderd is, in twee gevallen:

[Release notes](docs/releases/v1.62.0.md)

## v1.61.0: synchroniseren als het horloge erom vraagt

Garmin Connect heeft een activiteit binnen zodra je hem op het horloge opslaat. Dat werkt zo: het horloge laat de telefoon weten dat het iets nieuws heeft, en de telefoon haalt het meteen op. Cercis kreeg dat bericht ook (GFDI 5037, *synchronization*), maar bevestigde het alleen en wachtte daarna op de knop *Synchroniseren* of op de achtergrondsynchronisatie. Nu synchroniseert de app zelf als het …

[Release notes](docs/releases/v1.61.0.md)

## v1.60.0: Connect IQ-apps op het horloge

Garmin Connect laat onder je toestel zien welke Connect IQ-apps er op je horloge staan: wijzerplaten, apps, activiteiten, widgets, gegevensvelden en muziek. Cercis kon dat niet. Op het horlogescherm staat nu een kaart *Connect IQ-apps op het horloge*: druk op *Toon de apps* en de telefoon vraagt het horloge via Bluetooth welke apps erop staan, met hun versie en grootte, en hoeveel ruimte er nog …

[Release notes](docs/releases/v1.60.0.md)

## v1.59.0: horlogecontrole

De horlogefuncties van de laatste releases (meldingen, agenda, muziek, weer, zoek mijn telefoon en zoek mijn horloge, de live waarden, routes en trainingen via Bluetooth) zijn gebouwd en getest tegen een nagemaakt horloge. Of ze op een echte fenix 8 werken, stond tot nu toe alleen verspreid in het logboek, tussen honderden andere regels. Op het horlogescherm staat nu een kaart *Horlogecontrole* …

[Release notes](docs/releases/v1.59.0.md)

## v1.58.0: meer live waarden

Garmin Connect laat naast de stappen ook de calorieën, de verdiepingen, de Body Battery en de ademhaling meelopen; Cercis kreeg die tot nu toe alleen mee met de synchronisatie, uren later. Op de horlogekaart staat nu onder *Live stappen* een tweede schakelaar, *Meer live waarden*. Staat hij aan en is het horloge verbonden, dan laat de app per waarde één regel zien, met het tijdstip waarop de …

[Release notes](docs/releases/v1.58.0.md)

## v1.57.0: live stappen

Garmin Connect laat de stappenteller meelopen terwijl je loopt; Cercis kreeg de stappen tot nu toe alleen mee met de synchronisatie, uren later. Nu staat er op de horlogekaart een schakelaar *Live stappen*. Staat hij aan en is het horloge verbonden, dan laat de app onder de schakelaar zien hoeveel stappen het horloge vandaag telde, van welk doel, en hoe laat de telefoon het hoorde. Het horloge …

[Release notes](docs/releases/v1.57.0.md)

## v1.56.0: een plek voor het weer

Het weer op je horloge (v1.51.0) werkt zolang het horloge zelf zegt voor welke plek het weer wil. Een horloge dat geen positie heeft bepaald, bijvoorbeeld net aangezet of binnen, vraagt soms zonder plek, en dan stuurde de telefoon niets: de weerwidget bleef leeg. Nu kun je een plek kiezen die de telefoon in dat geval gebruikt. Onder *Weer op het horloge* zoek je een plaats op naam, tik je er een …

[Release notes](docs/releases/v1.56.0.md)

## v1.55.0: trainingen naar het horloge, zonder kabel

De geplande lopen van de komende 7 dagen en de trainingen die je zelf in de app maakte gaan nu ook over Bluetooth naar het horloge, als dezelfde trainingsbestanden die al via USB gingen (v0.26.0). Het is de tweede reis over de weg die v1.54.0 aanlegde voor routes: één verbinding, bestand na bestand, met één voortgangsbalk. Gebouwd op de uploadmotor van v1.54.0 en getest tegen een nagemaakt …

[Release notes](docs/releases/v1.55.0.md)

## v1.54.0: routes naar het horloge, zonder kabel

Een GPX-route (van een routeplanner of een wedstrijdsite) of de route van een eigen activiteit gaat nu ook over Bluetooth als parcours naar het horloge. Tot nu toe kon dat alleen met een USB-kabel (v1.39.0) of als bestand om zelf te kopiëren. Dit is de eerste keer dat de app *een bestand naar* het horloge stuurt in plaats van er een te lezen: het bestandsverkeer werkte tot nu toe maar één kant …

[Release notes](docs/releases/v1.54.0.md)

## v1.53.0: zoek mijn horloge

Op de Watch-kaart staat een knop *Zoek mijn horloge*. Tik erop en het horloge gaat bellen en trillen, tot je op een knop van het horloge drukt, op dezelfde knop in de app tikt (die wordt dan *Stop met zoeken*), of er een minuut voorbij is. Het is de andere kant van *Zoek mijn telefoon* (v1.33.0), en iets wat de Garmin Connect-app ook kan. Dit is gebouwd uit Gadgetbridges berichtopbouw en getest …

[Release notes](docs/releases/v1.53.0.md)

## v1.52.0: de naam van de muziekspeler op het horloge, en een lijst naast Garmin Connect

Het muziekscherm van je horloge laat naast titel, artiest en album nu ook zien welke app het afspeelt (*Spotify*, *YouTube Music*, *Poweramp*). Verder staat er een nieuw document, `docs/CONNECT-PARITY.md`: alles wat de Garmin Connect-app op een gekoppeld horloge doet, naast wat Cercis ervan doet, met per regel of het nog gebouwd moet worden. Dit is gebouwd uit Gadgetbridges berichtopbouw en …

[Release notes](docs/releases/v1.52.0.md)

## v1.51.0: weer op het horloge

De weerwidget van je horloge krijgt weer van de telefoon. Het horloge noemt zelf de plek waar het weer voor wil, de telefoon zoekt die plek (op een kilometer afgerond) op bij Open-Meteo, zonder account of sleutel, en stuurt het antwoord terug in de vorm waarin het horloge erom vroeg. Standaard uit: je zet het aan onder *Watch → Weer op het horloge*. Dit is gebouwd uit Gadgetbridges protocol en …

[Release notes](docs/releases/v1.51.0.md)

## v1.50.0: reproduceerbare build

Dezelfde broncode geeft nu aantoonbaar **dezelfde APK**, op de handtekening na (H8). Twee keer bouwen, de tweede keer in een andere map en zonder de bouwcache, gaf 428 van de 428 bestanden in de APK byte voor byte gelijk. Elke nacht controleert de nachtwacht dat opnieuw. Dat is de voorwaarde om ooit in F-Droid te komen (I3), en het laat iedereen nagaan dat de APK op GitHub echt uit deze code …

[Release notes](docs/releases/v1.50.0.md)

## v1.49.0: tests die bijten, en een plattegrond van de app

Twee dingen voor wie aan de code werkt; de app zelf is op het versienummer na dezelfde als v1.48.0.

[Release notes](docs/releases/v1.49.0.md)

## v1.48.0: nachtwacht

Deze versie verandert niets aan de app zelf, wel aan hoe het project op zichzelf let. Elke nacht draait een **nieuwe workflow** (*Nightly*) die de fuzz-tests met een nieuwe seed en tien keer zoveel gevallen laat lopen (A7), en die per workflow zegt of `main` **drie keer groen** is (A11) en of er runs pas na een herkansing groen werden (A12). Wiebelende tests hebben voortaan een **register** …

[Release notes](docs/releases/v1.48.0.md)

## v1.47.0: meer dan één horloge

Wie een sporthorloge en een horloge voor elke dag heeft, moest tot nu toe bij elke wissel het oude horloge vergeten en het nieuwe opnieuw zoeken. Nu **onthoudt Cercis de horloges die je eerder synchroniseerde**, en wissel je met één tik (B11). Er is telkens één **huidig horloge**: dat synchroniseert, krijgt je meldingen, agenda en muziek, en toont zijn batterij op Home. Er is geen schemawijziging …

[Release notes](docs/releases/v1.47.0.md)

## v1.46.0: slaapregelmaat

De kaart *Slaapritme* op Home keek tot nu toe alleen naar hoe **lang** je nachten waren, omdat de app niet bewaarde **wanneer** je sliep. Nu wel: een nacht onthoudt wanneer hij begon en eindigde, en de kaart toont daarnaast je **slaapregelmaat** (D3): de Sleep Regularity Index, met je gewone bedtijd en opstaantijd. De database krijgt daarvoor **schema 10**. Er gaat niets het netwerk op.

[Release notes](docs/releases/v1.46.0.md)

## v1.45.0: muziekbediening op het horloge

Je Garmin heeft een muziekscherm met knoppen voor spelen, volgende en volume. Tot nu toe zei Cercis het horloge dat de telefoon dat niet kon. Nu **bedienen die knoppen de muziek op je telefoon**, en ziet het horloge **wat er speelt** (B6). Zet op het tabblad *Horloge*, kaart *Bluetooth*, de schakelaar *Muziekbediening op het horloge* aan. Standaard staat het uit. Er is geen schemawijziging en er …

[Release notes](docs/releases/v1.45.0.md)

## v1.44.0: meedoen is makkelijker

Deze versie verandert niets aan wat de app doet. Ze maakt het makkelijker om mee te helpen en om een probleem zo te melden dat het opgelost kan worden (L3, L4, I7). Er is geen schemawijziging en er gaat niets het netwerk op.

[Release notes](docs/releases/v1.44.0.md)

## v1.43.0: hartslag naar Health Connect

Cercis stuurde je activiteiten al naar Health Connect als training, met afstand en calorieën. Nu gaat ook **de hartslag van elke activiteit** mee, als je dat toestaat (D7). Andere apps die Health Connect lezen (Google Fit, Samsung Health, een app van je zorgverzekeraar) zien dan je hartslag tijdens die training. Het is optioneel: zonder die toestemming blijft alles zoals het was. Er is geen …

[Release notes](docs/releases/v1.43.0.md)

## v1.42.0: agenda op het horloge

Je Garmin vraagt de telefoon steeds om de agenda, en kreeg tot nu toe altijd "geen afspraken". Nu kun je hem **je echte afspraken van vandaag en morgen** geven (B4). Zet op het tabblad *Horloge*, kaart *Bluetooth*, de schakelaar *Agenda op het horloge* aan; Android vraagt eerst of Cercis je agenda mag lezen. Standaard staat het uit. Er is geen schemawijziging en er gaat niets het netwerk op.

[Release notes](docs/releases/v1.42.0.md)

## v1.41.0: bloeddruk

Op het tabblad Gezondheid staat nu een kaart **Bloeddruk** (D5). **Typ een meting** (boven, onder en eventueel je pols) of laat **Health Connect de metingen van je bloeddrukmeter** brengen. De kaart toont je laatste meting met haar **categorie**, het **gemiddelde van de laatste 30 dagen** en **ochtend en avond apart**, zoals thuismeetadvies vraagt. De database krijgt daarvoor **schema 9**, met …

[Release notes](docs/releases/v1.41.0.md)

## v1.40.0: waarom zegt de app dit?

Onder elke grafiek staat nu **Waarom zegt de app dit?** (F3). Tik erop en de app legt uit hoe ze tot haar oordeel komt: **waar het getal vandaan komt**, **welke grenzen** *in een goed bereik*, *redelijk* en *let hier op* scheiden, naast **je eigen gemiddelde**, **uit welke dagen** het komt en **wat de trend vergelijkt**. Geen zwarte doos meer: elk oordeel is na te rekenen. Er is geen …

[Release notes](docs/releases/v1.40.0.md)

## v1.39.0: routes naar het horloge

Een route die je ergens anders vond, in een routeplanner, op een wedstrijdsite of van een vriend, kun je nu **als parcours naar je horloge sturen** (B8). Kies op het tabblad *Plan* een GPX-bestand, zeg voor welke sport het is en tik op *Naar het horloge (USB)*, of sla het op als FIT-bestand om zelf te kopiëren. Ook **een eigen activiteit met GPS** kan als parcours naar het horloge: handig om een …

[Release notes](docs/releases/v1.39.0.md)

## v1.38.0: de server als kant-en-klaar Docker-image, ook voor een Raspberry Pi

Wie de OpenConnect-server zelf host, hoeft hem niet meer te bouwen: **bij elke release staat de server als Docker-image voor `amd64` en voor `arm64`** (een Raspberry Pi 4 of 5 met een 64-bit systeem), met een checksum (J5). Elke pull-request bouwt en start het image nu ook op een arm64-machine, zodat een pakket zonder arm64-versie meteen opvalt en niet pas op de releasedag. In de app verandert …

[Release notes](docs/releases/v1.38.0.md)

## v1.37.0: racedag: een raceweek met tempoband, je uitslag, en een afbouw die vrij blijft

Heb je een **racedoel** gezet (tab Plan, kaart *Racedoel*), dan staat er vanaf zeven dagen ervoor een kaart **Raceweek** bovenaan: hoeveel dagen nog, je doeltijd met tempo en halverwegetijd, en een **tempoband** die zegt wanneer je elke kilometer passeert op een gelijkmatig tempo (C9). Na de race zoekt de app **de loop op racedag** en zet hem naast je doel. En **het schema dat meedenkt schuift …

[Release notes](docs/releases/v1.37.0.md)

## v1.36.0: de widget in elke stijl, ook Retro en LCD

De widget op je beginscherm **volgt nu de look van de app** (G8). Kies je in *Uiterlijk* de **pixelletters**, dan staat de widget ook in pixelletters en staat je readiness er als **arcadescore: `072`**. Kies je de stijl **Retro**, dan krijgt de widget een **vierkant kader in de accentkleur** rond het scherm, zoals de kaarten in de app. Samen met het **LCD-palet** (v1.15.0) is de widget een klein …

[Release notes](docs/releases/v1.36.0.md)

## v1.35.0: een prullenbak voor verwijderde activiteiten

Per ongeluk de verkeerde training verwijderd? Vanaf nu gaat een verwijderde activiteit **30 dagen naar de prullenbak** onderaan de tab Activiteiten, en zet je haar met één tik terug: **spoor, naam, sport en notitie zoals ze waren** (E4). Zolang ze in de prullenbak staat, **haalt geen synchronisatie of import haar terug** als "nieuwe" activiteit. Na 30 dagen is ze echt weg. De database gaat naar …

[Release notes](docs/releases/v1.35.0.md)

## v1.34.0: een activiteit achteraf aanpassen

Heette je loop "Running" en was het eigenlijk een trailrun met Sam? Open de activiteit, tik op **Naam, sport of notitie aanpassen** en verander de **naam**, de **sport** en schrijf er een **notitie** bij (E5). Wat het horloge of de dienst opnam blijft zoals het was: de bron, de tijden, de afstand, de hartslag en de route. De bron staat voortaan zichtbaar bovenaan. Er is geen schemawijziging en er …

[Release notes](docs/releases/v1.34.0.md)

## v1.33.0: zoek mijn telefoon vanaf je Garmin

Telefoon kwijt in de bank? Kies **Find my phone** in het bedieningsmenu van je horloge en de telefoon **speelt zijn alarmgeluid, ook op stil en op trillen** (B5). Hij stopt zodra je op *Stop* tikt, het horloge stopt met zoeken, of na twee minuten. Het horloge vroeg hier al om sinds de Bluetooth-sync, maar de app zei alleen "begrepen" en deed niets. Er is geen schemawijziging en er gaat niets het …

[Release notes](docs/releases/v1.33.0.md)

## v1.32.0: herkomst: een stuklijst bij elke release, vastgepinde Actions en een test die elk netwerkpad kent

Een release voor wie wil weten **waar de app van gemaakt is en waar hij mee praat**. Elke release krijgt een **stuklijst** (H7): een bestand dat elke bibliotheek in de APK en elk pakket van de server noemt, met versie, zodat iedereen een release tegen een kwetsbaarhedendatabank kan houden zonder iets te bouwen. **Elke GitHub Action is vastgepind op een commit** (H6), want de release-job heeft de …

[Release notes](docs/releases/v1.32.0.md)

## v1.31.0: thuisbasis: je telefoon schrijft naar je eigen server, en een webhook bij een nieuwe activiteit

Twee stukken die bij elkaar horen. **De app kan naar je eigen OpenConnect-server schrijven** (J3): na elke synchronisatie gaan je activiteiten met hun routes, je dagen en je nachten naar een server die jij host, alleen over HTTPS, met een token. En **de server kan een ander systeem laten weten dat er een nieuwe activiteit is** (K4), bijvoorbeeld Home Assistant of n8n. Beide staan uit tot je ze …

[Release notes](docs/releases/v1.31.0.md)

## v1.30.0: koppelbaar: Tasker en Home Assistant, een hele export op de server, en Python 3.14

Spoor K (open en koppelbaar) en spoor J (de server) krijgen er drie bij. **Tasker en Home Assistant** kunnen een korte samenvatting van je dag lezen als jij dat aanzet (K3). Op de server leest **`openconnect import export.zip`** een hele Garmin- of Strava-export met precies de regels van de app (J2). En de server wordt nu ook op **Python 3.14** getest (J4). Er is geen schemawijziging.

[Release notes](docs/releases/v1.30.0.md)

## v1.29.0: geschiedenis heel: dubbele trainingen samenvoegen en een vergeten stop eraf knippen

Spoor E (je geschiedenis is van jou) krijgt E3 en E6. Wie een horloge, een Garmin-account, een ring en een archief-import naast elkaar gebruikt, heeft vroeg of laat dezelfde training twee keer. En iedereen is weleens vergeten op stop te drukken. Deze release laat zien wat dubbel lijkt, voegt het samen als jij dat wilt, en knipt een doorgelopen opname bij. Alles kan ongedaan worden gemaakt, en er …

[Release notes](docs/releases/v1.29.0.md)

## v1.28.0: de coach zegt hoeveel tokens een antwoord kostte, en het nieuwste Claude-model staat vooraan

Eerlijke coach, deel 2. Na v1.22.0 (zien wat er naar de AI gaat) laat de coach nu ook zien **wat een antwoord kostte** (F5): hoeveel tokens erin gingen en hoeveel eruit kwamen, onder elk antwoord en opgeteld voor het hele gesprek. Er staat **nooit een prijs** bij: de prijs verschilt per model en per account en verandert, en een bedrag dat niet klopt is erger dan geen bedrag. En in Instellingen …

[Release notes](docs/releases/v1.28.0.md)

## v1.27.0: de heatmap als blokjeskaart in Retro, en Obtainium in één tik

Twee kleine dingen in één release. In de stijl **Retro** is de heatmap van al je routes nu een **blokjeskaart** (G7), en de installatiegids heeft een **link die Obtainium opent met de repository al ingevuld** (I6). Er is geen schemawijziging en er gaat niets het netwerk op; de heatmap kent nog steeds geen achtergrondkaart, dus geen kaartaanbieder ziet waar je loopt.

[Release notes](docs/releases/v1.27.0.md)

## v1.26.0: ziek of geblesseerd pauzeert het schema in plaats van je te straffen

Een week waarin je ziek was is geen gemiste week. Het dagboek kent nu naast *Ziek* ook **Geblesseerd** (D4), en die twee dagen doen iets: het trainingsplan **telt een week met drie of meer van zulke dagen niet meer mee tegen je** (geen voorstel om het schema te verschuiven, de coach zonder AI zwijgt erover) en het advies voor vandaag is **rust**, hoe goed je cijfers ook zijn. Er is geen …

[Release notes](docs/releases/v1.26.0.md)

## v1.25.0: een back-up met wachtwoord

Spoor H (privacy en veiligheid) krijgt zijn eerste echte stuk eigen versleuteling: **een back-up die alleen met een wachtwoord te openen is** (H4). Je gegevens staan dan versleuteld in het bestand dat je op een USB-stick, in een cloudmap of in een e-mail bewaart. Er is geen schemawijziging en er gaat niets het netwerk op; het wachtwoord wordt nergens opgeslagen.

[Release notes](docs/releases/v1.25.0.md)

## v1.24.0: een nieuw record en een gehaald weekdoel krijgen hun eigen felicitatie, en het plan vraagt "CONTINUE?"

Retro, deel 5. De level-up-melding van v1.16.0 kende alleen een nieuwe trofee en een nieuw level. Nu feliciteert de app ook bij **een nieuw persoonlijk record** en bij **een weekdoel dat je net gehaald hebt** (G4). En in de stijl Retro stelt het plan het voorstel na een gemiste week voor als een arcadekast: **CONTINUE?** (G6). Er is geen schemawijziging, er gaat niets het netwerk op, en de …

[Release notes](docs/releases/v1.24.0.md)

## v1.23.0: open formaat: al je gegevens als leesbare tekst, en je plan in je agenda

Spoor K (open en koppelbaar) krijgt zijn eerste twee onderdelen. **Al je gegevens als gewone, beschreven JSON** (K1): je kunt ze lezen zonder deze app, met een teksteditor, `jq` of een paar regels Python, en de app leest het bestand ook weer in. En **je trainingsplan als agendabestand** (K2): elke geplande training als dag-evenement in elke agenda-app. Er is geen schemawijziging en er gaat niets …

[Release notes](docs/releases/v1.23.0.md)

## v1.22.0: eerlijke coach: een coach zonder AI, en zien wat er naar de AI gaat

Spoor F (coach en AI) krijgt twee onderdelen, allebei over eerlijkheid. De Coach-tab werkt nu **ook zonder AI-sleutel** (F1): een terugblik en advies voor vandaag uit vaste regels over je eigen cijfers, elke zin met zijn bron eronder. En met een sleutel kun je **vóór je een vraag stelt de exacte tekst zien die naar Claude of Gemini gaat** (F2). Er is geen schemawijziging en er gaat niets extra …

[Release notes](docs/releases/v1.22.0.md)

## v1.21.0: gezondheid door de jaren: jaar op jaar, je eigen HRV-band, ademhaling en bloedzuurstof

Spoor D (gezondheid) krijgt drie onderdelen op de tab Gezondheid: je **stappen, slaap en rusthartslag jaar op jaar** (D1), je **HRV tegenover je eigen normale band** (D2) en je **ademhaling en bloedzuurstof als trend** met een eerlijke "te weinig metingen"-regel (D6). Alles wordt op de telefoon uitgerekend uit de dagen die al in de app staan; er is geen schemawijziging en er gaat niets het …

[Release notes](docs/releases/v1.21.0.md)

## v1.20.0: drempel: drempel-hartslag, tempozones, trainingstempo's en trainingsstatus

Spoor C (training en analyse) krijgt drie onderdelen: een **drempel-hartslag** uit je eigen beste 20 minuten (C3), **tempozones en trainingstempo's** naast de hartslagzones (C4) en een **trainingsstatus** die zegt wat je laatste weken voor je gedaan hebben (C5). Alles wordt op de telefoon uitgerekend uit je eigen activiteiten; er is geen schemawijziging en er gaat niets het netwerk op.

[Release notes](docs/releases/v1.20.0.md)

## v1.19.0: looptechniek: tempo op vlak, cadans, paslengte, intervallen en splits op dezelfde route

Spoor C (training en analyse) krijgt vier onderdelen in één release: **grade-adjusted pace** (C1), **cadans en paslengte** (C6), **intervallen herkennen** zonder dat het horloge rondes opsloeg (C2) en **je kilometers naast je beste of je vorige run op dezelfde route** (C10). Alles wordt op de telefoon uitgerekend uit het spoor van de activiteit; er is geen schemawijziging en er gaat niets het …

[Release notes](docs/releases/v1.19.0.md)

## v1.18.0: retro, deel 4: pixel-trofeeën, en "Op deze dag"

Het vierde deel van het retro-pakket (spoor G, onderdeel G1) en een kleine terugblik op de voorpagina (spoor E, onderdeel E7): elke trofee is nu een **pixelmunt** met een eigen plaatje, en op Home staat wat je **op deze datum in eerdere jaren** deed.

[Release notes](docs/releases/v1.18.0.md)

## v1.17.0: retro, deel 3: de eregalerij (en je workouts in de back-up)

Het derde deel van het retro-pakket (spoor G, onderdeel G9): een **eregalerij** op de tab Trofeeën, met per afstand je vijf snelste runs en drie letters die je zelf kiest, zoals de tabel op een arcadekast tussen twee spelletjes door. En een fout die bij het bouwen boven kwam: **de back-up bewaarde je zelfgemaakte workouts niet.**

[Release notes](docs/releases/v1.17.0.md)

## v1.16.0: retro, deel 2: level-up

Het tweede deel van het retro-pakket (spoor G, onderdeel G4). Speelt nieuwe data een trofee of een nieuw level vrij, dan zegt de app dat meteen, zoals een oud spel dat doet: *Trofee vrijgespeeld: 5K-baas* of *Level up! Je bent nu level 3*. Staan de 8-bit-geluidjes uit v1.15.0 aan, dan hoort er een eigen deuntje bij. Standaard uit, eigen ontwerp, geen enkel bestand erbij.

[Release notes](docs/releases/v1.16.0.md)

## v1.15.0: retro, deel 1: LCD-groen, scanlijnen en 8-bit-deuntjes

Het eerste deel van het retro-pakket uit de nieuwe roadmap (spoor G). Drie dingen die je zelf aanzet: een kleurenthema in vier tinten groen zoals een oud handheld-scherm, scanlijnen van een beeldbuis over de stijl Retro, en een kort 8-bit-deuntje als een sync iets nieuws binnenhaalt. Alles is eigen ontwerp, staat standaard uit en voegt geen enkel beeld- of geluidsbestand toe aan de APK.

[Release notes](docs/releases/v1.15.0.md)

## v1.14.0: schoon fundament, een half zo grote APK en een nieuwe roadmap

De tweede release van de grote opruimronde (na v1.13.13). Er komt geen nieuwe functie bij; dit is onderhoud dat je wel merkt: de download is **half zo groot**, de tests zijn stabieler, fouten worden eerder gevangen en de code is beter te onderhouden. Daarnaast is de roadmap opnieuw geschreven: twaalf sporen met genummerde onderdelen, een ladder naar 2.0 en een richting voor 3.0.

[Release notes](docs/releases/v1.14.0.md)

## v1.13.13: bevestigd op de Fenix 8, en zeven fouten uit de fuzz-tests

Stefan meldde op 2026-11-28 dat Cercis op zijn fenix 8 en zijn eigen telefoon "allemaal heel goed" werkt: Bluetooth-sync, de horlogebatterij, meldingen op het horloge en de live hartslag uit de eigen Garmin-dienst. Dat staat nu in de app en in de documentatie als getest op echte hardware. Daarnaast zijn alle bestandslezers van app en server met duizenden beschadigde bestanden bestookt; dat vond …

[Release notes](docs/releases/v1.13.13.md)

## v1.13.12: Terugblik, je hele geschiedenis naast elkaar

Onder **Inzichten → Terugblik** zie je nu dit jaar tegenover vorig jaar, elke maand van elk jaar in één raster, elk jaar op zich en de records die onderweg zijn gebroken. Het is gemaakt voor wie jaren aan Garmin- of Strava-geschiedenis heeft binnengehaald (v1.3.0 en v1.4.0): dat verleden kon je wel importeren, maar er was nergens een plek om het terug te kijken.

[Release notes](docs/releases/v1.13.12.md)

## v1.13.11: hartslag op de Oura-tab

De Oura-tab toont nu een eigen hartslagkaart met het gemiddelde en de laagste hartslag van de laatste nacht. Oura meet tijdens de slaap; de API geeft geen live hartslag, en dat zegt de kaart er ook bij.

[Release notes](docs/releases/v1.13.11.md)

## v1.13.10: Oura ververst bij openen

De Oura-tab synchroniseert nu vanzelf wanneer je hem opent en de laatste sync te oud is. Je hoeft niet meer eerst op **Sync now** te tikken; de knop blijft er voor een directe sync.

[Release notes](docs/releases/v1.13.10.md)

## v1.13.9: live hartslag start vanzelf

De live hartslag start nu automatisch wanneer je Cercis opent. De app onthoudt de laatste sensor; is er geen, dan zoekt hij een horloge of band. De opname blijft lopen als je van tab wisselt. Zo hoef je niets meer aan te tikken; stoppen kan via de kaart of de melding.

[Release notes](docs/releases/v1.13.9.md)

## v1.13.8: live hartslag op de voorpagina

De live hartslag heeft nu een eigen kaart op de voorpagina. Je start, kiest en stopt dezelfde opname als op Watch, en ziet de bpm, bron, min/avg/max en duur zonder eerst naar Watch te gaan. De kaart staat standaard aan en is in te stellen onder Instellingen → Weergave → Voorpagina.

[Release notes](docs/releases/v1.13.8.md)

## v1.13.7: live hartslag start nu echt

De live-hartslagbron uit v1.13.6 werd op een echte Fenix 8 niet zichtbaar. De app vroeg Garmins real-time hartslagdienst (Multi-Link-service 6) al tijdens de eerste handshake aan, voordat het horloge zijn configuratie had gestuurd. Een Fenix 8 negeert die vroege aanvraag, waardoor de Watch-kaart wel de watch kon tonen maar nooit een hartslag ontving.

[Release notes](docs/releases/v1.13.7.md)

## v1.13.6: live hartslag via je Garmin-horloge

De Watch-kaart kan je hartslag nu ook rechtstreeks uit een Garmin-horloge lezen, over de eigen Bluetoothverbinding. Je hoeft daarvoor **Broadcast Heart Rate** op het horloge niet meer aan te zetten. Gericht op de **Garmin Fenix 8 51mm**, maar de route werkt voor Garmins die dezelfde real-time service hebben.

[Release notes](docs/releases/v1.13.6.md)

## v1.13.5: de horlogebatterij blijft niet meer hangen

De batterijkaart van het horloge bleef op een oude waarde staan wanneer de watch een nieuwe lading zelf doorgaf, of wanneer een sync via een al openstaande Bluetooth-verbinding liep. Deze release neemt die twee routes mee. Gericht op de **Garmin Fenix 8 51mm**, maar de fix geldt voor elke Garmin die zijn lading via hetzelfde protocol meldt.

[Release notes](docs/releases/v1.13.5.md)

## v1.13.4: rustige ringen en een batterij die meteen bijwerkt

De vier scores op **Gezondheid** hebben nu dezelfde rustige ring in plaats van een horizontale balk. Daarnaast blijft de lading van je horloge niet meer een sync achter: zodra het horloge antwoordt, leest de batterijkaart het nieuwe cijfer.

[Release notes](docs/releases/v1.13.4.md)

## v1.13.3: Compose 1.13 en schermtests die niet meer vastlopen

Deze release zet de bibliotheek waarmee de app zijn schermen tekent (Jetpack Compose) van 1.11 naar 1.13, de update die Dependabot in #92 voorstelde. Aan wat je ziet en doet, is niets bewust veranderd. Daarnaast is gevonden waarom de schermtests met Compose 1.13 bij elke run op andere plekken vastliepen: het lag aan de testopstelling, niet aan de app. De tests gebruiken nu de nieuwe …

[Release notes](docs/releases/v1.13.3.md)

## v1.13.2: de release-controles weer streng

Deze release verandert **niets aan wat de app doet**; de APK is dezelfde app als v1.13.1 met een nieuw versienummer. Wat verandert is het vangnet eromheen: de emulator-rooktest houdt een release weer tegen als hij faalt, de APK heeft een budget met ruimte (13 MiB, in plaats van 20 KB onder de oude grens) dat bij elke wijziging wordt gecontroleerd, en de release notes van vier eerdere versies …

[Release notes](docs/releases/v1.13.2.md)

## v1.13.1: voortaan Cercis

Vanaf deze release heet de app **Cercis**, niet meer OpenConnect. De oude naam botste met de bekende OpenConnect-VPN-client, waardoor zoeken in een winkel de verkeerde app kan opleveren. Alleen de weergavenaam verandert. De pakketnaam `nl.tufein.openconnect`, de repository, de APK-namen en de updater blijven; v1.13.0 werkt gewoon bij.

[Release notes](docs/releases/v1.13.1.md)

## v1.13.0: twee kanalen, één app

Deze GitHub-release splitst de Android-app in twee kanalen uit één codebase. De **GitHub-versie** (`github`) houdt de in-app-updater, de installatietoestemming en de FileProvider; de **winkelversie** (`store`) laat die drie weg en verbergt de updater. De winkelversie is gebouwd en getest, maar **niet gepubliceerd**: Google Play en F-Droid blijven geblokkeerd. Verder gaat targetSdk naar 36.

[Release notes](docs/releases/v1.13.0.md)

## v1.12.0: wat je telefoon verlaat

Deze release maakt privacy concreet: **Instellingen → Over en licenties → Wat je telefoon verlaat** opent een index met twaalf onderwerpen. Elk onderwerp heeft een eigen pagina met wat er wel weggaat, wat er terugkomt, wat nooit meegaat, waar het bewaard blijft, wanneer het gebeurt en welke toestemming je ervoor geeft. De pagina is opgebouwd uit dezelfde `PrivacyRegister` als de statische …

[Release notes](docs/releases/v1.12.0.md)

## v1.11.0: Duits, Frans en een voorblad dat met de dag meegaat

De app heeft nu vier talen. Kies in **Instellingen → Taal** voor *Taal van telefoon*, Engels, Nederlands, Duits of Frans; de keuze geldt voor de hele app, de widget en de meldingen. De rapporten en de coach blijven voorlopig Engels of Nederlands, en de app zegt dat er eerlijk bij. Op een Duitse of Franse telefoon opent de app na deze update meteen in die taal.

[Release notes](docs/releases/v1.11.0.md)

## v1.10.0: een schema dat meedenkt

Je schema houdt nu rekening met een gemiste week: de app toont één rustig voorstel om het sessiepatroon naar een latere trainingsweek te verplaatsen. Jij kiest **Toepassen** of **Niet nu**; beide keuzes blijven bewaard, en de coach mag dat voorstel bespreken maar verandert nooit iets zelf.

[Release notes](docs/releases/v1.10.0.md)

## v1.9.3: het jaar in twaalf maanden

Het Insights-tabblad heeft er een **Jaaroverzicht**-tab bij: twaalf maanden stappen, slaap, rusthartslag en trainingen naast elkaar, met dezelfde eerlijke "geen data"-regels. Onder de motorkap staat de app nu op Gradle 9.6, AGP 9.5 en compileSdk 37, met Kotlin 2.4 als ingebouwde taal.

[Release notes](docs/releases/v1.9.3.md)

## v1.9.2: rustige lijnen, zes tinten en een voorblad van jou

De onderbalk tekent geen pixels meer maar rustige lijnen, de thema's zijn teruggebracht tot zes tinten rond het Olijfgroen, en het voorblad stel je zelf samen: welke meetkaart onder de batterij staat en welke kaarten je ziet. Ook de launcher-iconen zijn opnieuw getekend.

[Release notes](docs/releases/v1.9.2.md)

## v1.9.1: je eigen kleuren, ringen en licht

De editorial-look is nu aan te passen: heldere signaalkleuren in plaats van de zachte tinten, dikkere ringen als je die wilt, en een voorbladfoto die met het uur meegaat of op één licht blijft staan. De keuze geldt meteen overal in de app.

[Release notes](docs/releases/v1.9.1.md)

## v1.9.0: het voorblad als een rustige pagina

De app opent nu in de **editorial**-stijl: een rustige pagina met een foto bovenaan, grote ronde kaarten, Instrument Serif als titelletters en de nieuwe **Olive**-kleuren. De sportieve Sleek-stijl, Retro en Classic blijven, en een look die je al koos blijft staan.

[Release notes](docs/releases/v1.9.0.md)

## v1.8.3: de banden eruit, het horloge bij

De WHOOP-band en de Hume Band zijn uit de app, en het horloge krijgt kort na het verbinden een tweede batterijvraag zodat de kaart niet een procent achterloopt. Wat je eerder van die banden opsloeg, blijft leesbaar.

[Release notes](docs/releases/v1.8.3.md)

## v1.8.2: elke sectie inklapbaar, en de ring zegt waarom

De ringbatterij bleef soms leeg zonder uitleg, en de app was op elk tabblad een lange lijst geworden. Nu zegt de batterijkaart het als Oura de lading niet deelt, met een nieuwe login, en elke sectie klapt in onder zijn titel. De drie knoppen onderaan het voorblad zijn weg.

[Release notes](docs/releases/v1.8.2.md)

## v1.8.1: de lading van je horloge en je ring op het voorblad

De batterijkaart van het horloge en de Oura Ring stond alleen op het Watch-tabblad. Hij staat nu ook bovenaan het voorblad, zodat je ziet of een van je devices bijna leeg is voordat je gaat trainen.

[Release notes](docs/releases/v1.8.1.md)

## v1.8.0: de lading van je horloge en je ring, en work-outs op afstand

Twee dingen die in de dagelijkse ronde ontbraken: je kon niet zien hoe vol je horloge of je ring was, en de work-outbouwer telde alleen minuten. Allebei is dat nu anders.

[Release notes](docs/releases/v1.8.0.md)

## v1.7.0: een widget in drie maten

De widget op je startscherm groeit nu mee met de ruimte die je hem geeft: klein toont readiness en stappen, de gewone kaart voegt je weekdoel toe en een grote kaart ook de slaap van vannacht en je rusthartslag. Je sleept hem groter of kleiner en hij tekent zichzelf opnieuw.

[Release notes](docs/releases/v1.7.0.md)

## v1.6.0: je eigen work-out bouwen

Op het Plan-tab staat nu een kaart **Je eigen work-outs**: geef een training een naam, kies hoeveel herhalingen, hoe lang snel en rust, en hoeveel warming-up en cooldown — de app maakt er een FIT-work-out van die met dezelfde knop naar je horloge gaat.

[Release notes](docs/releases/v1.6.0.md)

## v1.5.0: zelf een training toevoegen

Wat geen horloge, ring of band heeft vastgelegd, kun je nu zelf invoeren: op Activities opent *Toevoegen* een kort formulier met sport, datum, minuten, kilometers en gemiddelde hartslag. Het resultaat is een gewone activiteit in je eigen lijst, met bron `manual`, en het gaat mee in de back-up.

[Release notes](docs/releases/v1.5.0.md)

## v1.4.0: namen uit je export

Een geïmporteerde activiteit heet niet meer "Running 2026-05-02": de naam die je in Strava of Garmin Connect gaf, komt mee uit het archief. En van de bestanden die deze versie nog niet kan lezen schrijft het rapport op hoe ze eruitzien (alleen sleutelnamen), zodat een echte Garmin-export kan laten zien wat er in de dagbestanden staat. Tweede stap van het thema **je geschiedenis is van jou**.

[Release notes](docs/releases/v1.4.0.md)

## v1.3.0: de verhuisdoos

Eén importknop die een heel archief aankan: de export van Garmin Connect, het archief van Strava of OpenConnect's eigen *Alles exporteren* gaat er in één keer in, zonder uitpakken. Dit is het begin van een nieuw thema, **je geschiedenis is van jou** (roadmap, paragraaf 4b): eerst binnenhalen (v1.3.0 en v1.4.0), daarna terugkijken en vrij gebruiken.

[Release notes](docs/releases/v1.3.0.md)

## v1.2.0: de app haalt het zelf op

Health Connect is nu ook een bron die de app zelf bijhoudt: één schakelaar laat ontbrekende dagen, nachten en gewichten op de achtergrond aanvullen, en gewicht landt in de Body-kaart. De lees-knop haalt dat gewicht er meteen bij, met een aparte toestemming die je mag weigeren.

[Release notes](docs/releases/v1.2.0.md)

## v1.1.0: het 1.1-programma landt

De eerste slices van het 1.1-programma zijn klaar en in één versie gebundeld: HRV-status, slaapfases en gewicht met vetpercentage op Health. Nieuw is **water loggen**: Garmin's API geeft geen water, dus de app houdt zelf een dagtotaal bij.

[Release notes](docs/releases/v1.1.0.md)

## v1.0.7: slaapfases en gewicht op Health

Op Health staan nu twee dingen die er nog niet waren. De **nachtkaart** toont diep, licht, REM en wakker in uren en als balk — die gegevens kwamen al binnen van horloge, ring of band, maar werden niet getoond. De **Body-kaart** laat je je gewicht en optioneel vetpercentage invullen; dat wordt bewaard, geback-upt en als lijn van de laatste 30 dagen getoond.

[Release notes](docs/releases/v1.0.7.md)

## v1.0.6: je HRV tegen je eigen normaal

Op Health staat nu een **HRV-status**: je laatste zeven nachten tegen je eigen vierweekse basis, met *onder je normaal*, *in balans* of *boven je normaal* en het verschil in procenten. Tik op de kaart en de HRV-grafiek opent. In de roadmap staat vanaf nu het volledige **1.1-programma**: trainingsanalyse, work-outs en routes, lichaam en voeding, sync en invoer, en UX en bereik.

[Release notes](docs/releases/v1.0.6.md)

## v1.0.5: de Health Connect-poort dicht

Geen nieuwe functies. Op een telefoon **zonder de Health Connect-dienst** crashte de opstart-coroutine van de Health Connect- en Hume-bronnen; die vragen nu netjes "niet beschikbaar" en de app gaat door. Een poging om de bouw naar AGP 9 en Compose 2026.11 te verhogen is **voor de release teruggedraaid** en in de roadmap vastgelegd.

[Release notes](docs/releases/v1.0.5.md)

## v1.0.4: één grafiek tegelijk, in tabs

Op Health stonden tien grafieken onder elkaar; dat was één lange muur. De scores blijven bovenaan staan, daaronder kies je met tabs welke grafiek je ziet. Tik je op een score, dan opent de bijbehorende grafiek. De ingeklapte secties van Home en Insights blijven zoals ze zijn.

[Release notes](docs/releases/v1.0.4.md)

## v1.0.3: alleen scores open, grafieken op aanvraag

De cijfers blijven open, de grafieken niet. De vier signaaltegels op Home tonen alleen hun score; de lijnen van zeven dagen zitten in een ingeklapte sectie. De maandgrafiek en de recente activiteiten deden dat al, Insights houdt zes dagelijkse tabs en zet de rest achter *Meer*. Widget en startscherm volgen nu het gekozen thema.

[Release notes](docs/releases/v1.0.3.md)

## v1.0.2: sportiever, rustiger en minder vol

Een sportieve pas over het hele uiterlijk: koel **Graphite** met één blauw accent, strakke panelen met een haarlijn, compactere letters en rechte knoppen in plaats van pillen. Op Home blijven de cijfers van vandaag staan; de maandgrafiek en de activiteitenlijst klappen weg. Alles blijft kiesbaar, Retro inclusief.

[Release notes](docs/releases/v1.0.2.md)

## v1.0.1: elk nieuw bericht trilt weer, en het thema beweegt mee

De eerste update na 1.0. Op het horloge trilt nu **elk nieuw bericht**, ook als het in een melding staat die er al was, en meldingen die tijdens het opnieuw verbinden binnenkomen gaan niet meer verloren. De app start op Android 12 en nieuwer met de **kleuren van je achtergrond**, met een **live voorbeeld** en een keuze bij de eerste start.

[Release notes](docs/releases/v1.0.1.md)

## v1.0.1-rc.1: elk nieuw bericht laat het horloge trillen, en het horloge krijgt antwoord op zijn agendavraag

De **eerste release candidate na 1.0**, een **GitHub-pre-release** (niet "nieuwste", de updater biedt haar niemand aan). Stefan stuurde op 20 november een logboek van v1.0.0 op zijn fenix 8: **de meeste meldingen komen aan, maar niet allemaal.** Deze versie repareert wat de code daarover liet zien. **De oorzaak is niet bewezen op een horloge:** er is geen horloge in deze omgeving, en de meldingen …

[Release notes](docs/releases/v1.0.1-rc.1.md)

## v1.0.0: een moderne app, en de eerste volledige versie

Dit is **1.0**: na zeven release candidates komt er een stabiele release bij. Nieuw is het uiterlijk: een moderne, rustige interface met afgeronde kaarten, Plex Sans, pill-vormige bediening en een zwevende tabbalk. De oude Handheld-look blijft beschikbaar als Retro.

[Release notes](docs/releases/v1.0.0.md)

## v1.0.0-rc.7: de hele code nagelopen, en wat daarbij misging gerepareerd

De **zevende release candidate** van 1.0, weer een **GitHub-pre-release** (niet "nieuwste", de updater biedt haar niemand aan). Op Stefans verzoek ("verbeter de code tot op de puntjes") is **alle code van de Python-server en van de Android-app doorgelopen** op fouten, foutafhandeling, privacy, toegankelijkheid en verouderde documentatie. Er komt **geen nieuwe functie** bij; wat er stond is …

[Release notes](docs/releases/v1.0.0-rc.7.md)

## v1.0.0-rc.6: het horloge niet langer laten wachten op protobuf-vragen, en een vastgelopen horloge opnieuw verbinden

De **zesde release candidate** van 1.0, weer een **GitHub-pre-release** (niet "nieuwste", de updater biedt haar niemand aan). Met rc.5 kwam op Stefans fenix 8 **de eerste melding aan**, maar de meldingen daarna niet. Het logboek van rc.5 en dat van rc.4 laten hetzelfde patroon zien, en deze versie pakt dat op twee manieren aan. **De oorzaak is nog niet bewezen:** er is geen horloge in deze …

[Release notes](docs/releases/v1.0.0-rc.6.md)

## v1.0.0-rc.5: een dode Bluetooth-verbinding herkennen, en het logboek laat zien wat het horloge antwoordt

De **vijfde release candidate** van 1.0, weer een **GitHub-pre-release** (niet "nieuwste", de updater biedt haar niemand aan). Het logboek van rc.4 op een fenix 8 liet zien dat de kennismaking klopt en het horloge om meldingen vraagt, maar dat het daarna **geen enkel antwoord meer gaf** op de melding die we aankondigden. **Dit is geen bevestigde oplossing:** er is geen horloge in deze omgeving …

[Release notes](docs/releases/v1.0.0-rc.5.md)

## v1.0.0-rc.4: laat zien waarom een melding niet aankomt, en stuurt ze ook zonder dat het horloge erom vraagt

De **vierde release candidate** van 1.0, weer een **GitHub-pre-release** (niet "nieuwste", de updater biedt haar niemand aan). Na rc.3 kwamen de meldingen van de telefoon niet op het horloge aan. **Dit is geen bevestigde oplossing:** er is geen horloge in deze omgeving, dus de oorzaak is niet gezien. Wel is de code naast Gadgetbridge gelegd, zijn er vijf zwakke plekken gevonden en aangepakt (één …

[Release notes](docs/releases/v1.0.0-rc.4.md)

## v1.0.0-rc.3: meldingen van je telefoon op het Garmin-horloge

De **derde release candidate** van 1.0, weer een **GitHub-pre-release** (niet "nieuwste", de updater biedt haar niemand aan). Op verzoek van de eigenaar kan de app nu **de meldingen van je telefoon op het Garmin-horloge tonen**, zoals Gadgetbridge en de Garmin Connect-app dat doen: een bericht van een chat-app, een mail, een agenda-herinnering, voor de apps die jij kiest. Dit is de tweede …

[Release notes](docs/releases/v1.0.0-rc.3.md)

## v1.0.0-rc.2: alle Garmin-horloges herkend, niet alleen de fenix

De **tweede release candidate** van 1.0, weer een **GitHub-pre-release** (niet "nieuwste", de updater biedt haar niemand aan). Op verzoek van de eigenaar herkent de app nu **elke Garmin-familie**: fenix, Forerunner, Venu, vívoactive, vívosmart, Instinct, Enduro, epix, Edge, tactix, Descent, Lily en de rest, in plaats van een app die om één horloge, de fenix 8, heen was geschreven. Dit is de enige …

[Release notes](docs/releases/v1.0.0-rc.2.md)

## v1.0.0-rc.1: de kandidaat voor 1.0

De **eerste release candidate** van 1.0, uitgebracht als **GitHub-pre-release**: ze staat niet als "nieuwste" en de updater in de app biedt haar niemand aan. De code is gelijk aan v0.58.0; wat verandert is het versienummer, een paar kleine reparaties aan het gereedschap eromheen en de documentatie. Vanaf nu is de code **bevroren**: alleen reparaties en teksten tot 1.0.

[Release notes](docs/releases/v1.0.0-rc.1.md)

## v0.58.0: klein, snel getest en eerlijk over privacy

Mijlpalen M5 en M6 en de afhankelijkheden (M1) op de weg naar 1.0, zie `docs/ROADMAP.md`. De app zelf ziet er hetzelfde uit; wat verandert is dat ze **een derde zo groot** is, dat de **getekende APK vóór elke release op een echte Android wordt gestart en doorlopen**, dat de **privacyverklaring** er is (ook in de app) en dat er een **installatiegids** is.

[Release notes](docs/releases/v0.58.0.md)

## v0.57.0: toegankelijk en tweetalig

Vierde mijlpaal (M4) op de weg naar 1.0, zie `docs/ROADMAP.md`. De app is er ook voor mensen met een schermlezer, grote letters of een tablet. Nieuw is vooral een controle in de testen die dit bewaakt, en die meteen echte gaten vond.

[Release notes](docs/releases/v0.57.0.md)

## v0.56.0: gegevens veilig

Derde mijlpaal (M3) op de weg naar 1.0, zie `docs/ROADMAP.md`. Het gaat om één vraag: raak je iets kwijt? Een back-up bevatte tot nu toe alleen de database, dus een nieuwe telefoon verloor je dagboek, je schoenen, je trainingsplan en je doelen. Dat gat is dicht, en het is nu bewezen dat de database van elke eerdere versie opent zonder verlies.

[Release notes](docs/releases/v0.56.0.md)

## v0.55.0: eerlijk en te diagnosticeren

Tweede mijlpaal (M2) op de weg naar 1.0, zie `docs/ROADMAP.md`. De app zegt nu zelf wat er echt getest is, heeft een Over-scherm met alle licenties, en kan een diagnose-rapport maken waar geen sleutels, namen of gezondheidswaarden in staan. Daarmee kan Stefan (of een tester) een proefstap op een echt apparaat doen en iets terugsturen.

[Release notes](docs/releases/v0.55.0.md)

## v0.54.0: Home zegt welke dag het laat zien

Stefan zette de app naast zijn horloge en de cijfers kwamen niet overeen: 2.762 stappen in de app tegen 1.660 op het horloge, en een Body Battery die ook anders was. Dat is het eerste echte signaal van een telefoon in dit project, en het was geen fout van het horloge. Twee dingen in de app zeiden iets anders dan ze deden.

[Release notes](docs/releases/v0.54.0.md)

## v0.53.0: schoon huis

Eerste mijlpaal (M1) op de weg naar 1.0, zie `docs/ROADMAP.md`. Er verandert **niets aan wat de app doet**; wat verandert is alles eromheen: de README, het changelog, het beveiligingsdocument, de build en de testen die soms zonder reden faalden. De Android-bibliotheken zelf (Compose, navigatie en andere) volgen in de volgende release, omdat die sprongen apart bekeken moeten worden.

[Release notes](docs/releases/v0.53.0.md)

## v0.52.0: Android 9 als ondergrens, en de roadmap naar 1.0

Stefan besloot op 2026-11-18 dat het minimum omhoog mag van Android 8.0 naar **Android 9**. Dit is de eerste stap op de weg naar een openbare 1.0: een nieuwere ondergrens betekent minder oude codepaden die niemand meer test, en de mogelijkheid om de ondertekeningssleutel ooit te wisselen zonder dat gebruikers opnieuw moeten installeren (dat kan alleen vanaf Android 9). In dezelfde release staat …

[Release notes](docs/releases/v0.52.0.md)

## v0.51.0: apparaten naast elkaar

Met een horloge, een ring en een band krijg je drie apps met drie verschillende getallen voor dezelfde nacht. Op het Dag-tabblad van Inzichten staat nu een kaart **Apparaten vergeleken** die de getallen van al je apparaten naast elkaar zet en zegt of ze dicht bij elkaar liggen. Het idee komt uit een verse blik op de fitness-apps (zie `docs/APP-VERGELIJKING.md`, sectie 7).

[Release notes](docs/releases/v0.51.0.md)

## v0.50.0: Hume Band erbij, gelezen uit Health Connect

De Android-app kan nu ook een Hume Band tonen: nachten, stappen, hartslag, HRV, bloedzuurstof en workouts, in een eigen tabblad, gescheiden van je horloge en je andere banden. **Anders dan bij Oura en WHOOP** gaat dit niet via een eigen ontwikkelaarsapp en inloggen: Hume heeft geen publieke koppeling. De Hume Health-app schrijft wat de band meet naar **Health Connect** (de gedeelde …

[Release notes](docs/releases/v0.50.0.md)

## v0.49.0: WHOOP-band erbij, op dezelfde manier als de Oura Ring

De Android-app kan nu ook een WHOOP-band lezen: herstel, belasting (strain), slaap en workouts, in een eigen tabblad, gescheiden van je horloge en je ring. Zelfde aanpak als bij Oura: een eigen ontwikkelaarsapp bij WHOOP, inloggen met OAuth, en alles eerst als test geschreven.

[Release notes](docs/releases/v0.49.0.md)

## v0.48.0: update from inside the app

The Android app can now update itself from this project's GitHub releases, with a checksum check before Android is asked to install anything.

[Release notes](docs/releases/v0.48.0.md)

## v0.47.0: the last roadmap items

The remaining items from the roadmap are in: activities through your own key, Ping/Pull callbacks, optional sign-in and the two health types that had no fixed layout.

[Release notes](docs/releases/v0.47.0.md)

## v0.46.0: your own Garmin key on the server, series, splits and best efforts

Five items from the roadmap in one release: the last big gap in server sync, the missing health series, and the track-derived numbers people asked for.

[Release notes](docs/releases/v0.46.0.md)

## v0.45.0: the server reads HRV, Pulse Ox, respiration and body composition

The server catches up with the Health API: the four data types that were still marked *planned* now land in the database, in the JSON API and on the *Health* page.

[Release notes](docs/releases/v0.45.0.md)

## v0.44.0: inzichten per dag met keuze uit Garmin of Oura Ring, en datums onder alle grafieken

Stefans wens: "Insights per dag ook zetten, de keuze in uitklaplijsten als het lukt, daarbij keuze uit Oura en Garmin. Datums bij de grafieken is ook goed, dan is aflezen makkelijker." Test eerst geschreven, in het Handheld-uiterlijk.

[Release notes](docs/releases/v0.44.0.md)

## v0.43.0: instellingen die inklappen, Connect IQ opent Garmins app, watchface eruit, activiteiten aangevuld met horloge en Oura Ring

Eén release met vier wensen van Stefan, test eerst geschreven, in het Handheld-uiterlijk en in het Nederlands.

[Release notes](docs/releases/v0.43.0.md)

## v0.42.0: three small cards on Home, sleep rhythm, resting heart rate trend and step goal week

Second release of the "many small releases before midnight" run. Three small, well-tested ideas from the "later" list in [APP-VERGELIJKING.md](../APP-VERGELIJKING.md) (what Oura, WHOOP and Garmin Connect each show), shipped together because the time left before midnight did not allow one release for each.

[Release notes](docs/releases/v0.42.0.md)

## v0.41.0: a training ramp card, this week against your usual

First release of the "many small releases before midnight" run, with one small, well-tested idea each (from the "later" list in [APP-VERGELIJKING.md](../APP-VERGELIJKING.md): the acute to chronic workload idea of TrainingPeaks and Intervals.icu).

[Release notes](docs/releases/v0.41.0.md)

## v0.40.0: live heart rate keeps recording with the screen off

The first item from the roadmap's "later" list: a **foreground service** so a live heart-rate recording keeps running once the screen goes off.

[Release notes](docs/releases/v0.40.0.md)

## v0.39.0: a hi-score card for your year, and a season plan to your race

Last release from the app comparison in [APP-VERGELIJKING.md](../APP-VERGELIJKING.md) (the hi-score card and the season plan from the "later" list).

[Release notes](docs/releases/v0.39.0.md)

## v0.38.0: a heatmap of your own routes, and the same route compared

Fifth release from the app comparison in [APP-VERGELIJKING.md](../APP-VERGELIJKING.md) (idea 8, and the matched activities from the "later" list).

[Release notes](docs/releases/v0.38.0.md)

## v0.37.0: how monotonous your week was, and how long to sleep tonight

Fourth release from the app comparison in [APP-VERGELIJKING.md](../APP-VERGELIJKING.md) (idea 5, and the sleep need from the "later" list).

[Release notes](docs/releases/v0.37.0.md)

## v0.36.0: a journal for your days, and a heads-up when your body is off

Third release from the app comparison in [APP-VERGELIJKING.md](../APP-VERGELIJKING.md) (ideas 2 and 4).

[Release notes](docs/releases/v0.36.0.md)

## v0.35.0: shape for each distance, and VO2max from your runs

Second release from the app comparison in [APP-VERGELIJKING.md](../APP-VERGELIJKING.md) (ideas 3 and 7).

[Release notes](docs/releases/v0.35.0.md)

## v0.34.0: fitness, fatigue and form, and a training advice for today

This is the first release from the app comparison in [APP-VERGELIJKING.md](../APP-VERGELIJKING.md) (ideas 1 and 6).

[Release notes](docs/releases/v0.34.0.md)

## v0.33.0: a sleek and a classic style next to retro

[Release notes](docs/releases/v0.33.0.md)

## v0.32.0: more themes, easier to read, a launcher icon of your choice

[Release notes](docs/releases/v0.32.0.md)

## v0.31.0: a look of its own

[Release notes](docs/releases/v0.31.0.md)

## v0.30.0: calmer, cheaper syncs

[Release notes](docs/releases/v0.30.0.md)

## v0.29.0: calendar and streaks

[Release notes](docs/releases/v0.29.0.md)

## v0.28.0: shoes and their kilometres

[Release notes](docs/releases/v0.28.0.md)

## v0.27.0: heart-rate zones

[Release notes](docs/releases/v0.27.0.md)

## v0.26.0: your training plan on the watch

[Release notes](docs/releases/v0.26.0.md)

## v0.25.0: race predictions and a race goal

[Release notes](docs/releases/v0.25.0.md)

## v0.24.0: the road to the Connect IQ store

[Release notes](docs/releases/v0.24.0.md)

## v0.23.0: glance and widget for your watch

[Release notes](docs/releases/v0.23.0.md)

## v0.22.0: your watch model and one face per colour

[Release notes](docs/releases/v0.22.0.md)

## v0.21.0: the watch faces (source and build script)

[Release notes](docs/releases/v0.21.0.md)

## v0.20.0: watch face preview

[Release notes](docs/releases/v0.20.0.md)

## v0.19.0: three designs

[Release notes](docs/releases/v0.19.0.md)

## v0.18.0: themes and watch faces

[Release notes](docs/releases/v0.18.0.md)

## v0.17.0: choose your devices, Oura on its own tab

[Release notes](docs/releases/v0.17.0.md)

## v0.16.0: Oura Ring, one AI at a time, livelier screens

[Release notes](docs/releases/v0.16.0.md)

## v0.15.0: training plan and app lock

[Release notes](docs/releases/v0.15.0.md)

## v0.14.0: month and year reports, best efforts, lap table

[Release notes](docs/releases/v0.14.0.md)

## v0.13.0: Health Connect

[Release notes](docs/releases/v0.13.0.md)

## v0.12.0: a home-screen widget and optional notifications

[Release notes](docs/releases/v0.12.0.md)

## v0.11.0: archive on the watch and Bluetooth in the background (both optional, both unproven on a real watch)

[Release notes](docs/releases/v0.11.0.md)

## v0.10.0: backup, sync log and data sources

[Release notes](docs/releases/v0.10.0.md)

## v0.9.0: weekly goals, training load and a roadmap

[Release notes](docs/releases/v0.9.0.md)

## v0.8.0: scores, and a sportier look

[Release notes](docs/releases/v0.8.0.md)

## v0.7.0: charts that explain themselves, and living next to Garmin Connect

[Release notes](docs/releases/v0.7.0.md)

## v0.6.0: sync your Garmin watch over Bluetooth

The app can now **pair with a Garmin watch and download its files over Bluetooth**, with no cable, no Garmin account and no Garmin Connect app. Written for the fenix 8. **Not yet tried on a real watch**, so please treat it as a first test.

[Release notes](docs/releases/v0.6.0.md)

## v0.5.0: a new look, a sync that behaves like Garmin Connect, and Gemini

A redesigned app with a new logo, syncing that runs by itself like the Garmin Connect app, **Google Gemini next to Claude**, a **Coach** you can ask about your own numbers, and a lot of new things to look at.

[Release notes](docs/releases/v0.5.0.md)

## v0.4.0: a Garmin connection that really works

The app can now pull your own data from your **Garmin account**, next to the watch routes of v0.3.0. This one was run **live against a real Garmin account** before release, not only against test files.

[Release notes](docs/releases/v0.4.0.md)

## v0.3.0: read your Garmin watch directly

The Android app can now read a Garmin watch **without a server, without a Garmin Connect account and without Garmin Connect on the phone**. Two routes are built; a third was ruled out on purpose.

[Release notes](docs/releases/v0.3.0.md)

## v0.2.0: the Android app

OpenConnect now has a **standalone Android app**. It needs no server and no account: your data stays in the app's private storage on the phone. The Python server from v0.1.0 is unchanged and still included.

[Release notes](docs/releases/v0.2.0.md)

## v0.1.0: the foundation

The first release of OpenConnect, an open-source, self-hosted alternative to Garmin Connect built on the Garmin Connect Developer Program APIs. It runs end to end on built-in demo data, with no Garmin account or API key needed.

[Release notes](docs/releases/v0.1.0.md)
