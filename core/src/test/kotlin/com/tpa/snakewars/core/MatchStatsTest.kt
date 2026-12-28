package com.tpa.snakewars.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MatchStatsTest {
    private fun stats(change: PlayerStats.() -> Unit) = PlayerStats().apply { drawn = 100f; change() }

    @Test
    fun everyoneGetsATitleOfTheirOwn() {
        val titles = awardTitles(
            mapOf(
                1 to stats { trapped = 4; gaps = 9 },
                2 to stats { gaps = 3 },
                3 to stats { walls = 5; otherLines = 1 },
                4 to stats { ownLine = 2 },
                5 to stats { otherLines = 6 },
            ),
        )
        assertEquals(
            mapOf(1 to Title.TRAPPER, 2 to Title.THREADER, 3 to Title.MAGNET, 4 to Title.KNOT, 5 to Title.MOTH),
            titles,
        )
    }

    @Test
    fun winningRoundsMakesASurvivor() {
        val titles = awardTitles(mapOf(1 to stats { roundsWon = 3 }, 2 to stats { roundsWon = 1; trapped = 1 }, 3 to stats { roundsWon = 1 }))
        assertEquals(mapOf(1 to Title.SURVIVOR, 2 to Title.TRAPPER, 3 to Title.HAULER), titles)
    }

    @Test
    fun oneAccidentIsNotEnoughForAnEmbarrassingTitle() {
        val titles = awardTitles(mapOf(1 to stats { walls = 1; ownLine = 1; otherLines = 1; firstOut = 1 }))
        assertEquals(mapOf(1 to Title.HAULER), titles)
    }

    @Test
    fun whoeverIsLeftIsKnownForTheirLine() {
        assertEquals(mapOf(1 to Title.HAULER, 2 to Title.HAULER), awardTitles(mapOf(1 to stats {}, 2 to stats {})))
    }
}
