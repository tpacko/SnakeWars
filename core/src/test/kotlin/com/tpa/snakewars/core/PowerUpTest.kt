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
private const val WEST = PI.toFloat()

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
        for (kind in PowerUp.entries - PowerUp.ERASER - PowerUp.MYSTERY) {
            val round = round(Start(1, 200f, 200f, EAST), Start(2, 200f, 500f, EAST), Start(3, 200f, 800f, EAST))
            round.drop(kind, 240f, 200f)
            round.run(10)
            val affected = round.snakes.filter { kind in it.effects }.map { it.id }
            assertEquals(kind.name, if (kind.target == Target.OTHERS) listOf(2, 3) else listOf(1), affected)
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

    // ---- ghost

    @Test
    fun aGhostGoesThroughLinesAndLeavesNone() {
        val round = round(Start(1, 300f, 450f, EAST), Start(2, 500f, 200f, SOUTH))
        round.give(2, PowerUp.GHOST)
        assertEquals(emptyList<Crash>(), round.run(200))
        assertTrue("past the line", round[2].y > 600f)
        assertEquals("where it was before that", 1, round[2].path.count { it.pen })
    }

    @Test
    fun aGhostGoesThroughHeadsToo() {
        val round = round(Start(1, 600f, 450f, EAST), Start(2, 1000f, 453f, WEST))
        round.give(1, PowerUp.GHOST)
        assertEquals(emptyList<Crash>(), round.run(100))
    }

    @Test
    fun aGhostStillHitsWalls() {
        val round = round(Start(1, 1500f, 450f, EAST), Start(2, 200f, 100f, EAST))
        round.give(1, PowerUp.GHOST)
        assertEquals(listOf(Crash(1, CrashCause.WALL)), round.run(100))
    }

    @Test
    fun linesNeverCloseOnAGhostInsideThem() {
        val round = round(Start(1, 300f, 450f, EAST), Start(2, 500f, 200f, SOUTH))
        round[2].effects[PowerUp.GHOST] = 100 // Runs out right on the line.
        assertEquals(emptyList<Crash>(), round.run(140))
        assertTrue("draws again", round[2].path.last().pen)
        assertFalse("but not before it was out", round[2].path.any { it.pen && it.y in 440f..458f })
    }

    @Test
    fun afterwardsAGhostCrashesLikeAnyoneElse() {
        val round = round(Start(1, 300f, 450f, EAST), Start(2, 500f, 100f, SOUTH))
        round[2].effects[PowerUp.GHOST] = 60
        assertEquals(listOf(Crash(2, CrashCause.LINE, 1)), round.run(200))
    }

    // ---- blaster

    @Test
    fun aBlasterShootsOneHoleIntoTheLineAhead() {
        val round = round(Start(1, 400f, 450f, EAST), Start(2, 500f, 200f, SOUTH), Start(3, 200f, 650f, EAST))
        round.give(2, PowerUp.BLASTER)
        val erasures = mutableListOf<Erasure>()
        val crashes = List(200) { round.step().also { erasures += round.erasures } }.flatten()
        assertEquals("the second line is still there", listOf(Crash(2, CrashCause.LINE, 3)), crashes)
        val hole = erasures.single()
        assertEquals(500f, hole.x, 1f)
        assertEquals(445f, hole.y, 10f)
        assertEquals(Rules.BLAST_RADIUS, hole.radius, 0f)
        assertFalse(PowerUp.BLASTER in round[2].effects)
        val gone = round[1].path.filter { !it.pen }.map { it.x }
        assertEquals("the hole is as wide as it says", 2 * Rules.BLAST_RADIUS, gone.max() - gone.min(), 8f)
    }

    @Test
    fun aBlasterWaitsUntilThereIsSomethingToShootAt() {
        val round = apart()
        round.give(1, PowerUp.BLASTER)
        round.steer(1, 1)
        round.run(40)
        round.steer(1, 0)
        assertTrue("not at its own tail", PowerUp.BLASTER in round[1].effects)
        round.run(100)
        assertTrue(PowerUp.BLASTER in round[1].effects)
    }

    // ---- square turns

    private fun Round.heading(id: Int) = Math.toDegrees(this[id].angle.toDouble()).let { ((it % 360) + 360) % 360 }

    @Test
    fun squareTurnsAreRightAngles() {
        val round = apart()
        round.give(1, PowerUp.SQUARE)
        round.steer(1, 1)
        round.step()
        assertEquals("at once", 90.0, round.heading(1), 0.1)
        round.run(20)
        assertEquals("and only once for now", 90.0, round.heading(1), 0.1)
        round.run((Rules.HELD_CORNER / Rules.STEP).toInt() - 15)
        assertEquals("again while the side is held", 180.0, round.heading(1), 0.1)
        round.steer(1, 0)
        round.run(20)
        round.steer(1, -1)
        round.step()
        assertEquals("the other way", 90.0, round.heading(1), 0.1)
    }

    @Test
    fun aTapBetweenTwoTicksIsNotLost() {
        val round = apart()
        round.give(1, PowerUp.SQUARE)
        round.steer(1, 1)
        round.steer(1, 0)
        round.run(60)
        assertEquals(90.0, round.heading(1), 0.1)
    }

    @Test
    fun twoQuickTapsLeaveRoomForTheLine() {
        val round = apart()
        round.give(1, PowerUp.SQUARE)
        repeat(2) {
            round.steer(1, 1)
            round.step()
            round.steer(1, 0)
            round.step()
        }
        assertEquals(emptyList<Crash>(), round.run(40))
        assertEquals(180.0, round.heading(1), 0.1)
    }

    @Test
    fun turningBeforeItBeganDoesNotCount() {
        val round = apart()
        round.steer(1, 1)
        round.steer(1, 0)
        round.give(1, PowerUp.SQUARE)
        round.run(20)
        assertEquals(0.0, round.heading(1), 0.1)
    }

    @Test
    fun squareTurnsCanBeReversedToo() {
        val round = apart()
        round.give(1, PowerUp.SQUARE)
        round.give(1, PowerUp.REVERSED)
        round.steer(1, 1)
        round.step()
        assertEquals(270.0, round.heading(1), 0.1)
    }

    // ---- eraser

    @Test
    fun anEraserTakesAllLinesAway() {
        val round = round(Start(1, 300f, 450f, EAST), Start(2, 500f, 100f, SOUTH), Start(3, 200f, 800f, EAST))
        round.drop(PowerUp.ERASER, 500f, 340f)
        round.run(90)
        assertFalse(round.snakes.any { snake -> snake.path.dropLast(20).any { it.pen } })
        assertEquals("nothing left to hit", emptyList<Crash>(), round.run(80))
        assertTrue("past the line of 1", round[2].y > 480f)
        assertEquals("but new lines count", listOf(Crash(2, CrashCause.LINE, 3)), round.run(120))
    }

    @Test
    fun anEraserIsMuchRarerThanAnythingElse() {
        fun share(kinds: List<PowerUp>) = kinds.groupingBy { it }.eachCount().let { counts ->
            counts.getOrDefault(PowerUp.ERASER, 0) / (counts - PowerUp.ERASER).values.average()
        }
        val onTheBoard = List(6000) { seed ->
            val round = Round(listOf(Start(1, 200f, 100f, EAST), Start(2, 200f, 800f, EAST)), powerUps = PowerUp.entries.toSet(), random = Random(seed), solidLength = noGaps)
            while (round.items.isEmpty()) round.step()
            round.items.single().kind
        }
        assertEquals("a fifth as often on the board", 0.2, share(onTheBoard), 0.06)
        val inMysteries = List(6000) { seed ->
            val round = Round(listOf(Start(1, 200f, 200f, EAST), Start(2, 200f, 700f, EAST)), powerUps = PowerUp.entries.toSet(), random = Random(seed), solidLength = noGaps)
            round.drop(PowerUp.MYSTERY, 230f, 200f)
            while (round.picks.isEmpty()) round.step()
            round.picks.single().kind
        }
        assertEquals("and in a mystery", 0.2, share(inMysteries), 0.06)
    }

    // ---- mystery

    private fun openCrates(powerUps: Set<PowerUp>, snakes: Int = 3) = List(200) { seed ->
        val starts = List(snakes) { Start(it + 1, 200f, 200f + 250f * it, EAST) }
        val round = Round(starts, powerUps = powerUps, random = Random(seed), solidLength = noGaps)
        round.drop(PowerUp.MYSTERY, 230f, 200f)
        round to List(5) { round.step(); round.picks }.flatten().single()
    }

    @Test
    fun aMysteryCanBeAnythingGoodOrBad() {
        val crates = openCrates(PowerUp.entries.toSet())
        assertEquals(PowerUp.entries.toSet() - PowerUp.MYSTERY, crates.map { it.second.kind }.toSet())
        for ((round, pick) in crates) {
            val affected = round.snakes.filter { pick.kind in it.effects }.map { it.id }
            val expected = when (pick.target) {
                Target.SELF -> listOf(1)
                Target.OTHERS -> listOf(2, 3)
                Target.EVERYONE -> emptyList()
            }
            assertEquals("${pick.kind} for ${pick.target}", expected, affected)
        }
        val reversed = crates.map { it.second }.filter { it.kind == PowerUp.REVERSED }.map { it.target }.toSet()
        assertEquals("may backfire", setOf(Target.SELF, Target.OTHERS), reversed)
        assertTrue("what is good stays with whoever opened it", crates.none { it.second.kind == PowerUp.THIN && it.second.target != Target.SELF })
    }

    @Test
    fun aMysteryHoldsOnlyWhatIsInTheGame() {
        val some = setOf(PowerUp.MYSTERY, PowerUp.THIN, PowerUp.DARK)
        assertEquals(some - PowerUp.MYSTERY, openCrates(some).map { it.second.kind }.toSet())
        assertTrue("on its own it can be anything", openCrates(setOf(PowerUp.MYSTERY)).map { it.second.kind }.toSet().size > 5)
    }

    @Test
    fun aloneAMysteryAlwaysHitsWhoeverOpensIt() {
        assertTrue(openCrates(PowerUp.entries.toSet(), snakes = 1).none { it.second.target == Target.OTHERS })
    }

    // ---- where they come from

    @Test
    fun onlyChosenKindsAppear() {
        val chosen = setOf(PowerUp.GHOST, PowerUp.THICK)
        val kinds = List(30) { seed ->
            val round = Round(listOf(Start(1, 200f, 100f, EAST), Start(2, 200f, 800f, EAST)), powerUps = chosen, random = Random(seed), solidLength = noGaps)
            round.run(400)
            round.items.map { it.kind }
        }.flatten().toSet()
        assertEquals(chosen, kinds)
    }

    @Test
    fun theyAlsoAppearWhereLinesWereErased() {
        val round = Round(listOf(Start(1, 80f, 80f, EAST), Start(2, 80f, 800f, EAST)), powerUps = setOf(PowerUp.THIN), random = object : Random() {
            override fun nextBits(bitCount: Int) = 0
        }, solidLength = noGaps)
        round.run(Rules.FIRST_ITEM_TICKS + 60)
        assertEquals("the only place is on a line", 0, round.items.size)
        round.drop(PowerUp.ERASER, round[1].x + 10f, round[1].y)
        round.run(5)
        assertEquals(1, round.items.size)
    }

    private fun sample(snakes: Int, seconds: Int): List<Round> = List(60) { seed ->
        Round(List(snakes) { Start(it + 1, 300f, 150f + 150f * it, EAST) }, powerUps = PowerUp.entries.toSet(), random = Random(seed), solidLength = noGaps).also { round ->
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
            val round = Round(List(4) { Start(it + 1, 200f, 150f + 200f * it, EAST) }, powerUps = PowerUp.entries.toSet(), random = Random(seed), solidLength = noGaps)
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
        val round = Round(listOf(Start(1, 100f, 100f, EAST), Start(2, 100f, 800f, EAST)), powerUps = PowerUp.entries.toSet(), random = Random(1), solidLength = noGaps)
        repeat(60 * Rules.TICKS_PER_SECOND) {
            round.step()
            assertTrue(round.items.size <= Rules.MAX_ITEMS)
        }
    }

    @Test
    fun aloneThereIsNobodyElseToChange() {
        val kinds = sample(snakes = 1, seconds = 8).flatMap { it.items }.map { it.kind }.toSet()
        assertEquals(PowerUp.entries.filterNot { it.target == Target.OTHERS }.toSet(), kinds)
    }
}
