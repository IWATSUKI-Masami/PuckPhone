package jp.smdlab.puckphone.demo.maze

import kotlin.random.Random

/** A cell of the maze grid: x to the right, y down (screen order). */
data class Cell(val x: Int, val y: Int) {
    operator fun plus(d: Cell) = Cell(x + d.x, y + d.y)
}

/**
 * A wall on a grid line, one cell long. A vertical wall lies on the line x (between cells x-1 and x)
 * from y to y+1; a horizontal wall lies on the line y (between rows y-1 and y) from x to x+1.
 */
data class Wall(val x: Int, val y: Int, val isVertical: Boolean) {
    companion object {
        fun vertical(x: Int, y: Int) = Wall(x, y, isVertical = true)
        fun horizontal(x: Int, y: Int) = Wall(x, y, isVertical = false)
    }
}

/**
 * A perfect 2D maze of width × height cells: every cell is reachable from every other by exactly
 * one path. The start is the top-left cell and the goal the cell farthest from it.
 * Ported from TekkyuAR's 3D Maze (randomized depth-first search; the same seed gives the same maze).
 */
class Maze private constructor(
    val width: Int,
    val height: Int,
    private val passages: Set<Pair<Cell, Cell>>,
) {
    val start = Cell(0, 0)
    val goal: Cell
    /** Number of cells on the path from the start to the goal, both included. */
    val pathLength: Int

    init {
        val (far, length) = farthestFrom(start)
        goal = far
        pathLength = length
    }

    val passageCount: Int get() = passages.size

    /** The walls as segments for the ball, built once per maze. */
    val wallSegments: List<Segment> by lazy { walls().map { it.toSegment() } }

    fun contains(c: Cell) = c.x in 0 until width && c.y in 0 until height

    /** True when the face between two neighbouring cells is open. */
    fun isOpen(a: Cell, b: Cell) = key(a, b) in passages

    /** Every closed face, the outer border included, each once. */
    fun walls(): List<Wall> {
        val result = mutableListOf<Wall>()
        for (y in 0 until height) for (x in 0..width) {
            if (x == 0 || x == width || !isOpen(Cell(x - 1, y), Cell(x, y))) result += Wall.vertical(x, y)
        }
        for (y in 0..height) for (x in 0 until width) {
            if (y == 0 || y == height || !isOpen(Cell(x, y - 1), Cell(x, y))) result += Wall.horizontal(x, y)
        }
        return result
    }

    /** Number of cells reachable from the start (all of them in a valid maze). */
    fun reachableCellCount(): Int = distancesFrom(start).size

    private fun farthestFrom(from: Cell): Pair<Cell, Int> {
        val distance = distancesFrom(from)
        val far = distance.maxBy { it.value }
        return far.key to far.value
    }

    private fun distancesFrom(from: Cell): Map<Cell, Int> {
        val distance = mutableMapOf(from to 1)
        val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) {
            val cell = queue.removeFirst()
            for (d in DIRECTIONS) {
                val next = cell + d
                if (!contains(next) || next in distance || !isOpen(cell, next)) continue
                distance[next] = distance.getValue(cell) + 1
                queue.addLast(next)
            }
        }
        return distance
    }

    companion object {
        const val MAX_CELLS_PER_AXIS = 64
        private val DIRECTIONS = listOf(Cell(1, 0), Cell(-1, 0), Cell(0, 1), Cell(0, -1))

        fun generate(width: Int, height: Int, seed: Int): Maze {
            require(width in 1..MAX_CELLS_PER_AXIS && height in 1..MAX_CELLS_PER_AXIS && width * height >= 2) {
                "A maze needs 1..$MAX_CELLS_PER_AXIS cells per axis and at least 2 cells, got ${width}x$height"
            }
            val random = Random(seed)
            val inBounds = { c: Cell -> c.x in 0 until width && c.y in 0 until height }
            val visited = mutableSetOf(Cell(0, 0))
            val passages = mutableSetOf<Pair<Cell, Cell>>()
            val stack = ArrayDeque(listOf(Cell(0, 0)))
            while (stack.isNotEmpty()) {
                val cell = stack.last()
                val candidates = DIRECTIONS.map { cell + it }.filter { inBounds(it) && it !in visited }
                if (candidates.isEmpty()) {
                    stack.removeLast()
                    continue
                }
                val chosen = candidates[random.nextInt(candidates.size)]
                passages += key(cell, chosen)
                visited += chosen
                stack.addLast(chosen)
            }
            return Maze(width, height, passages)
        }

        private fun key(a: Cell, b: Cell): Pair<Cell, Cell> =
            if (a.x < b.x || (a.x == b.x && a.y <= b.y)) a to b else b to a
    }
}
