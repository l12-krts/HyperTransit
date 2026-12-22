package gr.hypertransit.app.system

import gr.hypertransit.app.core.Geo
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.Leg
import gr.hypertransit.app.core.LegPlace
import gr.hypertransit.app.core.LineDetail
import gr.hypertransit.app.core.Pattern
import gr.hypertransit.app.core.Vehicle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/** Meters east and north of a [Plane]'s origin. */
internal data class Pt(val x: Double, val y: Double)

/** A flat map around [origin], good for a city. */
internal class Plane(private val origin: LatLon) {
    private val kx = 111_320.0 * cos(origin.lat * PI / 180)
    fun pt(c: LatLon) = Pt((c.lon - origin.lon) * kx, (c.lat - origin.lat) * 111_320.0)
}

/** Where on a path a point falls: [s] meters from its start, [distance] meters beside it. */
internal data class Projection(val s: Double, val distance: Double)

/** A line that is walked by its length. */
internal class RoutePath(val points: List<Pt>) {
    private val cumulative = DoubleArray(points.size).also { c ->
        for (i in 1 until points.size) c[i] = c[i - 1] + hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
    }
    val length: Double get() = cumulative.lastOrNull() ?: 0.0

    private fun segment(s: Double): Int {
        var i = 1
        while (i < points.size - 1 && cumulative[i] < s) i++
        return i
    }

    fun at(s: Double): Pt {
        if (points.size < 2) return points.firstOrNull() ?: Pt(0.0, 0.0)
        val d = s.coerceIn(0.0, length)
        val i = segment(d)
        val seg = cumulative[i] - cumulative[i - 1]
        val t = if (seg > 0) (d - cumulative[i - 1]) / seg else 0.0
        val a = points[i - 1]
        val b = points[i]
        return Pt(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
    }

    /** Direction of travel at [s], counterclockwise from east in radians, evened out over the next few meters. */
    fun heading(s: Double): Double {
        val from = at(minOf(s, length - 1))
        val to = at(minOf(s, length - 1) + HEADING_AHEAD)
        return atan2(to.y - from.y, to.x - from.x)
    }

    /** Degrees clockwise from north, looking from [a] to [b] meters along. */
    fun compass(a: Double, b: Double): Double {
        val p = at(a)
        val q = at(b)
        return Math.toDegrees(atan2(q.x - p.x, q.y - p.y))
    }

    /** How far along the corners are that remain when points straying less than [tolerance] are dropped (Douglas-Peucker). */
    fun corners(tolerance: Double): List<Double> {
        val keep = sortedSetOf<Int>()
        val todo = ArrayDeque(listOf(0 to points.lastIndex))
        while (todo.isNotEmpty()) {
            val (a, b) = todo.removeLast()
            val far = (a + 1 until b).maxByOrNull { beside(it, a, b) } ?: continue
            if (beside(far, a, b) <= tolerance) continue
            keep += far
            todo += a to far
            todo += far to b
        }
        return keep.map { cumulative[it] }.distinct()
    }

    private fun beside(i: Int, a: Int, b: Int): Double {
        val dx = points[b].x - points[a].x
        val dy = points[b].y - points[a].y
        val len2 = dx * dx + dy * dy
        val t = if (len2 > 0) (((points[i].x - points[a].x) * dx + (points[i].y - points[a].y) * dy) / len2).coerceIn(0.0, 1.0) else 0.0
        return hypot(points[i].x - points[a].x - dx * t, points[i].y - points[a].y - dy * t)
    }

    fun between(a: Double, b: Double): List<Pt> {
        if (points.size < 2) return points
        val from = a.coerceIn(0.0, length)
        val to = b.coerceIn(from, length)
        return buildList {
            add(at(from))
            for (i in points.indices) if (cumulative[i] > from && cumulative[i] < to) add(points[i])
            add(at(to))
        }
    }

    /**
     * The closest point of the stretch [from]..[to]. A route can pass the same corner twice; of the
     * passes that are about as close, the one nearest to [near] along the line counts.
     */
    fun project(p: Pt, near: Double = 0.0, from: Double = 0.0, to: Double = length): Projection {
        if (points.size < 2) return Projection(0.0, points.firstOrNull()?.let { hypot(p.x - it.x, p.y - it.y) } ?: Double.MAX_VALUE)
        val hits = ArrayList<Projection>()
        for (i in 1 until points.size) {
            if (cumulative[i] < from || cumulative[i - 1] > to) continue
            val a = points[i - 1]
            val dx = points[i].x - a.x
            val dy = points[i].y - a.y
            val seg = cumulative[i] - cumulative[i - 1]
            val t = if (seg > 0) (((p.x - a.x) * dx + (p.y - a.y) * dy) / (seg * seg)).coerceIn(0.0, 1.0) else 0.0
            val s = (cumulative[i - 1] + t * seg).coerceIn(from, maxOf(from, to))
            val q = at(s)
            hits += Projection(s, hypot(p.x - q.x, p.y - q.y))
        }
        val best = hits.minOfOrNull { it.distance } ?: return Projection(from, Double.MAX_VALUE)
        return hits.filter { it.distance <= best + SAME_PASS }.minBy { abs(it.s - near) }
            // Of that pass, its closest point.
            .let { pick -> hits.filter { abs(it.s - pick.s) < 4 * SAME_PASS }.minBy { it.distance } }
    }

    private companion object {
        const val SAME_PASS = 25.0
        const val HEADING_AHEAD = 12.0
    }
}

/** A stop and how far along the route it is, in meters. */
internal data class RouteStop(val id: String?, val name: String, val s: Double)

/** The run a leg or a vehicle follows, with where the rider gets on and off. */
internal class LiveRoute(val plane: Plane, val path: RoutePath, val stops: List<RouteStop>, val board: Int, val alight: Int) {
    val from: Double get() = stops[board].s
    val to: Double get() = stops[alight].s
}

/** Close enough to a stop to be at it, in meters. */
internal const val AT_STOP = 25.0

/** Farther than this from the line, a position is not on it. */
internal const val OFF_ROUTE = 150.0

/** Two places closer than this can be the same stop under different ids. */
private const val SAME_STOP = 200.0

/**
 * The route of a ride: the pattern of its line that serves both stops in this order. Without one, the
 * leg's own shape with nothing but its two ends.
 */
internal fun legRoute(leg: Leg, detail: LineDetail?, greek: Boolean, stopName: (String) -> String?): LiveRoute {
    if (detail != null) serving(leg, detail)?.let { (pattern, pair) -> patternRoute(pattern, detail, greek, pair)?.let { return it } }
    val plane = Plane(leg.from.coordinate)
    val path = RoutePath(leg.drawnCoordinates.map(plane::pt))
    fun name(place: LegPlace) = place.stop?.let(stopName) ?: place.name.orEmpty()
    return LiveRoute(plane, path, listOf(RouteStop(leg.from.stop, name(leg.from), 0.0), RouteStop(leg.to.stop, name(leg.to), path.length)), 0, 1)
}

internal fun patternOf(leg: Leg, detail: LineDetail): Pattern? = serving(leg, detail)?.first

/** The pattern of the ride, with the places of its two stops in it. */
private fun serving(leg: Leg, detail: LineDetail): Pair<Pattern, Pair<Int, Int>>? {
    val main = detail.allVariants.firstOrNull()?.patterns.orEmpty()
    return detail.patterns.mapNotNull { p ->
        val on = p.stops.indices.filter { detail.isStop(p.stops[it], leg.from.stop, leg.from.coordinate) }
        val off = p.stops.indices.filter { detail.isStop(p.stops[it], leg.to.stop, leg.to.coordinate) }
        // On a loop, the shortest ride between the two.
        val pair = on.flatMap { a -> off.filter { b -> b > a }.map { b -> a to b } }.minByOrNull { (a, b) -> b - a } ?: return@mapNotNull null
        p to pair
    }.sortedWith(
        compareByDescending<Pair<Pattern, Pair<Int, Int>>> { (p, _) -> leg.headsign != null && p.headsign == leg.headsign }
            .thenByDescending { (p, _) -> p.id in main }
            .thenByDescending { (p, _) -> p.stops.size },
    ).firstOrNull()
}

private fun LineDetail.isStop(id: String, wanted: String?, at: LatLon): Boolean {
    if (id == wanted) return true
    // Same place under another id, as the two platforms of a station.
    val stop = stops[id] ?: return false
    return Geo.distance(stop.coordinate, at) < if (wanted == null || wanted !in stops) SAME_STOP else 0.0
}

/** A whole pattern, its stops placed along its shape in order; null when it has no two known stops. */
internal fun patternRoute(p: Pattern, detail: LineDetail, greek: Boolean, ride: Pair<Int, Int>? = null): LiveRoute? {
    val known = p.stops.mapIndexedNotNull { i, id -> detail.stops[id]?.let { i to it } }
    if (known.size < 2) return null
    val shape = p.coordinates.takeIf { it.size >= 2 } ?: known.map { it.second.coordinate }
    val plane = Plane(shape.first())
    val path = RoutePath(shape.map(plane::pt))
    var s = 0.0
    val stops = known.map { (_, stop) ->
        s = path.project(plane.pt(stop.coordinate), near = s, from = s).s
        RouteStop(stop.id, stop.displayName(greek), s)
    }
    val board = ride?.let { r -> known.indexOfFirst { it.first == r.first } } ?: 0
    val alight = ride?.let { r -> known.indexOfFirst { it.first == r.second } } ?: stops.lastIndex
    if (board < 0 || alight <= board) return null
    return LiveRoute(plane, path, stops, board, alight)
}

/** The run a pinned vehicle is on: the pattern it names, else the one of its destination that passes closest to it. */
internal fun vehicleRoute(v: Vehicle, detail: LineDetail, greek: Boolean): LiveRoute? {
    detail.patterns.firstOrNull { it.id == v.pattern }?.let { p -> patternRoute(p, detail, greek)?.let { return it } }
    val main = detail.allVariants.first().patterns
    val all = detail.patterns.filter { v.nextStop == null || v.nextStop in it.stops }.ifEmpty { detail.patterns }
    return all.filter { v.headsign != null && it.headsign == v.headsign }.ifEmpty { all }
        // Of runs that share the street, the everyday one.
        .sortedByDescending { it.id in main }
        .mapNotNull { patternRoute(it, detail, greek) }
        .minByOrNull { r -> (r.path.project(r.plane.pt(v.coordinate)).distance / OFF_ROUTE).toInt() }
}
