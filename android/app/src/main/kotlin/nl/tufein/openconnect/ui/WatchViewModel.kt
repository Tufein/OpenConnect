package nl.tufein.openconnect.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.StateFlow
import nl.tufein.openconnect.OpenConnectApp
import nl.tufein.openconnect.R
import nl.tufein.openconnect.core.Sport
import nl.tufein.openconnect.core.weather.WeatherPlace
import nl.tufein.openconnect.i18n.AppLocale
import nl.tufein.openconnect.watch.BleSensor
import nl.tufein.openconnect.watch.GarminBleWatch
import nl.tufein.openconnect.watch.WatchCheck
import nl.tufein.openconnect.watch.WatchInfo
import nl.tufein.openconnect.watch.WatchUi

/**
 * The Watch screen's own view model (A5 step 2f): the USB watches, the live heart-rate sensors, the remembered
 * Garmin watch over Bluetooth with its options (archive, find-my-phone, calendar, music, weather with its place,
 * live steps and stats, background companion, ring-the-watch, the Connect IQ apps and the automatic sync), the
 * weather place search and the watch check that used to be reached through [AppViewModel] and its device
 * extensions, moved one-to-one. The watch state itself has always lived in the watch controller in the container
 * and still does; this view model only delegates to it, through the same container [AppViewModel] uses, and holds
 * no init block of its own.
 *
 * One thing stays with [AppViewModel] and arrives here as a hook wired by [AppViewModel] when it creates this
 * view model: [onTell] shows a message in the same snackbar the rest of the app uses (only [saveLive] speaks).
 * The hook is only called from that action, never while this view model is being built, so [AppViewModel]'s init
 * order is untouched.
 *
 * Deliberately not moved in this step:
 * - the plan sends ([AppViewModel.sendPlanToWatch], [AppViewModel.sendPlanOverBluetooth] and the route sends on
 *   the Plan tab and the activity detail): they read [AppViewModel]'s plan state and its single plan lock (the
 *   workout files are built under that lock, and the send percentages land in the plan state), so they stay with
 *   the plan in [AppViewModel], with no second lock here;
 * - [AppViewModel.onWatchAttached]: the app coordinator in [AppViewModel] owns the navigation channel it sends
 *   on, so the plug-in event stays there and only refreshes the watches (through [refreshWatches] here);
 * - the app-level orchestration in [AppViewModel]'s init, resume ticker and automatic live start: those keep
 *   calling the container (and [refreshWatches] above) exactly as before, in the same order;
 * - everything in the device extensions that is not this screen's: the AI keys and coach, the Health Connect
 *   refresh/export/import, the notification forwarding (its state and its app list stay in [AppViewModel], even
 *   though the Watch screen shows its card), the Garmin account key/days/automatic sync (the separate Garmin
 *   account screen, whose flow likewise stays in [AppViewModel]) and the Oura Ring. Those keep their facade
 *   delegates in AppViewModelDevices.kt for a later clean-up.
 */
class WatchViewModel(
    application: Application,
    private val onTell: (String) -> Unit = {},
) : AndroidViewModel(application) {
    internal val container = (application as OpenConnectApp).container

    /** The watch screen's state; the controller in the container owns it, as before. */
    val watch: StateFlow<WatchUi> get() = container.watch.state

    /** The watch check: which watch features the watch took part in (v1.59.0). */
    val watchCheck: StateFlow<WatchCheck.Report> get() = container.watchCheck.report

    fun refreshWatches() = container.watch.refreshUsb()

    fun readWatch(info: WatchInfo) = container.watch.syncUsb(info)

    /** [tree] is the address the folder picker returned. */
    fun readFolder(tree: Uri) = container.watch.syncFolder(tree.toString())

    fun scanSensors() = container.watch.startScan()

    fun connectSensor(sensor: BleSensor) = container.watch.connect(sensor)

    /** Turns the automatic live-heart-rate start on or off; the switch is on the Watch screen. */
    fun setAutoLive(on: Boolean) = container.watch.setAutoLive(on)

    fun stopLive() = container.watch.stopLive()

    fun findGarmin() = container.watch.findGarmin()

    fun stopFindGarmin() = container.watch.stopFindGarmin()

    fun syncGarmin(watch: GarminBleWatch) = container.watch.syncGarmin(watch)

    fun forgetGarmin() = container.watch.forgetGarmin()

    /** v1.47.0 (B11): makes a watch synced before the current one again. */
    fun useGarmin(watch: GarminBleWatch) = container.watch.useGarmin(watch)

    /** v1.47.0 (B11): forgets one of the other watches. */
    fun forgetOtherGarmin(watch: GarminBleWatch) = container.watch.forgetOtherGarmin(watch)

    fun setGarminArchive(on: Boolean) = container.watch.setGarminArchive(on)

    /** v1.33.0: switching *Find my phone* off while the phone rings stops it at once. */
    fun setGarminFindPhone(on: Boolean) {
        container.watch.setGarminFindPhone(on)
        if (!on) container.findPhone.stop(nl.tufein.openconnect.core.findphone.FindPhoneStop.SWITCHED_OFF)
    }

    /** v1.42.0 (B4): the calendar for the watch; the screen asks Android's permission before it switches on. */
    fun setGarminCalendar(on: Boolean) = container.watch.setGarminCalendar(on)

    /** v1.45.0 (B6): the watch's music controls; the track on the watch needs the notification access forwarding uses. */
    fun setGarminMusic(on: Boolean) = container.watch.setGarminMusic(on)

    /** v1.53.0 (B13): the phone makes the current watch ring, and stops it. */
    fun findMyWatch() = container.watch.findMyWatch()

    fun stopFindMyWatch() = container.watch.stopFindMyWatch()

    /** v1.60.0 (B20): asks the current watch which Connect IQ apps it has. */
    fun listWatchApps() = container.watch.listWatchApps()

    /** v1.51.0: the weather for the watch's weather widget, looked up on the phone (Open-Meteo); needs no permission, the watch names the place. */
    fun setGarminWeather(on: Boolean) = container.watch.setGarminWeather(on)

    /** v1.57.0: the steps the watch counts today, live on the watch card; needs no permission and nothing leaves the phone. */
    fun setGarminLiveSteps(on: Boolean) = container.watch.setGarminLiveSteps(on)

    /** v1.58.0: calories, floors, Body Battery and breathing, live on the watch card; needs no permission and nothing leaves the phone. */
    fun setGarminLiveStats(on: Boolean) = container.watch.setGarminLiveStats(on)

    /** v1.56.0 (B14): the place for the weather when the watch names none: search by name, choose from the answers, forget. */
    fun searchWeatherPlace(query: String) = container.watch.searchWeatherPlace(query)

    fun chooseWeatherPlace(place: WeatherPlace) = container.watch.chooseWeatherPlace(place)

    fun forgetWeatherPlace() = container.watch.forgetWeatherPlace()

    fun setGarminBackground(on: Boolean) = container.watch.setGarminBackground(on)

    /** v2.4.1 (B3): *Link again* under that switch asks Android once more to associate the remembered watch. */
    fun repairCompanion() = container.watch.rePairCompanion()

    /** v1.61.0 (B21): sync when the watch asks for it. */
    fun setWatchAutoSync(on: Boolean) = container.watch.setWatchAutoSync(on)

    fun clearWatchCheck() = container.watchCheck.clear()

    fun saveLive(name: String) {
        if (container.watch.saveLive(name, Sport.OTHER)) tell(text(R.string.watch_live_saved))
    }

    fun saveLiveRecording() = saveLive(text(R.string.watch_live_name))

    internal fun text(id: Int, vararg args: Any) =
        AppLocale.wrap(getApplication(), container.settings.appLanguage).getString(id, *args)

    private fun tell(message: String) = onTell(message)
}
