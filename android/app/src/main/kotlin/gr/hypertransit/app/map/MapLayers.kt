package gr.hypertransit.app.map

import android.graphics.Color
import com.mapbox.geojson.FeatureCollection
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.layers.Layer
import com.mapbox.maps.extension.style.layers.generated.SymbolLayer
import com.mapbox.maps.extension.style.layers.generated.circleLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.generated.symbolLayer
import com.mapbox.maps.extension.style.layers.properties.generated.CirclePitchAlignment
import com.mapbox.maps.extension.style.layers.properties.generated.IconPitchAlignment
import com.mapbox.maps.extension.style.layers.properties.generated.IconRotationAlignment
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.extension.style.layers.properties.generated.SymbolPlacement
import com.mapbox.maps.extension.style.layers.properties.generated.TextAnchor
import com.mapbox.maps.extension.style.sources.Source
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import gr.hypertransit.app.core.prefersGreek

private const val MIDDLE = "middle"
private const val TOP = "top"

/** The main map's sources and layers. Port of the layers in ios Map/TransitMapView.swift. */
internal class MapLayers {
    val networkLines = source("network-lines")
    val networkStations = source("network-stations")
    val focusLine = source("focus-line")
    val focusStops = source("focus-stops")
    val itinerary = source("itinerary")
    val bikes = source("bikes")
    val tickets = source("tickets")
    val busStops = source("bus-stops")

    /** Replaced on every animation step. */
    val vehicles = source("vehicles")

    val sources: List<Source> = listOf(networkLines, networkStations, focusLine, focusStops, itinerary, bikes, tickets, busStops, vehicles)

    private val railCasing = lineLayer("rail-casing", "network-lines") {
        slot(MIDDLE)
        lineColor(Color.WHITE)
        lineWidth(byZoom(10.0 to 2.5, 14.0 to 6.0, 17.0 to 11.0))
        lineOffset(laneOffset)
        lineOpacity(byZoom(10.0 to 0.5, 13.0 to 0.9))
        lineCap(LineCap.ROUND)
        lineJoin(LineJoin.ROUND)
    }
    private val railLines = lineLayer("rail-lines", "network-lines") {
        slot(MIDDLE)
        lineColor(Expression.get("color"))
        lineWidth(byZoom(10.0 to 1.2, 14.0 to 3.5, 17.0 to 7.0))
        lineOffset(laneOffset)
        lineCap(LineCap.ROUND)
        lineJoin(LineJoin.ROUND)
        lineEmissiveStrength(0.9)
    }

    private val focusCasing = lineLayer("focus-casing", "focus-line") {
        slot(TOP)
        lineColor(Color.WHITE)
        lineWidth(byZoom(10.0 to 5.5, 16.0 to 11.5))
        lineCap(LineCap.ROUND)
        lineJoin(LineJoin.ROUND)
    }
    private val focusRoute = lineLayer("focus-line", "focus-line") {
        slot(TOP)
        lineColor(Expression.get("color"))
        lineWidth(byZoom(10.0 to 3.5, 16.0 to 8.0))
        lineCap(LineCap.ROUND)
        lineJoin(LineJoin.ROUND)
        lineEmissiveStrength(1.0)
    }

    /** Which way it runs. */
    private val focusArrows = symbolLayer("focus-arrows", "focus-line") {
        slot(TOP)
        minZoom(12.5)
        symbolPlacement(SymbolPlacement.LINE)
        symbolSpacing(64.0)
        iconImage("route-arrow")
        iconSize(byZoom(12.5 to 0.65, 16.0 to 1.0))
        iconRotationAlignment(IconRotationAlignment.MAP)
        iconPitchAlignment(IconPitchAlignment.MAP)
        iconKeepUpright(false)
        iconAllowOverlap(true)
        iconIgnorePlacement(true)
        iconEmissiveStrength(1.0)
    }

    private val rideCasing = lineLayer("itinerary-ride-casing", "itinerary") {
        slot(TOP)
        filter(isRide)
        lineColor(Color.WHITE)
        lineWidth(byZoom(10.0 to 6.0, 16.0 to 13.0))
        lineCap(LineCap.ROUND)
        lineJoin(LineJoin.ROUND)
    }
    private val ride = lineLayer("itinerary-ride", "itinerary") {
        slot(TOP)
        filter(isRide)
        lineColor(Expression.get("color"))
        lineWidth(byZoom(10.0 to 4.0, 16.0 to 9.0))
        lineCap(LineCap.ROUND)
        lineJoin(LineJoin.ROUND)
        lineEmissiveStrength(1.0)
    }
    private val walk = lineLayer("itinerary-walk", "itinerary") {
        slot(TOP)
        filter(differs("kind", "ride"))
        lineColor("#0088FF")
        lineWidth(byZoom(10.0 to 2.5, 16.0 to 5.0))
        lineDasharray(listOf(0.1, 1.8))
        lineCap(LineCap.ROUND)
        lineEmissiveStrength(1.0)
    }

    private val stopDots = circleLayer("focus-stops", "focus-stops") {
        slot(TOP)
        minZoom(12.0)
        circleColor(Color.WHITE)
        circleRadius(byZoom(12.0 to 2.5, 16.0 to 5.5))
        circleStrokeColor(Expression.get("color"))
        circleStrokeWidth(2.0)
        circleEmissiveStrength(1.0)
    }

    /** Where it starts and ends, readable from the whole-route view. */
    private val terminals = circleLayer("focus-terminals", "focus-stops") {
        slot(TOP)
        filter(isTerminal)
        circleColor(Color.WHITE)
        circleRadius(byZoom(10.0 to 4.5, 16.0 to 7.5))
        circleStrokeColor(Expression.get("color"))
        circleStrokeWidth(3.0)
        circleEmissiveStrength(1.0)
    }
    private val terminalLabels = symbolLayer("focus-terminal-labels", "focus-stops") {
        slot(TOP)
        filter(isTerminal)
        textField(Expression.get("name"))
        textSize(13.0)
        textHaloWidth(1.8)
        textOffset(listOf(0.0, 1.0))
        textAnchor(TextAnchor.TOP)
        textEmissiveStrength(1.0)
    }

    private val bikeStations = circleLayer("bike-stations", "bikes") {
        slot(TOP)
        minZoom(12.0)
        circleColor(
            Expression.switchCase {
                gt { get("bikes"); literal(0.0) }
                literal("#34C759")
                literal("#8E8E93")
            },
        )
        circleRadius(9.0)
        circleStrokeColor(Color.WHITE)
        circleStrokeWidth(2.0)
        circleEmissiveStrength(1.0)
    }
    private val bikeGlyphs = symbolLayer("bike-glyphs", "bikes") {
        slot(TOP)
        minZoom(12.0)
        iconImage("bike-glyph")
        iconAllowOverlap(true)
    }

    /** A booth right next to a station steps aside ([MapFeatures.ticketOffset]) so the station icon stays clear. */
    private val ticketPoints = symbolLayer("ticket-points", "tickets") {
        slot(TOP)
        minZoom(13.0)
        iconImage(Expression.concat { literal("pos-"); get("kind") })
        iconOffset(Expression.get("offset"))
        iconAllowOverlap(true)
        iconIgnorePlacement(true)
    }

    /** Logo stack per station (OSE / Proastiakos / Metro / Tram), see [MapIcons]. */
    private val railStations = symbolLayer("rail-stations", "network-stations") {
        slot(TOP)
        minZoom(10.5)
        iconImage(Expression.concat { literal("icon-"); get("icon") })
        iconSize(byZoom(10.5 to 0.55, 13.0 to 0.8, 16.0 to 1.1))
        iconAllowOverlap(overlapFrom(13.0))
        symbolSortKey(Expression.get("logos"))
    }
    private val railStationLabels = symbolLayer("rail-station-labels", "network-stations") {
        slot(TOP)
        minZoom(13.0)
        textField(if (prefersGreek) Expression.get("name") else Expression.coalesce { get("nameEn"); get("name") })
        textSize(12.0)
        textHaloWidth(1.5)
        textOffset(listOf(0.0, 1.5))
        textAnchor(TextAnchor.TOP)
        textOptional(true)
    }

    /** Blue bus, purple trolleybus, or a stack of both; KTEL and municipal get their own. */
    private val busStopIcons = symbolLayer("bus-stops", "bus-stops") {
        slot(TOP)
        minZoom(15.0)
        iconImage(Expression.concat { literal("icon-"); get("icon") })
        iconSize(byZoom(15.0 to 0.7, 18.0 to 1.1))
        iconAllowOverlap(overlapFrom(17.0))
    }

    /** Solid = GPS-tracked (filled with the line color); hollow = schedule estimate (white with a line-colored ring). */
    private val vehicleBodies = circleLayer("vehicle-body", "vehicles") {
        slot(TOP)
        circleRadius(byZoom(10.0 to 5.0, 14.0 to 9.0, 17.0 to 13.0))
        circleColor(ifGps({ get("color") }, { literal("#FFFFFF") }))
        circleStrokeColor(ifGps({ literal("#FFFFFF") }, { get("color") }))
        circleStrokeWidth(ifGps({ literal(2.0) }, { literal(3.0) }))
        circlePitchAlignment(CirclePitchAlignment.MAP)
        circleEmissiveStrength(1.0)
    }
    private val vehicleArrows = symbolLayer("vehicle-arrow", "vehicles") {
        slot(TOP)
        minZoom(12.0)
        iconImage("vehicle-arrow")
        iconColor(ifGps({ get("text") }, { get("color") }))
        iconSize(byZoom(12.0 to 0.45, 17.0 to 0.75))
        iconRotate(Expression.get("bearing"))
        iconRotationAlignment(IconRotationAlignment.MAP)
        iconAllowOverlap(true)
        iconIgnorePlacement(true)
    }

    /**
     * Drawing order, bottom to top: lines, then everything that sits on them, so a focused route
     * never covers a station or stop icon.
     */
    val layers: List<Layer> = listOf(
        railCasing, railLines,
        focusCasing, focusRoute, focusArrows,
        rideCasing, ride, walk,
        stopDots, terminals, terminalLabels,
        bikeStations, bikeGlyphs, ticketPoints,
        railStations, railStationLabels, busStopIcons,
        vehicleBodies, vehicleArrows,
    )

    init {
        focus(lineId = null, dims = false)
        retrace(false)
        select(null)
    }

    /**
     * [lineId] is the line drawn by the focus layers. Leaving its network copy out keeps a slightly
     * different shape from showing through as a second, offset line. [dims] fades the rest back.
     */
    fun focus(lineId: String?, dims: Boolean) {
        railCasing.filter(differs("id", lineId.orEmpty()))
        railLines.filter(differs("id", lineId.orEmpty()))
        railLines.lineOpacity(if (dims) 0.35 else 1.0)
    }

    /**
     * A route that comes back along its own street keeps to the right of travel, so the two passes
     * sit side by side like the real buses do. Others stay on the center line.
     */
    fun retrace(on: Boolean) {
        val k = if (on) 1.0 else 0.0
        val offset = byZoom(11.0 to 0.0, 13.0 to 3.2 * k, 16.0 to 5.5 * k)
        focusCasing.lineOffset(offset)
        focusRoute.lineOffset(offset)
        // Icon offsets scale with the icon, so these are the line's offsets over its size.
        focusArrows.iconOffset(
            Expression.interpolate {
                linear()
                zoom()
                stop(12.5) { literal(listOf(0.0, 2.4 * k / 0.65)) }
                stop(16.0) { literal(listOf(0.0, 5.5 * k)) }
            },
        )
    }

    /** Hides the icon of the station or stop whose marker is drawn over the map. */
    fun select(id: String?) {
        for (layer in listOf(railStations, railStationLabels, busStopIcons)) layer.filter(differs("id", id.orEmpty()))
    }

    fun labels(dark: Boolean) {
        for (layer in listOf<SymbolLayer>(terminalLabels, railStationLabels)) {
            layer.textColor(if (dark) Color.WHITE else Color.rgb(26, 26, 26))
            layer.textHaloColor(if (dark) Color.argb(204, 0, 0, 0) else Color.WHITE)
        }
    }

    fun showBikes(on: Boolean) {
        bikeStations.show(on)
        bikeGlyphs.show(on)
    }

    fun showTickets(on: Boolean) = ticketPoints.show(on)

    fun showBusStops(on: Boolean) = busStopIcons.show(on)

    private companion object {
        fun source(id: String): GeoJsonSource = geoJsonSource(id) { featureCollection(FeatureCollection.fromFeatures(emptyList())) }

        fun differs(property: String, value: String): Expression = Expression.neq { get(property); literal(value) }

        val isRide: Expression = Expression.eq { get("kind"); literal("ride") }
        val isTerminal: Expression = Expression.eq { get("terminal"); literal(true) }

        /** Icons hide each other below [zoom] and all show from there on. */
        fun overlapFrom(zoom: Double): Expression = Expression.step {
            zoom()
            literal(false)
            stop(zoom) { literal(true) }
        }

        fun ifGps(yes: Expression.ExpressionBuilder.() -> Unit, no: Expression.ExpressionBuilder.() -> Unit): Expression =
            Expression.switchCase {
                get("gps")
                yes()
                no()
            }

        /**
         * Lines on shared track run side by side: the backend gives each piece its lane (`offset`, in
         * line widths), and this spaces the lanes a little wider than the lines at every zoom.
         */
        val laneOffset: Expression = Expression.interpolate {
            linear()
            zoom()
            for ((zoom, width) in listOf(10.0 to 1.5, 14.0 to 4.3, 17.0 to 8.4)) {
                stop(zoom) {
                    product {
                        coalesce { get("offset"); literal(0.0) }
                        literal(width)
                    }
                }
            }
        }
    }
}
