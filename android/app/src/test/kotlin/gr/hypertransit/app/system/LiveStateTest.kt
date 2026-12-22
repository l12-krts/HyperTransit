package gr.hypertransit.app.system

import org.junit.Assert.*
import org.junit.Test

class LiveStateTest {
    private val now = 1_000_000.0
    private val leg = LiveSamples.trip(now).legs[1]
    private val route = legRoute(leg, LiveSamples.trolley, true) { null }

    @Test fun `the ride has the stops between the rider's two`() {
        assertEquals("ΜΑΚΡΥΓΙΑΝΝΗ", route.stops[route.board].name)
        assertEquals("ΔΙΚΑΣΤΗΡΙΑ", route.stops[route.alight].name)
        assertTrue(route.stops.zipWithNext().all { (a, b) -> a.s <= b.s })
    }

    @Test fun `gps counts on the line, the timetable off it`() {
        val mid = (leg.departAt + leg.arriveAt) / 2
        val on = ridePosition(route, leg, mid, LiveSamples.along(LiveSamples.trolley, 4568.0))
        assertTrue(on.isLive)
        assertEquals(4568.0, on.s, 40.0)
        val off = ridePosition(route, leg, mid, LiveSamples.along(LiveSamples.trolley, 4568.0, 900.0))
        assertFalse(off.isLive)
        assertEquals((route.from + route.to) / 2, off.s, 1.0)
        assertFalse(ridePosition(route, leg, mid, null).isLive)
    }

    @Test fun `counts stops down to now`() {
        val ride = rideCard(leg, route, Position(route.stops[8].s, true))
        assertEquals(5, ride.stopsLeft)
        assertEquals("ΠΟΛΥΤΕΧΝΕΙΟ", ride.next)
        assertEquals(0, rideCard(leg, route, Position(route.to, true)).stopsLeft)
    }

    @Test fun `waiting without a vehicle has no marker`() {
        val none = waitCard(leg, route, now + 270, null, now, now)
        assertEquals(4, none.minutes)
        assertNull(none.strip.marker)
        assertFalse(none.isLive)
        val seen = waitCard(leg, route, now + 30, LiveSamples.along(LiveSamples.trolley, 2100.0), now, now)
        assertEquals(0, seen.minutes)
        assertEquals(2, seen.stopsAway)
    }

    @Test fun `a long strip drops the stops behind and thins the names`() {
        val stops = List(20) { RouteStop("$it", "$it", it * 300.0) }
        val strip = stripOf(stops, 5 * 300.0 + 150)
        assertEquals("5", strip.names.first())
        assertEquals(0.5, strip.marker!!, 0.01)
        assertEquals(1, strip.next)
        val named = namedStops(15, 1, 10.0, 19.0)
        assertTrue(1 in named && 14 in named)
        assertTrue(named.sorted().zipWithNext().all { (a, b) -> b - a >= 2 })
    }

    @Test fun `waits for the same vehicle and in the right direction`() {
        val d = LiveSamples.trolley
        val stop = leg.from.stop!!
        val a = LiveSamples.arrival(d, stop, now + 100, "v0", "ΑΛΛΟΥ")
        val b = LiveSamples.arrival(d, stop, now + 200, "v1")
        val c = LiveSamples.arrival(d, stop, now + 150, "v2")
        assertEquals("v1", pickArrival(listOf(a, b), leg, setOf("ΤΕΡΜΑ"), now, null)?.vehicle)
        assertEquals("v1", pickArrival(listOf(a, b, c), leg, setOf("ΤΕΡΜΑ"), now, b)?.vehicle)
        assertNull(pickArrival(listOf(a, c), leg, setOf("ΤΕΡΜΑ"), now, b))
    }

    @Test fun `a late vehicle moves the rest of the trip`() {
        val trip = LiveSamples.trip(now)
        val p = TripProgress(trip, now + 500)
        assertEquals(1, p.index)
        p.leavesAt(trip.legs[1].departAt + 300)
        p.update(trip.legs[1].departAt + 10, null, 1.0)
        assertFalse(p.isBoarded)
        p.update(trip.legs[1].departAt + 301, null, 1.0)
        assertTrue(p.isBoarded)
        assertEquals(trip.arriveAt + 300, p.itinerary.arriveAt, 0.0)
        p.update(trip.arriveAt + 301, null, 1.0)
        assertTrue(p.hasArrived)
    }

    @Test fun `reaching the stop ends the walk early`() {
        val p = TripProgress(LiveSamples.trip(now), now + 10)
        p.update(now + 60, Position(500.0, true), 524.0)
        assertEquals(1, p.index)
    }

    @Test fun `ends two minutes after arriving`() {
        val trip = LiveSamples.trip(now)
        assertFalse(tripIsOver(trip, trip.arriveAt + 120))
        assertTrue(tripIsOver(trip, nextBoundary(trip, trip.arriveAt)))
    }
}
