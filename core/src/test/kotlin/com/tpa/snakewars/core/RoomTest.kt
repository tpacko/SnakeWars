package com.tpa.snakewars.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.random.Random

private const val HOST_KEY = "secret"

class RoomTest {
    /**
     * Everyone heads east on their own lane. The higher the id, the closer to the wall, so left alone
     * the last player crashes first and player 1 always wins.
     */
    private val lanes: (List<Int>) -> List<Start> = { ids -> ids.map { Start(it, 600f + 200f * it, 100f * it, 0f) } }
    private var room = Room(HOST_KEY, powerUps = emptySet(), starts = lanes)

    private val everyone = mutableListOf<Player>()

    private inner class Player(val name: String, val token: String = name, val host: Boolean = false) : Connection {
        val messages = mutableListOf<JsonObject>()
        var closed = false

        /** Whether this player taps the screen after every round, as soon as it is over. */
        var taps = true

        init {
            everyone += this
        }

        fun tapWhenAsked() {
            val state = messages.lastOrNull { it.text("t") == "state" } ?: return
            if (taps && state.text("phase") == "roundOver" && !state.player(id).flag("ready")) ready()
        }

        override fun send(text: String) {
            messages += Json.parseToJsonElement(text).jsonObject
        }

        override fun close() {
            closed = true
        }

        fun join() = apply {
            say(if (host) """{"t":"join","token":"$token","name":"$name","host":"$HOST_KEY"}""" else """{"t":"join","token":"$token","name":"$name"}""")
        }

        fun say(text: String) = room.receive(this, text)
        fun leave() = room.disconnected(this)
        fun ofType(type: String) = messages.filter { it.text("t") == type }
        val id get() = ofType("welcome").last().int("id")
        val state get() = ofType("state").last()
        val phase get() = state.text("phase")
    }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int
    private fun JsonObject.flag(key: String) = getValue(key).jsonPrimitive.boolean
    private val JsonObject.players get() = getValue("players").jsonArray.map { it.jsonObject }
    private fun JsonObject.player(id: Int) = players.first { it.int("id") == id }
    private fun JsonObject.scores() = players.associate { it.int("id") to it.int("score") }
    private fun JsonArray.number(index: Int) = this[index].jsonPrimitive.float

    private fun host() = Player("Host", host = true).join()
    private fun guest(name: String) = Player(name).join()
    private fun tick(times: Int) = repeat(times) {
        everyone.forEach { it.tapWhenAsked() }
        room.tick()
    }
    private fun Player.tickUntil(phase: String, maxTicks: Int = 3000) {
        repeat(maxTicks) { if (this.phase == phase) return; tick(1) }
        assertEquals(phase, this.phase)
    }

    private fun Player.start() = say("""{"t":"start"}""")

    @Test
    fun everyoneSeesWhoIsInTheLobby() {
        val host = host()
        val ann = guest("Ann")
        assertEquals(listOf("Host", "Ann"), host.state.players.map { it.text("name") })
        assertEquals(host.state, ann.state)
        assertEquals("lobby", ann.phase)
        assertNotEquals(host.id, ann.id)
    }

    @Test
    fun welcomeTellsWhetherYouAreTheHost() {
        assertTrue(host().ofType("welcome").single().flag("host"))
        assertFalse(guest("Ann").ofType("welcome").single().flag("host"))
    }

    @Test
    fun aWrongHostKeyDoesNotMakeYouTheHost() {
        val cheat = Player("Eve")
        cheat.say("""{"t":"join","token":"e","name":"Eve","host":"guess"}""")
        assertFalse(cheat.ofType("welcome").single().flag("host"))
    }

    @Test
    fun aSixthPlayerIsToldTheGameIsFull() {
        host()
        repeat(4) { guest("G$it") }
        val late = guest("Late")
        assertEquals(1, late.ofType("full").size)
        assertTrue(late.closed)
        assertEquals(0, late.ofType("welcome").size)
    }

    @Test
    fun aSeatIsAlwaysKeptForTheHost() {
        repeat(4) { guest("G$it") }
        assertEquals(1, guest("G5").ofType("full").size)
        assertEquals(1, host().ofType("welcome").size)
    }

    @Test
    fun namesAreTrimmedShortenedAndNeverBlank() {
        val host = host()
        guest("   Bartholomew the Great  ")
        Player("  ", token = "blank").join()
        assertEquals(listOf("Host", "Bartholomew", "Player 3"), host.state.players.map { it.text("name") })
    }

    @Test
    fun nonsenseFromAPlayerIsIgnored() {
        val host = host()
        for (junk in listOf("", "hello", "[]", "{}", """{"t":5}""", """{"t":"turn"}""", """{"t":"turn","d":"x"}""", """{"t":["a"]}""", """{"t":"join"}""")) host.say(junk)
        assertEquals("lobby", host.phase)
        assertEquals(1, host.state.players.size)
    }

    @Test
    fun leavingTheLobbyFreesTheSeat() {
        val host = host()
        guest("Ann").leave()
        assertEquals(listOf("Host"), host.state.players.map { it.text("name") })
    }

    @Test
    fun onlyTheHostCanStart() {
        val host = host()
        val ann = guest("Ann")
        ann.start()
        assertEquals("lobby", host.phase)
        host.start()
        assertEquals("countdown", ann.phase)
        assertEquals(2, ann.ofType("round").single().getValue("snakes").jsonArray.size)
    }

    @Test
    fun snakesWaitForTheCountdown() {
        val host = host()
        guest("Ann")
        host.start()
        assertTrue(room.isRunning)
        assertEquals(3, host.state.int("count"))
        tick(Rules.COUNTDOWN_TICKS - 1)
        assertEquals(1, host.state.int("count"))
        assertEquals(0, host.ofType("f").size)
        tick(11)
        assertEquals("playing", host.phase)
        assertEquals(10, host.ofType("f").size)
        val snake = host.ofType("f").last().getValue("s").jsonArray[0].jsonArray
        assertEquals(800f + 10 * Rules.STEP, snake.number(1), 0.1f)
    }

    @Test
    fun turningSteersYourOwnSnakeOnly() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        host.tickUntil("playing")
        ann.say("""{"t":"turn","d":1}""")
        tick(20)
        val (hosts, anns) = host.ofType("f").last().getValue("s").jsonArray.map { it.jsonArray }
        assertEquals(100f, hosts.number(2), 0.1f)
        assertTrue(anns.number(2) > 205f)
    }

    @Test
    fun aSideHeldBeforeTheRoundBeginsStillCounts() {
        val host = host()
        guest("Ann")
        host.say("""{"t":"turn","d":1}""")
        host.start()
        host.tickUntil("playing")
        tick(20)
        assertTrue(host.ofType("f").last().getValue("s").jsonArray[0].jsonArray.number(2) > 105f)
    }

    @Test
    fun everySurvivorScoresWhenSomeoneCrashes() {
        val host = host()
        guest("Ann")
        guest("Bob")
        host.start()
        host.tickUntil("playing")
        while (host.state.player(3).flag("alive")) room.tick()
        assertEquals(mapOf(1 to 1, 2 to 1, 3 to 0), host.state.scores())
        assertEquals("playing", host.phase)
        host.tickUntil("roundOver")
        assertEquals(mapOf(1 to 2, 2 to 1, 3 to 0), host.state.scores())
    }

    // ---- between rounds

    /** Everyone has finished a round, but nobody has tapped the screen yet. */
    private fun afterARound(vararg players: Player) {
        for (player in players) player.taps = false
        players.first().start()
        players.first().tickUntil("roundOver")
        assertEquals(emptyList<String>(), players.first().state.ready())
    }

    @Test
    fun theNextRoundStartsOnceEveryoneIsReady() {
        val host = host()
        val ann = guest("Ann")
        afterARound(host, ann)
        tick(2 * Rules.RECONNECT_TICKS)
        ann.ready()
        assertEquals(listOf("Ann"), host.state.ready())
        tick(100)
        assertEquals("the board stays as it is", 1, host.ofType("round").size)
        assertEquals("roundOver", host.phase)

        host.ready()
        tick(1)
        assertEquals("countdown", host.phase)
        assertEquals(2, host.state.int("round"))
        assertTrue(host.state.players.all { it.flag("alive") })
        assertEquals("asked again after this round", emptyList<String>(), host.state.ready())
    }

    @Test
    fun theLastCrashCanBeSeenHoweverQuicklyEveryoneTaps() {
        val host = host()
        val ann = guest("Ann")
        afterARound(host, ann)
        ann.ready()
        host.ready()
        tick(Rules.ROUND_OVER_TICKS - 1)
        assertEquals("roundOver", host.phase)
        tick(1)
        assertEquals("countdown", host.phase)
    }

    @Test
    fun nobodyWaitsForSomeoneWhoLeft() {
        val host = host()
        val ann = guest("Ann")
        val bob = guest("Bob")
        afterARound(host, ann, bob)
        host.ready()
        bob.ready()
        tick(Rules.ROUND_OVER_TICKS)
        assertEquals("roundOver", host.phase)
        ann.leave()
        tick(1)
        assertEquals("countdown", host.phase)
    }

    @Test
    fun onlyTheHostCanGoOnWithoutTheOthers() {
        val host = host()
        val ann = guest("Ann")
        val bob = guest("Bob")
        afterARound(host, ann, bob)
        val scores = host.state.scores()
        ann.start()
        tick(Rules.ROUND_OVER_TICKS)
        assertEquals("roundOver", host.phase)
        host.start()
        tick(1)
        assertEquals("countdown", host.phase)
        assertEquals("still the same match", 2, host.state.int("round"))
        assertEquals(scores, host.state.scores())
    }

    @Test
    fun aDroppedPlayerHasTimeToReturnHoweverLongTheOthersWaited() {
        val host = host()
        val ann = guest("Ann")
        afterARound(host, ann)
        host.ready()
        tick(2 * Rules.RECONNECT_TICKS)
        ann.leave()
        tick(Rules.RECONNECT_TICKS / 2)
        assertEquals("roundOver", host.phase)
        assertTrue(host.state.flag("waiting"))
        val back = Player("Ann", token = ann.token).join()
        back.taps = false
        tick(1)
        assertFalse(host.state.flag("waiting"))
        assertEquals("roundOver", host.phase)
        back.ready()
        tick(1)
        assertEquals("countdown", host.phase)
    }

    @Test
    fun beingReadyForARoundIsNotBeingReadyForAnotherMatch() {
        val host = host()
        val ann = guest("Ann")
        afterARound(host, ann)
        ann.ready()
        host.say("""{"t":"stop"}""")
        assertEquals("lobby", host.phase)
        assertEquals(emptyList<String>(), host.state.ready())
    }

    @Test
    fun practisingAloneGoesOnAfterATapToo() {
        val host = host()
        afterARound(host)
        tick(1000)
        assertEquals("roundOver", host.phase)
        host.ready()
        tick(1)
        assertEquals("countdown", host.phase)
    }

    @Test
    fun firstToTheTargetWinsTheMatch() {
        val host = host()
        guest("Ann")
        host.start()
        assertEquals(5, host.state.int("target"))
        host.tickUntil("matchOver", 20_000)
        assertEquals(mapOf(1 to 5, 2 to 0), host.state.scores())
        assertEquals(1, host.state.int("winner"))
        assertEquals(5, host.state.int("round"))
        assertFalse(room.isRunning)
    }

    @Test
    fun aTieAtTheTargetPlaysOn() {
        // Player 3 always crashes first. 1 and 2 take turns winning for six rounds, crash together
        // in the seventh to stand level on the target of 10, and 1 wins the eighth.
        var round = 0
        room = Room(HOST_KEY, powerUps = emptySet()) { ids ->
            round++
            ids.map { id ->
                val x = when {
                    id == 3 -> 1500f
                    round == 7 -> 1200f
                    round == 8 -> if (id == 1) 800f else 1200f
                    else -> if (id == 1 + round % 2) 800f else 1200f
                }
                Start(id, x, 100f * id, 0f)
            }
        }
        val host = host()
        guest("Ann")
        guest("Bob")
        host.start()
        assertEquals(10, host.state.int("target"))
        repeat(6) { host.tickUntil("roundOver"); host.tickUntil("countdown") }
        host.tickUntil("roundOver")
        assertEquals(mapOf(1 to 10, 2 to 10, 3 to 0), host.state.scores())
        host.tickUntil("matchOver")
        assertEquals(8, host.state.int("round"))
        assertEquals(1, host.state.int("winner"))
    }

    @Test
    fun theHostCanPlayAgainWithFreshScores() {
        val host = host()
        guest("Ann")
        host.start()
        host.tickUntil("matchOver", 20_000)
        host.start()
        assertEquals("countdown", host.phase)
        assertEquals(mapOf(1 to 0, 2 to 0), host.state.scores())
        assertEquals(1, host.state.int("round"))
    }

    @Test
    fun theHostCanStopTheMatch() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        host.tickUntil("playing")
        ann.say("""{"t":"stop"}""")
        assertEquals("playing", ann.phase)
        host.say("""{"t":"stop"}""")
        assertEquals("lobby", ann.phase)
        assertFalse(room.isRunning)
    }

    @Test
    fun droppingOutCrashesYourSnakeButKeepsYourSeat() {
        val host = host()
        val ann = guest("Ann")
        guest("Bob")
        host.start()
        host.tickUntil("playing")
        ann.leave()
        tick(1)
        assertFalse(host.state.player(2).flag("alive"))
        assertFalse(host.state.player(2).flag("online"))
        assertEquals(mapOf(1 to 1, 2 to 0, 3 to 1), host.state.scores())
        assertEquals("playing", host.phase)
    }

    @Test
    fun comingBackRestoresYourSeatAndScore() {
        val host = host()
        val ann = guest("Ann")
        guest("Bob")
        host.start()
        host.tickUntil("roundOver")
        assertEquals(1, host.state.player(2).int("score"))
        ann.leave()
        val back = Player("Ann", token = ann.token).join()
        assertEquals(ann.id, back.id)
        assertEquals(1, back.state.player(back.id).int("score"))
        assertEquals(3, back.state.players.size)
    }

    @Test
    fun comingBackInANewTabWithTheSameNameRestoresYourSeat() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        host.tickUntil("playing")
        ann.leave()
        assertEquals(ann.id, Player("Ann", token = "another").join().id)
        assertEquals(2, host.state.players.size)
    }

    @Test
    fun aSecondPlayerWithTheSameNameGetsTheirOwnSeat() {
        host()
        val ann = guest("Ann")
        assertNotEquals(ann.id, Player("Ann", token = "another").join().id)
    }

    @Test
    fun reconnectingBeforeTheOldLinkDiesKeepsTheSnakeAlive() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        host.tickUntil("playing")
        val again = Player("Ann", token = ann.token).join()
        assertTrue(ann.closed)
        ann.leave()
        tick(1)
        assertTrue(host.state.player(again.id).flag("alive"))
        assertTrue(host.state.player(again.id).flag("online"))
    }

    @Test
    fun comingBackDuringAPauseKeepsTheSnakeAlive() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        host.tickUntil("playing")
        room.setPaused(true)
        ann.leave()
        Player("Ann", token = ann.token).join()
        room.setPaused(false)
        host.tickUntil("playing")
        tick(5)
        assertEquals("playing", host.phase)
        assertTrue(host.state.player(ann.id).flag("alive"))
    }

    @Test
    fun comingBackDuringTheCountdownKeepsTheSnakeAlive() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        ann.leave()
        tick(30)
        Player("Ann", token = ann.token).join()
        host.tickUntil("playing")
        tick(5)
        assertEquals("playing", host.phase)
        assertTrue(host.state.player(ann.id).flag("alive"))
    }

    @Test
    fun leavingDuringTheCountdownForGoodCrashesAtTheStart() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        ann.leave()
        host.tickUntil("playing")
        tick(1)
        assertFalse(host.state.player(ann.id).flag("alive"))
        assertEquals("roundOver", host.phase)
    }

    @Test
    fun aLateJoinerSeesTheRoundAndPlaysTheNextOne() {
        val host = host()
        guest("Ann")
        host.start()
        host.tickUntil("playing")
        tick(30)
        val late = guest("Late")
        val snakes = late.ofType("round").single().getValue("snakes").jsonArray
        assertEquals(2, snakes.size)
        // [id, x, y, angle, [x, y, pen, x, y, pen, ...]] with the start and one point per tick.
        assertEquals(31 * 3, snakes[0].jsonArray[4].jsonArray.size)
        assertFalse(late.state.player(late.id).flag("alive"))
        host.tickUntil("roundOver")
        host.tickUntil("countdown")
        assertTrue(late.state.player(late.id).flag("alive"))
        assertEquals(0, late.state.player(late.id).int("score"))
    }

    @Test
    fun theHostCanPractiseAlone() {
        val host = host()
        host.start()
        assertEquals(0, host.state.int("target"))
        host.tickUntil("roundOver")
        assertEquals(mapOf(1 to 0), host.state.scores())
        host.tickUntil("countdown")
        assertEquals(2, host.state.int("round"))
    }

    @Test
    fun practiceTurnsIntoAMatchWhenSomeoneJoins() {
        val host = host()
        host.start()
        host.tickUntil("playing")
        guest("Ann")
        host.tickUntil("roundOver")
        host.tickUntil("countdown")
        assertEquals(5, host.state.int("target"))
        assertEquals(1, host.state.int("round"))
    }

    @Test
    fun aMatchWaitsForADroppedPlayerThenGivesUp() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        host.tickUntil("playing")
        ann.leave()
        host.tickUntil("roundOver")
        tick(Rules.ROUND_OVER_TICKS + 60)
        assertEquals("roundOver", host.phase)
        assertTrue(host.state.flag("waiting"))
        host.tickUntil("lobby", Rules.RECONNECT_TICKS)
        assertEquals("the empty seat is gone", 1, host.state.players.size)
    }

    @Test
    fun aMatchContinuesWhenTheDroppedPlayerReturnsInTime() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        host.tickUntil("playing")
        ann.leave()
        host.tickUntil("roundOver")
        tick(Rules.ROUND_OVER_TICKS + 60)
        Player("Ann", token = ann.token).join()
        tick(1)
        assertEquals("countdown", host.phase)
        assertFalse(host.state.flag("waiting"))
    }

    @Test
    fun pausingFreezesTheRoundAndResumingCountsDownFirst() {
        val host = host()
        guest("Ann")
        host.start()
        host.tickUntil("playing")
        tick(10)
        room.setPaused(true)
        assertTrue(host.state.flag("paused"))
        assertFalse(room.isRunning)
        tick(500)
        assertEquals(10, host.ofType("f").size)
        room.setPaused(false)
        assertFalse(host.state.flag("paused"))
        assertEquals("countdown", host.phase)
        host.tickUntil("playing")
        tick(1)
        assertEquals(11, host.ofType("f").size)
        assertEquals("still the same round", 1, host.ofType("round").size)
    }

    @Test
    fun pausingInTheLobbyChangesNothing() {
        val host = host()
        room.setPaused(true)
        room.setPaused(false)
        assertEquals("lobby", host.phase)
        assertNull(host.ofType("round").firstOrNull())
    }

    // ---- colours

    private fun JsonObject.colors() = players.associate { it.text("name") to it.text("color") }
    private fun Player.pick(color: String) = say("""{"t":"color","c":"$color"}""")

    @Test
    fun everyoneGetsTheirOwnColour() {
        val host = host()
        repeat(4) { guest("G$it") }
        assertEquals(Palette.DEFAULTS.take(5), host.state.players.map { it.text("color") })
    }

    @Test
    fun aFavouriteColourIsGivenIfItIsFree() {
        val host = host()
        val (first, second, third) = Palette.DEFAULTS
        Player("Ann").say("""{"t":"join","token":"a","name":"Ann","color":"#3fe0d2"}""")
        Player("Bob").say("""{"t":"join","token":"b","name":"Bob","color":"#40e0d0"}""")
        Player("Cid").say("""{"t":"join","token":"c","name":"Cid","color":7}""")
        assertEquals(mapOf("Host" to first, "Ann" to "#3fe0d2", "Bob" to second, "Cid" to third), host.state.colors())
    }

    @Test
    fun anyColourCanBePickedInTheLobby() {
        val host = host()
        val ann = guest("Ann")
        ann.pick("#3fe0d2")
        assertEquals("#3fe0d2", host.state.colors()["Ann"])
        ann.pick("#40e0d0")
        assertEquals("a shade next to their own is fine", "#40e0d0", host.state.colors()["Ann"])
    }

    @Test
    fun aColourLikeSomeoneElsesChangesNothing() {
        val host = host()
        val ann = guest("Ann")
        val before = host.state.colors()
        ann.pick(Palette.DEFAULTS[0])
        ann.pick("#fff070")
        assertEquals(before, host.state.colors())
    }

    @Test
    fun onlyRealColoursAreAccepted() {
        val host = host()
        val ann = guest("Ann")
        val before = host.state.colors()
        for (bad in listOf("", "red", "#3fe", "#3FE0D2", "#3fe0d2;x", "url(//evil)", "3fe0d2")) ann.pick(bad)
        ann.say("""{"t":"color","c":3}""")
        assertEquals(before, host.state.colors())
    }

    @Test
    fun aNewcomerGetsAColourWhateverTheOthersPicked() {
        val host = host()
        val others = listOf(host) + List(3) { guest("G$it") }
        // Each of them sits between or right next to the colours that are given out.
        others.zip(listOf("#fff27a", "#f36d38", "#58bbff", "#fdfdfd")).forEach { (player, color) -> player.pick(color) }
        assertEquals(listOf("#fff27a", "#f36d38", "#58bbff", "#fdfdfd"), host.state.players.map { it.text("color") })
        guest("Late")
        assertEquals("#ff7fd0", host.state.colors()["Late"])
    }

    @Test
    fun playersLearnWhichColoursAreGivenOutAndHowCloseTheyMayBe() {
        val welcome = host().ofType("welcome").single()
        assertEquals(Palette.DEFAULTS, welcome.getValue("colors").jsonArray.map { it.jsonPrimitive.content })
        assertEquals(Palette.MIN_DISTANCE, welcome.getValue("colorDistance").jsonPrimitive.content.toFloat(), 0f)
    }

    @Test
    fun coloursStayPutDuringAMatch() {
        val host = host()
        guest("Ann")
        host.start()
        host.pick("#3fe0d2")
        assertEquals(Palette.DEFAULTS[0], host.state.colors()["Host"])
        assertEquals(Palette.DEFAULTS[0], host.ofType("round").single().getValue("snakes").jsonArray[0].jsonArray[5].jsonPrimitive.content)
    }

    // ---- ready

    private fun Player.ready(on: Boolean = true) = say("""{"t":"ready","on":$on}""")
    private fun JsonObject.ready() = players.filter { it.flag("ready") }.map { it.text("name") }

    @Test
    fun guestsSayWhetherTheyAreReady() {
        val host = host()
        val ann = guest("Ann")
        guest("Bob")
        assertEquals(emptyList<String>(), host.state.ready())
        ann.ready()
        assertEquals(listOf("Ann"), host.state.ready())
        ann.ready(false)
        assertEquals(emptyList<String>(), host.state.ready())
    }

    @Test
    fun theHostCanStartWithoutWaitingForAnyone() {
        val host = host()
        guest("Ann").ready()
        guest("Bob")
        host.start()
        assertEquals("countdown", host.phase)
    }

    @Test
    fun everyMatchAsksAgainWhoIsReady() {
        val host = host()
        val ann = guest("Ann")
        ann.ready()
        host.choose("normal", "short")
        host.start()
        assertEquals(emptyList<String>(), host.state.ready())
        host.tickUntil("playing")
        ann.ready()
        assertEquals("nothing to be ready for in the middle of a match", emptyList<String>(), host.state.ready())

        host.tickUntil("matchOver", 20_000)
        ann.ready()
        assertEquals("for another match", listOf("Ann"), host.state.ready())
        host.say("""{"t":"stop"}""")
        assertEquals("still ready in the lobby", listOf("Ann"), host.state.ready())
    }

    @Test
    fun whoeverDropsOutIsNotReady() {
        val host = host()
        val ann = guest("Ann")
        host.choose("normal", "short")
        host.start()
        host.tickUntil("matchOver", 20_000)
        ann.ready()
        room.disconnected(ann)
        assertEquals(emptyList<String>(), host.state.ready())
    }

    // ---- settings

    private fun Player.choose(speed: String, length: String) = say("""{"t":"settings","speed":"$speed","length":"$length"}""")

    @Test
    fun theHostChoosesSpeedAndLength() {
        val host = host()
        val ann = guest("Ann")
        assertEquals("normal" to "normal", ann.state.text("speed") to ann.state.text("length"))
        host.choose("fast", "short")
        assertEquals("fast" to "short", ann.state.text("speed") to ann.state.text("length"))
        host.start()
        assertEquals(3, ann.state.int("target"))
        host.tickUntil("playing")
        tick(10)
        val snake = host.ofType("f").last().getValue("s").jsonArray[0].jsonArray
        assertEquals(800f + 10 * Rules.STEP * 1.35f, snake.number(1), 0.1f)
    }

    @Test
    fun theLobbyTellsHowManyPointsWillWin() {
        val host = host()
        assertEquals("there is nothing to win alone", 0, host.state.int("target"))
        val ann = guest("Ann")
        assertEquals(5, host.state.int("target"))
        host.choose("normal", "long")
        assertEquals(10, host.state.int("target"))
        ann.leave()
        assertEquals(0, host.state.int("target"))
    }

    @Test
    fun nobodyElseCanChangeTheSettings() {
        val host = host()
        guest("Ann").choose("fast", "long")
        assertEquals("normal", host.state.text("speed"))
    }

    @Test
    fun settingsAreLockedDuringAMatchAndNonsenseIsIgnored() {
        val host = host()
        guest("Ann")
        host.choose("warp", "short")
        host.say("""{"t":"settings"}""")
        assertEquals("normal" to "normal", host.state.text("speed") to host.state.text("length"))
        host.start()
        host.choose("slow", "long")
        assertEquals("normal" to "normal", host.state.text("speed") to host.state.text("length"))
    }

    // ---- pause menu

    private fun Player.pause(on: Boolean) = say("""{"t":"pause","on":$on}""")

    @Test
    fun theHostCanPauseAndResume() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        host.tickUntil("playing")
        ann.pause(true)
        assertFalse(host.state.flag("paused"))
        host.pause(true)
        assertTrue(ann.state.flag("paused"))
        assertFalse(room.isRunning)
        host.pause(false)
        assertFalse(ann.state.flag("paused"))
        assertEquals("countdown", ann.phase)
        assertEquals(3, ann.state.int("count"))
    }

    @Test
    fun resumingDuringACountdownStartsItAgain() {
        val host = host()
        guest("Ann")
        host.start()
        tick(Rules.COUNTDOWN_TICKS - 5)
        host.pause(true)
        host.pause(false)
        tick(Rules.COUNTDOWN_TICKS - 1)
        assertEquals("countdown", host.phase)
    }

    @Test
    fun comingBackToTheAppDoesNotCloseThePauseMenu() {
        val host = host()
        guest("Ann")
        host.start()
        host.tickUntil("playing")
        host.pause(true)
        room.setPaused(true)
        room.setPaused(false)
        assertTrue(host.state.flag("paused"))
        assertFalse(room.isRunning)
        host.pause(false)
        assertTrue(room.isRunning)
    }

    @Test
    fun endingAPausedMatchLeavesNothingPaused() {
        val host = host()
        guest("Ann")
        host.pause(true)
        assertFalse("there is nothing to pause in the lobby", host.state.flag("paused"))
        host.start()
        host.pause(true)
        host.say("""{"t":"stop"}""")
        assertEquals("lobby", host.phase)
        assertFalse(host.state.flag("paused"))
        host.start()
        assertTrue(room.isRunning)
    }

    // ---- what happened

    @Test
    fun everyoneIsToldHowSomeoneCrashed() {
        // 1 and 3 fly straight on, and 2 turns down into the line of 3.
        room = Room(HOST_KEY, powerUps = emptySet()) { ids -> ids.map { Start(it, if (it == 3) 560f else 600f, 100f * it, 0f) } }
        val host = host()
        val ann = guest("Ann")
        guest("Bob")
        host.start()
        ann.say("""{"t":"turn","d":1}""")
        host.tickUntil("playing")
        repeat(300) { if (host.ofType("crash").isEmpty()) room.tick() }
        assertEquals("""[[2,"line",3]]""", host.ofType("crash").single().getValue("s").toString())
        assertEquals("before the scores change", listOf("f", "crash", "state"), host.messages.takeLast(3).map { it.text("t") })
    }

    @Test
    fun onlyTheStartOfARoundIsAnnouncedAsNew() {
        val host = host()
        guest("Ann")
        host.start()
        host.tickUntil("playing")
        val late = guest("Late")
        assertEquals(1 to true, host.ofType("round").single().let { it.int("n") to it.flag("new") })
        assertEquals(1 to false, late.ofType("round").single().let { it.int("n") to it.flag("new") })
        host.tickUntil("roundOver")
        host.tickUntil("countdown")
        assertEquals(2 to true, late.ofType("round").last().let { it.int("n") to it.flag("new") })
    }

    @Test
    fun aMatchEndsWithResults() {
        val host = host()
        val ann = guest("Ann")
        host.choose("normal", "short")
        host.start()
        host.tickUntil("matchOver", 20_000)
        val results = ann.ofType("results").single()
        val (first, second) = results.players
        assertEquals(listOf("1", "Host", Palette.DEFAULTS[0], "3"), listOf("id", "name", "color", "score").map { first.text(it) })
        assertEquals("[1,2,3]", first.getValue("progress").toString())
        assertEquals("[0,0,0]", second.getValue("progress").toString())
        assertEquals(3 to 0, first.int("roundsWon") to first.int("walls"))
        assertEquals(listOf(0, 3, 3), listOf("roundsWon", "walls", "firstOut").map { second.int(it) })
        assertEquals("magnet", second.text("title"))
        assertTrue(first.int("drawn") > 1000)
        assertEquals("results come first, so they are there when the screen changes", listOf("results", "state"), ann.messages.takeLast(2).map { it.text("t") })
    }

    @Test
    fun whoeverTrapsSomeoneGetsTheCredit() {
        // Every round 2 turns down into the line of 3, and then 3 outlives 1.
        val x = mapOf(1 to 1000f, 2 to 600f, 3 to 560f)
        room = Room(HOST_KEY, powerUps = emptySet()) { ids -> ids.map { Start(it, x.getValue(it), 100f * it, 0f) } }
        val host = host()
        val ann = guest("Ann")
        guest("Bob")
        host.choose("normal", "short")
        host.start()
        ann.say("""{"t":"turn","d":1}""")
        host.tickUntil("matchOver", 20_000)
        val byName = host.ofType("results").single().players.associateBy { it.text("name") }
        val rounds = byName.getValue("Bob").getValue("progress").jsonArray.size
        assertEquals(rounds, byName.getValue("Bob").int("trapped"))
        assertEquals(rounds, byName.getValue("Ann").int("otherLines"))
        assertEquals("trapper", byName.getValue("Bob").text("title"))
    }

    @Test
    fun comingBackAfterTheMatchStillShowsTheResults() {
        val host = host()
        val ann = guest("Ann")
        host.start()
        host.tickUntil("matchOver", 20_000)
        ann.leave()
        val back = Player("Ann", token = ann.token).join()
        assertEquals(1, back.ofType("results").size)
        assertEquals(host.ofType("results"), back.ofType("results"))
    }

    @Test
    fun aLateJoinersProgressStartsAtZero() {
        val host = host()
        guest("Ann")
        host.start()
        repeat(2) { host.tickUntil("roundOver"); host.tickUntil("countdown") }
        guest("Late")
        host.tickUntil("matchOver", 20_000)
        val lengths = host.ofType("results").single().players.map { it.getValue("progress").jsonArray.size }
        assertEquals("one score per round for everyone", 1, lengths.toSet().size)
        assertEquals("[0,0", host.ofType("results").single().players.first { it.text("name") == "Late" }.getValue("progress").toString().take(4))
    }

    @Test
    fun aSecondPlayerWithTheSameNameGetsANumber() {
        val host = host()
        guest("Ann")
        Player("Ann", token = "b").join()
        Player("Ann", token = "c").join()
        assertEquals(listOf("Host", "Ann", "Ann 2", "Ann 3"), host.state.players.map { it.text("name") })
    }

    // ---- records

    private fun Records.names() = Json.parseToJsonElement(toJson()).jsonObject.players.map { it.text("name") }

    @Test
    fun finishedMatchesGoIntoTheRecords() {
        val records = Records()
        room = Room(HOST_KEY, records, powerUps = emptySet(), starts = lanes)
        val host = host()
        guest("Ann")
        Player("", token = "nameless").join()
        host.choose("normal", "short")
        host.start()
        host.tickUntil("roundOver")
        assertEquals("nothing before the end", "{\"players\":[]}", records.toJson())
        host.tickUntil("matchOver", 20_000)
        assertEquals("Player 3 could be anyone", listOf("Host", "Ann"), records.names())
        host.say("""{"t":"clearRecords"}""")
        assertEquals(emptyList<String>(), records.names())
    }

    @Test
    fun onlyTheHostCanClearTheRecords() {
        val records = Records()
        room = Room(HOST_KEY, records, powerUps = emptySet(), starts = lanes)
        val host = host()
        val ann = guest("Ann")
        host.choose("normal", "short")
        host.start()
        host.tickUntil("matchOver", 20_000)
        ann.say("""{"t":"clearRecords"}""")
        assertEquals(2, records.names().size)
    }

    // ---- power-ups

    /** Always takes the smallest number, so the first power-up is a thin line in the top left corner. */
    private val smallest = object : Random() {
        override fun nextBits(bitCount: Int) = 0
    }

    /** Player 1 heads up to that corner. Everyone else goes the other way, far from it. */
    private fun roomWithPowerUps() {
        room = Room(HOST_KEY, random = smallest) { ids ->
            ids.map { if (it == 1) Start(1, Rules.ITEM_MARGIN, 600f, -(PI / 2).toFloat()) else Start(it, 700f, 200f * it, 0f) }
        }
    }

    private fun Player.tickUntilTold(type: String, maxTicks: Int = 1000) {
        repeat(maxTicks) { if (ofType(type).isNotEmpty()) return; room.tick() }
        assertEquals("has heard", 1, ofType(type).size)
    }

    private fun JsonObject.effects(id: Int) = player(id).getValue("effects").jsonArray.map { it.jsonArray }

    @Test
    fun powerUpsAppearForEveryone() {
        roomWithPowerUps()
        val host = host()
        val ann = guest("Ann")
        host.start()
        assertEquals(0, host.ofType("round").single().getValue("items").jsonArray.size)
        host.tickUntilTold("item")
        assertEquals("""[1,"thin",80.0,80.0]""", host.ofType("item").single().getValue("i").toString())
        assertEquals(host.ofType("item"), ann.ofType("item"))
    }

    @Test
    fun everyoneHearsWhoGotOneAndWhatItDoes() {
        roomWithPowerUps()
        val host = host()
        val ann = guest("Ann")
        host.start()
        host.tickUntilTold("pick")
        val pick = ann.ofType("pick").single()
        assertEquals(host.id, pick.int("by"))
        assertEquals(1, pick.int("item"))
        assertEquals("thin", pick.text("kind"))
        assertEquals("self", pick.text("target"))
        assertEquals("""["thin",${PowerUp.THIN.ticks}]""", ann.state.effects(host.id).single().toString())
        assertEquals(0, ann.state.effects(ann.id).size)
    }

    @Test
    fun everyoneHearsWhenItWearsOff() {
        roomWithPowerUps()
        val host = host()
        host.start()
        host.tickUntilTold("pick")
        host.say("""{"t":"turn","d":1}""")
        tick(35) // Along the wall now, with plenty of room ahead.
        host.say("""{"t":"turn","d":0}""")
        tick(PowerUp.THIN.ticks - 36)
        assertEquals(1, host.state.effects(host.id).size)
        tick(1)
        assertEquals("playing", host.phase)
        assertEquals(0, host.state.effects(host.id).size)
    }

    @Test
    fun aLatecomerSeesWhatLiesOnTheBoard() {
        roomWithPowerUps()
        val host = host()
        host.start()
        host.tickUntilTold("item")
        val items = guest("Late").ofType("round").single().getValue("items").jsonArray
        assertEquals(listOf(host.ofType("item").single().getValue("i")), items.toList())
    }

    @Test
    fun effectsStopWithTheRound() {
        roomWithPowerUps()
        val host = host()
        host.start()
        host.tickUntilTold("pick")
        host.tickUntil("roundOver")
        assertEquals(0, host.state.effects(host.id).size)
    }

    private val JsonObject.off get() = getValue("off").jsonArray.map { it.jsonPrimitive.content }

    private fun Player.turnOff(kinds: List<String>) =
        say("""{"t":"settings","speed":"normal","length":"normal","off":[${kinds.joinToString(",") { "\"$it\"" }}]}""")

    @Test
    fun theHostChoosesWhichPowerUpsThereAre() {
        roomWithPowerUps()
        val host = host()
        val ann = guest("Ann")
        assertEquals(emptyList<String>(), ann.state.off)
        ann.turnOff(listOf("thin"))
        assertEquals("only the host", emptyList<String>(), ann.state.off)
        host.turnOff(listOf("thin", "nonsense"))
        assertEquals(listOf("thin"), ann.state.off)
        host.say("""{"t":"settings","speed":"slow","length":"normal"}""")
        assertEquals("unless it says otherwise", listOf("thin"), ann.state.off)
        host.start()
        host.tickUntilTold("item")
        assertEquals("the first one left", "fast", host.ofType("item").first().getValue("i").jsonArray[1].jsonPrimitive.content)
    }

    @Test
    fun theHostCanPlayWithoutPowerUps() {
        roomWithPowerUps()
        val host = host()
        host.turnOff(PowerUp.entries.map { it.wireName })
        host.start()
        host.tickUntil("roundOver")
        assertEquals(0, host.ofType("item").size)
    }

    @Test
    fun everyoneSeesWhereLinesWereErased() {
        roomWithPowerUps()
        val host = host()
        host.turnOff(PowerUp.entries.map { it.wireName } - "eraser")
        host.start()
        host.tickUntilTold("erase")
        val erase = host.ofType("erase").single()
        assertEquals(1, erase.int("by"))
        assertTrue("the whole board", erase.getValue("r").jsonPrimitive.float > Rules.ARENA_WIDTH)
        assertEquals("after the last positions", listOf("f", "pick", "erase", "state"), host.messages.takeLast(4).map { it.text("t") })
        val path = guest("Late").ofType("round").single().getValue("snakes").jsonArray[0].jsonArray[4].jsonArray
        assertTrue(path.indices.filter { it % 3 == 2 }.all { path.number(it) == 0f })
    }

    @Test
    fun linesComeWithTheirWidth() {
        roomWithPowerUps()
        val host = host()
        host.start()
        host.tickUntilTold("pick")
        tick(20)
        // [id, x, y, half the width], and [x, y, half the width, ...] for the line so far.
        assertEquals(Rules.RADIUS * Rules.THIN, host.ofType("f").last().getValue("s").jsonArray[0].jsonArray.number(3), 0f)
        val path = guest("Late").ofType("round").single().getValue("snakes").jsonArray[0].jsonArray[4].jsonArray
        assertEquals(Rules.RADIUS, path.number(2), 0f)
        assertEquals(Rules.RADIUS * Rules.THIN, path.number(path.size - 1), 0f)
    }

    @Test
    fun aGapHasNoWidth() {
        val host = host()
        host.start()
        host.tickUntil("roundOver")
        val widths = host.ofType("f").map { it.getValue("s").jsonArray[0].jsonArray.number(3) }.toSet()
        assertEquals(setOf(0f, Rules.RADIUS), widths)
    }

    /** A game shown on a TV, where nobody has the key. */
    private fun onTv(): Player {
        room = Room(hostKey = null, powerUps = emptySet(), starts = lanes)
        return tv()
    }

    private fun tv() = Player("TV").apply {
        taps = false
        say("""{"t":"watch"}""")
    }

    private val Player.hostName get() = state.players.filter { it.flag("host") }.joinToString { it.text("name") }

    @Test
    fun aTvSeesEveryoneButTakesNoSeat() {
        val tv = onTv()
        val players = List(5) { guest("G$it") }
        assertTrue(players.all { it.ofType("welcome").size == 1 })
        assertEquals(List(5) { "G$it" }, tv.state.players.map { it.text("name") })
        assertEquals(0, tv.id)
        assertFalse(tv.ofType("welcome").single().flag("host"))
        assertEquals(1, guest("Late").ofType("full").size)
    }

    @Test
    fun theFirstPlayerIsTheHostOfAGameOnTv() {
        val tv = onTv()
        val ann = guest("Ann")
        val leo = guest("Leo")
        assertTrue(ann.ofType("welcome").single().flag("host"))
        assertFalse(leo.ofType("welcome").single().flag("host"))
        assertEquals("Ann", tv.hostName)
        tv.start()
        leo.start()
        assertEquals("lobby", tv.phase)
        ann.start()
        assertEquals("countdown", tv.phase)
        assertEquals("points for two players", 5, tv.state.int("target"))
    }

    @Test
    fun aTvHearsAllThatThePlayersHear() {
        val tv = onTv()
        val ann = guest("Ann")
        guest("Leo")
        ann.start()
        ann.tickUntil("matchOver", 20_000)
        val began = { player: Player -> player.messages.dropWhile { it.text("t") != "round" } }
        assertEquals(began(ann), began(tv))
    }

    @Test
    fun aTvThatOpensLateSeesTheRoundAndTheResults() {
        onTv()
        val ann = guest("Ann")
        guest("Leo")
        ann.start()
        ann.tickUntil("playing")
        tick(10)
        assertEquals(listOf("welcome", "round", "state"), tv().messages.map { it.text("t") })
        ann.tickUntil("matchOver", 20_000)
        assertEquals(1, tv().ofType("results").size)
    }

    @Test
    fun nobodyWaitsForTheTv() {
        val tv = onTv()
        val ann = guest("Ann")
        guest("Leo")
        ann.start()
        ann.tickUntil("roundOver")
        ann.tickUntil("countdown", Rules.ROUND_OVER_TICKS + 5)
        assertEquals("countdown", tv.phase)
    }

    @Test
    fun aTvThatIsSwitchedOffHearsNothingMore() {
        val tv = onTv()
        tv.leave()
        val before = tv.messages.size
        guest("Ann")
        assertEquals(before, tv.messages.size)
    }

    @Test
    fun aTvCanAlsoShowAGameHostedByAPhone() {
        val host = host()
        val tv = tv()
        guest("Ann")
        assertEquals(host.state, tv.state)
        assertEquals("Host", tv.hostName)
    }

    @Test
    fun theNextPlayerTakesOverWhenTheHostLeavesTheLobby() {
        val tv = onTv()
        val ann = guest("Ann")
        val leo = guest("Leo")
        ann.leave()
        assertEquals("Leo", tv.hostName)
        leo.start()
        assertEquals("countdown", tv.phase)
    }

    @Test
    fun aHostWhoDropsOutOfARoundComesBackAsTheHost() {
        val tv = onTv()
        val ann = guest("Ann")
        guest("Leo")
        guest("Mia")
        ann.start()
        ann.tickUntil("playing")
        ann.leave()
        assertEquals("Ann", tv.hostName)
        val back = Player("Ann").join()
        assertTrue(back.ofType("welcome").single().flag("host"))
        assertEquals(3, tv.state.players.size)
    }

    @Test
    fun someoneElseHostsIfTheHostIsNotBackWhenTheRoundEnds() {
        val tv = onTv()
        val ann = guest("Ann")
        val leo = guest("Leo")
        val mia = guest("Mia").apply { taps = false }
        ann.start()
        ann.tickUntil("playing")
        ann.leave()
        leo.tickUntil("roundOver")
        assertEquals("Leo", tv.hostName)
        tick(Rules.ROUND_OVER_TICKS + 5)
        assertEquals("roundOver", mia.phase)
        leo.start()
        tick(1)
        assertEquals("countdown", mia.phase)
        assertFalse(Player("Ann").join().ofType("welcome").single().flag("host"))
    }

    @Test
    fun aPauseDoesNotOutliveTheHostWhoAskedForIt() {
        val tv = onTv()
        val ann = guest("Ann")
        val leo = guest("Leo")
        ann.start()
        ann.tickUntil("playing")
        ann.pause(true)
        ann.leave()
        assertEquals("Leo", tv.hostName)
        leo.pause(false)
        assertEquals("countdown", tv.phase)
    }

    @Test
    fun theFirstOneBackHostsAfterEveryoneHasLeft() {
        val tv = onTv()
        val ann = guest("Ann")
        val leo = guest("Leo")
        ann.start()
        ann.tickUntil("playing")
        ann.leave()
        leo.leave()
        tv.tickUntil("lobby")
        assertEquals(0, tv.state.players.size)
        assertTrue(guest("Mia").ofType("welcome").single().flag("host"))
    }

    @Test
    fun playersAreToldWhenTheTvShowsSomethingElse() {
        onTv()
        val ann = guest("Ann")
        guest("Leo")
        ann.start()
        ann.tickUntil("playing")
        assertFalse(ann.state.flag("tvAway"))
        room.setPaused(true)
        assertTrue(ann.state.flag("tvAway"))
        assertTrue(ann.state.flag("paused"))
        room.setPaused(false)
        assertFalse(ann.state.flag("tvAway"))
        assertEquals("countdown", ann.phase)
    }

    @Test
    fun aHostingPhoneIsNoTv() {
        val host = host()
        host.start()
        room.setPaused(true)
        assertFalse(host.state.flag("tvAway"))
    }

    // ---- AI players

    private fun Player.addBot(level: String = "normal") = say("""{"t":"addBot","level":"$level"}""")
    private fun Player.removeBot(id: Int) = say("""{"t":"removeBot","id":$id}""")
    private val JsonObject.bots get() = players.filter { it.text("bot").isNotEmpty() }
    private val JsonObject.people get() = players.filter { it.text("bot").isEmpty() }.map { it.text("name") }

    @Test
    fun theHostAddsAiPlayers() {
        val host = host()
        val ann = guest("Ann")
        host.addBot("hard")
        val bot = ann.state.bots.single()
        assertEquals("hard", bot.text("bot"))
        assertTrue(bot.text("name").isNotBlank())
        assertTrue("nobody has to wait for it", bot.flag("online") && bot.flag("ready"))
        assertEquals("they count as opponents", 10, ann.state.int("target"))
        assertEquals(3, ann.state.colors().values.toSet().size)
    }

    @Test
    fun anAiPlayerCanPlayAtEveryLevel() {
        val host = host()
        host.addBot()
        for (level in listOf("easy", "normal", "hard", "brutal")) {
            host.say("""{"t":"botLevel","id":2,"level":"$level"}""")
            assertEquals(level, host.state.bots.single().text("bot"))
        }
    }

    @Test
    fun theHostChangesAndRemovesAiPlayers() {
        val host = host()
        guest("Ann")
        host.addBot("easy")
        host.addBot("easy")
        host.say("""{"t":"botLevel","id":4,"level":"hard"}""")
        assertEquals(listOf("easy", "hard"), host.state.bots.map { it.text("bot") })
        host.removeBot(3)
        assertEquals(listOf(4), host.state.bots.map { it.int("id") })
        host.removeBot(2)
        host.say("""{"t":"botLevel","id":2,"level":"hard"}""")
        assertEquals("people are no bots", listOf("Host", "Ann"), host.state.people)
    }

    @Test
    fun nobodyElseCanChangeTheAiPlayersAndNotDuringAMatch() {
        val host = host()
        val ann = guest("Ann")
        ann.addBot()
        assertEquals(0, host.state.bots.size)
        host.addBot("easy")
        ann.removeBot(3)
        ann.say("""{"t":"botLevel","id":3,"level":"hard"}""")
        host.start()
        host.addBot()
        host.removeBot(3)
        host.say("""{"t":"botLevel","id":3,"level":"hard"}""")
        assertEquals(listOf("easy"), host.state.bots.map { it.text("bot") })
    }

    @Test
    fun aiPlayersOnlyTakeFreeSeats() {
        val host = host()
        guest("Ann")
        repeat(6) { host.addBot() }
        assertEquals(5, host.state.players.size)
        assertEquals("all with names of their own", 5, host.state.players.map { it.text("name") }.toSet().size)
    }

    @Test
    fun anAiPlayerMakesWayForAPerson() {
        val host = host()
        repeat(4) { host.addBot() }
        val ann = guest("Ann")
        assertEquals(listOf("Host", "Ann"), host.state.people)
        assertEquals(3, host.state.bots.size)
        assertEquals(0, ann.ofType("full").size)
        repeat(3) { guest("G$it") }
        assertEquals("now it is full", 1, guest("Late").ofType("full").size)
    }

    @Test
    fun aHostWhoComesBackAlwaysFindsASeat() {
        val host = host()
        repeat(4) { host.addBot() }
        host.leave()
        repeat(4) { guest("G$it") }
        assertEquals(1, guest("G5").ofType("full").size)
        assertEquals(1, Player("Host", host = true).join().ofType("welcome").size)
    }

    @Test
    fun aPersonCanTakeTheColourOfAnAiPlayer() {
        val host = host()
        host.addBot()
        val wanted = host.state.bots.single().text("color")
        host.pick(wanted)
        assertEquals(wanted, host.state.colors()["Host"])
        assertNotEquals(wanted, host.state.bots.single().text("color"))
        val favourite = host.state.bots.single().text("color")
        val ann = Player("Ann")
        ann.say("""{"t":"join","token":"a","name":"Ann","color":"$favourite"}""")
        assertEquals(favourite, ann.state.colors()["Ann"])
        assertEquals(3, ann.state.colors().values.toSet().size)
    }

    private fun roomWithBots(level: String, bots: Int, starts: (List<Int>) -> List<Start> = lanes): Player {
        room = Room(HOST_KEY, random = Random(3), powerUps = emptySet(), starts = starts)
        return host().also { host -> repeat(bots) { host.addBot(level) } }
    }

    @Test
    fun aiPlayersSteerAndScore() {
        val host = roomWithBots("normal", 1)
        host.start()
        host.tickUntil("roundOver")
        assertEquals("the host went straight into the wall", mapOf(1 to 0, 2 to 1), host.state.scores())
        host.tickUntil("matchOver", 20_000) // Although nobody but the host taps after a round.
        assertEquals(2, host.state.int("winner"))
    }

    @Test
    fun aMatchAgainstAiPlayersAloneIsNotForTheRecords() {
        val records = Records()
        room = Room(HOST_KEY, records, Random(3), powerUps = emptySet(), starts = lanes)
        val host = host()
        host.addBot()
        host.choose("normal", "short")
        host.start()
        host.tickUntil("matchOver", 20_000)
        assertEquals(emptyList<String>(), records.names())
        host.say("""{"t":"stop"}""")
        guest("Ann")
        host.start()
        host.tickUntil("matchOver", 50_000)
        assertEquals("two people, but no bots", setOf("Host", "Ann"), records.names().toSet())
    }

    @Test
    fun anAiPlayerNeverHosts() {
        val tv = onTv()
        val ann = guest("Ann")
        ann.addBot()
        val leo = guest("Leo")
        ann.leave()
        assertEquals("Leo", tv.hostName)
        leo.leave()
        assertEquals("", tv.hostName)
        assertEquals(1, tv.state.bots.size)
        assertTrue(guest("Mia").ofType("welcome").single().flag("host"))
    }

    @Test
    fun aiPlayersDoNotPlayOnWithoutPeople() {
        val tv = onTv()
        val ann = guest("Ann")
        repeat(2) { ann.addBot() }
        ann.start()
        ann.tickUntil("playing")
        ann.leave()
        tv.tickUntil("roundOver", 20_000)
        val round = tv.state.int("round")
        tv.tickUntil("lobby")
        assertEquals(round, tv.state.int("round"))
        assertFalse(room.isRunning)
    }

    @Test
    fun aLatecomerTakesOverTheSnakeOfAnAiPlayer() {
        val host = roomWithBots("normal", 4) { ids -> ids.map { Start(it, 900f, 150f * it, 0f) } }
        host.start()
        host.tickUntil("playing")
        tick(5)
        val color = host.state.player(5).text("color")
        val late = guest("Late")
        assertEquals(5, late.id)
        assertEquals("its line is already on the board", color, late.state.player(5).text("color"))
        assertTrue(late.state.player(5).flag("autopilot"))
        tick(300)
        assertTrue("still steered away from the wall", late.state.player(5).flag("alive"))

        late.say("""{"t":"turn","d":1}""")
        late.say("""{"t":"turn","d":0}""")
        assertFalse(late.state.player(5).flag("autopilot"))
        repeat(1000) { if (late.state.player(5).flag("alive")) room.tick() }
        assertFalse("nobody steers it any more", late.state.player(5).flag("alive"))
    }

    @Test
    fun whatIsLeftToAiPlayersGoesFaster() {
        val host = roomWithBots("normal", 3)
        host.start()
        host.tickUntil("playing")
        tick(10)
        fun JsonObject.steps() = getValue("s").jsonArray.count { it.jsonArray[0].jsonPrimitive.int == 2 }
        assertEquals(1, host.ofType("f").last().steps())
        assertFalse(host.state.flag("fast"))
        while (host.state.player(1).flag("alive")) room.tick()
        assertTrue(host.state.flag("fast"))
        room.tick()
        assertEquals(3, host.ofType("f").last().steps())
        host.tickUntil("roundOver", 20_000)
        assertFalse(host.state.flag("fast"))
    }
}
