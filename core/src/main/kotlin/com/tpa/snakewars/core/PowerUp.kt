package com.tpa.snakewars.core

/** What a snake can pick up. It changes that snake for a while, or if it is [forOthers], everyone else's. */
enum class PowerUp(val wireName: String, val forOthers: Boolean, seconds: Int) {
    THIN("thin", false, 8),
    FAST("fast", false, 4),
    SLOW("slow", false, 6),
    WALLS("walls", false, 8),
    THICK("thick", true, 6),
    FAST_OTHERS("fast", true, 4),
    SLOW_OTHERS("slow", true, 5),
    REVERSED("reversed", true, 4);

    /** How long it lasts. */
    val ticks = seconds * Rules.TICKS_PER_SECOND
}

/** A power-up lying on the board. */
class Item(val id: Int, val kind: PowerUp, val x: Float, val y: Float)

/** Snake [by] got [item]. */
class Pick(val by: Int, val item: Item)
