/*
 * OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * The service number (7) and the payload of Garmin's real-time steps service, and that registering the service is
 * all it takes, follow Gadgetbridge's CommunicatorV2 (RealtimeStepsCallback),
 * https://codeberg.org/Freeyourgadget/Gadgetbridge
 * Copyright (C) 2024-2026 Daniele Gobbetti, José Rebelo, Thomas Kuehne and other Gadgetbridge contributors.
 */
package nl.tufein.openconnect.core.watch.ble

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * v1.57.0: the steps a Garmin watch has counted today, as it reports them while its real-time steps service is open
 * (the number in Garmin Connect that moves while you walk). The watch sends the whole day's count and the day's goal
 * every time the count changes; nothing about this leaves the phone.
 */
object GarminLiveSteps {
    /** What one packet says: the steps counted so far today, and the day's goal when the packet carries a usable one. */
    data class Reading(val steps: Int, val goal: Int?)

    /** No person walks this far in a day; a bigger number is a packet this app misreads, and is not shown. */
    const val MAX_STEPS = 1_000_000

    /**
     * Reads one packet (what follows the handle byte): the steps as 32 bits and then the goal as 32 bits, both
     * unsigned and little endian. Null when it is too short to hold the steps or the steps are not believable; a goal
     * that is missing, zero or not believable is dropped and the steps still count.
     */
    fun parse(payload: ByteArray): Reading? {
        if (payload.size < 4) return null
        val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val steps = buf.getInt(0).toLong() and 0xFFFFFFFFL
        if (steps > MAX_STEPS) return null
        val goal = if (payload.size >= 8) (buf.getInt(4).toLong() and 0xFFFFFFFFL).takeIf { it in 1..MAX_STEPS } else null
        return Reading(steps.toInt(), goal?.toInt())
    }
}
