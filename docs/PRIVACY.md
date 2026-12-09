# Privacy statement / Privacyverklaring

English first, Nederlands daaronder. The in-app page *Settings → About and licences → What leaves your phone* is generated
from the same canonical list (`android/core/.../privacy/PrivacyRegister.kt`) as the tables below. A test fails when the code
mentions a network address, a data source or a boundary field that the register and this statement do not cover.

The short version: **Cercis has no server of ours, no account of ours, no advertising, no analytics and no crash
reporting.** Your data stays on your phone unless you switch on a source, a provider or a file export. Every outbound
request starts from something you did. The **GitHub build** has an in-app updater; the **store build** has no updater, no
install-packages permission and no FileProvider.

## English

### What is stored, and where

- **SQLite** (`openconnect.db`): activities and their GPS tracks, daily numbers, sleep, body weight, water, blood pressure, reports,
  samples and imported watch files, plus older Oura, WHOOP and Hume rows. Since v1.65.0 an activity from a watch also keeps
  the watch's Training Effect and exercise load and, when you answered them on the watch, how hard it felt and how you felt. Since v1.66.0 a strength workout from a watch
  keeps its sets: the exercise, repetitions, weight and time of each. Since v1.67.0 a pool swim from a watch keeps its
  lengths (the time, strokes and stroke of each, and the rests) and the pool's length. Since v1.68.0 an activity from a watch keeps
  the laps it recorded: the time, distance, heart rate, power, climb and kind of step of each. Since v1.69.0 it also keeps the watch's
  elapsed and moving time, top speed, descent and temperature. This database is in the app's private storage;
  no other app can read it.
- **Plain settings**: the journal, shoes, training plan, race goal, weekly goals, maximum heart rate, work-outs, the sync
  log, the Health Connect bookkeeping, the list of apps allowed to forward notifications, the watch address and name, the last weather sent to the watch
  (temperature, sky and the time; never the place the watch named), and since v1.56.0 the place you chose for the weather yourself (a name and a place rounded to
  about a kilometre, until you forget it), and since v1.64.0 the heart-rate settings the watch wrote into its newest activity file (its maximum, threshold
  and resting heart rate, how it works out its zones, the start of that activity and the watch's name; read from the file on the phone, never sent anywhere,
  removed by *Delete all data* and not in the backup).
- **Encrypted settings** (the app's own AES-256-GCM vault, backed by the Android Keystore; since v1.70.0 the old
  `EncryptedSharedPreferences` is only a migration fallback): AI keys, your Garmin key and Oura client id/secret/tokens.
  If secure storage is unavailable, a key is not stored at all.
- **Memory only**: the coach conversation and a short notification-forwarding trail (at most 150 lines, holding app names
  and decisions, never notification text), and, only while *Live steps* is on (since v1.57.0), the steps your watch last reported, and, only while *More live values* is on (since v1.58.0), the newest calories, floors, Body Battery charge and breathing rate it reported, and the watch check (since v1.59.0: per watch feature only how far it got and when, plus the watch's own model and software line; no line of the log itself), and the list of Connect IQ apps on the watch (since v1.60.0, only after you tap *Show the apps*: each app's name, kind, version and size and the free space, as the watch reports them; asked over Bluetooth, nothing leaves the phone, and the log only counts the apps), and when the watch last asked for a sync and what came of it (since v1.61.0: only the time and the outcome; the request names only kinds of file), and the offset from UTC the watch was given when it asked for the time (since v1.62.0: no place and no time zone name). All of it disappears when the app process ends.
- **App cache (GitHub build only)**: a downloaded and SHA-256-checked update APK, until Android installs it or the cache
  is cleared. The store build never downloads an update.
- Android's own cloud backup and device transfer are **off** for this app. The app never writes health data into a Google
  backup.

A backup or “Export everything” file that **you** make is a plain file you choose where to save. A backup never contains
keys. Treat these files as sensitive: anyone who has one can read your history.

### What leaves your phone

Only the subjects below, only when you use them, and only over HTTPS (except the watch and Health Connect, which are local
radio/on-device connections):

| Subject | When | Where | What leaves | What comes back |
|---|---|---|---|---|
| **Garmin account** | you add your own Garmin key and sync | `personal.connectapi.garmin.com` | your Garmin API key (to exchange for a bearer token), the bearer token, the date range and an activity id | daily summaries, sleep, steps, stress, Body Battery, HRV, activities and FIT files |
| **Oura Ring** | you connect Oura and sync | `cloud.ouraring.com` (browser login), `api.ouraring.com` | your Oura application's client id and secret, PKCE state/challenge/verifier, the OAuth code or refresh token, access token, date range and page token | access/refresh tokens, sleep, readiness, activity, SpO2, work-outs and ring battery |
| **Claude** | you add a Claude key and ask for a report, a coach answer or a key check | `api.anthropic.com` | your key (header), model, system prompt, the bounded facts, the coach question/history and the report language | the generated text |
| **Gemini** | the same with a Gemini key | `generativelanguage.googleapis.com` | the same facts, question/history and language, with your Gemini key | the generated text |
| **GitHub updates** (GitHub build only) | you open *Settings → Updates* and check/download | `api.github.com`, `github.com`, and GitHub's asset service `objects.githubusercontent.com` (the download redirect) | a GET for the newest release list, then a GET for the APK and its `.sha256`; no account, token or health data | release JSON, APK and checksum. GitHub sees your network address and user agent like any website |
| **Notifications on the watch** | you turn it on and Android delivers a notification | your watch, over Bluetooth | notification id, app id/name, title, body/big text, subtitle, time, category and dismiss flag | nothing; the notification is not sent to a server |
| **Calendar on the watch** (since v1.42.0, off unless you switch it on and allow calendar access) | the connected watch asks for the calendar | your watch, over Bluetooth | the title, place, start, end and "all day" of today's and tomorrow's appointments; never the description, organiser, guests or reminders | nothing; nothing is kept and no server is involved |
| **Music on the watch** (since v1.45.0, off unless you switch it on) | the connected watch's music screen is open, or what plays changes | your watch, over Bluetooth | the title, artist, album and length of what plays, the name of the app that plays it (since v1.52.0), whether it plays, where it is and the media volume; the title, artist, album and app name only with notification access | nothing; the watch's buttons only work the player on the phone, nothing is kept and no server is involved |
| **Weather on the watch** (since v1.51.0, off unless you switch it on) | the connected watch asks for weather, for its weather widget | `api.open-meteo.com` and, for the search for a place, `geocoding-api.open-meteo.com`, then your watch over Bluetooth. The watch may also name one of Garmin's own weather servers (`api.gcs.garmin.com`, `api.gcs.garmin.cn`, `cache.dciwx.com`) in its request; the phone answers that on the phone and never contacts those names | to Open-Meteo: the place the watch names (or, since v1.56.0, when it names none, the place you chose), rounded to about a kilometre (latitude and longitude in the address); no account, key or other identifier. Since v1.56.0, only when you tap *Search* under *Place for the weather*: the name you typed and the app language, to the search. To the watch: the temperature, sky, wind, humidity, pressure, UV index and forecast | the forecast as JSON, and for a search at most five places (name, region, country and position). Open-Meteo sees your network address and user agent like any website. The log says only "with a place" or "without a place" and never the place; the last weather sent (temperature, sky, time) and the place you chose are kept in the settings |
| **Work-outs to the watch** | you press send for a work-out | your watch, over USB (a FIT file in `GARMIN/NewFiles`) or, since v1.55.0, over Bluetooth | the work-outs as FIT files: the planned runs of the next seven days and the work-outs you made yourself, to your watch only | nothing; no server is involved and nothing is kept. Over Bluetooth the log says the size, the percentage and how it ended, never what is in the files |
| **Routes to the watch** (USB since v1.39.0, Bluetooth since v1.54.0) | you press send for a picked route or a recorded run's track | your watch, over USB or Bluetooth | the route's points (latitude, longitude, elevation) and its name as a FIT course file, to your watch only | nothing; no server is involved and nothing is kept. The log says the size, the percentage and how it ended, never what is in the file |
| **Live steps from the watch** (since v1.57.0, off unless you switch it on) | the connected watch reports the steps it counted | your watch, over Bluetooth | nothing is sent; a request for the watch's real-time steps service goes out once per connection, and the steps and the day's goal come in | the steps counted today and the goal, shown on the Watch card. Kept in memory only: not saved to the settings or the database, no server is involved, and the log says that the service runs, never how many steps |
| **More live values from the watch** (since v1.58.0, off unless you switch it on) | the connected watch reports its calories, floors, Body Battery charge and breathing rate | your watch, over Bluetooth | nothing is sent; a request for each of the four real-time services goes out once per connection, and the values come in | the newest of each value, shown on the Watch card with the time it was heard. Kept in memory only: not saved to the settings or the database, no server is involved, and the log says that a service runs, never what it measured |
| **Watch and live heart rate** | you read a watch or start live heart rate | your watch, over USB, a folder or Bluetooth | nothing is sent; FIT files and heart-rate samples come in | activities, daily data, sleep, stress, Body Battery, SpO2, HRV and live heart rate |
| **Health Connect** | you switch it on and grant types | on this phone only | exercise session, distance and calories when you ask to save an activity, and since v1.43.0 its heart rate (one reading per five seconds) if you allowed that | steps, sleep, weight and blood pressure, only where Cercis has no data yet |
| **Files you choose** | you import, back up, export everything or share diagnostics | a file or app you choose | a FIT/GPX/TCX/gzip/ZIP import, a backup, an export, or the diagnostics text | a file you pick; no server is involved |
| **Keys and app lock** | you save a key or turn on the lock | this phone only | nothing | nothing; keys stay in the Keystore-backed preferences |
| **Tasker and Home Assistant** (since v1.30.0, off unless you switch it on) | the app opens or new data arrives, and the numbers changed | other apps on this phone that listen for the broadcast `nl.tufein.openconnect.SUMMARY`; Home Assistant passes it on to your own server | steps, resting heart rate, HRV, Body Battery, readiness, sleep minutes and score, today's advice, this week's kilometres and activities, and the sport, start, distance and duration of your last activity ([docs/AUTOMATION.md](AUTOMATION.md)); never names, routes, the journal or keys | nothing; Cercis takes no commands |
| **Your own server** (since v1.31.0, off unless you set it up) | after a sync that brought something new, or *Send now* | your own OpenConnect server, at the HTTPS address you typed ([docs/HOME-SERVER.md](HOME-SERVER.md)) | the phone token you typed (`Authorization: Bearer`), your activities with their tracks, your days and your nights in the open format; never the journal, notes, your work-outs' text or other keys | how many activities were new and how many were already there |
| **Removed WHOOP and Hume** | you open an old installation | this phone only | nothing; those integrations no longer run | old rows that were already on the phone |

**AI facts, precisely.** The JSON sent to Claude or Gemini can contain activity names, sport, date, duration, distance,
pace/speed, heart rate, elevation, calories, device, kilometre splits and heart-rate halves; week/month/year totals including
steps, sleep, stress, Body Battery and resting heart rate; and, for the coach, the plan weeks with planned/actual distance
and the current proposal. It does **not** contain GPS points or a route, the journal, notes, your own work-out text,
contacts, calendar or any key other than the provider key in its header. Splits and heart-rate halves are derived from a
track, so they are still derived data; the app says so rather than claiming “never anything from your route”.

**Notification text, precisely.** Android hands the notification listener every app's notification; the app reads title,
text and metadata, then drops ongoing, grouped, local-only, call, low-importance and do-not-disturb ones, and applies your
app choices and hide-text switch. At most 16 texts wait at most two minutes in memory while a watch reconnects. Nothing is
written to the database, the sync log or a server. The in-memory forwarding trail holds app names and decisions only.

What an AI provider, Garmin or Oura does with what it receives is governed by that provider's own terms, which you accepted
when you made the key or account. If you do not add an AI key, reports are written by a template on the phone and no AI
provider is called.

### What never leaves the phone

GPS points and routes are never uploaded; they are only stored locally and sent to a watch or Health Connect when you ask.
The journal, notes and your own work-out text are never sent to Garmin, Oura or an AI provider. Keys are never written into
a URL, a report body or a backup; each provider key travels only in its own authentication header. The app does not read your
contacts or calendar, and it does not collect your location for itself.

### Permissions, and why

- **Internet**: only for the services in the table above.
- **Install packages (GitHub build only)**: the updater asks Android to install the APK it downloaded and checked; Android
  asks you. The store build does not declare this permission.
- **Notifications**: nudges, live heart rate, and the notification that shows while forwarding is on.
- **Notification access**: only if you switch on *Notifications on the watch*. It lets the app read the notifications Android
  delivers so it can pass the chosen ones to your watch. You can take it back in Android at any time. Since v1.45.0
  *Music controls on the watch* uses the same access, if it is there, to see which player plays and what; without it
  the watch's music buttons still work as media keys.
- **Calendar** (`READ_CALENDAR`, since v1.42.0): only if you switch on *Calendar on the watch*; Android asks first. Cercis
  reads today's and tomorrow's appointments when the watch asks and passes them to the watch, nothing else. Refuse it and
  the watch keeps getting an empty calendar.
- **Bluetooth / nearby devices**: to talk to a watch or heart-rate strap. On Android 11 and older the system also requires
  the location permission for Bluetooth scanning; the app never reads your location. Since v2.4.0, if you pair the watch
  under the background switch (*Pair for background sync*, Android 13 or newer), Android's CompanionDeviceManager may let
  the app sync when the watch appears nearby even with the app closed; the pairing is stored on the phone only (the watch's
  address and Android's id for the pairing) and is removed when you switch the background off, forget the watch or switch
  watches. It sends nothing off the phone and uses only the Bluetooth permissions already listed here.
- **Foreground service (connected device)**: while live heart rate runs or the watch connection is kept for forwarding.
- **Biometrics**: only for the app lock, if you switch it on.
- **Health Connect**: only the types you allow. Cercis reads steps, sleep, weight and blood pressure, and writes exercise, distance and
  calories, and since v1.43.0 an activity's heart rate if you allow that one too (optional). It does not read heart rate, HRV, SpO2, active calories or exercise sessions from Health Connect.
- **Photos/files**: only when you choose a file to import or a place to save a backup/export.

### Deleting your data

*Settings → Your data → Delete all data* empties the SQLite database (including activities, tracks, body weight, water, blood pressure,
sleep, reports and imported files) and clears the journal, shoes, plan, race goal, weekly goals, maximum heart rate,
work-outs, sync log, Health Connect bookkeeping and nudge-sent record. It keeps your keys/tokens, onboarding answers,
theme/language, app lock and device switches; keys have their own remove buttons. Uninstalling the app deletes everything it
stored, including keys.

Files you exported or backed up yourself are yours to delete. Data at an AI provider, Garmin or Oura is theirs: use their
own tools to delete it. The in-app page states the same scope, and a test covers each category.

### What the project knows about you

Nothing. GitHub hosts the code and releases and sees who downloads them, as it does for any repository. If you open an
issue, what you write there is public; use *Share diagnostics* (it shows the report first and leaves out keys, tokens, names,
health values and routes) and describe the rest in words.

### Changes and contact

Changes to this statement are part of the release that changes them and show in the changelog. Questions: an issue on the
repository, or the private report route in [SECURITY.md](../SECURITY.md) for a security problem.

## Nederlands

**Kort.** Cercis heeft geen server van ons, geen account van ons, geen reclame, geen statistieken en geen
crashrapporten. Je gegevens blijven op je telefoon tenzij jij een bron, een aanbieder of een bestandsexport aanzet. Elk
verzoek naar buiten begint met iets wat jij deed. De **GitHub-versie** heeft een in-app-updater; de **winkelversie**
heeft geen updater, geen installatietoestemming en geen FileProvider.

### Wat er wordt bewaard, en waar

- **SQLite** (`openconnect.db`): activiteiten met hun gps-route, dagcijfers, slaap, gewicht, water, bloeddruk, verslagen, samples en
  geïmporteerde horlogebestanden, plus oudere Oura-, WHOOP- en Hume-rijen. Sinds v1.65.0 houdt een activiteit van een horloge ook
  het Training Effect en de belasting van het horloge en, als je ze op het horloge beantwoordde, hoe zwaar het voelde en hoe je je voelde. Sinds v1.66.0 houdt een krachttraining van een
  horloge zijn sets: de oefening, herhalingen, het gewicht en de tijd van elke set. Sinds v1.67.0 houdt een zwembadtraining van een
  horloge zijn banen (de tijd, slagen en slag van elke baan, en de pauzes) en de lengte van het bad. Sinds v1.68.0 houdt een activiteit van een
  horloge de ronden die het vastlegde: de tijd, afstand, hartslag, het vermogen, de klim en de soort stap van elke ronde. Sinds v1.69.0 houdt het ook de
  verstreken tijd, de tijd in beweging, de topsnelheid, de daling en de temperatuur van het horloge. De database staat in de privéopslag van de app;
  geen andere app kan hem lezen.
- **Gewone instellingen**: het dagboek, schoenen, trainingsplan, wedstrijddoel, weekdoelen, maximale hartslag, work-outs,
  het synchronisatielogboek, de Health Connect-administratie, de lijst met apps die meldingen mogen doorsturen, het adres
  en de naam van het horloge, het laatste weer dat naar het horloge is gestuurd (temperatuur, hemel en tijd; nooit de plek die het horloge noemde), en sinds v1.56.0 de plek die je zelf voor het weer koos (een naam en een plek afgerond op ongeveer een kilometer, tot je hem vergeet), en sinds v1.64.0 de hartslaginstellingen die het horloge in zijn nieuwste activiteitsbestand schreef (zijn maximum, drempel en rusthartslag, hoe het zijn zones uitrekent, de begintijd van die activiteit en de naam van het horloge; gelezen uit het bestand op de telefoon, nergens heen gestuurd, weg met *Alle gegevens wissen* en niet in de back-up).
- **Versleutelde instellingen** (de eigen AES-256-GCM-kluis van de app, met de Android Keystore; sinds v1.70.0 is de oude
  `EncryptedSharedPreferences` alleen nog een migratietrugval): AI-sleutels, je Garmin-sleutel en Oura
  client-id/geheim/tokens. Is veilige opslag niet beschikbaar, dan wordt een sleutel niet bewaard.
- **Alleen in geheugen**: het coachgesprek en een korte sporenlijst van doorgestuurde meldingen (maximaal 150 regels, met
  appnamen en beslissingen, zonder meldingstekst) en, alleen terwijl *Live stappen* aan staat (sinds v1.57.0), de stappen die je horloge het laatst meldde, en, alleen terwijl *Meer live waarden* aan staat (sinds v1.58.0), de nieuwste calorieën, verdiepingen, Body Battery-lading en ademhaling die het meldde, en de horlogecontrole (sinds v1.59.0: per horlogefunctie alleen hoe ver ze kwam en wanneer, plus de regel waarmee het horloge zijn model en software noemt; geen regel van het logboek zelf), en de lijst van Connect IQ-apps op het horloge (sinds v1.60.0, pas als je op *Toon de apps* drukt: per app de naam, de soort, de versie en de grootte en de vrije ruimte, zoals het horloge ze meldt; gevraagd via Bluetooth, niets gaat de telefoon uit, en het logboek telt alleen de apps), en wanneer het horloge het laatst om een synchronisatie vroeg en wat daarvan kwam (sinds v1.61.0: alleen het tijdstip en de afloop; het verzoek noemt alleen soorten bestanden), en het verschil met UTC dat het horloge kreeg toen het de tijd vroeg (sinds v1.62.0: geen plaats en geen naam van een tijdzone). Alles is weg als het app-proces stopt.
- **App-cache (alleen GitHub-versie)**: een gedownloade en met SHA-256 gecontroleerde update-APK, tot Android hem
  installeert of de cache wordt leeggemaakt. De winkelversie downloadt nooit een update.
- De cloudback-up en toestelovername van Android staan voor deze app **uit**. De app schrijft geen gezondheidsgegevens in
  een Google-back-up.

Een back-up of “Alles exporteren”-bestand dat **jij** maakt, is een gewoon bestand waarvan jij de plek kiest. Een back-up
bevat nooit sleutels. Behandel zo'n bestand als gevoelig: wie het heeft, kan je geschiedenis lezen.

### Waar gegevens heen kunnen

Alleen de onderwerpen hieronder, alleen als je ze gebruikt, en alleen via HTTPS (behalve het horloge en Health Connect: dat
zijn lokale radio- of toestelverbindingen):

| Onderwerp | Wanneer | Waar | Wat gaat er heen | Wat komt er terug |
|---|---|---|---|---|
| **Garmin-account** | je voegt je eigen Garmin-sleutel toe en synchroniseert | `personal.connectapi.garmin.com` | je Garmin-API-sleutel (voor een bearer-token), het bearer-token, de datumperiode en een activiteit-id | dagoverzichten, slaap, stappen, stress, Body Battery, HRV, activiteiten en FIT-bestanden |
| **Oura Ring** | je koppelt Oura en synchroniseert | `cloud.ouraring.com` (inloggen in de browser), `api.ouraring.com` | client-id en geheim van je eigen Oura-app, PKCE-state/challenge/verifier, de OAuth-code of refresh-token, access-token, datumperiode en paginatoken | access/refresh-tokens, slaap, readiness, activiteit, SpO2, work-outs en ringbatterij |
| **Claude** | je voegt een Claude-sleutel toe en vraagt een verslag, coachantwoord of sleutelcontrole | `api.anthropic.com` | je sleutel (header), model, systeemprompt, de begrensde feiten, de coachvraag/geschiedenis en de rapporttaal | de gegenereerde tekst |
| **Gemini** | hetzelfde met een Gemini-sleutel | `generativelanguage.googleapis.com` | dezelfde feiten, vraag/geschiedenis en taal, met je Gemini-sleutel | de gegenereerde tekst |
| **GitHub-updates** (alleen GitHub-versie) | je opent *Instellingen → Updates* en controleert/downloadt | `api.github.com`, `github.com` en GitHubs assetservice `objects.githubusercontent.com` (de download verwijst daarheen) | een GET voor de nieuwste releaselijst, daarna een GET voor de APK en de `.sha256`; geen account, token of gezondheidsdata | release-JSON, APK en checksum. GitHub ziet je netwerkadres en user-agent zoals elke website |
| **Meldingen op het horloge** | je zet het aan en Android levert een melding | je horloge, via Bluetooth | melding-id, app-id/naam, titel, tekst/big text, subtitel, tijd, categorie en wegklikvlag | niets; de melding gaat niet naar een server |
| **Agenda op het horloge** (sinds v1.42.0, uit tenzij je het aanzet en toegang tot je agenda geeft) | het verbonden horloge vraagt om de agenda | je horloge, via Bluetooth | titel, plaats, begin, einde en "hele dag" van je afspraken van vandaag en morgen; nooit de beschrijving, organisator, gasten of herinneringen | niets; er wordt niets bewaard en er is geen server bij betrokken |
| **Muziek op het horloge** (sinds v1.45.0, uit tenzij je het aanzet) | het muziekscherm van het verbonden horloge is open, of wat er speelt verandert | je horloge, via Bluetooth | titel, artiest, album en lengte van wat er speelt, de naam van de app die het speelt (sinds v1.52.0), of het speelt, waar het is en het mediavolume; titel, artiest, album en appnaam alleen met toegang tot meldingen | niets; de knoppen van het horloge bedienen alleen de speler op de telefoon, er wordt niets bewaard en er is geen server bij betrokken |
| **Weer op het horloge** (sinds v1.51.0, uit tenzij je het aanzet) | het verbonden horloge vraagt om weer, voor zijn weerwidget | `api.open-meteo.com` en, voor het zoeken van een plaats, `geocoding-api.open-meteo.com`, daarna je horloge via Bluetooth. Het horloge kan ook een van Garmins eigen weerservers noemen (`api.gcs.garmin.com`, `api.gcs.garmin.cn`, `cache.dciwx.com`); de telefoon beantwoordt dat zelf en benadert die namen nooit | naar Open-Meteo: de plek die het horloge noemt (of, sinds v1.56.0, als het er geen noemt, de plek die je koos), afgerond op ongeveer een kilometer (breedte- en lengtegraad in het adres); geen account, sleutel of andere identificatie. Sinds v1.56.0, alleen als je op *Zoeken* tikt onder *Plek voor het weer*: de naam die je typte en de taal van de app, naar het zoeken. Naar het horloge: temperatuur, hemel, wind, vochtigheid, luchtdruk, uv-index en verwachting | de verwachting als JSON, en bij een zoekopdracht hooguit vijf plaatsen (naam, regio, land en positie). Open-Meteo ziet je netwerkadres en user-agent zoals elke website. Het logboek zegt alleen "met een plek" of "zonder plek" en nooit de plek; het laatst gestuurde weer (temperatuur, hemel, tijd) en de plek die je koos staan in de instellingen |
| **Work-outs naar het horloge** | je drukt op verzenden | je horloge, via USB (een FIT-bestand in `GARMIN/NewFiles`) of, sinds v1.55.0, via Bluetooth | de work-outs als FIT-bestanden: de geplande lopen van de komende zeven dagen en de work-outs die je zelf maakte, alleen naar je horloge | niets; er is geen server bij betrokken en er wordt niets bewaard. Over Bluetooth zegt het logboek de grootte, het percentage en hoe het afliep, nooit wat er in de bestanden staat |
| **Routes naar het horloge** (USB sinds v1.39.0, Bluetooth sinds v1.54.0) | je drukt op verzenden voor een gekozen route of het spoor van een opgenomen run | je horloge, via USB of Bluetooth | de punten van de route (breedte, lengte, hoogte) en haar naam als FIT-parcours, alleen naar je horloge | niets; er is geen server bij betrokken en er wordt niets bewaard. Het logboek zegt de grootte, het percentage en hoe het afliep, nooit wat er in het bestand staat |
| **Live stappen van het horloge** (sinds v1.57.0, uit tenzij je het aanzet) | het verbonden horloge meldt de stappen die het telde | je horloge, via Bluetooth | er gaat niets uit; een verzoek om de realtime-stappendienst van het horloge gaat één keer per verbinding, en de stappen en het dagdoel komen binnen | de stappen van vandaag en het doel, getoond op de horlogekaart. Alleen in het geheugen: niet in de instellingen of de database bewaard, er is geen server bij betrokken, en het logboek zegt dat de dienst loopt, nooit hoeveel stappen |
| **Meer live waarden van het horloge** (sinds v1.58.0, uit tenzij je het aanzet) | het verbonden horloge meldt zijn calorieën, verdiepingen, Body Battery-lading en ademhaling | je horloge, via Bluetooth | er gaat niets uit; een verzoek om elk van de vier realtime-diensten gaat één keer per verbinding, en de waarden komen binnen | de nieuwste van elke waarde, getoond op de horlogekaart met het tijdstip waarop de telefoon hem hoorde. Alleen in het geheugen: niet in de instellingen of de database bewaard, er is geen server bij betrokken, en het logboek zegt dat een dienst loopt, nooit wat hij mat |
| **Horloge en live hartslag** | je leest een horloge of start live hartslag | je horloge, via USB, een map of Bluetooth | er gaat niets uit; FIT-bestanden en hartslagmetingen komen binnen | activiteiten, dagcijfers, slaap, stress, Body Battery, SpO2, HRV en live hartslag |
| **Health Connect** | je zet het aan en geeft soorten toestemming | alleen op deze telefoon | training, afstand en calorieën als je een activiteit opslaat, en sinds v1.43.0 de hartslag ervan (één meting per vijf seconden) als je dat toestaat | stappen, slaap, gewicht en bloeddruk, alleen waar Cercis nog niets heeft |
| **Bestanden die jij kiest** | je importeert, maakt een back-up, exporteert alles of deelt diagnostiek | een bestand of app die jij kiest | een FIT/GPX/TCX/gzip/ZIP-import, een back-up, een export of de diagnosetekst | een bestand dat jij kiest; geen server |
| **Sleutels en app-vergrendeling** | je bewaart een sleutel of zet de vergrendeling aan | alleen op deze telefoon | niets | niets; sleutels blijven in de Keystore-opslag |
| **Tasker en Home Assistant** (sinds v1.30.0, uit tenzij je het aanzet) | de app opent of er komen nieuwe gegevens binnen, en de cijfers zijn veranderd | andere apps op deze telefoon die luisteren naar de broadcast `nl.tufein.openconnect.SUMMARY`; Home Assistant stuurt hem door naar je eigen server | stappen, rusthartslag, HRV, Body Battery, paraatheid, slaapminuten en -score, het advies van vandaag, de kilometers en activiteiten van deze week, en sport, start, afstand en duur van je laatste activiteit ([docs/AUTOMATION.md](AUTOMATION.md)); nooit namen, routes, het journaal of sleutels | niets; Cercis neemt geen opdrachten aan |
| **Je eigen server** (sinds v1.31.0, uit tenzij je het instelt) | na een synchronisatie die iets nieuws bracht, of *Nu versturen* | je eigen OpenConnect-server, op het HTTPS-adres dat je typte ([docs/HOME-SERVER.md](HOME-SERVER.md)) | het telefoontoken dat je typte (`Authorization: Bearer`), je activiteiten met routes, je dagen en je nachten in het open formaat; nooit het journaal, notities, de tekst van je work-outs of andere sleutels | hoeveel activiteiten nieuw waren en hoeveel er al stonden |
| **Verwijderde WHOOP en Hume** | je opent een oude installatie | alleen op deze telefoon | niets; die integraties draaien niet meer | oude rijen die al op de telefoon stonden |

**AI-feiten, precies.** De JSON naar Claude of Gemini kan bevatten: activiteitsnamen, sport, datum, duur, afstand,
tempo/snelheid, hartslag, hoogtemeters, calorieën, apparaat, kilometersplits en hartslaghelften; week-/maand-/jaartotalen
met stappen, slaap, stress, Body Battery en rusthartslag; en voor de coach de planweken met geplande/werkelijke afstand en
het huidige voorstel. Er zitten **geen** gps-punten of route, dagboek, notities, je eigen work-outtekst, contacten, agenda
of een andere sleutel dan de aanbiedersleutel in de header in. Splits en hartslaghelften zijn afgeleid van een track; de app
zegt dat eerlijk in plaats van “nooit iets van je route”.

**Meldingstekst, precies.** Android geeft de notification listener alle meldingen van alle apps; de app leest titel, tekst
en metadata en laat doorlopende, gegroepeerde, alleen-lokale, oproep-, lage-importantie- en niet-storenmeldingen vallen. Dan
gelden je appkeuzes en de tekst-verbergen-schakelaar. Maximaal 16 teksten wachten maximaal twee minuten in het geheugen
terwijl een horloge opnieuw verbindt. Niets wordt in de database, het synchronisatielogboek of op een server gezet. De
sporenlijst in het geheugen bevat alleen appnamen en beslissingen.

Wat een AI-aanbieder, Garmin of Oura met het ontvangene doet, valt onder de voorwaarden van die aanbieder, die je accepteerde
toen je de sleutel of het account maakte. Voeg je geen AI-sleutel toe, dan schrijft een sjabloon op de telefoon de
verslagen en wordt er geen AI-aanbieder aangeroepen.

### Wat nooit de telefoon verlaat

Gps-punten en routes worden nooit geüpload; ze worden alleen lokaal bewaard en naar een horloge of Health Connect gestuurd
als jij dat vraagt. Het dagboek, notities en je eigen work-outtekst gaan nooit naar Garmin, Oura of een AI-aanbieder.
Sleutels komen nooit in een URL, rapporttekst of back-up; elke aanbiedersleutel reist alleen in zijn eigen
authenticatieheader. De app leest je contacten of agenda niet en verzamelt niet voor zichzelf je locatie.

### Rechten, en waarom

- **Internet**: alleen voor de diensten in de tabel hierboven.
- **Pakketten installeren (alleen GitHub-versie)**: de updater vraagt Android de gedownloade en gecontroleerde APK te
  installeren; Android vraagt het jou. De winkelversie vraagt deze toestemming niet aan.
- **Meldingen**: aansporingen, live hartslag en de melding die zichtbaar is tijdens doorsturen.
- **Toegang tot meldingen**: alleen als je *Meldingen op het horloge* aanzet. De app leest wat Android aflevert om de
  gekozen meldingen naar je horloge te sturen. Je kunt de toegang in Android altijd intrekken. Sinds v1.45.0 gebruikt
  *Muziekbediening op het horloge* dezelfde toegang, als die er is, om te zien welke speler wat speelt; zonder werken de
  muziekknoppen van het horloge nog steeds als mediatoetsen.
- **Agenda** (`READ_CALENDAR`, sinds v1.42.0): alleen als je *Agenda op het horloge* aanzet; Android vraagt het eerst.
  Cercis leest je afspraken van vandaag en morgen als het horloge erom vraagt en geeft ze aan het horloge, verder niets.
  Weiger je, dan krijgt het horloge een lege agenda.
- **Bluetooth / apparaten in de buurt**: om met een horloge of hartslagband te praten. Op Android 11 en ouder vraagt het
  systeem ook de locatietoestemming voor Bluetooth-scannen; de app leest je locatie nooit. Sinds v2.4.0 kan, als je het
  horloge onder de achtergrondschakelaar koppelt (*Koppel voor achtergrondsynchronisatie*, Android 13 of nieuwer),
  Android's CompanionDeviceManager de app laten synchroniseren als het horloge in de buurt komt, ook met de app gesloten;
  de koppeling staat alleen op de telefoon (het adres van het horloge en Androids id voor de koppeling) en verdwijnt als
  je de achtergrond uitzet, het horloge vergeet of van horloge wisselt. Ze stuurt niets van de telefoon en gebruikt alleen
  de Bluetooth-rechten die hier al staan.
- **Voorgrondservice (verbonden apparaat)**: zolang live hartslag loopt of de horlogeverbinding voor doorsturen open blijft.
- **Biometrie**: alleen voor de app-vergrendeling, als je die aanzet.
- **Health Connect**: alleen de soorten die je toestaat. Cercis leest stappen, slaap, gewicht en bloeddruk, en schrijft training,
  afstand en calorieën, en sinds v1.43.0 de hartslag van een activiteit als je die ook toestaat (optioneel). Het leest geen hartslag, HRV, SpO2, actieve calorieën of trainingen uit Health Connect.
- **Foto's/bestanden**: alleen als je een bestand kiest om te importeren of een plek om een back-up/export te bewaren.

### Je gegevens wissen

*Instellingen → Jouw gegevens → Alle gegevens wissen* maakt de SQLite-database leeg (inclusief activiteiten, tracks,
gewicht, water, bloeddruk, slaap, verslagen en geïmporteerde bestanden) en wist het dagboek, schoenen, plan, wedstrijddoel, weekdoelen,
maximale hartslag, work-outs, synchronisatielogboek, Health Connect-administratie en de nudge-administratie. Sleutels/tokens,
onboarding-antwoorden, thema/taal, app-vergrendeling en apparaatschakelaars blijven staan; sleutels hebben hun eigen
verwijderknoppen. De app verwijderen wist alles wat hij bewaarde, sleutels inbegrepen.

Bestanden die je zelf exporteerde of als back-up bewaarde, zijn aan jou om te wissen. Gegevens bij een AI-aanbieder, Garmin
of Oura zijn van hen: gebruik hun eigen hulpmiddelen om ze te wissen. De pagina in de app zegt hetzelfde, en een test dekt
elke categorie.

### Wat het project over jou weet

Niets. GitHub host de code en de releases en ziet wie ze downloadt, zoals bij elke repository. Open je een issue, dan is wat
je daar schrijft openbaar; gebruik *Diagnose delen* (je ziet het rapport eerst; sleutels, tokens, namen, gezondheidswaarden
en routes blijven eruit) en beschrijf de rest in woorden.

### Wijzigingen en contact

Wijzigingen aan deze verklaring horen bij de release die ze verandert en staan in de changelog. Vragen: een issue op de
repository, of de privé-meldroute in [SECURITY.md](../SECURITY.md) voor een beveiligingsprobleem.
