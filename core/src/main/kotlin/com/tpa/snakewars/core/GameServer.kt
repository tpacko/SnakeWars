package com.tpa.snakewars.core

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

/**
 * Hosts one [Room] on the local network: the game page over HTTP, and the game itself over a WebSocket.
 *
 * Whoever joins with [hostKey] controls the match. Without a key it is the first player, for hosts that only show the game.
 */
class GameServer(
    hostKey: String?,
    private val preferredPort: Int = 8080,
    private val addresses: () -> List<String> = ::lanAddresses,
    private val records: Records = Records(),
) {
    private val game = GameThread(Room(hostKey, records))
    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var port = 0

    /** Starts hosting and returns the port. Blocks briefly, so don't call it on a UI thread. */
    fun start(): Int {
        val wanted = freePort()
        val server = embeddedServer(CIO, configure = {
            reuseAddress = true
            connector { host = "0.0.0.0"; port = wanted }
        }) {
            install(WebSockets) {
                pingPeriod = 5.seconds
                timeout = 10.seconds
                maxFrameSize = 4096
            }
            routing {
                page()
                invitation()
                webSocket("/ws") { play() }
            }
        }
        server.start(wait = false)
        this.server = server
        port = runBlocking { server.engine.resolvedConnectors().first().port }
        game.start()
        return port
    }

    fun stop() {
        game.interrupt()
        server?.stop(gracePeriodMillis = 100, timeoutMillis = 500)
        server = null
    }

    fun setPaused(paused: Boolean) = game.run { it.setPaused(paused) }

    private fun freePort(): Int = try {
        ServerSocket().use {
            it.bind(InetSocketAddress(preferredPort))
            it.localPort
        }
    } catch (_: IOException) {
        0
    }

    private fun Routing.page() {
        for ((path, type) in ASSETS) {
            val bytes = checkNotNull(GameServer::class.java.getResourceAsStream("/web/$path")) { "Missing $path" }.use { it.readBytes() }
            get(if (path == "index.html") "/" else "/$path") {
                call.response.header(HttpHeaders.CacheControl, "no-cache")
                call.respondBytes(bytes, type)
            }
        }
    }

    private fun Routing.invitation() {
        get("/info") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            val info = buildJsonObject { putJsonArray("urls") { urls().forEach { add(it) } } }
            call.respondText(info.toString(), ContentType.Application.Json)
        }
        get("/records") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(records.toJson(), ContentType.Application.Json)
        }
        get("/qr.svg") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            val url = urls().firstOrNull()
            if (url == null) call.respond(HttpStatusCode.NotFound) else call.respondText(qrSvg(url), ContentType.Image.SVG)
        }
    }

    private fun urls() = addresses().map { "http://$it:$port" }

    private suspend fun DefaultWebSocketServerSession.play() {
        val session = this
        val outbox = Channel<String>(OUTBOX_SIZE)
        val connection = object : Connection {
            override fun send(text: String) {
                // A phone that is this far behind can't catch up. Cut it off: it will reconnect and get a fresh start.
                if (outbox.trySend(text).run { isFailure && !isClosed }) session.cancel()
            }

            override fun close() {
                outbox.close()
            }
        }
        val writer = launch {
            for (text in outbox) send(Frame.Text(text))
            close(CloseReason(CloseReason.Codes.NORMAL, ""))
        }
        try {
            for (frame in incoming) {
                if (frame !is Frame.Text) continue
                val text = frame.readText()
                game.run { it.receive(connection, text) }
            }
        } finally {
            game.run { it.disconnected(connection) }
            writer.cancel()
        }
    }

    private companion object {
        /** About four seconds of play. */
        const val OUTBOX_SIZE = 256
        val WOFF2 = ContentType("font", "woff2")
        val ASSETS = mapOf(
            "index.html" to ContentType.Text.Html,
            "style.css" to ContentType.Text.CSS,
            "game.js" to ContentType.Text.JavaScript,
            "board.js" to ContentType.Text.JavaScript,
            "replay.js" to ContentType.Text.JavaScript,
            "results.js" to ContentType.Text.JavaScript,
            "sound.js" to ContentType.Text.JavaScript,
            "wheel.js" to ContentType.Text.JavaScript,
            "powerups.js" to ContentType.Text.JavaScript,
            "icon.png" to ContentType.Image.PNG,
            "board.webp" to ContentType("image", "webp"),
            "fredoka-latin.woff2" to WOFF2,
            "fredoka-latin-ext.woff2" to WOFF2,
        )
    }
}

/** The only thread that touches the room. It ticks the game and runs what players send in between. */
private class GameThread(private val room: Room) : Thread("snakewars-game") {
    private val tasks = LinkedBlockingQueue<(Room) -> Unit>()

    init {
        isDaemon = true
        priority = MAX_PRIORITY
    }

    fun run(task: (Room) -> Unit) {
        tasks += task
    }

    override fun run() {
        var next = System.nanoTime()
        try {
            while (!isInterrupted) {
                if (!room.isRunning) {
                    tasks.take()(room)
                    next = System.nanoTime() + TICK_NANOS
                    continue
                }
                val wait = next - System.nanoTime()
                if (wait > 0) {
                    tasks.poll(wait, TimeUnit.NANOSECONDS)?.invoke(room)
                    continue
                }
                room.tick()
                next += TICK_NANOS
                // After a long stall, carry on from now instead of fast-forwarding everyone into a wall.
                if (System.nanoTime() - next > MAX_LAG_NANOS) next = System.nanoTime()
            }
        } catch (_: InterruptedException) {
            // Hosting has stopped.
        }
    }

    private companion object {
        const val TICK_NANOS = 1_000_000_000L / Rules.TICKS_PER_SECOND
        const val MAX_LAG_NANOS = 100_000_000L
    }
}
