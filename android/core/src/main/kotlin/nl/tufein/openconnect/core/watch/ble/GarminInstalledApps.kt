/*
 * OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
 *
 * The message layout follows Garmin's gdi_connect_iq_installed_apps.proto as Gadgetbridge carries it,
 * https://codeberg.org/Freeyourgadget/Gadgetbridge
 * Copyright (C) 2024-2026 Daniele Gobbetti, José Rebelo and other Gadgetbridge contributors.
 */
package nl.tufein.openconnect.core.watch.ble

import java.io.ByteArrayOutputStream

/**
 * v1.60.0 (B20): which Connect IQ apps, watch faces, widgets, data fields and music providers are on the watch, as Garmin
 * Connect shows under the device's apps. The phone asks with
 * `Smart.connect_iq_installed_apps_service { get_installed_apps_request { app_type: ALL } }` and the watch answers with
 * `get_installed_apps_response`: the free space, the free app slots and one entry per app (its store id, kind, name, whether
 * it is switched off, version, file name, file size and whether it is a favourite). The list holds the watch's own apps and
 * activities too; those have no file name (Gadgetbridge's `GarminSupport.onAppListReceived` tells them apart the same way),
 * which is what [App.builtIn] says. The store id and the file name are not kept.
 *
 * Only reading: this app never deletes, starts, switches off or installs anything on the watch.
 */
object GarminInstalledApps {
    /** The service's field number in Garmin's Smart message. */
    const val SERVICE = 3
    private const val GET_REQUEST = 1
    private const val GET_RESPONSE = 2

    /** `AppType.ALL`: every kind in one answer. */
    private const val ALL = 5

    /** No watch holds this many; a longer list is a misread, and the rest is left out. */
    const val MAX_APPS = 300

    /** Names longer than this are cut: a name is for a line on a phone screen. */
    const val MAX_NAME = 60

    /** The kinds of Connect IQ app (Garmin's `AppType`), in the order the card shows them. */
    enum class Kind(val code: Int) {
        WATCH_FACE(3),
        WATCH_APP(1),
        ACTIVITY(8),
        WIDGET(2),
        DATA_FIELD(4),
        MUSIC(7),
        OTHER(0),
        ;

        companion object {
            /** The kind for Garmin's [code]; one this app does not know is [OTHER]. */
            fun of(code: Long): Kind = entries.firstOrNull { it.code.toLong() == code && it != OTHER } ?: OTHER
        }
    }

    /**
     * One app on the watch. [version] and [sizeBytes] are null when the watch did not say (a version of 0 is no version, as
     * in Gadgetbridge); [builtIn] is true for the watch's own apps and activities, which come without a file.
     */
    data class App(
        val name: String,
        val kind: Kind,
        val version: Int?,
        val sizeBytes: Long?,
        val disabled: Boolean,
        val favorite: Boolean,
        val builtIn: Boolean,
    )

    /** The watch's answer: its apps (sorted by kind, then name), the free bytes and the free app slots it reported. */
    data class Listing(val apps: List<App>, val freeBytes: Long?, val freeSlots: Int?)

    /** The question for every installed app, as Gadgetbridge's `GarminSupport.onAppInfoReq` builds it (`AppType.ALL`). */
    fun question(): ByteArray =
        ProtoWriter.bytes(SERVICE, ProtoWriter.bytes(GET_REQUEST, ProtoWriter.number(1, ALL.toLong())))

    /**
     * The watch's list in [smart], or null when [smart] is not that answer. A half-understood entry is left out instead of
     * guessed at; names lose control characters and are cut at [MAX_NAME].
     */
    fun read(smart: ByteArray): Listing? {
        val service = ProtoReader.find(smart, SERVICE)?.data ?: return null
        val response = ProtoReader.find(service, GET_RESPONSE)?.data ?: return null
        var freeBytes: Long? = null
        var freeSlots: Int? = null
        val apps = ArrayList<App>()
        for (field in ProtoReader(response).all()) {
            when {
                field.number == 1 && field.wireType == 0 -> freeBytes = field.value.takeIf { it >= 0 }
                field.number == 2 && field.wireType == 0 -> freeSlots = field.value.takeIf { it in 0..10_000 }?.toInt()
                field.number == 3 && field.data != null && apps.size < MAX_APPS -> app(field.data)?.let { apps += it }
            }
        }
        return Listing(apps.sortedWith(compareBy<App>({ it.kind.ordinal }, { it.name.lowercase() })), freeBytes, freeSlots)
    }

    private fun app(bytes: ByteArray): App? {
        var name: String? = null
        var kind = Kind.OTHER
        var version: Int? = null
        var size: Long? = null
        var disabled = false
        var favorite = false
        var file = false
        for (field in ProtoReader(bytes).all()) {
            when (field.number) {
                2 -> kind = Kind.of(field.value)
                3 -> name = field.text()
                4 -> disabled = field.value != 0L
                5 -> version = field.value.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()
                6 -> file = field.data != null
                7 -> size = field.value.takeIf { it in 0..MAX_SIZE }
                9 -> favorite = field.value != 0L
            }
        }
        // the name is required in Garmin's message: an entry without one is not an app this app can show
        val clean = clean(name ?: return null)
        return App(clean, kind, version, size, disabled, favorite, builtIn = !file)
    }

    /** No control characters (a name is shown on a line, and copied), surrounding spaces gone, at most [MAX_NAME] characters. */
    private fun clean(name: String): String = name.filterNot { it.isISOControl() }.trim().take(MAX_NAME).trim()

    /** A Connect IQ app is a few hundred kilobytes at most; anything over a gigabyte is a misread. */
    private const val MAX_SIZE = 1L shl 30
}

/**
 * v1.60.0: puts a protobuf answer that the watch sends in several chunks back together. Each chunk says where it starts and
 * how big the whole is; a chunk that does not start where the last one ended, a whole that changes size, or a whole over
 * [limit] bytes breaks the answer, and the next chunk at offset zero starts a new one.
 */
class ChunkJoiner(private val limit: Int = 65_536) {
    sealed interface Step {
        /** More chunks are coming. */
        data object More : Step

        /** The whole answer. */
        class Whole(val data: ByteArray) : Step

        /** The chunks do not fit together; [why] says how, for the log. */
        class Broken(val why: String) : Step
    }

    private val buffer = ByteArrayOutputStream()
    private var total = -1

    fun add(chunk: GarminProtobuf.Chunk): Step {
        if (chunk.offset == 0) {
            buffer.reset()
            total = chunk.total
        }
        val why = when {
            chunk.total < 0 -> "its size cannot be right"
            chunk.total > limit -> "it is larger than $limit bytes"
            total < 0 -> "the first piece is missing"
            chunk.total != total -> "the size changed on the way"
            chunk.offset != buffer.size() -> "a piece is missing"
            else -> null
        }
        if (why != null) {
            buffer.reset()
            total = -1
            return Step.Broken(why)
        }
        buffer.write(chunk.data)
        if (buffer.size() < total) return Step.More
        val whole = buffer.toByteArray().copyOf(total)
        buffer.reset()
        total = -1
        return Step.Whole(whole)
    }
}
