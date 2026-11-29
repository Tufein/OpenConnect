/*
 * OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * The message layout follows Garmin's gdi_find_my_watch.proto as Gadgetbridge carries it and its GarminSupport.onFindDevice,
 * https://codeberg.org/Freeyourgadget/Gadgetbridge
 * Copyright (C) 2024-2026 Daniele Gobbetti, José Rebelo and other Gadgetbridge contributors.
 */
package nl.tufein.openconnect.core.watch.ble

/**
 * v1.53.0 (B13): "find my watch", the other direction of find my phone. The phone asks the watch to ring (and vibrate) with
 * a protobuf question, `Smart.find_my_watch_service { find_request { timeout: 60 } }`, and to stop with `cancel_request {}`.
 * The watch answers with `find_response` or `cancel_response` and a status, and tells the phone with a `cancel_request` of
 * its own when the person stops it on the watch.
 */
object GarminFindWatch {
    /** The service's field number in Garmin's Smart message. */
    const val SERVICE = 12
    private const val FIND_REQUEST = 1
    private const val FIND_RESPONSE = 2
    private const val CANCEL_REQUEST = 3
    private const val CANCEL_RESPONSE = 4
    private const val TIMEOUT = 1
    private const val STATUS = 1

    /** Gadgetbridge's `ResponseStatus`. */
    const val STATUS_OK = 100
    const val STATUS_ERROR = 200

    /** How long the watch rings when nobody stops it, in seconds (what Gadgetbridge asks for). */
    const val DEFAULT_TIMEOUT_SEC = 60

    /** What a message about find my watch says. */
    enum class Event {
        /** The watch started ringing, as it was asked. */
        RINGING,

        /** The watch stopped, as it was asked. */
        STOPPED,

        /** The watch answered a question with an error status. */
        REFUSED,

        /** The person stopped it on the watch: the watch was found. */
        FOUND_ON_WATCH,

        /** Something about find my watch that this app has no use for. */
        OTHER,
    }

    /** The question that makes the watch ring for [timeoutSec] seconds, or stops it. Byte for byte what Gadgetbridge sends. */
    fun question(start: Boolean, timeoutSec: Int = DEFAULT_TIMEOUT_SEC): ByteArray {
        val service = if (start) {
            ProtoWriter.bytes(FIND_REQUEST, ProtoWriter.number(TIMEOUT, timeoutSec.coerceIn(1, 3_600).toLong()))
        } else {
            ProtoWriter.bytes(CANCEL_REQUEST, ByteArray(0))
        }
        return ProtoWriter.bytes(SERVICE, service)
    }

    /** The meaning of the [smart] message, or null when it is not about find my watch at all. */
    fun read(smart: ByteArray): Event? {
        val service = ProtoReader.find(smart, SERVICE)?.data ?: return null
        val field = ProtoReader(service).next() ?: return Event.OTHER
        val status = field.data?.let { ProtoReader.find(it, STATUS)?.value }?.toInt()
        return when (field.number) {
            FIND_RESPONSE -> if (status == null || status == STATUS_OK) Event.RINGING else Event.REFUSED
            CANCEL_RESPONSE -> if (status == null || status == STATUS_OK) Event.STOPPED else Event.REFUSED
            CANCEL_REQUEST -> Event.FOUND_ON_WATCH
            else -> Event.OTHER
        }
    }
}
