package jp.smdlab.puckphone.demo.maze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MazeGameTest {

    private val flat = Vec3(0f, 0f, -9.81f)
    private val dt = 1f / 60f

    private fun game() = MazeGame.start(Maze.generate(width = 5, height = 9, seed = 1))

    @Test
    fun `the ball starts at rest in the middle of the start cell`() {
        val g = game()
        assertEquals(Vec2(0.5f, 0.5f), g.ball.position)
        assertTrue(g.ball.resting)
        assertFalse(g.finished)
    }

    @Test
    fun `the clock runs while playing and stops at the goal`() {
        val g = game().step(dt, flat).step(dt, flat)
        assertEquals(2 * dt, g.elapsedSeconds, 1e-5f)
        val atGoal = g.withBall(Ball(g.maze.goal.center())).step(dt, flat)
        assertTrue(atGoal.finished)
        val later = atGoal.step(dt, flat)
        assertEquals(atGoal.elapsedSeconds, later.elapsedSeconds, 0f)
    }

    @Test
    fun `a drawn wall disappears after a while`() {
        // A stroke away from the ball becomes a wall
        val g = game().drawStroke(listOf(Vec2(2.0f, 0.1f), Vec2(2.0f, 0.9f)))
        assertEquals(1, g.drawnWalls.size)
        var later = g
        repeat(((MazeGame.DRAWN_WALL_SECONDS + 0.1f) / dt).toInt()) { later = later.step(dt, flat) }
        assertTrue(later.drawnWalls.isEmpty())
    }

    @Test
    fun `a stroke through the ball is not drawn, so the ball is never trapped inside a wall`() {
        val g = game().drawStroke(listOf(Vec2(0.5f, 0.1f), Vec2(0.5f, 0.9f)))
        assertTrue(g.drawnWalls.isEmpty())
    }

    @Test
    fun `tilting the puck rolls the ball through open passages only`() {
        // Tilt hard to the right for a few seconds: the ball must stay inside the maze
        val right = Vec3(9.81f * 0.5f, 0f, -9.81f * 0.86f)
        var g = game()
        repeat(240) { g = g.step(dt, right) }
        val p = g.ball.position
        assertTrue("inside: $p", p.x in 0f..5f && p.y in 0f..9f)
    }

    @Test
    fun `a long pause does not throw the ball through the walls`() {
        val g = game().step(2f, Vec3(0f, 9.81f, 0f))
        val p = g.ball.position
        assertTrue("inside: $p", p.x in 0f..5f && p.y in 0f..9f)
        assertEquals(MazeGame.MAX_STEP_SECONDS, g.elapsedSeconds, 1e-6f)
    }

    @Test
    fun `a broken tilt reading is ignored`() {
        val g = game()
        assertEquals(g, g.step(dt, Vec3(Float.NaN, 0f, 0f)))
        assertEquals(g, g.step(Float.NaN, flat))
    }

    @Test
    fun `restart puts the ball back and clears the clock`() {
        var g = game()
        repeat(30) { g = g.step(dt, Vec3(5f, 5f, -7f)) }
        val again = g.restart()
        assertEquals(Vec2(0.5f, 0.5f), again.ball.position)
        assertEquals(0f, again.elapsedSeconds, 0f)
    }
}
