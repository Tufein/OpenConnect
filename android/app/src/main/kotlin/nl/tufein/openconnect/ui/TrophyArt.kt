// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import nl.tufein.openconnect.core.TrophyKey
import kotlin.math.hypot

/**
 * The pixel badges of the trophy cabinet (v1.18.0, roadmap G1): every trophy is a 16 by 16 coin with a small picture
 * of its own on it, drawn from text like the icons in [PixelIcons], so the APK does not grow by a single image.
 *
 * The coin is the same for every trophy and is worked out from a circle; only the picture in the middle is written out
 * by hand, per trophy, in at most 12 by 10 squares. Letters in a picture: `g` is the ink, `w` a light spot, `.` is empty.
 * In the finished 16 by 16 grid [badge] returns, `#` is the rim, `l` and `d` the light and the dark half of the bevel and
 * `o` the face of the coin. All our own design, no copy of any existing game.
 */
object TrophyArt {
    const val SIZE = 16

    /** The rim and bevel of the coin as 16 rows of 16 characters. */
    val frame: List<String> = List(SIZE) { y ->
        buildString {
            for (x in 0 until SIZE) {
                val r = hypot(x + 0.5 - SIZE / 2.0, y + 0.5 - SIZE / 2.0)
                append(
                    when {
                        r > SIZE / 2.0 -> '.'
                        r > 7.3 -> '#'
                        r > 6.5 -> if (x + y < SIZE - 1) 'l' else 'd'
                        else -> 'o'
                    },
                )
            }
        }
    }

    /** The picture of one trophy, as written by hand: rows of `g`, `w` and `.`, at most 12 wide and 10 tall. */
    fun glyph(key: TrophyKey): List<String> = when (key) {
        TrophyKey.FIRST_ACTIVITY -> listOf(
            "....gg....",
            "....gg....",
            "...gggg...",
            "gggggggggg",
            ".gggggggg.",
            "..gggggg..",
            "..gggggg..",
            ".ggg..ggg.",
            ".gg....gg.",
        )
        TrophyKey.RUN_5K -> listOf(
            "ggg.g.g",
            "g...g.g",
            "ggg.gg.",
            "..g.g.g",
            "ggg.g.g",
        )
        TrophyKey.RUN_10K -> listOf(
            ".g..ggg.g.g",
            "gg..g.g.g.g",
            ".g..g.g.gg.",
            ".g..g.g.g.g",
            "ggg.ggg.g.g",
        )
        TrophyKey.RUN_HALF -> listOf(
            "ggg..g..g.g",
            "..g.gg..g.g",
            "ggg..g..gg.",
            "g....g..g.g",
            "ggg.ggg.g.g",
        )
        TrophyKey.RIDE_50K -> listOf(
            "...gggg...",
            ".gg.gg.gg.",
            ".g..gg..g.",
            "g...gg...g",
            "gggggggggg",
            "gggggggggg",
            "g...gg...g",
            ".g..gg..g.",
            ".gg.gg.gg.",
            "...gggg...",
        )
        TrophyKey.DISTANCE_100 -> listOf(
            ".g..ggg.ggg",
            "gg..g.g.g.g",
            ".g..g.g.g.g",
            ".g..g.g.g.g",
            "ggg.ggg.ggg",
        )
        TrophyKey.DISTANCE_500 -> listOf(
            "ggg.ggg.ggg",
            "g...g.g.g.g",
            "ggg.g.g.g.g",
            "..g.g.g.g.g",
            "ggg.ggg.ggg",
        )
        TrophyKey.DISTANCE_1000 -> listOf(
            ".g..g.g",
            "gg..g.g",
            ".g..gg.",
            ".g..g.g",
            "ggg.g.g",
        )
        TrophyKey.CLIMB_EVEREST -> listOf(
            "...ww.....",
            "..gwwg....",
            "..gwwg.gg.",
            ".gggggggg.",
            "gggggggggg",
            "gggggggggg",
        )
        TrophyKey.STEP_STREAK_7 -> listOf(
            "...g....",
            "...gg...",
            "..ggg.g.",
            ".gggg.gg",
            ".ggggggg",
            "gggggggg",
            "gggggggg",
            ".gggggg.",
            "..gggg..",
        )
        TrophyKey.STEP_STREAK_30 -> listOf(
            "...g....",
            "...gg...",
            "..ggg.g.",
            ".gggg.gg",
            ".gggwggg",
            "gggwwwgg",
            "gggwwwgg",
            ".ggwwwg.",
            "..gggg..",
        )
        TrophyKey.STEPS_MILLION -> listOf(
            ".g..g.g",
            "gg..ggg",
            ".g..ggg",
            ".g..g.g",
            "ggg.g.g",
        )
        TrophyKey.SLEEP_STREAK_7 -> listOf(
            "..gggg....",
            ".ggg......",
            "ggg.......",
            "ggg.......",
            "ggg.......",
            "gggg......",
            ".gggggg...",
            "..gggggg..",
        )
        TrophyKey.VARIETY_3 -> listOf(
            "gggggggg",
            "g......g",
            "g.gg...g",
            "g.gg...g",
            "g...gg.g",
            "g...gg.g",
            "g......g",
            "gggggggg",
        )
        TrophyKey.WEEK_150 -> listOf(
            ".ggg..ggg.",
            "gggggggggg",
            "gggggggggg",
            "gggggggggg",
            ".gggggggg.",
            "..gggggg..",
            "...gggg...",
            "....gg....",
        )
        TrophyKey.EARLY_BIRD -> listOf(
            "....gg....",
            ".g..gg..g.",
            "..g....g..",
            "...gggg...",
            "..gggggg..",
            "gggggggggg",
        )
        TrophyKey.CONSISTENT_4 -> listOf(
            "..........",
            "........gg",
            ".......ggg",
            "......ggg.",
            "g....ggg..",
            "gg..ggg...",
            "ggggggg...",
            ".ggggg....",
            "..ggg.....",
            "...g......",
        )
    }

    /** The coin with the picture in the middle: [SIZE] rows of [SIZE] characters. */
    fun badge(key: TrophyKey): List<String> {
        val picture = glyph(key)
        val width = picture.maxOf { it.length }
        val left = (SIZE - width) / 2
        val top = (SIZE - picture.size) / 2
        return List(SIZE) { y ->
            buildString {
                for (x in 0 until SIZE) {
                    val c = picture.getOrNull(y - top)?.getOrNull(x - left)
                    append(if (c == 'g' || c == 'w') c else frame[y][x])
                }
            }
        }
    }
}

/**
 * One trophy as a pixel coin. Won, it is gold with a dark picture; not yet won, it is a dim outline of the same coin, so
 * the cabinet shows what is still to get. The picture says nothing a screen reader needs (the card next to it has the
 * title and the progress), so the coin has no description of its own.
 */
@Composable
fun TrophyBadge(key: TrophyKey, unlocked: Boolean, modifier: Modifier = Modifier, size: Dp = 56.dp) {
    val scheme = MaterialTheme.colorScheme
    val gold = scheme.secondary
    val ink = scheme.onSecondary
    val dim = scheme.outline
    val rows = TrophyArt.badge(key)
    val colors: (Char) -> Color? = if (unlocked) {
        { c ->
            when (c) {
                '#' -> ink
                'g' -> ink
                'o' -> gold
                'l' -> lerp(gold, Color.White, 0.45f)
                'd' -> lerp(gold, Color.Black, 0.3f)
                'w' -> lerp(gold, Color.White, 0.85f)
                else -> null
            }
        }
    } else {
        { c ->
            when (c) {
                '#' -> dim
                'g' -> dim.copy(alpha = 0.55f)
                'w' -> dim.copy(alpha = 0.8f)
                'o', 'l', 'd' -> dim.copy(alpha = 0.12f)
                else -> null
            }
        }
    }
    Canvas(modifier.size(size).testTag("trophy-badge-" + key.name + if (unlocked) "-won" else "-locked")) { drawPixels(rows, colors) }
}
