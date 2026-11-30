// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

/**
 * v1.58.0: the other numbers a Garmin watch pushes by itself while a phone is connected, next to the steps of
 * [GarminLiveSteps]: the calories of today, the floors climbed, the Body Battery charge and the breathing rate. Each is a
 * multi-link service of its own ([MultiLink.SERVICE_REALTIME_CALORIES] and the three after it) whose packets are read as
 * Gadgetbridge reads them (`RealtimeCaloriesCallback`, `RealtimeFloorsCallback`, `RealtimeBodyBatteryCallback` and the
 * respiration callback of its `CommunicatorV2`). No real watch has confirmed any of it yet.
 *
 * Every reader is forgiving in the same way: a packet too short to hold its numbers, or with a number no body can have,
 * is no reading ([parse] gives null) and the session skips it; a value the watch itself marks as "not known now" is
 * [NotKnown], which is no reading either but nothing to complain about.
 */
object GarminLiveStats {
    /** The services this app can ask for, in the order they are registered. */
    val SERVICES: List<Int> = listOf(
        MultiLink.SERVICE_REALTIME_CALORIES,
        MultiLink.SERVICE_REALTIME_FLOORS,
        MultiLink.SERVICE_REALTIME_BODY_BATTERY,
        MultiLink.SERVICE_REALTIME_RESPIRATION,
    )

    /** More kilocalories than this in a day is a misread, whatever the unit turns out to be. */
    const val MAX_CALORIES = 100_000

    /** More floors than this in a day is a misread. */
    const val MAX_FLOORS = 10_000

    /** More breaths per minute than this is a misread. */
    const val MAX_BREATHS = 120

    /** What a reading says; one of the four below. */
    sealed interface Reading

    /** The calories burnt today: [total] and the part of it that came from moving, [active] (null when the number is no good). */
    data class Calories(val total: Int, val active: Int?) : Reading

    /** The floors climbed and descended today, and the day's goal for climbing when the watch said a usable one. */
    data class Floors(val climbed: Int, val descended: Int, val goal: Int?) : Reading

    /** The Body Battery charge, whole percent from 0 to 100. */
    data class BodyBattery(val percent: Int) : Reading

    /** Breaths per minute. */
    data class Breathing(val perMinute: Int) : Reading

    /** A valid packet that says the watch has no value for this right now (Body Battery 127, breathing below zero). */
    data object NotKnown : Reading

    /** A short English name for the log (`calories`, `floors`, `body battery`, `breathing`), or the service number. */
    fun name(service: Int): String = when (service) {
        MultiLink.SERVICE_REALTIME_CALORIES -> "calories"
        MultiLink.SERVICE_REALTIME_FLOORS -> "floors"
        MultiLink.SERVICE_REALTIME_BODY_BATTERY -> "body battery"
        MultiLink.SERVICE_REALTIME_RESPIRATION -> "breathing"
        else -> "service $service"
    }

    /** Reads one packet (the bytes behind the handle) of [service], or null when it is not a reading this app can use. */
    fun parse(service: Int, payload: ByteArray): Reading? = when (service) {
        MultiLink.SERVICE_REALTIME_CALORIES -> calories(payload)
        MultiLink.SERVICE_REALTIME_FLOORS -> floors(payload)
        MultiLink.SERVICE_REALTIME_BODY_BATTERY -> bodyBattery(payload)
        MultiLink.SERVICE_REALTIME_RESPIRATION -> breathing(payload)
        else -> null
    }

    private fun u16(payload: ByteArray, at: Int): Int =
        (payload[at].toInt() and 0xFF) or ((payload[at + 1].toInt() and 0xFF) shl 8)

    private fun u32(payload: ByteArray, at: Int): Long =
        (payload[at].toLong() and 0xFF) or
            ((payload[at + 1].toLong() and 0xFF) shl 8) or
            ((payload[at + 2].toLong() and 0xFF) shl 16) or
            ((payload[at + 3].toLong() and 0xFF) shl 24)

    /** Two unsigned little-endian 32-bit numbers: the total and the active calories. */
    private fun calories(payload: ByteArray): Reading? {
        if (payload.size < 8) return null
        val total = u32(payload, 0)
        if (total > MAX_CALORIES) return null
        val active = u32(payload, 4)
        return Calories(total.toInt(), if (active > MAX_CALORIES) null else active.toInt())
    }

    /** Three unsigned little-endian 16-bit numbers: floors climbed, floors descended and the climbing goal. */
    private fun floors(payload: ByteArray): Reading? {
        if (payload.size < 6) return null
        val climbed = u16(payload, 0)
        val descended = u16(payload, 2)
        if (climbed > MAX_FLOORS || descended > MAX_FLOORS) return null
        val goal = u16(payload, 4)
        return Floors(climbed, descended, if (goal in 1..MAX_FLOORS) goal else null)
    }

    /** One byte, the charge in percent; 127 (0x7F) means the watch does not know it now. */
    private fun bodyBattery(payload: ByteArray): Reading? {
        if (payload.isEmpty()) return null
        val raw = payload[0].toInt()
        return when {
            raw == 0x7F -> NotKnown
            raw in 0..100 -> BodyBattery(raw)
            else -> null
        }
    }

    /** One signed byte, breaths per minute; below zero (usually -2) means the watch does not know it now. */
    private fun breathing(payload: ByteArray): Reading? {
        if (payload.isEmpty()) return null
        val raw = payload[0].toInt()
        return when {
            raw < 0 -> NotKnown
            raw in 1..MAX_BREATHS -> Breathing(raw)
            else -> null
        }
    }
}

/** One live value and when the phone heard it (milliseconds since 1970). */
data class Seen<T>(val value: T, val atMillis: Long)

/**
 * The newest of each value the watch reported on the open connection, each with its own time (the watch sends them at
 * different moments). Health data: the app keeps it in memory only. [with] gives the state after one more reading.
 */
data class LiveStats(
    val calories: Seen<GarminLiveStats.Calories>? = null,
    val floors: Seen<GarminLiveStats.Floors>? = null,
    val bodyBattery: Seen<Int>? = null,
    val breathing: Seen<Int>? = null,
) {
    /** True when nothing has been reported yet. */
    val isEmpty: Boolean get() = calories == null && floors == null && bodyBattery == null && breathing == null

    /** This state with [reading] (heard at [atMillis]) in place of the older value of its kind; [GarminLiveStats.NotKnown] changes nothing. */
    fun with(reading: GarminLiveStats.Reading, atMillis: Long): LiveStats = when (reading) {
        is GarminLiveStats.Calories -> copy(calories = Seen(reading, atMillis))
        is GarminLiveStats.Floors -> copy(floors = Seen(reading, atMillis))
        is GarminLiveStats.BodyBattery -> copy(bodyBattery = Seen(reading.percent, atMillis))
        is GarminLiveStats.Breathing -> copy(breathing = Seen(reading.perMinute, atMillis))
        GarminLiveStats.NotKnown -> this
    }
}
