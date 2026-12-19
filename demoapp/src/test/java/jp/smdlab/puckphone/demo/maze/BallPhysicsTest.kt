package jp.smdlab.puckphone.demo.maze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class BallPhysicsTest {

    private val settings = BallSettings()
    private val g = 50f // cells/s², the board's full gravity in these tests

    private fun run(
        ball: Ball,
        accel: Vec2,
        walls: List<Segment> = emptyList(),
        seconds: Float = 1f,
        dt: Float = 1f / 60f,
    ): Pair<Ball, Float> {
        var b = ball
        var maxImpact = 0f
        repeat((seconds / dt).toInt()) {
            val r = BallPhysics.step(b, accel, g, walls, dt, settings)
            b = r.ball
            maxImpact = maxOf(maxImpact, r.impactSpeed)
        }
        return b to maxImpact
    }

    @Test
    fun `on a level board the ball stays still`() {
        val start = Ball(Vec2(2f, 2f))
        val (end, _) = run(start, Vec2.ZERO)
        assertEquals(start.position, end.position)
    }

    @Test
    fun `a clear tilt rolls the ball downhill`() {
        val (end, _) = run(Ball(Vec2(2f, 2f)), Vec2(g * 0.3f, 0f), seconds = 0.5f)
        assertTrue("moved right: ${end.position}", end.position.x > 2.5f)
        assertEquals(2f, end.position.y, 1e-4f)
    }

    @Test
    fun `a slight tilt below the rolling resistance does not move a ball at rest`() {
        val slight = g * settings.rollingResistance * 0.5f
        val (end, _) = run(Ball(Vec2(2f, 2f)), Vec2(slight, 0f))
        assertEquals(2f, end.position.x, 1e-4f)
    }

    @Test
    fun `the ball never passes through a wall however fast`() {
        val wall = Segment(Vec2(5f, 0f), Vec2(5f, 4f))
        val (end, impact) = run(Ball(Vec2(1f, 2f)), Vec2(g * 20f, 0f), listOf(wall), seconds = 2f)
        assertTrue("stays left of the wall: ${end.position}", end.position.x <= 5f - settings.radius + 1e-3f)
        assertTrue("hit the wall", impact > 0f)
    }

    @Test
    fun `a hit reverses the speed into the wall and loses some of it`() {
        val wall = Segment(Vec2(3f, 0f), Vec2(3f, 4f))
        val ball = Ball(Vec2(3f - settings.radius - 0.01f, 2f), Vec2(4f, 0f))
        val r = BallPhysics.step(ball, Vec2.ZERO, g, listOf(wall), 1f / 60f, settings)
        assertTrue("bounced back: ${r.ball.velocity}", r.ball.velocity.x < 0f)
        assertTrue(-r.ball.velocity.x < 4f)
        assertEquals(4f, r.impactSpeed, 0.5f)
    }

    @Test
    fun `a ball pushed into a corner rests there`() {
        val walls = listOf(Segment(Vec2(0f, 0f), Vec2(0f, 4f)), Segment(Vec2(0f, 4f), Vec2(4f, 4f)))
        val accel = Vec2(-g * 0.3f, g * 0.3f)
        val (settled, _) = run(Ball(Vec2(1f, 3f)), accel, walls, seconds = 2f)
        val (later, _) = run(settled, accel, walls, seconds = 1f)
        assertTrue(settled.resting)
        assertEquals(settled.position, later.position)
    }

    @Test
    fun `rolling along a wall is not a series of hits`() {
        val wall = Segment(Vec2(3f, -10f), Vec2(3f, 10f))
        val leaning = Ball(Vec2(3f - settings.radius, 0f), resting = false)
        // pressed into the wall to the right while rolling down along it
        val (end, impact) = run(leaning, Vec2(60f, 40f), listOf(wall), seconds = 0.5f)
        assertEquals(0f, impact, 0f)
        assertTrue("rolled down: ${end.position}", end.position.y > 1f)
    }

    @Test
    fun `a flat board feels no in-plane gravity`() {
        val a = BoardTilt.inPlaneAcceleration(Vec3(0f, 0f, -9.81f), gravityScale = 1f, cellSizeMetres = 0.01f)
        assertEquals(0f, a.x, 1e-4f)
        assertEquals(0f, a.y, 1e-4f)
    }

    @Test
    fun `tilting the board 30 degrees gives half of the scaled gravity along the slope`() {
        val angle = (PI / 6).toFloat()
        val gravityInBoard = Vec3(9.81f * sin(angle), 0f, -9.81f * cos(angle))
        val a = BoardTilt.inPlaneAcceleration(gravityInBoard, gravityScale = 0.3f, cellSizeMetres = 0.01f)
        assertEquals(9.81f * 0.5f * 0.3f / 0.01f, a.x, 0.5f)
        assertEquals(0f, a.y, 1e-3f)
    }
}
