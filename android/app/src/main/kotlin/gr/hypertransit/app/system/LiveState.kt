package gr.hypertransit.app.system

import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.Vehicle
import kotlinx.serialization.Serializable

/** The trip being followed, as it is kept for a restart of the app. */
@Serializable
internal data class LiveTrip(val itinerary: Itinerary, val destination: String)

/** The pinned vehicle as last seen, as it is kept for a restart of the app. */
@Serializable
internal data class LivePin(val vehicle: Vehicle, val line: Line, val nextStop: String?, val seenAt: Double)

/** Seconds after arriving at which a trip ends by itself. */
internal const val LINGER = 120.0

/** By the timetable alone, for a trip found again after a restart. */
internal fun tripIsOver(it: Itinerary, now: Double) = now > it.arriveAt + LINGER

/** The next moment at which the timetable moves the trip on. */
internal fun nextBoundary(it: Itinerary, now: Double): Double =
    (it.legs.flatMap { l -> listOf(l.departAt, l.arriveAt) } + it.arriveAt).filter { t -> t > now }.minOrNull() ?: (it.arriveAt + LINGER + 1)

/** A pinned vehicle nobody has reported for this long has finished its run. */
internal fun pinIsLost(pin: LivePin, now: Double) = now - pin.seenAt > 1800
