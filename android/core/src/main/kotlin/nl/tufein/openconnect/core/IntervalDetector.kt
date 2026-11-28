// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import nl.tufein.openconnect.core.reports.cumulativeDistance
import kotlin.math.floor
import kotlin.math.roundToInt

enum class BlockKind { WARM_UP, FAST, SLOW, COOL_DOWN }

/** One stretch of a run: [startS] seconds after the start, lasting [durationS], with the distance covered and the average heart rate. */
data class IntervalBlock(val kind: BlockKind, val startS: Double, val durationS: Double, val distanceM: Double, val avgHr: Int?) {
    /** Seconds per kilometre over this block; null when it covered no distance. */
    val pace: Double? get() = if (distanceM > 0) durationS / (distanceM / 1000.0) else null
}

/** The blocks of an interval run, from the first second to the last, and the pace of all fast blocks and of all recoveries between them. */
data class Intervals(val blocks: List<IntervalBlock>, val fastPace: Double?, val slowPace: Double?) {
    val fastCount: Int get() = blocks.count { it.kind == BlockKind.FAST }
}

/**
 * Finds the hard efforts and recoveries of an interval session from the speed alone (v1.19.0, C2), for the many runs where the
 * watch did not record laps. The speed is taken in 5-second bins and smoothed over 15 seconds. The fast bins are separated from
 * the slow ones at the speed that splits them best into two groups (Otsu's method), a split that only counts when the fast group
 * is at least 25 percent faster than the slow one. Stretches shorter than 20 seconds are folded into their neighbours and a fast
 * stretch under 30 seconds does not count as an effort. Only a run with at least three efforts is called intervals: a steady
 * run, a gradual speed-up or one tempo block is not.
 *
 * This is a rule of thumb. It does not know what you planned: a hill, a stop or a street crossing can look like a recovery, and
 * two very different efforts count the same. The first slow stretch is the warm-up and the last the cool-down.
 */
object IntervalDetector {
    private const val BIN_S = 5.0
    private const val MIN_BINS = 24
    private const val MOVING_MPS = 0.8
    private const val MIN_CONTRAST = 1.25
    private const val MIN_RUN_S = 20.0
    private const val MIN_FAST_S = 30.0
    private const val MIN_FAST_BLOCKS = 3
    private const val MIN_FAST_SHARE = 0.08
    private const val MAX_FAST_SHARE = 0.75

    private class Run(var fast: Boolean, var start: Int, var end: Int)

    fun detect(track: List<TrackPoint>): Intervals? {
        val distances = cumulativeDistance(track) ?: return null
        val points = if (distances.size == track.size) track else track.filter { it.hasPosition }
        if (points.size < 10) return null
        val t0 = points.first().time.epochSecond + points.first().time.nano / 1e9
        val t = DoubleArray(points.size) { points[it].time.epochSecond + points[it].time.nano / 1e9 - t0 }
        val d = DoubleArray(points.size)
        var farthest = 0.0
        for (i in points.indices) {
            farthest = maxOf(farthest, distances[i])
            d[i] = farthest
        }
        val total = t.last()
        val bins = floor(total / BIN_S).toInt()
        if (bins < MIN_BINS) return null

        // Distance at the edge of every bin, by interpolating along the track.
        val edge = DoubleArray(bins + 1)
        var j = 0
        for (k in 0..bins) {
            val at = k * BIN_S
            while (j + 1 < points.size - 1 && t[j + 1] < at) j++
            val span = t[j + 1] - t[j]
            edge[k] = if (span > 0) d[j] + (d[j + 1] - d[j]) * ((at - t[j]) / span).coerceIn(0.0, 1.0) else d[j]
        }
        val raw = DoubleArray(bins) { (edge[it + 1] - edge[it]) / BIN_S }
        val smooth = DoubleArray(bins) { i ->
            val from = maxOf(0, i - 1)
            val to = minOf(bins - 1, i + 1)
            (from..to).sumOf { raw[it] } / (to - from + 1)
        }

        val threshold = otsu(smooth.filter { it > MOVING_MPS }) ?: return null
        val runs = ArrayList<Run>()
        for (i in 0 until bins) {
            val fast = smooth[i] >= threshold
            val last = runs.lastOrNull()
            if (last != null && last.fast == fast) last.end = i + 1 else runs += Run(fast, i, i + 1)
        }

        // Fold short stretches into their neighbours, then drop fast stretches that are too short to be an effort.
        fun collapse() {
            var i = 1
            while (i < runs.size) {
                if (runs[i].fast == runs[i - 1].fast) {
                    runs[i - 1].end = runs[i].end
                    runs.removeAt(i)
                } else {
                    i++
                }
            }
        }
        while (runs.size > 1) {
            val shortest = runs.minByOrNull { it.end - it.start } ?: break
            if ((shortest.end - shortest.start) * BIN_S >= MIN_RUN_S) break
            shortest.fast = !shortest.fast
            collapse()
        }
        for (run in runs) if (run.fast && (run.end - run.start) * BIN_S < MIN_FAST_S) run.fast = false
        collapse()
        if (runs.count { it.fast } < MIN_FAST_BLOCKS) return null

        val blocks = runs.mapIndexed { index, run ->
            val startS = run.start * BIN_S
            val lastRun = index == runs.lastIndex
            val endS = if (lastRun) total else run.end * BIN_S
            val endD = if (lastRun) d.last() else edge[run.end]
            val hrs = points.indices.filter { t[it] >= startS && (t[it] < endS || (lastRun && t[it] <= endS)) }.mapNotNull { points[it].hr }
            val kind = when {
                run.fast -> BlockKind.FAST
                index == 0 -> BlockKind.WARM_UP
                lastRun -> BlockKind.COOL_DOWN
                else -> BlockKind.SLOW
            }
            IntervalBlock(kind, startS, endS - startS, endD - edge[run.start], hrs.takeIf { it.isNotEmpty() }?.average()?.roundToInt())
        }

        fun paceOf(kind: BlockKind): Double? {
            val chosen = blocks.filter { it.kind == kind }
            val metres = chosen.sumOf { it.distanceM }
            return if (metres > 0) chosen.sumOf { it.durationS } / (metres / 1000.0) else null
        }
        return Intervals(blocks, fastPace = paceOf(BlockKind.FAST), slowPace = paceOf(BlockKind.SLOW))
    }

    /**
     * The speed that splits [speeds] into a slow and a fast group with the largest difference between the groups, or null when
     * the fast group is not clearly faster (at least [MIN_CONTRAST] times) or is too small or too large a part of the run.
     */
    private fun otsu(speeds: List<Double>): Double? {
        if (speeds.size < MIN_BINS / 2) return null
        val sorted = speeds.sorted()
        val prefix = DoubleArray(sorted.size + 1)
        for (i in sorted.indices) prefix[i + 1] = prefix[i] + sorted[i]
        var bestScore = -1.0
        var bestCut = -1
        for (cut in 1 until sorted.size) {
            if (sorted[cut] == sorted[cut - 1]) continue
            val w0 = cut.toDouble()
            val w1 = (sorted.size - cut).toDouble()
            val m0 = prefix[cut] / w0
            val m1 = (prefix[sorted.size] - prefix[cut]) / w1
            val score = w0 * w1 * (m0 - m1) * (m0 - m1)
            if (score > bestScore) {
                bestScore = score
                bestCut = cut
            }
        }
        if (bestCut < 0) return null
        val slowMean = prefix[bestCut] / bestCut
        val fastMean = (prefix[sorted.size] - prefix[bestCut]) / (sorted.size - bestCut)
        val share = (sorted.size - bestCut).toDouble() / sorted.size
        if (slowMean <= 0 || fastMean / slowMean < MIN_CONTRAST) return null
        if (share < MIN_FAST_SHARE || share > MAX_FAST_SHARE) return null
        return (sorted[bestCut - 1] + sorted[bestCut]) / 2
    }
}
