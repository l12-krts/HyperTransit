package gr.hypertransit.app.system

import gr.hypertransit.app.core.*
import kotlin.math.*
import kotlinx.coroutines.test.runTest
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
        val on = ridePosition(route, leg, mid, LiveSamples.along(LiveSamples.trolley, 2944.0))
        assertTrue(on.isLive)
        assertEquals(2944.0, on.s, 40.0)
        val off = ridePosition(route, leg, mid, LiveSamples.along(LiveSamples.trolley, 2944.0, 9000.0))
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
        val seen = waitCard(leg, route, now + 30, LiveSamples.vehicle(LiveSamples.trolley, 476.0, now), now, now)
        assertTrue(seen.isLive)
        val metro = LiveSamples.vehicle(LiveSamples.trolley, 476.0, now).copy(kind = PositionKind.ESTIMATE)
        assertFalse(waitCard(leg, route, now + 30, metro, now, now).isLive)
        assertEquals(0, seen.minutes)
        assertEquals(2, seen.stopsAway)
    }

    @Test fun `a long strip drops the stops behind and thins the names`() {
        val stops = List(20) { RouteStop("$it", "$it", it * 300.0) }
        val strip = stripOf(stops, 5 * 300.0 + 150)
        assertEquals("5", strip.names.first())
        assertEquals(0.5, strip.marker!!, 0.01)
        assertEquals(1, strip.next)
        // Far enough along, the last 13 stay, passed ones and all.
        val late = stripOf(stops, 15 * 300.0)
        assertEquals("7" to 13, late.names.first() to late.names.size)
        assertEquals(8.0, late.marker!!, 0.01)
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

    private fun path(vararg p: Pair<Int, Int>) = RoutePath(p.map { (x, y) -> Pt(x.toDouble(), y.toDouble()) })
    private fun steps(vararg s: Pair<String, Int>) = s.map { (street, m) -> Leg.Step("continue", street, m.toDouble()) }

    @Test fun `turns come from the shape`() {
        // The same cases as ios/LogicTests.
        val walk = path(0 to 0, 0 to 60, 5 to 100, 120 to 100, 128 to 106, 128 to 112, 240 to 112, 300 to 170, 300 to 300)
        val list = turnsOf(steps("" to 58, "A" to 44, "B" to 130, "B" to 115, "" to 80, "C" to 130), walk, "Stop")
        assertEquals(listOf(90, -45, -45, null), list.map { it.degrees })
        assertEquals(listOf("B", null, "C", "Stop"), list.map { it.name })
        val block = path(0 to 0, 100 to 0, 100 to 100, 0 to 100, 0 to 20)
        assertEquals(listOf(-90, -90, -90, null), turnsOf(emptyList(), block, "X").map { it.degrees })
        val curve = RoutePath((0..30).map { Pt(200 * sin(it * PI / 90), 200 - 200 * cos(it * PI / 90)) })
        assertEquals(1, turnsOf(emptyList(), curve, "X").size)
        assertEquals(180, abs(turnsOf(emptyList(), path(0 to 0, 0 to 90, 4 to 90, 4 to 0), "X").first().degrees!!))
        assertEquals(listOf(0, 0, -90, 180), listOf(-350.0, 350.0, -90.0, 180.0).map { abs(turnDegrees(it)).let { d -> if (d == 90) -90 else d } })
    }

    // Walks 400 m east from 0 to 5 min, rides 4 km north from 8 to 20, walks 200 m until 23.
    private val plane = LatLon(38.0, 23.7)
    private fun geo(x: Double, y: Double) = LatLon(38.0 + y / 111_320, 23.7 + x / (111_320 * cos(38 * PI / 180)))
    private fun leg(kind: Leg.Kind, a: LatLon, b: LatLon, from: Int, to: Int) =
        Leg(kind, from = LegPlace(null, null, a.lat, a.lon), to = LegPlace(null, null, b.lat, b.lon), departAt = from * 60.0, arriveAt = to * 60.0)

    private val trip = Itinerary(
        0.0, 23 * 60.0, 23 * 60.0,
        legs = listOf(
            leg(Leg.Kind.WALK, plane, geo(400.0, 0.0), 0, 5),
            leg(Leg.Kind.RIDE, geo(400.0, 0.0), geo(400.0, 4000.0), 8, 20),
            leg(Leg.Kind.WALK, geo(400.0, 4000.0), geo(600.0, 4000.0), 20, 23),
        ),
    )

    @Test fun `positions decide the step`() {
        val p = TripProgress(trip)
        fun at(minute: Int, x: Double, y: Double) = p.apply { update(minute * 60.0, geo(x, y)) }.let { Triple(it.index, it.isBoarded, it.hasArrived) }
        assertEquals(Triple(0, false, false), at(3, 200.0, 5.0))
        assertEquals("late, but still walking", Triple(0, false, false), at(7, 300.0, 0.0))
        assertEquals(Triple(1, false, false), at(7, 390.0, 0.0))
        assertEquals("the bus is late", Triple(1, false, false), at(9, 395.0, 5.0))
        assertEquals(Triple(1, true, false), at(10, 400.0, 500.0))
        assertEquals("still on it after its time", Triple(1, true, false), at(21, 400.0, 3500.0))
        assertEquals(Triple(2, false, false), at(22, 400.0, 3980.0))
        assertEquals(true, at(25, 590.0, 4000.0).third)
    }

    @Test fun `without positions the timetable decides`() {
        val p = TripProgress(trip)
        p.update(6 * 60.0, null)
        assertEquals(1, p.index)
        // Five minutes late, and so is all that follows.
        p.leavesAt(13 * 60.0)
        p.update(9 * 60.0, null)
        assertFalse(p.isBoarded)
        p.update(13 * 60.0, null)
        assertTrue(p.isBoarded)
        assertEquals(28 * 60.0, p.itinerary.arriveAt, 0.0)
        p.update(28 * 60.0, null)
        assertTrue(p.hasArrived)
    }

    private class Source(var arrivals: List<Arrival>, var vehicles: List<Vehicle>) : LiveSource {
        override suspend fun line(id: String) = LiveSamples.trolley
        override suspend fun arrivals(stop: String) = arrivals
        override suspend fun vehicles(line: String) = vehicles
        override suspend fun streets(south: Double, west: Double, north: Double, east: Double): List<StreetLine>? = null
    }

    @Test fun `follows a trip from walk to arrival`() = runTest {
        val d = LiveSamples.trolley
        val t = LiveSamples.trip(now)
        val stop = LiveSamples.stop(d, 4)
        val source = Source(listOf(LiveSamples.arrival(d, stop.id, now + 900, "v1")), listOf(LiveSamples.vehicle(d, 476.0, now)))
        val f = TripFollower(LiveTrip(t, "ΔΙΚΑΣΤΗΡΙΑ"), source) { null }
        f.load(now + 60, true)
        val walk = f.card(now + 60, null) as LiveCard.Walk
        assertEquals("15", walk.line?.label)
        assertTrue("no streets on an older backend", walk.streets.isEmpty())
        f.card(now + 600, stop.coordinate)
        f.load(now + 600, true)
        val wait = f.card(now + 600, stop.coordinate) as LiveCard.Wait
        assertEquals(5, wait.minutes)
        assertEquals(2, wait.stopsAway)
        assertEquals(t.arriveAt + 120, wait.arriveAt, 0.0)
        val ride = f.card(now + 1300, LiveSamples.along(d, 2944.0)) as LiveCard.Ride
        assertTrue(ride.isLive)
        assertEquals(5, ride.stopsLeft)
        assertTrue(f.card(now + 2500, LiveSamples.stop(d, 13).coordinate) is LiveCard.Arrived)
        assertFalse(f.isOver(now + 2600))
        assertTrue(f.isOver(now + 2621))
    }

    @Test fun `follows a vehicle`() = runTest {
        val d = LiveSamples.bus
        val me = LiveSamples.along(d, 7725.0, 330.0)
        val v = LiveSamples.vehicle(d, 5163.0, now)
        val near = nearestStop(vehicleRoute(v, d, true)!!, me)
        val source = object : LiveSource by Source(listOf(LiveSamples.arrival(d, near.id!!, now + 300, "v1")), listOf(v)) {
            override suspend fun line(id: String) = d
        }
        val f = PinFollower(LivePin(v, d.line, null, now), source)
        f.load(now, me, true)
        val card = f.card(now, me)
        assertEquals(5, card.nearMinutes)
        assertEquals("ΠΥΡΓΟΣ" to "ΓΕΦΥΡΑ", card.last to card.next)
        val past = trackCard(LiveSamples.vehicle(d, 9000.0, now), d.line.badge, vehicleRoute(v, d, true)!!, me, null, now)
        assertNull(past.nearMinutes)
    }

    @Test fun `ends two minutes after arriving`() {
        val trip = LiveSamples.trip(now)
        assertFalse(tripIsOver(trip, trip.arriveAt + 120))
        assertTrue(tripIsOver(trip, nextBoundary(trip, trip.arriveAt)))
    }
}
