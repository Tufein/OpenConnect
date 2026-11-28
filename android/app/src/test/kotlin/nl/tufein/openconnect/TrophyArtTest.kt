// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
package nl.tufein.openconnect

import nl.tufein.openconnect.core.TrophyKey
import nl.tufein.openconnect.ui.TrophyArt
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * The pixel coins of the trophy cabinet (v1.18.0, G1). The pictures are text, so the rules that keep them tidy are
 * checked as text: a picture for every trophy, a 16 by 16 grid, no picture touching the rim of the coin, and no two
 * trophies with the same picture.
 */
class TrophyArtTest {
    @Test
    fun theCoinFrameIsARoundRimWithABevelAndAFlatFace() {
        assertEquals(TrophyArt.SIZE, TrophyArt.frame.size)
        assertTrue(TrophyArt.frame.all { it.length == TrophyArt.SIZE })
        assertEquals(".....######.....", TrophyArt.frame.first())
        assertEquals(TrophyArt.frame.first(), TrophyArt.frame.last(), "top and bottom rim are alike")
        val rim = TrophyArt.frame.map { row -> row.map { it == '#' || it == '.' } }
        assertEquals(rim, rim.map { it.reversed() }, "the rim is left-right symmetric")
        assertEquals(rim, rim.reversed(), "the rim is top-bottom symmetric")
        val text = TrophyArt.frame.joinToString("")
        assertTrue('l' in text && 'd' in text && 'o' in text, "light bevel, dark bevel and face are all there")
    }

    @Test
    fun everyTrophyHasItsOwnPictureOnTheSameGrid() {
        val seen = HashMap<List<String>, TrophyKey>()
        for (key in TrophyKey.entries) {
            val picture = TrophyArt.glyph(key)
            assertTrue(picture.isNotEmpty() && picture.size <= 10, "$key: at most 10 rows, has ${picture.size}")
            assertTrue(picture.all { it.length in 1..12 }, "$key: at most 12 squares wide")
            assertTrue(picture.all { row -> row.all { it == 'g' || it == 'w' || it == '.' } }, "$key: only g, w and . in a picture")
            assertTrue(picture.any { 'g' in it }, "$key: a picture has ink")
            val other = seen.put(picture, key)
            assertEquals(null, other, "$key has the same picture as $other")

            val badge = TrophyArt.badge(key)
            assertEquals(TrophyArt.SIZE, badge.size, "$key: 16 rows")
            assertTrue(badge.all { it.length == TrophyArt.SIZE }, "$key: 16 columns")
            assertTrue(badge.all { row -> row.all { it in ".#lodgw" } }, "$key: only known letters")
        }
        assertEquals(TrophyKey.entries.size, seen.size)
    }

    @Test
    fun aPictureStaysOnTheFaceOfTheCoinAndNeverTouchesTheRim() {
        for (key in TrophyKey.entries) {
            val picture = TrophyArt.glyph(key)
            val left = (TrophyArt.SIZE - picture.maxOf { it.length }) / 2
            val top = (TrophyArt.SIZE - picture.size) / 2
            picture.forEachIndexed { y, row ->
                row.forEachIndexed { x, c ->
                    if (c != '.') {
                        val under = TrophyArt.frame[top + y][left + x]
                        assertEquals('o', under, "$key: the picture square at column ${left + x}, row ${top + y} sits on the rim or bevel")
                    }
                }
            }
        }
    }

    @Test
    fun theBadgeKeepsTheCoinWhereThePictureIsEmpty() {
        val badge = TrophyArt.badge(TrophyKey.FIRST_ACTIVITY)
        assertEquals(TrophyArt.frame.first(), badge.first(), "the rim is untouched")
        assertNotEquals(TrophyArt.frame, badge, "the picture is drawn into it")
        assertTrue(badge.any { 'g' in it })
    }
}
