package gr.hypertransit.app.map

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mapbox.bindgen.Value
import com.mapbox.geojson.Point
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.dsl.cameraOptions
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.layers.Layer
import com.mapbox.maps.extension.style.layers.generated.circleLayer
import com.mapbox.maps.extension.style.layers.generated.fillLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.generated.symbolLayer
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.plugin.consolidatedattribution.consolidatedAttribution
import gr.hypertransit.app.core.IndoorMap

/**
 * The map part of the indoor page: one [level] of a station (null shows every level) from OSM, with
 * platforms, corridors, exits, lifts, escalators and ticket machines. Port of the map in
 * ios UI/Station/IndoorMapView.swift.
 */
@SuppressLint("ClickableViewAccessibility")
@OptIn(MapboxExperimental::class)
@Composable
fun IndoorMapCanvas(map: IndoorMap, level: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val source = remember { geoJsonSource("indoor") { featureCollection(MapFeatures.empty) } }
    val view = remember {
        val camera = cameraOptions { center(Point.fromLngLat(map.station.lon, map.station.lat)).zoom(17.6).bearing(0.0).pitch(0.0) }
        // It moves and is clipped with the sheet, which only a texture can do. The credit sits at the
        // right because the page puts its legend at the left.
        mapView(context, camera, Gravity.END, textureView = true).apply {
            MapStyle(mapboxMap, emptyList(), listOf(source), indoorLayers()).apply {
                configure(indoorConfig)
                load()
            }
            // Panning the map must not drag the sheet.
            setOnTouchListener { v, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                false
            }
        }
    }
    AndroidView(factory = { view }, modifier = modifier, onRelease = { it.close() })

    LaunchedEffect(map, level) { source.featureCollection(MapFeatures.indoor(map, level)) }
    val bottom = WindowInsets.navigationBars.getBottom(density)
    LaunchedEffect(bottom, density) {
        view.consolidatedAttribution.updateSettings {
            marginRight = with(density) { 12.dp.toPx() }
            marginBottom = with(density) { bottom + 12.dp.toPx() }
        }
    }
}

private val indoorConfig = mapOf(
    "lightPreset" to Value.valueOf("day"),
    "showPointOfInterestLabels" to Value.valueOf(false),
    "showTransitLabels" to Value.valueOf(true),
    "show3dObjects" to Value.valueOf(false),
)

private fun indoorLayers(): List<Layer> {
    fun only(geometry: String) = Expression.eq { geometryType(); literal(geometry) }

    /** A color per kind of feature, the last one for everything else. */
    fun byKind(vararg colors: Pair<String, String>, other: String) = Expression.match {
        get("kind")
        colors.forEach { (kind, color) -> literal(kind); literal(color) }
        literal(other)
    }

    return listOf(
        fillLayer("indoor-areas", "indoor") {
            filter(only("Polygon"))
            fillColor(byKind("platform" to "#5AC8FA", "corridor" to "#D1D1D6", "room" to "#E5E5EA", other = "#F2F2F7"))
            fillOpacity(0.85)
            fillOutlineColor("#8E8E93")
        },
        lineLayer("indoor-lines", "indoor") {
            filter(only("LineString"))
            lineColor(byKind("platform" to "#007AFF", "stairs" to "#8E8E93", "escalator" to "#34C759", other = "#AEAEB2"))
            lineWidth(Expression.match { get("kind"); literal("platform"); literal(6.0); literal(3.0) })
            lineCap(LineCap.ROUND)
        },
        circleLayer("indoor-points", "indoor") {
            filter(only("Point"))
            circleRadius(7.0)
            circleColor(
                byKind(
                    "entrance" to "#34C759", "elevator" to "#007AFF", "ticket" to "#FF9500",
                    "validator" to "#FF9500", "toilets" to "#AF52DE", other = "#8E8E93",
                ),
            )
            circleStrokeColor(Color.WHITE)
            circleStrokeWidth(2.0)
            circleEmissiveStrength(1.0)
        },
        symbolLayer("indoor-labels", "indoor") {
            minZoom(17.0)
            textField(Expression.coalesce { get("name"); get("ref"); literal("") })
            textSize(11.0)
            textOffset(listOf(0.0, 1.2))
            textHaloColor(Color.WHITE)
            textHaloWidth(1.2)
        },
    )
}
