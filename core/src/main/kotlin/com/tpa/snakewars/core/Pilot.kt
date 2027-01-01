package com.tpa.snakewars.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** How well a computer player steers. All times are in ticks. */
enum class BotLevel(
    val wireName: String,
    /** How far it looks ahead. */
    internal val sight: Int,
    /** How long it takes from one decision to the next. */
    internal val pause: Int,
    /** For how long it thinks of turning. */
    internal val turns: List<Int>,
    /** What it thinks of doing after that. */
    internal val next: List<Int>,
    /** Whether it expects the others to go on. */
    internal val mindsOthers: Boolean,
    /** How far it would go for a power-up. */
    internal val appetite: Float,
    /** How long it takes to get used to reversed controls. */
    internal val confusion: Int,
    /** How often it does just anything. */
    internal val mistakes: Float,
    /** Whether it plans its way turn by turn and minds how much room there is left. */
    internal val plans: Boolean = false,
) {
    EASY("easy", 60, 14, listOf(30), listOf(0), false, 5f, 40, .06f),
    NORMAL("normal", 110, 8, listOf(6, 15, 35, 70), listOf(0), true, 30f, 24, .01f),
    HARD("hard", 200, 5, listOf(6, 20, 40, 70), listOf(-1, 0, 1), true, 40f, 12, 0f),
    BRUTAL("brutal", 450, 3, listOf(15, 45), listOf(0), true, 40f, 12, 0f, plans = true),
}

/**
 * Steers one snake for the computer. It tries out a few ways to go in its head and takes the one that stays free
 * the longest. The best level has a [Planner] for that as well. It knows no more than a player does, and has to press
 * left and right like everyone else.
 */
internal class Pilot(private val level: BotLevel, private val random: Random) {
    private var direction = 0
    private var ticksToThink = random.nextInt(level.pause) // Not all of them should think in the same tick.

    /** Where it would rather go if it makes no difference, so that it doesn't draw straight lines only. */
    private var whim = 0
    private var ticksToNextWhim = 0

    private val imagined = Head(0f, 0f, 0f)
    private val planner = if (level.plans) Planner(level.sight, level.pause, random) else null

    /** Which way to press now: -1 left, 0 neither, 1 right. */
    fun steer(round: Round, me: Snake): Int {
        if (--ticksToThink < 0) {
            ticksToThink = level.pause - 1
            direction = decide(round, me)
        }
        val reversedFor = PowerUp.REVERSED.ticks - (me.effects[PowerUp.REVERSED] ?: return direction)
        return if (reversedFor < level.confusion) direction else -direction
    }

    private fun decide(round: Round, me: Snake): Int {
        if (random.nextFloat() < level.mistakes) return DIRECTIONS.random(random)
        ticksToNextWhim -= level.pause
        if (ticksToNextWhim < 0) {
            whim = DIRECTIONS.random(random)
            ticksToNextWhim = random.nextInt(20, 90)
        }
        val surroundings = Surroundings(round, me, sight(round, me), if (level.mindsOthers) headings(round, me) else emptyList())
        planner?.lookAround(surroundings)
        val choice = DIRECTIONS.maxBy {
            best(surroundings, it) + (planner?.promise(it) ?: 0f) + (if (it == direction) STEADY else 0f) + (if (it == whim) WHIM else 0f)
        }
        planner?.goFor(choice)
        return choice
    }

    /** How many ticks it looks ahead. In the dark that is no further than a player sees. */
    internal fun sight(round: Round, me: Snake) =
        if (PowerUp.DARK in me.effects) min(level.sight, (Rules.DARK_SIGHT / (round.paceOf(me) * Rules.STEP)).toInt()) else level.sight

    private fun headings(round: Round, me: Snake) = round.snakes.filter { it.alive && it !== me && !it.isGhost }.map {
        val step = round.paceOf(it) * Rules.STEP
        Heading(it.x, it.y, cos(it.angle) * step, sin(it.angle) * step, it.radius)
    }

    /** What can come at best of going in this direction [first]. */
    private fun best(surroundings: Surroundings, first: Int): Float {
        var best = 0f
        for (ticks in level.turns) for (then in level.next) best = max(best, imagine(surroundings, first, ticks, then))
        return best
    }

    /** For how long this way is free, and a bit more if there is a power-up on it. */
    private fun imagine(at: Surroundings, first: Int, turnTicks: Int, then: Int): Float {
        val me = imagined
        me.set(at.me.head)
        var ticks = 0
        var reward = 0f
        var rewardAt = 0
        while (ticks < at.sight) {
            me.steer(if (ticks < turnTicks) first else if (ticks < turnTicks + NEXT_TURN) then else 0)
            ticks += STRIDE
            me.advance(at.pace * STRIDE, square = ticks <= at.squareTicks, reversed = false)
            if (!at.letsPass(me, ticks)) break
            if (reward == 0f && at.round.items.any { isNear(it.x - me.x, it.y - me.y, Rules.ITEM_RADIUS + at.me.radius) }) {
                reward = level.appetite * (1 - ticks / (2f * at.sight)) // The closer the better.
                rewardAt = ticks
            }
        }
        return ticks + if (ticks - rewardAt >= AFTER_REWARD) reward else 0f
    }

    private companion object {
        val DIRECTIONS = listOf(0, -1, 1)

        /** How long the second turn takes. */
        const val NEXT_TURN = 40

        /** A power-up is only worth it if there is a way on from there. */
        const val AFTER_REWARD = 40

        const val STEADY = 3f
        const val WHIM = 5f
    }
}

/** Someone else's head, and how far it gets in a tick. */
internal class Heading(val x: Float, val y: Float, val stepX: Float, val stepY: Float, val radius: Float)

/** What stays the same while a [Pilot] thinks. */
internal class Surroundings(val round: Round, val me: Snake, val sight: Int, private val others: List<Heading>) {
    val pace = round.paceOf(me)
    private val radius = max(me.radius, me.effects.wantedRadius()) + MARGIN
    val squareTicks = me.effects[PowerUp.SQUARE] ?: 0
    val ghostTicks = max(me.effects[PowerUp.GHOST] ?: 0, if (me.insideLine) INSIDE else 0)
    private val wallTicks = max(me.effects[PowerUp.WALLS] ?: 0, if (me.insideWall) INSIDE else 0)

    /** How far apart two pieces of its own line have to be. */
    val ownDistance = round.crashDistance(me.radius, radius)

    /** Whether nothing is in the way of an imagined [head], [ticks] from now. Takes it to the other side if it goes through a wall. */
    fun letsPass(head: Head, ticks: Int): Boolean {
        if (ticks <= wallTicks) head.wrap() else if (head.touchesWall(radius)) return false
        return ticks <= ghostTicks || !hitsLine(head, ticks)
    }

    private fun hitsLine(head: Head, ticks: Int) =
        round.hasLineAt(head.x, head.y, radius, me, ticks * pace * Rules.STEP) || others.any { other ->
            // Wherever it has got to by then, it has drawn a line up to there.
            val awayX = head.x - other.x
            val awayY = head.y - other.y
            val step = other.stepX * other.stepX + other.stepY * other.stepY
            val along = ((awayX * other.stepX + awayY * other.stepY) / step).coerceIn(0f, min(ticks, FORESEEN).toFloat())
            isNear(awayX - along * other.stepX, awayY - along * other.stepY, round.crashDistance(other.radius, radius))
        }

    private companion object {
        /** How much room it leaves beside a line. */
        const val MARGIN = 2f

        /** How far ahead it can guess where others go. */
        const val FORESEEN = 45

        /** How long it reckons to be inside a wall or a line that it is just going through. */
        const val INSIDE = 12
    }
}

/** This many ticks are imagined at once. No line is thin enough to slip through in between. */
internal const val STRIDE = 3

private fun isNear(x: Float, y: Float, distance: Float) = abs(x) < distance && abs(y) < distance && x * x + y * y < distance * distance
