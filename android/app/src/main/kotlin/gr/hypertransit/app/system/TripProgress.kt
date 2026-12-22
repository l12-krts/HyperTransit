package gr.hypertransit.app.system

import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.Leg
import kotlin.math.hypot
import kotlin.math.max

/**
 * Which leg of a trip the rider is on, by the same rules as ios Shared/TripProgress.swift: a good
 * position decides where there is one, the timetable (corrected by when the vehicle really comes)
 * elsewhere, as underground. It only moves forward.
 */
internal class TripProgress(private val planned: Itinerary) {
    private class Way(val plane: Plane, val path: RoutePath) {
        fun project(c: LatLon) = path.project(plane.pt(c))
        fun fromStart(c: LatLon) = plane.pt(c).let { p -> path.points.first().let { hypot(p.x - it.x, p.y - it.y) } }
        fun fromEnd(c: LatLon) = plane.pt(c).let { p -> path.points.last().let { hypot(p.x - it.x, p.y - it.y) } }
    }

    private val ways = planned.legs.mapTo(ArrayList()) { leg ->
        val plane = Plane(leg.drawnCoordinates.first())
        Way(plane, RoutePath(leg.drawnCoordinates.map(plane::pt)))
    }

    /** When a ride really leaves, by its place among the legs. */
    private val departures = HashMap<Int, Double>()

    /** The plan with its times moved to what is known by now. */
    var itinerary: Itinerary = planned
        private set

    var index = 0
        private set

    /** On the vehicle, when the leg is a ride. */
    var isBoarded = false
        private set

    /** Past the last leg. */
    var hasArrived = planned.legs.isEmpty()
        private set

    val leg: Leg get() = itinerary.legs[index]

    /** The ride after this leg. */
    val nextRide: Leg? get() = itinerary.legs.drop(index + 1).firstOrNull { it.kind == Leg.Kind.RIDE }

    /** The vehicle to wait for on this leg leaves [at] this time. */
    fun leavesAt(at: Double) {
        departures[index] = at
        itinerary = moved(planned, departures)
    }

    /** The route of the current ride, for a leg the planner sent without its shape. */
    fun runsAlong(route: LiveRoute) {
        ways[index] = Way(route.plane, RoutePath(route.path.between(route.from, route.to)))
    }

    /** [fix] is where the rider is, or null when that is old, vague or unknown. */
    fun update(now: Double, fix: LatLon?) {
        while (!hasArrived) {
            if (leg.kind == Leg.Kind.RIDE && !isBoarded) {
                isBoarded = if (fix != null) isOnBoard(ways[index], fix) else now >= leg.departAt
                if (!isBoarded) return
            }
            if (if (leg.kind == Leg.Kind.RIDE) !hasAlighted(now, fix) else !hasWalked(now, fix)) return
            if (index == planned.legs.lastIndex) hasArrived = true else index++
            isBoarded = false
        }
    }

    private fun hasWalked(now: Double, fix: LatLon?): Boolean {
        if (fix == null) return now >= leg.arriveAt
        val way = ways[index]
        if (way.fromEnd(fix) < 30) return true
        // Already riding: far from the walk and well along the next line.
        val next = planned.legs.getOrNull(index + 1)
        return next?.kind == Leg.Kind.RIDE && way.project(fix).distance > 80 && isOnBoard(ways[index + 1], fix)
    }

    private fun isOnBoard(way: Way, fix: LatLon): Boolean {
        val hit = way.project(fix)
        return hit.distance < 70 && hit.s > 120 && way.fromStart(fix) > 100
    }

    private fun hasAlighted(now: Double, fix: LatLon?): Boolean {
        if (fix == null) return now >= leg.arriveAt
        val way = ways[index]
        val hit = way.project(fix)
        return (hit.distance < 80 && way.path.length - hit.s < 40) || (hit.distance > 300 && now >= leg.arriveAt)
    }
}

/** The itinerary when the rides in [departures] leave at those times: what follows is moved along with them. */
internal fun moved(planned: Itinerary, departures: Map<Int, Double>): Itinerary {
    if (departures.isEmpty()) return planned
    var shift = 0.0
    var end = planned.departAt
    val legs = planned.legs.mapIndexed { i, leg ->
        if (leg.kind == Leg.Kind.RIDE) {
            // A later ride keeps its time, unless the rider only gets there after it.
            shift = departures[i]?.let { it - leg.departAt } ?: max(0.0, end - leg.departAt)
        }
        leg.copy(departAt = leg.departAt + shift, arriveAt = leg.arriveAt + shift).also { end = it.arriveAt }
    }
    return planned.copy(legs = legs, arriveAt = legs.lastOrNull()?.arriveAt ?: planned.arriveAt)
}
