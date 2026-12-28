package com.tpa.snakewars.core

import kotlin.math.PI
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

/** One position a snake has been at, and half the width of its line there. With the pen up it left no trail. */
class PathPoint(val x: Float, val y: Float, val pen: Boolean, val radius: Float)

class Snake internal constructor(start: Start, internal var solidLeft: Float) {
    val id = start.id
    var x = start.x
        internal set
    var y = start.y
        internal set
    var angle = start.angle
        internal set
    var alive = true
        internal set

    /** False while the snake is leaving a gap in its trail. */
    var pen = true
        internal set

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
    internal var gapLeft = 0f
    internal var turn = 0

    /** Everywhere this snake has been, so a player who joins late can draw it. */
    val path = mutableListOf(PathPoint(x, y, true, radius))
}

/** One round, from the starting positions until at most one snake is left. */
class Round(
    starts: List<Start>,
    private val speed: Speed = Speed.NORMAL,
    private val powerUps: Boolean = false,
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
        snakes.find { it.id == id }?.turn = direction.coerceIn(-1, 1)
    }

    /** Makes a snake crash on the next step, for example because its player left. */
    fun kill(id: Int) {
        doomed += id
    }

    /** Advances everyone by one tick and returns who crashed. */
    fun step(): List<Crash> {
        val moving = snakes.filter { it.alive }
        moving.forEach(::move)
        // Judge everyone before anyone's new position counts as trail, so nobody is favoured by order.
        val crashes = moving.mapNotNull { crashOf(it, moving) }
        for (snake in moving) {
            noticeGap(snake)
            stopAtWall(snake)
            updatePen(snake)
            (if (snake.pen) trails else holes).add(snake)
            snake.path += PathPoint(snake.x, snake.y, snake.pen, snake.radius)
        }
        for (crash in crashes) snakes.first { it.id == crash.id }.alive = false
        snakes.forEach(::wearOff)
        picks = items.mapNotNull(::pickUp)
        if (powerUps) dropSomething()
        return crashes
    }

    // ---- moving

    private fun move(snake: Snake) {
        val distance = snake.pace * Rules.STEP
        val direction = if (PowerUp.REVERSED in snake.effects) -snake.turn else snake.turn
        // The turning circle stays the same size at every pace.
        snake.angle += direction * snake.pace * Rules.TURN
        snake.x += cos(snake.angle) * distance
        snake.y += sin(snake.angle) * distance
        snake.travelled += distance
        if (snake.passesWalls) {
            snake.x = snake.x.wrappedInto(Rules.ARENA_WIDTH)
            snake.y = snake.y.wrappedInto(Rules.ARENA_HEIGHT)
        }
        val change = snake.effects.wantedRadius() - snake.radius
        snake.radius += change.coerceIn(-Rules.WIDTH_CHANGE, Rules.WIDTH_CHANGE)
    }

    private val Snake.pace get() = speed.factor * effects.pace()

    /** Walls never close on a snake that is still inside one. */
    private val Snake.passesWalls get() = insideWall || PowerUp.WALLS in effects

    private fun touchesWall(snake: Snake) =
        snake.x !in snake.radius..Rules.ARENA_WIDTH - snake.radius ||
            snake.y !in snake.radius..Rules.ARENA_HEIGHT - snake.radius

    private fun stopAtWall(snake: Snake) {
        snake.insideWall = snake.passesWalls && touchesWall(snake)
        if (snake.insideWall) return
        snake.x = snake.x.coerceIn(snake.radius, Rules.ARENA_WIDTH - snake.radius)
        snake.y = snake.y.coerceIn(snake.radius, Rules.ARENA_HEIGHT - snake.radius)
    }

    private fun updatePen(snake: Snake) {
        val distance = snake.pace * Rules.STEP
        if (snake.pen) {
            snake.solidLeft -= distance
            if (snake.solidLeft <= 0) {
                snake.pen = false
                snake.gapLeft = Rules.GAP_LENGTH
            }
        } else {
            snake.gapLeft -= distance
            if (snake.gapLeft <= 0) {
                snake.pen = true
                snake.solidLeft = solidLength()
            }
        }
    }

    // ---- crashing

    private fun crashOf(snake: Snake, others: List<Snake>): Crash? {
        if (snake.id in doomed) return Crash(snake.id, CrashCause.LEFT)
        if (touchesWall(snake) && !snake.passesWalls) return Crash(snake.id, CrashCause.WALL)
        headHitBy(snake, others)?.let { return Crash(snake.id, CrashCause.HEAD, it.id) }
        return when (val owner = lineHitBy(snake)) {
            null -> null
            snake.id -> Crash(snake.id, CrashCause.OWN_LINE)
            else -> Crash(snake.id, CrashCause.LINE, owner)
        }
    }

    private fun headHitBy(snake: Snake, others: List<Snake>) = others.find {
        it !== snake && hypot(it.x - snake.x, it.y - snake.y) < crashDistance(it.radius, snake.radius)
    }

    private fun lineHitBy(snake: Snake) = trails.nearestOwner(snake) { point ->
        val distance = crashDistance(point.radius, snake.radius)
        // The piece right behind a head always touches it, so it doesn't count.
        if (point.owner == snake.id && snake.travelled - point.travelled < 2 * distance) 0f else distance
    }

    private fun crashDistance(radius: Float, other: Float) = (radius + other) * Rules.CRASH_OVERLAP

    private fun noticeGap(snake: Snake) {
        val inside = holes.nearestOwner(snake) { point ->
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
        for (it in snakes) if (it.alive && (it === snake) != item.kind.forOthers) give(it, item.kind)
        return Pick(snake.id, item)
    }

    internal fun give(snake: Snake, kind: PowerUp) {
        snake.effects[kind] = kind.ticks
    }

    /** Once it is time, tries one place per tick until there is room. */
    private fun dropSomething() {
        if (items.size == Rules.MAX_ITEMS || --ticksToNextItem > 0) return
        val x = random.between(Rules.ITEM_MARGIN, Rules.ARENA_WIDTH - Rules.ITEM_MARGIN)
        val y = random.between(Rules.ITEM_MARGIN, Rules.ARENA_HEIGHT - Rules.ITEM_MARGIN)
        if (!hasRoomForItem(x, y)) return
        // Alone, there is nobody else to change.
        drop(PowerUp.entries.filter { snakes.size > 1 || !it.forOthers }.random(random), x, y)
        ticksToNextItem = random.nextInt(Rules.MIN_ITEM_TICKS, Rules.MAX_ITEM_TICKS)
    }

    private fun hasRoomForItem(x: Float, y: Float): Boolean {
        fun isFar(fromX: Float, fromY: Float, distance: Float) = hypot(fromX - x, fromY - y) > distance
        return snakes.none { it.alive && !isFar(it.x, it.y, 6 * Rules.ITEM_RADIUS) } &&
            items.all { isFar(it.x, it.y, 3 * Rules.ITEM_RADIUS) } &&
            snakes.all { snake -> snake.path.all { isFar(it.x, it.y, 1.5f * Rules.ITEM_RADIUS) } }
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

private fun Map<PowerUp, Int>.wantedRadius(): Float {
    val thin = if (PowerUp.THIN in this) Rules.THIN else 1f
    val thick = if (PowerUp.THICK in this) Rules.THICK else 1f
    return Rules.RADIUS * thin * thick
}

private fun Float.wrappedInto(size: Float) = if (this < 0) this + size else if (this >= size) this - size else this

/** Trail points bucketed into squares, so a crash check only looks at the points nearby. */
private class TrailGrid {
    /** [travelled] is how far the [owner] had come when it was here. */
    class Point(val x: Float, val y: Float, val radius: Float, val owner: Int, val travelled: Float)

    private val columns = (Rules.ARENA_WIDTH / CELL).toInt() + 1
    private val rows = (Rules.ARENA_HEIGHT / CELL).toInt() + 1
    private val cells = arrayOfNulls<MutableList<Point>>(columns * rows)

    fun add(snake: Snake) {
        val index = row(snake.y) * columns + column(snake.x)
        val cell = cells[index] ?: mutableListOf<Point>().also { cells[index] = it }
        cell += Point(snake.x, snake.y, snake.radius, snake.id, snake.travelled)
    }

    /**
     * Whose point touches [snake] the most, or null if none does. [reach] says how close is touching for each point.
     * It must not exceed the cell size, because only neighbouring cells are searched.
     */
    inline fun nearestOwner(snake: Snake, reach: (Point) -> Float): Int? {
        var deepest = 0f
        var owner: Int? = null
        for (row in max(0, row(snake.y) - 1)..minOf(rows - 1, row(snake.y) + 1)) {
            for (column in max(0, column(snake.x) - 1)..minOf(columns - 1, column(snake.x) + 1)) {
                val cell = cells[row * columns + column] ?: continue
                for (point in cell) {
                    val depth = reach(point) - hypot(point.x - snake.x, point.y - snake.y)
                    if (depth > deepest) {
                        deepest = depth
                        owner = point.owner
                    }
                }
            }
        }
        return owner
    }

    private fun column(x: Float) = (x / CELL).toInt().coerceIn(0, columns - 1)
    private fun row(y: Float) = (y / CELL).toInt().coerceIn(0, rows - 1)

    private companion object {
        /** Two thick lines need the most room. */
        const val CELL = 2 * Rules.THICK * Rules.RADIUS
    }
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
