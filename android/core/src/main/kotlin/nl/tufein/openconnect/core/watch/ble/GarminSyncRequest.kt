/*
 * OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * The message layout and the rule for when a sync is worth it follow Gadgetbridge's SynchronizationMessage,
 * https://codeberg.org/Freeyourgadget/Gadgetbridge
 * Copyright (C) 2023-2026 Daniele Gobbetti, José Rebelo and other Gadgetbridge contributors.
 */
package nl.tufein.openconnect.core.watch.ble

/**
 * v1.61.0 (B21): the watch's SYNCHRONIZATION message (GFDI 5037). The watch sends it when it has something new for the
 * phone: after an activity is saved, after a night's sleep, or when the person chooses *Sync* on the watch. Garmin Connect
 * then fetches at once; before v1.61.0 this app only acknowledged it.
 *
 * The payload is one byte for the [Type] of request, one byte for the size of a bit mask (4 or 8), then the mask, little
 * endian, one bit per kind of file the watch has something new of (bit 5 is activities, bit 26 sleep; see [NAMES]).
 */
data class GarminSyncRequest(val type: Type, val mask: Long) {
    enum class Type {
        /** The person chose *Sync* on the watch. */
        MANUAL,

        /** The watch decided by itself, mostly because a file was written. */
        AUTOMATIC,

        /** A third kind Gadgetbridge has seen without knowing what it means. */
        OTHER,
    }

    /** The kinds of file the mask names that this app has a name for, in bit order, for the log. */
    val kinds: List<String> get() = NAMES.filterKeys { bit -> has(bit) }.values.toList()

    /**
     * Whether a sync is worth it, as Gadgetbridge's `shouldProceed` decides: the person asked, or the watch has new
     * workouts, activities, activity summaries or sleep. The watch also announces settings and wellness files this way; those
     * wait for the next sync.
     */
    val worthSyncing: Boolean get() = type == Type.MANUAL || WORTH.any { has(it) }

    private fun has(bit: Int): Boolean = mask and (1L shl bit) != 0L

    companion object {
        const val WORKOUTS = 3
        const val ACTIVITIES = 5
        const val ACTIVITY_SUMMARY = 21
        const val SLEEP = 26
        private val WORTH = listOf(WORKOUTS, ACTIVITIES, ACTIVITY_SUMMARY, SLEEP)

        /** Gadgetbridge's names for the bits; a bit without a name is left out of [kinds]. */
        private val NAMES: Map<Int, String> = sortedMapOf(
            0 to "schedules",
            1 to "settings",
            2 to "goals",
            WORKOUTS to "workouts",
            4 to "courses",
            ACTIVITIES to "activities",
            6 to "personal records",
            8 to "software update",
            9 to "device settings",
            11 to "user profile",
            12 to "sports",
            ACTIVITY_SUMMARY to "activity summary",
            22 to "metrics",
            SLEEP to "sleep",
            36 to "hrv status",
        )

        /** The request in [payload], or null when it is not one this app can read (a size other than 4 or 8, too short). */
        fun parse(payload: ByteArray): GarminSyncRequest? {
            if (payload.size < 2) return null
            val type = when (payload[0].toInt() and 0xFF) {
                0 -> Type.MANUAL
                1 -> Type.AUTOMATIC
                2 -> Type.OTHER
                else -> return null
            }
            val size = payload[1].toInt() and 0xFF
            if ((size != 4 && size != 8) || payload.size < 2 + size) return null
            var mask = 0L
            // unsigned: a 4-byte mask with its top bit set names bit 31, not every bit above it
            for (i in 0 until size) mask = mask or ((payload[2 + i].toLong() and 0xFF) shl (8 * i))
            return GarminSyncRequest(type, mask)
        }
    }
}
