package gr.hypertransit.app.map

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.MapInitOptions
import com.mapbox.maps.MapView
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.plugin.ConsolidatedAttributionCollapsedStyle
import com.mapbox.maps.plugin.ConsolidatedAttributionIntroExpansion
import com.mapbox.maps.plugin.ConsolidatedAttributionMaterial
import com.mapbox.maps.plugin.Plugin
import com.mapbox.maps.plugin.consolidatedattribution.consolidatedAttribution
import com.mapbox.maps.plugin.scalebar.scalebar

/** A map without a style yet ([MapStyle] loads it), with the ornaments both maps share. */
@OptIn(MapboxExperimental::class)
internal fun mapView(context: Context, camera: CameraOptions, attributionGravity: Int, textureView: Boolean = false): MapView {
    val plugins = MapInitOptions.defaultPluginList + Plugin.Mapbox(Plugin.MAPBOX_CONSOLIDATED_ATTRIBUTION_PLUGIN_ID)
    return MapView(context, MapInitOptions(context, plugins = plugins, cameraOptions = camera, textureView = textureView, styleUri = null)).apply {
        scalebar.enabled = false
        // One small translucent pill instead of the separate logo and (i) button; full credits
        // also live in the ⋯ menu.
        consolidatedAttribution.updateSettings {
            enabled = true
            position = Gravity.BOTTOM or attributionGravity
            introExpansion = ConsolidatedAttributionIntroExpansion.ONCE
            collapsedStyle = ConsolidatedAttributionCollapsedStyle.ICON_AND_WORDMARK
            material = ConsolidatedAttributionMaterial.TRANSLUCENT
        }
    }
}

/** For a map that leaves the screen while its activity lives on; otherwise the SDK follows the activity itself. */
@SuppressLint("Lifecycle")
internal fun MapView.close() {
    onStop()
    onDestroy()
}
