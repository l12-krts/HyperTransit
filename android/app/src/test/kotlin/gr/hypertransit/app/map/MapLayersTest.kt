package gr.hypertransit.app.map

import org.junit.Assert.*
import org.junit.Test

class MapLayersTest {
    private val map = MapLayers()

    private fun text(id: String) = map.layers.first { it.layerId == id }.toString()

    @Test fun `every layer has its own name and a source that exists`() {
        assertEquals(map.layers.size, map.layers.map { it.layerId }.toSet().size)
        val sources = map.sources.map { it.sourceId }
        for (l in map.layers) assertTrue(l.layerId, sources.any { "source = $it," in l.toString() })
    }

    @Test fun `the focused line and the selected stop leave the map's own copy out`() {
        map.focus("m3", dims = true)
        assertTrue("[!=, [get, id], m3]" in text("rail-lines"))
        assertTrue("[!=, [get, id], m3]" in text("rail-casing"))
        assertTrue("line-opacity = 0.35" in text("rail-lines"))
        map.select("s1")
        for (id in listOf("rail-stations", "rail-station-labels", "bus-stops")) assertTrue("[!=, [get, id], s1]" in text(id))
    }

    @Test fun `a route that retraces keeps to the right`() {
        assertTrue("16.0, 0.0]" in text("focus-line"))
        map.retrace(true)
        assertTrue("13.0, 3.2, 16.0, 5.5]" in text("focus-line"))
        assertTrue("[literal, [0.0, 5.5]]" in text("focus-arrows"))
    }
}
