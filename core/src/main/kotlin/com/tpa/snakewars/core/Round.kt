package com.tpa.snakewars.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** Where a snake begins a round. [angle] is in radians, with y pointing down. */
data class Start(val id: Int, val x: Float, val y: Float, val angle: Float)

enum class CrashCause(val wireName: String) {
    /** The player went away. */
    LEFT("left"),
    WALL("wall"),

    /** Two heads met. */
    HEAD("head"),

    /** Someone else's line. */
    LINE("line"),
    OWN_LINE("own"),
}

/** Snake [id] is out. [by] is the other snake it ran into, or 0. */
data class Crash(val id: Int, val cause: CrashCause, val by: Int = 0)

/** One position a snake has been at, and half the width of its line there. Without the [pen] there is no line, or not any more. */
class PathPoint(val x: Float, val y: Float, pen: Boolean, val radius: Float) {
    var pen = pen
        internal set
}

/** The front end of a snake, a real one or one that a [Pilot] imagines. */
internal class Head(var x: Float, var y: Float, var angle: Float) {
    var turn = 0
        private set

    /** With square turns: the corner still to come, and how far it is from the last one. */
    private var corner = 0
    private var sinceCorner = 0f

    fun set(other: Head) {
        x = other.x
        y = other.y
        angle = other.angle
        turn = other.turn
        corner = other.corner
        sinceCorner = other.sinceCorner
    }

    /** Sets the direction to keep turning in: -1 left, 0 straight, 1 right. */
    fun steer(direction: Int) {
        // Remembered, so that a quick tap still makes a corner.
        if (direction != 0 && direction != turn) corner = direction
        turn = direction
    }

    /** Goes on for [ticks] times the usual distance. The turning circle stays the same size at every pace. */
    fun advance(ticks: Float, square: Boolean, reversed: Boolean) {
        val distance = ticks * Rules.STEP
        val change = if (square) corner(distance) else turn * ticks * Rules.TURN
        angle += if (reversed) -change else change
        x += cos(angle) * distance
        y += sin(angle) * distance
    }

    /** A quarter turn if it is time for one, or 0. */
    private fun corner(distance: Float): Float {
        sinceCorner += distance
        val direction = when {
            sinceCorner < Rules.MIN_CORNER -> 0
            corner != 0 -> corner
            sinceCorner >= Rules.HELD_CORNER -> turn
            else -> 0
        }
        if (direction != 0) {
            corner = 0
            sinceCorner = 0f
        }
        return direction * (PI / 2).toFloat()
    }

    /** The first corner can come at once. */
    fun beginSquareTurns() {
        corner = 0
        sinceCorner = Rules.MIN_CORNER
    }

    /** Comes back in on the other side of the board. */
    fun wrap() {
        x = x.wrappedInto(Rules.ARENA_WIDTH)
        y = y.wrappedInto(Rules.ARENA_HEIGHT)
    }

    fun touchesWall(radius: Float) =
        x !in radius..Rules.ARENA_WIDTH - radius || y !in radius..Rules.ARENA_HEIGHT - radius
}

class Snake internal constructor(start: Start, internal var solidLeft: Float) {
    val id = start.id
    internal val head = Head(start.x, start.y, start.angle)
    val x get() = head.x
    val y get() = head.y
    val angle get() = head.angle
    var alive = true
        internal set

    /** False while the snake leaves no line. */
    val pen get() = !inGap && !isGhost

    /** How many gaps this snake has slipped through. */
    var gaps = 0
        internal set
    var travelled = 0f
        internal set

    /** Half the width of the line. */
    var radius = Rules.RADIUS
        internal set

    /** The power-ups at work on this snake, and for how many more ticks. */
    internal val effects = mutableMapOf<PowerUp, Int>()

    internal var insideWall = false
    internal var insideGap = false
    internal var insideLine = false
    internal val isGhost get() = insideLine || PowerUp.GHOST in effects

    /** Whether its line has a gap here. */
    internal var inGap = false
    internal var gapLeft = 0f

    /** Everywhere this snake has been, so a player who joins late can draw it. */
    val path = mutableListOf(PathPoint(x, y, true, radius))
}

/** One round, from the starting positions until at most one snake is left. */
class Round(
    starts: List<Start>,
    private val speed: Speed = Speed.NORMAL,
    private val powerUps: Set<PowerUp> = emptySet(),
    private val random: Random = Random.Default,
    private val solidLength: () -> Float = { random.between(Rules.MIN_SOLID_LENGTH, Rules.MAX_SOLID_LENGTH) },
) {
    val snakes = starts.map { Snake(it, solidLength()) }
    val isOver get() = snakes.count { it.alive } <= if (snakes.size > 1) 1 else 0

    /** What lies on the board. */
    var items = emptyList<Item>()
        private set

    /** What was picked up in the last step. */
    var picks = emptyList<Pick>()
        private set

    /** Where lines were removed in the last step. */
    var erasures = emptyList<Erasure>()
        private set

    private val trails = TrailGrid()
    private val holes = TrailGrid()
    private val doomed = mutableSetOf<Int>()
    private var itemsDropped = 0
    private var ticksToNextItem = Rules.FIRST_ITEM_TICKS

    init {
        for (snake in snakes) trails.add(snake)
    }

    /** Sets the direction a snake keeps turning in: -1 left, 0 straight, 1 right. */
    fun steer(id: Int, direction: Int) {
        snakes.find { it.id == id }?.head?.steer(direction.coerceIn(-1, 1))
    }

    /** Makes a snake crash on the next step, for example because its player left. */
    fun kill(id: Int) {
        doomed += id
    }

    /** Advances everyone by one tick and returns who crashed. */
    fun step(): List<Crash> {
        val moving = snakes.filter { it.alive }
        erasures = emptyList()
        moving.forEach(::move)
        moving.forEach(::blast)
        // Judge everyone before anyone's new position counts as trail, so nobody is favoured by order.
        val crashes = moving.mapNotNull { crashOf(it, moving) }
        for (snake in moving) {
            noticeGap(snake)
            stopAtWall(snake)
            snake.insideLine = snake.isGhost && (lineHitBy(snake) != null || headHitBy(snake, moving) != null)
            if (!snake.isGhost) {
                updateGap(snake)
                (if (snake.inGap) holes else trails).add(snake)
            }
            snake.path += PathPoint(snake.x, snake.y, snake.pen, snake.radius)
        }
        for (crash in crashes) snakes.first { it.id == crash.id }.alive = false
        snakes.forEach(::wearOff)
        picks = items.mapNotNull(::pickUp)
        dropSomething()
        return crashes
    }

    // ---- moving

    private fun move(snake: Snake) {
        snake.head.advance(paceOf(snake), PowerUp.SQUARE in snake.effects, PowerUp.REVERSED in snake.effects)
        snake.travelled += paceOf(snake) * Rules.STEP
        if (snake.passesWalls) snake.head.wrap()
        val change = snake.effects.wantedRadius() - snake.radius
        snake.radius += change.coerceIn(-Rules.WIDTH_CHANGE, Rules.WIDTH_CHANGE)
    }

    /** How fast it is, compared to a normal snake in a normal game. */
    internal fun paceOf(snake: Snake) = speed.factor * snake.effects.pace()

    /** Walls never close on a snake that is still inside one. */
    private val Snake.passesWalls get() = insideWall || PowerUp.WALLS in effects

    private fun touchesWall(snake: Snake) = snake.head.touchesWall(snake.radius)

    private fun stopAtWall(snake: Snake) {
        snake.insideWall = snake.passesWalls && touchesWall(snake)
        if (snake.insideWall) return
        snake.head.x = snake.x.coerceIn(snake.radius, Rules.ARENA_WIDTH - snake.radius)
        snake.head.y = snake.y.coerceIn(snake.radius, Rules.ARENA_HEIGHT - snake.radius)
    }

    private fun updateGap(snake: Snake) {
        val distance = paceOf(snake) * Rules.STEP
        if (snake.inGap) {
            snake.gapLeft -= distance
            if (snake.gapLeft <= 0) {
                snake.inGap = false
                snake.solidLeft = solidLength()
            }
        } else {
            snake.solidLeft -= distance
            if (snake.solidLeft <= 0) {
                snake.inGap = true
                snake.gapLeft = Rules.GAP_LENGTH
            }
        }
    }

    // ---- crashing

    private fun crashOf(snake: Snake, others: List<Snake>): Crash? {
        if (snake.id in doomed) return Crash(snake.id, CrashCause.LEFT)
        if (touchesWall(snake) && !snake.passesWalls) return Crash(snake.id, CrashCause.WALL)
        if (snake.isGhost) return null
        headHitBy(snake, others.filterNot { it.isGhost })?.let { return Crash(snake.id, CrashCause.HEAD, it.id) }
        return when (val owner = lineHitBy(snake)) {
            null -> null
            snake.id -> Crash(snake.id, CrashCause.OWN_LINE)
            else -> Crash(snake.id, CrashCause.LINE, owner)
        }
    }

    private fun headHitBy(snake: Snake, others: List<Snake>) = others.find {
        it !== snake && hypot(it.x - snake.x, it.y - snake.y) < crashDistance(it.radius, snake.radius)
    }

    private fun lineHitBy(snake: Snake) = trails.nearestOwner(snake.x, snake.y) { reach(it, snake.id, snake.travelled, snake.radius) }

    /** Whether [snake] would hit a line at this place, if it were this wide and had come [further] by then. */
    internal fun hasLineAt(x: Float, y: Float, radius: Float, snake: Snake, further: Float) =
        trails.hasOwner(x, y) { reach(it, snake.id, snake.travelled + further, radius) }

    /** Whether there is a line in this [SQUARE] of the board. */
    internal fun hasLineIn(column: Int, row: Int) = trails.isUsed(column, row)

    /** How close a snake has to come to this point of a line to crash. */
    private fun reach(point: TrailGrid.Point, id: Int, travelled: Float, radius: Float): Float {
        val distance = crashDistance(point.radius, radius)
        // The piece right behind a head always touches it, so it doesn't count.
        return if (point.owner == id && travelled - point.travelled < 2 * distance) 0f else distance
    }

    internal fun crashDistance(radius: Float, other: Float) = (radius + other) * Rules.CRASH_OVERLAP

    private fun noticeGap(snake: Snake) {
        val inside = !snake.isGhost && holes.nearestOwner(snake.x, snake.y) { point ->
            val justLeft = point.owner == snake.id && snake.travelled - point.travelled < 2 * Rules.GAP_LENGTH
            if (justLeft) 0f else Rules.RADIUS
        } != null
        if (inside && !snake.insideGap) snake.gaps++
        snake.insideGap = inside
    }

    // ---- power-ups

    private fun wearOff(snake: Snake) {
        snake.effects.entries.removeAll { it.value <= 1 }
        snake.effects.replaceAll { _, ticks -> ticks - 1 }
    }

    private fun pickUp(item: Item): Pick? {
        fun Snake.distance() = hypot(x - item.x, y - item.y) - radius
        val snake = snakes.filter { it.alive }.minByOrNull { it.distance() } ?: return null
        if (snake.distance() >= Rules.ITEM_RADIUS) return null
        items -= item
        val kind = if (item.kind == PowerUp.MYSTERY) whatIsInside() else item.kind
        val backfires = item.kind == PowerUp.MYSTERY && kind.target == Target.OTHERS && (snakes.size == 1 || random.nextBoolean())
        val target = if (backfires) Target.SELF else kind.target
        when (target) {
            Target.SELF -> give(snake, kind)
            Target.OTHERS -> for (other in snakes) if (other.alive && other !== snake) give(other, kind)
            Target.EVERYONE -> erase(snake.id, Rules.ARENA_WIDTH / 2, Rules.ARENA_HEIGHT / 2, Rules.ARENA_WIDTH + Rules.ARENA_HEIGHT)
        }
        return Pick(snake.id, item, kind, target)
    }

    /** Anything that is in the game, or simply anything if there is nothing else. */
    private fun whatIsInside(): PowerUp {
        val others = PowerUp.entries - PowerUp.MYSTERY
        return others.filter { it in powerUps }.ifEmpty { others }.random(random)
    }

    internal fun give(snake: Snake, kind: PowerUp) {
        if (kind == PowerUp.SQUARE && kind !in snake.effects) snake.head.beginSquareTurns()
        snake.effects[kind] = kind.ticks
    }

    /** Shoots if there is a line right ahead, just before [snake] would hit it. */
    private fun blast(snake: Snake) {
        if (PowerUp.BLASTER !in snake.effects || snake.isGhost) return
        val aheadX = cos(snake.angle)
        val aheadY = sin(snake.angle)
        val distance = trails.near(snake.x, snake.y, Rules.BLAST_RANGE).mapNotNull { point ->
            val ahead = (point.x - snake.x) * aheadX + (point.y - snake.y) * aheadY
            val aside = (point.y - snake.y) * aheadX - (point.x - snake.x) * aheadY
            ahead.takeIf { it >= 0 && abs(aside) < crashDistance(point.radius, snake.radius) }
        }.minOrNull() ?: return
        snake.effects -= PowerUp.BLASTER
        erase(snake.id, snake.x + aheadX * distance, snake.y + aheadY * distance, Rules.BLAST_RADIUS)
    }

    private fun erase(by: Int, x: Float, y: Float, radius: Float) {
        trails.erase(x, y, radius)
        holes.erase(x, y, radius)
        for (snake in snakes) for (point in snake.path) if (hypot(point.x - x, point.y - y) < radius) point.pen = false
        erasures += Erasure(by, x, y, radius)
    }

    /** Once it is time, tries one place per tick until there is room. */
    private fun dropSomething() {
        // Alone, there is nobody else to change.
        val kinds = PowerUp.entries.filter { it in powerUps && (snakes.size > 1 || it.target != Target.OTHERS) }
        if (kinds.isEmpty() || items.size == Rules.MAX_ITEMS || --ticksToNextItem > 0) return
        val x = random.between(Rules.ITEM_MARGIN, Rules.ARENA_WIDTH - Rules.ITEM_MARGIN)
        val y = random.between(Rules.ITEM_MARGIN, Rules.ARENA_HEIGHT - Rules.ITEM_MARGIN)
        if (!hasRoomForItem(x, y)) return
        drop(kinds.random(random), x, y)
        ticksToNextItem = random.nextInt(Rules.MIN_ITEM_TICKS, Rules.MAX_ITEM_TICKS)
    }

    private fun hasRoomForItem(x: Float, y: Float): Boolean {
        fun isFar(fromX: Float, fromY: Float, distance: Float) = hypot(fromX - x, fromY - y) > distance
        return snakes.none { it.alive && !isFar(it.x, it.y, 6 * Rules.ITEM_RADIUS) } &&
            items.all { isFar(it.x, it.y, 3 * Rules.ITEM_RADIUS) } &&
            snakes.all { snake -> snake.path.all { !it.pen || isFar(it.x, it.y, 1.5f * Rules.ITEM_RADIUS) } }
    }

    internal fun drop(kind: PowerUp, x: Float, y: Float) {
        items += Item(++itemsDropped, kind, x, y)
    }
}

/** Two of the same kind don't add up, whoever picked them up. */
private fun Map<PowerUp, Int>.pace(): Float {
    val faster = if (PowerUp.FAST in this || PowerUp.FAST_OTHERS in this) Rules.FASTER else 1f
    val slower = if (PowerUp.SLOW in this || PowerUp.SLOW_OTHERS in this) Rules.SLOWER else 1f
    return faster * slower
}

internal fun Map<PowerUp, Int>.wantedRadius(): Float {
    val thin = if (PowerUp.THIN in this) Rules.THIN else 1f
    val thick = if (PowerUp.THICK in this) Rules.THICK else 1f
    return Rules.RADIUS * thin * thick
}

private fun Float.wrappedInto(size: Float) = if (this < 0) this + size else if (this >= size) this - size else this

/** The board is divided into squares of this size. Two thick lines need the most room. */
internal const val SQUARE = 2 * Rules.THICK * Rules.RADIUS

/** Trail points bucketed into squares, so a crash check only looks at the points nearby. */
private class TrailGrid {
    /** [travelled] is how far the [owner] had come when it was here. */
    class Point(val x: Float, val y: Float, val radius: Float, val owner: Int, val travelled: Float)

    private val columns = (Rules.ARENA_WIDTH / SQUARE).toInt() + 1
    private val rows = (Rules.ARENA_HEIGHT / SQUARE).toInt() + 1
    private val cells = arrayOfNulls<MutableList<Point>>(columns * rows)

    fun add(snake: Snake) {
        val index = row(snake.y) * columns + column(snake.x)
        val cell = cells[index] ?: mutableListOf<Point>().also { cells[index] = it }
        cell += Point(snake.x, snake.y, snake.radius, snake.id, snake.travelled)
    }

    /**
     * Whose point touches this place the most, or null if none does. [reach] says how close is touching for each point.
     * It must not exceed the cell size, because only neighbouring cells are searched.
     */
    inline fun nearestOwner(x: Float, y: Float, reach: (Point) -> Float): Int? {
        var deepest = 0f
        var owner: Int? = null
        forEachCell(x, y, SQUARE) { cell ->
            for (point in cell) {
                val depth = reach(point) - hypot(point.x - x, point.y - y)
                if (depth > deepest) {
                    deepest = depth
                    owner = point.owner
                }
            }
        }
        return owner
    }

    fun isUsed(column: Int, row: Int) = !cells[row * columns + column].isNullOrEmpty()

    /** The same as whether there is a [nearestOwner], but quicker. */
    inline fun hasOwner(x: Float, y: Float, reach: (Point) -> Float): Boolean {
        forEachCell(x, y, SQUARE) { cell ->
            for (point in cell) {
                val awayX = point.x - x
                val awayY = point.y - y
                val near = reach(point)
                if (awayX * awayX + awayY * awayY < near * near) return true
            }
        }
        return false
    }

    /** All points up to [distance] away. */
    fun near(x: Float, y: Float, distance: Float) = buildList {
        forEachCell(x, y, distance) { cell -> cell.filterTo(this) { hypot(it.x - x, it.y - y) < distance } }
    }

    fun erase(x: Float, y: Float, radius: Float) = forEachCell(x, y, radius) { cell ->
        cell.removeAll { hypot(it.x - x, it.y - y) < radius }
    }

    private inline fun forEachCell(x: Float, y: Float, distance: Float, action: (MutableList<Point>) -> Unit) {
        for (row in row(y - distance)..row(y + distance)) {
            for (column in column(x - distance)..column(x + distance)) cells[row * columns + column]?.let(action)
        }
    }

    private fun column(x: Float) = (x / SQUARE).toInt().coerceIn(0, columns - 1)
    private fun row(y: Float) = (y / SQUARE).toInt().coerceIn(0, rows - 1)
}

/** Random starting places that are spread out and don't face a nearby wall. */
fun randomStarts(ids: List<Int>, random: Random): List<Start> {
    var spacing = 400f
    while (true) {
        val starts = ids.map { id ->
            val x = random.between(150f, Rules.ARENA_WIDTH - 150f)
            val y = random.between(150f, Rules.ARENA_HEIGHT - 150f)
            var angle: Float
            do angle = random.between(0f, (2 * PI).toFloat()) while (!hasRoomAhead(x, y, angle))
            Start(id, x, y, angle)
        }
        val spreadOut = starts.all { a -> starts.all { b -> a === b || hypot(a.x - b.x, a.y - b.y) >= spacing } }
        if (spreadOut) return starts
        spacing = max(180f, spacing - 2f)
    }
}

private fun hasRoomAhead(x: Float, y: Float, angle: Float) =
    x + cos(angle) * 300f in 0f..Rules.ARENA_WIDTH && y + sin(angle) * 300f in 0f..Rules.ARENA_HEIGHT

private fun Random.between(from: Float, until: Float) = from + nextFloat() * (until - from)
