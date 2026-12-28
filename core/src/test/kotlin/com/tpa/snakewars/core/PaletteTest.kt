package com.tpa.snakewars.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteTest {
    @Test
    fun distanceFollowsWhatPeopleSee() {
        assertEquals(1f, Palette.distance("#000000", "#ffffff"), 0.001f)
        assertEquals(0f, Palette.distance("#4fb8ff", "#4fb8ff"), 0f)
        assertEquals(0.155f, Palette.distance("#ee4b42", "#f7911f"), 0.001f) // The same as in wheel.js.
    }

    @Test
    fun coloursGivenOutAreEasyToTellApart() {
        for (a in Palette.DEFAULTS) for (b in Palette.DEFAULTS) {
            if (a != b) assertTrue("$a and $b", Palette.distance(a, b) > 1.5f * Palette.MIN_DISTANCE)
        }
    }

    @Test
    fun thereAreMoreColoursThanTheOthersCanTake() {
        // One colour can be too close to two of them, but only just: see the test above.
        assertTrue(Palette.DEFAULTS.size >= 2 * (Rules.MAX_PLAYERS - 1))
        assertTrue(Palette.DEFAULTS.all(Palette::isColor))
        assertFalse(Palette.isColor("#4FB8FF"))
    }
}
