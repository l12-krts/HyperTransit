package gr.hypertransit.app.system

import gr.hypertransit.app.core.Arrival
import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.Leg
import gr.hypertransit.app.core.LegPlace
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.LineDetail
import gr.hypertransit.app.core.Mode
import gr.hypertransit.app.core.Pattern
import gr.hypertransit.app.core.PositionKind
import gr.hypertransit.app.core.Stop
import gr.hypertransit.app.core.Vehicle
import kotlin.math.PI
import kotlin.math.cos
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/**
 * The trip of the design: a walk to Makrygianni, trolley 15 to Dikastiria, and bus 314 across the
 * city, from real shapes and stops. For CI screenshots and tests.
 */
internal object LiveSamples {
    /** Meters, y to the south. Streets are a kind followed by x, y, x, y… */
    @Serializable
    private class Data(
        val walk: List<List<Double>>,
        val streets: List<List<Double>>,
        val ride: List<List<Double>>,
        val rideStops: List<List<JsonPrimitive>>,
        val boardIndex: Int,
        val track: List<List<Double>>,
        val trackStops: List<List<JsonPrimitive>>,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val data = json.decodeFromString<Data>(LiveSamples::class.java.getResourceAsStream("/live-samples.json")!!.use { it.reader().readText() })

    private val origin = LatLon(37.9655, 23.7262)
    private val kx = 111_320.0 * cos(origin.lat * PI / 180)
    private fun geo(x: Double, y: Double) = LatLon(origin.lat - y / 111_320.0, origin.lon + x / kx)
    private fun shape(points: List<List<Double>>) = points.map { (x, y) -> geo(x, y).let { listOf(it.lon, it.lat) } }

    private fun detail(line: Line, points: List<List<Double>>, stops: List<List<JsonPrimitive>>): LineDetail {
        val path = RoutePath(points.map { (x, y) -> Pt(x, y) })
        // The shape begins at the first stop, wherever its count does.
        val start = stops[0][1].content.toDouble()
        val all = stops.mapIndexed { i, (name, s) ->
            val c = path.at(s.content.toDouble() - start).let { geo(it.x, it.y) }
            Stop("${line.label}-$i", name.content, lat = c.lat, lon = c.lon)
        }
        return LineDetail(line, listOf(Pattern("p", "ΤΕΡΜΑ", stops = all.map { it.id }, shape = shape(points))), stops = all.associateBy { it.id })
    }

    val trolley = detail(Line("oasa:15", Mode.TROLLEY, "15", "Πετράλωνα - Ελ. Βενιζέλος", null, "#F19A1E", "#000000", "oasa"), data.ride, data.rideStops)
    val bus = detail(Line("oasa:314", Mode.BUS, "314", "Δουκ. Πλακεντίας - Ραφήνα", null, "#2A50F0", "#FFFFFF", "oasa"), data.track, data.trackStops)

    /** The same line running from north to south. */
    val southbound = detail(bus.line, data.track.map { (x, y) -> listOf(-y, x) }, data.trackStops)

    fun stop(d: LineDetail, i: Int): Stop = d.stops.getValue(d.patterns[0].stops[i])
    private fun place(s: Stop) = LegPlace(s.name, s.id, s.lat, s.lon)

    /** Walks from 0 to 7 minutes after [start], rides from the 13th to the 39th. */
    fun trip(start: Double, line: LineDetail = trolley, from: Int = data.boardIndex, to: Int = line.stops.size - 1): Itinerary {
        val on = place(stop(line, from))
        val walk = Leg(
            Leg.Kind.WALK, "walk", from = LegPlace("Home", null, origin.lat, origin.lon), to = on,
            departAt = start, arriveAt = start + 420, shape = shape(data.walk),
            steps = listOf(
                Leg.Step("continue", "Μακρή", 64.0), Leg.Step("continue", "Μητσαίων", 115.0), Leg.Step("continue", "Χατζηχρήστου", 243.0),
                Leg.Step("continue", "Βούρβαχη", 29.0), Leg.Step("continue", "Λεωφ. Συγγρού", 73.0),
            ),
        )
        val ride = Leg(
            Leg.Kind.RIDE, line.line.mode.key, line.line.id, line.line.label, line.line.color, line.line.textColor, "ΤΕΡΜΑ",
            on, place(stop(line, to)), departAt = start + 780, arriveAt = start + 2340,
        )
        return Itinerary(start, ride.arriveAt, 2340.0, legs = listOf(walk, ride))
    }

    val streets: List<Street> get() {
        val plane = Plane(origin)
        return data.streets.map { e -> Street(if (e[0] > 0) 2 else 1, e.drop(1).chunked(2).map { (x, y) -> plane.pt(geo(x, y)) }) }
    }

    /** A point [s] meters along a line, [beside] it by that many. */
    fun along(d: LineDetail, s: Double, beside: Double = 0.0): LatLon {
        val shape = d.patterns[0].coordinates
        val plane = Plane(shape.first())
        val p = RoutePath(shape.map(plane::pt)).at(s)
        return LatLon(shape.first().lat + (p.y - beside) / 111_320.0, shape.first().lon + (p.x + beside / 3) / (111_320.0 * cos(shape.first().lat * PI / 180)))
    }

    fun vehicle(d: LineDetail, s: Double, now: Double) =
        along(d, s).let { Vehicle("v1", d.line.id, d.line.mode, headsign = "ΤΕΡΜΑ", lat = it.lat, lon = it.lon, at = now - 12, kind = PositionKind.GPS) }

    /** walk, walk-late, walk-timetable, wait, wait-timetable, ride, ride-timetable, ride-long, ride-late, track, track-south, arrived */
    fun card(name: String, now: Double): LiveCard? {
        val greek = true
        fun route(leg: Leg, d: LineDetail) = legRoute(leg, d, greek) { null }
        fun walk(s: Double?): LiveCard {
            val t = trip(now - 100)
            val leg = t.legs[0]
            val plane = Plane(origin)
            val path = RoutePath(leg.coordinates.map(plane::pt))
            val position = s?.let { Position(it, true) } ?: walkPosition(plane, path, leg, now, null)
            return walkCard(leg, plane, path, position, t.legs[1], t.arriveAt, "ΜΑΚΡΥΓΙΑΝΝΗ", streets)
        }
        fun wait(vehicleAt: Double?): LiveCard {
            val t = trip(now - 510)
            return waitCard(t.legs[1], route(t.legs[1], trolley), now + 270, vehicleAt?.let { vehicle(trolley, it, now) }, now, t.arriveAt)
        }
        fun ride(d: LineDetail, from: Int, to: Int, s: Double?): LiveCard {
            val leg = trip(now - 1500, d, from, to).legs[1]
            val r = route(leg, d)
            return rideCard(leg, r, ridePosition(r, leg, now, s?.let { along(d, it) }))
        }
        fun track(d: LineDetail): LiveCard = trackCard(vehicle(d, 5163.0, now), d.line.badge, vehicleRoute(vehicle(d, 0.0, now), d, greek)!!, along(d, 7725.0, 330.0), now + 440, now)
        return when (name) {
            "walk" -> walk(238.0)
            "walk-late" -> walk(424.0)
            "walk-timetable" -> walk(null)
            "wait" -> wait(426.0)
            "wait-timetable" -> wait(null)
            "ride" -> ride(trolley, data.boardIndex, trolley.stops.size - 1, 2944.0)
            "ride-timetable" -> ride(trolley, data.boardIndex, trolley.stops.size - 1, null)
            "ride-long" -> ride(bus, 2, 34, 5163.0)
            "ride-late" -> ride(bus, 2, 34, 9000.0)
            "track" -> track(bus)
            "track-south" -> track(southbound)
            "arrived" -> LiveCard.Arrived("ΔΙΚΑΣΤΗΡΙΑ", now)
            else -> null
        }
    }

    fun arrival(d: LineDetail, stop: String, at: Double, vehicle: String?, headsign: String = "ΤΕΡΜΑ") =
        Arrival(d.line.id, stop, headsign, at, kind = if (vehicle != null) PositionKind.GPS else PositionKind.TIMETABLE, vehicle = vehicle)
}
