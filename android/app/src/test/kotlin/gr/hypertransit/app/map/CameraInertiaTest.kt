package gr.hypertransit.app.map

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class CameraInertiaTest {
    private fun axis() = InertiaAxis(decay = 0.24, maxSpeed = 320.0, minStartSpeed = 14.0)

    /** Moves at [speed] degrees per second for [seconds], a sample every 10 ms, ending at time 0. */
    private fun InertiaAxis.drag(speed: Double, seconds: Double = 0.2) {
        val n = (seconds * 100).toInt()
        for (i in 0..n) track(speed * i / 100, (i - n) / 100.0)
    }

    @Test fun `starts at the speed of the last tenth of a second`() {
        val a = axis().apply { drag(100.0); release(0.01) }
        assertEquals(100.0, a.speed, 0.5)
    }

    @Test fun `is limited, in both directions`() {
        assertEquals(320.0, axis().apply { drag(1000.0); release(0.01) }.speed, 0.0)
        assertEquals(-320.0, axis().apply { drag(-1000.0); release(0.01) }.speed, 0.0)
    }

    @Test fun `slow turns, resting fingers and single samples leave nothing`() {
        assertEquals(0.0, axis().apply { drag(10.0); release(0.01) }.speed, 0.0)
        assertEquals(0.0, axis().apply { drag(100.0); release(0.2) }.speed, 0.0)
        assertEquals(0.0, axis().apply { track(5.0, 0.0); release(0.01) }.speed, 0.0)
        assertEquals(0.0, axis().apply { release(0.0) }.speed, 0.0)
    }

    @Test fun `coasts the same distance at any frame rate and then stops`() {
        fun distance(dt: Double): Double {
            val a = axis().apply { drag(200.0); release(0.01) }
            var sum = 0.0
            var frames = 0
            while (a.speed != 0.0) {
                sum += a.step(dt)
                assertTrue(++frames < 1000)
            }
            return sum
        }
        // All of it is speed × decay; the last crawl is cut off.
        assertEquals(200 * 0.24, distance(1 / 60.0), 0.6)
        assertEquals(distance(1 / 120.0), distance(1 / 30.0), 0.2)
    }

    @Test fun `a bearing going through north does not jump`() {
        assertEquals(361.0, InertiaAxis.unwrap(1.0, 359.0), 1e-9)
        assertEquals(-2.0, InertiaAxis.unwrap(358.0, 1.0), 1e-9)
        assertEquals(722.0, InertiaAxis.unwrap(2.0, 719.0), 1e-9)
        assertEquals(40.0, InertiaAxis.unwrap(40.0, null), 0.0)
        assertTrue(abs(InertiaAxis.unwrap(10.0, 10.0) - 10) < 1e-9)
    }
}
