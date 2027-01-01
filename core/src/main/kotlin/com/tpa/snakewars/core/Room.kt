package com.tpa.snakewars.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.roundToInt
import kotlin.random.Random

/** A player's link to the game. Neither call may block. */
interface Connection {
    fun send(text: String)
    fun close()
}

/**
 * One game and everyone in it: who sits where, the rounds of a match, and the score.
 *
 * Players talk to it in small JSON messages, and it answers the same way:
 * - in: `join` (token, name, favourite color, host key), `watch` (a TV that shows the game but doesn't play),
 *   `turn` (d: -1, 0, 1), `color` (c), `ready` (on), and from the host `settings` (speed, length, off: the power-ups they don't want), `addBot` (level),
 *   `botLevel` (id, level), `removeBot` (id), `start`, `pause` (on), `stop` and `clearRecords`
 * - out: `welcome`, `full`, `state` (whenever anything but positions changes), `round` (all snakes with
 *   the trails they have so far, and all power-ups), `f` (new positions, once per tick), `item` (a new
 *   power-up), `pick` (who got which, and what it did to whom), `erase` (where lines are gone), `crash`
 *   (who, how and into whom) and `results` (when a match has been won)
 *
 * Not thread safe: every call must come from the same thread.
 */
class Room(
    /** Whoever joins with it is the host. Without one, as on a TV, the first player is, and passes it on when they leave. */
    private val hostKey: String?,
    private val records: Records = Records(),
    private val random: Random = Random.Default,
    private var powerUps: Set<PowerUp> = PowerUp.entries.toSet(),
    private val starts: (List<Int>) -> List<Start> = { randomStarts(it, Random.Default) },
) {
    /** [named] is false if the player didn't give a name and got one from us. [bot] is how well the computer plays here, or null for a person. */
    private class Seat(
        val id: Int,
        var token: String,
        val name: String,
        val named: Boolean,
        var isHost: Boolean,
        var color: String,
        var bot: BotLevel? = null,
    ) {
        var connection: Connection? = null
        val isBot get() = bot != null

        /** For the next match, or between two rounds for the next one. The host can start without the others. */
        var ready = false
            get() = field || isBot
        var score = 0
        var turn = 0
        var stats = PlayerStats()

        /** The score after each round of this match. */
        val progress = mutableListOf<Int>()
        val online get() = connection != null || isBot
    }

    private enum class Phase(val wireName: String) {
        LOBBY("lobby"),
        COUNTDOWN("countdown"),
        PLAYING("playing"),
        ROUND_OVER("roundOver"),
        MATCH_OVER("matchOver"),
    }

    private val seats = mutableListOf<Seat>()
    private val screens = mutableListOf<Connection>()
    private var phase = Phase.LOBBY
    private var speed = Speed.NORMAL
    private var length = MatchLength.NORMAL
    private var round: Round? = null
    private var roundNumber = 0

    /** Who steers the snakes of this round that no person does, by id. */
    private val pilots = mutableMapOf<Int, Pilot>()

    /** Where snakes went in this tick, until everyone has been told. */
    private val moves = mutableListOf<String>()

    /** Points needed to win, or 0 while the host practises alone. */
    private var target = 0
    private var winner = 0
    private var results: String? = null
    private var someoneCrashed = false
    private var ticksLeft = 0
    private var hostAway = false
    private var pausedByHost = false
    private val paused get() = hostAway || pausedByHost
    private var waiting = false

    /** Whether [tick] has anything to do. */
    val isRunning get() = !paused && phase != Phase.LOBBY && phase != Phase.MATCH_OVER

    fun receive(connection: Connection, text: String) {
        val message = parse(text) ?: return
        val seat = seats.find { it.connection === connection }
        when (message.text("t")) {
            "join" -> if (seat == null) join(connection, message)
            "watch" -> if (seat == null && connection !in screens) watch(connection)
            "turn" -> if (seat != null) turn(seat, message.number("d") ?: return)
            "color" -> if (seat != null) pickColor(seat, message.text("c") ?: return)
            "ready" -> if (seat != null) setReady(seat, message.flag("on") ?: return)
            else -> if (seat?.isHost == true) receiveFromHost(message)
        }
    }

    private fun receiveFromHost(message: JsonObject) {
        when (message.text("t")) {
            "settings" -> choose(message.text("speed"), message.text("length"), message.texts("off"))
            "addBot" -> addBot(message.level() ?: return)
            "botLevel" -> bot(message)?.let { changeLevel(it, message.level() ?: return) }
            "removeBot" -> bot(message)?.let(::removeBot)
            "start" -> when {
                paused -> Unit
                phase == Phase.ROUND_OVER -> everyoneIsReady()
                !isRunning -> startMatch()
            }
            "pause" -> pauseByHost(message.flag("on") ?: return)
            "stop" -> backToLobby()
            "clearRecords" -> records.clear()
        }
    }

    fun disconnected(connection: Connection) {
        if (screens.remove(connection)) return
        val seat = seats.find { it.connection === connection } ?: return
        seat.connection = null
        seat.turn = 0
        seat.ready = false
        if (phase == Phase.LOBBY) seats -= seat
        broadcastState()
    }

    /** Freezes the game while the phone or TV that runs it is busy with something else. */
    fun setPaused(paused: Boolean) {
        if (hostAway == paused) return
        hostAway = paused
        afterPauseChanged()
    }

    private fun pauseByHost(paused: Boolean) {
        if (pausedByHost == paused || phase == Phase.LOBBY || phase == Phase.MATCH_OVER) return
        pausedByHost = paused
        afterPauseChanged()
    }

    private fun afterPauseChanged() {
        // Nobody should have to be ready the moment someone else resumes.
        if (!paused && (phase == Phase.PLAYING || phase == Phase.COUNTDOWN)) {
            phase = Phase.COUNTDOWN
            ticksLeft = Rules.COUNTDOWN_TICKS
        }
        broadcastState()
    }

    fun tick() {
        if (!isRunning) return
        ticksLeft--
        when (phase) {
            Phase.COUNTDOWN -> {
                if (ticksLeft == 0) phase = Phase.PLAYING
                if (ticksLeft % Rules.TICKS_PER_SECOND == 0) broadcastState()
            }
            Phase.PLAYING -> play()
            Phase.ROUND_OVER -> if (ticksLeft <= 0) nextRoundOnceEveryoneIsReady()
            Phase.LOBBY, Phase.MATCH_OVER -> Unit
        }
    }

    private fun join(connection: Connection, message: JsonObject) {
        val token = message.text("token")?.take(64)?.ifBlank { null } ?: return
        val name = message.text("name").orEmpty().filterNot { it.isISOControl() }.trim().take(MAX_NAME_LENGTH).trim()
        val isHost = hostKey != null && message.text("host") == hostKey
        fun fits(seat: Seat) = hostKey == null || seat.isHost == isHost

        // Someone who scans the code again gets a new token, so their name is enough to reclaim a seat they left.
        val seat = seats.find { it.token == token && fits(it) }
            ?: seats.find { !it.online && it.name == name && fits(it) }
            ?: takeFreeSeat(token, name, isHost, message.text("color"))
        if (seat == null) {
            connection.send(buildJsonObject { put("t", "full") }.toString())
            connection.close()
            return
        }
        val previous = seat.connection
        seat.token = token
        seat.connection = connection
        previous?.close()
        passOnHosting()

        welcome(connection, seat)
        broadcastState()
    }

    private fun watch(connection: Connection) {
        screens += connection
        welcome(connection, seat = null)
        connection.send(describeState())
    }

    /** Everything a newcomer has missed, except for the state. */
    private fun welcome(connection: Connection, seat: Seat?) {
        connection.send(
            buildJsonObject {
                put("t", "welcome")
                put("id", seat?.id ?: 0)
                put("host", seat?.isHost == true)
                put("width", Rules.ARENA_WIDTH.toInt())
                put("height", Rules.ARENA_HEIGHT.toInt())
                put("radius", Rules.RADIUS)
                put("itemRadius", Rules.ITEM_RADIUS)
                putJsonArray("colors") { Palette.DEFAULTS.forEach { add(it) } }
                put("colorDistance", Palette.MIN_DISTANCE)
            }.toString(),
        )
        if (phase != Phase.LOBBY) round?.let { connection.send(describe(it, isNew = false)) }
        if (phase == Phase.MATCH_OVER) results?.let(connection::send)
    }

    /** Finds a host among the players if nobody has the key. One who drops out of a round has until it ends to come back. */
    private fun passOnHosting() {
        if (hostKey != null) return
        val host = seats.find { it.isHost }
        val inRound = !paused && (phase == Phase.COUNTDOWN || phase == Phase.PLAYING)
        if (host != null && (host.online || inRound)) return
        val next = seats.find { it.online && !it.isBot } ?: return
        host?.isHost = false
        next.isHost = true
    }

    private fun takeFreeSeat(token: String, name: String, isHost: Boolean, favourite: String?): Seat? {
        val keptForHost = if (hostKey == null || isHost || seats.any { it.isHost }) 0 else 1
        val former = if (seats.size + keptForHost < Rules.MAX_PLAYERS) null else {
            seats.find { !it.online && (hostKey == null || !it.isHost) } ?: seats.findLast { it.isBot } ?: return null
        }
        if (former != null) seats -= former
        val id = former?.id ?: freeId()
        // Whoever takes over from the computer in the middle of a match gets its snake too, which has a colour already.
        val color = former?.takeIf { it.isBot && phase != Phase.LOBBY }?.color ?: favourite?.takeIf { isFree(it) } ?: unusedColor()
        return Seat(id, token, unusedName(name.ifEmpty { "Player $id" }), name.isNotEmpty(), isHost, color).also(::sitDown)
    }

    private fun freeId() = (1..Rules.MAX_PLAYERS).first { id -> seats.none { it.id == id } }

    private fun unusedColor() = Palette.DEFAULTS.first { isFree(it) && seats.none { seat -> seat.isBot && looksLike(seat, it) } }

    private fun sitDown(seat: Seat) {
        repeat(seats.maxOfOrNull { it.progress.size } ?: 0) { seat.progress += 0 }
        seats += seat
        seats.sortBy(Seat::id)
        yieldColors()
    }

    private fun addBot(level: BotLevel) {
        if (phase != Phase.LOBBY || seats.size == Rules.MAX_PLAYERS) return
        val name = BOT_NAMES.firstOrNull { name -> seats.none { it.name.equals(name, ignoreCase = true) } } ?: unusedName(BOT_NAMES.first())
        sitDown(Seat(freeId(), token = "", name, named = false, isHost = false, unusedColor(), level))
        broadcastState()
    }

    private fun bot(message: JsonObject) = message.number("id")?.let(::seat)?.takeIf { it.isBot && phase == Phase.LOBBY }

    private fun changeLevel(seat: Seat, level: BotLevel) {
        seat.bot = level
        broadcastState()
    }

    private fun removeBot(seat: Seat) {
        seats -= seat
        broadcastState()
    }

    private fun unusedName(name: String) =
        (sequenceOf(name) + generateSequence(2) { it + 1 }.map { "$name $it" }).first { it !in seats.map(Seat::name) }

    private fun looksLike(seat: Seat, color: String) = Palette.distance(seat.color, color) < Palette.MIN_DISTANCE

    /** For a person. In the lobby, the computer gives up its colours. */
    private fun isFree(color: String, seat: Seat? = null) =
        Palette.isColor(color) && seats.none { it !== seat && !(it.isBot && phase == Phase.LOBBY) && looksLike(it, color) }

    /** Gives every AI player another colour if a person has picked theirs. */
    private fun yieldColors() {
        if (phase != Phase.LOBBY) return
        for (bot in seats) if (bot.isBot && seats.any { !it.isBot && looksLike(it, bot.color) }) bot.color = unusedColor()
    }

    private fun pickColor(seat: Seat, color: String) {
        if (phase != Phase.LOBBY || !isFree(color, seat)) return
        seat.color = color
        yieldColors()
        broadcastState()
    }

    private fun setReady(seat: Seat, ready: Boolean) {
        if (phase == Phase.COUNTDOWN || phase == Phase.PLAYING) return
        seat.ready = ready
        broadcastState()
    }

    private fun everyoneIsReady() {
        for (seat in seats) seat.ready = seat.online
        broadcastState()
    }

    private fun choose(speed: String?, length: String?, off: List<String>?) {
        if (phase != Phase.LOBBY) return
        this.speed = Speed.entries.find { it.wireName == speed } ?: return
        this.length = MatchLength.entries.find { it.wireName == length } ?: return
        if (off != null) powerUps = PowerUp.entries.filter { it.wireName !in off }.toSet()
        broadcastState()
    }

    private fun turn(seat: Seat, direction: Int) {
        seat.turn = direction
        // Someone who has just got a snake from the computer steers it from their first turn on.
        if (direction != 0 && pilots.remove(seat.id) != null) broadcastState()
        if (seat.id !in pilots) round?.steer(seat.id, direction)
    }

    private fun startMatch() {
        seats.removeAll { !it.online }
        for (seat in seats) {
            seat.score = 0
            seat.stats = PlayerStats()
            seat.progress.clear()
        }
        roundNumber = 0
        winner = 0
        results = null
        target = pointsToWin()
        startRound()
    }

    private fun pointsToWin() = length.pointsPerOpponent * (seats.count { it.online } - 1)

    private fun startRound() {
        for (seat in seats) seat.ready = false
        val players = seats.filter { it.online }
        val round = Round(starts(players.map { it.id }), speed, powerUps, random)
        pilots.clear()
        for (seat in players) seat.bot?.let { pilots[seat.id] = Pilot(it, random) } ?: round.steer(seat.id, seat.turn)
        this.round = round
        roundNumber++
        waiting = false
        someoneCrashed = false
        phase = Phase.COUNTDOWN
        ticksLeft = Rules.COUNTDOWN_TICKS
        broadcast(describe(round, isNew = true))
        broadcastState()
    }

    private fun play() {
        val round = round ?: return
        var steps = if (isLeftToBots) FAST_FORWARD else 1
        while (steps-- > 0 && phase == Phase.PLAYING) step(round)
        tellMoves()
    }

    /** Nobody wants to wait long for snakes that no person steers. */
    private val isLeftToBots get() = phase == Phase.PLAYING && round?.snakes?.none { it.alive && seat(it.id)?.isBot != true } == true

    private fun step(round: Round) {
        val moving = round.snakes.filter { it.alive }
        // Decided only now, so whoever drops out during a pause or countdown has until it ends to come back.
        for (snake in moving) if (seats.none { it.id == snake.id && it.online }) round.kill(snake.id)
        for (snake in moving) pilots[snake.id]?.let { round.steer(snake.id, it.steer(round, snake)) }
        val itemsBefore = round.items
        val effectsBefore = round.snakes.sumOf { it.effects.size }
        val crashes = round.step()
        moving.mapTo(moves, ::describeMove)
        for (pick in round.picks) broadcast(describe(pick))
        for (erasure in round.erasures) broadcast(describe(erasure))
        for (item in round.items - itemsBefore.toSet()) broadcast(announce(item))
        if (crashes.isNotEmpty()) score(crashes, round)
        // Something wore off, unless it was replaced by what was picked up.
        val effectsChanged = round.picks.isNotEmpty() || round.snakes.sumOf { it.effects.size } != effectsBefore
        if (crashes.isNotEmpty() || effectsChanged) broadcastState()
        if (phase == Phase.MATCH_OVER) {
            // Beating nobody but the computer is no record.
            if (seats.count { !it.isBot } > 1) records.add(seats.filter { it.named }.map { MatchResult(it.name, it.id == winner, it.stats) })
        }
    }

    private fun score(crashes: List<Crash>, round: Round) {
        broadcast(describe(crashes))
        for (crash in crashes) {
            seat(crash.id)?.stats?.add(crash, first = !someoneCrashed)
            if (crash.cause == CrashCause.LINE) seat(crash.by)?.let { it.stats.trapped++ }
        }
        someoneCrashed = true
        if (target > 0) {
            for (snake in round.snakes) if (snake.alive) seat(snake.id)?.let { it.score += crashes.size }
        }
        if (round.isOver) finishRound(round)
    }

    private fun seat(id: Int) = seats.find { it.id == id }

    private fun finishRound(round: Round) {
        for (snake in round.snakes) {
            val stats = seat(snake.id)?.stats ?: continue
            stats.gaps += snake.gaps
            stats.addLine(snake.travelled)
            if (snake.alive) stats.roundsWon++
        }
        for (seat in seats) seat.progress += seat.score

        val best = seats.maxOf { it.score }
        val leader = seats.singleOrNull { it.score == best }
        if (target > 0 && best >= target && leader != null) {
            winner = leader.id
            phase = Phase.MATCH_OVER
            results = describeResults().also(::broadcast)
        } else {
            phase = Phase.ROUND_OVER
            ticksLeft = Rules.ROUND_OVER_TICKS
        }
    }

    private fun nextRoundOnceEveryoneIsReady() {
        val online = seats.filter { it.online }
        val tooFew = online.all { it.isBot } || online.size < if (target > 0) 2 else 1
        if (tooFew != waiting) {
            waiting = tooFew
            broadcastState()
        }
        when {
            tooFew -> if (ticksLeft <= -Rules.RECONNECT_TICKS) backToLobby()
            !online.all { it.ready } -> ticksLeft = 0 // Whoever drops out later still has all the time to come back.
            target == 0 && online.size > 1 -> startMatch()
            else -> startRound()
        }
    }

    private fun backToLobby() {
        // Whoever was ready for another match still is, but not whoever was ready for another round.
        if (phase != Phase.MATCH_OVER) for (seat in seats) seat.ready = false
        phase = Phase.LOBBY
        round = null
        waiting = false
        pausedByHost = false
        seats.removeAll { !it.online }
        broadcastState()
    }

    private fun broadcast(text: String) {
        tellMoves() // What happened there makes no sense before.
        for (seat in seats) seat.connection?.send(text)
        for (screen in screens) screen.send(text)
    }

    /** [id, x, y, width] for every snake that moved. Sent 60 times a second, so it is built by hand. */
    private fun tellMoves() {
        if (moves.isEmpty()) return
        val text = moves.joinToString(",", """{"t":"f","s":[""", "]}")
        moves.clear()
        broadcast(text)
    }

    private fun broadcastState() {
        passOnHosting()
        broadcast(describeState())
    }

    private fun describeState() =
        buildJsonObject {
            put("t", "state")
            put("phase", phase.wireName)
            put("paused", paused)
            put("tvAway", hostAway && hostKey == null)
            put("waiting", waiting)
            put("fast", isLeftToBots)
            put("count", if (phase == Phase.COUNTDOWN) (ticksLeft + Rules.TICKS_PER_SECOND - 1) / Rules.TICKS_PER_SECOND else 0)
            put("round", roundNumber)
            put("target", if (phase == Phase.LOBBY) maxOf(0, pointsToWin()) else target)
            put("speed", speed.wireName)
            put("length", length.wireName)
            putJsonArray("off") { for (kind in PowerUp.entries) if (kind !in powerUps) add(kind.wireName) }
            put("winner", if (phase == Phase.MATCH_OVER) winner else 0)
            putJsonArray("players") {
                for (seat in seats) addJsonObject {
                    val snake = round?.snakes?.find { it.id == seat.id && it.alive }
                    put("id", seat.id)
                    put("name", seat.name)
                    put("color", seat.color)
                    put("score", seat.score)
                    put("host", seat.isHost)
                    put("online", seat.online)
                    put("ready", seat.ready)
                    put("bot", seat.bot?.wireName.orEmpty())
                    put("autopilot", !seat.isBot && seat.id in pilots)
                    put("alive", snake != null)
                    putJsonArray("effects") { if (round?.isOver == false) snake?.let { addEffects(it) } }
                }
            }
        }.toString()

    /** As [kind, ticks left]. */
    private fun JsonArrayBuilder.addEffects(snake: Snake) {
        for ((kind, ticks) in snake.effects) addJsonArray {
            add(kind.wireName)
            add(ticks)
        }
    }

    /** Snakes as [id, x, y, angle, [x, y, width, x, y, width, ...], color], see [width]. */
    private fun describe(round: Round, isNew: Boolean) = buildJsonObject {
        put("t", "round")
        put("n", roundNumber)
        put("new", isNew)
        putJsonArray("snakes") {
            for (snake in round.snakes) add(
                buildJsonArray {
                    add(snake.id)
                    add(tenths(snake.x))
                    add(tenths(snake.y))
                    add(snake.angle)
                    add(
                        buildJsonArray {
                            for (point in snake.path) {
                                add(tenths(point.x))
                                add(tenths(point.y))
                                add(width(point.pen, point.radius))
                            }
                        },
                    )
                    add(seat(snake.id)?.color ?: Palette.DEFAULTS.first())
                },
            )
        }
        putJsonArray("items") { round.items.forEach { add(describe(it)) } }
    }.toString()

    /** As [id, kind, x, y]. */
    private fun describe(item: Item) = buildJsonArray {
        add(item.id)
        add(item.kind.wireName)
        add(tenths(item.x))
        add(tenths(item.y))
    }

    private fun announce(item: Item) = buildJsonObject {
        put("t", "item")
        put("i", describe(item))
    }.toString()

    private fun describe(pick: Pick) = buildJsonObject {
        put("t", "pick")
        put("by", pick.by)
        put("item", pick.item.id)
        put("kind", pick.kind.wireName)
        put("target", pick.target.wireName)
    }.toString()

    private fun describe(erasure: Erasure) = buildJsonObject {
        put("t", "erase")
        put("by", erasure.by)
        put("x", tenths(erasure.x))
        put("y", tenths(erasure.y))
        put("r", erasure.radius)
    }.toString()

    /** Crashes as [id, cause, id of the other snake or 0]. */
    private fun describe(crashes: List<Crash>) = buildJsonObject {
        put("t", "crash")
        putJsonArray("s") {
            for (crash in crashes) addJsonArray {
                add(crash.id)
                add(crash.cause.wireName)
                add(crash.by)
            }
        }
    }.toString()

    /** Names and colours too, because a seat can go to someone else while the results are still on screen. */
    private fun describeResults(): String {
        val titles = awardTitles(seats.associate { it.id to it.stats })
        return buildJsonObject {
            put("t", "results")
            putJsonArray("players") {
                for (seat in seats) addJsonObject {
                    put("id", seat.id)
                    put("name", seat.name)
                    put("color", seat.color)
                    put("score", seat.score)
                    put("title", titles.getValue(seat.id).wireName)
                    put("roundsWon", seat.stats.roundsWon)
                    put("trapped", seat.stats.trapped)
                    put("gaps", seat.stats.gaps)
                    put("walls", seat.stats.walls)
                    put("ownLine", seat.stats.ownLine)
                    put("otherLines", seat.stats.otherLines)
                    put("firstOut", seat.stats.firstOut)
                    put("drawn", seat.stats.drawn.roundToInt())
                    putJsonArray("progress") { seat.progress.forEach { add(it) } }
                }
            }
        }.toString()
    }

    private fun describeMove(snake: Snake) = "[${snake.id},${tenths(snake.x)},${tenths(snake.y)},${width(snake.pen, snake.radius)}]"

    /** Half the width of a line, or 0 in a gap. */
    private fun width(pen: Boolean, radius: Float) = if (pen) tenths(radius) else 0f

    private fun tenths(value: Float) = (value * 10).roundToInt() / 10f

    private companion object {
        const val MAX_NAME_LENGTH = 12
        val BOT_NAMES = listOf("Chip", "Pixel", "Turbo", "Gizmo", "Bolt")

        /** How many steps at once, when only AI players are left. */
        const val FAST_FORWARD = 3
    }
}

private fun parse(text: String): JsonObject? = try {
    Json.parseToJsonElement(text) as? JsonObject
} catch (_: IllegalArgumentException) {
    null
}

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.number(key: String): Int? = (get(key) as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
private fun JsonObject.level(): BotLevel? = text("level").let { name -> BotLevel.entries.find { it.wireName == name } }
private fun JsonObject.texts(key: String): List<String>? = (get(key) as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
private fun JsonObject.flag(key: String): Boolean? = (get(key) as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
