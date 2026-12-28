package com.tpa.snakewars.core

/** How fast a round is played. The turning circle stays the same size, so it feels the same, only quicker. */
enum class Speed(val wireName: String, val factor: Float) {
    SLOW("slow", 0.75f),
    NORMAL("normal", 1f),
    FAST("fast", 1.35f),
}

/** A match is won at this many points per opponent. */
enum class MatchLength(val wireName: String, val pointsPerOpponent: Int) {
    SHORT("short", 3),
    NORMAL("normal", 5),
    LONG("long", 10),
}
