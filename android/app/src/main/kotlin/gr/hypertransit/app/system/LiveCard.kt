package gr.hypertransit.app.system

import gr.hypertransit.app.core.Arrival
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.Leg
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.Mode
import gr.hypertransit.app.core.Vehicle
import gr.hypertransit.app.core.VehicleTracks
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max

/** A line's number in its colors ("#RRGGBB"). */
internal data class LineBadge(val label: String, val color: String, val textColor: String, val mode: Mode)

/** A place on a route: [isLive] when a position says so, otherwise worked out from the timetable. */
internal data class Position(val s: Double, val isLive: Boolean)

/** The next thing to do on a walk, [s] meters from its start. [degrees] is clockwise from straight on, null for the end. */
internal data class Turn(val s: Double, val degrees: Int?, val name: String?)

/** A street near the walk; [width] 3 is a main road, 1 a small one. */
internal data class Street(val width: Int, val points: List<Pt>)

/** Stops in a row; [marker] is where the vehicle is, in stops from the first. */
internal data class Strip(val names: List<String>, val marker: Double?) {
    /** The first stop the vehicle has not reached. */
    val next: Int get() = marker?.let { minOf(floor(it).toInt() + 1, names.lastIndex) } ?: 0
}

/** Everything a live notification shows, ready to be drawn. Times are unix seconds. */
internal sealed interface LiveCard {
    data class Walk(
        val bike: Boolean,
        val minutes: Int,
        /** The line that leaves [at], or null when the walk ends the trip then. */
        val line: LineBadge?,
        val at: Double,
        /** Still ahead, the nearest first. */
        val turns: List<Turn>,
        val path: List<Pt>,
        val position: Position,
        val streets: List<Street>,
    ) : LiveCard {
        val toNext: Double get() = max(0.0, turns.first().s - position.s)
    }

    data class Wait(
        val badge: LineBadge,
        val minutes: Int,
        /** The strip shows where the vehicle reported itself; otherwise its place is an estimate. */
        val isLive: Boolean,
        val strip: Strip,
        /** Null when nobody knows where the vehicle is. */
        val stopsAway: Int?,
        val arriveAt: Double,
    ) : LiveCard

    data class Ride(val badge: LineBadge, val stopsLeft: Int, val isLive: Boolean, val strip: Strip, val next: String, val offAt: Double) : LiveCard

    data class Track(
        val badge: LineBadge,
        val isLive: Boolean,
        val path: List<Pt>,
        val s: Double,
        val me: Pt?,
        /** Meters between the rider and the vehicle. */
        val distance: Double?,
        val last: String?,
        /** Null at the end of the line. */
        val next: String?,
        val near: String?,
        /** Until it is at [near]; null once it has passed. */
        val nearMinutes: Int?,
        val seenAt: Double,
    ) : LiveCard

    data class Arrived(val destination: String, val at: Double) : LiveCard
}

internal val Leg.badge get() = LineBadge(lineLabel.orEmpty(), color ?: "#007AC9", textColor ?: "#FFFFFF", transitMode ?: Mode.BUS)
internal val Line.badge get() = LineBadge(label, color, textColor, mode)

/** Whole minutes until [at], as everywhere in the app; 0 is "now". */
internal fun minutesUntil(at: Double, now: Double): Int = max(0, floor((at - now) / 60).toInt())

// Positions

/** Where the rider is on the leg: at [fix] if that is on the line, otherwise where the timetable has them. */
internal fun ridePosition(route: LiveRoute, leg: Leg, now: Double, fix: LatLon?): Position {
    val progress = ((now - leg.departAt) / max(1.0, leg.arriveAt - leg.departAt)).coerceIn(0.0, 1.0)
    return position(route.plane, route.path, route.from, route.to, progress, fix)
}

internal fun walkPosition(plane: Plane, path: RoutePath, leg: Leg, now: Double, fix: LatLon?): Position {
    val progress = ((now - leg.departAt) / max(1.0, leg.arriveAt - leg.departAt)).coerceIn(0.0, 1.0)
    return position(plane, path, 0.0, path.length, progress, fix)
}

private fun position(plane: Plane, path: RoutePath, from: Double, to: Double, progress: Double, fix: LatLon?): Position {
    val planned = from + (to - from) * progress
    val seen = fix?.let { path.project(plane.pt(it), planned, from, to) }
    return if (seen != null && seen.distance <= OFF_ROUTE) Position(seen.s, true) else Position(planned, false)
}

// Walk

/**
 * The turns of a walk, read off its shape as in ios Shared/LiveGeometry.swift: the planners name the
 * streets but call every step "continue". Corners a few meters apart count as one, so a crossing
 * isn't two turns.
 */
internal fun turnsOf(steps: List<Leg.Step>, path: RoutePath, destination: String?): List<Turn> {
    val spots = path.corners(4.0)
    val turns = mutableListOf<Turn>()
    var k = 0
    while (k < spots.size) {
        val first = spots[k]
        while (k + 1 < spots.size && spots[k + 1] - spots[k] < 18) k++
        val last = spots[k++]
        if (first <= 5 || last >= path.length - 8) continue
        val degrees = turnDegrees(path.compass(last, last + 14) - path.compass(first - 14, first))
        if (degrees != 0) turns += Turn(first, degrees, streetAfter(last, steps, path.length))
    }
    return turns + Turn(path.length, null, destination)
}

/** 0, or a slight (45), full (90) or complete (180) turn, negative to the left. Following a bend is no turn. */
internal fun turnDegrees(raw: Double): Int {
    val d = (raw + 540).mod(360.0) - 180
    val size = when {
        abs(d) < 35 -> 0
        abs(d) < 55 -> 45
        abs(d) < 155 -> 90
        else -> 180
    }
    return if (d < 0) -size else size
}

/** The street the walker is on soon after a corner, if it has a name. */
private fun streetAfter(s: Double, steps: List<Leg.Step>, length: Double): String? {
    val total = steps.sumOf { it.distanceM }
    if (total <= 0) return null
    val from = s / length * total
    var end = 0.0
    for (step in steps) {
        end += step.distanceM
        // The planner's step may start a little before or after the corner.
        if (end > from + 6 && step.street.isNotEmpty()) return step.street.takeIf { end - step.distanceM < from + 40 }
    }
    return null
}

internal fun walkCard(
    leg: Leg, plane: Plane, path: RoutePath, position: Position, next: Leg?, arriveAt: Double, destination: String?, streets: List<Street>,
): LiveCard.Walk {
    val left = max(0.0, path.length - position.s)
    val seconds = if (path.length > 0) left / path.length * (leg.arriveAt - leg.departAt) else 0.0
    val turns = turnsOf(leg.steps, path, destination)
    return LiveCard.Walk(
        bike = leg.kind == Leg.Kind.BIKE,
        minutes = max(1, ceil(seconds / 60).toInt()),
        line = next?.badge,
        at = next?.departAt ?: arriveAt,
        turns = turns.filter { it.degrees == null || it.s > position.s + 3 },
        path = path.points,
        position = position,
        streets = streets,
    )
}

// Strip

/** A strip with more stops than this leaves out the first ones behind the vehicle, down to this many. */
internal const val FULL_STRIP = 13

/** [s] is null when nobody knows where the vehicle is. */
internal fun stripOf(stops: List<RouteStop>, s: Double?): Strip {
    if (s == null) return Strip(stops.map { it.name }, null)
    val passed = max(0, stops.indexOfLast { it.s <= s + AT_STOP })
    val shown = stops.drop(minOf(passed, max(0, stops.size - FULL_STRIP)))
    val at = passed - (stops.size - shown.size)
    val here = shown[at].s
    val ahead = shown.getOrNull(at + 1)?.s
    val part = if (ahead == null || ahead <= here) 0.0 else ((s - here) / (ahead - here)).coerceIn(0.0, 1.0)
    return Strip(shown.map { it.name }, at + part)
}

/**
 * Which stops of a strip get their name when they stand [gap] apart and names need [room]: always the
 * next one and the last, and of the rest every so many, never right beside those two.
 */
internal fun namedStops(count: Int, next: Int, gap: Double, room: Double): Set<Int> {
    val every = max(1, ceil(room / gap).toInt())
    val fixed = setOf(next.coerceIn(0, count - 1), count - 1)
    val named = fixed.toMutableSet()
    for (i in 0 until count) if (named.all { abs(it - i) >= every }) named += i
    // Where the next stop and the last are too close for two names, the last is the one to know.
    if (count - 1 - next in 1 until every && gap * (count - 1 - next) < room / 2) named -= next
    return named
}

internal fun waitCard(leg: Leg, route: LiveRoute, at: Double, vehicle: Vehicle?, now: Double, arriveAt: Double): LiveCard.Wait {
    val seen = vehicle?.let { route.path.project(route.plane.pt(it.coordinate), near = route.from, to = route.from) }?.takeIf { it.distance <= OFF_ROUTE }?.s
    val passed = seen?.let { s -> max(0, route.stops.indexOfLast { it.s <= s + AT_STOP }) } ?: route.board
    val first = minOf(passed, route.board - STOPS_BEFORE).coerceAtLeast(0)
    val stops = route.stops.subList(first, route.board + 1)
    return LiveCard.Wait(
        badge = leg.badge,
        minutes = minutesUntil(at, now),
        // Metro positions are worked out from the timetable.
        isLive = seen != null && vehicle.isGps,
        strip = stripOf(stops, seen),
        stopsAway = seen?.let { s -> stops.count { it.s > s + AT_STOP } },
        arriveAt = arriveAt,
    )
}

private const val STOPS_BEFORE = 4

internal fun rideCard(leg: Leg, route: LiveRoute, position: Position): LiveCard.Ride {
    val stops = route.stops.subList(route.board, route.alight + 1)
    val ahead = stops.filter { it.s > position.s + AT_STOP }
    return LiveCard.Ride(
        badge = leg.badge,
        stopsLeft = ahead.size,
        isLive = position.isLive,
        strip = stripOf(stops, position.s),
        next = (ahead.firstOrNull() ?: stops.last()).name,
        offAt = leg.arriveAt,
    )
}

/**
 * The arrival to wait for: the one already waited for, by its vehicle, or else the next in the rider's
 * direction. Null when there is none.
 */
internal fun pickArrival(arrivals: List<Arrival>, leg: Leg, headsigns: Set<String>, now: Double, current: Arrival?): Arrival? {
    val line = arrivals.filter { it.line == leg.line && it.at > now - 30 }.sortedBy { it.at }
    if (current?.vehicle != null) return line.firstOrNull { it.vehicle == current.vehicle }
    if (current != null) return line.minByOrNull { abs(it.at - current.at) }?.takeIf { abs(it.at - current.at) < 300 }
    val mine = line.filter { it.headsign in headsigns }
    // At a stop with one direction the name of it doesn't matter.
    return (mine.ifEmpty { if (line.distinctBy { it.headsign }.size == 1) line else emptyList() }).firstOrNull()
}

// Tracked vehicle

/** The stop of the route closest to the rider. */
internal fun nearestStop(route: LiveRoute, me: LatLon): RouteStop {
    val p = route.plane.pt(me)
    return route.stops.minBy { val q = route.path.at(it.s); hypot(q.x - p.x, q.y - p.y) }
}

/** [arrivesAt] is the prediction for this vehicle at the rider's stop, if there is one. */
internal fun trackCard(v: Vehicle, badge: LineBadge, route: LiveRoute, me: LatLon?, arrivesAt: Double?, now: Double): LiveCard.Track {
    val hint = route.stops.firstOrNull { it.id == v.nextStop }?.s ?: 0.0
    val s = route.path.project(route.plane.pt(v.coordinate), near = hint).s
    val rider = me?.let(route.plane::pt)
    val near = me?.let { nearestStop(route, it) }
    val here = route.plane.pt(v.coordinate)
    return LiveCard.Track(
        badge = badge,
        isLive = v.isGps && now - v.at < STALE,
        path = route.path.points,
        s = s,
        me = rider,
        distance = rider?.let { hypot(it.x - here.x, it.y - here.y) },
        last = (route.stops.lastOrNull { it.s <= s + AT_STOP } ?: route.stops.first()).name,
        next = route.stops.firstOrNull { it.s > s + AT_STOP }?.name,
        near = near?.name,
        nearMinutes = near?.takeIf { it.s > s - AT_STOP }?.let {
            minutesUntil(arrivesAt ?: (now + max(0.0, it.s - s) / (v.speed?.takeIf { x -> x > 3 } ?: VehicleTracks.defaultSpeed(badge.mode))), now)
        },
        seenAt = v.at,
    )
}

/** A position older than this says little about where a vehicle is now. */
private const val STALE = 180.0

/** Clockwise from up on the screen, for a map turned so that [heading] (see [RoutePath.heading]) points up. */
internal fun headingUp(heading: Double): Double = heading - PI / 2
