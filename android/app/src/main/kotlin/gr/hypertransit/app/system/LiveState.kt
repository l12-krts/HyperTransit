package gr.hypertransit.app.system

import gr.hypertransit.app.core.Geo
import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.Leg
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.Mode
import gr.hypertransit.app.core.Vehicle
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.Serializable

/** The trip being followed, as it is kept for a restart of the app. */
@Serializable
internal data class LiveTrip(val itinerary: Itinerary, val destination: String)

/** The pinned vehicle as last seen, as it is kept for a restart of the app. */
@Serializable
internal data class LivePin(val vehicle: Vehicle, val line: Line, val nextStop: String?, val seenAt: Double)

/** What the rider has to do now. */
internal enum class TripStep { WALK, BIKE, BOARD, RIDE, ARRIVE }

/** One moment of a trip (iOS: `TripActivityAttributes.ContentState`). Times are unix seconds. */
internal data class TripState(
    val step: TripStep,
    /** Where to walk to, or get off. */
    val place: String? = null,
    val subtitle: String? = null,
    /** The line being ridden, or the next one while walking. */
    val lineLabel: String? = null,
    val color: String? = null,
    val textColor: String? = null,
    val mode: Mode? = null,
    /** Next departure or alighting; the notification counts down to it by itself. */
    val nextEvent: Double,
)

/** Seconds after arriving at which a trip ends by itself. */
private const val LINGER = 120.0

internal fun tripIsOver(it: Itinerary, now: Double) = now > it.arriveAt + LINGER

/** [stopName] gives the display name of a stop id. */
internal fun tripState(it: Itinerary, now: Double, stopName: (String) -> String?): TripState {
    val leg = it.legs.firstOrNull { l -> l.arriveAt > now } ?: it.legs.lastOrNull()
    if (leg == null || now >= it.arriveAt) return TripState(TripStep.ARRIVE, nextEvent = it.arriveAt)
    val place = leg.to.stop?.let(stopName) ?: leg.to.name
    if (leg.kind == Leg.Kind.RIDE) {
        val boarded = now >= leg.departAt
        return TripState(
            step = if (boarded) TripStep.RIDE else TripStep.BOARD,
            place = place,
            subtitle = leg.headsign,
            lineLabel = leg.lineLabel,
            color = leg.color,
            textColor = leg.textColor,
            mode = leg.transitMode,
            nextEvent = if (boarded) leg.arriveAt else leg.departAt,
        )
    }
    val next = it.legs.firstOrNull { l -> l.kind == Leg.Kind.RIDE && l.departAt >= leg.arriveAt }
    return TripState(
        step = if (leg.kind == Leg.Kind.BIKE) TripStep.BIKE else TripStep.WALK,
        place = place,
        subtitle = next?.let { n -> listOfNotNull(n.lineLabel, n.headsign).joinToString(" ").ifEmpty { null } },
        lineLabel = next?.lineLabel,
        color = next?.color,
        textColor = next?.textColor,
        nextEvent = next?.departAt ?: leg.arriveAt,
    )
}

/** The next moment at which [tripState] changes, or the trip ends. */
internal fun nextBoundary(it: Itinerary, now: Double): Double =
    (it.legs.flatMap { l -> listOf(l.departAt, l.arriveAt) } + it.arriveAt).filter { t -> t > now }.minOrNull() ?: (it.arriveAt + LINGER + 1)

/** A stretch of the progress bar; without a [color] it is walking or waiting. */
internal data class TripSegment(val seconds: Int, val color: String?)

/** The whole trip as a bar: rides in their line's color, whatever is between them neutral. */
internal fun tripSegments(it: Itinerary): List<TripSegment> {
    val out = mutableListOf<TripSegment>()
    fun add(seconds: Double, color: String?) {
        if (seconds < 1) return
        val last = out.lastOrNull()
        if (last != null && last.color == null && color == null) {
            out[out.lastIndex] = TripSegment(last.seconds + seconds.toInt(), null)
        } else {
            out += TripSegment(seconds.toInt(), color)
        }
    }
    var at = it.departAt
    for (leg in it.legs) {
        add(leg.departAt - at, null)
        val from = max(at, leg.departAt)
        add(leg.arriveAt - from, if (leg.kind == Leg.Kind.RIDE) leg.color ?: "#007AFF" else null)
        at = max(at, leg.arriveAt)
    }
    add(it.arriveAt - at, null)
    return out.ifEmpty { listOf(TripSegment(1, null)) }
}

/** Where on the bar of [tripSegments] the rider changes to another line. */
internal fun transferPoints(it: Itinerary): List<Int> = it.rideLegs.drop(1).map { l -> (l.departAt - it.departAt).toInt() }

/** How far along the trip is, from 0 to 1. */
internal fun tripProgress(it: Itinerary, now: Double): Double =
    min(1.0, max(0.0, (now - it.departAt) / max(1.0, it.arriveAt - it.departAt)))

/** How far the vehicle is from the rider, and when it gets there if it is moving. */
internal data class VehicleReach(val distance: Double, val eta: Double?)

internal fun vehicleReach(v: Vehicle, rider: LatLon?, now: Double): VehicleReach? {
    val distance = Geo.distance(rider ?: return null, v.coordinate)
    val speed = v.speed ?: 0.0
    return VehicleReach(distance, if (speed > 0.5) now + distance / speed else null)
}

/** A pinned vehicle nobody has reported for this long has finished its run. */
internal fun pinIsLost(pin: LivePin, now: Double) = now - pin.seenAt > 1800
