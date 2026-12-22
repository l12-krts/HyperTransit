package gr.hypertransit.app

import gr.hypertransit.app.core.*
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class SearchTest {
    private fun stop(id: String, name: String, lat: Double, vararg m: Mode) = Stop(id, name, lat = lat, lon = 23.73, modes = m.toList())
    private fun line(label: String, name: String = "") = Line("l:$label", Mode.BUS, label, name, null, "", "", "")
    private val stops = listOf(
        stop("m", "Σύνταγμα", 37.975, Mode.METRO), stop("t", "ΣΥΝΤΑΓΜΑ", 37.976, Mode.TRAM),
        stop("b1", "Πλ. Συντάγματος", 37.974, Mode.BUS), stop("far", "ΑΓ. ΝΙΚΟΛΑΟΣ", 38.2, Mode.BUS), stop("near", "ΑΓ. ΝΙΚΟΛΑΟΣ Β", 37.975, Mode.BUS),
    ).map { it to GreekText.fold(it.name) }
    private val lines = listOf(line("140"), line("040", "Πειραιάς - Σύνταγμα"), line("Α1")).map { it to GreekText.fold("${it.label} ${it.name}") }

    @Test fun `greek, accents and greeklish fold to the same text`() {
        val f = GreekText.fold("Σύνταγμα")
        for (s in listOf("ΣΥΝΤΑΓΜΑ", "syntagma", "sintagma", "  Syntagma ")) assertEquals(f, GreekText.fold(s))
    }

    @Test fun `stations of two operators are listed once`() {
        val r = Catalog.search("syntagma", null, lines, stops)
        assertEquals(1, r.stations.size)
        assertEquals(listOf("b1"), r.stops.map { it.id })
        assertEquals("040", r.lines.first().label)
    }

    @Test fun `an exact line number comes first, whatever the case`() {
        assertEquals("040", Catalog.search("040", null, lines, stops).lines.first().label)
        assertEquals("Α1", Catalog.search("α1", null, lines, stops).lines.first().label)
    }

    @Test fun `the nearer stop wins a tie`() {
        val r = Catalog.search("nikolaos", LatLon(37.975, 23.73), lines, stops)
        assertEquals("near", r.stops.first().id)
    }

    @Test fun `labels sort by number`() {
        assertEquals(listOf("Α1", "Α2", "Α10", "Β1"), listOf("Α10", "Β1", "Α2", "Α1").sortedWith(NaturalOrder))
    }

    @Test fun `distances follow the region`() {
        assertEquals("70 m", Format.distance(70.4, Locale.forLanguageTag("el-GR")))
        assertEquals("1,2 km", Format.distance(1234.0, Locale.forLanguageTag("el-GR")))
        assertEquals("230 ft", Format.distance(70.0, Locale.US))
        assertEquals("1.0 mi", Format.distance(1609.0, Locale.US))
    }
}
