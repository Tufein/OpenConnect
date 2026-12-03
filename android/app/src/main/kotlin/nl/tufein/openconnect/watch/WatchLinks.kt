package nl.tufein.openconnect.watch

import nl.tufein.openconnect.core.watch.BleSync
import nl.tufein.openconnect.core.watch.HeartRateMeasurement
import nl.tufein.openconnect.core.watch.WatchSource
import nl.tufein.openconnect.core.watch.ble.LiveStats

/** A watch the phone can see on its USB port. [id] is whatever [WatchLink.open] needs to find it again. */
data class WatchInfo(val id: String, val name: String)

class WatchLinkException(val reason: Reason, message: String? = null) : Exception(message) {
    enum class Reason { NOT_FOUND, NO_PERMISSION, CANNOT_OPEN, NOT_PAIRED }
}

/** v1.60.0 (B20): the connection was there, but the list of apps did not come: no answer in time, or one that could not be read. */
class WatchAppsException(val unreadable: Boolean, message: String) : Exception(message)

/** An open connection to a watch: read through [source], then [close] to let the USB device go. */
class OpenedWatch(val source: WatchSource, private val onClose: () -> Unit) : AutoCloseable {
    override fun close() = onClose()
}

/** The phone's USB side. The real one is [UsbWatchLink]; tests use a fake. */
interface WatchLink {
    fun attached(): List<WatchInfo>

    /** Asks for USB permission if needed, then connects. Throws [WatchLinkException]. */
    suspend fun open(info: WatchInfo): OpenedWatch
}

/**
 * A folder the user picked, read as if it were a watch: a copy of the watch's `GARMIN` folder, a folder another app
 * exports watch files to, or the watch itself when Android's file picker shows it as a storage device.
 * [treeUri] is what the picker returned. The real one is [SafFolderLink]; tests use a fake.
 */
fun interface FolderLink {
    /** Throws [WatchLinkException]. */
    suspend fun open(treeUri: String): OpenedWatch
}

data class BleSensor(val address: String, val name: String, /** True for the watch's own Garmin service, false for the standard heart-rate profile. */ val garmin: Boolean = false)

interface HeartRateListener {
    fun onConnected()

    fun onMeasurement(measurement: HeartRateMeasurement)

    /** [error] is null when the connection was closed on purpose. */
    fun onDisconnected(error: String?)
}

/** The phone's Bluetooth side. The real one is [BleHeartRateLink]; tests use a fake. */
interface HeartRateLink {
    /** Reports each sensor that offers the Heart Rate service. Close the result to stop scanning. */
    fun scan(onFound: (BleSensor) -> Unit, onError: (String) -> Unit): AutoCloseable

    /** Connects and streams measurements to [listener]. Close the result to disconnect. */
    fun connect(sensor: BleSensor, listener: HeartRateListener): AutoCloseable
}

/**
 * A Garmin watch (or bike computer, or golf watch) the phone can reach over Bluetooth. [paired] is Android's pairing
 * ("bond"), not Garmin Connect's. [bleSync] is what is known about syncing this model, null when nobody asked; the list
 * shows a note for the models that carry a doubt.
 */
data class GarminBleWatch(val address: String, val name: String, val paired: Boolean, val bleSync: BleSync? = null)

/** Where a Bluetooth sync with a Garmin watch is, before the files start coming. */
enum class GarminStep { PAIRING, CONNECTING, HANDSHAKE }

/** v1.53.0 (B13): a watch the phone asked to ring. [stop] asks it to stop; [close] lets a connection of its own go. */
interface WatchRinger : AutoCloseable {
    fun stop()
}

/**
 * v1.54.0 (B15): a file for the watch over Bluetooth: its [name] (only for the messages to the person), the [type] of file it is
 * (a course, a workout) and its FIT [bytes].
 */
class WatchUpload(val name: String, val type: nl.tufein.openconnect.core.watch.ble.GarminFileType, val bytes: ByteArray)

/** What an upload did: the names of the files the watch took, and of the ones it had already. */
data class UploadReport(val sent: List<String>, val alreadyThere: List<String>) {
    companion object {
        val NOTHING = UploadReport(emptyList(), emptyList())
    }
}

/**
 * The watch said no to a file, or the link broke while it was going: [why] says in what way and [done] what went through before
 * (several files go one after the other).
 */
class WatchUploadException(val why: Why, val done: UploadReport, message: String? = null) : Exception(message) {
    enum class Why { NO_SPACE, NOT_SUPPORTED, NOT_READY, REFUSED, LOST }
}

/**
 * The phone's Bluetooth side for syncing a Garmin watch directly, with Garmin's own protocol (the one Gadgetbridge
 * worked out). The real one is [AndroidGarminBleLink]; tests use a fake.
 */
interface GarminBleLink {
    /** Reports paired Garmin watches, then Garmin watches nearby. Close the result to stop looking. */
    fun find(onFound: (GarminBleWatch) -> Unit, onError: (String) -> Unit): AutoCloseable

    /** Pairs when needed, connects and finishes the handshake. Throws [WatchLinkException]. */
    suspend fun open(watch: GarminBleWatch, onStep: (GarminStep) -> Unit = {}): OpenedWatch

    /**
     * Like [open], but the connection stays open so phone notifications can go to the watch the moment they arrive.
     * A sync that starts meanwhile reads through this same connection, because the watch has room for one phone.
     * Throws [WatchLinkException].
     */
    suspend fun openNotifications(
        watch: GarminBleWatch,
        listener: nl.tufein.openconnect.notify.NotifyListener,
        onStep: (GarminStep) -> Unit = {},
    ): nl.tufein.openconnect.notify.WatchNotifyConnection =
        throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "Notifications are not available")

    /**
     * v2.0.0-rc.4: tells an open notification connection that the music switch changed, so it takes the new player
     * without waiting for the next connection. Does nothing when no such connection is open.
     */
    fun refreshMusic() {}

    /**
     * v1.53.0 (B13): asks the watch to ring, over the notification connection when one is open and otherwise over a
     * connection of its own. [onRinging] gets true when the watch says it rings and false when it has stopped (the phone
     * asked it to, the person stopped it on the watch, or the watch refused). The result stops it ([WatchRinger.stop]) and
     * lets the connection go ([WatchRinger.close]). Throws [WatchLinkException].
     */
    suspend fun findWatch(
        watch: GarminBleWatch,
        onRinging: (Boolean) -> Unit,
        onStep: (GarminStep) -> Unit = {},
    ): WatchRinger = throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "Find my watch is not available")

    /**
     * v1.54.0 (B15): puts [files] on the watch one after the other, over the notification connection when one is open and over a
     * connection of its own otherwise (which is let go when the last file is in). [onProgress] gets the percentage of all the
     * bytes the watch has confirmed. Throws [WatchLinkException] when no connection could be made and [WatchUploadException]
     * when the watch said no or the link broke on the way.
     */
    suspend fun upload(
        watch: GarminBleWatch,
        files: List<WatchUpload>,
        onProgress: (percent: Int) -> Unit = {},
        onStep: (GarminStep) -> Unit = {},
    ): UploadReport = throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "Sending files to the watch is not available")

    /**
     * v1.60.0 (B20): the Connect IQ apps, watch faces, widgets, data fields and music providers on the watch, asked over the
     * notification connection when one is open and over a connection of its own otherwise (let go once the answer is in).
     * Only asks: nothing on the watch changes. Throws [WatchLinkException] when no connection could be made, and
     * [WatchAppsException] when the watch did not answer or its answer could not be read.
     */
    suspend fun installedApps(
        watch: GarminBleWatch,
        onStep: (GarminStep) -> Unit = {},
    ): nl.tufein.openconnect.core.watch.ble.GarminInstalledApps.Listing =
        throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "The list of apps is not available")

    /**
     * Streams the watch's own heart rate over Garmin's Bluetooth connection, without the watch's "broadcast heart
     * rate" mode. The service gives beats per minute and sometimes a resting rate, but no beat-to-beat intervals.
     * If a notification connection is already open, the stream goes over that same connection.
     */
    suspend fun openHeartRate(
        watch: GarminBleWatch,
        onBpm: (bpm: Int, restingBpm: Int?) -> Unit,
        onClosed: (String?) -> Unit = {},
        onStep: (GarminStep) -> Unit = {},
    ): AutoCloseable = throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "Heart rate over the watch is not available")
}

/**
 * The two switches of the Bluetooth sync, both off until the person turns them on: tell the watch its files were
 * synced (like Garmin Connect does), and look for the watch in the background about every three hours.
 */
interface GarminBleOptions {
    var archiveAfterRead: Boolean
    var background: Boolean

    /** v1.33.0 (B5): the phone rings when the watch looks for it. On by default: the watch's own menu asks for it. */
    var findPhone: Boolean

    /** v1.42.0 (B4): today's and tomorrow's appointments go to the watch when it asks. Off until switched on. */
    var calendar: Boolean

    /** v1.45.0 (B6): the watch's music buttons work the phone's player and its music screen shows what plays. Off until switched on. */
    var music: Boolean

    /** v1.51.0: the watch's weather widget gets weather for the place the watch names, looked up on the phone. Off until switched on. */
    var weather: Boolean

    /** v1.51.0: the last weather the watch was given (temperature, sky and when), for the line on the watch card. No place. */
    var lastWeather: LastWeather?

    /**
     * v1.56.0 (B14): the place the person chose for the weather when the watch names none, or null (the default: then the
     * phone sends nothing, as before). It is the person's own choice, a name and a place rounded to about a kilometre.
     */
    var weatherPlace: nl.tufein.openconnect.core.weather.WeatherPlace?

    /** v1.57.0: the steps the watch counts today are shown live on the watch card while the connection is open. Off until switched on. */
    var liveSteps: Boolean

    /**
     * v1.57.0: the last steps the watch reported on the open connection, or null. Health data: it is kept in memory only,
     * never written to the settings or the database, and it is gone when the app stops.
     */
    var lastSteps: LiveSteps?

    /**
     * v1.58.0: the calories, floors, Body Battery and breathing the watch reports are shown live on the watch card while the
     * connection is open. Off until switched on, and apart from [liveSteps].
     */
    var liveStats: Boolean

    /**
     * v1.58.0: the newest of each of those values the watch reported on the open connection. Health data: kept in memory
     * only, never written to the settings or the database, and gone when the app stops.
     */
    var lastStats: LiveStats

    /**
     * v1.61.0 (B21): the phone syncs when the watch asks for it (a new activity, a night, *Sync* chosen on the watch), as
     * Garmin Connect does. On by default; it only happens while notifications keep the connection open.
     */
    var autoSync: Boolean
}

/** The steps the watch had counted today, the day's goal when the watch said one, and when the phone heard it (milliseconds). */
data class LiveSteps(val steps: Int, val goal: Int?, val atMillis: Long)

/** What the watch card shows about the last weather sent: whole degrees, the sky's key (see `Sky.key`) and the time in milliseconds. */
data class LastWeather(val tempC: Int, val skyKey: String?, val atMillis: Long)

class InMemoryGarminBleOptions(
    override var archiveAfterRead: Boolean = false,
    override var background: Boolean = false,
    override var findPhone: Boolean = true,
    override var calendar: Boolean = false,
    override var music: Boolean = false,
    override var weather: Boolean = false,
    override var lastWeather: LastWeather? = null,
    override var weatherPlace: nl.tufein.openconnect.core.weather.WeatherPlace? = null,
    override var liveSteps: Boolean = false,
    override var lastSteps: LiveSteps? = null,
    override var liveStats: Boolean = false,
    override var lastStats: LiveStats = LiveStats(),
    override var autoSync: Boolean = true,
) : GarminBleOptions

/** Remembers the last watch that synced over Bluetooth, for a one-tap sync next time. */
interface GarminWatchMemory {
    fun load(): GarminBleWatch?

    fun save(watch: GarminBleWatch?)

    /** v1.47.0 (B11): the other watches synced before, last used first, without the current one. */
    fun others(): List<GarminBleWatch> = emptyList()

    fun saveOthers(watches: List<GarminBleWatch>) {}

    companion object {
        /** How many other watches are kept: enough for a sports watch, an everyday one and a spare. */
        const val MAX_OTHERS = 3
    }
}

class InMemoryGarminWatchMemory(
    private var watch: GarminBleWatch? = null,
    private var others: List<GarminBleWatch> = emptyList(),
) : GarminWatchMemory {
    override fun load() = watch

    override fun save(watch: GarminBleWatch?) {
        this.watch = watch
    }

    override fun others() = others

    override fun saveOthers(watches: List<GarminBleWatch>) {
        others = watches
    }
}

/** Remembers the sensor that last streamed a live heart rate, so the app can pick it up again when it starts. */
interface LiveSensorMemory {
    fun load(): BleSensor?

    fun save(sensor: BleSensor?)
}

class InMemoryLiveSensorMemory(private var sensor: BleSensor? = null) : LiveSensorMemory {
    override fun load() = sensor

    override fun save(sensor: BleSensor?) {
        this.sensor = sensor
    }
}

/** The live-heart-rate switch: start the remembered sensor (or look for one) when the app opens. */
interface LiveOptions {
    var autoStart: Boolean
}

class InMemoryLiveOptions(override var autoStart: Boolean = true) : LiveOptions

object NoGarminBleLink : GarminBleLink {
    override fun find(onFound: (GarminBleWatch) -> Unit, onError: (String) -> Unit): AutoCloseable {
        onError("Bluetooth is not available")
        return AutoCloseable { }
    }

    override suspend fun open(watch: GarminBleWatch, onStep: (GarminStep) -> Unit): OpenedWatch =
        throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "Bluetooth is not available")
}

/**
 * Keeps a live heart-rate recording running while the screen is off: a persistent notification that also holds the
 * process (and so the Bluetooth connection) alive. The real one is [ForegroundLiveRecording]; tests use a fake.
 */
interface LiveRecordingKeeper {
    /** Shows the notification. [onStop] is called when the person taps Stop on it, so the recording ends too. */
    fun start(state: LiveUi, onStop: () -> Unit)

    /** Refreshes the notification with the latest numbers while the recording runs. */
    fun update(state: LiveUi)

    /** Removes the notification and lets the process drop back to the background. */
    fun stop()
}

/** The default for tests and for phones without a foreground service: the recording works while the app is open. */
object NoLiveRecordingKeeper : LiveRecordingKeeper {
    override fun start(state: LiveUi, onStop: () -> Unit) {}

    override fun update(state: LiveUi) {}

    override fun stop() {}
}
