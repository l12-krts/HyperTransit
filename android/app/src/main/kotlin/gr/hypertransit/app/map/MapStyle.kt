package gr.hypertransit.app.map

import android.util.Log
import com.mapbox.bindgen.Value
import com.mapbox.maps.MapboxMap
import com.mapbox.maps.Style
import com.mapbox.maps.StyleDataLoadedType
import com.mapbox.maps.extension.style.StyleContract
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.layers.Layer
import com.mapbox.maps.extension.style.layers.properties.generated.Visibility
import com.mapbox.maps.extension.style.sources.Source

internal const val TAG = "HyperTransit"

/** `interpolate(linear, zoom)` between (zoom, value) stops. */
internal fun byZoom(vararg stops: Pair<Double, Double>): Expression = Expression.interpolate {
    linear()
    zoom()
    stops.forEach { (zoom, value) -> stop(zoom, value) }
}

internal fun Layer.show(on: Boolean) {
    visibility(if (on) Visibility.VISIBLE else Visibility.NONE)
}

/**
 * Mapbox Standard with this app's own sources and layers on top.
 *
 * The source and layer objects outlive any one style: they remember what was set on them, so state
 * can be changed before the style is there, and [load] puts everything back whenever a style loads.
 * One layer Mapbox refuses is logged and left out instead of taking the app down.
 */
internal class MapStyle(
    private val map: MapboxMap,
    private val images: List<StyleContract.StyleImageExtension>,
    private val sources: List<Source>,
    private val layers: List<Layer>,
) {
    /** Options of the Standard style (its `basemap` import). */
    private var config: Map<String, Value> = emptyMap()
    private var applied: Map<String, Value> = emptyMap()
    private var hasImages = false
    private var hasLayers = false
    var loaded = false
        private set

    fun load() {
        map.subscribeMapLoadingError { e ->
            // A failed request is reported with its address, which carries the access token.
            val message = e.message.replace(Regex("access_token=[^&\\s\"]+"), "access_token=…")
            Log.e(TAG, "Mapbox ${e.type} error: $message (source ${e.sourceId}, tile ${e.tileId})")
        }
        map.subscribeStyleDataLoaded { e ->
            when (e.type) {
                StyleDataLoadedType.STYLE -> {
                    applied = emptyMap()
                    hasImages = false
                    hasLayers = false
                    loaded = false
                    // Before the first frame, so the map never shows with its own shops and stations.
                    applyConfig()
                }
                StyleDataLoadedType.SPRITE -> addImages()
                StyleDataLoadedType.SOURCES -> addLayers()
            }
        }
        map.subscribeStyleLoaded {
            loaded = true
            addImages()
            addLayers()
            applyConfig()
            Log.i(TAG, "Map style loaded")
        }
        // TEMPORARY: tracing
        map.subscribeSourceDataLoaded { e -> if (e.sourceId.startsWith("network") || e.sourceId == "bus-stops") Log.i(TAG, "trace source ${e.sourceId} ${e.type} loaded=${e.loaded}") }
        map.subscribeMapIdle { Log.i(TAG, "trace idle zoom=${map.cameraState.zoom} layer=${map.styleLayerExists("rail-lines")}") }
        map.subscribeMapLoaded { Log.i(TAG, "trace map loaded") }
        map.loadStyle(Style.STANDARD)
    }

    fun configure(new: Map<String, Value>) {
        config = new
        if (loaded) applyConfig()
    }

    private fun applyConfig() {
        for ((key, value) in config) {
            if (applied[key] == value) continue
            val error = map.setStyleImportConfigProperty("basemap", key, value).error
            // Whatever is refused while the style is still loading is tried again once it has.
            if (error == null) applied = applied + (key to value) else if (loaded) Log.e(TAG, "Map option $key: $error")
        }
    }

    private fun addImages() {
        if (hasImages) return
        hasImages = true
        images.forEach { attempt("image") { it.bindTo(map) } }
    }

    private fun addLayers() {
        if (hasLayers) return
        hasLayers = true
        sources.forEach { attempt("source ${it.sourceId}") { it.bindTo(map) } }
        layers.forEach { attempt("layer ${it.layerId}") { it.bindTo(map) } }
    }

    private fun attempt(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: RuntimeException) {
            Log.e(TAG, "Map $what: ${e.message}")
        }
    }
}
