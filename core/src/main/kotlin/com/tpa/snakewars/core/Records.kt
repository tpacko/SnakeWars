package com.tpa.snakewars.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** How a finished match went for one player. */
class MatchResult(val name: String, val won: Boolean, val stats: PlayerStats)

/**
 * Everyone's totals over all matches finished on this device, kept in [file]. Without a file they last
 * as long as this object. Players are told apart by name. Safe to use from any thread.
 */
class Records(private val file: File? = null) {
    private class Totals(var name: String) {
        var matches = 0L
        var wins = 0L
        var roundsWon = 0L
        var trapped = 0L
        var gaps = 0L
        var drawn = 0L
        var longest = 0L
    }

    /** By lowercase name. Read from the file when first needed. */
    private val players: MutableMap<String, Totals> by lazy { read().associateByTo(mutableMapOf()) { it.name.lowercase() } }

    @Synchronized
    fun add(results: List<MatchResult>) {
        for (result in results) {
            val totals = players.getOrPut(result.name.lowercase()) { Totals(result.name) }
            totals.name = result.name
            totals.matches++
            if (result.won) totals.wins++
            totals.roundsWon += result.stats.roundsWon
            totals.trapped += result.stats.trapped
            totals.gaps += result.stats.gaps
            totals.drawn += result.stats.drawn.toLong()
            totals.longest = maxOf(totals.longest, result.stats.longest.toLong())
        }
        save()
    }

    @Synchronized
    fun clear() {
        players.clear()
        file?.delete()
    }

    /** {"players": [...]}, the best first. */
    @Synchronized
    fun toJson(): String = buildJsonObject {
        putJsonArray("players") {
            for (totals in players.values.sortedWith(compareBy({ -it.wins }, { -it.roundsWon }, { it.matches }))) addJsonObject {
                put("name", totals.name)
                put("matches", totals.matches)
                put("wins", totals.wins)
                put("roundsWon", totals.roundsWon)
                put("trapped", totals.trapped)
                put("gaps", totals.gaps)
                put("drawn", totals.drawn)
                put("longest", totals.longest)
            }
        }
    }.toString()

    private fun read(): List<Totals> {
        val text = try {
            file?.takeIf { it.exists() }?.readText() ?: return emptyList()
        } catch (_: IOException) {
            return emptyList()
        }
        return try {
            Json.parseToJsonElement(text).jsonObject.getValue("players").jsonArray.map { it.jsonObject.toTotals() }
        } catch (_: IllegalArgumentException) {
            emptyList() // Damaged. Better to start again than to never play again.
        } catch (_: NoSuchElementException) {
            emptyList()
        }
    }

    private fun JsonObject.toTotals() = Totals(getValue("name").jsonPrimitive.content).also {
        it.matches = number("matches")
        it.wins = number("wins")
        it.roundsWon = number("roundsWon")
        it.trapped = number("trapped")
        it.gaps = number("gaps")
        it.drawn = number("drawn")
        it.longest = number("longest")
    }

    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.long

    private fun save() {
        val file = file ?: return
        try {
            // Written next to the old file first, so a dying battery can't leave half a file behind.
            val fresh = File(file.path + ".new")
            fresh.writeText(toJson())
            Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: IOException) {
            // The match itself went fine; these totals just won't outlive the app.
        }
    }
}
