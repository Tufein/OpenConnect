// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import nl.tufein.openconnect.core.watch.ble.FeatureState
import nl.tufein.openconnect.core.watch.ble.WatchFeature
import nl.tufein.openconnect.ui.OpenConnectTheme
import nl.tufein.openconnect.ui.WatchCheckBody
import nl.tufein.openconnect.watch.WatchCheck
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/**
 * v1.59.0: the body of the *Watch check* card on its own: one line per feature with a plain mark ([x] works, [~] asked,
 * [-] refused, [!] went wrong, [ ] not seen), the watch's own line, and buttons that wait until there is something to copy.
 * The card on the real Watch screen, fed by the trail, is in [WatchCheckScreenTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class WatchCheckBodyTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val at = 1_700_000_000_000L

    private fun show(report: WatchCheck.Report, onClear: () -> Unit = {}) {
        rule.setContent {
            OpenConnectTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) { WatchCheckBody(report, onClear) }
            }
        }
    }

    private fun line(tag: String) = rule.onNodeWithTag(tag).performScrollTo()

    /** A button keeps its tag on the outside and its click (and so whether it is enabled) on the one child inside. */
    private fun button(tag: String) = line(tag).onChild()

    @Test
    fun anEmptyCheckListsEveryFeatureAsNotSeenAndHasNothingToCopy() {
        show(WatchCheck.Report())
        line("watch-check-watch").assertTextEquals("No watch has introduced itself since the app started.")
        for (feature in WatchFeature.entries) {
            line("watch-check-${feature.key}")
                .assertTextContains("[ ] ", substring = true)
                .assertTextContains(": not seen yet", substring = true)
        }
        button("watch-check-copy").assertIsNotEnabled()
        button("watch-check-clear").assertIsNotEnabled()
    }

    @Test
    fun eachStateHasItsMarkAndWordsAndStartOverAsksTheScreen() {
        var cleared = 0
        show(
            WatchCheck.Report(
                watch = "fenix 8 Pro 006-B4536-00, software 21.19, protocol 112, recognised as fenix 8",
                features = mapOf(
                    WatchFeature.WEATHER to WatchCheck.Seen(FeatureState.WORKS, at),
                    WatchFeature.STEPS to WatchCheck.Seen(FeatureState.ASKED, at),
                    WatchFeature.FLOORS to WatchCheck.Seen(FeatureState.REFUSED, at),
                    WatchFeature.MUSIC to WatchCheck.Seen(FeatureState.PROBLEM, at),
                ),
            ),
            onClear = { cleared++ },
        )
        line("watch-check-watch").assertTextEquals("Watch: fenix 8 Pro 006-B4536-00, software 21.19, protocol 112, recognised as fenix 8")
        line("watch-check-weather").assertTextContains("[x] Weather: works (", substring = true)
        line("watch-check-live_steps").assertTextContains("[~] Live steps: asked, nothing came through yet (", substring = true)
        line("watch-check-live_floors").assertTextContains("[-] Live floors: the watch said no (", substring = true)
        line("watch-check-music").assertTextContains("[!] Music controls: went wrong (", substring = true)
        line("watch-check-calendar").assertTextEquals("[ ] Calendar: not seen yet")
        line("watch-check-files_to_watch").assertTextEquals("[ ] Routes and workouts over Bluetooth: not seen yet")
        button("watch-check-copy").assertIsEnabled()
        button("watch-check-clear").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(1, cleared)
    }
}
