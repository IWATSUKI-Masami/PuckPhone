package jp.smdlab.puckphone.host

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PuckFilmTest {

    @Test
    fun `the 15 mm film's markers are centred on the face, a module apart`() {
        // 3 x 7 of 15 mm with 2.5 mm between: 50 x 120 mm, centred
        val first = PuckFilm.corners(50)!!
        assertEquals(-25.0 to -60.0, first[0])
        assertEquals(-10.0 to -60.0, first[1])
        assertEquals(-10.0 to -45.0, first[2])
        assertEquals(-25.0 to -45.0, first[3])
        val second = PuckFilm.corners(51)!!
        assertEquals(-7.5, second[0].first, 1e-9)
        val last = PuckFilm.corners(70)!!
        assertEquals(25.0 to 60.0, last[2])
    }

    @Test
    fun `the 21 mm film is read too, and other ids are not the face's`() {
        // 2 x 5 of 21 mm with 3.5 mm between: 45.5 x 119 mm
        assertEquals(-22.75, PuckFilm.corners(24)!![0].first, 1e-9)
        assertEquals(59.5, PuckFilm.corners(33)!![2].second, 1e-9)
        assertNull(PuckFilm.corners(23))
        assertNull(PuckFilm.corners(34))
        assertNull(PuckFilm.corners(88))
        // The back film: 2 x 4 of 24 mm with 4 mm between, 52 x 108 mm
        assertEquals(-26.0 to -54.0, PuckFilm.corners(80)!![0])
        assertEquals(26.0 to 54.0, PuckFilm.corners(87)!![2])
    }

    @Test
    fun `a rotation goes to a quaternion and back`() {
        val r = Rigid.fromQuaternion(0.3, -0.5, 0.2, 0.78, doubleArrayOf(0.1, 0.2, 0.3))
        val q = r.quaternion()
        val back = Rigid.fromQuaternion(q[0], q[1], q[2], q[3], r.translation)
        assertArrayEquals(r.rotation, back.rotation, 1e-9)
    }

    @Test
    fun `half turns about each axis go to a quaternion and back`() {
        // trace <= 0: the three other branches of quaternion()
        for (q in listOf(doubleArrayOf(1.0, 0.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0, 0.0), doubleArrayOf(0.0, 0.0, 1.0, 0.0))) {
            val r = Rigid.fromQuaternion(q[0], q[1], q[2], q[3], DoubleArray(3))
            val back = r.quaternion()
            val sign = if (back.zip(q.toList()).sumOf { (a, b) -> a * b } < 0) -1.0 else 1.0
            assertArrayEquals(q, DoubleArray(4) { sign * back[it] }, 1e-9)
        }
    }

    @Test
    fun `transforms compose second after first`() {
        val quarter = Rigid(doubleArrayOf(0.0, -1.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0), doubleArrayOf(1.0, 0.0, 0.0))
        val shift = Rigid(Rigid.IDENTITY.rotation, doubleArrayOf(0.0, 2.0, 0.0))
        // shift, then a quarter turn about z, then +x
        assertArrayEquals(doubleArrayOf(-1.0, 0.0, 0.0), (quarter * shift).apply(DoubleArray(3)), 1e-12)
    }

    @Test
    fun `the provider's rows read as a transform, a broken one does not`() {
        val rows = listOf(0.0, -1.0, 0.0, 0.01, 1.0, 0.0, 0.0, 0.02, 0.0, 0.0, 1.0, 0.03)
        assertArrayEquals(doubleArrayOf(0.01, 0.02, 0.03), Rigid.fromRows(rows)!!.translation, 1e-12)
        assertNull(Rigid.fromRows(rows.map { it * 2 }))
        assertNull(Rigid.fromRows(rows.take(8)))
    }
}
