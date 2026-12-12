# iOS Phase 0 — voorbereiding

Plan: *Cercis on iOS: direct Garmin watch sync, Watch + Today, no cloud*
(plan-id `a547fd22-7cae-4250-a4cc-aa8fad0f01f5`).

Dit document is de voorbereiding van **Phase 0** uit dat plan: de
KMP-slice-inventaris (stap 1 en 4 van Phase 0) en het proefprotocol voor de
gebruiker (stap 1, 2 en 3 van Phase 0, plus de deelvragen).

**Niets in dit document of in `ios/Spike/` is geverifieerd.** Deze workspace heeft
geen Xcode, geen Swift en geen Java: er is geen iOS-code gebouwd, er is geen
Gradle-test gedraaid en er is geen horloge aangesloten. Alles hieronder is
voorbereiding, geen bewijs. De Mac-proef in sectie 3 is de eerste echte test.

---

## 1. Wat er in deze beurt is veranderd

| Bestand | Wat het is |
| --- | --- |
| `docs/IOS-PHASE0.md` | Dit document: slice-inventaris en proefprotocol. |
| `ios/Spike/CercisSpike/ContentView.swift` | De app-entry van de spike (`@main`, SwiftUI). |
| `ios/Spike/CercisSpike/GarminSpike.swift` | De CoreBluetooth-logger: scan, connect, discover, notificaties, fouten. |
| `ios/Spike/CercisSpike/MultiLink.swift` | De UUID's van Garmin's multi-link-service en de karakteristiek-paren. |
| `ios/Spike/CercisSpike/Log.swift` | De append-only log (console + bestand). |
| `ios/Spike/README.md` | De Xcode-stappen voor de gebruiker, per stap. |

Er is **niets** gewijzigd in `android/`, er is geen dependency toegevoegd, er is
geen versie-nummer aangeraakt en er is bewust **geen** `.xcodeproj` geschreven
(zie paragraaf 2.3).

De Kotlin-versie in de repo is **2.4.21** (`android/build.gradle.kts`). Die is
belangrijk voor de slice: `kotlin.uuid.Uuid` en `kotlin.time.Instant` zijn pas
stabiel vanaf Kotlin 2.4 resp. 2.3, en `kotlin.AutoCloseable` vanaf 2.0. Met
2.4.21 zijn alle drie beschikbaar, dus de vervangingen in paragraaf 2.2 zijn
alleen mogelijk zonder extra dependency.

---

## 2. Slice-inventaris

### 2.1 De vraag die de inventaris beantwoordt

`GarminBleSession` is een Android-vrije klasse: het praat over een
`GarminBlePipe` (`fun interface { fun write(packet: ByteArray) }`) en levert
inkomende pakketten via `onNotification(packet: ByteArray)`. Dat is precies de
vorm die een Swift-laag over CoreBluetooth kan bedienen: Kotlin/Native levert de
`write` aan Swift, Swift levert de notificaties terug.

Voor Phase 0 stap 4 (*"Build the smallest KMP slice needed by GarminBleSession
(Framing, COBS, Gfdi, MultiLink, ProtoWire, session, plus temporary weather/clock
shims)"*) is dus nodig:

- de **protocolkern** (`core/watch/ble/`), zonder Android- en zonder netwerktypes;
- een **klok- en zone-shim** (`java.time.Instant` / `java.time.ZoneId`);
- een **weer-shim** (de `Weather`-types uit `core/weather/Weather.kt`), want
  `GarminBleSession` heeft een `PhoneWeather`-poort en een `WeatherPlace`-poort in
  zijn constructor en velden.

Alles daadwerkelijk buiten de slice (notificaties, muziek, kalender, upload,
live-statistieken) is optioneel: het zijn velden op de sessie die in v1 leeg
blijven, maar ze zitten **in dezelfde klasse** en dus in dezelfde bron. Daar is
keuze nodig; zie 2.5.

### 2.2 Per bestand: JVM-afhankelijkheden en hun kleinste vervanging

De tabel noemt per bestand in `android/core/src/main/kotlin/nl/tufein/openconnect/core/watch/ble/`
wat er JVM-specifieks is en wat de kleinste vervanging is. "Kleinste vervanging"
betekent: zo weinig mogelijk code verandert, zo weinig mogelijk nieuwe
dependencies.

| Bestand | JVM-afhankelijkheid | Kleinste vervanging | Blijft JVM-only? |
| --- | --- | --- | --- |
| `Framing.kt` | `java.io.ByteArrayOutputStream` (in `Cobs.encode` / `Cobs.decodeBody`) | Een `ByteArray`-buffer met een eigen `pos`-teller, of `okio.Buffer`. `ByteArrayOutputStream` is al in de Kotlin-stdlib te vervangen door `ByteArray` + `copyOf`, maar de `write(byte, off, len)`-vorm van `Cobs.encode` schrijft in blokken — een `MutableList<Byte>` of een `ByteArray` met `writeAt` volstaat. **Geen dependency nodig.** | nee |
| `Framing.kt` | `GarminCrc` (eigen tabel, geen java) | niets | nee |
| `MultiLink.kt` | `java.util.UUID` | `kotlin.uuid.Uuid` (**stabiel sinds Kotlin 2.4**; `Uuid.parse()` / `Uuid.toString()`). Het plan gaat uit van Kotlin 2.4.21, dus dat kan. **Let op:** `Uuid` heeft waarde-semantiek, geen identiteit; de code gebruikt de UUID's alleen als constante en als sleutel, dus dat is veilig. Op JVM is er `Uuid.toJavaUuid()`. | nee |
| `MultiLink.kt` | `java.nio.ByteBuffer` + `ByteOrder.LITTLE_ENDIAN` (in `management()` en `parseManagement()`) | Een kleine `LittleEndianBytes`-helper in `commonMain` (of `okio`-buffer). De reads zijn `u8`, `u16`, `u64` op vaste offsets — een handgeschreven cursor is ~40 regels en vermijdt een dependency. | nee |
| `MultiLink.kt` | `java.util.concurrent.ScheduledExecutorService` / `Executors` (in `ExecutorScheduler`) | `ExecutorScheduler` is **de JVM-implementatie** van de `Scheduler`-interface en blijft in `jvmMain`. In `commonMain` komt een `Scheduler` die op `kotlinx.coroutines` `CoroutineScope` + `delay` leeft (of, in Phase 0, een `expect/actual`). | **ja** (`ExecutorScheduler` → `jvmMain`) |
| `MultiLink.kt` (`MlrChannel`) | `@Volatile` | `kotlin.concurrent.Volatile` (in `commonMain`, sinds Kotlin 1.9). | nee |
| `Gfdi.kt` | `java.nio.ByteBuffer` (encode/parse van het bericht) en `java.io.ByteArrayOutputStream` (in `GfdiWriter` en `GfdiReader.nullTerminatedString`) | Zelfde byte-helpers als hierboven: één `LittleEndianWriter` en één `LittleEndianReader` in `commonMain`, gebruikt door `Gfdi`, `MultiLink`, `GarminWeather` en `GarminLiveSteps`. | nee |
| `Gfdi.kt` | `java.time.Instant` (in `GarminDirectoryEntry.date` en `GfdiOut.currentTime`) en `java.time.ZoneId` (in `GfdiOut.currentTime`) | `kotlin.time.Instant` (**stabiel sinds Kotlin 2.3**; het plan gaat uit van 2.4.21) voor het moment, en voor de zone een **seam**: `GfdiOut.currentTime` vraagt de zone-offset en de twee volgende zonetransities. Op JVM blijft `java.time.ZoneId` (met `Instant.toJavaInstant()`); op iOS is er geen zonetabellen-API zonder extra dependency, dus Phase 0 gebruikt een shim: de offset en de transities komen uit een `expect`-functie die op iOS de *device*-zone via `NSTimeZone` leest. **Zie 2.4.** | de JVM-adapter blijft JVM-only |
| `Gfdi.kt` (`GarminDeviceInfo.recognised`) | `nl.tufein.openconnect.core.watch.GarminDevices` | `GarminDevices.kt` gebruikt `java.text.Normalizer`. Dat is **JVM-only** (geen equivalent in de Kotlin-stdlib). Kleinste vervanging: een `expect fun normalise(name: String): String` met een JVM-`actual` die `java.text.Normalizer` gebruikt en een iOS-`actual` die de Unicode-normalisatie op de macronormalise-vorm doet; de tabel `GarminModelTable` zelf is zuiver Kotlin en verhuist gewoon mee. Zonder deze shim kan de sessie het model niet herkennen — dat is een *logregel*, geen functie. | de `Normalizer`-adapter blijft JVM-only |
| `ProtoWire.kt` | `java.io.ByteArrayOutputStream` | `ByteArray`/`MutableList<Byte>`; geen dependency. | nee |
| `GarminProtobuf.kt` | geen `java.*` buiten `Charsets.UTF_8` (`kotlin.text.Charsets` is al multiplatform) | niets | nee |
| `GarminUpload.kt` | geen (controleer: alleen eigen bytes) | niets | nee |
| `WatchFeatureCheck.kt` | geen (zuiver Kotlin; leest alleen logregels) | niets | nee |
| `GarminSyncRequest.kt` | geen | niets | nee |
| `GarminFindWatch.kt` | geen | niets | nee |
| `GarminLiveSteps.kt` | `java.nio.ByteBuffer` | dezelfde byte-helper | nee |
| `GarminLiveStats.kt` | geen | niets | nee |
| `GarminInstalledApps.kt` | `java.io.ByteArrayOutputStream` | `ByteArray`-buffer | nee |
| `GarminMusic.kt` | `java.util.Locale` | `kotlin.text.Locale` bestaat niet. Kleinste vervanging: een `expect fun platformLocale(): String` (commonMain) met `actual` op JVM (`java.util.Locale.ROOT.language`) en straks op iOS (`Locale.current` uit Foundation); de aanroepers gebruiken alleen de taalcode | de JVM-adapter blijft JVM-only |
| `GarminCalendar.kt` | `java.time.Instant`, `java.time.ZoneId` | `kotlin.time.Instant` + de zone-seam uit 2.4 | de JVM-zone-adapter blijft JVM-only |
| `GarminNotifications.kt` | `java.time.Instant`, `java.time.ZoneId`, `java.time.format.DateTimeFormatter` | `kotlin.time.Instant`; `DateTimeFormatter` → `kotlinx-datetime` `LocalDateTime.Format`, of (in v1) de notificaties blijven buiten de slice. **In v1 zijn notificaties niet in scope** (plan: "Geen notificaties/muziek naar het horloge"), dus dit bestand hoeft in de Phase 0-slice helemaal niet mee. | **ja, in v1** (blijft in `jvmMain` of komt niet mee) |
| `GarminWeather.kt` | `java.nio.ByteBuffer`, `java.io.ByteArrayOutputStream`, `java.time` (via `Weather`), `WeatherService` | byte-helpers; de weer-types komen uit `core/weather/Weather.kt`, dat `java.time.ZoneId` gebruikt → `kotlin.time.ZoneId` bestaat niet als openbare API; op iOS is de zone een seam (2.4). | de JVM-zone-adapter blijft JVM-only |
| `GarminWeatherHttp.kt` | `kotlinx.serialization.json.*` (al multiplatform), `java.net.URI`, `java.net.URLDecoder`, `java.util.zip.GZIPOutputStream`, `java.io.ByteArrayOutputStream`, `java.nio.ByteBuffer` | `URI` → een eigen mini-parser of `okhttp`'s `HttpUrl`; `URLDecoder` → `java.net.URLDecoder` heeft geen kotlin equivalent, maar de strings zijn Garmin-URL's: `kotlinx-io` of handmatig `%XX`-decoden; `GZIPOutputStream` → `okio` (`GzipSink`) of blijft JVM-only | **ja**: dit bestand hoort bij het netwerk en hoort in v1 sowieso niet in de iOS-app (plan: "no network calls in v1") |
| `GarminBleSession.kt` | `java.util.concurrent.CompletableFuture` (`readyFuture`, `batteryFuture`, `heartRateReady`, `Transfer.result`, `UploadRun.result`, `flagAck`) en `java.util.concurrent.Executors` (de `weatherWorker`) | **Dit is de kern van de vervanging.** Zie 2.3. | de JVM-adapters blijven JVM-only |
| `GarminBleSession.kt` | `java.time.Instant` / `java.time.ZoneId` (`now`, `zone`, `calendar`) | `kotlin.time.Instant` + zone-seam (2.4) | de JVM-adapter blijft JVM-only |
| `GarminBleSession.kt` | `java.util.Random` (één regel, in `upload`) | `kotlin.random.Random` | nee |
| `GarminBleSession.kt` | `java.util.concurrent.atomic.AtomicLong` (`messagesIn`) | `kotlin.concurrent.AtomicLong` is **Native-only** (sinds Kotlin 1.9); op JVM is het `java.util.concurrent.atomic.AtomicLong`. In `commonMain` is er dus geen gedeelde naam — de kleinste oplossing is een `expect class Counter` (of `expect fun AtomicLong`) met een JVM- en een Native-`actual`, of: houd het veld `Long` en werk het bij onder de bestaande `lock`. `kotlinx.atomicfu` is niet nodig. | de JVM-`actual` blijft JVM-only |
| `GarminBleSession.kt` | `java.io.IOException` (alleen in `GarminBleWatchSource.read`) | `kotlin.io.IOException`? Bestaat niet; `IOException` is een JVM-type. De `WatchSource`-interface gebruikt `IOException` als signaal. Kleinste vervanging: een eigen `WatchReadException` in `commonMain` (of `kotlinx-io`), of de interface blijft JVM-only. | **de `WatchSource`-interface blijft JVM-only in Phase 0** |
| `GarminBleSession.kt` | `System.currentTimeMillis()`, `System.nanoTime()` | `kotlin.time.Clock.System.now()` (Common sinds Kotlin 2.3) voor de muurklok en `kotlin.time.TimeSource.Monotonic.markNow()` voor de monotone timer die de idle-timeout meet | nee |
| `GarminBleSession.kt` | `AutoCloseable` (`startHeartRate`, `musicWatch`) | `kotlin.AutoCloseable` — **die is al multiplatform** (sinds Kotlin 2.0 `kotlin.AutoCloseable`; op JVM is het `java.lang.AutoCloseable`) | nee |
| `GarminBleWatchSource.kt` | `java.time.ZoneOffset`, `java.time.format.DateTimeFormatter` (`STAMP` voor de bestandsnaam) | `kotlinx-datetime`: `LocalDateTime.Format { year(); monthNumber(); … }` en dan `.format(instant.toLocalDateTime(TimeZone.UTC))`, of de JVM-adapter uit 2.4. In v1 is de bestandsnaam Swift-side; de bron blijft Kotlin. | de JVM-adapter blijft JVM-only |
| `GarminBleWatchSource.kt` | `java.io.IOException` | zie hierboven | **JVM-only in Phase 0** |
| `GarminBleWatchSource.kt` | `core.watch.WatchSource`, `WatchFileInfo`, `WatchFolder` (uit `WatchSync.kt`) | `WatchSync.kt` hangt aan `core.Repository` en `core.formats.Formats` — dat is de hele app-laag. | **JVM-only in Phase 0** |

### 2.3 De twee moeilijke stukken: `CompletableFuture` en de scheduler

`GarminBleSession` gebruikt `CompletableFuture` op zes plekken en `Executors`
op twee:

| Gebruik | Waar | Kleinste vervanging |
| --- | --- | --- |
| `readyFuture` | `awaitReady(timeoutMs)` | Een `suspend`-functie `awaitReady()` die op een `CompletableDeferred` wacht. Maar `awaitReady` wordt nu *blocking* aangeroepen vanuit `AndroidGarminBleLink.establish()`, dat in `withContext(Dispatchers.IO)` draait. |
| `batteryFuture` | `awaitBattery(timeoutMs)` | idem. |
| `heartRateReady` | `awaitHeartRate(timeoutMs)` | idem. |
| `Transfer.result` | `download(index)` — een lus die elke 250 ms op de future wacht tot de idle-timeout | idem. |
| `UploadRun.result` | `upload(...)` | idem. |
| `flagAck` | `archive(index)` | idem. |
| `weatherWorker` | `Executors.newSingleThreadExecutor` voor de weer-lookup | In v1 valt het weerpad weg (geen netwerk). |

**Twee mogelijke richtingen, en dit is een keuze die in Phase 0 beslist moet
worden (plan, aanname 5):**

1. **Blijf blocking, draai op een eigen thread.** `GarminBleSession` houdt
   `CompletableFuture`, maar op iOS draait de `await*` op een
   `Worker`/`DispatchQueue` in plaats van de Kotlin-main-thread. Kotlin/Native
   heeft geen `CompletableFuture`; `kotlinx-coroutines` heeft wel
   `CompletableDeferred`, maar dat is een coroutine-type en kan niet vanuit een
   gewone blocking functie worden afgewacht zonder een brug.
2. **Maak de sessie `suspend`.** `awaitReady()`, `awaitBattery()`,
   `download()`, `upload()`, `archive()` worden `suspend`. De JVM-kant blijft
   werken: `AndroidGarminBleLink` draait al in `withContext(Dispatchers.IO)` en
   kan `runBlocking` of gewoon de suspend-versie aanroepen. Dit is de
   schoonste variant en de enige die op Kotlin/Native geen thread-brug nodig
   heeft.

**Advies voor Phase 0:** richting 2 (`suspend`), want de Kotlin/Native-brug naar
Swift is dan een `suspend`-functie die Swift aanroept, en Swift hoeft geen
thread te maken. De `Scheduler` (retries van de MLR-kanaal, de heartbeat) wordt
dan een `Scheduler` op `kotlinx-coroutines` (`CoroutineScope.launch { delay(n); task() }`),
met de huidige `ExecutorScheduler` als `jvmMain`-implementatie.

**Blijft bewust JVM-only** (in Phase 0, en in v1 als dat zo uitvalt):

- `ExecutorScheduler` — de JVM-uitvoering van de `Scheduler`-interface.
- `GarminWeatherHttp.kt` — netwerk (in v1: geen netwerk in de iOS-app).
- `GarminNotifications.kt` — notificaties (in v1 niet in scope).
- `core/watch/WatchSync.kt` (`WatchSource`, `WatchFileInfo`, `WatchFolder`) en
  `core.formats` — de app-laag die de sessie omringt; die komt in Phase 2 terug
  als de Kotlin-repository.
- `core/weather/WeatherService.kt` en `core/weather/OpenMeteo.kt` — netwerk.
- `java.text.Normalizer` in `GarminDevices.kt` — alleen de normaliseer-adapter
  is JVM-only; de tabel zelf verhuist mee.

### 2.4 De zone-seam (en waarom die lastig is)

Drie plekken vragen om een tijdzone met **regels**, niet alleen om een offset:

- `GfdiOut.currentTime(...)` moet de huidige offset en de **twee volgende
  zonetransities** doorgeven (DST).
- `GarminCalendar.range(...)` rekent met "vandaag en morgen" in de lokale zone.
- `GarminWeather.encode(...)` zet de dagen van de voorspelling in de eigen zone
  van de plaats.

`java.time.ZoneId` heeft geen Kotlin/Native-tegenhanger: er is geen zonetabellen
in de Kotlin-stdlib en `NSTimeZone` is een Foundation-type. De kleinste
vervanging is een `expect`-interface in `commonMain`:

```kotlin
// commonMain
expect interface ZoneRules {
    fun offsetSecondsAt(epochSeconds: Long): Int
    fun nextTransitionAfter(epochSeconds: Long): Long?   // null als er geen volgende is
}
```

- **jvmMain:** een adapter over `java.time.ZoneId` (`rules.getOffset(instant)`,
  `rules.nextTransition(instant)`).
- **iosMain:** een adapter over `NSTimeZone` (`secondsFromGMT(for:)` en
  `nextDaylightSavingTimeTransition(after:)`), of — als dat onvoldoende blijkt —
  een vaste-offset-zone met de DST-regels van de horloge-locatie.

In v1 is dat een klein probleem: de iPhone gebruikt zelf de lokale zone, en de
zone is een parameter die de app doorgeeft. De watch vraagt nooit naar een
exotische zone.

### 2.5 Wat de slice **niet** hoeft te bevatten

Het plan zegt "plus temporary weather/clock shims". Dat is goed: in v1 zijn
weer, notificaties, muziek en kalender allemaal buiten scope. De kleinste slice
is daarom:

```
commonMain/…/watch/ble/
    Framing.kt          (Cobs, GarminCrc, CobsStream)
    MultiLink.kt        (UUID's, management-pakketten, MlrChannel, Scheduler-interface)
    Gfdi.kt             (berichten, lezer/schrijver, directory, device info)
    ProtoWire.kt        (protobuf-varints)
    GarminProtobuf.kt   (protobuf-chunks, battery-vraag)
    GarminUpload.kt     (bestanden naar de watch — alleen als de sessie het meeneemt)
    GarminSyncRequest.kt
    GarminFindWatch.kt
    GarminLiveStats.kt / GarminLiveSteps.kt   (real-time; alleen als v1 ze wil)
    GarminBleSession.kt  (de sessie zelf, zonder weer/notificatie/muziek/kalender)
    GarminBleWatchSource.kt (alleen als de bestandsnamen in Kotlin blijven)
```

Plus twee shims:

- een **klok-shim**: `now()` levert `kotlin.time.Instant`, `zone()` levert de
  `ZoneRules` uit 2.4;
- een **weer-shim**: de `Weather`/`WeatherPlace`/`WeatherResult`/`WeatherWords`
  types uit `core/weather/Weather.kt` (zonder `WeatherService` en zonder
  `OpenMeteo`) plus een `WeatherPlace` met alleen `latitude`/`longitude`.

De notificaties, de muziek, de kalender, de upload en het weer blijven in
`jvmMain` staan in de eerste migratie, of worden later toegevoegd als een
`expect/actual`-split. **Dat is een bewuste verkleining van de slice en een
risico om te noteren:** de sessie is één klasse, dus "de sessie meenemen" betekent
"de hele klasse meenemen", inclusief de takken voor weer en notificaties. De
belangrijkste optie is: **de v1-sessie aanmaken als een kleinere klasse**
(`GarminFileSession`) die alleen het bestandsprotocol doet, en de Android
`GarminBleSession` intact laten tot de notificaties ook naar iOS moeten. Dat
houdt de KMP-migratie klein, maar splitst wel gedrag. Dit moet in Phase 1
beslist worden, niet nu.

### 2.6 De test-bytes hergebruiken

`android/core/src/test/kotlin/…/watch/ble/FakeGarminWatch.kt` is een volledige
nep-watch: hij deelt een handle uit, stelt zich voor, levert de directory en
bestanden in stukken en wacht op elke bevestiging. Hij gebruikt
`java.nio.ByteBuffer` en `Executors`, maar verder niets JVM-specifieks.

De kleinste vervanging is dezelfde als hierboven (byte-helpers +
`Scheduler`-interface in plaats van `Executors`). Het bestand is **de
regressietest van de slice**: in `jvmTest` blijft het ongewijzigd (de JVM-tests
zijn de vangnet voor de Android-app), en in `commonTest`/`iosSimulatorArm64Test`
komt een kopie of een gedeelde variant. De `GarminBleSessionTest` (de
grootste van de BLE-tests) gebruikt geen echte Bluetooth, dus hij draait
ongewijzigd op de simulator.

### 2.7 Wat dit nog **niet** dekt

- De opslag- en domeinlaag (`core.Repository`, SQL) — dat is Phase 2.
- `core/formats` (FIT/GPX/TCX) — dat is Phase 2/3.
- De iOS-opslag en het Swift SQLite-driver — Phase 2.
- De echte CoreBluetooth-pipe — Phase 3, met de KMP-slice uit Phase 0 als basis.

---

## 3. Proefprotocol voor de gebruiker (Mac + iPhone + Fenix 8)

Lees eerst `ios/Spike/README.md`; daar staan de Xcode-stappen. Hieronder staat
het *protocol*: wat je doet, in welke volgorde, en wat je terugstuurt.

### 3.1 Voor de proef: wat je nodig hebt

- Een Mac met de nieuwste Xcode (Xcode 16 of later; iOS 17+ SDK).
- Een iPhone met iOS 17 of later, met een **gratis** Apple ID (Personal Team).
- Een Garmin Fenix 8, binnen een meter, **wakker** (het scherm aan).
- Een USB-kabel en een Mac ↔ iPhone-vertrouwen.
- Het horloge in een staat waarin het Bluetooth aan heeft staan.

### 3.2 Stap 0 — noteer de uitgangssituatie (vóór je iets doet)

Noteer, als tekst of foto:

1. **Softwareversie van het horloge**: horloge → *Instellingen → Systeem → Over →
   Softwareversie*. (Het plan gaat uit van 24.20 op de Fenix 8.)
2. **Is het horloge op dit moment met de Android-telefoon gekoppeld?** En is die
   Android-telefoon in de buurt? Dit is beslissend: een horloge kan in het
   algemeen maar met **één** telefoon tegelijk gekoppeld zijn.
3. **Serienummer/MODEL van het horloge** (staat onder *Over*, of op de doos).
4. **De iPhone**: model, iOS-versie.

### 3.3 Stap 1 — bouw en start de spike

Volg `ios/Spike/README.md` § Xcode-stappen (1 t/m 21). Noteer twee dingen
onderweg:

5. **Werkt de Background Modes-capability met een gratis Personal Team?** Xcode
   kan het capability toevoegen of weigeren. Schrijf op wat er gebeurde
   (het scherm *Signing & Capabilities*, en of Xcode een foutmelding gaf).
   Dit is aanname 1 van het plan: **als het niet kan, is v1 foreground-only.**

### 3.4 Stap 2 — route A: het horloge vraagt de telefoon (watch-initiated)

De Garmin-manier: het horloge zoekt een telefoon.

6. Zet het horloge op **Instellingen → Telefoon → Telefoon koppelen** (of
   *Telefoon koppelen* / *Pair Phone*; het heet per firmware verschillend).
7. Houd het horloge in die "zoekt een telefoon"-stand en start in de app
   **Scan for the watch**.
8. **Wacht 60 seconden** en noteer:
   - zag de scan het horloge wel of niet (advertisement gelogd?);
   - vroeg het horloge om bevestiging (een code, een naam, "koppelen met
     iPhone"?) — noteer **letterlijk** wat er op het scherm stond, of maak een
     **foto van het horlogescherm**;
   - maakte de iPhone een **koppelprompt** (het iOS-systeemvak "Allow
     Bluetooth"?), en wat stond erin;
   - verschenen er **foutregels** in het log (`CBError` én `CBATTError`), met welk **domein en codenummer**.
9. **Koppel de Android-telefoon NIET tegelijk** aan het horloge. Als het
   horloge bij "Telefoon koppelen" zegt dat er al een telefoon gekoppeld is,
   noteer dat letterlijk.

### 3.5 Stap 3 — route B: de telefoon vraagt het horloge (phone-initiated)

10. **Annuleer** route A op het horloge (druk op *Terug*/*Annuleren*).
11. Start in de app opnieuw **Scan for the watch**. Zodra het horloge in de
    lijst staat: **Connect to …**.
12. Noteer weer:
    - de **advertisement** die gelogd is (naam, RSSI, Garmin company id
      `0x0087`, productnummer);
    - of de verbinding **op gang** kwam (`connected to …`) of niet
      (`could not connect: …` met domein + code);
    - welke **services** en **characteristics** werden gevonden;
    - welke **MultiLink-paren** bestonden (de logregel `multi-link pairs seen so
      far:`);
    - of de **notificaties** echt aan gingen (de logregel `notifications on … are
      now on`) of niet (`… are now off`, of een fout);
    - het aantal bytes per write (`at most N bytes per write with a response`) —
      dat is het getal dat Phase 3 nodig heeft;
    - of er **notificaties** binnenkwamen (en de eerste bytes in hex);
    - alle **foutregels** (`CBError` én `CBATTError`) met hun **domein en codenummers**.
13. Laat de verbinding **minstens 60 seconden** staan. Een horloge dat eerst
    weigert en later meedoet, is een gebruikelijk patroon.

#### De foutcodes die er toe doen — twee tabellen, niet mengen

CoreBluetooth kent **twee** foutdomeinen met eigen codetabellen. Het log
zet domein + codenummer + naam bij elke fout
(`CBATTError code 5 (insufficientAuthentication): …`, `CBError code 3: …`).
Herken een fout aan **domein + naam**, niet alleen aan het nummer: de
nummers van de twee tabellen overlappen, en ze mengen is precies hoe je
een verkeerde diagnose stelt.

**Tabel A — `CBError.Code`** (domein `CBErrorDomain`; verbindings- en
central-managerfouten; in Swift `error as? CBError`, daarna `.code`):

| Code | Naam | Betekenis hier |
| --- | --- | --- |
| 0 | `unknown` | onduidelijk; noteer de hele regel |
| 1 | `invalidParameters` | de aanroep was fout (onwaarschijnlijk hier) |
| 2 | `invalidState` | de centrale of de verbinding was in een verkeerde toestand |
| 3 | `notConnected` | de verbinding was al weg |

Daarnaast kent `CBError.Code` (iOS 17) o.a. `operationCancelled`,
`operationNotSupported` en `connectionFailed`, en de koppelingscode
**`peerRemovedPairingInformation`**: **het horloge heeft de koppeling
met de iPhone gewist** — meestal nadat de Android-telefoon de koppeling
heeft overgenomen. Voor deze codes is de naam uit de logregel de
herkenning; het rauwe nummer staat erbij maar is hier niet leidend.

**Tabel B — `CBATTError.Code`** (domein `CBATTErrorDomain`; ATT-fouten
uit de `CBPeripheral`-delegatecallbacks; de code komt als
`NSError`-code binnen — er is geen `CBATTError`-klasse om op te casten,
de spike cast het nummer naar `CBATTError.Code(rawValue:)`):

| Code | Naam | Betekenis hier |
| --- | --- | --- |
| 0 | `success` | geen fout |
| 1 | `invalidHandle` | de handle bestaat niet (meer) |
| 2 | `readNotPermitted` | lezen niet toegestaan |
| 3 | `writeNotPermitted` | schrijven niet toegestaan |
| 4 | `invalidPdu` | ongeldig pakket |
| 5 | **`insufficientAuthentication`** | er is geen koppeling, of het horloge weigert |
| 6 | `insufficientAuthorization` | de app heeft geen rechten voor dit kenmerk |
| 7 | `prepareQueueFull` | de voorbereid-wachtrij zit vol |
| 8 | `attributeNotFound` | kenmerk niet gevonden |
| 10 | **`insufficientEncryptionKeySize`** | de encryptiesleutel is te zwak of niet rond |
| 15 | `operationNotSupported` | deze bewerking wordt door dit kenmerk niet ondersteund |
| 17 | **`insufficientEncryption`** | de koppeling of de encryptie is niet rond |

De vetgedrukte ATT-codes (5, 10, 17) zijn de **koppelings-/encryptieklasse**:
dan weigert het horloge deze centrale, of er is nog geen (geldige)
koppeling. Let op de namen: `encryptionError` en `authenticationError`
bestaan op **geen** van beide tabellen (`CBError.Code` kent ze niet;
bij ATT heten ze `insufficientEncryption` resp.
`insufficientAuthentication`). Wie de oude namen in een stuk ziet
staan, leest hier tabel A resp. tabel B.


### 3.6 Stap 4 — de Android-koppeling verwijderen (alleen als het nodig is)

**Pas** als route A én route B beide faalden:

14. Open het horloge: **Instellingen → Telefoon → Gekoppelde telefoon →
   [Android-telefoon] → Verwijderen / Vergeten / *Forget***. Het woord verschilt
   per firmware. **Maak een foto van het scherm voordat je bevestigt.**
15. **Herhaal route A en route B** exact zoals hierboven, met een *verse*
   scan.

Let op: dit betekent dat de Android-telefoon daarna opnieuw gekoppeld moet
worden. Als de Android-app nog nodig is voor de dagelijkse sync, moet de
Android-koppeling daarna terug. Plan: de twee telefoons wisselen handmatig, met
opnieuw koppelen.

### 3.7 Stap 5 — de beslisboom

```
Scan ziet het horloge niet?
  ├─ ja → doe eerst de terugvalscan: **Scan without a filter** (in de app).
  │        Zie je het horloge wél, dan adverteert het de MultiLink-service niet
  │        in standby → de service-filter is te krap voor deze firmware.
  │        Dat is een *spike-bevinding*, geen afkeur: Phase 3 scant dan op
  │        naam of zonder filter in de voorgrond.
  │        Zie je het niet, dan: horloge wakker, Bluetooth aan, en route A
  │        (stap 6 van dit protocol).
  └─ nee
       ↓
Verbinding komt tot stand?
  ├─ nee, met een fout (zie de twee tabellen hierboven)
  │    ├─ CBATTError `insufficientAuthentication` (5), `insufficientEncryption` (17)
  │    │  of `insufficientEncryptionKeySize` (10), of CBError
  │    │  `peerRemovedPairingInformation`
  │    │     → het horloge weigert de centrale, of er is nog geen koppeling.
  │    │        Ga door met stap 4 (Android-koppeling verwijderen) en herhaal.
  │    ├─ `operationNotSupported` (CBATTError 15; CBError kent de naam ook)
  │    │     → deze bewerking of centrale wordt helemaal niet geaccepteerd.
  │    │        Noteer en stop: terug naar de orkestrator met de ruwe logs.
  └─ `operationCancelled`, `connectionFailed`, `notConnected` e.d.
  │          → vaak een storing of een timeout. Probeer route B opnieuw; als
  │            het blijft falen: noteer en stop met de ruwe logs.
  └─ ja
       ↓
Services en characteristics gevonden?
  ├─ nee → het is geen Garmin-watch die we kennen. Stop, logs terug.
  └─ ja
       ↓
MultiLink-paren gevonden?
  ├─ nee → het horloge biedt geen herkenbaar multi-link-paar. Stop, logs terug.
  └─ ja
       ↓
Notificaties aangezet en er kwamen pakketten binnen?
  ├─ nee → de link is wel open maar de richting werkt niet. Stop, logs terug.
  └─ ja
       ↓
        ▸ DE POORT VAN PHASE 0, stap 1–3, IS OPEN.
          Het volledige protocol (handdruk, directory, bestanden) is nog NIET
          bewezen: dat is stap 4 en 5 van Phase 0 (de KMP-slice over een echte
          CoreBluetooth-pipe) en komt in een volgende beurt.
```

**Kort gezegd:** de poort gaat open als de scan, de verbinding, de services, de
MultiLink-paren **en** de notificaties allemaal werken, in minstens één van de
twee koppelroutes. Vanaf dan is het risico dat het horloge een *niet-Garmin*
centrale weigert kleiner, maar **niet nul** — dat blijft de KMP-handdruk te
bewijzen. Mislukt de koppeling of de handdruk, dan **stop je** en kom je terug
met de ruwe logs; je bouwt geen UI.

### 3.8 Wat je terugstuurt

Stuur terug (als tekst in een bericht is prima; bestanden als bijlage):

1. **Het logbestand** `spike-<tijdstip>.log` uit de Documents-map van de app op
   de iPhone (of de volledige console-uitvoer uit Xcode — dat is het
   eenvoudigst: plak het).
2. **De uitkomst van het Background Modes-capability** (Xcode-stap 5 in
   `ios/Spike/README.md`).
3. **De uitkomst van protocol-stap 0**: de versie van het horloge, en of de
   Android-telefoon gekoppeld was (ja/nee) en of die is verwijderd.
4. **Alle foutregels** (`CBError` én `CBATTError`) met domein en codenummer (ook als ze in het log staan: een
   foto of een lijst is handiger).
5. **Foto's van het horlogescherm** bij elke koppelprompt (de code, de naam,
   "koppelen", of welke melding dan ook).
6. **De regel `multi-link pairs seen so far:`** en de lijst met services en
   characteristics.
7. Een korte **conclusie per stap**: wat werkte, wat niet, en welke foutcode (domein + naam)
   je zag.

### 3.9 Wat je **niet** terugstuurt

- Persoonlijke gegevens. Het log bevat alleen Bluetooth-advertenties, UUID's,
  pakket-hex en fouten; er staat geen naam of telefoonnummer in. Als er toch iets
  gevoeligs in staat (een apparaatnaam van een andere telefoon), plak dan eerst
  het stuk weg dat je niet wilt delen.

---

## 4. Status en openstaande punten

### 4.1 Wat er nu staat

- De slice-inventaris is geschreven (paragraaf 2). Er is **geen** gedeelde
  core-code aangeraakt.
- De Swift-spike staat in `ios/Spike/` en is klaar om in Xcode te worden
  gezet; de stappen staan in `ios/Spike/README.md`.
- Het proefprotocol staat in paragraaf 3.

### 4.2 Wat ongeverifieerd is (en waarom)

Deze workspace draait op Linux en heeft **geen Xcode, geen Swift-toolchain en
geen Java/Gradle**. Daarom:

| Wat | Status |
| --- | --- |
| De vier Swift-bestanden | **Niet gecompileerd.** Er kan een typefout of een API-mismatch in zitten. |
| De Xcode-stappen | **Niet uitgevoerd.** De schermnamen en knoppen kunnen bij de Xcode-versie van de gebruiker anders heten. |
| De UUID's van de multi-link-service | **Uit de Kotlin-code overgenomen** (`MultiLink.kt`), niet uit de Garmin-protocolnotities; ze zouden op één teken na kunnen verschillen. |
| De byte-helpers en de `suspend`-richting | **Onderbouwd, niet gebouwd.** Er is geen enkele regel Kotlin gewijzigd of getest. |
| De Android-build | **Niet gedraaid** (geen Java). Er is ook niets in `android/` gewijzigd, dus de build zou hetzelfde zijn als vóór deze beurt. |
| Het protocol op het horloge | **Niet getest.** Geen horloge, geen iPhone, geen Mac. |

### 4.3 Openstaande keuzes (voor de orkestrator, niet voor de gebruiker)

1. **Richting van de asynchrone vervanging** in `GarminBleSession`: `suspend`
   maken (advies) of blocking houden op een eigen thread (2.3).
2. **Hoe groot de slice wordt**: de hele `GarminBleSession` meenemen, of een
   kleinere `GarminFileSession` maken die alleen bestanden doet (2.5).
3. **De zone-seam**: `NSTimeZone` of een vaste offset (2.4).
4. **Of het weerpad in de slice blijft** of als shim verdwijnt (2.5).

### 4.4 Mijn oordeel over de dekking van Phase 0-stap 1 t/m 3

**Stap 1 (een wegwerp-app die scant op de MultiLink-service en alles logt):**
gedekt. De spike doet precies dat, plus de karakteristiek-paren, het
aanzetten van de notificaties en de foutcodes. Het enige wat niet gedekt is: de spike scant met de
service-filter. Het plan zegt precies dat ook, dus het klopt; mocht de scan
niets vinden, dan is dat een bevinding over de firmware, geen gat in de spike.

**Stap 2 (verbinden, de paren ontdekken, notificaties aanzetten, de
koppelprompts en CBError-codes vastleggen):** gedekt, op één punt na: de spike
logt de koppelprompt *indirect* (via de foutclassificatie — `CBError`/`CBATTError` — en de melding in de
console). De prompt zelf ziet de gebruiker op het horlogescherm; daarom vraagt
het protocol om foto's. Wat de spike níét doet: de Garmin-handdruk. Die staat
bewust in stap 4 (de KMP-slice), niet in stap 2.

**Stap 3 (beide koppelroutes, en of de Android-koppeling weg moet):** gedekt in
het protocol (3.4, 3.5, 3.6). Het is een menselijk protocol, geen code.

**Dus:** stappen 1–3 van Phase 0 zijn met deze beurt *voorbereid*, niet
*uitgevoerd*. De spike heeft daarom twee scan-knoppen: **Scan for the watch**
(met de Garmin-service-filter, zoals het plan voorschrijft) en **Scan without a
filter** (de terugvaloptie voor het geval dat de service-filter op deze
firmware niets oplevert — dat scheelt de gebruiker een heen-en-weer naar de
Mac). Het protocol vraagt in beide gevallen om het log, zodat een
scan-filtermismatch als *bevinding* zichtbaar wordt in plaats van als
"niets gevonden".
