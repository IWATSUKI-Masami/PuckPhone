package jp.smdlab.puckphone.demo.maze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MazeTest {

    @Test
    fun `the wide maze for the puck held sideways reaches every cell`() {
        repeat(20) { seed ->
            val maze = Maze.generate(width = 13, height = 5, seed = seed)
            assertEquals(13 * 5, maze.reachableCellCount())
        }
    }

    @Test
    fun `every cell is reachable from the start`() {
        val maze = Maze.generate(width = 7, height = 15, seed = 1)
        assertEquals(7 * 15, maze.reachableCellCount())
    }

    @Test
    fun `a perfect maze has one passage fewer than cells`() {
        val maze = Maze.generate(width = 9, height = 19, seed = 42)
        assertEquals(9 * 19 - 1, maze.passageCount)
    }

    @Test
    fun `the same seed gives the same maze`() {
        val a = Maze.generate(width = 6, height = 12, seed = 7)
        val b = Maze.generate(width = 6, height = 12, seed = 7)
        assertEquals(a.walls(), b.walls())
        assertEquals(a.goal, b.goal)
    }

    @Test
    fun `different seeds give different mazes`() {
        val a = Maze.generate(width = 6, height = 12, seed = 1)
        val b = Maze.generate(width = 6, height = 12, seed = 2)
        assertNotEquals(a.walls(), b.walls())
    }

    @Test
    fun `the start is the corner and the goal is the farthest cell`() {
        val maze = Maze.generate(width = 5, height = 9, seed = 3)
        assertEquals(Cell(0, 0), maze.start)
        assertNotEquals(maze.start, maze.goal)
        assertTrue(maze.pathLength >= 2)
    }

    @Test
    fun `the outer border is always closed`() {
        val maze = Maze.generate(width = 4, height = 6, seed = 5)
        for (x in 0 until 4) {
            assertFalse(maze.isOpen(Cell(x, 0), Cell(x, -1)))
            assertFalse(maze.isOpen(Cell(x, 5), Cell(x, 6)))
        }
        val walls = maze.walls()
        assertTrue(walls.contains(Wall.horizontal(x = 0, y = 0)))
        assertTrue(walls.contains(Wall.vertical(x = 4, y = 5)))
    }

    @Test
    fun `open faces have no wall and closed faces have one`() {
        val maze = Maze.generate(width = 5, height = 5, seed = 11)
        val walls = maze.walls().toSet()
        for (x in 0 until 4) for (y in 0 until 5) {
            val open = maze.isOpen(Cell(x, y), Cell(x + 1, y))
            assertEquals(!open, walls.contains(Wall.vertical(x = x + 1, y = y)))
        }
        for (x in 0 until 5) for (y in 0 until 4) {
            val open = maze.isOpen(Cell(x, y), Cell(x, y + 1))
            assertEquals(!open, walls.contains(Wall.horizontal(x = x, y = y + 1)))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a maze needs at least two cells`() {
        Maze.generate(width = 1, height = 1, seed = 0)
    }
}
