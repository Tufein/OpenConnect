package nl.tufein.openconnect.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the app-owned baseline profile from a cold start of the real app (v2.2.0, A9).
 *
 * `includeInStartupProfile = true` puts the first frame's code in the startup part of the profile, so the DEX layout
 * is arranged for it too. Only the start belongs here: a journey that is not needed before the first frame would take
 * room in the startup profile that could slow the start.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun startup() = baselineProfileRule.collect(
        packageName = "nl.tufein.openconnect",
        includeInStartupProfile = true,
    ) {
        startActivityAndWait()
    }
}
