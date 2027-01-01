package com.tpa.snakewars.core

/** Measures how much of the board a snake can get to before anyone else. Lines are in the way, and so is every bend. */
internal class Territory {
    private val taken = BooleanArray(COLUMNS * ROWS)
    private val owners = ByteArray(COLUMNS * ROWS)

    /** The squares in the order in which someone got there. Those up to [done] have been left again. */
    private val reached = IntArray(COLUMNS * ROWS)
    private var count = 0
    private var done = 0

    fun lookAround(round: Round) {
        for (row in 0 until ROWS) for (column in 0 until COLUMNS) taken[row * COLUMNS + column] = round.hasLineIn(column, row)
    }

    /** The share of the board that is left for [at]'s snake after it has gone these [steps]. */
    fun share(at: Surroundings, xs: FloatArray, ys: FloatArray, steps: Int): Float {
        for (square in owners.indices) owners[square] = if (taken[square]) LINE else FREE
        // It leaves a line of its own, up to the last free square it comes to.
        var last = square(at.me.x, at.me.y)
        var end = -1
        var stepsToEnd = 0
        for (step in 1..steps) {
            val square = square(xs[step], ys[step])
            if (square == last) continue
            owners[last] = LINE
            last = square
            if (owners[square] == FREE) {
                end = square
                stepsToEnd = step
            }
        }
        if (end < 0) return 0f

        count = 0
        done = 0
        for (snake in at.round.snakes) if (snake.alive && snake !== at.me) reach(square(snake.x, snake.y), OTHERS)
        val others = count
        repeat((stepsToEnd * STRIDE * at.pace * Rules.STEP / SQUARE).toInt()) { spread() }
        if (owners[end] == OTHERS) return 0f
        reach(end, MINE)
        while (done < count) spread()
        return owners.count { it == MINE } / owners.size.toFloat()
    }

    private fun reach(square: Int, owner: Byte) {
        owners[square] = owner
        reached[count++] = square
    }

    /** Everyone goes on by one square. */
    private fun spread() {
        val end = count
        while (done < end) {
            val square = reached[done++]
            val owner = owners[square]
            val column = square % COLUMNS
            if (column > 0) visit(square - 1, owner)
            if (column < COLUMNS - 1) visit(square + 1, owner)
            if (square >= COLUMNS) visit(square - COLUMNS, owner)
            if (square < owners.size - COLUMNS) visit(square + COLUMNS, owner)
        }
    }

    private fun visit(square: Int, owner: Byte) {
        if (owners[square] == FREE) reach(square, owner)
    }

    companion object {
        const val COLUMNS = (Rules.ARENA_WIDTH / SQUARE).toInt()
        const val ROWS = (Rules.ARENA_HEIGHT / SQUARE).toInt()

        private const val FREE: Byte = 0
        private const val LINE: Byte = 1
        private const val MINE: Byte = 2
        private const val OTHERS: Byte = 3

        fun square(x: Float, y: Float) =
            (y / SQUARE).toInt().coerceIn(0, ROWS - 1) * COLUMNS + (x / SQUARE).toInt().coerceIn(0, COLUMNS - 1)
    }
}
