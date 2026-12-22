package gr.hypertransit.app.map

import android.content.Context
import android.view.Gravity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import com.mapbox.bindgen.Value
import com.mapbox.maps.ClickInteraction
import com.mapbox.maps.InteractionContext
import com.mapbox.maps.LongClickInteraction
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.plugin.PuckBearing
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.consolidatedattribution.consolidatedAttribution
import com.mapbox.maps.plugin.locationcomponent.createDefault2DPuck
import com.mapbox.maps.plugin.locationcomponent.location
import gr.hypertransit.app.AppModel
import gr.hypertransit.app.Detent
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.MapLight
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.core.nowSeconds
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.LocalReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The main map: Mapbox Standard (Mapbox POIs off), the rail network always on, bus stops from z15,
 * the focused line/stop/trip, and smoothly animated live vehicles. It reads everything it draws
 * from [LocalModel]. Port of ios Map/TransitMapView.swift.
 */
@Composable
fun TransitMap(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val model = LocalModel.current
    val reduceMotion = LocalReduceMotion.current
    val map = remember { MainMap(context, model, reduceMotion) }
    val stations = remember(model.catalog.network) { MapFeatures.byMember(model.catalog.network) }
    val selected = MapFeatures.selected(model.focusStop, stations, prefersGreek)
    val pin = model.droppedPin?.coordinate ?: model.focusPlace?.coordinate
    val description = stringResource(R.string.map)

    var height by remember { mutableIntStateOf(0) }
    AndroidView(
        factory = { map.view.apply { contentDescription = description } },
        modifier = modifier.onSizeChanged { height = it.height },
        onRelease = { it.close() },
    )
    LifecycleStartEffect(map) { onStopOrDispose { map.camera.save() } }

    // The map's surface is black until its style is there: the color of its land covers that.
    var drawn by remember(map) { mutableStateOf(false) }
    if (!drawn) {
        DisposableEffect(map) {
            val frames = map.view.mapboxMap.subscribeRenderFrameFinished { if (map.style.loaded) drawn = true }
            onDispose { frames.cancel() }
        }
    }
    AnimatedVisibility(!drawn, modifier, enter = EnterTransition.None, exit = fadeOut(tween(300))) {
        Box(Modifier.fillMaxSize().background(if (HT.colors.isDark) Color(0xFF2B2F43) else Color(0xFFF4F0EF)))
    }

    MapOrnaments(map, height)
    MapOptions(map)
    MapData(map)
    LaunchedEffect(selected?.id) { map.layers.select(selected?.id) }

    LaunchedEffect(model.cameraRequest) { map.camera.request(model.cameraRequest) }
    LaunchedEffect(model.focusRoute?.id) { map.camera.route(model.focusRoute) }
    LaunchedEffect(model.focusItinerary) { map.camera.itinerary(model.focusItinerary) }
    LaunchedEffect(model.recenterToken) { map.camera.recenter(model.recenterToken) }

    // The selected station or stop, grown with its name beside it (its map icon is hidden).
    if (selected != null) key(selected.id) { SelectedStopMarker(map.view, selected) }
    // A dropped pin or a place from search.
    if (pin != null) key(pin) { DroppedPinMarker(map.view, pin) }
}

/** The map view with its layers, camera and gestures. */
private class MainMap(context: Context, private val model: AppModel, reduceMotion: Boolean) {
    val view = mapView(context, MapCamera.opening, Gravity.START)
    val layers = MapLayers()
    val style = MapStyle(view.mapboxMap, MapIcons.styleImages(context), layers.sources, layers.layers)
    val camera: MapCamera
    val puck = PuckFeed()

    init {
        val inertia = CameraInertia(view, reduceMotion)
        inertia.attach()
        view.location.setLocationProvider(puck)
        view.location.updateSettings {
            enabled = true
            showAccuracyRing = true
            puckBearing = PuckBearing.HEADING
        }
        camera = MapCamera(view, inertia, context.resources.displayMetrics.density.toDouble())
        camera.start()
        style.load()
        addTaps()
    }

    /** The topmost thing under the finger answers; a tap on nothing puts the vehicle card away. */
    @OptIn(MapboxExperimental::class)
    private fun addTaps() {
        val map = view.mapboxMap
        map.addInteraction(
            ClickInteraction {
                model.selectedVehicle = null
                false
            },
        )
        for (layer in listOf("rail-stations", "rail-station-labels", "bus-stops", "focus-stops")) {
            map.addInteraction(ClickInteraction.layer(layer) { feature, _ -> tapStop(feature.properties.optString("id")) })
        }
        map.addInteraction(ClickInteraction.layer("vehicle-body") { feature, _ -> tapVehicle(feature.properties.optString("id")) })
        map.addInteraction(
            ClickInteraction.layer("bike-stations") { _, _ ->
                Haptics.tap()
                true
            },
        )
        map.addInteraction(LongClickInteraction { dropPin(it) })
    }

    private fun tapStop(id: String): Boolean {
        model.openStop(model.catalog.stop(id) ?: return false)
        return true
    }

    private fun tapVehicle(id: String): Boolean {
        val vehicle = model.vehicles.vehicles.firstOrNull { it.id == id } ?: return false
        Haptics.select()
        model.selectedVehicle = vehicle
        return true
    }

    private fun dropPin(at: InteractionContext): Boolean {
        // A tilted map shows sky at the top; there is no ground under it to pin.
        if (!at.coordinateInfo.isOnSurface) return false
        Haptics.rigid()
        model.dropPin(at.coordinateInfo.coordinate.latLon)
        camera.reveal(at.screenCoordinate)
        return true
    }
}

/** Compass, Mapbox credit and camera all make room for the system bars and the sheet. */
@OptIn(MapboxExperimental::class)
@Composable
private fun MapOrnaments(map: MainMap, height: Int) {
    val density = LocalDensity.current
    val detent = LocalModel.current.detent
    val top = WindowInsets.systemBars.getTop(density)
    val bottom = WindowInsets.systemBars.getBottom(density)

    LaunchedEffect(top, density) {
        map.view.compass.updateSettings {
            marginTop = with(density) { top + 70.dp.toPx() }
            marginRight = with(density) { 18.dp.toPx() }
        }
    }
    LaunchedEffect(height, detent, bottom, density) {
        if (height == 0) return@LaunchedEffect
        val sheet = sheetInset(detent, height.toDouble(), bottom.toDouble(), density.density.toDouble())
        map.camera.sheet(sheet)
        // The credit must stay visible, so it rides up on the sheet.
        map.view.consolidatedAttribution.updateSettings {
            marginLeft = with(density) { 16.dp.toPx() }
            marginBottom = with(density) {
                if (detent == Detent.COLLAPSED) bottom + 84.dp.toPx() else sheet.toFloat() + 12.dp.toPx()
            }
        }
    }
}

/** Light, labels, 3D and the switchable layers. */
@Composable
private fun MapOptions(map: MainMap) {
    val model = LocalModel.current
    val settings = model.settings
    val dark = HT.colors.isDark

    // The sun moves: look again every few minutes.
    var now by remember { mutableDoubleStateOf(nowSeconds()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(300_000)
            now = nowSeconds()
        }
    }
    // Dark mode always shows the night map.
    val light = if (settings.mapLight == MapLight.AUTO && dark) {
        MapLight.NIGHT
    } else {
        settings.mapLight.resolved(now, model.location.coordinate ?: ATHENS)
    }
    LaunchedEffect(light, settings.show3D) { map.style.configure(standardConfig(light, settings.show3D)) }
    LaunchedEffect(dark) { map.layers.labels(dark) }
    LaunchedEffect(settings.showBusStops) { map.layers.showBusStops(settings.showBusStops) }
}

private fun standardConfig(light: MapLight, show3D: Boolean): Map<String, Value> = mapOf(
    "lightPreset" to Value.valueOf(light.key),
    "showPointOfInterestLabels" to Value.valueOf(false), // places come from OSM via search
    "showTransitLabels" to Value.valueOf(false), // our own network layers
    "showPlaceLabels" to Value.valueOf(true),
    "showRoadLabels" to Value.valueOf(true),
    "showPedestrianRoads" to Value.valueOf(true),
    "show3dObjects" to Value.valueOf(show3D),
    "show3dBuildings" to Value.valueOf(show3D),
    "show3dFacades" to Value.valueOf(show3D),
    "show3dLandmarks" to Value.valueOf(show3D),
    "show3dTrees" to Value.valueOf(show3D),
    "showHdRoads" to Value.valueOf(true), // detailed lanes and street markings
    "showIndoor" to Value.valueOf(show3D),
    "showIndoorLabels" to Value.valueOf(show3D),
    "showLandmarkIconLabels" to Value.valueOf(false),
    "showLandmarkIcons" to Value.valueOf(false),
)

/** Keeps every source filled with what the model holds. */
@Composable
private fun MapData(map: MainMap) {
    val model = LocalModel.current
    val layers = map.layers
    val catalog = model.catalog
    val settings = model.settings

    LaunchedEffect(catalog.network) {
        val network = catalog.network
        val (lines, stations) = withContext(Dispatchers.Default) { MapFeatures.networkLines(network) to MapFeatures.stations(network) }
        android.util.Log.i(TAG, "trace network ${lines.features()?.size} lines ${stations.features()?.size} stations")
        layers.networkLines.featureCollection(lines)
        layers.networkStations.featureCollection(stations)
    }
    LaunchedEffect(catalog.stops) {
        val stops = catalog.stops
        layers.busStops.featureCollection(withContext(Dispatchers.Default) { MapFeatures.busStops(stops) })
    }

    val line = model.focusLine
    val route = model.focusRoute
    val itinerary = model.focusItinerary
    LaunchedEffect(line, route) {
        layers.retrace(route?.retraces == true)
        layers.focusLine.featureCollection(MapFeatures.focusLine(line, route))
        layers.focusStops.featureCollection(MapFeatures.focusStops(line, route, prefersGreek))
    }
    LaunchedEffect(itinerary) { layers.itinerary.featureCollection(MapFeatures.itinerary(itinerary)) }
    LaunchedEffect(line?.line?.id, itinerary != null) { layers.focus(line?.line?.id, dims = line != null || itinerary != null) }

    LaunchedEffect(settings.showBikes) {
        layers.showBikes(settings.showBikes)
        if (!settings.showBikes) return@LaunchedEffect
        attempt { model.api.bikes() }?.let { layers.bikes.featureCollection(MapFeatures.bikes(it)) }
    }
    LaunchedEffect(settings.showTickets, catalog.network) {
        layers.showTickets(settings.showTickets)
        if (!settings.showTickets) return@LaunchedEffect
        val list = attempt { model.api.pointsOfService() } ?: return@LaunchedEffect
        val stations = catalog.network.stations
        layers.tickets.featureCollection(withContext(Dispatchers.Default) { MapFeatures.tickets(list, stations) })
    }

    LaunchedEffect(Unit) {
        model.vehicles.frame.collect {
            val shown = model.vehicles.rendered.filter { model.isShown(it.vehicle) }
            layers.vehicles.featureCollection(MapFeatures.vehicles(shown, catalog.linesById))
        }
    }

    // The rider. Without a compass the dot has no direction cone to show.
    LaunchedEffect(Unit) {
        snapshotFlow { model.location.heading != null }.collect { hasHeading ->
            map.view.location.updateSettings {
                locationPuck = createDefault2DPuck(withBearing = hasHeading)
                puckBearingEnabled = hasHeading
            }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { Triple(model.location.coordinate, model.location.accuracy, model.location.heading) }
            .collect { (at, accuracy, heading) -> map.puck.update(at, accuracy, heading) }
    }
}
