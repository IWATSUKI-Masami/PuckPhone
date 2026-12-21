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
    fun `a hop lifts the ball and it lands again, not hopping twice in the air`() {
        val up = game().hop()
        assertTrue(up.climb > 0f)
        val inAir = up.step(dt, flat)
        assertTrue(inAir.height > 0f)
        assertEquals(inAir.climb, inAir.hop().climb, 0f)
        var later = inAir
        repeat((2f / dt).toInt()) { later = later.step(dt, flat) }
        assertEquals(0f, later.height, 0f)
        assertEquals(0f, later.climb, 0f)
    }

    @Test
    fun `in the air the tilt does not push the ball`() {
        val tilted = Vec3(3f, 0f, -9f)
        val up = game().hop().step(dt, flat)
        val inAir = up.step(dt, tilted)
        assertEquals(up.ball.velocity.length, inAir.ball.velocity.length, 1e-5f)
        val rolling = game().step(dt, tilted).step(dt, tilted)
        assertTrue(rolling.ball.velocity.length > 0f)
    }

    @Test
    fun `after the goal neither hop nor brake does anything`() {
        val done = game().withBall(Ball(game().maze.goal.center())).step(dt, flat)
        assertTrue(done.finished)
        assertEquals(done, done.hop())
        assertEquals(done, done.brake())
    }

    @Test
    fun `a brake takes most of the ball's speed`() {
        val g = game().withBall(Ball(Vec2(0.5f, 0.5f), Vec2(2f, 0f), resting = false)).brake()
        assertEquals(2f * MazeGame.BRAKE_KEEPS, g.ball.velocity.length, 1e-5f)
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
