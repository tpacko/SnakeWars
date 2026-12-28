package com.tpa.snakewars.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

private const val EAST = 0f
private const val SOUTH = (PI / 2).toFloat()
private const val WEST = PI.toFloat()

class RoundTest {
    private val noGaps = { Float.MAX_VALUE }

    /** Steps until someone crashes, and returns who. */
    private fun Round.runUntilCrash(maxTicks: Int = 2000): List<Int> {
        repeat(maxTicks) {
            val crashed = step()
            if (crashed.isNotEmpty()) return crashed.map { it.id }
        }
        return emptyList()
    }

    private operator fun Round.get(id: Int) = snakes.first { it.id == id }

    @Test
    fun snakeMovesStraightAheadOnItsOwn() {
        val round = Round(listOf(Start(1, 400f, 450f, EAST)), solidLength = noGaps)
        repeat(60) { round.step() }
        assertEquals(550f, round[1].x, 0.5f)
        assertEquals(450f, round[1].y, 0.5f)
    }

    @Test
    fun steeringRightTurnsClockwiseOnScreen() {
        val round = Round(listOf(Start(1, 400f, 450f, EAST)), solidLength = noGaps)
        round.steer(1, 1)
        repeat(20) { round.step() }
        assertTrue("y points down, so turning right from east increases y", round[1].y > 455f)
    }

    @Test
    fun steeringLeftTurnsCounterClockwiseOnScreen() {
        val round = Round(listOf(Start(1, 400f, 450f, EAST)), solidLength = noGaps)
        round.steer(1, -1)
        repeat(20) { round.step() }
        assertTrue(round[1].y < 445f)
    }

    @Test
    fun hittingAWallCrashes() {
        val round = Round(listOf(Start(1, 1500f, 450f, EAST), Start(2, 400f, 100f, EAST)), solidLength = noGaps)
        assertEquals(listOf(1), round.runUntilCrash())
        assertFalse(round[1].alive)
        assertTrue(round[2].alive)
        assertEquals("stops at the wall, not beyond it", 1595f, round[1].x, 3f)
    }

    @Test
    fun hittingAnotherTrailCrashes() {
        // 1 draws a horizontal line, 2 comes down onto it well behind 1's head.
        val round = Round(listOf(Start(1, 300f, 450f, EAST), Start(2, 500f, 100f, SOUTH)), solidLength = noGaps)
        assertEquals(listOf(2), round.runUntilCrash())
        assertEquals(450f, round[2].y, 12f)
    }

    @Test
    fun aFullCircleCrashesIntoItsOwnTrail() {
        val round = Round(listOf(Start(1, 800f, 450f, EAST), Start(2, 100f, 100f, EAST)), solidLength = noGaps)
        round.steer(1, 1)
        var ticks = 0
        while (ticks < 1000 && round.step().isEmpty()) ticks++
        assertFalse(round[1].alive)
        val fullCircle = 2 * PI / Rules.TURN
        assertTrue("crashed after $ticks ticks, a full circle is $fullCircle", ticks > fullCircle * 0.9)
    }

    @Test
    fun headOnCollisionCrashesBoth() {
        val round = Round(listOf(Start(1, 600f, 450f, EAST), Start(2, 1000f, 450f, WEST)), solidLength = noGaps)
        assertEquals(setOf(1, 2), round.runUntilCrash().toSet())
    }

    @Test
    fun aSnakeCanSlipThroughAGap() {
        // 1 leaves its first gap after 100 units, centred on x = 424.
        val gapCentre = 300f + 100f + Rules.GAP_LENGTH / 2
        val lengths = ArrayDeque(listOf(100f, Float.MAX_VALUE))
        val round = Round(
            listOf(Start(1, 300f, 450f, EAST), Start(2, gapCentre, 100f, SOUTH)),
        ) { lengths.removeFirstOrNull() ?: Float.MAX_VALUE }
        // Snake 2 asked for its length second and got no gaps.
        repeat(160) { assertEquals(emptyList<Crash>(), round.step()) }
        assertEquals("came out on the other side", 500f, round[2].y, 1f)
    }

    @Test
    fun trailIsSolidOnBothSidesOfAGap() {
        for (offset in listOf(-Rules.GAP_LENGTH, Rules.GAP_LENGTH)) {
            val x = 300f + 100f + Rules.GAP_LENGTH / 2 + offset
            val lengths = ArrayDeque(listOf(100f, Float.MAX_VALUE))
            val round = Round(
                listOf(Start(1, 300f, 450f, EAST), Start(2, x, 100f, SOUTH)),
            ) { lengths.removeFirstOrNull() ?: Float.MAX_VALUE }
            assertEquals("offset $offset", listOf(2), round.runUntilCrash())
        }
    }

    @Test
    fun penIsUpOnlyInsideAGap() {
        val lengths = ArrayDeque(listOf(100f))
        val round = Round(listOf(Start(1, 300f, 450f, EAST))) { lengths.removeFirstOrNull() ?: Float.MAX_VALUE }
        val penByX = buildMap { repeat(100) { round.step(); put(round[1].x, round[1].pen) } }
        val up = penByX.filterValues { !it }.keys
        assertEquals(400f, up.min(), 6f)
        assertEquals(400f + Rules.GAP_LENGTH, up.max(), 6f)
    }

    @Test
    fun aCrashedSnakeStopsButItsTrailStays() {
        val round = Round(
            listOf(Start(1, 1400f, 450f, EAST), Start(2, 1500f, 100f, SOUTH), Start(3, 100f, 800f, EAST)),
            solidLength = noGaps,
        )
        assertEquals(listOf(1), round.runUntilCrash())
        val stoppedAt = round[1].x
        assertEquals("2 hits the trail left by dead 1", listOf(2), round.runUntilCrash())
        assertEquals(stoppedAt, round[1].x, 0f)
    }

    @Test
    fun aKilledSnakeCrashesOnTheNextStep() {
        val round = Round(listOf(Start(1, 400f, 450f, EAST), Start(2, 400f, 100f, EAST)), solidLength = noGaps)
        round.kill(1)
        assertEquals(listOf(1), round.step().map { it.id })
        assertEquals(emptyList<Crash>(), round.step())
    }

    @Test
    fun roundIsOverWhenOneSnakeIsLeft() {
        val round = Round(listOf(Start(1, 400f, 450f, EAST), Start(2, 400f, 100f, EAST)), solidLength = noGaps)
        assertFalse(round.isOver)
        round.kill(1)
        round.step()
        assertTrue(round.isOver)
    }

    @Test
    fun aSoloRoundIsOverOnlyWhenThatSnakeCrashes() {
        val round = Round(listOf(Start(1, 400f, 450f, EAST)), solidLength = noGaps)
        round.step()
        assertFalse(round.isOver)
        round.kill(1)
        round.step()
        assertTrue(round.isOver)
    }

    @Test
    fun defaultTrailsHaveGaps() {
        val round = Round(listOf(Start(1, 100f, 450f, EAST)))
        var gapTicks = 0
        repeat(550) { round.step(); if (!round[1].pen) gapTicks++ }
        assertTrue("gap ticks: $gapTicks", gapTicks in 15..110)
    }

    @Test
    fun startsAreApartAndNotFacingANearbyWall() {
        repeat(500) { seed ->
            val starts = randomStarts(listOf(1, 2, 3, 4, 5), Random(seed))
            assertEquals(listOf(1, 2, 3, 4, 5), starts.map { it.id })
            for (s in starts) {
                val aheadX = s.x + 250 * cos(s.angle)
                val aheadY = s.y + 250 * sin(s.angle)
                assertTrue("seed $seed: $s faces a wall", aheadX in 0f..Rules.ARENA_WIDTH && aheadY in 0f..Rules.ARENA_HEIGHT)
                for (o in starts) if (o.id != s.id) {
                    assertTrue("seed $seed: $s too close to $o", hypot(s.x - o.x, s.y - o.y) >= 180f)
                }
            }
        }
    }

    private fun Round.firstCrash(maxTicks: Int = 2000): List<Crash> {
        repeat(maxTicks) { step().ifEmpty { null }?.let { return it } }
        return emptyList()
    }

    @Test
    fun aCrashIntoTheWallSaysSo() {
        val round = Round(listOf(Start(1, 1500f, 450f, EAST), Start(2, 200f, 100f, EAST)), solidLength = noGaps)
        assertEquals(listOf(Crash(1, CrashCause.WALL)), round.firstCrash())
    }

    @Test
    fun aCrashIntoALineSaysWhoseLineItWas() {
        val round = Round(
            listOf(Start(1, 600f, 450f, EAST), Start(2, 700f, 300f, SOUTH), Start(3, 100f, 800f, EAST)),
            solidLength = noGaps,
        )
        assertEquals(listOf(Crash(2, CrashCause.LINE, by = 1)), round.firstCrash())
    }

    @Test
    fun aCrashIntoYourOwnLineSaysSo() {
        val round = Round(listOf(Start(1, 800f, 450f, EAST)), solidLength = noGaps)
        round.steer(1, 1)
        assertEquals(listOf(Crash(1, CrashCause.OWN_LINE)), round.firstCrash())
    }

    @Test
    fun aHeadOnCrashNamesTheOther() {
        val round = Round(listOf(Start(1, 600f, 450f, EAST), Start(2, 1000f, 450f, WEST)), solidLength = noGaps)
        assertEquals(setOf(Crash(1, CrashCause.HEAD, by = 2), Crash(2, CrashCause.HEAD, by = 1)), round.firstCrash().toSet())
    }

    @Test
    fun aKilledSnakeIsReportedAsGone() {
        val round = Round(listOf(Start(1, 400f, 450f, EAST), Start(2, 400f, 100f, EAST)), solidLength = noGaps)
        round.kill(1)
        assertEquals(listOf(Crash(1, CrashCause.LEFT)), round.step())
    }

    @Test
    fun slippingThroughAGapCountsOnceForWhoeverDidIt() {
        val gapCentre = 300f + 100f + Rules.GAP_LENGTH / 2
        val lengths = ArrayDeque(listOf(100f, Float.MAX_VALUE))
        val round = Round(
            listOf(Start(1, 300f, 450f, EAST), Start(2, gapCentre, 100f, SOUTH)),
        ) { lengths.removeFirstOrNull() ?: Float.MAX_VALUE }
        repeat(160) { round.step() }
        assertEquals("leaving a gap isn't slipping through one", 0, round[1].gaps)
        assertEquals(1, round[2].gaps)
    }

    @Test
    fun travelledIsTheLengthOfTheLine() {
        val round = Round(listOf(Start(1, 400f, 450f, EAST)), solidLength = noGaps)
        repeat(60) { round.step() }
        assertEquals(150f, round[1].travelled, 0.5f)
    }

    @Test
    fun fasterRoundsCoverMoreGround() {
        val distances = Speed.entries.map { speed ->
            val round = Round(listOf(Start(1, 400f, 450f, EAST)), speed, solidLength = noGaps)
            repeat(60) { round.step() }
            round[1].x - 400f
        }
        assertEquals(listOf(112.5f, 150f, 202.5f), distances.map { (it * 10).toInt() / 10f })
    }

    @Test
    fun theTurningCircleIsTheSameAtEverySpeed() {
        for (speed in Speed.entries) {
            val round = Round(listOf(Start(1, 800f, 450f, EAST)), speed, solidLength = noGaps)
            round.steer(1, 1)
            var lowest = 0f
            while (round.step().isEmpty()) lowest = maxOf(lowest, round[1].y)
            assertEquals("$speed", 2 * 55.6f, lowest - 450f, 3f)
            assertTrue("$speed: went almost all the way round", round[1].travelled > 2 * PI * 55.6 * 0.9)
        }
    }

    @Test
    fun noSpeedIsFastEnoughToJumpOverALine() {
        for (speed in Speed.entries) for (offset in 0..9) {
            val round = Round(
                listOf(Start(1, 500f, 450f, EAST), Start(2, 560f, 300f + offset * 0.4f, SOUTH), Start(3, 100f, 800f, EAST)),
                speed,
                solidLength = noGaps,
            )
            assertEquals("$speed, offset $offset", listOf(Crash(2, CrashCause.LINE, by = 1)), round.firstCrash())
        }
    }
}
