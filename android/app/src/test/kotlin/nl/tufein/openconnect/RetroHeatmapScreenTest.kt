package nl.tufein.openconnect

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import nl.tufein.openconnect.core.HeatCell
import nl.tufein.openconnect.core.HeatGrid
import nl.tufein.openconnect.ui.HEAT_PLAIN_TAG
import nl.tufein.openconnect.ui.HEAT_RETRO_TAG
import nl.tufein.openconnect.ui.MapContent
import nl.tufein.openconnect.ui.MapState
import nl.tufein.openconnect.ui.OpenConnectTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** v1.27.0 (G7): the heatmap is drawn as chunky blocks in the Retro style and as before in the others. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-night-xxhdpi", application = OpenConnectApp::class)
class RetroHeatmapScreenTest {
    val rule = createComposeRule()

    @get:Rule
    val flakeRetry = RuleChain.outerRule(FlakeRegisterRule()).around(rule)

    private val grid = HeatGrid(
        cols = 12,
        rows = 8,
        cells = listOf(HeatCell(1, 1, 1), HeatCell(2, 1, 3), HeatCell(3, 2, 6), HeatCell(9, 6, 2)),
        maxCount = 6,
        routes = 6,
    )

    private fun show(style: String, state: MapState = MapState(loaded = true, grid = grid)) {
        rule.setContent {
            OpenConnectTheme(style = style) { MapContent(state, PaddingValues()) }
        }
    }

    private fun count(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test
    fun theRetroStyleDrawsBlocks() {
        show("retro")
        rule.onNodeWithText("Where you go").assertExists()
        assertEquals(1, count(HEAT_RETRO_TAG))
        assertEquals(0, count(HEAT_PLAIN_TAG))
    }

    @Test
    fun theDefaultStyleKeepsTheSquares() {
        show("editorial")
        assertEquals(0, count(HEAT_RETRO_TAG))
        assertEquals(1, count(HEAT_PLAIN_TAG))
    }

    @Test
    fun theCleanStyleKeepsTheSquaresToo() {
        show("clean")
        assertEquals(1, count(HEAT_PLAIN_TAG))
    }

    @Test
    fun withoutRoutesThereIsNoMapInAnyStyle() {
        show("retro", MapState(loaded = true, grid = null))
        assertEquals(0, count(HEAT_RETRO_TAG))
        assertEquals(0, count(HEAT_PLAIN_TAG))
    }
}
