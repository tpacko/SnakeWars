package com.tpa.snakewars.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RecordsTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val file get() = File(folder.root, "records.json")

    private fun result(name: String, won: Boolean, change: PlayerStats.() -> Unit = {}) =
        MatchResult(name, won, PlayerStats().apply(change))

    private fun Records.players(): List<JsonObject> =
        Json.parseToJsonElement(toJson()).jsonObject.getValue("players").jsonArray.map { it.jsonObject }

    private fun JsonObject.name() = getValue("name").jsonPrimitive.content
    private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int

    @Test
    fun matchesAddUp() {
        val records = Records(file)
        records.add(listOf(result("Ann", true) { roundsWon = 3; trapped = 2; gaps = 5; drawn = 1200.4f; longest = 700f }, result("Bob", false)))
        records.add(listOf(result("Ann", false) { roundsWon = 1; trapped = 1; gaps = 1; drawn = 800f; longest = 500f }, result("Bob", true)))
        val ann = records.players().first { it.name() == "Ann" }
        assertEquals(
            listOf(2, 1, 4, 3, 6, 2000, 700),
            listOf("matches", "wins", "roundsWon", "trapped", "gaps", "drawn", "longest").map { ann.int(it) },
        )
    }

    @Test
    fun recordsSurviveARestart() {
        Records(file).add(listOf(result("Žofie \"Z\"", true)))
        assertEquals(listOf("Žofie \"Z\""), Records(file).players().map { it.name() })
        assertEquals("nothing else is left lying around", listOf("records.json"), folder.root.list()?.toList())
    }

    @Test
    fun mostWinsComeFirst() {
        val records = Records(file)
        records.add(listOf(result("Bob", false) { roundsWon = 1 }, result("Cid", false) { roundsWon = 4 }, result("Ann", true)))
        assertEquals(listOf("Ann", "Cid", "Bob"), records.players().map { it.name() })
    }

    @Test
    fun capitalsDoNotMakeANewPlayer() {
        val records = Records(file)
        records.add(listOf(result("ann", true)))
        records.add(listOf(result("Ann", true)))
        assertEquals(listOf("Ann"), records.players().map { it.name() })
        assertEquals(2, records.players().single().int("wins"))
    }

    @Test
    fun aDamagedFileStartsAgainFromNothing() {
        file.writeText("{\"players\": [{\"name\"")
        val records = Records(file)
        assertEquals(emptyList<JsonObject>(), records.players())
        records.add(listOf(result("Ann", true)))
        assertEquals(1, Records(file).players().size)
    }

    @Test
    fun clearingForgetsEveryone() {
        val records = Records(file)
        records.add(listOf(result("Ann", true)))
        assertTrue(file.exists())
        records.clear()
        assertEquals(emptyList<JsonObject>(), records.players())
        assertFalse(file.exists())
    }

    @Test
    fun worksWithoutAFile() {
        val records = Records()
        records.add(listOf(result("Ann", true)))
        assertEquals(1, records.players().size)
    }
}
