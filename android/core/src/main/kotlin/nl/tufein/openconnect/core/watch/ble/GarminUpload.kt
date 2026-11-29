/*
 * OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * The byte layouts follow Gadgetbridge's CreateFileMessage, UploadRequestMessage and FileTransferDataMessage, the status
 * messages next to them, and the Upload part of its FileTransferHandler,
 * https://codeberg.org/Freeyourgadget/Gadgetbridge
 * Copyright (C) 2024-2026 Daniele Gobbetti, José Rebelo and other Gadgetbridge contributors.
 */
package nl.tufein.openconnect.core.watch.ble

/** How an upload ended when the watch did take the file. */
enum class UploadResult {
    /** The whole file is on the watch. */
    SENT,

    /** The watch said it has this file already; nothing was sent. */
    ALREADY_THERE,
}

/** The watch (not the link) said no to an upload: [why] says in what way. */
class GarminUploadRefusedException(val why: Why, message: String) : Exception(message) {
    enum class Why {
        /** No room for the file, no free slot, or no room for this kind of file. */
        NO_SPACE,

        /** The watch does not take this kind of file over Bluetooth. */
        NOT_SUPPORTED,

        /** The watch is busy (syncing, in an activity) and cannot take a file now. */
        NOT_READY,

        /** Any other no, or an answer that did not make sense. */
        REFUSED,
    }
}

/**
 * v1.54.0 (B15): a file from the phone to the watch, over the connection the sync already uses. It goes the way Gadgetbridge's
 * FileTransferHandler sends one:
 *
 * 1. the phone sends CREATE_FILE (the size and the kind of file); the watch answers with a status and the index of the slot it made;
 * 2. the phone sends UPLOAD_REQUEST (that index, the size, where to start); the watch says whether and from where;
 * 3. the phone sends FILE_TRANSFER_DATA pieces (the offset, a checksum that runs over everything sent so far, the bytes), and
 *    the watch confirms every piece with the offset it wants next; the last confirmation names the end of the file.
 *
 * This object only builds the questions and reads the answers; [GarminBleSession.upload] runs the conversation. A watch answer
 * that cannot be read is a refusal, never an exception.
 */
object GarminUpload {
    /** The watch's answer to CREATE_FILE (Gadgetbridge's CreateFileStatusMessage.CreateStatus; the order is the wire value). */
    enum class CreateStatus { OK, DUPLICATE, NO_SPACE, UNSUPPORTED, NO_SLOTS, NO_SPACE_FOR_TYPE }

    /** The watch's answer to UPLOAD_REQUEST (UploadRequestStatusMessage.UploadStatus). */
    enum class UploadStatus { OK, INDEX_UNKNOWN, INDEX_NOT_WRITEABLE, NO_SPACE_LEFT, INVALID, NOT_READY, CRC_INCORRECT }

    /** The watch's answer to a FILE_TRANSFER_DATA piece (FileTransferDataStatusMessage.TransferStatus). */
    enum class TransferStatus { OK, RESEND, ABORT, CRC_MISMATCH, OFFSET_MISMATCH, SYNC_PAUSED }

    /** What the watch said to CREATE_FILE: [ack] is the RESPONSE's own status, [status] null for a number nobody knows. */
    class Created(val ack: Int, val status: CreateStatus?, val index: Int)

    /** What the watch said to UPLOAD_REQUEST. */
    class Accepted(val ack: Int, val status: UploadStatus?, val offset: Int, val maxSize: Int)

    /** What the watch said to a FILE_TRANSFER_DATA piece: the offset it wants next. */
    class Progress(val ack: Int, val status: TransferStatus?, val offset: Int)

    /** A GFDI message is this much more than the file bytes it carries: length, type, flags, checksum, offset and its own checksum. */
    private const val CHUNK_OVERHEAD = 13

    /** The most file bytes one piece may hold when one GFDI message may be [packetLimit] bytes (Gadgetbridge: `maxPacketSize - 13`). */
    fun chunkSize(packetLimit: Int): Int = (packetLimit - CHUNK_OVERHEAD).coerceAtLeast(1)

    /** CREATE_FILE: a file of [size] bytes of kind [type]; [fileId] is an id the phone makes up (Gadgetbridge uses a random one). */
    fun createFile(size: Int, type: GarminFileType, fileId: Long): GfdiMessage = GfdiMessage.build(GfdiType.CREATE_FILE) {
        int(size)
        byte(type.dataType)
        byte(type.subType)
        short(0) // file index: the watch chooses
        byte(0) // reserved
        byte(0) // sub type mask
        short(0xFFFF) // number mask
        short(0) // no path
        long(fileId)
    }

    /** UPLOAD_REQUEST: start sending file [index] of [size] bytes from its first byte, checksum seed 0. */
    fun uploadRequest(index: Int, size: Int): GfdiMessage = GfdiMessage.build(GfdiType.UPLOAD_REQUEST) {
        short(index)
        int(size)
        int(0) // data offset
        short(0) // crc seed
    }

    /** One piece of the file: [offset] is where it starts and [crc] the running checksum including this piece. */
    fun fileData(offset: Int, crc: Int, chunk: ByteArray): GfdiMessage = GfdiMessage.build(GfdiType.FILE_TRANSFER_DATA) {
        byte(0) // flags
        short(crc)
        int(offset)
        bytes(chunk)
    }

    /**
     * The watch's answer to CREATE_FILE, read after the RESPONSE's original type (5005) and status [ack]. A refusal
     * (a status that is not ACK) carries nothing more. Null when what follows an ACK is too short.
     */
    fun readCreated(ack: Int, r: GfdiReader): Created? = try {
        if (ack != GfdiStatus.ACK) {
            Created(ack, null, 0)
        } else {
            val status = CreateStatus.entries.getOrNull(r.byte())
            Created(ack, status, r.short())
        }
    } catch (e: GfdiFormatException) {
        null
    }

    /** The watch's answer to UPLOAD_REQUEST, read after the RESPONSE's original type (5003) and status [ack]. */
    fun readAccepted(ack: Int, r: GfdiReader): Accepted? = try {
        if (ack != GfdiStatus.ACK) {
            Accepted(ack, null, 0, 0)
        } else {
            val status = UploadStatus.entries.getOrNull(r.byte())
            Accepted(ack, status, r.int(), r.int())
        }
    } catch (e: GfdiFormatException) {
        null
    }

    /** The watch's answer to a piece, read after the RESPONSE's original type (5004) and status [ack]. */
    fun readProgress(ack: Int, r: GfdiReader): Progress? = try {
        if (ack != GfdiStatus.ACK) {
            Progress(ack, null, 0)
        } else {
            val status = TransferStatus.entries.getOrNull(r.byte())
            Progress(ack, status, r.int())
        }
    } catch (e: GfdiFormatException) {
        null
    }

    /** What a [CreateStatus] means for the person: null when the file may go on (OK) or is already there (DUPLICATE). */
    fun refusal(status: CreateStatus?, ack: Int): GarminUploadRefusedException.Why? = when {
        ack == GfdiStatus.UNSUPPORTED -> GarminUploadRefusedException.Why.NOT_SUPPORTED
        ack != GfdiStatus.ACK -> GarminUploadRefusedException.Why.REFUSED
        status == null -> GarminUploadRefusedException.Why.REFUSED
        status == CreateStatus.OK || status == CreateStatus.DUPLICATE -> null
        status == CreateStatus.UNSUPPORTED -> GarminUploadRefusedException.Why.NOT_SUPPORTED
        else -> GarminUploadRefusedException.Why.NO_SPACE // NO_SPACE, NO_SLOTS, NO_SPACE_FOR_TYPE
    }

    /** What an [UploadStatus] means: null when the watch is ready for the first piece. */
    fun refusal(status: UploadStatus?, ack: Int): GarminUploadRefusedException.Why? = when {
        ack == GfdiStatus.UNSUPPORTED -> GarminUploadRefusedException.Why.NOT_SUPPORTED
        ack != GfdiStatus.ACK -> GarminUploadRefusedException.Why.REFUSED
        status == null -> GarminUploadRefusedException.Why.REFUSED
        status == UploadStatus.OK -> null
        status == UploadStatus.NO_SPACE_LEFT -> GarminUploadRefusedException.Why.NO_SPACE
        status == UploadStatus.NOT_READY -> GarminUploadRefusedException.Why.NOT_READY
        else -> GarminUploadRefusedException.Why.REFUSED
    }
}
