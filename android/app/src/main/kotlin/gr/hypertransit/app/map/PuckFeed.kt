package gr.hypertransit.app.map

import com.mapbox.maps.plugin.locationcomponent.LocationConsumer
import com.mapbox.maps.plugin.locationcomponent.LocationProvider
import gr.hypertransit.app.core.LatLon

/** Hands the app's own position and heading to the map's location dot, so there is one location listener, not two. */
internal class PuckFeed : LocationProvider {
    private val consumers = LinkedHashSet<LocationConsumer>()
    private var at: LatLon? = null
    private var accuracy: Double? = null
    private var heading: Double? = null

    fun update(at: LatLon?, accuracy: Double?, heading: Double?) {
        val moved = at != this.at || accuracy != this.accuracy
        val turned = heading != this.heading
        this.at = at
        this.accuracy = accuracy
        this.heading = heading
        for (c in consumers) {
            if (moved) sendPosition(c)
            if (turned) sendHeading(c)
        }
    }

    override fun registerLocationConsumer(locationConsumer: LocationConsumer) {
        consumers += locationConsumer
        sendPosition(locationConsumer)
        sendHeading(locationConsumer)
    }

    override fun unRegisterLocationConsumer(locationConsumer: LocationConsumer) {
        consumers -= locationConsumer
    }

    private fun sendPosition(to: LocationConsumer) {
        at?.let { to.onLocationUpdated(it.point) }
        accuracy?.let { to.onHorizontalAccuracyRadiusUpdated(it) }
    }

    private fun sendHeading(to: LocationConsumer) {
        heading?.let { to.onBearingUpdated(it) }
    }
}
