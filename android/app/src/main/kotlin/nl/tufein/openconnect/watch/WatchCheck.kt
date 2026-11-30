// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.watch

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import nl.tufein.openconnect.core.watch.ble.FeatureState
import nl.tufein.openconnect.core.watch.ble.WatchFeature
import nl.tufein.openconnect.core.watch.ble.WatchFeatureCheck
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * v1.59.0: the watch check. Every line the Bluetooth side writes to the trail passes through [note]; the lines that say
 * something about a feature ([WatchFeatureCheck.classify]) move that feature's state, the others are ignored. Only the
 * feature, its state and the time are kept, in memory, and the watch's own introduction (model and software): no line of
 * the log itself, so nothing of a notification, an appointment, a place or a reading ends up here.
 */
class WatchCheck(private val now: () -> Long = System::currentTimeMillis) {
    /** How far a feature got, and when it last moved (milliseconds since 1970). */
    data class Seen(val state: FeatureState, val atMillis: Long)

    /** Everything the check knows: the watch that introduced itself, and each feature it has heard about. */
    data class Report(val watch: String? = null, val features: Map<WatchFeature, Seen> = emptyMap()) {
        val isEmpty: Boolean get() = watch == null && features.isEmpty()
    }

    private val lock = Any()
    private val _report = MutableStateFlow(Report())

    val report: StateFlow<Report> = _report.asStateFlow()

    /** One line of the trail. Cheap for the lines that say nothing about a feature, which are almost all of them. */
    fun note(line: String) {
        val watch = WatchFeatureCheck.watchLine(line)
        val event = WatchFeatureCheck.classify(line)
        if (watch == null && event == null) return
        val at = now()
        synchronized(lock) {
            var report = _report.value
            if (watch != null) report = report.copy(watch = watch)
            if (event != null) {
                val (feature, state) = event
                val old = report.features[feature]
                val merged = WatchFeatureCheck.merge(old?.state, state)
                // a question on top of a feature that works keeps the time it last worked
                val seen = if (old != null && merged == old.state && merged != state) old else Seen(merged, at)
                report = report.copy(features = report.features + (feature to seen))
            }
            _report.value = report
        }
    }

    /** Forget everything, for a new try. */
    fun clear() {
        synchronized(lock) { _report.value = Report() }
    }

    companion object {
        /**
         * The report as plain English text, for pasting into a message to whoever builds the app: one line per feature in
         * a fixed order, `not seen` for the ones nothing was heard about. [version] is the app's version.
         */
        fun text(report: Report, version: String, zone: ZoneId = ZoneId.systemDefault()): String {
            val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone)
            return buildString {
                appendLine("Cercis $version watch check")
                appendLine("watch: ${report.watch ?: "not introduced yet"}")
                for (feature in WatchFeature.entries) {
                    val seen = report.features[feature]
                    if (seen == null) {
                        appendLine("${feature.key}: not seen")
                    } else {
                        appendLine("${feature.key}: ${seen.state.name.lowercase()} (${time.format(Instant.ofEpochMilli(seen.atMillis))})")
                    }
                }
            }.trimEnd()
        }
    }
}
