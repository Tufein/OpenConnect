/*
 * OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * The connection flow follows Gadgetbridge's GarminSupport, CommunicatorV2 and FileTransferHandler,
 * https://codeberg.org/Freeyourgadget/Gadgetbridge
 * Copyright (C) 2024-2026 Daniele Gobbetti, José Rebelo, Thomas Kuehne and other Gadgetbridge contributors.
 */
package nl.tufein.openconnect.core.watch.ble

import nl.tufein.openconnect.core.weather.Weather
import nl.tufein.openconnect.core.weather.WeatherPlace
import nl.tufein.openconnect.core.weather.WeatherResult
import nl.tufein.openconnect.core.weather.WeatherService
import nl.tufein.openconnect.core.weather.WeatherWords
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Bluetooth writes to the watch's multi-link send characteristic. The Android side queues them; this must not block. */
fun interface GarminBlePipe {
    fun write(packet: ByteArray)
}

/** How the phone introduces itself to the watch. */
data class PhoneIdentity(val name: String, val manufacturer: String, val model: String)

/**
 * v1.51.0: the weather for a place, for a watch that asks. [get] may block while it asks the network, so the session calls
 * it on a thread of its own, never on the one that delivers the watch's packets.
 */
fun interface PhoneWeather {
    fun get(latitude: Double, longitude: Double): WeatherResult
}

/** Switches on the notification conversation for a session; without it the watch is told notifications are off. */
data class NotificationOptions(
    /** The label of the one action the watch may offer on a notification (dismiss). */
    val dismissLabel: String = "Dismiss",
    /** The name of an app, for the watch's "what is this app called" question. */
    val appName: (String) -> String? = { null },
)

class GarminBleException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason { NOT_READY, REFUSED, TIMEOUT, BROKEN, DISCONNECTED, CLOSED }
}

/**
 * One Bluetooth conversation with a Garmin watch, from the first packet to the last file. It has no Android types:
 * packets from the watch go into [onNotification], packets for the watch come out of [pipe]. The blocking calls
 * ([awaitReady], [listDirectory], [download]) must be called from a background thread, never from the thread that
 * delivers notifications.
 *
 * The flow, as the Garmin Connect app and Gadgetbridge do it:
 * 1. close every handle of our client id, then ask for a handle for GFDI, reliable (MLR) if [useMlr];
 * 2. the watch sends DEVICE_INFORMATION and CONFIGURATION; we answer both, ask for its file types and say we are
 *    ready to sync; the session is then [ready];
 * 3. file 0 is the directory: 16 bytes per file; any other file is fetched by index in chunks that we acknowledge,
 *    each with a running checksum.
 */
class GarminBleSession(
    private val pipe: GarminBlePipe,
    private val phone: PhoneIdentity,
    private val scheduler: Scheduler,
    /** Bytes per Bluetooth write; set it again when the MTU changes. */
    @Volatile var maxWrite: Int = 20,
    private val useMlr: Boolean = true,
    /** True right after pairing: then we also tell the watch that pairing and setup are complete, as Gadgetbridge does. */
    private val firstConnect: Boolean = false,
    private val now: () -> Instant = { Instant.now() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val log: (String) -> Unit = {},
    /** Null for a session that only syncs files; set to also show phone notifications on the watch (see [notifier]). */
    notifications: NotificationOptions? = null,
    /** How long a notification session waits for the watch to ask for notifications before it sends them anyway. */
    private val askGraceMs: Long = ASK_GRACE_MS,
    /** How often a notification session checks that the watch is still there; a quiet link gets a small question. */
    private val heartbeatMs: Long = HEARTBEAT_MS,
    /** How long the watch gets to answer an announcement (the tests make it short). */
    private val answerWaitMs: Long = GarminNotifications.ANSWER_WAIT_MS,
    /** Offer Garmin's real-time heart-rate service on this connection (see [startHeartRate]). */
    private val heartRate: Boolean = false,
) {
    private val lock = Any()

    /** Held while one message's writes go out on a plain link; see [send]. */
    private val plainWrites = Any()
    private val cobs = CobsStream()
    private val readyFuture = CompletableFuture<GarminDeviceInfo>()
    @Volatile private var batteryFuture = CompletableFuture<Int>()
    private var batteryRequestId: Int? = null
    private var nextRequestId = 0

    /** The charge the watch last reported, 0..100, or null until it answers. */
    @Volatile
    var batteryPercent: Int? = null
        private set

    /** Wall-clock time of the latest charge the watch reported, including its own updates. */
    @Volatile
    var batteryReportedAt: Long = 0L
        private set

    /**
     * Called with every charge the watch reports, including updates it sends by itself after the first answer. The
     * future-based [awaitBattery] only covers answers to our own request, so this is how a long-lived notification
     * connection keeps the battery card current.
     */
    @Volatile
    var onBatteryReported: (Int) -> Unit = {}

    /**
     * v1.33.0 (B5): the watch's *Find my phone* (true) and its cancel (false), each after the watch got its ACK. A
     * listener that fails is logged and never costs the watch its answer or the link.
     */
    @Volatile
    var onFindPhone: (Boolean) -> Unit = {}

    /**
     * v1.53.0 (B13): what the watch says about *find my watch*: true once it rings, false once it has stopped (the phone asked
     * it to, the person stopped it on the watch, or the watch refused). A listener that fails is logged and costs nothing.
     */
    @Volatile
    var onWatchRinging: (Boolean) -> Unit = {}

    /** The request id of our last find-my-watch question, until its answer is in (guarded by [lock]). */
    private var findRequestId: Int? = null

    /**
     * v1.60.0 (B20): the watch's list of Connect IQ apps, once it answers [askInstalledApps]; null when the answer came in
     * pieces that do not fit together or could not be read. A listener that fails is logged and costs nothing.
     */
    @Volatile
    var onInstalledApps: (GarminInstalledApps.Listing?) -> Unit = {}

    /** The request id of our last question for the apps, until the whole answer is in (guarded by [lock]). */
    private var appsRequestId: Int? = null

    /**
     * v1.61.0 (B21): the watch asks for a sync ([GarminSyncRequest.worthSyncing] only: new activities, workouts, a night, or
     * the person chose *Sync* on the watch). The watch often asks right after it connects, before anyone could listen: a
     * request that comes while nobody listens is kept (the latest one) and handed over as soon as a listener is set. A
     * listener that fails is logged and costs nothing.
     */
    var onSyncWanted: ((GarminSyncRequest) -> Unit)?
        get() = syncListener
        set(value) {
            val held = synchronized(lock) {
                syncListener = value
                heldSyncRequest.takeIf { value != null }.also { if (value != null) heldSyncRequest = null }
            }
            if (value != null && held != null) deliverSyncRequest(value, held)
        }

    @Volatile private var syncListener: ((GarminSyncRequest) -> Unit)? = null

    /** A request that came while nobody listened (guarded by [lock]). */
    private var heldSyncRequest: GarminSyncRequest? = null

    /** The pieces of that answer so far (guarded by [lock]): a long list comes in several. */
    private val appsJoiner = ChunkJoiner()

    /**
     * v1.42.0 (B4): the phone's appointments between two moments, for the watch's calendar question. The default has
     * none, so the watch hears "OK, no events" as before; the app hands in a reader only while the switch is on. Called
     * on the thread that delivers the watch's packets; a reader that fails is logged and the watch hears "no events".
     */
    @Volatile
    var calendar: (from: Instant, to: Instant) -> List<CalendarItem> = { _, _ -> emptyList() }

    /**
     * v1.45.0 (B6): the phone's music player for the watch's music controls. Null (the default) keeps the old answers:
     * "no commands" to the watch's question and "unsupported" to a command. Set it before [start]: from the moment the
     * session is ready it tells the watch what plays, and it stops watching when the session ends.
     */
    @Volatile
    var music: PhoneMusic? = null

    /** Held while a now-playing update is worked out and sent, so two updates cannot pass each other. */
    private val musicLock = Any()
    private var musicWatch: AutoCloseable? = null
    private var musicLatest: NowPlaying? = null
    private var musicSent: NowPlaying? = null

    /**
     * v1.51.0: the weather for the watch's weather widget. Null (the default) keeps the old answers: an ACK to the watch's
     * weather request and "timed out" to its web questions. Set it before [start]. The watch asks in two ways, with GFDI
     * message 5014 (the answer is FIT records) and with a web address on Garmin's weather server (the answer is JSON);
     * both are answered from this.
     */
    @Volatile
    var weather: PhoneWeather? = null

    /**
     * v1.56.0 (B14): the place the person chose in the app, for a weather question in which the watch names none (a watch
     * without a position fix asks like that). Asked at every question, so a new choice counts at once. The default
     * answers null, which keeps v1.55.0: no place, no weather. A place the watch names always wins.
     */
    @Volatile
    var weatherPlace: () -> WeatherPlace? = { null }

    /** The words a weather description is written in (the app gives the phone's language). */
    @Volatile
    var weatherWords: WeatherWords = WeatherWords.ENGLISH

    /** Called with the weather each time the watch has been given some, so the app can show what it got. */
    @Volatile
    var onWeatherSent: (Weather) -> Unit = {}

    /** Asking the weather service takes a while; it happens here, off the Bluetooth thread. Made when first needed. */
    private val weatherWorker by lazy { Executors.newSingleThreadExecutor { r -> Thread(r, "garmin-weather").apply { isDaemon = true } } }

    /** The weather records still to send after the watch's last answer (call with [lock] held). */
    private var fitQueue: ArrayDeque<GfdiMessage>? = null
    private var fitWeather: Weather? = null

    /** Protobuf answers longer than one chunk, by request id, until the watch has confirmed their last piece. */
    private val longAnswers = HashMap<Int, ByteArray>()

    /** Data the watch was told to fetch (see [GarminDataTransfer]), by number. */
    private val transfers = HashMap<Int, ByteArray>()
    private var nextTransfer = 1

    /**
     * v1.57.0: ask the watch for its real-time steps once it is ready (set it before [start]); [onSteps] hears the steps
     * counted so far today and the day's goal (null when the watch gave no usable one) each time the watch reports them.
     * Off by default: then nothing is registered and nothing changes. A listener that fails is logged and costs nothing.
     */
    @Volatile
    var liveSteps: Boolean = false

    @Volatile
    var onSteps: (steps: Int, goal: Int?) -> Unit = { _, _ -> }

    /** The handle the watch gave its real-time steps service, or null (guarded by [lock]). */
    private var stepsHandle: Int? = null

    /** A packet of the steps service this app cannot read is logged once per connection, not every few seconds. */
    @Volatile
    private var stepsUnreadableLogged = false

    /**
     * v1.58.0: ask the watch for the calories, floors, Body Battery and breathing services as well (see [GarminLiveStats]),
     * set before [start]; [onStat] hears every reading. Off by default, and apart from [liveSteps] because each service is
     * one more thing a watch has to answer. A listener that fails is logged and costs nothing.
     */
    @Volatile
    var liveStats: Boolean = false

    /**
     * v1.63.0 (B23): whether the watch may upload new files by itself, told to it after the handshake (Gadgetbridge always
     * says yes). The watch then asks the phone to sync when it has something new ([onSyncWanted]). Set it before [start];
     * [changeAutoUpload] tells an open connection again.
     */
    @Volatile
    var autoUpload: Boolean = true

    @Volatile
    var onStat: (GarminLiveStats.Reading) -> Unit = {}

    /** The services of [GarminLiveStats] the watch gave a handle: handle to service (guarded by [lock]). */
    private val statHandles = HashMap<Int, Int>()

    /** The services whose unreadable packet was logged already on this connection (guarded by [lock]). */
    private val statUnreadableLogged = HashSet<Int>()

    /**
     * v1.59.0: the live services whose first reading has been logged on this connection (guarded by [lock]), by service
     * number. The line says only that a reading came, never what it said; the watch check reads it as "this works".
     */
    private val firstHeard = HashSet<Int>()

    /** Logs "the first reading arrived" for [service] once per connection. */
    private fun firstReading(service: Int, name: String) {
        val first = synchronized(lock) { firstHeard.add(service) }
        if (first) log("real-time $name: the first reading arrived")
    }

    private val heartRateReady = CompletableFuture<Unit>()
    private var heartRateHandle: Int? = null

    /** The listener for Garmin's real-time heart-rate service, if one is subscribed. */
    @Volatile
    private var heartRateListener: ((bpm: Int, restingBpm: Int?) -> Unit)? = null

    @Volatile
    private var heartRateEnded: ((String?) -> Unit)? = null

    /** Whether the watch already got the subscribe byte for the current handle, so a start and a registration cannot both send it. */
    @Volatile
    private var heartRateSubscribed = false

    private var gfdiHandle: Int? = null
    private var mlr: MlrChannel? = null
    private var triedPlain = false
    private var info: GarminDeviceInfo? = null
    private var initialized = false
    private var assumeTimer: Scheduler.Cancellable? = null
    private var heartbeat: Scheduler.Cancellable? = null
    @Volatile private var closed = false

    /** When anything last came in from the watch (any packet at all), in epoch milliseconds; 0 before the first. */
    @Volatile private var lastHeardMs = 0L

    /** How many whole GFDI messages came in from the watch: the link can carry acknowledgements while this stands still. */
    private val messagesIn = java.util.concurrent.atomic.AtomicLong()

    /** Seconds since the watch last sent anything, or null when it never has: a link that went quiet shows here. */
    fun heardSecondsAgo(): Long? = heardMillisAgo()?.let { it / 1000 }

    private fun heardMillisAgo(): Long? = lastHeardMs.takeIf { it > 0 }?.let { (now().toEpochMilli() - it).coerceAtLeast(0) }
    private var transfer: Transfer? = null

    /** The file the phone is sending to the watch right now, if any (guarded by [lock]); see [upload]. */
    private var sending: UploadRun? = null

    /**
     * The notification conversation, when this session was made with [NotificationOptions]: hand it notifications with
     * [GarminNotifications.post] and [GarminNotifications.remove].
     */
    val notifier: GarminNotifications? = notifications?.let {
        GarminNotifications(
            send = ::send, scheduler = scheduler, zone = zone, now = now, dismissLabel = it.dismissLabel,
            appName = it.appName, log = log, heardAgo = ::heardSecondsAgo, answerWaitMs = answerWaitMs,
            watchMessages = { messagesIn.get() },
            // the watch took the announcement on the link but its message layer says nothing: a new connection gets it going
            onStalled = { fail(GarminBleException(GarminBleException.Reason.DISCONNECTED, "The watch stopped answering; connecting again")) },
        )
    }

    /**
     * Called once when the session ends, for whatever reason: [GarminBleException.Reason.CLOSED] when we closed it,
     * anything else when the link broke. A connection kept open for notifications uses it to know it must reconnect.
     * It may be called from a Bluetooth thread.
     */
    @Volatile var onEnded: (GarminBleException) -> Unit = {}

    /** True once the session has ended, whatever the reason. */
    val isEnded: Boolean get() = closed

    /** The watch's own description, once it has sent it. */
    val deviceInfo: GarminDeviceInfo? get() = synchronized(lock) { info }

    val ready: Boolean get() = readyFuture.isDone && !readyFuture.isCompletedExceptionally

    /** Starts the conversation; call once notifications on the receive characteristic are on. */
    fun start() {
        log("closing all handles")
        pipe.write(MultiLink.closeAll())
    }

    fun awaitReady(timeoutMs: Long = 30_000): GarminDeviceInfo = try {
        readyFuture.get(timeoutMs, TimeUnit.MILLISECONDS)
    } catch (e: TimeoutException) {
        throw GarminBleException(GarminBleException.Reason.TIMEOUT, "The watch did not finish the handshake")
    } catch (e: ExecutionException) {
        throw (e.cause as? GarminBleException) ?: GarminBleException(GarminBleException.Reason.BROKEN, e.cause?.message ?: "handshake failed")
    }

    /** The charge the watch reports, or null when it did not answer within [timeoutMs]; never throws. */
    fun awaitBattery(timeoutMs: Long = 2_000): Int? = try {
        batteryFuture.get(timeoutMs, TimeUnit.MILLISECONDS)
    } catch (e: Exception) {
        batteryPercent
    }

    /**
     * Waits until the watch has given a handle for its real-time heart-rate service and the subscription went out.
     * Only meaningful on a session made with `heartRate = true`.
     */
    fun awaitHeartRate(timeoutMs: Long = 5_000) {
        if (!heartRate) throw GarminBleException(GarminBleException.Reason.REFUSED, "Heart rate is not enabled on this connection")
        try {
            heartRateReady.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            throw GarminBleException(GarminBleException.Reason.TIMEOUT, "The watch did not start its heart-rate service")
        } catch (e: ExecutionException) {
            throw (e.cause as? GarminBleException) ?: GarminBleException(GarminBleException.Reason.REFUSED, e.cause?.message ?: "Heart rate was refused")
        }
    }

    /**
     * Subscribes to the watch's own heart-rate stream. Unlike the standard Bluetooth heart-rate service, this works
     * without "broadcast heart rate" on the watch. It carries beats per minute and, when known, the resting rate;
     * it has no beat-to-beat intervals, so HRV stays empty.
     *
     * Close the result to stop the stream. [onEnded] is told when the session ends; a deliberate stop passes null.
     */
    fun startHeartRate(
        onBpm: (bpm: Int, restingBpm: Int?) -> Unit,
        onEnded: (String?) -> Unit = {},
    ): AutoCloseable {
        if (!heartRate) throw GarminBleException(GarminBleException.Reason.REFUSED, "Heart rate is not enabled on this connection")
        heartRateListener = onBpm
        heartRateEnded = onEnded
        subscribeHeartRate(true)
        return AutoCloseable {
            if (heartRateListener === onBpm) {
                heartRateListener = null
                heartRateEnded = null
                subscribeHeartRate(false)
            }
        }
    }

    private fun subscribeHeartRate(on: Boolean) {
        val handle = synchronized(lock) {
            if (closed) return
            val current = heartRateHandle ?: return
            if (on == heartRateSubscribed) return
            heartRateSubscribed = on
            current
        }
        pipe.write(byteArrayOf(handle.toByte(), if (on) 1 else 0))
        log(if (on) "real-time heart rate: subscribed on handle $handle" else "real-time heart rate: stopped on handle $handle")
    }

    fun onNotification(packet: ByteArray) {
        if (closed || packet.isEmpty()) return
        lastHeardMs = now().toEpochMilli()
        val (channel, gfdi) = synchronized(lock) { mlr to gfdiHandle }
        if (channel != null && gfdi != null && MlrChannel.isMlr(packet) && MlrChannel.handleOf(packet) == (gfdi and 0x07)) {
            channel.onPacket(packet)
            return
        }
        val handle = packet[0].toInt() and 0xFF
        val (heart, steps) = synchronized(lock) { heartRateHandle to stepsHandle }
        val statService = synchronized(lock) { statHandles[handle] }
        when {
            handle == 0 -> onManagement(packet)
            handle == heart -> onHeartRateBytes(packet.copyOfRange(1, packet.size))
            handle == steps -> onStepsBytes(packet.copyOfRange(1, packet.size))
            statService != null -> onStatBytes(statService, packet.copyOfRange(1, packet.size))
            handle == gfdi -> onGfdiBytes(packet.copyOfRange(1, packet.size))
            else -> log("packet for unknown handle $handle")
        }
    }

    /** Garmin's real-time heart-rate payload: [padding, bpm, resting bpm]; resting is 0 when it is not known. */
    private fun onHeartRateBytes(payload: ByteArray) {
        if (payload.size < 3) return
        val bpm = payload[1].toInt() and 0xFF
        if (bpm !in 1..250) return
        val resting = (payload[2].toInt() and 0xFF).takeIf { it in 1..250 }
        firstReading(MultiLink.SERVICE_REALTIME_HR, "heart rate")
        heartRateListener?.invoke(bpm, resting)
    }

    /** Garmin's real-time steps payload: the day's steps and goal, see [GarminLiveSteps]. */
    private fun onStepsBytes(payload: ByteArray) {
        val reading = GarminLiveSteps.parse(payload)
        if (reading == null) {
            if (!stepsUnreadableLogged) {
                stepsUnreadableLogged = true
                log("real-time steps: a packet of ${payload.size} bytes this app cannot read")
            }
            return
        }
        firstReading(MultiLink.SERVICE_REALTIME_STEPS, "steps")
        try {
            onSteps(reading.steps, reading.goal)
        } catch (e: Exception) {
            log("real-time steps: ${e::class.java.simpleName}")
        }
    }

    /**
     * One packet of the calories, floors, Body Battery or breathing service. The log says which service had a packet it could
     * not read, once per connection, and never what a reading said.
     */
    private fun onStatBytes(service: Int, payload: ByteArray) {
        val reading = GarminLiveStats.parse(service, payload)
        if (reading == null) {
            val first = synchronized(lock) { statUnreadableLogged.add(service) }
            if (first) log("real-time ${GarminLiveStats.name(service)}: a packet of ${payload.size} bytes this app cannot read")
            return
        }
        if (reading == GarminLiveStats.NotKnown) return
        firstReading(service, GarminLiveStats.name(service))
        try {
            onStat(reading)
        } catch (e: Exception) {
            log("real-time ${GarminLiveStats.name(service)}: ${e::class.java.simpleName}")
        }
    }

    /** The phone lost the connection: everything waiting fails. */
    fun onDisconnected(reason: String = "The watch disconnected") {
        fail(GarminBleException(GarminBleException.Reason.DISCONNECTED, reason))
    }

    fun close() {
        fail(GarminBleException(GarminBleException.Reason.CLOSED, "closed"))
    }

    private fun fail(error: GarminBleException) {
        val pending: Transfer?
        synchronized(lock) {
            if (closed) return
            closed = true
            mlr?.close()
            pending = transfer
            transfer = null
        }
        assumeTimer?.cancel()
        heartbeat?.cancel()
        notifier?.close()
        readyFuture.completeExceptionally(error)
        heartRateReady.completeExceptionally(error)
        val hrEnded = heartRateEnded
        heartRateEnded = null
        heartRateListener = null
        heartRateSubscribed = false
        pending?.result?.completeExceptionally(error)
        synchronized(lock) { sending.also { sending = null } }?.result?.completeExceptionally(error)
        hrEnded?.let { callback -> runCatching { callback(if (error.reason == GarminBleException.Reason.CLOSED) null else error.message) }.onFailure { } }
        val watching = synchronized(musicLock) { musicWatch.also { musicWatch = null } }
        watching?.let { runCatching { it.close() }.onFailure { } }
        synchronized(lock) {
            fitQueue = null
            longAnswers.clear()
            transfers.clear()
        }
        // the lazy worker is only made (and so only stopped) if the watch ever asked for weather
        if (weather != null) weatherWorker.shutdownNow()
        runCatching { onEnded(error) }.onFailure { } // a listener that throws must not break the shutdown
    }

    // ------------------------------------------------------------------------------- multi-link

    private fun onManagement(packet: ByteArray) {
        when (val m = MultiLink.parseManagement(packet)) {
            null, MultiLink.Management.Other -> Unit
            MultiLink.Management.AllClosed -> {
                synchronized(lock) {
                    mlr?.close()
                    mlr = null
                    gfdiHandle = null
                    heartRateHandle = null
                    heartRateSubscribed = false
                    stepsHandle = null
                    statHandles.clear()
                }
                registerGfdi(useMlr)
            }
            is MultiLink.Management.Registered -> {
                if (m.service == MultiLink.SERVICE_REALTIME_HR) {
                    if (m.status != 0) {
                        log("real-time heart rate refused (status ${m.status})")
                        heartRateReady.completeExceptionally(
                            GarminBleException(GarminBleException.Reason.REFUSED, "The watch refused its heart-rate service (status ${m.status})"),
                        )
                        return
                    }
                    synchronized(lock) {
                        heartRateHandle = m.handle
                        heartRateSubscribed = false
                    }
                    log("real-time heart rate on handle ${m.handle}")
                    heartRateReady.complete(Unit)
                    if (heartRateListener != null) subscribeHeartRate(true)
                    return
                }
                if (m.service == MultiLink.SERVICE_REALTIME_STEPS) {
                    if (m.status != 0) {
                        log("real-time steps refused (status ${m.status})")
                        return
                    }
                    synchronized(lock) { stepsHandle = m.handle }
                    log("real-time steps on handle ${m.handle}")
                    return
                }
                if (m.service in GarminLiveStats.SERVICES) {
                    val name = GarminLiveStats.name(m.service)
                    if (m.status != 0) {
                        log("real-time $name refused (status ${m.status})")
                        return
                    }
                    synchronized(lock) { statHandles[m.handle] = m.service }
                    log("real-time $name on handle ${m.handle}")
                    return
                }
                if (m.service != MultiLink.SERVICE_GFDI) return
                if (m.status != 0) {
                    log("GFDI registration refused (status ${m.status})")
                    if (useMlr && !triedPlain) {
                        triedPlain = true
                        registerGfdi(false)
                    } else {
                        fail(GarminBleException(GarminBleException.Reason.REFUSED, "The watch refused the connection (status ${m.status})"))
                    }
                    return
                }
                synchronized(lock) {
                    mlr?.close()
                    gfdiHandle = m.handle
                    mlr = if (m.reliable) {
                        MlrChannel(
                            m.handle, maxWrite, pipe::write, ::onGfdiBytes, scheduler, log = log,
                            onDead = { fail(GarminBleException(GarminBleException.Reason.DISCONNECTED, "The watch stopped acknowledging what we send")) },
                        )
                    } else {
                        null
                    }
                }
                log("GFDI on handle ${m.handle}${if (m.reliable) " (reliable)" else ""}")
                // The real-time service is registered at the end of the handshake, not here: a fenix 8 ignores
                // service registrations that arrive before it has sent its configuration.
            }
            is MultiLink.Management.HandleClosed -> {
                val heart = synchronized(lock) { m.service == MultiLink.SERVICE_REALTIME_HR && m.handle == heartRateHandle }
                if (heart) {
                    synchronized(lock) { heartRateHandle = null }
                    log("the watch closed its real-time heart rate")
                    heartRateReady.completeExceptionally(
                        GarminBleException(GarminBleException.Reason.DISCONNECTED, "The watch closed its heart-rate service"),
                    )
                }
                val steps = synchronized(lock) { m.service == MultiLink.SERVICE_REALTIME_STEPS && m.handle == stepsHandle }
                if (steps) {
                    synchronized(lock) { stepsHandle = null }
                    log("the watch closed its real-time steps")
                }
                if (m.service in GarminLiveStats.SERVICES) {
                    val removed = synchronized(lock) { statHandles[m.handle] == m.service && statHandles.remove(m.handle) != null }
                    if (removed) log("the watch closed its real-time ${GarminLiveStats.name(m.service)}")
                }
                val ours = synchronized(lock) { m.service == MultiLink.SERVICE_GFDI && m.handle == gfdiHandle }
                if (ours) {
                    log("the watch closed GFDI; registering again")
                    synchronized(lock) {
                        mlr?.close()
                        mlr = null
                        gfdiHandle = null
                    }
                    registerGfdi(useMlr)
                }
            }
        }
    }

    private fun registerGfdi(reliable: Boolean) {
        pipe.write(MultiLink.register(MultiLink.SERVICE_GFDI, reliable))
    }

    private fun registerSteps() {
        if (!liveSteps) return
        val already = synchronized(lock) { stepsHandle }
        if (already == null) pipe.write(MultiLink.register(MultiLink.SERVICE_REALTIME_STEPS, reliable = false))
    }

    /** Asks for a handle for each of the calories, floors, Body Battery and breathing services, but only when the app wants them. */
    private fun registerStats() {
        if (!liveStats) return
        for (service in GarminLiveStats.SERVICES) {
            val already = synchronized(lock) { statHandles.containsValue(service) }
            if (!already) pipe.write(MultiLink.register(service, reliable = false))
        }
    }

    private fun registerHeartRate() {
        if (!heartRate) return
        val already = synchronized(lock) { heartRateHandle }
        if (already == null) pipe.write(MultiLink.register(MultiLink.SERVICE_REALTIME_HR, reliable = false))
    }

    private fun onGfdiBytes(bytes: ByteArray) {
        for (frame in synchronized(cobs) { cobs.feed(bytes) }) {
            val message = try {
                GfdiMessage.parse(frame)
            } catch (e: GfdiFormatException) {
                log("dropped a message: ${e.message}")
                continue
            }
            messagesIn.incrementAndGet()
            try {
                handle(message)
            } catch (e: GfdiFormatException) {
                log("could not read message ${message.type}: ${e.message}")
            }
        }
    }

    private fun send(message: GfdiMessage) {
        val (handle, channel) = synchronized(lock) { gfdiHandle to mlr }
        if (handle == null || closed) return
        // what the phone starts (answers and the bulk of file and notification data are left out, the notifier logs its own)
        if (message.type != GfdiType.RESPONSE && message.type != GfdiType.NOTIFICATION_DATA && message.type != GfdiType.FILE_TRANSFER_DATA) {
            log("to the watch: ${GfdiType.describe(message.type)}${channel?.let { ", link: ${it.state()}" }.orEmpty()}")
        }
        val payload = Cobs.encode(message.encode())
        if (channel != null) {
            channel.maxPacketSize = maxWrite
            channel.send(payload)
            return
        }
        // A plain link has no channel to keep a message's writes together, and the phone sends from more than one thread
        // (the Bluetooth callback answering the watch, the app asking for a file): one message's writes go out as a block.
        val chunk = maxWrite - 1
        synchronized(plainWrites) {
            var pos = 0
            while (pos < payload.size) {
                val end = minOf(payload.size, pos + chunk)
                pipe.write(byteArrayOf(handle.toByte()) + payload.copyOfRange(pos, end))
                pos = end
            }
        }
    }

    // --------------------------------------------------------------------------------------- GFDI

    private fun handle(message: GfdiMessage) {
        if (message.type == GfdiType.RESPONSE) {
            // the watch confirming our protobuf answers is not worth a line each (every 30 s); onResponse logs a refusal
            if (!isProtobufConfirmation(message) && !isUploadPieceConfirmation(message)) log("watch answered ${answerText(message)}")
        } else if (message.type != GfdiType.FILE_TRANSFER_DATA && message.type != GfdiType.PROTOBUF_REQUEST) {
            // a protobuf question gets a line of its own that names it, below
            log("watch sent ${GfdiType.describe(message.type)}")
        }
        when (message.type) {
            GfdiType.DEVICE_INFORMATION -> {
                val device = GarminDeviceInfo.parse(message)
                synchronized(lock) { info = device }
                val known = device.recognised?.let { "${it.displayName} (${it.recognisedBy.label})" } ?: "no known model"
                log("watch: ${device.deviceName} ${device.deviceModel}, software ${device.softwareVersionText}, protocol ${device.protocolVersion}, recognised as $known")
                send(GfdiMessage.response(GfdiType.DEVICE_INFORMATION))
                send(GfdiOut.deviceInformationReply(device, phone.name, phone.manufacturer, phone.model))
            }
            GfdiType.CONFIGURATION -> {
                send(GfdiMessage.response(GfdiType.CONFIGURATION))
                send(GfdiOut.configuration())
                completeInitialization()
            }
            GfdiType.CURRENT_TIME_REQUEST -> answerTime(message)
            GfdiType.AUTH_NEGOTIATION -> {
                val r = message.reader()
                val unknown = r.byte()
                val flags = r.int()
                send(
                    GfdiMessage.response(GfdiType.AUTH_NEGOTIATION) {
                        byte(0) // "guess ok"
                        byte(unknown)
                        int(flags)
                    },
                )
            }
            // the watch's answer to a notification chunk belongs to the notification conversation; any other answer is ours
            GfdiType.RESPONSE -> if (notifier?.handle(message) != true && !onLongAnswerConfirmed(message)) onResponse(message.reader())
            GfdiType.NOTIFICATION_SUBSCRIPTION -> notifier?.handle(message) ?: declineNotifications(message)
            GfdiType.NOTIFICATION_CONTROL -> if (notifier?.handle(message) != true) log("ignored a notification message; notifications are off")
            GfdiType.FILE_TRANSFER_DATA -> onFileData(message.reader())
            GfdiType.PROTOBUF_REQUEST, GfdiType.PROTOBUF_RESPONSE -> onProtobuf(message)
            // the watch asks which music commands we can do: none unless music is on (then all, as Gadgetbridge answers)
            GfdiType.MUSIC_CONTROL_CAPABILITIES -> onMusicCapabilities()
            GfdiType.MUSIC_CONTROL -> onMusicCommand(message)
            GfdiType.WEATHER_REQUEST -> onWeatherRequest(message)
            GfdiType.BATTERY_STATUS, GfdiType.FILE_AVAILABLE,
            -> send(GfdiMessage.response(message.type))
            GfdiType.SYNCHRONIZATION -> {
                send(GfdiMessage.response(message.type))
                onSyncRequest(message)
            }
            GfdiType.FIND_MY_PHONE_REQUEST, GfdiType.FIND_MY_PHONE_CANCEL -> {
                send(GfdiMessage.response(message.type))
                val start = message.type == GfdiType.FIND_MY_PHONE_REQUEST
                // the payload's meaning is not confirmed on a fenix 8 yet: its size goes in the log, to compare
                log(if (start) "the watch is looking for the phone (${message.payload.size} bytes)" else "the watch stopped looking for the phone")
                try {
                    onFindPhone(start)
                } catch (e: Exception) {
                    log("find my phone: ${e::class.java.simpleName}")
                }
            }
            // every message gets an answer, as Gadgetbridge does: one we do not handle gets "unsupported", never silence
            else -> send(GfdiMessage.response(message.type, GfdiStatus.UNSUPPORTED))
        }
    }

    /**
     * v1.61.0 (B21): the watch has something new. The log says what kind of request it was and which kinds of file it named
     * (never a file or a value); one worth a sync goes to [onSyncWanted], or waits there for a listener.
     */
    private fun onSyncRequest(message: GfdiMessage) {
        val request = GarminSyncRequest.parse(message.payload)
        if (request == null) {
            log("the watch asked for a sync in a way this app cannot read (${message.payload.size} bytes)")
            return
        }
        val what = "${request.type.name.lowercase()}: ${request.kinds.joinToString(", ").ifEmpty { "nothing named" }}"
        if (!request.worthSyncing) {
            log("the watch has something new ($what); that waits for the next sync")
            return
        }
        log("the watch asks for a sync ($what)")
        val listener = synchronized(lock) { syncListener ?: run { heldSyncRequest = request; null } } ?: return
        deliverSyncRequest(listener, request)
    }

    private fun deliverSyncRequest(listener: (GarminSyncRequest) -> Unit, request: GarminSyncRequest) {
        try {
            listener(request)
        } catch (e: Exception) {
            log("sync request: ${e::class.java.simpleName}")
        }
    }

    /**
     * We hardly speak protobuf (location, calendars, Connect IQ web requests and the like). A plain ACK made the watch wait
     * for an answer that never came and ask again a minute later; on a fenix 8 it stopped answering anything after the second
     * round. So a whole question this app can answer with "nothing" ([GarminProtobuf.replyTo]: the calendar, Connect IQ web
     * requests) gets a plain ACK and then that answer, as Gadgetbridge does. Every other chunk is answered as Gadgetbridge
     * answers a request it does not handle: kept while more is coming, "discarded, unknown request" on the last one. The log
     * names the service, never the content.
     */
    private fun onProtobuf(message: GfdiMessage) {
        val chunk = GarminProtobuf.parse(message)
        val asked = synchronized(lock) { batteryRequestId }
        if (message.type == GfdiType.PROTOBUF_RESPONSE) {
            val level = if (chunk.last) GarminProtobuf.batteryLevel(chunk.data) else null
            // Garmin sends fresh charges on its own too ("enable battery updates" in Gadgetbridge). That response
            // does not carry our request id, so accepting only our own id made the card miss every later update.
            if (level != null) {
                synchronized(lock) { if (batteryRequestId == chunk.requestId) batteryRequestId = null }
                send(GarminProtobuf.accepted(message.type, chunk))
                batteryPercent = level
                batteryReportedAt = System.currentTimeMillis()
                onBatteryReported(level)
                batteryFuture.complete(level)
                log("watch battery: $level%")
                return
            }
            if (asked != null && chunk.requestId == asked) {
                // our own answer without a level: confirm it as kept, as before
                send(GarminProtobuf.accepted(message.type, chunk))
                if (chunk.last) log("watch battery: no level in the answer")
                return
            }
        }
        if (message.type == GfdiType.PROTOBUF_RESPONSE && onFindWatchAnswer(message, chunk)) return
        if (message.type == GfdiType.PROTOBUF_RESPONSE && onInstalledAppsAnswer(message, chunk)) return
        val whole = message.type == GfdiType.PROTOBUF_REQUEST && chunk.offset == 0 && chunk.last
        if (whole && onWeatherQuestion(chunk)) return
        if (whole && onDataTransfer(chunk)) return
        // the person stopped the ringing on the watch: tell the app, then answer as for any question this app does not handle
        if (whole && GarminFindWatch.read(chunk.data) == GarminFindWatch.Event.FOUND_ON_WATCH) {
            tellRinging(false, "find my watch: the watch was found (stopped on the watch)")
        }
        val reply = if (whole) calendarReply(chunk.data) ?: GarminProtobuf.replyTo(chunk.data) else null
        if (reply != null) {
            log("${GarminProtobuf.LOG_PREFIX}${GarminProtobuf.describe(chunk.data)}; ${reply.said}")
            send(GfdiMessage.response(message.type))
            send(GarminProtobuf.response(chunk.requestId, reply.smart))
            return
        }
        if (chunk.offset == 0) {
            val what = GarminProtobuf.describe(chunk.data)
            val more = if (chunk.last) "" else " (in parts)"
            log("${GarminProtobuf.LOG_PREFIX}$what$more; not handled, the watch is told so")
        }
        send(GarminProtobuf.answer(message.type, chunk))
    }

    /**
     * The answer to a calendar question, with the appointments of today and tomorrow that [calendar] gives, or null when
     * [smart] is something else. Only counts go in the log, never a title or a place.
     */
    private fun calendarReply(smart: ByteArray): GarminProtobuf.Reply? {
        val request = GarminCalendar.parseRequest(smart) ?: return null
        val at = now()
        val range = GarminCalendar.range(request, at, zone())
        val items = if (range == null) {
            emptyList()
        } else {
            try {
                calendar(range.first, range.second)
            } catch (e: Exception) {
                log("calendar: ${e::class.java.simpleName}")
                emptyList()
            }
        }
        val answer = GarminCalendar.answer(request, items, range, at)
        val said = when {
            answer.sent == 0 -> "answered: no calendar events"
            answer.left > 0 -> "answered: ${answer.sent} calendar events (${answer.left} did not fit)"
            else -> "answered: ${answer.sent} calendar events"
        }
        return GarminProtobuf.Reply(answer.smart, said)
    }

    /** True for the watch's ACK to one of our protobuf answers. */
    private fun isProtobufConfirmation(message: GfdiMessage): Boolean = try {
        val r = message.reader()
        r.short() == GfdiType.PROTOBUF_RESPONSE && r.byte() == GfdiStatus.ACK
    } catch (e: GfdiFormatException) {
        false
    }

    /** The watch confirming a piece of an upload is one of hundreds: the upload logs its own progress, a refusal is logged below. */
    private fun isUploadPieceConfirmation(message: GfdiMessage): Boolean = try {
        val r = message.reader()
        r.short() == GfdiType.FILE_TRANSFER_DATA && r.byte() == GfdiStatus.ACK
    } catch (e: GfdiFormatException) {
        false
    }

    /** What a RESPONSE from the watch says, for the log: which message it answers and with what status. */
    private fun answerText(message: GfdiMessage): String = try {
        val r = message.reader()
        val original = r.short()
        val status = r.byte()
        "${GfdiType.describe(original)}: ${GfdiStatus.name(status)}"
    } catch (e: GfdiFormatException) {
        "(unreadable answer)"
    }

    /** A session that only syncs files answers the watch's "may I send you notifications" with no, as Gadgetbridge does when they are off. */
    private fun declineNotifications(message: GfdiMessage) {
        val requested = try {
            GfdiNotifications.parseSubscription(message)
        } catch (e: GfdiFormatException) {
            log("unreadable notification subscription: ${e.message}")
            return
        }
        send(GfdiNotifications.subscriptionReply(requested, allowed = false))
    }

    /** Asks for the charge once; the answer arrives as PROTOBUF_RESPONSE and is confirmed as kept. */
    private fun askBattery() {
        val id = synchronized(lock) {
            if (batteryRequestId != null) return
            val next = (nextRequestId + 1) and 0xFFFF
            nextRequestId = next
            batteryRequestId = next
            next
        }
        send(GarminProtobuf.batteryRequest(id))
    }

    /**
     * Asks the watch for its charge once more. A Garmin recalculates its gauge just after the handshake and the first
     * answer can be a percent lower than what the watch itself shows a moment later; the sync is a good moment for a
     * second, fresher answer. The earlier value stays until the new one arrives.
     */
    fun refreshBattery() {
        val id = synchronized(lock) {
            if (closed) return
            val next = (nextRequestId + 1) and 0xFFFF
            nextRequestId = next
            batteryRequestId = next
            batteryFuture = CompletableFuture()
            next
        }
        send(GarminProtobuf.batteryRequest(id))
    }

    /**
     * v1.53.0 (B13): asks the watch to ring ([start]) or to stop. False when the link is closed or the handshake is not
     * done. The answer arrives through [onWatchRinging]; the log says what was asked and what came back, nothing else.
     */
    fun findWatch(start: Boolean): Boolean {
        val id = synchronized(lock) {
            if (closed || !initialized) return false
            val next = (nextRequestId + 1) and 0xFFFF
            nextRequestId = next
            findRequestId = next
            next
        }
        log(if (start) "find my watch: asked the watch to ring" else "find my watch: asked the watch to stop")
        send(GarminProtobuf.request(id, GarminFindWatch.question(start)))
        return true
    }

    /** The watch's answer to [findWatch], confirmed as kept; true when [chunk] was that answer. */
    private fun onFindWatchAnswer(message: GfdiMessage, chunk: GarminProtobuf.Chunk): Boolean {
        val asked = synchronized(lock) { findRequestId } ?: return false
        if (chunk.requestId != asked) return false
        send(GarminProtobuf.accepted(message.type, chunk))
        if (!chunk.last) return true
        synchronized(lock) { if (findRequestId == asked) findRequestId = null }
        when (GarminFindWatch.read(chunk.data)) {
            GarminFindWatch.Event.RINGING -> tellRinging(true, "find my watch: the watch is ringing")
            GarminFindWatch.Event.STOPPED -> tellRinging(false, "find my watch: the watch stopped ringing")
            GarminFindWatch.Event.REFUSED -> tellRinging(false, "find my watch: the watch said no")
            else -> log("find my watch: an answer this app does not use")
        }
        return true
    }

    /**
     * v1.60.0 (B20): asks the watch which Connect IQ apps it has. False when the link is closed or the handshake is not done.
     * The answer arrives through [onInstalledApps]; the log says that the phone asked and how many apps came back, never
     * which.
     */
    fun askInstalledApps(): Boolean {
        val id = synchronized(lock) {
            if (closed || !initialized) return false
            val next = (nextRequestId + 1) and 0xFFFF
            nextRequestId = next
            appsRequestId = next
            next
        }
        log("connect iq: asked the watch for its apps")
        send(GarminProtobuf.request(id, GarminInstalledApps.question()))
        return true
    }

    /** A piece of the answer to [askInstalledApps], confirmed as kept; true when [chunk] belongs to that answer. */
    private fun onInstalledAppsAnswer(message: GfdiMessage, chunk: GarminProtobuf.Chunk): Boolean {
        val step = synchronized(lock) {
            val asked = appsRequestId ?: return false
            if (chunk.requestId != asked) return false
            appsJoiner.add(chunk).also { if (it !is ChunkJoiner.Step.More) appsRequestId = null }
        }
        send(GarminProtobuf.accepted(message.type, chunk))
        val listing = when (step) {
            ChunkJoiner.Step.More -> return true
            is ChunkJoiner.Step.Broken -> {
                log("connect iq: the answer came in pieces that do not fit together (${step.why})")
                null
            }
            is ChunkJoiner.Step.Whole -> GarminInstalledApps.read(step.data).also {
                if (it == null) log("connect iq: an answer this app cannot read") else log("connect iq: the watch listed ${it.apps.size} apps")
            }
        }
        try {
            onInstalledApps(listing)
        } catch (e: Exception) {
            log("connect iq: ${e::class.java.simpleName}")
        }
        return true
    }

    private fun tellRinging(ringing: Boolean, text: String) {
        log(text)
        try {
            onWatchRinging(ringing)
        } catch (e: Exception) {
            log("find my watch: ${e::class.java.simpleName}")
        }
    }

    private fun completeInitialization() {
        val device = synchronized(lock) {
            if (initialized) return
            initialized = true
            info
        }
        send(GfdiOut.supportedFileTypesRequest())
        send(GfdiOut.systemEvent(SystemEvent.SYNC_READY))
        askBattery()
        if (firstConnect) {
            send(GfdiOut.systemEvent(SystemEvent.PAIR_COMPLETE))
            send(GfdiOut.systemEvent(SystemEvent.SYNC_COMPLETE))
            send(GfdiOut.systemEvent(SystemEvent.SETUP_WIZARD_COMPLETE))
        }
        // v1.63.0 (B23): after the messages above, so the start of the handshake stays as the fenix 8 knows it
        tellSettings()
        notifier?.let { n ->
            // the watch normally asks for notifications by itself soon after the introductions; if it does not, send anyway
            assumeTimer = scheduler.schedule(askGraceMs) { n.assumeSubscribed() }
            scheduleHeartbeat()
        }
        readyFuture.complete(device ?: GarminDeviceInfo(0, 0, 0, 0, 0, "", "Garmin", ""))
        // Only now is the watch ready for another service; registering earlier is ignored by a fenix 8.
        registerHeartRate()
        registerSteps()
        registerStats()
        startMusic()
    }

    // -------------------------------------------------------------------------------------- music

    private fun onMusicCapabilities() {
        val player = music
        if (player == null) {
            send(GfdiMessage.response(GfdiType.MUSIC_CONTROL_CAPABILITIES) { byte(0) })
            return
        }
        // v2.0.0-rc.4: the switch may have been turned on after this connection was ready; follow the player now
        startMusic()
        send(GarminMusic.capabilities())
        // the watch asks again when its music screen starts over; give it the whole picture again, not only what changed
        synchronized(musicLock) {
            musicSent = null
            musicLatest?.let { sendNowPlaying(it) }
        }
    }

    private fun onMusicCommand(message: GfdiMessage) {
        val player = music
        val command = GarminMusic.command(message)
        if (player == null || command == null) {
            if (player != null) log("watch music: a command this app does not know (${message.payload.firstOrNull()?.toInt()?.and(0xFF)})")
            send(GfdiMessage.response(GfdiType.MUSIC_CONTROL, GfdiStatus.UNSUPPORTED))
            return
        }
        send(GfdiMessage.response(GfdiType.MUSIC_CONTROL))
        log("watch music: ${command.name.lowercase().replace('_', ' ')}")
        try {
            if (!player.perform(command)) log("watch music: no player on the phone to do it")
        } catch (e: Exception) {
            log("watch music: ${e::class.java.simpleName}")
        }
    }

    /**
     * v2.0.0-rc.4: switches the player while the connection stays open, so the music switch no longer waits for the next
     * connection. The old watcher is stopped, the watch gets the new capabilities at once, and the current track follows.
     */
    fun switchMusic(player: PhoneMusic?) {
        val previous = synchronized(musicLock) {
            val old = musicWatch
            musicWatch = null
            music = player
            musicLatest = null
            musicSent = null
            old
        }
        previous?.let { runCatching { it.close() }.onFailure { } }
        if (player == null || !synchronized(lock) { initialized }) return
        startMusic()
        onMusicCapabilities()
    }

    /** From the moment the session is ready, what plays goes to the watch; only the playing state goes in the log. */
    private fun startMusic() {
        val player = music ?: return
        synchronized(musicLock) { if (closed || musicWatch != null) return }
        val watching = try {
            player.watch { now -> onNowPlaying(now) }
        } catch (e: Exception) {
            log("watch music: could not follow the phone's player (${e::class.java.simpleName})")
            return
        }
        val late = synchronized(musicLock) {
            if (closed || musicWatch != null || music !== player) {
                true
            } else {
                musicWatch = watching
                false
            }
        }
        if (late) runCatching { watching.close() }.onFailure { }
    }

    private fun onNowPlaying(now: NowPlaying) {
        synchronized(musicLock) {
            if (closed) return
            musicLatest = now
            sendNowPlaying(now)
        }
    }

    /** Call with [musicLock] held. */
    private fun sendNowPlaying(now: NowPlaying) {
        val before = musicSent
        val update = GarminMusic.update(now, before) ?: return
        musicSent = now
        if (before == null || before.playing != now.playing) log("music on the phone: ${if (now.playing) "playing" else "paused"}")
        try {
            send(update)
        } catch (e: GarminBleException) {
            log("watch music: the update did not go out (${e.reason})")
        }
    }

    /**
     * A link can die without Android saying so, and nothing notices until something is sent (a notification, which is then
     * lost). So a connection kept open for notifications asks the watch something small when it has been quiet for most
     * of [heartbeatMs]: the answer proves the link lives, and no answer makes the channel give up and the connection
     * start again, before the next notification needs it.
     */
    private fun scheduleHeartbeat() {
        if (closed) return
        heartbeat = scheduler.schedule(heartbeatMs) { beat() }
    }

    private fun beat() {
        if (closed) return
        val quiet = heardMillisAgo()
        if (quiet == null || quiet >= heartbeatMs * 3 / 4) {
            log("heartbeat: the watch has been quiet; asking it something small")
            send(GfdiOut.supportedFileTypesRequest())
        }
        scheduleHeartbeat()
    }

    companion object {
        const val ASK_GRACE_MS = 10_000L
        const val HEARTBEAT_MS = 60_000L

        /** v1.62.0: `UTC`, `UTC+01:00`, `UTC-03:30`: the offset the watch was given, for the log. */
        fun utcOffset(seconds: Int): String = if (seconds == 0) "UTC" else "UTC" + java.time.ZoneOffset.ofTotalSeconds(seconds).id
    }

    // ------------------------------------------------------------------------------------ weather

    /**
     * The most one GFDI message may hold: what the watch said in its introduction, kept between 120 and 4096 bytes, and 375
     * (what Gadgetbridge found works on a Vivomove) when it said nothing useful.
     */
    private fun packetLimit(): Int {
        val reported = synchronized(lock) { info }?.maxPacketSize ?: 0
        return when {
            reported in 120..4096 -> reported
            reported > 4096 -> 4096
            else -> 375
        }
    }

    /** A protobuf message has 18 bytes of header and 2 of checksum around its data. */
    private fun protobufChunkSize(): Int = packetLimit() - 20

    /**
     * The watch's 5014: it acknowledges at once (as it always did), and with a weather source a lookup starts for the place
     * the watch names. The place is never logged, only whether there was one.
     */
    private fun onWeatherRequest(message: GfdiMessage) {
        send(GfdiMessage.response(message.type))
        val provider = weather ?: return
        val request = GarminWeather.parseRequest(message)
        if (request == null) {
            log("weather: a request that could not be read")
            return
        }
        log("weather: the watch asks (format ${request.format}, ${request.hours} hours, ${if (request.hasPlace) "with a place" else "without a place"})")
        val latitude = request.latitude
        val longitude = request.longitude
        val named = if (request.hasPlace && latitude != null && longitude != null) latitude to longitude else null
        val place = named ?: chosenPlace()
        if (place == null) {
            log("weather: the watch named no place, so there is nothing to look up")
            return
        }
        if (named == null) log("weather: the watch named no place; the place chosen in the app is used")
        runOnWeatherWorker { pushWeather(provider, place.first, place.second) }
    }

    /** The place the person chose, as latitude and longitude, or null when there is none or it is not a place. Never logged. */
    private fun chosenPlace(): Pair<Double, Double>? =
        runCatching { weatherPlace() }.getOrNull()
            ?.takeIf { WeatherService.valid(it.latitude, it.longitude) }
            ?.let { it.latitude to it.longitude }

    private fun runOnWeatherWorker(task: () -> Unit) {
        try {
            weatherWorker.execute(task)
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            // the session ended while the watch was asking
        }
    }

    private fun pushWeather(provider: PhoneWeather, latitude: Double, longitude: Double) {
        try {
            when (val result = provider.get(latitude, longitude)) {
                is WeatherResult.Failed -> log("weather: none to send (${result.why.name.lowercase()})")
                is WeatherResult.Got -> {
                    val push = GarminWeather.encode(result.weather, packetLimit())
                    synchronized(lock) {
                        fitQueue = ArrayDeque(push.data)
                        fitWeather = result.weather
                    }
                    log("weather: sending ${push.current} current, ${push.hourly} hourly and ${push.daily} daily records${if (result.fromCache) " (from the last lookup)" else ""}")
                    send(push.definition)
                }
            }
        } catch (e: Exception) {
            log("weather: ${e::class.java.simpleName}")
        }
    }

    /** The watch's answer to our FIT definition or FIT data: the next piece goes out, and after the last one the weather counts as given. */
    private fun onFitAnswer(original: Int, status: Int, code: Int) {
        val fine = status == GfdiStatus.ACK && code == 0
        if (!fine) log("weather: the watch answered ${GfdiStatus.name(status)}, code $code, to its ${GfdiType.describe(original)}")
        // a definition that was not applied is sent past anyway, as Gadgetbridge does; data that was refused ends the lot
        if (!fine && original == GfdiType.FIT_DATA) {
            synchronized(lock) {
                fitQueue = null
                fitWeather = null
            }
            return
        }
        var next: GfdiMessage? = null
        var done: Weather? = null
        synchronized(lock) {
            val queue = fitQueue ?: return
            next = queue.removeFirstOrNull()
            if (next == null) {
                fitQueue = null
                done = fitWeather.also { fitWeather = null }
            }
        }
        next?.let { send(it) }
        done?.let { given ->
            log("weather: the watch has the weather")
            runCatching { onWeatherSent(given) }.onFailure { }
        }
    }

    /**
     * A web question for Garmin's weather server: answered from [weather] on the worker thread, with the plain ACK first. A
     * question for any other address, or one asked when there is no weather source, goes on to the old answers.
     */
    private fun onWeatherQuestion(chunk: GarminProtobuf.Chunk): Boolean {
        val provider = weather ?: return false
        val ask = GarminWeatherHttp.parse(chunk.data) ?: return false
        val question = GarminWeatherHttp.weatherAsk(ask) ?: return false
        log("${GarminProtobuf.LOG_PREFIX}${GarminProtobuf.describe(chunk.data)}; the weather at ${GarminWeatherHttp.describe(ask.url)} is looked up")
        send(GfdiMessage.response(GfdiType.PROTOBUF_REQUEST))
        runOnWeatherWorker { answerWeatherQuestion(chunk.requestId, ask, question, provider) }
        return true
    }

    private fun answerWeatherQuestion(requestId: Int, ask: GarminWeatherHttp.Ask, question: GarminWeatherHttp.WeatherAsk, provider: PhoneWeather) {
        val where = GarminWeatherHttp.describe(ask.url)
        var answer = GarminWeatherHttp.timedOut(ask)
        try {
            val latitude = question.latitude
            val longitude = question.longitude
            val named = if (question.hasPlace && latitude != null && longitude != null) latitude to longitude else null
            val place = named ?: chosenPlace()
            if (place == null) {
                log("weather: $where names no place; the watch hears \"timed out\"")
            } else {
                if (named == null) log("weather: $where names no place; the place chosen in the app is used")
                when (val result = provider.get(place.first, place.second)) {
                    is WeatherResult.Failed -> log("weather: none for $where (${result.why.name.lowercase()}); the watch hears \"timed out\"")
                    is WeatherResult.Got -> {
                        val body = GarminWeatherHttp.body(question, result.weather, weatherWords)
                        if (body == null) {
                            log("weather: $where is an address this app does not know; the watch hears \"timed out\"")
                        } else {
                            answer = when (ask) {
                                is GarminWeatherHttp.RawAsk -> if (ask.useDataXfer) byTransfer(body) else GarminWeatherHttp.rawAnswer(ask, body)
                                is GarminWeatherHttp.WebAsk -> GarminWeatherHttp.webAnswer(ask, body)
                            }
                            log("weather: answered $where, ${body.size} bytes${if (result.fromCache) " (from the last lookup)" else ""}")
                            runCatching { onWeatherSent(result.weather) }.onFailure { }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            log("weather: ${e::class.java.simpleName} while answering $where")
            answer = GarminWeatherHttp.timedOut(ask)
        }
        sendLong(requestId, answer)
    }

    /** Keeps [body] for the watch to fetch, and tells it where. */
    private fun byTransfer(body: ByteArray): ByteArray {
        val id = synchronized(lock) {
            val next = nextTransfer++
            transfers[next] = body
            next
        }
        return GarminWeatherHttp.rawAnswerByTransfer(id, body.size)
    }

    /** The watch fetching what it was told to fetch ([byTransfer]). */
    private fun onDataTransfer(chunk: GarminProtobuf.Chunk): Boolean {
        val ask = GarminDataTransfer.parse(chunk.data) ?: return false
        send(GfdiMessage.response(GfdiType.PROTOBUF_REQUEST))
        val data = synchronized(lock) { transfers[ask.id] }
        val answer = GarminDataTransfer.answer(ask, data)
        if (data != null) {
            val end = if (ask.maxChunk > 0) ask.offset.toLong() + ask.maxChunk else Long.MAX_VALUE
            if (end >= data.size) synchronized(lock) { transfers.remove(ask.id) }
        }
        sendLong(chunk.requestId, answer)
        return true
    }

    /** Sends a protobuf answer in pieces of the size the watch takes; the next piece goes when the watch has confirmed the last. */
    private fun sendLong(requestId: Int, smart: ByteArray) {
        val size = protobufChunkSize()
        if (smart.size > size) synchronized(lock) { longAnswers[requestId] = smart }
        send(GarminProtobuf.responseChunk(requestId, smart, 0, size))
    }

    /** True when [message] is the watch confirming a piece of a long protobuf answer; the next piece is sent. */
    private fun onLongAnswerConfirmed(message: GfdiMessage): Boolean = try {
        val r = message.reader()
        if (r.short() != GfdiType.PROTOBUF_RESPONSE || r.byte() != GfdiStatus.ACK || r.remaining < 7) {
            false
        } else {
            val requestId = r.short()
            val offset = r.int()
            val chunkStatus = r.byte()
            val whole = synchronized(lock) { longAnswers[requestId] }
            if (whole == null) {
                false
            } else {
                val size = protobufChunkSize()
                val next = offset + size
                if (chunkStatus != GarminProtobuf.CHUNK_KEPT || next >= whole.size) {
                    synchronized(lock) { longAnswers.remove(requestId) }
                    if (chunkStatus != GarminProtobuf.CHUNK_KEPT) log("weather: the watch threw an answer away")
                } else {
                    send(GarminProtobuf.responseChunk(requestId, whole, next, size))
                }
                true
            }
        }
    } catch (e: GfdiFormatException) {
        false
    }

    private fun onResponse(r: GfdiReader) {
        val original = r.short()
        val status = r.byte()
        when (original) {
            GfdiType.DOWNLOAD_REQUEST -> {
                val current = synchronized(lock) { transfer } ?: return
                val downloadStatus = if (r.remaining >= 1) r.byte() else -1
                val size = if (r.remaining >= 4) r.int().toLong() and 0xFFFFFFFFL else 0
                if (status != GfdiStatus.ACK || downloadStatus != 0) {
                    finishTransfer(current, error = GarminBleException(GarminBleException.Reason.REFUSED, "The watch refused file ${current.index} (status $status/$downloadStatus)"))
                    return
                }
                if (size > Int.MAX_VALUE) {
                    finishTransfer(current, error = GarminBleException(GarminBleException.Reason.BROKEN, "File ${current.index} is too big"))
                    return
                }
                synchronized(lock) {
                    current.data = ByteArray(size.toInt())
                    current.touch()
                }
                if (size == 0L) finishTransfer(current)
            }
            GfdiType.CREATE_FILE -> onCreateAnswer(status, r)
            GfdiType.UPLOAD_REQUEST -> onUploadAnswer(status, r)
            GfdiType.FILE_TRANSFER_DATA -> onPieceAnswer(status, r)
            GfdiType.SET_FILE_FLAG -> flagAck?.complete(status)
            GfdiType.DEVICE_SETTINGS -> log(if (status == GfdiStatus.ACK) "settings: the watch took them" else "settings: the watch said ${GfdiStatus.name(status)}")
            GfdiType.FIT_DEFINITION, GfdiType.FIT_DATA -> onFitAnswer(original, status, if (r.remaining >= 1) r.byte() else 0)
            else -> if (status != GfdiStatus.ACK) log("watch answered $status to message $original")
        }
    }

    private fun onFileData(r: GfdiReader) {
        r.byte() // flags
        val crc = r.short()
        val offset = r.int()
        val chunk = r.rest()
        val current = synchronized(lock) { transfer }
        if (current == null || current.data == null) {
            log("file data without a download; ignored")
            return
        }
        val data = current.data!!
        if (offset != current.received) {
            // a chunk we already have (resent): tell the watch where we are
            send(GfdiOut.transferDataAck(current.received))
            return
        }
        val expected = GarminCrc.compute(chunk, seed = current.crc)
        if (expected != crc || current.received + chunk.size > data.size) {
            send(GfdiOut.transferDataAck(current.received, transferStatus = 2))
            finishTransfer(current, error = GarminBleException(GarminBleException.Reason.BROKEN, "File ${current.index} arrived damaged"))
            return
        }
        System.arraycopy(chunk, 0, data, current.received, chunk.size)
        synchronized(lock) {
            current.received += chunk.size
            current.crc = crc
            current.touch()
        }
        send(GfdiOut.transferDataAck(current.received))
        current.onProgress(current.received, data.size)
        if (current.received == data.size) finishTransfer(current)
    }

    private fun finishTransfer(current: Transfer, error: GarminBleException? = null) {
        synchronized(lock) { if (transfer === current) transfer = null }
        if (error != null) current.result.completeExceptionally(error) else current.result.complete(current.data ?: ByteArray(0))
    }

    // ---------------------------------------------------------------------------------- files

    private inner class Transfer(val index: Int, val onProgress: (Int, Int) -> Unit) {
        val result = CompletableFuture<ByteArray>()
        var data: ByteArray? = null
        var received = 0
        var crc = 0
        @Volatile var lastActivity = System.nanoTime()

        fun touch() {
            lastActivity = System.nanoTime()
        }
    }

    /** The watch's file list (file 0). */
    fun listDirectory(idleTimeoutMs: Long = 20_000): List<GarminDirectoryEntry> =
        GarminDirectoryEntry.parseDirectory(download(0, idleTimeoutMs))

    /**
     * Fetches file [index]. Fails when nothing arrives for [idleTimeoutMs], so a large file over a slow link is fine as
     * long as it keeps coming. One download at a time.
     */
    fun download(index: Int, idleTimeoutMs: Long = 20_000, onProgress: (received: Int, total: Int) -> Unit = { _, _ -> }): ByteArray {
        if (!ready) throw GarminBleException(GarminBleException.Reason.NOT_READY, "The watch is not ready")
        val t = Transfer(index, onProgress)
        synchronized(lock) {
            if (closed) throw GarminBleException(GarminBleException.Reason.CLOSED, "The connection is closed")
            check(transfer == null) { "one download at a time" }
            transfer = t
        }
        send(GfdiOut.downloadRequest(index))
        while (true) {
            try {
                return t.result.get(250, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                val idleMs = (System.nanoTime() - t.lastActivity) / 1_000_000
                if (idleMs > idleTimeoutMs) {
                    finishTransfer(t, GarminBleException(GarminBleException.Reason.TIMEOUT, "File $index stopped arriving"))
                }
            } catch (e: ExecutionException) {
                throw (e.cause as? GarminBleException) ?: GarminBleException(GarminBleException.Reason.BROKEN, e.cause?.message ?: "download failed")
            }
        }
    }

    @Volatile private var flagAck: CompletableFuture<Int>? = null

    /**
     * Marks a file as synced on the watch, as Garmin Connect does; the watch may then delete it to make room. Waits for
     * the watch to confirm, so the link is not closed while marks are still on their way. One at a time.
     */
    fun archive(index: Int, timeoutMs: Long = 5_000) {
        if (!ready) throw GarminBleException(GarminBleException.Reason.NOT_READY, "The watch is not ready")
        val ack = CompletableFuture<Int>()
        synchronized(lock) {
            if (closed) throw GarminBleException(GarminBleException.Reason.CLOSED, "The connection is closed")
            flagAck = ack
        }
        try {
            send(GfdiOut.archive(index))
            val status = try {
                ack.get(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                throw GarminBleException(GarminBleException.Reason.TIMEOUT, "The watch did not confirm file $index")
            } catch (e: ExecutionException) {
                throw GarminBleException(GarminBleException.Reason.BROKEN, e.cause?.message ?: "archive failed")
            }
            if (status != GfdiStatus.ACK) throw GarminBleException(GarminBleException.Reason.REFUSED, "The watch refused to mark file $index (status $status)")
        } finally {
            flagAck = null
        }
    }

    // ---------------------------------------------------------------------------------- uploads (v1.54.0, B15)

    /** One file on its way to the watch: where it stands, and the future the caller of [upload] waits on. */
    private inner class UploadRun(val type: GarminFileType, val data: ByteArray, val onProgress: (sent: Int, total: Int) -> Unit) {
        val result = CompletableFuture<UploadResult>()

        /** Where the piece in flight starts, and where it ends (the offset the watch should ask for next). */
        var position = 0
        var end = 0
        var crc = 0

        /** The next progress line the log gets, in percent: a line per quarter, not one per piece. */
        var nextLogAt = 25
        var started = false
        @Volatile var lastActivity = System.nanoTime()

        fun touch() {
            lastActivity = System.nanoTime()
        }
    }

    /**
     * Puts [data] on the watch as a file of kind [type] (a course, a workout), as Gadgetbridge does, and returns once the watch
     * has confirmed the last byte, or says it already has the file. One at a time, and not during a download. [onProgress] gets
     * the bytes the watch has confirmed and the size. Fails when nothing comes from the watch for [idleTimeoutMs]. Throws
     * [GarminUploadRefusedException] when the watch says no, and [GarminBleException] when the link fails.
     */
    fun upload(
        type: GarminFileType,
        data: ByteArray,
        idleTimeoutMs: Long = 20_000,
        onProgress: (sent: Int, total: Int) -> Unit = { _, _ -> },
    ): UploadResult {
        if (!ready) throw GarminBleException(GarminBleException.Reason.NOT_READY, "The watch is not ready")
        require(data.isNotEmpty()) { "an empty file cannot be uploaded" }
        val run = UploadRun(type, data, onProgress)
        synchronized(lock) {
            if (closed) throw GarminBleException(GarminBleException.Reason.CLOSED, "The connection is closed")
            check(sending == null) { "one upload at a time" }
            check(transfer == null) { "not during a download" }
            sending = run
        }
        log("upload: asking the watch for room for a ${type.label} file of ${data.size} bytes")
        send(GarminUpload.createFile(data.size, type, java.util.Random(now().toEpochMilli() xor System.nanoTime()).nextLong()))
        try {
            while (true) {
                try {
                    return run.result.get(250, TimeUnit.MILLISECONDS)
                } catch (e: TimeoutException) {
                    val idleMs = (System.nanoTime() - run.lastActivity) / 1_000_000
                    if (idleMs > idleTimeoutMs) {
                        finishUpload(run, GarminBleException(GarminBleException.Reason.TIMEOUT, "The watch stopped answering during the upload"))
                    }
                } catch (e: ExecutionException) {
                    throw e.cause as? GarminBleException ?: e.cause as? GarminUploadRefusedException
                        ?: GarminBleException(GarminBleException.Reason.BROKEN, e.cause?.message ?: "upload failed")
                }
            }
        } finally {
            synchronized(lock) { if (sending === run) sending = null }
        }
    }

    private fun finishUpload(run: UploadRun, error: Exception? = null, result: UploadResult = UploadResult.SENT) {
        synchronized(lock) { if (sending === run) sending = null }
        if (error != null) run.result.completeExceptionally(error) else run.result.complete(result)
    }

    private fun refuseUpload(run: UploadRun, why: GarminUploadRefusedException.Why, text: String) {
        log("upload: $text")
        finishUpload(run, GarminUploadRefusedException(why, text))
    }

    private fun onCreateAnswer(ack: Int, r: GfdiReader) {
        val run = synchronized(lock) { sending } ?: return
        val created = GarminUpload.readCreated(ack, r)
        if (created == null) {
            refuseUpload(run, GarminUploadRefusedException.Why.REFUSED, "the watch's answer to the new file could not be read")
            return
        }
        run.touch()
        if (created.status == GarminUpload.CreateStatus.DUPLICATE && created.ack == GfdiStatus.ACK) {
            log("upload: the watch has this file already")
            finishUpload(run, result = UploadResult.ALREADY_THERE)
            return
        }
        val why = GarminUpload.refusal(created.status, created.ack)
        if (why != null) {
            refuseUpload(run, why, "the watch said no to the new file (${created.status?.name ?: GfdiStatus.name(created.ack)})")
            return
        }
        log("upload: the watch made room for the file")
        send(GarminUpload.uploadRequest(created.index, run.data.size))
    }

    private fun onUploadAnswer(ack: Int, r: GfdiReader) {
        val run = synchronized(lock) { sending } ?: return
        val accepted = GarminUpload.readAccepted(ack, r)
        if (accepted == null) {
            refuseUpload(run, GarminUploadRefusedException.Why.REFUSED, "the watch's answer to the upload request could not be read")
            return
        }
        run.touch()
        val why = GarminUpload.refusal(accepted.status, accepted.ack)
        if (why != null) {
            refuseUpload(run, why, "the watch said no to the upload (${accepted.status?.name ?: GfdiStatus.name(accepted.ack)})")
            return
        }
        // Gadgetbridge starts at the beginning and expects the watch to ask for the beginning; anything else is not understood
        if (accepted.offset != 0) {
            refuseUpload(run, GarminUploadRefusedException.Why.REFUSED, "the watch wants the file from byte ${accepted.offset}, not from the start")
            return
        }
        run.started = true
        sendNextPiece(run)
    }

    private fun onPieceAnswer(ack: Int, r: GfdiReader) {
        val run = synchronized(lock) { sending }?.takeIf { it.started } ?: return
        val progress = GarminUpload.readProgress(ack, r)
        if (progress == null) {
            refuseUpload(run, GarminUploadRefusedException.Why.REFUSED, "the watch's answer to a piece of the file could not be read")
            return
        }
        run.touch()
        if (progress.ack != GfdiStatus.ACK || progress.status != GarminUpload.TransferStatus.OK) {
            val why = if (progress.ack == GfdiStatus.UNSUPPORTED) GarminUploadRefusedException.Why.NOT_SUPPORTED else GarminUploadRefusedException.Why.REFUSED
            refuseUpload(run, why, "the watch stopped the upload (${progress.status?.name ?: GfdiStatus.name(progress.ack)})")
            return
        }
        if (progress.offset != run.end) {
            refuseUpload(run, GarminUploadRefusedException.Why.REFUSED, "the watch confirmed byte ${progress.offset}, but the piece ended at ${run.end}")
            return
        }
        run.position = run.end
        runCatching { run.onProgress(run.position, run.data.size) }.onFailure { }
        val percent = (100L * run.position / run.data.size).toInt()
        if (percent >= run.nextLogAt && run.position < run.data.size) {
            log("upload: the watch has $percent% of the file")
            run.nextLogAt = (percent / 25 + 1) * 25
        }
        if (run.position >= run.data.size) {
            log("upload: the watch has the whole file")
            send(GfdiOut.systemEvent(SystemEvent.SYNC_COMPLETE))
            finishUpload(run)
        } else {
            sendNextPiece(run)
        }
    }

    private fun sendNextPiece(run: UploadRun) {
        val size = minOf(run.data.size - run.position, GarminUpload.chunkSize(packetLimit()))
        val piece = run.data.copyOfRange(run.position, run.position + size)
        run.crc = GarminCrc.compute(piece, seed = run.crc)
        run.end = run.position + size
        send(GarminUpload.fileData(run.position, run.crc, piece))
    }

    /** Tells the watch this sync is over (its sync icon stops). */
    fun finishSync() = send(GfdiOut.systemEvent(SystemEvent.SYNC_COMPLETE))

    /**
     * v1.62.0 (B22): tells the watch that the phone's time changed: the system event TIME_UPDATED, as Gadgetbridge's
     * `onSetTime` sends it. The watch then asks for the time again ([answerTime]) and gets the phone's time zone and its next
     * two clock changes with it. False when the session is not ready yet or already over.
     */
    fun tellTimeChanged(): Boolean {
        if (!ready || closed) return false
        send(GfdiOut.systemEvent(SystemEvent.TIME_UPDATED))
        log("time: told the watch the phone's time changed")
        return true
    }

    /**
     * v1.63.0 (B23): tells an open connection whether the watch may upload new files by itself, as the switch *Sync when
     * the watch asks* says. False when the session is not ready yet or already over; the next handshake tells it anyway.
     */
    fun changeAutoUpload(on: Boolean): Boolean {
        autoUpload = on
        if (!ready || closed) return false
        tellSettings()
        return true
    }

    /** DEVICE_SETTINGS with what this connection does: uploads by the watch itself, and weather when the phone gives it. */
    private fun tellSettings() {
        val upload = autoUpload
        val givesWeather = weather != null
        send(GfdiOut.deviceSettings(upload, givesWeather))
        log("settings: told the watch (auto upload ${if (upload) "on" else "off"}, weather ${if (givesWeather) "on" else "off"})")
    }

    /** The watch asks for the time when it connects and after [tellTimeChanged]. The log names only the offset from UTC. */
    private fun answerTime(message: GfdiMessage) {
        val at = now()
        val zone = zone()
        send(GfdiOut.currentTime(message.reader().int(), at, zone))
        log("time: the watch asked for the time; answered with ${utcOffset(zone.rules.getOffset(at).totalSeconds)}")
    }
}
