package gr.hypertransit.app.system

import gr.hypertransit.app.core.ApiClient
import gr.hypertransit.app.core.Arrival
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.Leg
import gr.hypertransit.app.core.LineDetail
import gr.hypertransit.app.core.StreetLine
import gr.hypertransit.app.core.Vehicle
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.core.prefersGreek
import kotlin.math.cos

/** What the live notifications ask the backend for; null when there is no answer. */
internal interface LiveSource {
    suspend fun line(id: String): LineDetail?
    suspend fun arrivals(stop: String): List<Arrival>?
    suspend fun vehicles(line: String): List<Vehicle>?
    suspend fun streets(south: Double, west: Double, north: Double, east: Double): List<StreetLine>?
}

internal class ApiSource(private val api: ApiClient) : LiveSource {
    override suspend fun line(id: String) = attempt { api.line(id) }
    override suspend fun arrivals(stop: String) = attempt { api.stop(stop) }?.arrivals
    override suspend fun vehicles(line: String) = attempt { api.lineVehicles(line) }?.vehicles
    override suspend fun streets(south: Double, west: Double, north: Double, east: Double) = attempt { api.streets(south, west, north, east) }
}

/** Lets something happen again only after a while. */
private class Pace(private val seconds: Double) {
    private var last = Double.NEGATIVE_INFINITY
    fun isDue(now: Double): Boolean = (now - last >= seconds).also { if (it) last = now }
}

/** Follows a trip: [load] asks for what the current leg needs, [card] shows it. */
internal class TripFollower(val trip: LiveTrip, private val source: LiveSource, private val stopName: (String) -> String?) {
    private val progress = TripProgress(trip.itinerary)
    private val lines = HashMap<String, LineDetail>()
    private val linePace = Pace(60.0)
    private val arrivalPace = Pace(15.0)

    // Of the leg at [index].
    private var index = progress.index
    private var route: LiveRoute? = null
    private var arrival: Arrival? = null
    private var vehicle: LatLon? = null
    private var walk: Pair<Plane, RoutePath>? = null
    private var streets: List<Street>? = null
    private var arrivedAt: Double? = null

    val itinerary get() = progress.itinerary

    /** Two minutes after arriving; an hour after it should have ended nobody is on it any more. */
    fun isOver(now: Double) = arrivedAt?.let { now > it + LINGER } ?: (now > progress.itinerary.arriveAt + 3600)

    /** [live] allows asking for live times and positions as well. */
    suspend fun load(now: Double, live: Boolean) {
        if (trip.itinerary.legs.isEmpty()) return
        val at = progress.index
        val leg = trip.itinerary.legs[at]
        if (leg.kind != Leg.Kind.RIDE) {
            if (streets == null) loadStreets(at, leg)
            return
        }
        val line = leg.line ?: return
        if (line !in lines && linePace.isDue(now)) {
            val found = source.line(line)
            if (found != null) {
                lines[line] = found
                if (index == at) route = null
                if (progress.index == at && leg.shape.size < 2) progress.runsAlong(legRoute(leg, found, prefersGreek, stopName))
            }
        }
        val stop = leg.from.stop
        if (!live || progress.isBoarded || stop == null || !arrivalPace.isDue(now)) return
        val headsigns = setOfNotNull(leg.headsign, lines[line]?.let { d -> patternOf(leg, d)?.headsign })
        val next = pickArrival(source.arrivals(stop) ?: return, leg, headsigns, now, arrival?.takeIf { it.at > now - 60 }) ?: return
        val seen = next.vehicle?.let { id -> source.vehicles(line)?.firstOrNull { it.id == id } }
        // The rider moved on while the answers were on their way.
        if (progress.index != at || progress.isBoarded) return
        arrival = next
        vehicle = seen?.coordinate
        progress.leavesAt(next.at)
    }

    private suspend fun loadStreets(at: Int, leg: Leg) {
        val c = leg.drawnCoordinates
        val dLat = STREETS_AROUND / 111_320
        val dLon = dLat / cos(Math.toRadians(c.first().lat))
        val found = source.streets(c.minOf { it.lat } - dLat, c.minOf { it.lon } - dLon, c.maxOf { it.lat } + dLat, c.maxOf { it.lon } + dLon)
        if (progress.index != at) return
        val plane = Plane(c.first())
        // Asked once per walk: without an answer the map has only the way on it.
        streets = found.orEmpty().map { s -> Street(s.width, s.coordinates.map(plane::pt)) }
    }

    /** What the rider sees now; [fix] is where they are, if that is known. */
    fun card(now: Double, fix: LatLon?): LiveCard {
        progress.update(now, fix)
        if (!progress.hasArrived) {
            if (index != progress.index) {
                index = progress.index
                route = null
                arrival = null
                vehicle = null
                walk = null
                streets = null
            }
            val leg = progress.leg
            if (leg.kind == Leg.Kind.RIDE) {
                val r = route ?: legRoute(leg, leg.line?.let(lines::get), prefersGreek, stopName).also { route = it }
                val position = ridePosition(r, leg, now, fix)
                return if (progress.isBoarded) rideCard(leg, r, position) else waitCard(leg, r, leg.departAt, vehicle, now, progress.itinerary.arriveAt)
            }
            val (plane, path) = walk ?: Plane(leg.drawnCoordinates.first()).let { it to RoutePath(leg.drawnCoordinates.map(it::pt)) }.also { walk = it }
            val position = walkPosition(plane, path, leg, now, fix)
            val place = leg.to.stop?.let(stopName) ?: leg.to.name ?: trip.destination.takeIf { index == trip.itinerary.legs.lastIndex }
            return walkCard(leg, plane, path, position, progress.nextRide, progress.itinerary.arriveAt, place, streets.orEmpty())
        }
        // By the timetable the phone may only notice later.
        val at = arrivedAt ?: (if (fix != null) now else minOf(now, progress.itinerary.arriveAt)).also { arrivedAt = it }
        return LiveCard.Arrived(trip.destination, at)
    }

    private companion object {
        /** Meters around the walk that the map can show. */
        const val STREETS_AROUND = 220.0
    }
}

/** Follows a pinned vehicle. */
internal class PinFollower(first: LivePin, private val source: LiveSource) {
    var pin = first
        private set
    private var detail: LineDetail? = null
    private var route: LiveRoute? = null
    private var routeKey: String? = null
    private var arrivesAt: Double? = null
    private val linePace = Pace(60.0)
    private val arrivalPace = Pace(30.0)

    suspend fun load(now: Double, me: LatLon?, live: Boolean) {
        source.vehicles(pin.line.id)?.firstOrNull { it.id == pin.vehicle.id }?.let { pin = LivePin(it, pin.line, pin.nextStop, now) }
        if (detail == null && linePace.isDue(now)) detail = source.line(pin.line.id)
        val near = me?.let { m -> route()?.let { nearestStop(it, m) } }?.id
        if (!live || near == null || !arrivalPace.isDue(now)) return
        val arrivals = source.arrivals(near) ?: return
        arrivesAt = arrivals.firstOrNull { it.line == pin.line.id && it.vehicle == pin.vehicle.id }?.at
    }

    private fun route(): LiveRoute? {
        val d = detail ?: return null
        val v = pin.vehicle
        // It turned around, or its run became known.
        val key = "${v.pattern}|${v.headsign}"
        if (route == null || routeKey != key) {
            route = vehicleRoute(v, d, prefersGreek)
            routeKey = key
        }
        return route
    }

    fun card(now: Double, me: LatLon?): LiveCard.Track {
        val v = pin.vehicle
        val badge = pin.line.badge
        route()?.let { return trackCard(v, badge, it, me, arrivesAt, now) }
        // Until the line is there: what the vehicle says about itself.
        val plane = Plane(v.coordinate)
        val only = LiveRoute(plane, RoutePath(listOf(Pt(0.0, 0.0))), listOf(RouteStop(null, pin.nextStop ?: v.headsign ?: pin.line.name, 0.0)), 0, 0)
        return trackCard(v, badge, only, me, null, now).copy(last = null, next = only.stops[0].name, near = null, nearMinutes = null)
    }
}
