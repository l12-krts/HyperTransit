package gr.hypertransit.app

import gr.hypertransit.app.core.*
import org.junit.Assert.*
import org.junit.Test

class VariantTest {
    private val line = Line("oasa:314", Mode.BUS, "314", "Ραφήνα", null, "#0055AA", "#FFFFFF", "oasa")
    private fun pattern(id: String, dir: Int, vararg stops: String, shape: List<List<Double>> = listOf(listOf(23.7, 38.0), listOf(23.9, 38.0))) =
        Pattern(id, "to $id", dir, stops.toList(), shape)

    private val out = pattern("out", 0, "a", "b", "c", "d")
    private val back = pattern("back", 1, "d", "c", "b", "a")
    private val short = pattern("short", 0, "a", "b", "c")
    private val beta = pattern("beta", 0, "a", "x", "y", "z")
    private val detail = LineDetail(
        line, listOf(out, back, short, beta),
        listOf(LineVariant("v1", "314", "Ραφήνα", patterns = listOf("out", "back")), LineVariant("v2", "314Β", "Βουτζάς", patterns = listOf("beta"))),
    )

    @Test fun `variant and direction pick one pattern`() {
        assertEquals("out", FocusRoute.of(detail, 0, 0)!!.pattern.id)
        assertEquals("back", FocusRoute.of(detail, 0, 1)!!.pattern.id)
        assertEquals("beta", FocusRoute.of(detail, 1, 0)!!.pattern.id)
    }

    @Test fun `out of range falls back to the first`() {
        assertEquals("beta", FocusRoute.of(detail, 1, 1)!!.pattern.id)
        assertEquals("out", FocusRoute.of(detail, 9, 9)!!.pattern.id)
        assertNull(FocusRoute.of(LineDetail(line), 0, 0))
    }

    @Test fun `only the variant changes the camera id`() {
        assertEquals(FocusRoute.of(detail, 0, 0)!!.id, FocusRoute.of(detail, 0, 1)!!.id)
        assertNotEquals(FocusRoute.of(detail, 0, 0)!!.id, FocusRoute.of(detail, 1, 0)!!.id)
    }

    @Test fun `short turns count as the variant's vehicles, other variants do not`() {
        assertEquals(setOf("out", "back", "short"), FocusRoute.of(detail, 0, 0)!!.vehiclePatterns)
        assertEquals(setOf("beta"), FocusRoute.of(detail, 1, 0)!!.vehiclePatterns)
    }

    @Test fun `an older backend without variants gets the longest pattern of each direction`() {
        val old = detail.copy(variants = null)
        assertEquals(listOf("out", "back"), old.allVariants.single().patterns)
    }

    @Test fun `a route that comes back on its street is drawn in two lanes`() {
        fun row(lat: Double, r: IntProgression) = r.map { LatLon(lat, 23.7 + it * 0.001) }
        assertFalse(Geo.retraces(row(38.0, 0..60)))
        assertTrue(Geo.retraces(row(38.0, 0..60) + row(38.0, 60 downTo 0)))
        // A parallel street 200 m away is not the same street.
        assertFalse(Geo.retraces(row(38.0, 0..60) + row(38.002, 60 downTo 0)))
    }
}
