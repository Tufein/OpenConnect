// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.core

import kotlin.random.Random

/**
 * v1.48.0 (A7): the fuzz tests' seeds and sizes.
 *
 * On every ordinary run (a pull request, a release, your own machine) nothing changes: each fuzz test keeps its fixed
 * seed and its size, so a failure repeats. The nightly workflow passes a new **night seed** and a larger **scale**
 * (`-Popenconnect.fuzz.seed=… -Popenconnect.fuzz.scale=…`, handed on by `core/build.gradle.kts`); every test then mixes
 * its own fixed seed with the night seed and tries more cases, so each night looks somewhere new. A failure message names
 * the night seed, and the same command with that seed repeats it exactly.
 */
object FuzzRun {
    /** The night seed, or null on an ordinary run. */
    val nightSeed: Long? = System.getProperty("openconnect.fuzz.seed")?.trim()?.toLongOrNull()

    /** How many times more cases than usual; 1 on an ordinary run, at most 50 so a night stays under an hour. */
    val scale: Int = System.getProperty("openconnect.fuzz.scale")?.trim()?.toIntOrNull()?.coerceIn(1, 50) ?: 1

    /** The random source for a test whose own fixed seed is [fixed]. */
    fun random(fixed: Long): Random = Random(mix(fixed, nightSeed))

    fun random(fixed: Int): Random = random(fixed.toLong())

    /** [n] cases, times the scale. */
    fun count(n: Int): Int = n * scale

    /** For a failure message: how to repeat this run. */
    fun describe(): String = nightSeed?.let { "night seed $it, scale $scale: repeat with -Popenconnect.fuzz.seed=$it -Popenconnect.fuzz.scale=$scale" }
        ?: "fixed seeds"

    /** The fixed seed alone without a night seed, else both mixed (SplitMix64's finaliser, so nearby seeds differ a lot). */
    internal fun mix(fixed: Long, night: Long?): Long {
        if (night == null) return fixed
        var z = fixed xor (night * -0x61c8864680b583ebL)
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
}
