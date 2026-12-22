package gr.hypertransit.app.map

import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import gr.hypertransit.app.Detent
import gr.hypertransit.app.FocusRoute
import gr.hypertransit.app.core.*
import org.junit.Assert.*
import org.junit.Test

class MapFeaturesTest {
    private val syntagma = StationMarker("s1", listOf("metro:1", "tram:1"), "metro+tram", "Σύνταγμα", "Syntagma", LatLon(37.9755, 23.7348))

    private fun stop(id: String, vararg modes: Mode) = Stop(id, "Στάση", "Stop", lat = 38.0, lon = 23.7, modes = modes.toList())
    private fun line(id: String, color: String) =
        Line(id = id, mode = Mode.BUS, label = "550", name = "", nameEn = null, color = color, textColor = "#000000", source = "")

    @Test fun `every stop has an icon that exists`() {
        val stops = listOf(
            stop("ktel:1", Mode.BUS) to "ktel",
            stop("a", Mode.MUNICIPAL) to "municipal",
            stop("a", Mode.BUS) to "bus",
            stop("a", Mode.TROLLEY) to "trolley",
            stop("a", Mode.BUS, Mode.TROLLEY) to "bus+trolley",
        )
        for ((s, key) in stops) assertEquals(key, MapIcons.stopKey(s))
        assertTrue(MapIcons.stopKeys.containsAll(stops.map { it.second }))
        assertEquals("proastiakos+metro", MapIcons.railKey(stop("a", Mode.METRO, Mode.SUBURBAN)))
        assertEquals("metro", MapIcons.railKey(stop("a", Mode.RAIL)))
        assertEquals(15, MapIcons.railKeys.toSet().size)
        assertTrue(MapIcons.railKeys.containsAll(listOf("metro", "ose+proastiakos+metro", "metro+tram")))
    }

    @Test fun `a booth on a station steps out from under its icon`() {
        val at = syntagma.coordinate
        assertEquals(0.0 to 0.0, MapFeatures.ticketOffset(at, emptyList()))
        assertEquals(0.0 to 0.0, MapFeatures.ticketOffset(LatLon(at.lat + 0.001, at.lon), listOf(syntagma)))
        // Same spot: to the right, past half of a two-logo stack.
        val (x, y) = MapFeatures.ticketOffset(at, listOf(syntagma))
        assertEquals((44 - 3.5 + 4) * 1.1 / 2 + 13, x, 1e-6)
        assertEquals(0.0, y, 1e-6)
        // North of it: up, which is negative on screen.
        assertEquals(-(26 * 1.1 / 2 + 13), MapFeatures.ticketOffset(LatLon(at.lat + 0.0002, at.lon), listOf(syntagma)).second, 1e-6)
    }

    @Test fun `the selected marker takes the place of the station's own icon`() {
        val stations = MapFeatures.byMember(RailNetwork(emptyList(), listOf(syntagma)))
        val tram = MapFeatures.selected(stop("tram:1", Mode.TRAM), stations, greek = true)!!
        assertEquals(SelectedMarker("s1", syntagma.coordinate, "metro+tram", false, "Σύνταγμα"), tram)
        val bus = MapFeatures.selected(stop("b", Mode.BUS), stations, greek = false)!!
        assertEquals(SelectedMarker("b", LatLon(38.0, 23.7), "bus", true, "Stop"), bus)
        assertNull(MapFeatures.selected(null, stations, greek = true))
    }

    @Test fun `only the ends of a route are terminals, and stations never`() {
        val stops = listOf(stop("a", Mode.BUS), stop("b", Mode.BUS), stop("c", Mode.METRO)).associateBy { it.id }
        val detail = LineDetail(line("l", "#123456"), stops = stops)
        val route = FocusRoute("l", Pattern("p", stops = listOf("a", "b", "missing", "c")), listOf(LatLon(38.0, 23.7), LatLon(38.1, 23.7)), false, emptySet())
        val features = MapFeatures.focusStops(detail, route, greek = true).features()!!
        assertEquals(listOf("a", "b", "c"), features.map { it.getStringProperty("id") })
        assertEquals(listOf(true, false, false), features.map { it.getBooleanProperty("terminal") })
        assertEquals("#123456", MapFeatures.focusLine(detail, route).features()!!.single().getStringProperty("color"))
        assertTrue(MapFeatures.focusLine(detail, route.copy(coordinates = emptyList())).features()!!.isEmpty())
        assertTrue(MapFeatures.focusLine(null, null).features()!!.isEmpty())
    }

    @Test fun `vehicles carry their line's colors`() {
        val v = Vehicle("v", "l", Mode.BUS, lat = 38.0, lon = 23.7, at = 0.0, kind = PositionKind.GPS)
        val tracks = VehicleTracks().apply { ingest(listOf(v, v.copy(id = "w", line = "?", kind = PositionKind.ESTIMATE)), 0.0) }
        tracks.tick(0.0)
        val (known, unknown) = MapFeatures.vehicles(tracks.rendered.sortedBy { it.vehicle.id }, mapOf("l" to line("l", "#123456"))).features()!!
        assertEquals("#123456", known.getStringProperty("color"))
        assertTrue(known.getBooleanProperty("gps"))
        assertEquals("#007AFF", unknown.getStringProperty("color"))
        assertFalse(unknown.getBooleanProperty("gps"))
    }

    @Test fun `indoor features of one level, in every shape`() {
        val map = AppJson.decodeFromString<IndoorMap>(
            """{"station":{"id":"s","name":"Σ","lat":38,"lon":23.7},"features":[
            {"properties":{"kind":"entrance","ref":"A"},"geometry":{"type":"Point","coordinates":[23.7,38]}},
            {"properties":{"kind":"platform","level":"-1;-2"},"geometry":{"type":"LineString","coordinates":[[23.7,38],[23.8,38]]}},
            {"properties":{"kind":"room","level":"-2"},"geometry":{"type":"Polygon","coordinates":[[[23.7,38],[23.8,38],[23.8,38.1],[23.7,38]]]}},
            {"properties":{"kind":"room"},"geometry":{"type":"Unheard","coordinates":[]}}]}""",
        )
        assertEquals(listOf("entrance", "platform"), MapFeatures.indoor(map, "-1").features()!!.map { it.getStringProperty("kind") })
        val all = MapFeatures.indoor(map, null).features()!!.map { it.geometry() }
        assertEquals(Point.fromLngLat(23.7, 38.0), all[0])
        assertTrue(all[1] is LineString)
        assertTrue(all[2] is Polygon)
        assertEquals(3, all.size)
    }

    @Test fun `routes fit between the top bar and the sheet`() {
        // A phone 800 dp tall at density 2 with a 24 dp gesture bar.
        assertEquals(224.0, sheetInset(Detent.COLLAPSED, 1600.0, 48.0, 2.0), 0.0)
        assertEquals(720.0, sheetInset(Detent.MEDIUM, 1600.0, 48.0, 2.0), 0.0)
        assertEquals(FitPadding(240.0, 80.0, 800.0), fitPadding(1600.0, 720.0, 2.0))
        // On a very low screen the margins give way.
        val low = fitPadding(600.0, 270.0, 2.0)
        assertEquals(450.0, low.top + low.bottom, 1e-6)
    }
}
