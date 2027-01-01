package com.tpa.snakewars.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.random.Random

private const val EAST = 0f
private const val SOUTH = (PI / 2).toFloat()

class PilotTest {
    private val noGaps = { Float.MAX_VALUE }

    private operator fun Round.get(id: Int) = snakes.first { it.id == id }

    /** Lets [pilots] steer the snakes with these ids until the round is over, and returns after how many ticks that was. */
    private fun Round.fly(pilots: Map<Int, Pilot>, maxTicks: Int): Int {
        for (tick in 1..maxTicks) {
            for (snake in snakes) if (snake.alive) pilots[snake.id]?.let { steer(snake.id, it.steer(this, snake)) }
            step()
            if (isOver) return tick
        }
        return maxTicks
    }

    /** Every level with a few different ways to be lucky. */
    private fun everyPilot(check: (String, Pilot) -> Unit) {
        for (level in BotLevel.entries) for (seed in 1..10) check("$level, seed $seed", Pilot(level, Random(seed)))
    }

    @Test
    fun turnsAwayFromAWall() = everyPilot { name, pilot ->
        val round = Round(listOf(Start(1, 1300f, 450f, EAST)), solidLength = noGaps)
        assertEquals(name, 200, round.fly(mapOf(1 to pilot), 200))
        assertTrue(name, round[1].alive)
    }

    @Test
    fun turnsAwayFromSomeoneElsesLine() = everyPilot { name, pilot ->
        // 2 comes down right in front of 1 and goes on to the wall at the bottom.
        val round = Round(listOf(Start(1, 300f, 450f, EAST), Start(2, 750f, 60f, SOUTH)), solidLength = noGaps)
        round.fly(mapOf(1 to pilot), 2000)
        assertTrue(name, round[1].alive)
    }

    @Test
    fun getsUsedToReversedControls() = everyPilot { name, pilot ->
        val round = Round(listOf(Start(1, 1000f, 450f, EAST)), solidLength = noGaps)
        round.give(round[1], PowerUp.REVERSED)
        round.fly(mapOf(1 to pilot), PowerUp.REVERSED.ticks)
        assertTrue(name, round[1].alive)
    }

    @Test
    fun copesWithSquareTurns() = everyPilot { name, pilot ->
        val round = Round(listOf(Start(1, 1000f, 450f, EAST)), solidLength = noGaps)
        round.give(round[1], PowerUp.SQUARE)
        round.fly(mapOf(1 to pilot), PowerUp.SQUARE.ticks)
        assertTrue(name, round[1].alive)
    }

    @Test
    fun goesForPowerUps() {
        val got = (1..20).count { seed ->
            val round = Round(listOf(Start(1, 400f, 450f, EAST)), solidLength = noGaps)
            round.drop(PowerUp.THIN, 620f, 500f)
            round.fly(mapOf(1 to Pilot(BotLevel.NORMAL, Random(seed))), 150)
            round.items.isEmpty()
        }
        assertTrue("got $got of 20", got >= 16)
    }

    @Test
    fun seesLessWhenTheLightsAreOut() {
        val round = Round(listOf(Start(1, 400f, 450f, EAST)))
        for (level in BotLevel.entries - BotLevel.EASY) {
            val pilot = Pilot(level, Random(1))
            round[1].effects.clear()
            assertEquals(level.sight, pilot.sight(round, round[1]))
            round.give(round[1], PowerUp.DARK)
            assertEquals("as far as a player sees", Rules.DARK_SIGHT / Rules.STEP, pilot.sight(round, round[1]).toFloat(), 1f)
        }
    }

    /** Where snake 1 is after it could go left into a dead end or right into the open. */
    private fun wayTaken(pilot: Pilot): Float {
        // 2 closes the strip along the wall at the bottom. When 1 gets there, both sides are free for as far as it looks.
        val round = Round(listOf(Start(1, 1350f, 60f, SOUTH), Start(2, 1350f, 500f, SOUTH)), solidLength = noGaps)
        repeat(260) {
            round.steer(1, pilot.steer(round, round[1]))
            round.step()
        }
        return round[1].x
    }

    @Test
    fun theBrutalOneStaysOutOfDeadEnds() {
        for (seed in 1..20) assertTrue("seed $seed", wayTaken(Pilot(BotLevel.BRUTAL, Random(seed))) < 1350)
    }

    @Test
    fun knowsNothingOfWhatIsFarAwayInTheDark() {
        fun path(level: BotLevel, seed: Int, vararg others: Start): List<Float> {
            val round = Round(listOf(Start(1, 200f, 450f, EAST), *others), solidLength = noGaps)
            val pilot = Pilot(level, Random(seed))
            return (1..200).flatMap {
                round.give(round[1], PowerUp.DARK)
                round.steer(1, pilot.steer(round, round[1]))
                round.step()
                listOf(round[1].x, round[1].y)
            }
        }
        for (level in BotLevel.entries) for (seed in 1..10) {
            assertEquals("$level, seed $seed", path(level, seed), path(level, seed, Start(2, 1100f, 60f, SOUTH), Start(3, 1590f, 300f, SOUTH)))
        }
    }

    @Test
    fun harderLevelsWinMoreOften() {
        fun wins(better: BotLevel, worse: BotLevel) = (1..100).count { seed ->
            val random = Random(seed)
            val round = Round(randomStarts(listOf(1, 2), random), powerUps = PowerUp.entries.toSet(), random = random)
            round.fly(mapOf(1 to Pilot(better, random), 2 to Pilot(worse, random)), 20_000)
            round[1].alive
        }
        val normal = wins(BotLevel.NORMAL, BotLevel.EASY)
        val hard = wins(BotLevel.HARD, BotLevel.NORMAL)
        val brutal = wins(BotLevel.BRUTAL, BotLevel.HARD)
        val all = "normal beats easy in $normal of 100, hard beats normal in $hard, brutal beats hard in $brutal"
        assertTrue(all, normal >= 60 && hard >= 60 && brutal >= 60)
    }

    @Test
    fun evenTheEasyOneIsNotOutAtOnce() {
        val times = (1..40).map { seed ->
            val random = Random(seed)
            Round(randomStarts(listOf(1), random), random = random).fly(mapOf(1 to Pilot(BotLevel.EASY, random)), 20_000)
        }.sorted()
        val seconds = times[20] / Rules.TICKS_PER_SECOND
        assertTrue("half of them last $seconds s", seconds >= 12)
    }
}
