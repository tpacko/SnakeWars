package com.tpa.snakewars.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.random.Random

private const val EAST = 0f
private const val SOUTH = (PI / 2).toFloat()

class PowerUpTest {
    private val noGaps = { Float.MAX_VALUE }

    private fun round(vararg starts: Start, speed: Speed = Speed.NORMAL) = Round(starts.toList(), speed, solidLength = noGaps)
    private operator fun Round.get(id: Int) = snakes.first { it.id == id }
    private fun Round.run(ticks: Int) = List(ticks) { step() }.flatten()
    private fun Round.give(id: Int, kind: PowerUp) = give(this[id], kind)

    /** Two snakes on lanes of their own, with plenty of room. */
    private fun apart() = round(Start(1, 200f, 200f, EAST), Start(2, 200f, 700f, EAST))

    // ---- picking up

    @Test
    fun aSnakePicksUpWhatItTouches() {
        val round = apart()
        round.drop(PowerUp.THIN, 300f, 200f + Rules.ITEM_RADIUS)
        round.run(20)
        assertEquals("not there yet", 1, round.items.size)
        val picks = List(40) { round.step(); round.picks }.flatten()
        assertEquals(listOf(1 to PowerUp.THIN), picks.map { it.by to it.item.kind })
        assertEquals(emptyList<Item>(), round.items)
    }

    @Test
    fun aSnakeLeavesAloneWhatItPassesBy() {
        val round = apart()
        round.drop(PowerUp.THIN, 300f, 200f + Rules.ITEM_RADIUS + Rules.RADIUS + 2f)
        round.run(100)
        assertEquals(1, round.items.size)
    }

    @Test
    fun someAreForWhoeverGetsThemAndSomeForEveryoneElse() {
        for (kind in PowerUp.entries) {
            val round = round(Start(1, 200f, 200f, EAST), Start(2, 200f, 500f, EAST), Start(3, 200f, 800f, EAST))
            round.drop(kind, 240f, 200f)
            round.run(10)
            val affected = round.snakes.filter { kind in it.effects }.map { it.id }
            assertEquals(kind.name, if (kind.forOthers) listOf(2, 3) else listOf(1), affected)
        }
    }

    @Test
    fun theNearerOfTwoSnakesGetsIt() {
        val round = round(Start(1, 200f, 200f, EAST), Start(2, 200f, 240f, EAST))
        round.drop(PowerUp.THIN, 300f, 225f)
        round.run(60)
        assertEquals(listOf(false, true), listOf(1, 2).map { PowerUp.THIN in round[it].effects })
    }

    @Test
    fun effectsWearOffAndGettingTheSameAgainStartsThemOver() {
        val round = apart()
        round.give(1, PowerUp.FAST)
        round.run(PowerUp.FAST.ticks - 10)
        round.give(1, PowerUp.FAST)
        round.run(PowerUp.FAST.ticks - 1)
        assertTrue(PowerUp.FAST in round[1].effects)
        round.run(1)
        assertFalse(PowerUp.FAST in round[1].effects)
    }

    // ---- width

    @Test
    fun thinAndThickChangeTheLineForAWhile() {
        val round = apart()
        round.give(1, PowerUp.THIN)
        round.give(2, PowerUp.THICK)
        round.run(60)
        assertEquals(Rules.RADIUS * Rules.THIN, round[1].radius, 0f)
        assertEquals(Rules.RADIUS * Rules.THICK, round[2].radius, 0f)
        assertEquals("the line remembers", Rules.RADIUS * Rules.THICK, round[2].path.last().radius, 0f)
        assertEquals("what was drawn before stays", Rules.RADIUS, round[2].path.first().radius, 0f)
        round.run(PowerUp.THIN.ticks)
        assertEquals(listOf(Rules.RADIUS, Rules.RADIUS), round.snakes.map { it.radius })
    }

    @Test
    fun aLineGrowsLittleByLittle() {
        val round = apart()
        round.give(1, PowerUp.THICK)
        val radii = List(60) { round.step(); round[1].radius }
        assertTrue(radii.zipWithNext().all { (a, b) -> b - a <= Rules.WIDTH_CHANGE + 0.001f })
    }

    /** How far snake 2 is from the line of 1 when it runs into it. */
    private fun distanceAtCrash(first: PowerUp?, second: PowerUp?): Float {
        val round = round(Start(1, 300f, 450f, EAST), Start(2, 500f, 100f, SOUTH))
        first?.let { round.give(1, it) }
        second?.let { round.give(2, it) }
        assertEquals(listOf(Crash(2, CrashCause.LINE, 1)), round.run(200))
        return 450f - round[2].y
    }

    @Test
    fun theThickerTheLinesTheSoonerTheyTouch() {
        fun check(first: PowerUp?, second: PowerUp?, radii: Float) {
            val touching = radii * Rules.RADIUS * 0.9f
            val distance = distanceAtCrash(first, second)
            assertTrue("$first, $second: $distance, expected $touching", distance in touching - Rules.STEP..touching)
        }
        check(null, null, 2f)
        check(PowerUp.THICK, null, 1 + Rules.THICK)
        check(null, PowerUp.THICK, 1 + Rules.THICK)
        check(PowerUp.THIN, null, 1 + Rules.THIN)
        check(PowerUp.THIN, PowerUp.THIN, 2 * Rules.THIN)
        check(PowerUp.THICK, PowerUp.THICK, 2 * Rules.THICK)
    }

    @Test
    fun aThickSnakeCanStillTurnWithoutHittingItself() {
        val round = apart()
        round.give(1, PowerUp.THICK)
        round.run(60)
        round.steer(1, 1)
        assertEquals(emptyList<Crash>(), round.run((1.7 * PI / Rules.TURN).toInt()))
    }

    // ---- speed

    @Test
    fun fasterAndSlowerChangeThePace() {
        fun covered(vararg kinds: PowerUp): Float {
            val round = apart()
            for (kind in kinds) round.give(1, kind)
            round.run(100)
            return round[1].x - 200f
        }
        val normal = covered()
        assertEquals(normal * Rules.FASTER, covered(PowerUp.FAST), 1f)
        assertEquals(normal * Rules.FASTER, covered(PowerUp.FAST_OTHERS), 1f)
        assertEquals(normal * Rules.SLOWER, covered(PowerUp.SLOW), 1f)
        assertEquals("two don't add up", normal * Rules.FASTER, covered(PowerUp.FAST, PowerUp.FAST_OTHERS), 1f)
        assertEquals(normal * Rules.FASTER * Rules.SLOWER, covered(PowerUp.FAST, PowerUp.SLOW_OTHERS), 1f)
    }

    @Test
    fun theTurningCircleStaysTheSame() {
        fun circle(kind: PowerUp?): Float {
            val round = round(Start(1, 800f, 300f, EAST), Start(2, 100f, 800f, EAST))
            kind?.let { round.give(1, it) }
            round.steer(1, 1)
            var lowest = 0f
            repeat(260) { round.step(); lowest = maxOf(lowest, round[1].y) }
            return lowest - 300f
        }
        assertEquals(circle(null), circle(PowerUp.FAST), 3f)
        assertEquals(circle(null), circle(PowerUp.SLOW), 3f)
    }

    @Test
    fun evenTheFastestSnakeCantJumpOverAThinLine() {
        for (offset in 0..20) {
            val round = round(Start(1, 300f, 450f, EAST), Start(2, 500f + offset / 4f, 100f + offset / 3f, SOUTH), speed = Speed.FAST)
            for (kind in listOf(PowerUp.THIN, PowerUp.FAST)) for (id in 1..2) round.give(id, kind)
            assertEquals("offset $offset", listOf(Crash(2, CrashCause.LINE, 1)), round.run(120))
        }
    }

    // ---- reversed

    @Test
    fun reversedControlsTurnTheOtherWay() {
        val round = apart()
        round.steer(1, 1)
        round.give(1, PowerUp.REVERSED)
        round.run(20)
        assertTrue("right is left now", round[1].y < 195f)
    }

    // ---- walls

    @Test
    fun aSnakeCanGoThroughWallsAndComesOutAcross() {
        val round = round(Start(1, 1500f, 450f, EAST), Start(2, 800f, 100f, EAST))
        round.give(1, PowerUp.WALLS)
        assertEquals(emptyList<Crash>(), round.run(100))
        assertEquals("1500 + 250, less the width of the board", 150f, round[1].x, 1f)
        assertEquals(450f, round[1].y, 0.01f)

        val down = round(Start(1, 800f, 50f, 3 * SOUTH), Start(2, 100f, 100f, EAST))
        down.give(1, PowerUp.WALLS)
        assertEquals(emptyList<Crash>(), down.run(100))
        assertEquals(700f, down[1].y, 1f)
    }

    @Test
    fun linesOnTheOtherSideStillCount() {
        val round = round(Start(1, 1500f, 450f, EAST), Start(2, 60f, 350f, SOUTH))
        round.give(1, PowerUp.WALLS)
        assertEquals(listOf(Crash(1, CrashCause.LINE, 2)), round.run(100))
    }

    @Test
    fun wallsAreSolidAgainAfterwardsButNeverCloseOnASnakeInside() {
        val round = round(Start(1, 1500f, 450f, EAST), Start(2, 100f, 100f, EAST))
        round.give(1, PowerUp.WALLS)
        round[1].effects[PowerUp.WALLS] = 40 // Runs out right inside the wall.
        assertEquals(emptyList<Crash>(), round.run(60))
        assertEquals(50f, round[1].x, 1f)
        assertFalse(PowerUp.WALLS in round[1].effects)
        round.steer(1, 1)
        round.run(70)
        round.steer(1, 0)
        assertEquals(listOf(CrashCause.WALL), round.run(100).map { it.cause })
    }

    // ---- where they come from

    private fun sample(snakes: Int, seconds: Int): List<Round> = List(60) { seed ->
        Round(List(snakes) { Start(it + 1, 300f, 150f + 150f * it, EAST) }, powerUps = true, random = Random(seed), solidLength = noGaps).also { round ->
            repeat(seconds * Rules.TICKS_PER_SECOND) { round.step() }
        }
    }

    @Test
    fun theyOnlyAppearWhenAskedFor() {
        val round = apart()
        round.run(400)
        assertEquals(emptyList<Item>(), round.items)
    }

    @Test
    fun theyAppearOneByOneWithinReach() {
        val rounds = sample(snakes = 4, seconds = 8)
        assertTrue("there is always something by then", rounds.all { it.items.isNotEmpty() || it.snakes.any { snake -> snake.effects.isNotEmpty() } })
        for (item in rounds.flatMap { it.items }) {
            assertTrue(item.x in 80f..Rules.ARENA_WIDTH - 80f && item.y in 80f..Rules.ARENA_HEIGHT - 80f)
        }
        assertEquals("every kind turns up", PowerUp.entries.toSet(), rounds.flatMap { it.items }.map { it.kind }.toSet())
    }

    @Test
    fun theyNeverAppearInFrontOfSomeoneOrOnALine() {
        repeat(60) { seed ->
            val round = Round(List(4) { Start(it + 1, 200f, 150f + 200f * it, EAST) }, powerUps = true, random = Random(seed), solidLength = noGaps)
            var known = emptyList<Item>()
            repeat(500) {
                round.step()
                for (item in round.items - known.toSet()) {
                    assertTrue(round.snakes.all { hypot(it.x - item.x, it.y - item.y) > 150f })
                    assertTrue(round.snakes.all { snake -> snake.path.all { hypot(it.x - item.x, it.y - item.y) > Rules.ITEM_RADIUS } })
                    assertTrue(known.all { hypot(it.x - item.x, it.y - item.y) > 2 * Rules.ITEM_RADIUS })
                }
                known = round.items
            }
        }
    }

    @Test
    fun thereAreNeverTooManyAtOnce() {
        val round = Round(listOf(Start(1, 100f, 100f, EAST), Start(2, 100f, 800f, EAST)), powerUps = true, random = Random(1), solidLength = noGaps)
        repeat(60 * Rules.TICKS_PER_SECOND) {
            round.step()
            assertTrue(round.items.size <= Rules.MAX_ITEMS)
        }
    }

    @Test
    fun aloneThereIsNobodyElseToChange() {
        val kinds = sample(snakes = 1, seconds = 8).flatMap { it.items }.map { it.kind }.toSet()
        assertEquals(PowerUp.entries.filterNot { it.forOthers }.toSet(), kinds)
    }
}
