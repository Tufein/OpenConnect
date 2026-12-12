package nl.tufein.openconnect.ui

import android.net.Uri
import kotlinx.coroutines.flow.StateFlow
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.reports.AiVendor
import nl.tufein.openconnect.watch.BleSensor
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.WatchInfo

// What the screens ask of the watch, Health Connect, notification forwarding, the Garmin account, the Oura Ring and the
// AI keys. Each is a thin call into the controller in AppContainer; they moved here from AppViewModel.kt in v1.14.0
// as extension functions, so the screens call them exactly as before and nothing in them changed. In A5 step 2f
// the watch/Garmin-Bluetooth calls moved on into WatchViewModel and are delegated to it below; the AI keys, Health
// Connect, notification forwarding, the Garmin account and Oura deliberately stay here (and in AppViewModel) for
// a later clean-up. They are separable: none of them touches the watch controller or the plan lock.

fun AppViewModel.saveAiKey(vendor: AiVendor, pasted: String) = container.ai.saveKey(vendor, pasted)

fun AppViewModel.checkAiKey(vendor: AiVendor) = container.ai.checkKey(vendor)

fun AppViewModel.forgetAiKey(vendor: AiVendor) = container.ai.forgetKey(vendor)

fun AppViewModel.setAiModel(vendor: AiVendor, model: String) = container.ai.setModel(vendor, model)

fun AppViewModel.setAiChoice(choice: String) = container.ai.setChoice(choice)

fun AppViewModel.setAiLanguage(language: String) = container.ai.setLanguage(language)

fun AppViewModel.askCoach(question: String) = container.coach.ask(question)

fun AppViewModel.clearCoach() = container.coach.clear()

/** What the next coach question would send, as typed so far (v1.22.0). */
fun AppViewModel.coachDisclosure(question: String) = container.coach.disclosure(question)

fun AppViewModel.refreshWatches() = watchViewModel.refreshWatches()

fun AppViewModel.readWatch(info: WatchInfo) = watchViewModel.readWatch(info)

/** [tree] is the address the folder picker returned. */
fun AppViewModel.readFolder(tree: Uri) = watchViewModel.readFolder(tree)

fun AppViewModel.scanSensors() = watchViewModel.scanSensors()

fun AppViewModel.connectSensor(sensor: BleSensor) = watchViewModel.connectSensor(sensor)

/** Turns the automatic live-heart-rate start on or off; the switch is on the Watch screen. */
fun AppViewModel.setAutoLive(on: Boolean) = watchViewModel.setAutoLive(on)

fun AppViewModel.stopLive() = watchViewModel.stopLive()

fun AppViewModel.findGarmin() = watchViewModel.findGarmin()

fun AppViewModel.stopFindGarmin() = watchViewModel.stopFindGarmin()

fun AppViewModel.syncGarmin(watch: GarminBleWatch) = watchViewModel.syncGarmin(watch)

fun AppViewModel.forgetGarmin() = watchViewModel.forgetGarmin()

/** v1.47.0 (B11): makes a watch synced before the current one again. */
fun AppViewModel.useGarmin(watch: nl.tufein.openconnect.watch.GarminBleWatch) = watchViewModel.useGarmin(watch)

/** v1.47.0 (B11): forgets one of the other watches. */
fun AppViewModel.forgetOtherGarmin(watch: nl.tufein.openconnect.watch.GarminBleWatch) = watchViewModel.forgetOtherGarmin(watch)

fun AppViewModel.refreshHealth() = container.health.refresh()

fun AppViewModel.exportHealth() = container.health.exportNow()

fun AppViewModel.importHealth() = container.health.importNow()

fun AppViewModel.setHealthAuto(on: Boolean) = container.health.setAuto(on)

fun AppViewModel.setHealthAutoImport(on: Boolean) = container.health.setAutoImport(on)

fun AppViewModel.setGarminArchive(on: Boolean) = watchViewModel.setGarminArchive(on)

/** v1.33.0: switching *Find my phone* off while the phone rings stops it at once. */
fun AppViewModel.setGarminFindPhone(on: Boolean) = watchViewModel.setGarminFindPhone(on)

/** v1.42.0 (B4): the calendar for the watch; the screen asks Android's permission before it switches on. */
fun AppViewModel.setGarminCalendar(on: Boolean) = watchViewModel.setGarminCalendar(on)

/** v1.45.0 (B6): the watch's music controls; the track on the watch needs the notification access forwarding uses. */
fun AppViewModel.setGarminMusic(on: Boolean) = watchViewModel.setGarminMusic(on)

/** v1.53.0 (B13): the phone makes the current watch ring, and stops it. */
fun AppViewModel.findMyWatch() = watchViewModel.findMyWatch()

fun AppViewModel.stopFindMyWatch() = watchViewModel.stopFindMyWatch()

/** v1.60.0 (B20): asks the current watch which Connect IQ apps it has. */
fun AppViewModel.listWatchApps() = watchViewModel.listWatchApps()

/** v1.51.0: the weather for the watch's weather widget, looked up on the phone (Open-Meteo); needs no permission, the watch names the place. */
fun AppViewModel.setGarminWeather(on: Boolean) = watchViewModel.setGarminWeather(on)

/** v1.57.0: the steps the watch counts today, live on the watch card; needs no permission and nothing leaves the phone. */
fun AppViewModel.setGarminLiveSteps(on: Boolean) = watchViewModel.setGarminLiveSteps(on)

/** v1.58.0: calories, floors, Body Battery and breathing, live on the watch card; needs no permission and nothing leaves the phone. */
fun AppViewModel.setGarminLiveStats(on: Boolean) = watchViewModel.setGarminLiveStats(on)

/** v1.56.0 (B14): the place for the weather when the watch names none: search by name, choose from the answers, forget. */
fun AppViewModel.searchWeatherPlace(query: String) = watchViewModel.searchWeatherPlace(query)

fun AppViewModel.chooseWeatherPlace(place: nl.tufein.openconnect.core.weather.WeatherPlace) = watchViewModel.chooseWeatherPlace(place)

fun AppViewModel.forgetWeatherPlace() = watchViewModel.forgetWeatherPlace()

fun AppViewModel.setGarminBackground(on: Boolean) = watchViewModel.setGarminBackground(on)

/** v2.4.1 (B3): *Link again* under that switch asks Android once more to associate the remembered watch. */
fun AppViewModel.repairCompanion() = watchViewModel.repairCompanion()

/** v1.61.0 (B21): sync when the watch asks for it. */
fun AppViewModel.setWatchAutoSync(on: Boolean) = watchViewModel.setWatchAutoSync(on)

/** Where forwarding stands, the person's choices and what was sent; lives in [AppContainer.forwarding]. */
val AppViewModel.forward: StateFlow<nl.tufein.openconnect.notify.ForwardUi> get() = container.forwarding.state

/** What forwarding did, line by line, for the "What is happening?" part of the card. */
val AppViewModel.forwardLog: StateFlow<List<nl.tufein.openconnect.notify.ForwardTrail.Line>> get() = container.forwardTrail.flow

/** v1.59.0: the watch check (which watch features the watch took part in), and starting it over. */
val AppViewModel.watchCheck: StateFlow<nl.tufein.openconnect.watch.WatchCheck.Report> get() = watchViewModel.watchCheck

fun AppViewModel.clearWatchCheck() = watchViewModel.clearWatchCheck()

/** Looks at what is still needed (access, a watch, Bluetooth) and connects when it is all there. */
fun AppViewModel.refreshForward() = container.forwarding.refresh()

fun AppViewModel.setForward(on: Boolean) = container.forwarding.setEnabled(on)

fun AppViewModel.forwardReconnect() = container.forwarding.reconnect()

fun AppViewModel.setForwardHide(on: Boolean) = container.forwarding.setHideContent(on)

fun AppViewModel.setForwardScreenOff(on: Boolean) = container.forwarding.setOnlyWhenScreenOff(on)

fun AppViewModel.setForwardApp(packageName: String, on: Boolean) = container.forwarding.setApp(packageName, on)

/** Sends a test notification to the watch and says what happened. */
fun AppViewModel.testForward() {
    val result = container.forwarding.sendTest(text(R.string.forward_test_title), text(R.string.forward_test_body))
    tell(
        text(
            when (result) {
                nl.tufein.openconnect.notify.TestResult.SENT -> R.string.forward_test_sent
                nl.tufein.openconnect.notify.TestResult.NOT_CONNECTED -> R.string.forward_test_not_connected
                nl.tufein.openconnect.notify.TestResult.WATCH_OFF -> R.string.forward_test_watch_off
                nl.tufein.openconnect.notify.TestResult.WATCH_NOT_ASKING -> R.string.forward_test_not_asking
            },
        ),
    )
}

fun AppViewModel.saveGarminKey(pasted: String) = container.garmin.saveKey(pasted)

fun AppViewModel.forgetGarminKey() = container.garmin.forgetKey()

fun AppViewModel.setGarminDays(days: Int) = container.garmin.setDays(days)

fun AppViewModel.setGarminAutoSync(on: Boolean) = container.garmin.setAutoSync(on)

fun AppViewModel.syncGarmin() = container.garmin.sync()

val AppViewModel.oura: StateFlow<nl.tufein.openconnect.oura.OuraUi> get() = container.oura.state

fun AppViewModel.saveOuraClient(id: String, secret: String, redirect: String) = container.oura.saveClient(id, secret, redirect)

fun AppViewModel.ouraLoginUrl(): String? = container.oura.loginUrl()

fun AppViewModel.finishOuraLogin(redirect: String) = container.oura.finishLogin(redirect)

fun AppViewModel.syncOura() = container.oura.sync()

fun AppViewModel.disconnectOura() = container.oura.disconnect()

fun AppViewModel.forgetOura() = container.oura.forget()

fun AppViewModel.cancelGarmin() = container.garmin.cancel()
