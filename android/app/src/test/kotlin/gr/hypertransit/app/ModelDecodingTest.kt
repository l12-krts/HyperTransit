package gr.hypertransit.app

import gr.hypertransit.app.core.*
import org.junit.Assert.*
import org.junit.Test

class ModelDecodingTest {
    @Test fun `a line with missing or unknown fields still decodes`() {
        val l = AppJson.decodeFromString<Line>("""{"id":"oasa:Α1","mode":"hovercraft","label":null,"new":{"a":1}}""")
        assertEquals("Α1", l.label)
        assertEquals("Α1", l.name)
        assertEquals(Mode.BUS, l.mode)
        assertEquals("#6B7280", l.color)
    }

    @Test fun `a line survives the disk cache`() {
        val l = Line("m:3", Mode.METRO, "M3", "Γραμμή 3", "Line 3", "#0055AA", "#FFFFFF", "stasy")
        assertEquals(l, AppJson.decodeFromString<Line>(AppJson.encodeToString(l)))
    }

    @Test fun `a vehicle decodes with and without the optional fields`() {
        val r = AppJson.decodeFromString<VehiclesResponse>(
            """{"updatedAt":1,"nextUpdateAt":2.5,"vehicles":[
              {"id":"a","line":"l","mode":"bus","lat":38,"lon":23.7,"at":10,"kind":"gps","bearing":90,"path":[[23.7,38],[23.8,38]]},
              {"id":"b","line":"l","mode":"metro","lat":38,"lon":23.7,"at":10,"kind":"estimate","delaySec":-30}]}""",
        )
        assertTrue(r.vehicles[0].isGps)
        assertFalse(r.vehicles[1].isGps)
        assertNull(r.vehicles[1].path)
        assertEquals(-30.0, r.vehicles[1].delaySec!!, 0.0)
    }

    @Test fun `stop rows skip modes this app does not know`() {
        val s = StopIndex.parse("""{"stops":[["oasa:1","ΣΥΝΤΑΓΜΑ",37.97,23.73,["bus","ferry","metro"],["a","b"]]]}""").single()
        assertEquals(listOf(Mode.BUS, Mode.METRO), s.modes)
        assertTrue(s.isStation)
        assertEquals(listOf("a", "b"), s.lines)
    }

    @Test fun `the rail network keeps lanes, and a station is a member of its own cluster`() {
        val n = RailNetwork.parse(
            """{"lines":{"type":"FeatureCollection","features":[
              {"type":"Feature","properties":{"id":"m1","color":"#00AA00","offset":-0.5},"geometry":{"type":"LineString","coordinates":[[23.7,38.0],[23.8,38.1]]}}]},
            "stations":{"type":"FeatureCollection","features":[
              {"type":"Feature","properties":{"id":"s1","icon":"ose+metro","name":"Λαρίσης","members":["s2"]},"geometry":{"type":"Point","coordinates":[23.72,37.99]}}]}}""",
        )
        assertEquals(-0.5, n.lines[0].offset, 0.0)
        assertEquals(LatLon(38.0, 23.7), n.lines[0].coordinates[0])
        assertEquals(listOf("s2", "s1"), n.stations[0].members)
        assertEquals("Λαρίσης", n.stations[0].displayName(greek = false))
    }

    @Test fun `indoor features show on their own levels`() {
        fun f(level: String?) = IndoorFeature("x", IndoorFeature.Properties("lift", level), IndoorFeature.Geometry("Point", AppJson.parseToJsonElement("[1,2]")))
        assertTrue(f(null).isOn("-1"))
        assertTrue(f("-1; 0").isOn("0"))
        assertFalse(f("-1;0").isOn("1"))
        assertTrue(f("-1").isOn(null))
    }

    @Test fun `what we send leaves out empty fields`() {
        assertEquals("""{"title":"A"}""", AppJson.encodeToString(HistoryPayload("A")))
        assertEquals("""{"kind":"stop","ref":"x"}""", AppJson.encodeToString(Favorite(Favorite.Kind.STOP, "x")))
    }

    @Test fun `a leg without a shape is drawn as a straight line`() {
        val leg = AppJson.decodeFromString<Leg>("""{"kind":"walk","mode":"walk","from":{"lat":1,"lon":2},"to":{"lat":3,"lon":4},"departAt":1,"arriveAt":2,"shape":[]}""")
        assertEquals(listOf(LatLon(1.0, 2.0), LatLon(3.0, 4.0)), leg.drawnCoordinates)
    }
}
