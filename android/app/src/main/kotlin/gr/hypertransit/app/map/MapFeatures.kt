package gr.hypertransit.app.map

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.Geometry
import com.mapbox.geojson.LineString
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import gr.hypertransit.app.FocusRoute
import gr.hypertransit.app.core.BikeStation
import gr.hypertransit.app.core.Geo
import gr.hypertransit.app.core.IndoorMap
import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.LineDetail
import gr.hypertransit.app.core.PointOfService
import gr.hypertransit.app.core.RailNetwork
import gr.hypertransit.app.core.RenderedVehicle
import gr.hypertransit.app.core.StationMarker
import gr.hypertransit.app.core.Stop
import gr.hypertransit.app.core.toLatLon
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray

internal val LatLon.point: Point get() = Point.fromLngLat(lon, lat)
internal val Point.latLon: LatLon get() = LatLon(latitude(), longitude())

/** What the selected-stop marker shows, in place of the map's own icon. */
internal data class SelectedMarker(val id: String, val coordinate: LatLon, val icon: String, val isBusStop: Boolean, val name: String)

/** The GeoJSON behind every map layer. Port of the feature builders in ios Map/TransitMapView.swift. */
internal object MapFeatures {
    val empty: FeatureCollection = FeatureCollection.fromFeatures(emptyList())

    fun networkLines(network: RailNetwork): FeatureCollection = collection(network.lines) { l ->
        feature(line(l.coordinates)) {
            addProperty("id", l.id)
            addProperty("color", l.color)
            addProperty("offset", l.offset)
        }
    }

    fun stations(network: RailNetwork): FeatureCollection = collection(network.stations) { s ->
        feature(s.coordinate.point) {
            addProperty("id", s.id)
            addProperty("icon", s.icon)
            addProperty("logos", logoCount(s))
            addProperty("name", s.name)
            s.nameEn?.let { addProperty("nameEn", it) }
        }
    }

    fun busStops(stops: List<Stop>): FeatureCollection = collection(stops.filter { !it.isStation }) { s ->
        feature(s.coordinate.point) {
            addProperty("id", s.id)
            addProperty("icon", MapIcons.stopKey(s))
        }
    }

    /**
     * The focused line in the variant and direction picked on its page: one shape, so 314, 314Β and
     * 314Γ (or the two directions) never pile up on each other.
     */
    fun focusLine(d: LineDetail?, route: FocusRoute?): FeatureCollection {
        if (d == null || route == null || route.coordinates.size < 2) return empty
        return collection(listOf(route)) { feature(line(it.coordinates)) { addProperty("color", d.line.color) } }
    }

    fun focusStops(d: LineDetail?, route: FocusRoute?, greek: Boolean): FeatureCollection {
        if (d == null || route == null) return empty
        val ids = route.pattern.stops
        return collection(ids.mapNotNull { d.stops[it] }) { s ->
            feature(s.coordinate.point) {
                addProperty("id", s.id)
                addProperty("color", d.line.color)
                addProperty("name", s.displayName(greek))
                // Rail stations have their own icon and label on the map already.
                addProperty("terminal", !s.isStation && (s.id == ids.first() || s.id == ids.last()))
            }
        }
    }

    fun itinerary(it: Itinerary?): FeatureCollection = collection(it?.legs.orEmpty()) { leg ->
        feature(line(leg.drawnCoordinates)) {
            addProperty("kind", leg.kind.key)
            addProperty("color", leg.color ?: "#007AFF")
        }
    }

    fun bikes(list: List<BikeStation>): FeatureCollection = collection(list) { b ->
        feature(LatLon(b.lat, b.lon).point) {
            addProperty("id", b.id)
            addProperty("name", b.name)
            addProperty("bikes", b.bikes)
        }
    }

    fun tickets(list: List<PointOfService>, stations: List<StationMarker>): FeatureCollection = collection(list) { p ->
        val at = LatLon(p.lat, p.lon)
        val (dx, dy) = ticketOffset(at, stations)
        feature(at.point) {
            addProperty("id", p.id)
            addProperty("kind", p.kind.key)
            addProperty("name", p.name)
            add("offset", JsonArray().apply { add(dx); add(dy) })
        }
    }

    fun vehicles(rendered: List<RenderedVehicle>, lines: Map<String, Line>): FeatureCollection = collection(rendered) { r ->
        val line = lines[r.vehicle.line]
        feature(r.coordinate.point) {
            addProperty("id", r.vehicle.id)
            addProperty("gps", r.vehicle.isGps)
            addProperty("color", line?.color ?: "#007AFF")
            addProperty("text", line?.textColor ?: "#FFFFFF")
            addProperty("bearing", r.bearing)
        }
    }

    fun indoor(map: IndoorMap, level: String?): FeatureCollection = FeatureCollection.fromFeatures(
        map.features.filter { it.isOn(level) }.mapNotNull { f ->
            val geometry = geometry(f.geometry.type, f.geometry.coordinates) ?: return@mapNotNull null
            feature(geometry) {
                addProperty("kind", f.properties.kind)
                f.properties.name?.let { addProperty("name", it) }
                f.properties.ref?.let { addProperty("ref", it) }
            }
        },
    )

    /**
     * What the selected-stop marker shows. Rail stations use their network marker (cluster id, logo
     * stack, position), so the marker sits exactly where the hidden icon was.
     */
    fun selected(stop: Stop?, stationsByMember: Map<String, StationMarker>, greek: Boolean): SelectedMarker? {
        if (stop == null) return null
        stationsByMember[stop.id]?.let { return SelectedMarker(it.id, it.coordinate, it.icon, false, it.displayName(greek)) }
        val icon = if (stop.isStation) MapIcons.railKey(stop) else MapIcons.stopKey(stop)
        return SelectedMarker(stop.id, stop.coordinate, icon, !stop.isStation, stop.displayName(greek))
    }

    /** Rail station markers by every member stop id (a cluster covers a metro + Proastiakos pair). */
    fun byMember(network: RailNetwork): Map<String, StationMarker> =
        network.stations.flatMap { s -> s.members.map { it to s } }.toMap()

    /**
     * Screen offset that moves a booth sitting on a station out from under the station's icon: away
     * from the station, just past the edge of its logo stack (to the right when they share the spot).
     */
    fun ticketOffset(at: LatLon, stations: List<StationMarker>): Pair<Double, Double> {
        val station = stations.minByOrNull { Geo.distance(at, it.coordinate) } ?: return 0.0 to 0.0
        if (Geo.distance(at, station.coordinate) >= 45) return 0.0 to 0.0
        val east = (at.lon - station.coordinate.lon) * cos(Math.toRadians(at.lat)) * 111_320
        val north = (at.lat - station.coordinate.lat) * 110_540
        val length = hypot(east, north)
        val ux = if (length < 3) 1.0 else east / length
        val uy = if (length < 3) 0.0 else -north / length
        // Station icon at z16 (size 1.1) plus half a booth icon and a small gap.
        val logos = logoCount(station)
        val halfWidth = (22 * logos - 3.5 * (logos - 1) + 4) * 1.1 / 2
        val halfHeight = 26 * 1.1 / 2
        val reach = abs(ux) * halfWidth + abs(uy) * halfHeight + 13
        return ux * reach to uy * reach
    }

    private fun logoCount(s: StationMarker) = s.icon.split("+").size

    private fun geometry(type: String, c: JsonElement): Geometry? {
        fun numbers(e: JsonElement) = e.jsonArray.map { (it as JsonPrimitive).double }
        fun ring(e: JsonElement) = e.jsonArray.map(::numbers).toLatLon().map { it.point }
        return when (type) {
            "Point" -> listOf(numbers(c)).toLatLon().firstOrNull()?.point
            "LineString" -> LineString.fromLngLats(ring(c))
            "Polygon" -> Polygon.fromLngLats(c.jsonArray.map(::ring))
            else -> null
        }
    }

    private fun line(coordinates: List<LatLon>) = LineString.fromLngLats(coordinates.map { it.point })

    private fun feature(geometry: Geometry, properties: JsonObject.() -> Unit): Feature =
        Feature.fromGeometry(geometry, JsonObject().apply(properties))

    private fun <T> collection(items: List<T>, feature: (T) -> Feature): FeatureCollection =
        FeatureCollection.fromFeatures(items.map(feature))
}
