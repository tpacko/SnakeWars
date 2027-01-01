package com.tpa.snakewars.core

/** Every number that shapes how the game feels. Lengths are arena units, not pixels. */
object Rules {
    const val TICKS_PER_SECOND = 60
    const val MAX_PLAYERS = 5

    const val ARENA_WIDTH = 1600f
    const val ARENA_HEIGHT = 900f

    /** Half the thickness of a snake. */
    const val RADIUS = 5f

    /** Distance travelled per tick at normal speed (150 units per second). */
    const val STEP = 150f / TICKS_PER_SECOND

    /** Radians turned per tick while steering; gives a turning circle of about 55 units radius. */
    const val TURN = 2.7f / TICKS_PER_SECOND

    /** Lines closer than this share of their radii crash. Slightly less than touching, so a graze is forgiven. */
    const val CRASH_OVERLAP = 0.9f

    /** Length of the hole a snake leaves in its trail. */
    const val GAP_LENGTH = 48f
    const val MIN_SOLID_LENGTH = 250f
    const val MAX_SOLID_LENGTH = 650f

    /** Power-ups: how wide, fast or slow a snake gets compared to normal. */
    const val THIN = 0.5f
    const val THICK = 2f
    const val FASTER = 1.5f
    const val SLOWER = 0.6f

    /** How much the radius of a snake can change per tick. Fast enough to notice, slow enough to get out of the way. */
    const val WIDTH_CHANGE = 0.25f

    const val ITEM_RADIUS = 26f

    /** How far from the walls they stay. */
    const val ITEM_MARGIN = 80f
    const val MAX_ITEMS = 4

    /** How far ahead a blaster notices a line, and how much it takes away. */
    const val BLAST_RANGE = 60f
    const val BLAST_RADIUS = 48f

    /** With square turns: how far a snake goes between two corners while a side is held, and at least. */
    const val HELD_CORNER = 80f
    const val MIN_CORNER = 30f

    /** How far a player sees while the lights are out. */
    const val DARK_SIGHT = 190f

    /** Ticks until the first power-up of a round appears, and between one and the next. */
    const val FIRST_ITEM_TICKS = 2 * TICKS_PER_SECOND
    const val MIN_ITEM_TICKS = 2 * TICKS_PER_SECOND
    const val MAX_ITEM_TICKS = 5 * TICKS_PER_SECOND

    const val COUNTDOWN_TICKS = 3 * TICKS_PER_SECOND

    /** How long the board stays at least, however quickly everyone is ready for the next round. */
    const val ROUND_OVER_TICKS = 3 * TICKS_PER_SECOND / 2

    /** How long a match waits for dropped players before giving up. */
    const val RECONNECT_TICKS = 20 * TICKS_PER_SECOND
}
