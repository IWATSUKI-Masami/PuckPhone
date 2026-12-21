package jp.smdlab.puckphone.demo.maze

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GlbTest {

    private val look = Look(1f, 1f, 1f, 0f, 0.5f)

    @Test
    fun `a glb has the header, a json chunk and a binary chunk, all 4-byte aligned`() {
        val glb = Glb.write(listOf(MeshBuilder().box(0f, 0f, 0f, 1f, 2f, 3f).build(look)))
        val b = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46546C67, b.getInt(0))
        assertEquals(2, b.getInt(4))
        assertEquals(glb.size, b.getInt(8))
        val jsonLength = b.getInt(12)
        assertEquals(0x4E4F534A, b.getInt(16))
        assertEquals(0, jsonLength % 4)
        val binLength = b.getInt(20 + jsonLength)
        assertEquals(0x004E4942, b.getInt(24 + jsonLength))
        assertEquals(glb.size, 28 + jsonLength + binLength)
        val json = String(glb, 20, jsonLength, Charsets.UTF_8)
        // A box: 24 vertices (4 a face, for flat normals) and 36 indices
        assertTrue(json.contains("\"count\":24"))
        assertTrue(json.contains("\"count\":36"))
        assertTrue(json.contains("\"max\":[1.0,2.0,3.0]"))
    }

    @Test
    fun `a box's faces point outward`() {
        val mesh = MeshBuilder().box(-1f, -1f, -1f, 1f, 1f, 1f).build(look)
        for (t in mesh.indices.indices step 3) {
            val (a, b, c) = (0..2).map { mesh.indices[t + it] }
            fun p(i: Int) = FloatArray(3) { mesh.positions[i * 3 + it] }
            val u = FloatArray(3) { p(b)[it] - p(a)[it] }
            val v = FloatArray(3) { p(c)[it] - p(a)[it] }
            val n = floatArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
            val centre = FloatArray(3) { (p(a)[it] + p(b)[it] + p(c)[it]) / 3 }
            assertTrue((0..2).sumOf { (n[it] * centre[it]).toDouble() } > 0)
        }
    }

    @Test
    fun `a sphere's faces point outward`() {
        val mesh = MeshBuilder().sphere(0f, 0f, 0f, 1f, segments = 8, rings = 6).build(look)
        var outward = 0
        for (t in mesh.indices.indices step 3) {
            val (a, b, c) = (0..2).map { mesh.indices[t + it] }
            fun p(i: Int) = FloatArray(3) { mesh.positions[i * 3 + it] }
            val u = FloatArray(3) { p(b)[it] - p(a)[it] }
            val v = FloatArray(3) { p(c)[it] - p(a)[it] }
            val n = floatArrayOf(u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0])
            val centre = FloatArray(3) { (p(a)[it] + p(b)[it] + p(c)[it]) / 3 }
            val dot = (0..2).sumOf { (n[it] * centre[it]).toDouble() }
            // Triangles squeezed to a line at the poles have no direction
            if (kotlin.math.abs(dot) > 1e-6) assertTrue(dot > 0).also { outward++ }
        }
        assertTrue(outward > 0)
    }
}
