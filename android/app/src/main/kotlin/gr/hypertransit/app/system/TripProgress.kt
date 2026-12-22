package gr.hypertransit.app.system

import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.Leg
import kotlin.math.max

/**
 * Which leg of a trip the rider is on. The timetable says so, corrected by when the vehicle really
 * comes and by where the rider is. It only moves forward.
 */
internal class TripProgress(private val planned: Itinerary, now: Double) {
    /** When a ride really leaves, by its place among the legs. */
    private val departures = HashMap<Int, Double>()

    /** The plan with its times moved to what is known by now. */
    var itinerary: Itinerary = planned
        private set

    var index: Int = planned.legs.indexOfFirst { it.arriveAt > now }.let { if (it < 0) planned.legs.lastIndex else it }
        private set

    /** On the vehicle, when the leg is a ride. */
    var isBoarded = false
        private set

    /** Was at the end of the leg. */
    private var reached = false

    /** Past the last leg. */
    var hasArrived = false
        private set

    val leg: Leg get() = itinerary.legs[index]

    /** The ride after this leg. */
    val nextRide: Leg? get() = itinerary.legs.drop(index + 1).firstOrNull { it.kind == Leg.Kind.RIDE }

    fun leavesAt(at: Double) {
        departures[index] = at
        itinerary = moved(planned, departures)
    }

    /** [position] is where the rider is on the current leg of [length] meters, counted from where they start on it. */
    fun update(now: Double, position: Position?, length: Double) {
        if (hasArrived) return
        val leg = leg
        val live = position?.isLive == true
        val left = if (live) length - position.s else Double.MAX_VALUE
        if (leg.kind == Leg.Kind.RIDE && !isBoarded) {
            // A bus taken before its time shows in how far along the line the rider is.
            isBoarded = now >= leg.departAt || (live && position.s > BOARDED)
            return
        }
        val over = when {
            // Off the vehicle and away from the stop, or there when the timetable says so.
            live && leg.kind == Leg.Kind.RIDE -> left <= NEAR && now >= leg.arriveAt
            live && index < itinerary.legs.lastIndex -> left <= NEAR || now >= (nextRide?.departAt ?: Double.MAX_VALUE)
            live -> left <= NEAR
            // Where there is no position (underground), only the clock counts.
            else -> now >= leg.arriveAt
        }
        if (left <= NEAR) reached = true
        // Nobody follows a trip for this long after it should have ended.
        if (!over && !(reached && now >= leg.arriveAt) && now < leg.arriveAt + GIVE_UP) return
        if (index == itinerary.legs.lastIndex) {
            hasArrived = true
        } else {
            index++
            isBoarded = false
            reached = false
        }
    }

    private companion object {
        /** Meters from the end of a leg that count as there. */
        const val NEAR = 30.0
        const val BOARDED = 200.0
        const val GIVE_UP = 1800.0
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
