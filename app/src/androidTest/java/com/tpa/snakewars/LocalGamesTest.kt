package com.tpa.snakewars

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tpa.snakewars.core.GameServer
import com.tpa.snakewars.core.lanAddresses
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.Socket
import java.net.URL

@RunWith(AndroidJUnit4::class)
class LocalGamesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun hostingAgainKeepsTheAddress() {
        val ports = List(2) {
            val server = GameServer("key")
            val port = server.start()
            Socket("127.0.0.1", port).use { player ->
                player.getOutputStream().write("GET / HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
                player.getInputStream().read()
                server.stop() // The host hangs up first, so Android keeps the old connection around for a minute.
            }
            port
        }
        assertEquals(listOf(8080, 8080), ports)
    }

    @Test
    fun aHostedGameIsFoundAndItsPageOpens() {
        val server = GameServer("key")
        val announcer = GameAnnouncer(context)
        val finder = GameFinder(context)
        try {
            announcer.start("Test game", server.start(), lanAddresses().first())
            instrumentation.runOnMainSync(finder::start)
            val game = runBlocking {
                withTimeout(20_000) { finder.games.first { games -> games.any { it.name == "Test game" } } }
            }.first { it.name == "Test game" }
            assertTrue(URL(game.url).readText().contains("<title>SnakeWars</title>"))
        } finally {
            instrumentation.runOnMainSync(finder::stop)
            announcer.stop()
            server.stop()
        }
    }
}
