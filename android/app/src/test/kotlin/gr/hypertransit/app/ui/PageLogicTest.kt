package gr.hypertransit.app.ui

import gr.hypertransit.app.PlanEndpoint
import gr.hypertransit.app.core.Arrival
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.Mode
import gr.hypertransit.app.ui.lines.LineIndex
import gr.hypertransit.app.ui.station.DepartureGroup
import gr.hypertransit.app.ui.trip.PlanForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLogicTest {
    private fun line(label: String, name: String = "") = Line(label, Mode.BUS, label, name, null, "#000000", "#FFFFFF", "test")

    @Test fun `line sections run digits, Latin, Greek, each in number order`() {
        val sections = LineIndex.sections(listOf("Χ95", "10", "2", "A1", "Α2", "040", "Α10", "14").map { line(it) })
        assertEquals(listOf("0", "1", "2", "A", "Α", "Χ"), sections.map { it.key })
        assertEquals(listOf("10", "14"), sections[1].lines.map { it.label })
        assertEquals(listOf("Α2", "Α10"), sections[4].lines.map { it.label })
    }

    @Test fun `line filter takes numbers from their start and names in either script`() {
        val lines = listOf(line("040", "Πειραιάς - Σύνταγμα"), line("140", "Πολύγωνο - Γλυφάδα"))
        assertEquals(listOf("040"), LineIndex.filter(lines, "04").map { it.label })
        assertEquals(listOf("040"), LineIndex.filter(lines, "syntagma").map { it.label })
        assertEquals(listOf("140"), LineIndex.filter(lines, "γλυφαδα").map { it.label })
        assertEquals(lines, LineIndex.filter(lines, ""))
        assertTrue(LineIndex.filter(lines, "-").isEmpty())
    }

    @Test fun `departures are grouped by line and direction, soonest first`() {
        val now = 1_000_000.0
        fun at(line: String, headsign: String, minutes: Int) = Arrival(line, "s", headsign, now + minutes * 60)
        val groups = DepartureGroup.of(listOf(at("a", "North", 20), at("b", "East", 5), at("a", "South", 7), at("a", "North", 3), at("b", "East", 91), at("b", "East", -1)), now)
        assertEquals(listOf("a North", "b East", "a South"), groups.map { "${it.line} ${it.headsign}" })
        assertEquals(listOf(3, 20), groups[0].times.map { ((it.at - now) / 60).toInt() })
        assertEquals(1, groups[1].times.size)
        assertEquals(listOf("oasa:040"), DepartureGroup.of(listOf(at("oasa:route:2052", "", 4), at("oasa:040", "", 9)), now).map { it.line })
    }

    @Test fun `mode chips never leave nothing selected`() {
        val none = PlanForm.MODES.fold(PlanForm()) { form, mode -> form.toggling(mode) }
        assertTrue(PlanForm.MODES.all(none::uses))
        val noBus = PlanForm().toggling(Mode.BUS)
        assertFalse(noBus.uses(Mode.BUS))
        assertTrue(noBus.uses(Mode.METRO))
        assertEquals(emptySet<Mode>(), noBus.toggling(Mode.BUS).options.modes)
    }

    @Test fun `swapping turns my location into the destination`() {
        val here = PlanEndpoint("My Location", 37.9, 23.7)
        val there = PlanEndpoint("There", 38.0, 23.8)
        assertEquals(PlanForm(from = there, to = here), PlanForm(to = there).swapped(here))
        assertNull(PlanForm(to = there).swapped(null).to)
    }

    @Test fun `arrive by needs a time`() {
        val form = PlanForm(at = 5.0).let { it.copy(options = it.options.copy(arriveBy = true)) }
        assertTrue(form.query.arriveBy)
        assertEquals(5.0, form.query.time!!, 0.0)
        assertFalse(form.copy(at = null).query.arriveBy)
    }
}
