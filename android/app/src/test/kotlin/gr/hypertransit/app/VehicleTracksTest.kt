package gr.hypertransit.app

import gr.hypertransit.app.core.*
import org.junit.Assert.*
import org.junit.Test

class VehicleTracksTest {
    private val start = LatLon(38.0, 23.70)

    /** East along a parallel for about 4.4 km. */
    private val east = listOf(listOf(23.70, 38.0), listOf(23.72, 38.0), listOf(23.75, 38.0))
    private fun bus(at: Double, lon: Double = 23.70, speed: Double? = 10.0, path: List<List<Double>>? = east) =
        Vehicle("v", "l", Mode.BUS, lat = 38.0, lon = lon, at = at, speed = speed, path = path, bearing = 0.0)

    private fun VehicleTracks.at(now: Double): LatLon {
        tick(now)
        return positionOf("v")!!
    }

    @Test fun `moves along its path at its speed`() {
        val t = VehicleTracks().apply { ingest(listOf(bus(100.0)), 100.0) }
        assertEquals(0.0, Geo.distance(start, t.at(100.0)), 0.5)
        assertEquals(200.0, Geo.distance(start, t.at(120.0)), 1.0)
        repeat(60) { t.tick(121.0) }
        assertEquals(90.0, t.rendered.single().bearing, 1.0)
    }

    @Test fun `stops guessing 90 seconds after the last fix`() {
        val t = VehicleTracks().apply { ingest(listOf(bus(100.0)), 100.0) }
        assertEquals(900.0, Geo.distance(start, t.at(190.0)), 2.0)
        assertEquals(900.0, Geo.distance(start, t.at(900.0)), 2.0)
    }

    @Test fun `never runs past the end of its path`() {
        val t = VehicleTracks().apply { ingest(listOf(bus(100.0, speed = 100.0)), 100.0) }
        assertEquals(23.75, t.at(190.0).lon, 1e-6)
    }

    @Test fun `without a path it stays on the fix`() {
        val t = VehicleTracks().apply { ingest(listOf(bus(100.0, path = null)), 100.0) }
        assertEquals(start, t.at(160.0))
    }

    @Test fun `a new fix is eased into, never jumped to`() {
        val t = VehicleTracks().apply { ingest(listOf(bus(100.0, path = null)), 100.0) }
        t.at(130.0)
        t.ingest(listOf(bus(130.0, lon = 23.71, path = null)), 130.0)
        assertEquals(23.70, t.at(130.0).lon, 1e-9)
        assertEquals(23.705, t.at(130.0 + VehicleTracks.BLEND / 2).lon, 1e-9)
        assertEquals(23.71, t.at(130.0 + VehicleTracks.BLEND).lon, 1e-9)
        assertEquals(23.71, t.at(140.0).lon, 1e-9)
    }

    @Test fun `vehicles missing from the answer go away`() {
        val t = VehicleTracks().apply { ingest(listOf(bus(100.0)), 100.0) }
        t.ingest(emptyList(), 110.0)
        assertTrue(t.isEmpty)
        assertTrue(t.rendered.isEmpty())
    }

    @Test fun `headings turn the short way round`() {
        assertEquals(0.0, Geo.lerpAngle(350.0, 10.0, 0.5), 1e-9)
        assertEquals(0.0, Geo.lerpAngle(10.0, 350.0, 0.5), 1e-9)
    }
}
