package nl.tufein.openconnect.core.findphone

/**
 * v1.33.0 (B5): *Find my phone* from the watch. The watch asks (GFDI 5039) and the phone plays its alarm sound until
 * the watch cancels (5040), you tap Stop, or [FindPhone.MAX_MS] has passed: a cancel that never arrives (the watch walked
 * out of range) must not leave the phone ringing for ever. Nothing is sent anywhere; the watch only gets its usual ACK.
 */
interface PhoneAlarm {
    /** Makes the phone heard: on Android the alarm sound, which rings on silent too, and a notification with Stop. */
    fun start()

    fun stop()
}

/** Why the ringing stopped, for the log on the watch card. */
enum class FindPhoneStop { WATCH, YOU, TIME_UP, SWITCHED_OFF }

/** Runs [after]'s action once, later; the app uses the main thread, the tests move the time by hand. */
fun interface FindPhoneTimer {
    fun interface Cancel {
        fun cancel()
    }

    fun after(ms: Long, action: () -> Unit): Cancel
}

class FindPhone(
    private val alarm: PhoneAlarm,
    /** The switch on the watch card (on by default): off, the watch is heard but the phone stays quiet. */
    private val enabled: () -> Boolean,
    private val timer: FindPhoneTimer,
    private val maxMs: Long = MAX_MS,
    private val log: (String) -> Unit = {},
) {
    private val lock = Any()
    private var limit: FindPhoneTimer.Cancel? = null

    @Volatile
    var ringing: Boolean = false
        private set

    @Volatile
    var lastStop: FindPhoneStop? = null
        private set

    /** The watch looks for the phone. True when the phone rings. Asking again keeps one sound and starts the time over. */
    fun watchAsks(): Boolean = synchronized(lock) {
        if (!enabled()) {
            log("the watch looked for the phone; Find my phone is off on the watch card")
            return false
        }
        if (!ringing) {
            try {
                alarm.start()
            } catch (e: Exception) {
                log("find my phone could not ring: ${e::class.java.simpleName}")
                return false
            }
            ringing = true
            log("ringing for the watch")
        }
        limit?.cancel()
        limit = timer.after(maxMs) { stop(FindPhoneStop.TIME_UP) }
        true
    }

    fun stop(reason: FindPhoneStop) {
        synchronized(lock) {
            if (!ringing) return
            ringing = false
            lastStop = reason
            limit?.cancel()
            limit = null
        }
        try {
            alarm.stop()
        } catch (e: Exception) {
            log("find my phone could not stop the sound: ${e::class.java.simpleName}")
        }
        log("stopped ringing: ${reason.name.lowercase()}")
    }

    companion object {
        /** Two minutes: long enough to search a house, short enough when the watch's cancel got lost. */
        const val MAX_MS = 120_000L
    }
}
