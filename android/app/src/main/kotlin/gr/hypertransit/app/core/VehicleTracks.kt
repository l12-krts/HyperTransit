package gr.hypertransit.app.core

import kotlin.math.max
import kotlin.math.min

/** A vehicle where it should be drawn right now. */
data class RenderedVehicle(val vehicle: Vehicle, val coordinate: LatLon, val bearing: Double)

/**
 * The motion model behind the live vehicles, free of Android so it can be tested. Port of the track
 * logic in ios Core/VehicleStore.swift.
 *
 * OASA fixes arrive every ~30 s and metro positions are estimates, so each vehicle is dead-reckoned
 * along the path ahead that the backend attaches, at its reported or inferred speed. When a new fix
 * lands, the marker eases from where it is drawn to the new projected position instead of jumping.
 *
 * All times are unix seconds.
 */
class VehicleTracks {
    private class Track(
        val vehicle: Vehicle,
        val path: Geo.Polyline?,
        /** m/s */
        val speed: Double,
        // Easing from the previously drawn position.
        var blendFrom: LatLon?,
        val blendBearing: Double,
        val blendStart: Double,
        var drawn: LatLon,
        var drawnBearing: Double,
    )

    private var tracks: Map<String, Track> = emptyMap()

    val isEmpty: Boolean get() = tracks.isEmpty()

    fun clear() {
        tracks = emptyMap()
    }

    fun ingest(fresh: List<Vehicle>, now: Double) {
        val next = LinkedHashMap<String, Track>()
        for (v in fresh) {
            val path = v.path?.toLatLon()?.takeIf { it.size >= 2 }?.let { Geo.Polyline(it) }
            var speed = v.speed ?: defaultSpeed(v.mode)
            val old = tracks[v.id]
            if (old != null) {
                // Infer speed from consecutive fixes when the source doesn't report it.
                val dt = v.at - old.vehicle.at
                if (v.speed == null && dt > 5) {
                    val observed = Geo.distance(old.vehicle.coordinate, v.coordinate) / dt
                    if (observed < 30) speed = 0.6 * observed + 0.4 * old.speed
                }
                next[v.id] = Track(v, path, speed, old.drawn, old.drawnBearing, now, old.drawn, old.drawnBearing)
            } else {
                next[v.id] = Track(v, path, speed, null, 0.0, 0.0, v.coordinate, v.bearing ?: 0.0)
            }
        }
        tracks = next
    }

    /** Moves every vehicle to where it is at [now]. */
    fun tick(now: Double) {
        for (t in tracks.values) {
            var target = t.vehicle.coordinate
            var heading = t.vehicle.bearing ?: t.drawnBearing
            if (t.path != null) {
                // Don't extrapolate forever if updates stop: cap at 90 s past the fix.
                val elapsed = min(max(0.0, now - t.vehicle.at), MAX_EXTRAPOLATION)
                t.path.pointAt(elapsed * t.speed)?.let { (p, h) ->
                    target = p
                    heading = h
                }
            }
            val from = t.blendFrom
            if (from != null) {
                val k = min(1.0, (now - t.blendStart) / BLEND)
                val e = k * k * (3 - 2 * k) // smoothstep
                t.drawn = Geo.lerp(from, target, e)
                t.drawnBearing = Geo.lerpAngle(t.blendBearing, heading, e)
                if (k >= 1) t.blendFrom = null
            } else {
                t.drawn = target
                t.drawnBearing = Geo.lerpAngle(t.drawnBearing, heading, 0.2)
            }
        }
    }

    val rendered: List<RenderedVehicle> get() = tracks.values.map { RenderedVehicle(it.vehicle, it.drawn, it.drawnBearing) }

    fun positionOf(id: String): LatLon? = tracks[id]?.drawn

    companion object {
        const val MAX_EXTRAPOLATION = 90.0
        const val BLEND = 1.6

        fun defaultSpeed(mode: Mode): Double = when (mode) {
            Mode.METRO -> 11.0
            Mode.SUBURBAN, Mode.RAIL -> 18.0
            Mode.TRAM -> 6.0
            else -> 4.5
        }
    }
}
