package gr.hypertransit.app.system

import gr.hypertransit.app.core.*
import org.junit.Assert.*
import org.junit.Test

class LiveStateTest {
    private fun place(name: String?, stop: String? = null) = LegPlace(name, stop, 38.0, 23.7)

    /** Walk 0–300, M3 from 420 to 1020, walk to 1080, bus from 1200 to 1800, walk to 1900. */
    private val trip = Itinerary(
        departAt = 0.0, arriveAt = 1900.0, durationSec = 1900.0,
        legs = listOf(
            Leg(Leg.Kind.WALK, from = place("Home"), to = place("Syntagma", "s1"), departAt = 0.0, arriveAt = 300.0),
            Leg(
                Leg.Kind.RIDE, mode = "metro", lineLabel = "M3", color = "#0000FF", textColor = "#FFFFFF", headsign = "Airport",
                from = place("Syntagma", "s1"), to = place("Evangelismos"), departAt = 420.0, arriveAt = 1020.0,
            ),
            Leg(Leg.Kind.WALK, from = place(null), to = place("Stop"), departAt = 1020.0, arriveAt = 1080.0),
            Leg(Leg.Kind.RIDE, mode = "bus", lineLabel = "550", from = place("Stop"), to = place(null), departAt = 1200.0, arriveAt = 1800.0),
            Leg(Leg.Kind.WALK, from = place(null), to = place(null), departAt = 1800.0, arriveAt = 1900.0),
        ),
    )

    private fun at(now: Double) = tripState(trip, now) { if (it == "s1") "Σύνταγμα" else null }

    @Test fun `walks to the stop and counts down to the departure`() {
        val s = at(100.0)
        assertEquals(TripStep.WALK, s.step)
        assertEquals("Σύνταγμα", s.place)
        assertEquals("M3 Airport", s.subtitle)
        assertEquals("M3", s.lineLabel)
        assertEquals(420.0, s.nextEvent, 0.0)
    }

    @Test fun `boards, rides, changes and arrives`() {
        assertEquals(TripStep.BOARD, at(350.0).step)
        assertEquals(420.0, at(350.0).nextEvent, 0.0)
        val riding = at(420.0)
        assertEquals(TripStep.RIDE, riding.step)
        assertEquals("Evangelismos", riding.place)
        assertEquals(Mode.METRO, riding.mode)
        assertEquals(1020.0, riding.nextEvent, 0.0)
        // Changing: on to the bus.
        assertEquals("550", at(1030.0).lineLabel)
        assertEquals(1200.0, at(1030.0).nextEvent, 0.0)
        // The last walk has no line and no known name.
        val last = at(1850.0)
        assertEquals(TripStep.WALK, last.step)
        assertNull(last.place)
        assertNull(last.lineLabel)
        assertEquals(1900.0, last.nextEvent, 0.0)
        assertEquals(TripStep.ARRIVE, at(1900.0).step)
    }

    @Test fun `ends two minutes after arriving`() {
        assertFalse(tripIsOver(trip, 2020.0))
        assertTrue(tripIsOver(trip, 2020.1))
        assertTrue(tripIsOver(trip, nextBoundary(trip, 1900.0)))
    }

    @Test fun `wakes at every departure and arrival`() {
        val wakes = generateSequence(0.0) { t -> nextBoundary(trip, t).takeIf { it <= trip.arriveAt } }.drop(1).toList()
        assertEquals(listOf(300.0, 420.0, 1020.0, 1080.0, 1200.0, 1800.0, 1900.0), wakes)
    }

    @Test fun `the bar covers the whole trip in line colors`() {
        val bar = tripSegments(trip)
        assertEquals(listOf(420, 600, 180, 600, 100), bar.map { it.seconds })
        assertEquals(listOf(null, "#0000FF", null, "#007AFF", null), bar.map { it.color })
        assertEquals(listOf(1200), transferPoints(trip))
        assertEquals(0.5, tripProgress(trip, 950.0), 1e-9)
        assertEquals(0.0, tripProgress(trip, -50.0), 0.0)
        assertEquals(1.0, tripProgress(trip, 5000.0), 0.0)
    }

    @Test fun `an empty trip still has a bar and a state`() {
        val empty = Itinerary(0.0, 0.0, 0.0)
        assertEquals(listOf(TripSegment(1, null)), tripSegments(empty))
        assertEquals(TripStep.ARRIVE, tripState(empty, -10.0) { null }.step)
    }

    private val bus = Vehicle("v", "l", Mode.BUS, lat = 38.0, lon = 23.7, at = 0.0, speed = 10.0)

    @Test fun `a vehicle arrives when it moves`() {
        val rider = LatLon(38.01, 23.7)
        val reach = vehicleReach(bus, rider, 100.0)!!
        assertEquals(1112.0, reach.distance, 3.0)
        assertEquals(100 + reach.distance / 10, reach.eta!!, 1e-6)
        assertNull(vehicleReach(bus.copy(speed = 0.2), rider, 100.0)!!.eta)
        assertNull(vehicleReach(bus, null, 100.0))
    }

    @Test fun `trip and pin survive being stored`() {
        val line = Line(id = "l", mode = Mode.BUS, label = "550", name = "Κηφισιά", nameEn = null, color = "#123456", textColor = "#FFFFFF", source = "x")
        val pin = LivePin(bus, line, "Σύνταγμα", 5.0)
        assertEquals(pin, AppJson.decodeFromString<LivePin>(AppJson.encodeToString(pin)))
        val t = LiveTrip(trip, "Work")
        assertEquals(t, AppJson.decodeFromString<LiveTrip>(AppJson.encodeToString(t)))
        assertFalse(pinIsLost(pin, 1800.0))
        assertTrue(pinIsLost(pin, 1806.0))
    }
}
