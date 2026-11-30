// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

/**
 * v1.59.0: which of the app's watch features the connected watch has really taken part in, read from the lines the
 * Bluetooth side already writes to its log. Most of those features were built against a fake watch; this turns "try it on
 * the fenix 8 and look in the log" into a list the person can read and copy.
 *
 * Only the kind of event is kept (a [WatchFeature] and a [FeatureState]), never the line itself: a log line may hold a
 * notification id or a weather address, a check holds neither.
 */
enum class WatchFeature(val key: String) {
    NOTIFICATIONS("notifications"),
    CALENDAR("calendar"),
    MUSIC("music"),
    WEATHER("weather"),
    FIND_PHONE("find_phone"),
    FIND_WATCH("find_watch"),
    HEART_RATE("live_heart_rate"),
    STEPS("live_steps"),
    CALORIES("live_calories"),
    FLOORS("live_floors"),
    BODY_BATTERY("live_body_battery"),
    BREATHING("live_breathing"),
    UPLOAD("files_to_watch"),

    /** v1.60.0: the list of Connect IQ apps on the watch. */
    CONNECT_IQ("connect_iq_apps"),

    /** v1.61.0: the watch asks for a sync when it has something new, and the phone syncs. */
    AUTO_SYNC("sync_on_request"),

    /** v1.62.0: the watch keeps the phone's time and time zone. */
    TIME("time"),

    /** v1.63.0: the watch took the phone's settings (uploads by itself, weather). */
    SETTINGS("phone_settings"),
}

/** How far a feature got with this watch, weakest first. */
enum class FeatureState {
    /** The watch asked, or took the request, but nothing has come all the way through yet. */
    ASKED,

    /** It went all the way: a reading arrived, an answer was confirmed, a button on the watch did something. */
    WORKS,

    /** The watch said no: it does not have this, or does not want it now. */
    REFUSED,

    /** Something went wrong on the way: no answer, nothing to send, a packet the app cannot read. */
    PROBLEM,
}

object WatchFeatureCheck {
    private val calendarSent = Regex("""answered: (\d+) calendar events""")
    private val exceptionAfter = Regex("""\b(weather|calendar|watch music|find my watch|connect iq|sync request|find my phone could not \w+|real-time [a-z ]+): [A-Z]\w*(Exception|Error)\b""")
    private val watchInfo = Regex("""\bwatch: (.+, software .+, protocol .+)$""")

    /** The live services as their log lines name them (see [GarminLiveStats.name]), with the feature each one is. */
    private val live = listOf(
        "heart rate" to WatchFeature.HEART_RATE,
        "steps" to WatchFeature.STEPS,
        "calories" to WatchFeature.CALORIES,
        "floors" to WatchFeature.FLOORS,
        "body battery" to WatchFeature.BODY_BATTERY,
        "breathing" to WatchFeature.BREATHING,
    )

    /**
     * What one log line says about a feature, or null when it says nothing about one. The line may carry a prefix such as
     * `sync: ` (the app marks lines by the kind of connection), so everything is matched inside the line.
     */
    fun classify(line: String): Pair<WatchFeature, FeatureState>? {
        live(line)?.let { return it }
        // the generic "a listener threw" lines: the feature is named before the colon
        exceptionAfter.find(line)?.let { m ->
            val feature = when {
                m.groupValues[1] == "weather" -> WatchFeature.WEATHER
                m.groupValues[1] == "calendar" -> WatchFeature.CALENDAR
                m.groupValues[1] == "watch music" -> WatchFeature.MUSIC
                m.groupValues[1] == "find my watch" -> WatchFeature.FIND_WATCH
                m.groupValues[1] == "connect iq" -> WatchFeature.CONNECT_IQ
                m.groupValues[1] == "sync request" -> WatchFeature.AUTO_SYNC
                m.groupValues[1].startsWith("find my phone") -> WatchFeature.FIND_PHONE
                else -> live.firstOrNull { (name, _) -> m.groupValues[1] == "real-time $name" }?.second
            }
            if (feature != null) return feature to FeatureState.PROBLEM
        }
        return weather(line) ?: calendar(line) ?: music(line) ?: notifications(line) ?: findPhone(line) ?: findWatch(line) ?: upload(line) ?: connectIq(line) ?: autoSync(line) ?: time(line) ?: settings(line)
    }

    /** The watch's own introduction line (`fenix 8 …, software …, protocol …`), or null. It names a model, not a person. */
    fun watchLine(line: String): String? = watchInfo.find(line)?.groupValues?.get(1)?.take(120)

    private fun live(line: String): Pair<WatchFeature, FeatureState>? {
        for ((name, feature) in live) {
            when {
                "real-time $name on handle" in line -> return feature to FeatureState.ASKED
                "real-time $name refused" in line -> return feature to FeatureState.REFUSED
                "real-time $name: the first reading arrived" in line -> return feature to FeatureState.WORKS
                "real-time $name: a packet of" in line -> return feature to FeatureState.PROBLEM
            }
        }
        return null
    }

    private fun weather(line: String): Pair<WatchFeature, FeatureState>? {
        if ("weather: " !in line) return null
        val state = when {
            "weather: the watch has the weather" in line || "weather: answered " in line -> FeatureState.WORKS
            "so there is nothing to look up" in line || "none to send" in line || "weather: none for" in line ||
                "could not be read" in line || "threw an answer away" in line || "while answering" in line ||
                "weather: the watch answered" in line || "names no place; the watch hears" in line ||
                "an address this app does not know" in line -> FeatureState.PROBLEM
            "weather: the watch asks" in line -> FeatureState.ASKED
            else -> return null
        }
        return WatchFeature.WEATHER to state
    }

    private fun calendar(line: String): Pair<WatchFeature, FeatureState>? {
        if ("answered: no calendar events" in line) return WatchFeature.CALENDAR to FeatureState.ASKED
        val sent = calendarSent.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        return WatchFeature.CALENDAR to if (sent > 0) FeatureState.WORKS else FeatureState.ASKED
    }

    private fun music(line: String): Pair<WatchFeature, FeatureState>? {
        if ("watch music: " !in line) return null
        val state = when {
            "no player on the phone" in line || "a command this app does not know" in line ||
                "could not follow" in line || "did not go out" in line -> FeatureState.PROBLEM
            // every other "watch music: …" line is a button the person pressed on the watch, which the phone carried out
            else -> FeatureState.WORKS
        }
        return WatchFeature.MUSIC to state
    }

    private fun notifications(line: String): Pair<WatchFeature, FeatureState>? = when {
        "the watch confirmed an announcement: ACK" in line -> WatchFeature.NOTIFICATIONS to FeatureState.WORKS
        "the watch confirmed an announcement: " in line -> WatchFeature.NOTIFICATIONS to FeatureState.PROBLEM
        "the watch asked for the details of notification" in line -> WatchFeature.NOTIFICATIONS to FeatureState.WORKS
        "the watch switched notifications on" in line -> WatchFeature.NOTIFICATIONS to FeatureState.ASKED
        "the watch has not answered announcement" in line || "did not confirm a notification chunk" in line ->
            WatchFeature.NOTIFICATIONS to FeatureState.PROBLEM
        else -> null
    }

    private fun findPhone(line: String): Pair<WatchFeature, FeatureState>? = when {
        "ringing for the watch" in line -> WatchFeature.FIND_PHONE to FeatureState.WORKS
        "the watch looked for the phone" in line -> WatchFeature.FIND_PHONE to FeatureState.ASKED
        "find my phone could not" in line -> WatchFeature.FIND_PHONE to FeatureState.PROBLEM
        else -> null
    }

    private fun findWatch(line: String): Pair<WatchFeature, FeatureState>? = when {
        "find my watch: the watch is ringing" in line || "find my watch: the watch was found" in line ->
            WatchFeature.FIND_WATCH to FeatureState.WORKS
        "find my watch: the watch said no" in line -> WatchFeature.FIND_WATCH to FeatureState.REFUSED
        "find my watch: asked the watch to ring" in line -> WatchFeature.FIND_WATCH to FeatureState.ASKED
        "find my watch: an answer this app does not use" in line -> WatchFeature.FIND_WATCH to FeatureState.PROBLEM
        else -> null
    }

    private fun upload(line: String): Pair<WatchFeature, FeatureState>? = when {
        "upload: the watch has the whole file" in line || "upload: the watch has this file already" in line ->
            WatchFeature.UPLOAD to FeatureState.WORKS
        "upload: the watch said no" in line -> WatchFeature.UPLOAD to FeatureState.REFUSED
        "upload: asking the watch for room" in line -> WatchFeature.UPLOAD to FeatureState.ASKED
        // an answer the app could not read, a watch that wants another start or stopped half way
        "upload: " in line && ("could not be read" in line || "not from the start" in line ||
            "the watch stopped the upload" in line || "but the piece ended at" in line) -> WatchFeature.UPLOAD to FeatureState.PROBLEM
        else -> null
    }

    /**
     * v1.61.0: the session logs that the watch asked; the app logs how the sync it started for that went (`auto sync: `).
     * A request that only names files that wait for the next sync is not counted: the feature is the sync it starts.
     */
    private fun autoSync(line: String): Pair<WatchFeature, FeatureState>? = when {
        "the watch asks for a sync (" in line -> WatchFeature.AUTO_SYNC to FeatureState.ASKED
        "auto sync: done" in line -> WatchFeature.AUTO_SYNC to FeatureState.WORKS
        "auto sync: failed" in line || "the watch asked for a sync in a way this app cannot read" in line ->
            WatchFeature.AUTO_SYNC to FeatureState.PROBLEM
        else -> null
    }

    /**
     * v1.62.0: the phone told the watch its time changed (asked), and the watch asked for the time and got it (works). The
     * watch also asks by itself when it connects, which counts as working too: the answer is the part that matters.
     */
    private fun time(line: String): Pair<WatchFeature, FeatureState>? = when {
        "time: the watch asked for the time; answered" in line -> WatchFeature.TIME to FeatureState.WORKS
        "time: told the watch the phone's time changed" in line -> WatchFeature.TIME to FeatureState.ASKED
        else -> null
    }

    /** v1.63.0: the phone told the watch its settings (asked); the watch took them (works) or said no (refused). */
    private fun settings(line: String): Pair<WatchFeature, FeatureState>? = when {
        "settings: the watch took them" in line -> WatchFeature.SETTINGS to FeatureState.WORKS
        "settings: the watch said " in line -> WatchFeature.SETTINGS to FeatureState.REFUSED
        "settings: told the watch (" in line -> WatchFeature.SETTINGS to FeatureState.ASKED
        else -> null
    }

    private fun connectIq(line: String): Pair<WatchFeature, FeatureState>? = when {
        "connect iq: the watch listed " in line -> WatchFeature.CONNECT_IQ to FeatureState.WORKS
        "connect iq: asked the watch for its apps" in line -> WatchFeature.CONNECT_IQ to FeatureState.ASKED
        "connect iq: the answer came in pieces" in line || "connect iq: an answer this app cannot read" in line ||
            "connect iq: the watch did not answer" in line -> WatchFeature.CONNECT_IQ to FeatureState.PROBLEM
        else -> null
    }

    /**
     * The state after [next] arrived on top of [current]: the newest event wins, except that a new "asked" does not hide a
     * feature that already went all the way (the watch asks for weather every half hour; each round starts with a question).
     */
    fun merge(current: FeatureState?, next: FeatureState): FeatureState =
        if (next == FeatureState.ASKED && current == FeatureState.WORKS) FeatureState.WORKS else next
}
