package gr.hypertransit.app.map

import android.view.animation.PathInterpolator
import androidx.core.view.doOnLayout
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapView
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.dsl.cameraOptions
import com.mapbox.maps.plugin.animation.MapAnimationOptions.Companion.mapAnimationOptions
import com.mapbox.maps.plugin.animation.easeTo
import com.mapbox.maps.plugin.animation.flyTo
import com.mapbox.maps.plugin.viewport.ViewportStatus
import com.mapbox.maps.plugin.viewport.data.DefaultViewportTransitionOptions
import com.mapbox.maps.plugin.viewport.data.FollowPuckViewportStateBearing
import com.mapbox.maps.plugin.viewport.data.FollowPuckViewportStateOptions
import com.mapbox.maps.plugin.viewport.state.FollowPuckViewportState
import com.mapbox.maps.plugin.viewport.viewport
import com.mapbox.maps.toCameraOptions
import gr.hypertransit.app.CameraRequest
import gr.hypertransit.app.Detent
import gr.hypertransit.app.FocusRoute
import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.LatLon
import kotlin.math.min

/** Athens, shown until the phone knows where it is. */
internal val ATHENS = LatLon(37.9838, 23.7275)

/** Height of the sheet at the bottom of a map [height] px tall. Fully open it hides the map, which then stays put. */
internal fun sheetInset(detent: Detent, height: Double, navigationBar: Double, density: Double): Double = when (detent) {
    Detent.COLLAPSED -> (72 + 16) * density + navigationBar
    Detent.MEDIUM, Detent.LARGE -> 0.45 * height
}

/** Room around a route that should be seen whole, px. */
internal data class FitPadding(val top: Double, val side: Double, val bottom: Double)

/** Clear of the top bar and the sheet, but always leaving a quarter of the height for the route itself. */
internal fun fitPadding(height: Double, sheet: Double, density: Double): FitPadding {
    val top = 120 * density
    val bottom = sheet + 40 * density
    val k = min(1.0, 0.75 * height / (top + bottom))
    return FitPadding(top * k, 40 * density, bottom * k)
}

/**
 * Where the camera goes and why. Port of the camera part of ios Map/TransitMapView.swift, with one
 * addition: what it centers is centered in the part of the map the sheet leaves free.
 */
internal class MapCamera(private val view: MapView, private val inertia: CameraInertia, private val density: Double) {
    /**
     * Outlives the map view, which goes with its activity on a dark mode or language change: the
     * new one opens where the old one was, and does not repeat the last flight.
     */
    private object Memory {
        var camera: CameraOptions? = null
        var following = true
        var zoom = 15.0
        var request: CameraRequest? = null
        var route: String? = null
        var itinerary: Itinerary? = null
        var recenter = 0
    }

    private val map = view.mapboxMap
    private var sheet = 0.0

    fun start() {
        if (Memory.following) {
            view.viewport.transitionTo(followState(), view.viewport.makeImmediateViewportTransition())
        }
    }

    /** The map leaves the screen: comes to rest and keeps its view for the next one. */
    fun save() {
        inertia.stop()
        Memory.camera = map.cameraState.toCameraOptions()
        Memory.following = isFollowing
    }

    /** The sheet settled at [height] px. The camera only follows along while it is on the rider. */
    fun sheet(height: Double) {
        if (height == sheet) return
        val first = sheet == 0.0
        sheet = height
        if (isFollowing) follow(if (first) 0 else 500)
    }

    fun request(r: CameraRequest?) {
        if (r === Memory.request) return
        Memory.request = r
        if (r == null) return
        fly(1100, cameraOptions { center(r.center.point).zoom(r.zoom).bearing(0.0).pitch(45.0).padding(aboveSheet) })
    }

    fun route(route: FocusRoute?) {
        if (route?.id == Memory.route) return
        Memory.route = route?.id
        if (route != null) fit(route.coordinates) { Memory.route == route.id }
    }

    fun itinerary(it: Itinerary?) {
        if (it == Memory.itinerary) return
        Memory.itinerary = it
        if (it != null) fit(it.legs.flatMap { leg -> leg.drawnCoordinates }) { Memory.itinerary == it }
    }

    /** Back to the rider, whenever [token] has changed. */
    fun recenter(token: Int) {
        if (token == Memory.recenter) return
        Memory.recenter = token
        Memory.zoom = 15.5
        inertia.stop()
        follow(1000)
    }

    /** The pin's page covers the lower part of the map: slides a pin dropped there up into view. */
    fun reveal(pin: ScreenCoordinate) {
        inertia.stop()
        view.viewport.idle()
        val height = view.height
        if (pin.y <= height * 0.48) return
        val middle = map.pixelForCoordinate(map.cameraState.center)
        val center = map.coordinateForPixel(ScreenCoordinate(middle.x, middle.y + pin.y - height * 0.36))
        map.easeTo(
            cameraOptions { center(center) },
            mapAnimationOptions {
                duration(450)
                interpolator(PathInterpolator(0f, 0f, 0.58f, 1f))
            },
        )
    }

    /** Mapbox works the view out in its own time; [wanted] tells whether it is still open by then. */
    private fun fit(coordinates: List<LatLon>, wanted: () -> Boolean) {
        if (coordinates.size < 2) return
        // Asked for before the map had its size, the margins would come out as zero.
        view.doOnLayout {
            val none = EdgeInsets(0.0, 0.0, 0.0, 0.0)
            val p = fitPadding(view.height.toDouble(), sheet, density)
            map.cameraForCoordinates(
                coordinates.map { it.point },
                cameraOptions { bearing(0.0).pitch(0.0).padding(none) },
                EdgeInsets(p.top, p.side, p.bottom, p.side),
                null,
                null,
            ) { camera -> if (camera.center != null && wanted()) fly(1000, camera.toBuilder().padding(none).build()) }
        }
    }

    private fun fly(ms: Long, to: CameraOptions) {
        inertia.stop()
        view.viewport.idle()
        map.flyTo(to, mapAnimationOptions { duration(ms) })
    }

    private val aboveSheet get() = EdgeInsets(0.0, 0.0, sheet, 0.0)

    private val isFollowing: Boolean
        get() = when (val s = view.viewport.status) {
            is ViewportStatus.State -> s.state is FollowPuckViewportState
            is ViewportStatus.Transition -> s.toState is FollowPuckViewportState
            else -> false
        }

    private fun follow(maxMs: Long) {
        val transition = if (maxMs == 0L) {
            view.viewport.makeImmediateViewportTransition()
        } else {
            view.viewport.makeDefaultViewportTransition(DefaultViewportTransitionOptions.Builder().maxDurationMs(maxMs).build())
        }
        view.viewport.transitionTo(followState(), transition)
    }

    private fun followState() = view.viewport.makeFollowPuckViewportState(
        FollowPuckViewportStateOptions.Builder()
            .zoom(Memory.zoom)
            .bearing(FollowPuckViewportStateBearing.Constant(0.0))
            .pitch(50.0)
            .padding(aboveSheet)
            .build(),
    )

    companion object {
        /** Where a new map opens, before it knows the rider's position. */
        val opening: CameraOptions
            get() = Memory.camera ?: cameraOptions { center(ATHENS.point).zoom(15.0).bearing(0.0).pitch(50.0) }
    }
}
