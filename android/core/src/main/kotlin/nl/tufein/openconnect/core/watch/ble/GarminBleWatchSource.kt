// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core.watch.ble

import nl.tufein.openconnect.core.watch.WatchFileInfo
import nl.tufein.openconnect.core.watch.WatchFolder
import nl.tufein.openconnect.core.watch.WatchSource
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The few things [GarminBleWatchSource] needs from a [GarminBleSession]; tests can stand in for it. */
interface GarminFileAccess {
    fun listDirectory(): List<GarminDirectoryEntry>

    fun download(index: Int): ByteArray

    /** Marks a file as synced on the watch. */
    fun archive(index: Int) {}

    /**
     * v1.54.0 (B15): puts [data] on the watch as a file of kind [type]; [onProgress] gets the bytes the watch has confirmed and the
     * size. A connection that cannot send files (a test double, an old link) says so.
     */
    fun upload(type: GarminFileType, data: ByteArray, onProgress: (sent: Int, total: Int) -> Unit = { _, _ -> }): UploadResult =
        throw UnsupportedOperationException("Sending files to the watch is not available on this connection")
}

fun GarminBleSession.asFileAccess(): GarminFileAccess = object : GarminFileAccess {
    override fun listDirectory() = this@asFileAccess.listDirectory()
    override fun download(index: Int) = this@asFileAccess.download(index)
    override fun archive(index: Int) = this@asFileAccess.archive(index)
    override fun upload(type: GarminFileType, data: ByteArray, onProgress: (sent: Int, total: Int) -> Unit) =
        this@asFileAccess.upload(type, data, onProgress = onProgress)
}

/**
 * v2.0.0-rc.3: file access for a sync that reads through the open notification connection. A fenix 8 can get stuck
 * with the connection still standing: the directory stops arriving, and every next sync fails the same way because
 * the notification side only notices a stall when its own announcements go unanswered. When the directory stalls,
 * [onStalled] ends the connection so its owner makes it again and the next sync reads through a fresh one; the error
 * itself still goes to the sync, which reports it honestly. A refused answer is not a stall: the watch answered.
 * A single file that stops arriving does not end the link either: the sync service carries on with the next file.
 */
fun GarminFileAccess.restartOnStall(onStalled: () -> Unit): GarminFileAccess = object : GarminFileAccess {
    override fun listDirectory(): List<GarminDirectoryEntry> = try {
        this@restartOnStall.listDirectory()
    } catch (e: GarminBleException) {
        if (e.reason == GarminBleException.Reason.TIMEOUT || e.reason == GarminBleException.Reason.DISCONNECTED) onStalled()
        throw e
    }

    override fun download(index: Int) = this@restartOnStall.download(index)
    override fun archive(index: Int) = this@restartOnStall.archive(index)
    override fun upload(type: GarminFileType, data: ByteArray, onProgress: (sent: Int, total: Int) -> Unit) =
        this@restartOnStall.upload(type, data, onProgress = onProgress)
}

/**
 * A watch on Bluetooth seen as a [WatchSource], so the same [nl.tufein.openconnect.core.watch.WatchSyncService] that
 * reads a USB cable or a folder reads it too: the directory becomes the file list, and a file is only downloaded when
 * the sync service wants it (it skips files it read in full before, so a second sync downloads only what is new).
 *
 * Names are stable across syncs: `Monitor/MONITOR_2026-11-13_06-00-00_1234.fit` (UTC time of the file, its index).
 */
class GarminBleWatchSource(
    private val files: GarminFileAccess,
    override val deviceName: String,
    /** Off unless the person switched it on: marking files synced makes the watch treat them as sent to Garmin Connect. */
    private val archiveAfterRead: Boolean = false,
) : WatchSource {
    companion object {
        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").withZone(ZoneOffset.UTC)

        fun folderOf(type: GarminFileType?): WatchFolder? = when (type) {
            GarminFileType.ACTIVITY -> WatchFolder.ACTIVITY
            GarminFileType.MONITOR -> WatchFolder.MONITOR
            GarminFileType.SLEEP -> WatchFolder.SLEEP
            GarminFileType.HSA -> WatchFolder.HSA
            else -> null
        }

        fun fileName(entry: GarminDirectoryEntry): String {
            val label = entry.fileType?.label ?: "FILE_${entry.dataType}_${entry.subType}"
            val date = entry.date?.let { "_" + STAMP.format(it) } ?: ""
            return "$label${date}_${entry.index}.fit"
        }
    }

    /** What the last [listFiles] saw, including the files OpenConnect does not read. */
    var lastDirectory: List<GarminDirectoryEntry> = emptyList()
        private set

    override fun listFiles(): List<WatchFileInfo> {
        val entries = files.listDirectory()
        lastDirectory = entries
        return entries.mapNotNull { entry ->
            val folder = folderOf(entry.fileType) ?: return@mapNotNull null
            if (entry.size == 0L) return@mapNotNull null
            WatchFileInfo(folder, fileName(entry), entry.size, entry.index.toLong())
        }
    }

    override fun read(file: WatchFileInfo): ByteArray = try {
        files.download(file.handle.toInt())
    } catch (e: GarminBleException) {
        // the sync service carries on with the next file after an IOException
        throw java.io.IOException(e.message, e)
    }

    override fun archive(files: List<WatchFileInfo>): Int {
        if (!archiveAfterRead) return 0
        var marked = 0
        for (file in files) {
            try {
                this.files.archive(file.handle.toInt())
                marked++
            } catch (e: GarminBleException) {
                // a watch that refuses one file may still take the next; a lost link or silence would fail the same way again
                if (e.reason != GarminBleException.Reason.REFUSED) break
            }
        }
        return marked
    }
}
