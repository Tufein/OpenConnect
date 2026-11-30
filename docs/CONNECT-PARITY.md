# Cercis naast Garmin Connect: wat het horloge van de telefoon krijgt

Stefan (2026-11-29): *"zorgen dat dezelfde verbindingen en zaken binnen komen als met de reguliere Connect"*. Dit is de
lijst: alles wat de Connect-app op een gekoppeld horloge doet, naast wat Cercis ervan doet. De bron voor "wat bestaat" is
Gadgetbridge (`GarminSupport.java`, `GFDIMessage.GarminMessage`, de protobuf-bestanden): alles wat daar een ingang heeft,
begrijpt een Garmin-horloge ook. Wat Connect doet en Gadgetbridge niet, staat onderaan als *onbekend*.

Een ✅ betekent: gebouwd en met een nagemaakt horloge getest. **Op een echte fenix 8 is bijna alles hieronder nog niet
gezien**; de rij *Echt horloge* zegt wat Stefan nog kan bevestigen.

## Wat al binnenkomt

| Wat Connect doet | Bericht of dienst | Cercis | Echt horloge |
|---|---|---|---|
| Koppelen, tijd, instellingen, apparaatinfo, bestandstypen | AUTH 5101, CURRENT_TIME 5052, CONFIGURATION 5050, DEVICE_INFORMATION 5024, SUPPORTED_FILE_TYPES 5031, SYSTEM_EVENT 5030 | ✅ | ✅ v1.13.13 |
| Activiteiten, slaap, hartslag, stress, stappen binnenhalen | bestandssync: DOWNLOAD_REQUEST 5002, FILE_TRANSFER_DATA 5004, SET_FILE_FLAG 5008, FILE_AVAILABLE 5009 | ✅ (Bluetooth en USB) | ✅ v1.13.13 |
| Batterij van het horloge | BATTERY_STATUS 5023 en protobuf | ✅ | ✅ v1.13.13 |
| Meldingen van de telefoon | NOTIFICATION 5033 tot 5036 | ✅ sinds v1.0.0-rc.3 | ✅ v1.13.13 |
| Agenda | protobuf-dienst *calendar* | ✅ v1.42.0, standaard uit | nog te bevestigen |
| Zoek mijn telefoon (horloge belt de telefoon) | FIND_MY_PHONE 5039 en 5040 | ✅ v1.33.0 | nog te bevestigen |
| Muziekbediening en wat er speelt | MUSIC_CONTROL 5041, CAPABILITIES 5042, ENTITY_UPDATE 5049 | ✅ v1.45.0, standaard uit | nog te bevestigen |
| **Weer** | WEATHER_REQUEST 5014 met FIT 5011 en 5012, en protobuf-webvragen naar Garmins weerserver | ✅ v1.51.0, standaard uit | nog te bevestigen |
| Trainingen (workouts) naar het horloge | FIT-workout (bestandssoort 128/5), dezelfde bestandsweg als routes | ✅ v0.26.0 (USB), ✅ v1.55.0 (Bluetooth) | nog te bevestigen |
| Routes naar het horloge | FIT-course; via USB, als bestand en sinds v1.54.0 via Bluetooth (`CREATE_FILE` 5005, `UPLOAD_REQUEST` 5003, `FILE_TRANSFER_DATA` 5004) | ✅ v1.39.0 (USB), ✅ v1.54.0 (Bluetooth) | nog te bevestigen |
| **Zoek mijn horloge** (vanaf de telefoon) | protobuf `find_my_watch_service` | ✅ v1.53.0 | nog te bevestigen |
| **Connect IQ-apps op het horloge** (de lijst, alleen lezen) | protobuf `connect_iq_installed_apps_service`, `get_installed_apps_request` | ✅ v1.60.0 | nog te bevestigen |
| **Synchroniseren als het horloge erom vraagt** (na een activiteit, na de nacht, of *Synchroniseren* op het horloge) | SYNCHRONIZATION 5037: de soort (handmatig of automatisch) en een bitmasker van wat er nieuw is | ✅ v1.61.0, standaard aan, terwijl de meldingen de verbinding openhouden | nog te bevestigen |
| **Tijd en tijdzone bijhouden** (op reis, klok verzet, bij elke verbinding) | SYSTEM_EVENT TIME_UPDATED, waarna het horloge CURRENT_TIME_REQUEST 5052 stuurt | ✅ v1.62.0 | nog te bevestigen |
| **Instellingen van de telefoon naar het horloge** (automatisch uploaden, weer, geen weerwaarschuwingen) | DEVICE_SETTINGS 5026: per instelling de index, lengte 1 en de waarde | ✅ v1.63.0, bij elke verbinding en als de schakelaar omgaat | nog te bevestigen |
| **Live stappen** (de teller die meeloopt) | multi-link-dienst *realtime steps* (7): het horloge stuurt de stappen van vandaag en het dagdoel zelf zodra de dienst een handvat heeft | ✅ v1.57.0, standaard uit | nog te bevestigen |
| **Meer live waarden** (calorieën, verdiepingen, Body Battery, ademhaling) | multi-link-diensten *realtime calories* (8), *floors* (9), *body battery* (20) en *respiration* (21): het horloge stuurt elk getal zelf zodra de dienst een handvat heeft | ✅ v1.58.0, standaard uit | nog te bevestigen |
| Live hartslag, meer dan één horloge | GFDI-berichten, per-horloge instellingen | ✅ v0.40.0 (live hartslag), v1.47.0 (meer horloges) | deels |

## Wat Connect doet en Cercis (nog) niet

| Wat | Hoe Garmin het doet | Waarom niet | Te bouwen? |
|---|---|---|---|
| **Spelernaam op het muziekscherm** | `MusicControlEntityUpdate`, entiteit *player*, attribuut *name* | Was er niet; sinds v1.52.0 gaat de naam mee | Gedaan (v1.52.0), op de fenix 8 te bevestigen |
| Shuffle en herhalen op het muziekscherm | entiteit *queue*, attributen *shuffle* en *repeat* | De negen opdrachten die het horloge kent (`MusicCommand`) bevatten geen shuffle of herhalen, en Android laat een andere app niet vertellen of die staat | Nee: er is geen draad voor |
| Weer waar het horloge geen plek noemt | horloge noemt zijn plek, of Connect geeft de plek van de telefoon | Sinds v1.56.0 gebruikt de telefoon een plek die je zelf koos (zoeken op naam onder *Weer op het horloge*); zonder keuze schrijft het logboek nog steeds *zonder plek* en stuurt de telefoon niets. De gps van de telefoon is het niet: dat vraagt locatietoestemming | Gedaan (v1.56.0), op de fenix 8 te bevestigen; de gps-plek blijft open (keuze van Stefan) |
| Weerwaarschuwingen | WEATHER_ALERT 5015 | Open-Meteo geeft ze niet in het gratis antwoord | Nee |
| Plek van de telefoon naar het horloge (gps van de telefoon) | protobuf locatiedienst (`onSetGpsLocation`) | Vraagt locatietoestemming en stuurt een plek over Bluetooth; nu antwoordt de app *geen plek* | Open: eerst privacykeuze van Stefan |
| **Maximale hartslag en zones van het horloge** | het horloge schrijft `zones_target`, `user_profile` en `time_in_zone` in elk activiteitsbestand; Connect toont ze in je gebruikersinstellingen | Was er niet; sinds v1.64.0 leest de synchronisatie ze en biedt het tabblad Zones het maximum aan met één knop. De eigen zonegrenzen van het horloge niet: Cercis rekent zones in procenten van het maximum | Gedaan (v1.64.0), met een activiteit van de fenix 8 te bevestigen |
| **Training Effect, belasting, hoe zwaar het voelde, hoe je je voelde** | het horloge schrijft ze in het sessiebericht van elk activiteitsbestand (velden 24, 137, 168, 192 en 193); Connect toont ze bij de activiteit | Was er niet; sinds v1.65.0 leest Cercis ze en toont een kaart bij de activiteit, in Garmins woorden. Hersteltijd en Performance Condition niet: die staan niet in de beschreven velden van het FIT-profiel | Gedaan (v1.65.0), met een activiteit van de fenix 8 te bevestigen |
| **Sets van een krachttraining** | het horloge schrijft elke set in het activiteitsbestand (bericht `set`, 225: oefening, herhalingen, gewicht, tijd, rust); Connect toont ze als lijst bij de activiteit | Was er niet; sinds v1.66.0 leest Cercis ze en toont een kaart met de sets en de totalen. De precieze oefening binnen een soort (bijvoorbeeld *met halter*) niet: die lijst is per soort apart en heel lang | Gedaan (v1.66.0), met een krachttraining van de fenix 8 te bevestigen |
| **Banen zwemmen** | het horloge schrijft elke baan in het activiteitsbestand (bericht `length`, 101: tijd, slagen, slag, rust) en de lengte van het bad in de samenvatting; Connect toont intervallen met SWOLF en tempo per 100 m | Was er niet; sinds v1.67.0 leest Cercis ze en toont een kaart met de intervallen en de totalen. Yards staan er als meters, en Cercis rekent de SWOLF zelf uit de banen | Gedaan (v1.67.0), met een zwemtraining van de fenix 8 te bevestigen |
| **Ronden van het horloge** | het horloge schrijft elke ronde in het activiteitsbestand (bericht `lap`, 19: tijd, afstand, hartslag, vermogen, klim, soort stap); Connect toont ze als lijst bij de activiteit | Cercis rekende alleen zelf splits per kilometer en intervallen uit het spoor; sinds v1.68.0 leest het de ronden van het horloge en toont een kaart, bij een training met de soort stap. De hoogste hartslag en de cadans per ronde niet | Gedaan (v1.68.0), met een activiteit van de fenix 8 te bevestigen |
| **Statistieken bij een activiteit** | het horloge schrijft in de samenvatting (`session`, 18) ook de verstreken tijd, de tijd in beweging, de topsnelheid, de daling en de temperatuur; Connect toont ze onder *Statistieken* | Cercis toonde alleen de tegels (afstand, duur, tempo, stijging, hartslag, calorieën); sinds v1.69.0 ook deze cijfers op een eigen kaart. Vermogen en ademhaling nog niet | Gedaan (v1.69.0), met een activiteit van de fenix 8 te bevestigen |
| Wekkers naar het horloge | FIT-instellingen (`FitAlarmSettings`) | Schrijft in de instellingen van het horloge: een fout kan ze onbruikbaar maken | Later, met een echt horloge erbij |
| **Connect IQ-apps tonen** | protobuf `connect_iq_installed_apps_service`, `get_installed_apps_request` (`GdiInstalledApps`) | Was er niet; sinds v1.60.0 toont een kaart op het horlogescherm de lijst met versie, grootte en vrije ruimte | Gedaan (v1.60.0), op de fenix 8 te bevestigen |
| Connect IQ-apps starten, verwijderen, uitzetten en instellen | `delete_app_request`, `launch_app_request`, `update_installed_app_request`, `onInstallApp` | Schrijft op het horloge: een fout daar is erger dan een lijst die niet komt | Later, als het lezen op een echt horloge werkt |
| Telefoongesprekken op het horloge | `CallSpec` (melding met opnemen en weigeren) | Android geeft dit alleen met telefoontoestemming; gesprekken zijn het scherm van de beller zelf (`NotificationRules`) | Nee, bewust |
| Snelle antwoorden (*canned messages*) | `CannedMessagesSpec` | Vraagt sms-toestemming | Nee, bewust |
| Navigatie-informatie en klantenkaarten | `onSetNavigationInfo`, `onSetLoyaltyCards` | Weinig gevraagd | Nee |
| LiveTrack, satellietgegevens (EPO), spelletjes (*chores*, *coins*) | 5016 tot 5029, 5046 tot 5048, 5060 tot 5066 | Hangen aan Garmins eigen servers en accounts, en niemand heeft erom gevraagd | Nee |

## Zo lees je dit

- **Bijna alles in de eerste tabel is af.** Wat er mist is geen verbinding, maar bevestiging op het echte horloge.
- De twee kleine bouwsels uit deze lijst zijn af: spelernaam (v1.52.0) en zoek mijn horloge (v1.53.0). Routes over
  Bluetooth (v1.54.0) is het eerste bestand dat de app naar het horloge stuurt; trainingen (v1.55.0) namen dezelfde weg.
- Weer waar het horloge geen plek noemt is sinds v1.56.0 te vullen met een plek die je zelf kiest.
- Live stappen (v1.57.0) volgen de weg van live hartslag: een tweede dienst op dezelfde Bluetooth-verbinding. Het getal
  blijft in het geheugen en wordt nergens opgeslagen.
- Meer live waarden (v1.58.0) zijn vier diensten van diezelfde verbinding: calorieën, verdiepingen, Body Battery en
  ademhaling. Ze hebben een eigen schakelaar, omdat elke dienst iets is wat het horloge moet beantwoorden; wat het horloge
  niet geeft, krijgt geen regel.
- Connect IQ-apps tonen (v1.60.0) is alleen lezen: dezelfde vraag die Gadgetbridge stelt, en de lijst blijft in het
  geheugen. De horlogecontrole heeft er een regel voor (`connect_iq_apps`).
- Synchroniseren als het horloge erom vraagt (v1.61.0) doet wat Connect na een activiteit doet: het horloge zegt dat het
  iets nieuws heeft en de telefoon haalt het op, met een pauze van minstens twee minuten tussen twee automatische keren.
  Dat kan alleen over een verbinding die openstaat, dus terwijl de meldingen aan staan. De horlogecontrole heeft er een
  regel voor (`sync_on_request`).
- Tijd en tijdzone (v1.62.0): de telefoon vertelt het horloge dat de tijd veranderde als de klok of de zone van de
  telefoon verandert en bij elke verbinding van de meldingen; het horloge vraagt dan de tijd. Het antwoord zelf is
  hetzelfde als voorheen en geeft de volgende twee klokwisselingen mee. De horlogecontrole heeft er een regel voor
  (`time`).
- Instellingen naar het horloge (v1.63.0): Connect en Gadgetbridge vertellen het horloge na de handdruk of het nieuwe
  bestanden zelf mag uploaden en of de telefoon weer geeft. Cercis deed dat niet, en daar kan het van afhangen of het
  horloge na een activiteit uit zichzelf om een synchronisatie vraagt (v1.61.0) en of het om weer vraagt. De
  horlogecontrole heeft er een regel voor (`phone_settings`).
- Maximale hartslag van het horloge (v1.64.0): geen bericht over Bluetooth maar wat het horloge in zijn eigen
  activiteitsbestanden schrijft, dus het werkt over de kabel, een map en Bluetooth. Er gaat niets naar het horloge terug:
  instellingen op het horloge veranderen blijft werk voor later, met een echt horloge erbij.
- Training Effect (v1.65.0): ook dit staat in het activiteitsbestand zelf, dus het komt over elke weg mee. Activiteiten
  die Cercis al had, krijgen het niet achteraf; de volgende activiteit van het horloge heeft het.
- Sets van een krachttraining (v1.66.0): ook die staan in het activiteitsbestand. Cercis toont de soort oefening
  (bankdrukken, squat, opdrukken, 52 soorten in vier talen), niet de precieze variant binnen een soort.
- Banen zwemmen (v1.67.0): ook die staan in het activiteitsbestand, met de lengte van het bad in de samenvatting.
  Cercis toont ze in intervallen tussen twee pauzes, met SWOLF, slagen per baan en tempo per 100 m; open water heeft geen
  banen maar een gps-spoor, en dat toonde Cercis al.
- Ronden van het horloge (v1.68.0): ook die staan in het activiteitsbestand. Eén ronde is de hele activiteit en geeft
  geen kaart; met de rondeknop, automatische ronden of een training komt er een kaart onder de splits.
- Statistieken (v1.69.0): ook die staan in de samenvatting van het activiteitsbestand. De temperatuur meet het horloge
  aan de pols, dus warmer dan de lucht; de verstreken tijd staat er alleen als je pauzeerde.
- Sinds v1.59.0 is de kolom *Echt horloge* in één keer te vullen: klap op het horlogescherm de *Horlogecontrole* open nadat
  je de functies gebruikte, druk op *Controle kopiëren* en stuur de tekst. Per functie staat er *works*, *asked*,
  *refused*, *problem* of *not seen*, met het tijdstip.
- De rest wacht op een gegeven van Stefan: wat de fenix 8 bij een weervraag doet (het logboek met regels die met
  `weather:` beginnen; staat er *the watch named no place*, dan helpt de gekozen plek), of de telefoonplek naar het horloge
  mag, en of wekkers naar het horloge de moeite zijn.
