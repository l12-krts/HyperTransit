package gr.hypertransit.app.system

import android.view.Surface
import gr.hypertransit.app.core.supersedes
import gr.hypertransit.app.core.trueHeading
import org.junit.Assert.*
import org.junit.Test

class HeadingTest {
    /** Rows are east, north and up; columns the device's right, top and front. */
    private fun matrix(right: List<Int>, top: List<Int>, front: List<Int>) =
        FloatArray(9) { listOf(right, top, front)[it % 3][it / 3].toFloat() }

    private val east = listOf(1, 0, 0)
    private val north = listOf(0, 1, 0)
    private val west = listOf(-1, 0, 0)
    private val south = listOf(0, -1, 0)
    private val up = listOf(0, 0, 1)

    private fun heading(m: FloatArray, rotation: Int = Surface.ROTATION_0, declination: Double = 0.0) = trueHeading(m, rotation, declination)!!

    @Test fun `flat on the table the top edge points the way`() {
        assertEquals(0.0, heading(matrix(east, north, up)), 1e-6)
        assertEquals(90.0, heading(matrix(south, east, up)), 1e-6)
        assertEquals(270.0, heading(matrix(north, west, up)), 1e-6)
    }

    @Test fun `held upright the back points the way`() {
        // Facing north, the screen looks back south at the rider.
        assertEquals(0.0, heading(matrix(east, up, south)), 1e-6)
        assertEquals(90.0, heading(matrix(south, up, west)), 1e-6)
    }

    @Test fun `turned sideways it still counts from the top of the picture`() {
        // Turned a quarter to the left the picture's top is the device's left edge.
        assertEquals(0.0, heading(matrix(south, east, up), Surface.ROTATION_90), 1e-6)
        assertEquals(0.0, heading(matrix(north, west, up), Surface.ROTATION_270), 1e-6)
        assertEquals(0.0, heading(matrix(west, south, up), Surface.ROTATION_180), 1e-6)
    }

    @Test fun `declination turns magnetic into true north`() {
        assertEquals(5.0, heading(matrix(east, north, up), declination = 5.0), 1e-6)
        assertEquals(355.0, heading(matrix(east, north, up), declination = -5.0), 1e-6)
    }

    @Test fun `a rough fix does not replace a good recent one`() {
        assertTrue(supersedes(10f, 10f, 1.0))
        assertTrue(supersedes(5f, 40f, 0.0))
        assertFalse(supersedes(400f, 8f, 5.0))
        assertTrue(supersedes(400f, 8f, 30.0))
        assertFalse(supersedes(5f, 5f, -3.0))
    }
}
