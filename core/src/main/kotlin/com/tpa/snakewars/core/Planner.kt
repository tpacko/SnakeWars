package com.tpa.snakewars.core

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Plans a whole way for a [Pilot], turn by turn, up to [sight] ticks long. It sticks to a good one, because it may not
 * find one again a moment later. Decisions are [pause] ticks apart, a multiple of [STRIDE].
 */
internal class Planner(sight: Int, pause: Int, private val random: Random) {
    /** Where to steer in each step of [STRIDE] ticks, from 1 on. */
    private class Way(size: Int) {
        val turns = IntArray(size + 1)
        var steps = 0
    }

    private val longest = sight / STRIDE
    private val stepsBetween = pause / STRIDE

    private val plan = Way(longest)
    private val ways = List(3) { Way(longest) }

    private lateinit var at: Surroundings
    private val territory = Territory()

    /** How many steps it plans now. */
    private var goal = 0

    /** The way it is trying: the head at each fork, and the places in between. */
    private val forks = List(longest / STEPS_PER_TURN + 3) { Head(0f, 0f, 0f) }
    private val xs = FloatArray(longest + 1)
    private val ys = FloatArray(longest + 1)
    private var furthest = 0
    private var triesLeft = 0

    /** In which search it has been at a place, looking that way. There is no need to go on from there twice. */
    private val seenIn = IntArray(Territory.COLUMNS * Territory.ROWS * ANGLES)
    private var search = 0

    fun lookAround(surroundings: Surroundings) {
        at = surroundings
        goal = min(longest, at.sight / STRIDE)
        territory.lookAround(at.round)
    }

    /** What is to be expected of going in this direction [first]: for how long there is a way, and how much room it leads to. */
    fun promise(first: Int): Float {
        val way = ways[first + 1]
        furthest = 0
        triesLeft = TRIES
        search++
        forks[0].set(at.me.head)
        way.steps = if (explore(way, 0, 0, first)) goal else goOn(way, first)
        // It can't tell how much room there is in the dark.
        val room = if (way.steps == 0 || PowerUp.DARK in at.me.effects) 0f else territory.share(at, xs, ys, min(way.steps, STEPS_TO_ROOM))
        // An old plan is a bit shorter, but just as good.
        return min(max(way.steps, furthest), goal - stepsBetween) * STRIDE + ROOM * room
    }

    /** From now on it follows the way that it found in this direction. */
    fun goFor(first: Int) {
        val way = ways[first + 1]
        way.turns.copyInto(plan.turns)
        plan.steps = way.steps
    }

    /** Goes on in this [direction] from a fork, and from there in any other, until it finds a way that is long enough. */
    private fun explore(way: Way, fork: Int, from: Int, direction: Int): Boolean {
        if (--triesLeft < 0) return false
        val head = forks[fork + 1]
        head.set(forks[fork])
        for (step in from + 1..from + STEPS_PER_TURN) {
            if (step > goal) return true
            if (!go(head, step, direction)) return false
            way.turns[step] = direction
            furthest = max(furthest, step)
        }
        if (seenBefore(head)) return false
        val step = from + STEPS_PER_TURN
        val a = random.nextInt(3)
        val b = (a + 1 + random.nextInt(2)) % 3
        return explore(way, fork + 1, step, a - 1) || explore(way, fork + 1, step, b - 1) || explore(way, fork + 1, step, 2 - a - b)
    }

    /** Goes on with the plan if it begins in this direction [first], and returns for how many steps that works. */
    private fun goOn(way: Way, first: Int): Int {
        val left = plan.steps - stepsBetween
        if (left <= 0 || plan.turns[stepsBetween + 1] != first) return 0
        val head = forks[0]
        for (step in 1..left) {
            val direction = plan.turns[step + stepsBetween]
            if (step > goal || !go(head, step, direction)) return step - 1
            way.turns[step] = direction
        }
        return left
    }

    /** One step ahead, or false if there is something in the way. */
    private fun go(head: Head, step: Int, direction: Int): Boolean {
        val ticks = step * STRIDE
        head.steer(direction)
        repeat(STRIDE) { head.advance(at.pace, square = ticks <= at.squareTicks, reversed = false) }
        if (!at.letsPass(head, ticks) || ticks > at.ghostTicks && crossesItself(head, step)) return false
        xs[step] = head.x
        ys[step] = head.y
        return true
    }

    private fun crossesItself(head: Head, step: Int): Boolean {
        val stepLength = at.pace * STRIDE * Rules.STEP
        // The piece right behind a head always touches it.
        var before = step - (2 * at.ownDistance / stepLength).toInt() - 1
        while (before > at.ghostTicks / STRIDE) {
            val awayX = xs[before] - head.x
            val awayY = ys[before] - head.y
            val distance = sqrt(awayX * awayX + awayY * awayY) - at.ownDistance
            if (distance < 0) return true
            before -= max(1, (distance / stepLength).toInt()) // It can't have come closer any sooner.
        }
        return false
    }

    private fun seenBefore(head: Head): Boolean {
        val angle = floor(head.angle / (2 * PI) * ANGLES).toInt().mod(ANGLES)
        val place = Territory.square(head.x, head.y) * ANGLES + angle
        return (seenIn[place] == search).also { seenIn[place] = search }
    }

    private companion object {
        /** It thinks of turning every quarter of a second. */
        const val STEPS_PER_TURN = 5

        /** How many turns it thinks of in each direction before it gives up. */
        const val TRIES = 100

        /** How many ways to look it tells apart. */
        const val ANGLES = 16

        /** How far it goes before it looks how much room there is. */
        const val STEPS_TO_ROOM = 20

        /** How many ticks the whole board would be worth. */
        const val ROOM = 150f
    }
}
