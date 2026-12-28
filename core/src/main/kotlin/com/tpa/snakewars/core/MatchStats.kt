package com.tpa.snakewars.core

/** What one player has done in a match. Lengths are in arena units, which read as millimetres on a 1.6 m board. */
class PlayerStats {
    var roundsWon = 0

    /** How many others crashed into this player's line. */
    var trapped = 0

    /** How many gaps this player slipped through. */
    var gaps = 0
    var walls = 0
    var ownLine = 0

    /** Crashes into someone else, line or head. */
    var otherLines = 0

    /** Rounds in which nobody crashed sooner. */
    var firstOut = 0
    var drawn = 0f

    /** The longest line drawn in a single round. */
    var longest = 0f

    fun add(crash: Crash, first: Boolean) {
        if (first) firstOut++
        when (crash.cause) {
            CrashCause.WALL -> walls++
            CrashCause.OWN_LINE -> ownLine++
            CrashCause.LINE, CrashCause.HEAD -> otherLines++
            CrashCause.LEFT -> Unit
        }
    }

    fun addLine(length: Float) {
        drawn += length
        longest = maxOf(longest, length)
    }
}

/** What a player is remembered for after a match, in the order the titles are given out. */
enum class Title(val wireName: String, private val atLeast: Int, private val count: (PlayerStats) -> Int) {
    TRAPPER("trapper", 1, { it.trapped }),
    THREADER("threader", 1, { it.gaps }),
    SURVIVOR("survivor", 1, { it.roundsWon }),
    MOTH("moth", 2, { it.otherLines }),
    MAGNET("magnet", 2, { it.walls }),
    KNOT("knot", 2, { it.ownLine }),
    EARLY("early", 2, { it.firstOut }),

    /** For whoever has no other title: everyone has drawn a line. */
    HAULER("hauler", 0, { 0 });

    internal fun countFor(stats: PlayerStats) = count(stats).takeIf { it >= atLeast }
}

/** Gives every player one title. Nobody shares one, except [Title.HAULER]. */
fun awardTitles(stats: Map<Int, PlayerStats>): Map<Int, Title> {
    val titles = mutableMapOf<Int, Title>()
    for (title in Title.entries - Title.HAULER) {
        val best = stats.filterKeys { it !in titles }
            .mapNotNull { (id, own) -> title.countFor(own)?.let { id to it } }
            .maxByOrNull { it.second }
        if (best != null) titles[best.first] = title
    }
    return stats.keys.associateWith { titles[it] ?: Title.HAULER }
}
