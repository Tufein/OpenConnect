// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import nl.tufein.openconnect.core.watch.ble.GarminBleException
import nl.tufein.openconnect.core.watch.ble.GarminFileAccess
import nl.tufein.openconnect.core.watch.ble.GarminUploadRefusedException
import nl.tufein.openconnect.core.watch.ble.UploadResult

/**
 * v1.54.0 (B15): sends [files] through an open connection, one after the other, and says what went through. [onProgress] gets
 * the percentage of all the bytes the watch has confirmed (a single number for the whole batch, so a bar does not start over for
 * every file). The first file the watch refuses ends the batch with a [WatchUploadException] that carries what was done before it.
 * No connection is made or closed here: the caller owns that.
 */
internal fun uploadFiles(access: GarminFileAccess, files: List<WatchUpload>, onProgress: (percent: Int) -> Unit = {}): UploadReport {
    val total = files.sumOf { it.bytes.size.toLong() }.coerceAtLeast(1)
    val sent = ArrayList<String>()
    val already = ArrayList<String>()
    var before = 0L
    onProgress(0)
    for (file in files) {
        try {
            val result = access.upload(file.type, file.bytes) { done, _ -> onProgress((100L * (before + done) / total).toInt().coerceIn(0, 100)) }
            if (result == UploadResult.SENT) sent += file.name else already += file.name
        } catch (e: GarminUploadRefusedException) {
            throw WatchUploadException(
                when (e.why) {
                    GarminUploadRefusedException.Why.NO_SPACE -> WatchUploadException.Why.NO_SPACE
                    GarminUploadRefusedException.Why.NOT_SUPPORTED -> WatchUploadException.Why.NOT_SUPPORTED
                    GarminUploadRefusedException.Why.NOT_READY -> WatchUploadException.Why.NOT_READY
                    GarminUploadRefusedException.Why.REFUSED -> WatchUploadException.Why.REFUSED
                },
                UploadReport(sent.toList(), already.toList()), e.message,
            )
        } catch (e: GarminBleException) {
            throw WatchUploadException(WatchUploadException.Why.LOST, UploadReport(sent.toList(), already.toList()), e.message)
        } catch (e: UnsupportedOperationException) {
            throw WatchUploadException(WatchUploadException.Why.NOT_SUPPORTED, UploadReport(sent.toList(), already.toList()), e.message)
        }
        before += file.bytes.size
    }
    onProgress(100)
    return UploadReport(sent, already)
}
