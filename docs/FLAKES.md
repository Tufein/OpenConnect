# Wiebelende tests (flake register)

Een test die zonder codewijziging de ene keer slaagt en de andere keer faalt, is een **wiebelende test**. Elke
herkansing die een rode run groen maakt, verbergt er een. Dit register houdt ze bij; het doel is **nul open rijen**
(roadmap A12).

## Hoe een wiebel hier terechtkomt

- **De rooktest van de release** loopt een tweede keer als de eerste keer faalt. Die tweede keer zet een
  waarschuwing *Wobbly test* in de run (`release.yml`). Zie je die bij een groene release, zet de test hier.
- **Een schermtest die een tweede poging nodig had.** Sinds v2.4.1 (A12-rest) draait zo'n test eenmaal opnieuw
  (`FlakeRegisterRule`: buiten de compose-regel in `AppTestBase` en in de schermtests met een eigen compose-regel);
  de eerste fout komt in `build/flake-register.txt` (`<tijd> | <test> | <foutkern>`), dat `android.yml` als artefact
  bewaart en `tools/ci_health.py --flake-register` uitleest.
- **Een herhaalde run.** `tools/ci_health.py` telt elke run op `main` die pas bij een tweede poging groen werd. De
  nachtwacht (`.github/workflows/nightly.yml`) zet die telling elke nacht in de samenvatting van de run.
- **Een lokale run** die faalt en daarna slaagt zonder wijziging: ook hier.

Een rij gaat pas dicht met een oorzaak en een wijziging die haar wegneemt; "slaagde daarna" is geen oorzaak.

## Open

| Test | Eerst gezien | Wat er gebeurt | Vermoedelijke oorzaak | Stand |
|---|---|---|---|---|
| Schermtests van Home (`AppTestBase.scrollToText`) | v1.13.x | Een tekst verschijnt soms niet binnen 45 s op een trage CI-machine | De lijst laadt lui; op een volle machine duurt de eerste compositie lang | Open: wachttijd en scrollen zijn ruimer gemaakt, nog niet nul; sinds v2.4.1 schrijft een herkansing zichzelf in `build/flake-register.txt`, dus een rij hier kan pas dicht met die telling op nul |

## Dicht

| Test | Gezien | Oorzaak | Opgelost in |
|---|---|---|---|
| Rooktest op de emulator | v1.11.0 tot v1.13.1 | De standaardrenderer `swiftshader_indirect` liet de emulator verdwijnen bij de eerste veeg op Home | v1.13.2: renderer `swangle_indirect` |
| Schermtests met Compose 1.13 | v1.13.0 | De v1-testregel liet verzamelaars ongebonden op IO-threads lopen, zodat een test bleef hangen | v1.13.3: de v2-testregel |
| `AppViewModelTrashTest` (*what was deleted thirty days ago is gone for good*) | v1.51.0 (CI, store-kanaal) | De test schreef de notities pas nadat de eerste load van het view model (gestart in `init`) de prullenbak al had opgeruimd; wat daarna werd geschreven keek niemand meer na, dus *Timed out waiting for the old note*. Een fout in de test, niet in de app | v1.51.0: de notities staan er al voordat het view model bestaat |
| `AppSmokeTest` | v0.44.0 | Eén herkansing nodig op CI; daarna niet meer gezien | Robolectric-runtime in de cache (`android.yml`) |
| `AppViewModelHistoryRepairTest` (*deleteAllDataAlsoForgetsTheUndo*) | v1.60.0 (release) | *Ongedaan maken* werd aangeboden voordat het samenvoegen geschreven was. *Alle gegevens wissen* direct daarna kon door het schrijven van het samenvoegen worden ingehaald, zodat er een activiteit terugkwam: *Timed out waiting for the undo to go*. Een fout in de app, met een heel klein venster | v1.62.0: *ongedaan maken* verschijnt pas als het samenvoegen of afknippen geschreven is |
| `GarminLiveStepsTest` (*steps and heart rate can both run on one connection*) | v1.61.0 (CI op de pull request) | Het nagemaakte horloge stuurt bij het aanmelden voor hartslag zelf een meting (80), op zijn eigen draad. Die kon na de 66 van de test landen, en de test keek naar de laatste meting: *expected 66 but was 80*. Een fout in de test | v1.61.0: de test kijkt of de 66 aankwam en of er niets anders dan hartslag binnenkwam |
