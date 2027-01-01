package com.tpa.snakewars.core

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.contentType
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket

/** Files the page loads: href="/x", src="/x", url(/x) and import ... from "./x". */
private val LINK = Regex("""(?:href|src)="/([\w.-]+)"|url\(/([\w.-]+)\)|from "\./([\w.-]+)"""")

class GameServerTest {
    private val http = HttpClient(CIO) { install(WebSockets) }
    private val servers = mutableListOf<GameServer>()

    private fun server(port: Int = 0, addresses: List<String> = listOf("192.168.1.23"), records: Records = Records()) =
        GameServer("key", port, { addresses }, records).also { servers += it }

    @After
    fun stopAll() {
        servers.forEach { it.stop() }
        http.close()
    }

    private suspend fun DefaultClientWebSocketSession.nextOfType(type: String): String = withTimeout(8_000) {
        while (true) {
            val text = (incoming.receive() as? Frame.Text)?.readText() ?: continue
            if (text.startsWith("""{"t":"$type"""")) return@withTimeout text
        }
        @Suppress("UNREACHABLE_CODE")
        ""
    }

    @Test
    fun servesTheGamePage() = runBlocking {
        val port = server().start()
        val page = http.get("http://127.0.0.1:$port/")
        assertEquals(200, page.status.value)
        assertEquals("html", page.contentType()?.contentSubtype)
        assertTrue(page.bodyAsText().contains("<title>SnakeWars</title>"))
        assertEquals(200, http.get("http://127.0.0.1:$port/game.js").status.value)
        assertEquals(200, http.get("http://127.0.0.1:$port/style.css").status.value)
        assertEquals(404, http.get("http://127.0.0.1:$port/../Rules.kt").status.value)
    }

    @Test
    fun tellsHowToJoin() = runBlocking {
        val port = server(addresses = listOf("192.168.1.23", "10.0.0.5")).start()
        assertEquals(
            """{"urls":["http://192.168.1.23:$port","http://10.0.0.5:$port"]}""",
            http.get("http://127.0.0.1:$port/info").bodyAsText(),
        )
        assertTrue(http.get("http://127.0.0.1:$port/qr.svg").bodyAsText().startsWith("<svg"))
    }

    @Test
    fun servesTheRecords() = runBlocking {
        val records = Records().apply { add(listOf(MatchResult("Ann", true, PlayerStats()))) }
        val port = server(records = records).start()
        val answer = http.get("http://127.0.0.1:$port/records")
        assertEquals("json", answer.contentType()?.contentSubtype)
        assertEquals(records.toJson(), answer.bodyAsText())
        assertTrue(answer.bodyAsText().contains("Ann"))
    }

    @Test
    fun everythingThePageAsksForIsThere() = runBlocking {
        val port = server().start()
        val asked = mutableSetOf("index.html")
        val toRead = ArrayDeque(listOf(""))
        while (toRead.isNotEmpty()) {
            val path = toRead.removeFirst()
            val answer = http.get("http://127.0.0.1:$port/$path")
            assertEquals("/$path", 200, answer.status.value)
            if (answer.contentType()?.contentType == "image" || answer.contentType()?.contentType == "font") continue
            for (match in LINK.findAll(answer.bodyAsText())) {
                val next = match.groupValues.drop(1).first { it.isNotEmpty() }
                if (asked.add(next)) toRead += next
            }
        }
        assertTrue("found $asked", asked.containsAll(listOf("game.js", "style.css", "icon.png", "fredoka-latin.woff2")))
    }

    @Test
    fun hasNoCodeWithoutANetwork() = runBlocking {
        val port = server(addresses = emptyList()).start()
        assertEquals("""{"urls":[]}""", http.get("http://127.0.0.1:$port/info").bodyAsText())
        assertEquals(404, http.get("http://127.0.0.1:$port/qr.svg").status.value)
    }

    @Test
    fun usesAnotherPortWhenThePreferredOneIsTaken() {
        ServerSocket(0).use { taken ->
            val port = server(taken.localPort).start()
            assertNotEquals(taken.localPort, port)
            assertNotEquals(0, port)
        }
    }

    @Test
    fun playsARoundAtSixtyTicksPerSecond() = runBlocking {
        val port = server().start()
        val host = http.webSocketSession("ws://127.0.0.1:$port/ws")
        val guest = http.webSocketSession("ws://127.0.0.1:$port/ws")
        host.send(Frame.Text("""{"t":"join","token":"a","name":"Host","host":"key"}"""))
        host.nextOfType("welcome")
        guest.send(Frame.Text("""{"t":"join","token":"b","name":"Ann"}"""))
        guest.nextOfType("welcome")
        host.send(Frame.Text("""{"t":"start"}"""))
        guest.nextOfType("round")
        guest.nextOfType("f")
        val began = System.nanoTime()
        repeat(60) { guest.nextOfType("f") }
        val millis = (System.nanoTime() - began) / 1_000_000
        assertTrue("60 ticks took $millis ms", millis in 900..1100)
    }

    @Test
    fun aTvHostsWithoutAKeyAndShowsTheGame() = runBlocking {
        val port = GameServer(hostKey = null, preferredPort = 0).also { servers += it }.start()
        val tv = http.webSocketSession("ws://127.0.0.1:$port/ws")
        tv.send(Frame.Text("""{"t":"watch"}"""))
        tv.nextOfType("welcome")
        val first = http.webSocketSession("ws://127.0.0.1:$port/ws")
        first.send(Frame.Text("""{"t":"join","token":"a","name":"Ann"}"""))
        assertTrue(first.nextOfType("welcome").contains(""""host":true"""))
        first.send(Frame.Text("""{"t":"start"}"""))
        tv.nextOfType("round")
        tv.nextOfType("f")
        Unit
    }

    @Test
    fun someoneJoiningMidRoundReceivesTheTrailsSoFar() = runBlocking {
        val port = server().start()
        val players = List(4) { http.webSocketSession("ws://127.0.0.1:$port/ws") }
        players.forEachIndexed { index, player ->
            val hostKey = if (index == 0) ""","host":"key"""" else ""
            player.send(Frame.Text("""{"t":"join","token":"$index","name":"P$index"$hostKey}"""))
            player.nextOfType("welcome")
            player.send(Frame.Text("""{"t":"turn","d":1}""")) // Going in a circle keeps everyone alive for a while.
        }
        val host = players[0]
        host.send(Frame.Text("""{"t":"start"}"""))
        repeat(120) { host.nextOfType("f") }
        val late = http.webSocketSession("ws://127.0.0.1:$port/ws")
        late.send(Frame.Text("""{"t":"join","token":"b","name":"Late"}"""))
        val round = late.nextOfType("round")
        assertTrue("longer than the limit for incoming messages, but was ${round.length}", round.length > 4096)
        late.nextOfType("f")
        Unit
    }

    @Test
    fun stoppingDisconnectsEveryone() = runBlocking {
        val server = server()
        val port = server.start()
        val guest = http.webSocketSession("ws://127.0.0.1:$port/ws")
        guest.send(Frame.Text("""{"t":"join","token":"b","name":"Ann"}"""))
        guest.nextOfType("welcome")
        server.stop()
        withTimeout(3_000) { while (!guest.incoming.receiveCatching().isClosed) Unit }
    }
}
