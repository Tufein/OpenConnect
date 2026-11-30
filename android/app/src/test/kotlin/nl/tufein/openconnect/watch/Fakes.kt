package nl.tufein.openconnect.watch

/** A phone with a scriptable USB port. */
class FakeUsb(var watches: List<WatchInfo> = emptyList(), val open: suspend (WatchInfo) -> OpenedWatch) : WatchLink {
    override fun attached() = watches

    override suspend fun open(info: WatchInfo) = open.invoke(info)
}

/** A phone with a scriptable Bluetooth radio: the test plays the sensor. */
class FakeBle : HeartRateLink {
    @Volatile var onFound: ((BleSensor) -> Unit)? = null

    @Volatile var listener: HeartRateListener? = null

    @Volatile var scanning = false

    @Volatile var connected: BleSensor? = null

    /** How many times the controller asked for a connection, retries included. */
    @Volatile var connectCalls = 0

    /** Every listener it was given, oldest first: a test can play a late answer of an old connection. */
    val listeners = java.util.concurrent.CopyOnWriteArrayList<HeartRateListener>()

    override fun scan(onFound: (BleSensor) -> Unit, onError: (String) -> Unit): AutoCloseable {
        this.onFound = onFound
        scanning = true
        return AutoCloseable { scanning = false }
    }

    override fun connect(sensor: BleSensor, listener: HeartRateListener): AutoCloseable {
        this.listener = listener
        listeners.add(listener)
        connectCalls++
        connected = sensor
        return AutoCloseable { connected = null }
    }
}

/** A phone with scriptable Garmin Bluetooth: the test decides what is found and what opening a watch does. */
class FakeGarminBle(
    var nearby: List<GarminBleWatch> = emptyList(),
    var findError: String? = null,
    /** What opening a connection for notifications does; null means "cannot". */
    var openNotifications: (suspend (GarminBleWatch, nl.tufein.openconnect.notify.NotifyListener) -> nl.tufein.openconnect.notify.WatchNotifyConnection)? = null,
    /** What opening a live heart-rate stream does; null means "cannot". */
    var heartRate: (suspend (GarminBleWatch, (Int, Int?) -> Unit, (String?) -> Unit) -> AutoCloseable)? = null,
    /** v1.53.0: what asking the watch to ring does, given the watch and the listener for its answers; null means "cannot". */
    var findWatch: (suspend (GarminBleWatch, (Boolean) -> Unit) -> WatchRinger)? = null,
    /** v1.54.0: what sending files does, given the watch, the files and the progress listener; null means "cannot". */
    var upload: (suspend (GarminBleWatch, List<WatchUpload>, (Int) -> Unit) -> UploadReport)? = null,
    /** v1.60.0: what asking the watch for its apps does; null means "cannot". */
    var apps: (suspend (GarminBleWatch) -> nl.tufein.openconnect.core.watch.ble.GarminInstalledApps.Listing)? = null,
    // last, so a test can still pass it as the trailing lambda
    var open: suspend (GarminBleWatch, (GarminStep) -> Unit) -> OpenedWatch = { _, _ -> error("not opened") },
) : GarminBleLink {
    val findOpened = java.util.concurrent.CopyOnWriteArrayList<GarminBleWatch>()
    val uploadOpened = java.util.concurrent.CopyOnWriteArrayList<GarminBleWatch>()
    val appsOpened = java.util.concurrent.CopyOnWriteArrayList<GarminBleWatch>()

    val notifyOpened = java.util.concurrent.CopyOnWriteArrayList<GarminBleWatch>()
    val heartRateOpened = java.util.concurrent.CopyOnWriteArrayList<GarminBleWatch>()

    @Volatile var searching = false
    val opened = java.util.concurrent.CopyOnWriteArrayList<GarminBleWatch>()

    override fun find(onFound: (GarminBleWatch) -> Unit, onError: (String) -> Unit): AutoCloseable {
        findError?.let {
            onError(it)
            return AutoCloseable { }
        }
        searching = true
        nearby.forEach(onFound)
        return AutoCloseable { searching = false }
    }

    override suspend fun open(watch: GarminBleWatch, onStep: (GarminStep) -> Unit): OpenedWatch {
        opened += watch
        return open.invoke(watch, onStep)
    }

    override suspend fun findWatch(watch: GarminBleWatch, onRinging: (Boolean) -> Unit, onStep: (GarminStep) -> Unit): WatchRinger {
        findOpened += watch
        val make = findWatch ?: throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "not available")
        onStep(GarminStep.CONNECTING)
        return make(watch, onRinging)
    }

    override suspend fun upload(
        watch: GarminBleWatch,
        files: List<WatchUpload>,
        onProgress: (Int) -> Unit,
        onStep: (GarminStep) -> Unit,
    ): UploadReport {
        uploadOpened += watch
        val make = upload ?: throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "not available")
        onStep(GarminStep.CONNECTING)
        return make(watch, files, onProgress)
    }

    override suspend fun installedApps(
        watch: GarminBleWatch,
        onStep: (GarminStep) -> Unit,
    ): nl.tufein.openconnect.core.watch.ble.GarminInstalledApps.Listing {
        appsOpened += watch
        val make = apps ?: throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "not available")
        onStep(GarminStep.CONNECTING)
        return make(watch)
    }

    override suspend fun openNotifications(
        watch: GarminBleWatch,
        listener: nl.tufein.openconnect.notify.NotifyListener,
        onStep: (GarminStep) -> Unit,
    ): nl.tufein.openconnect.notify.WatchNotifyConnection {
        notifyOpened += watch
        val make = openNotifications ?: throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "not available")
        onStep(GarminStep.CONNECTING)
        onStep(GarminStep.HANDSHAKE)
        return make(watch, listener)
    }

    override suspend fun openHeartRate(
        watch: GarminBleWatch,
        onBpm: (Int, Int?) -> Unit,
        onClosed: (String?) -> Unit,
        onStep: (GarminStep) -> Unit,
    ): AutoCloseable {
        heartRateOpened += watch
        val make = heartRate ?: throw WatchLinkException(WatchLinkException.Reason.CANNOT_OPEN, "not available")
        onStep(GarminStep.CONNECTING)
        onStep(GarminStep.HANDSHAKE)
        return make(watch, onBpm, onClosed)
    }
}

/** A recording notification that records what the controller asked of it, so tests can assert on it. */
class FakeLiveRecordingKeeper : LiveRecordingKeeper {
    /** Every [LiveUi] given to [start] or [update], oldest first. */
    val updates = java.util.concurrent.CopyOnWriteArrayList<LiveUi>()

    @Volatile var onStop: (() -> Unit)? = null

    @Volatile var stopped = 0

    override fun start(state: LiveUi, onStop: () -> Unit) {
        updates.add(state)
        this.onStop = onStop
    }

    override fun update(state: LiveUi) {
        updates.add(state)
    }

    override fun stop() {
        stopped++
        onStop = null
    }
}
