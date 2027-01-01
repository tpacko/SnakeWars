package com.tpa.snakewars.core

import kotlin.random.Random

/** Whom a power-up changes. */
enum class Target(val wireName: String) {
    SELF("self"),
    OTHERS("others"),
    EVERYONE("everyone"),
}

/** What a snake can pick up. Most of them change snakes for a while. */
enum class PowerUp(val wireName: String, val target: Target, seconds: Int) {
    THIN("thin", Target.SELF, 8),
    FAST("fast", Target.SELF, 4),
    SLOW("slow", Target.SELF, 6),
    WALLS("walls", Target.SELF, 8),

    /** Leaves no line and goes through all others. */
    GHOST("ghost", Target.SELF, 4),

    /** Shoots a hole in the first line that comes too close ahead. */
    BLASTER("blaster", Target.SELF, 12),

    THICK("thick", Target.OTHERS, 6),
    FAST_OTHERS("fastOthers", Target.OTHERS, 4),
    SLOW_OTHERS("slowOthers", Target.OTHERS, 5),
    REVERSED("reversed", Target.OTHERS, 4),

    /** Turns only at right angles. */
    SQUARE("square", Target.OTHERS, 6),

    /** Sees only what is close. That is up to each player's own screen. */
    DARK("dark", Target.OTHERS, 5),

    /** Wipes all lines off, at once. */
    ERASER("eraser", Target.EVERYONE, 0),

    /** Turns out to be any of the others, and what is meant for others can hit whoever opens it. */
    MYSTERY("mystery", Target.EVERYONE, 0);

    /** How long it lasts. */
    val ticks = seconds * Rules.TICKS_PER_SECOND

    /** How often it turns up, compared to the others. An empty board again and again would spoil the game. */
    internal val weight get() = if (this == ERASER) 1 else 5
}

/** Any of these, but some less often than others. */
internal fun List<PowerUp>.draw(random: Random): PowerUp {
    var left = random.nextInt(sumOf { it.weight })
    return first { kind ->
        left -= kind.weight
        left < 0
    }
}

/** A power-up lying on the board. */
class Item(val id: Int, val kind: PowerUp, val x: Float, val y: Float)

/** Snake [by] got [item], which was a [kind] for [target]. */
class Pick(val by: Int, val item: Item, val kind: PowerUp, val target: Target)

/** Thanks to snake [by], all lines around this place are gone. */
class Erasure(val by: Int, val x: Float, val y: Float, val radius: Float)
