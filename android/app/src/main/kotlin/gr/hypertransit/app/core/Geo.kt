package gr.hypertransit.app.core

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** City-scale geometry for vehicle interpolation. Port of ios Core/Geo.swift. */
object Geo {
    private const val RAD = Math.PI / 180

    /** Metres. */
    fun distance(a: LatLon, b: LatLon): Double {
        val dLat = (b.lat - a.lat) * RAD
        val dLon = (b.lon - a.lon) * RAD
        val s = sin(dLat / 2) * sin(dLat / 2) + cos(a.lat * RAD) * cos(b.lat * RAD) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * 6_371_000.0 * asin(min(1.0, sqrt(s)))
    }

    /** Degrees clockwise from north, 0..<360. */
    fun bearing(a: LatLon, b: LatLon): Double {
        val p1 = a.lat * RAD
        val p2 = b.lat * RAD
        val dl = (b.lon - a.lon) * RAD
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (atan2(y, x) / RAD + 360) % 360
    }

    fun lerp(a: LatLon, b: LatLon, t: Double) = LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)

    /** Shortest-arc interpolation between two headings. */
    fun lerpAngle(a: Double, b: Double, t: Double): Double {
        var d = (b - a) % 360
        if (d > 180) d -= 360
        if (d < -180) d += 360
        return (a + d * t + 360) % 360
    }

    /**
     * True when a route runs back along its own street for a good part of the way, so drawing it on
     * the center line would paint both passes on top of each other.
     */
    fun retraces(line: List<LatLon>): Boolean {
        if (line.size <= 2) return false
        val origin = line.first()
        val ky = 111_320.0
        val kx = ky * cos(origin.lat * RAD)
        val xs = DoubleArray(line.size) { (line[it].lon - origin.lon) * kx }
        val ys = DoubleArray(line.size) { (line[it].lat - origin.lat) * ky }
        fun seg(i: Int) = hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        var total = 0.0
        for (i in 1 until line.size) total += seg(i)
        // Even samples, at most ~600 of them however long the line is.
        val step = max(40.0, total / 600)
        val sx = ArrayList<Double>()
        val sy = ArrayList<Double>()
        val at = ArrayList<Double>()
        var walked = 0.0
        var next = 0.0
        for (i in 1 until line.size) {
            val s = seg(i)
            while (s > 0 && next <= walked + s) {
                val t = (next - walked) / s
                sx += xs[i - 1] + (xs[i] - xs[i - 1]) * t
                sy += ys[i - 1] + (ys[i] - ys[i - 1]) * t
                at += next
                next += step
            }
            walked += s
        }
        if (at.size <= 8) return false
        val near = max(25.0, step * 0.6)
        val doubled = at.indices.count { a ->
            at.indices.any { b -> abs(at[b] - at[a]) > 250 && hypot(sx[b] - sx[a], sy[b] - sy[a]) < near }
        }
        return doubled > 0.08 * at.size
    }

    /** A polyline with cumulative distances, for "advance N metres along the route". */
    class Polyline(val points: List<LatLon>) {
        private val cumulative = DoubleArray(max(points.size, 1)).also { acc ->
            for (i in 1 until points.size) acc[i] = acc[i - 1] + distance(points[i - 1], points[i])
        }
        val length: Double get() = cumulative.last()

        /** Position and heading after travelling [meters] from the start. */
        fun pointAt(meters: Double): Pair<LatLon, Double>? {
            if (points.size < 2) return points.firstOrNull()?.let { it to 0.0 }
            val d = min(max(0.0, meters), length)
            var i = 0
            while (i < cumulative.size - 2 && cumulative[i + 1] < d) i++
            val seg = cumulative[i + 1] - cumulative[i]
            val t = if (seg > 0) (d - cumulative[i]) / seg else 0.0
            return lerp(points[i], points[i + 1], t) to bearing(points[i], points[i + 1])
        }
    }
}
