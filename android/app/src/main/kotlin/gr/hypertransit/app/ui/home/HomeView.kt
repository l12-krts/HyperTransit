package gr.hypertransit.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.offset
import gr.hypertransit.app.Detent
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.Route
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.Vehicle
import gr.hypertransit.app.ui.LocalMapViews
import gr.hypertransit.app.ui.components.CircleButton
import gr.hypertransit.app.ui.components.Push
import gr.hypertransit.app.ui.components.Wordmark
import gr.hypertransit.app.ui.components.floating
import gr.hypertransit.app.ui.lines.LineDetailView
import gr.hypertransit.app.ui.lines.LinesWindow
import gr.hypertransit.app.ui.panel.PanelView
import gr.hypertransit.app.ui.place.DroppedPinPage
import gr.hypertransit.app.ui.place.PlacePage
import gr.hypertransit.app.ui.profile.AboutView
import gr.hypertransit.app.ui.profile.AlertsView
import gr.hypertransit.app.ui.profile.ProfileView
import gr.hypertransit.app.ui.profile.WhitelistView
import gr.hypertransit.app.ui.sheet.BottomSheet
import gr.hypertransit.app.ui.sheet.PageStack
import gr.hypertransit.app.ui.sheet.SheetMetrics
import gr.hypertransit.app.ui.sheet.SheetState
import gr.hypertransit.app.ui.station.IndoorPage
import gr.hypertransit.app.ui.station.StationPage
import gr.hypertransit.app.ui.station.StopPage
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.trip.ItineraryPage
import gr.hypertransit.app.ui.trip.TripPlannerPage
import kotlin.math.max
import kotlin.math.min

/** The map with its floating controls, the bottom sheet, and the Lines window over both. */
@Composable
fun HomeView() {
    val model = LocalModel.current
    val askLocation = rememberLocationRequest { model.location.start() }
    LaunchedEffect(Unit) { askLocation() }
    var linesButton by remember { mutableStateOf(Rect.Zero) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val metrics = SheetMetrics(
            constraints.maxWidth, constraints.maxHeight, density.density,
            max(WindowInsets.statusBars.getTop(density), WindowInsets.displayCutout.getTop(density)).toFloat(),
            // Zero with gesture navigation.
            WindowInsets.tappableElement.getBottom(density).toFloat(),
        )
        val scope = rememberCoroutineScope()
        val sheet = remember { SheetState(scope, metrics, model.detent, model::moveSheet) }
        SideEffect { sheet.resize(metrics) }

        LaunchedEffect(sheet) {
            var first = true
            snapshotFlow { model.detent }.collect {
                if (sheet.target != it) sheet.animateTo(it)
                if (!first) Haptics.select()
                first = false
            }
        }

        LocalMapViews.current.main(Modifier.fillMaxSize())
        TopBar { linesButton = it }

        val card = model.selectedVehicle
        AnimatedVisibility(
            card == null, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = with(density) { metrics.collapsed.toDp() } + 32.dp),
            enter = scaleIn(Motion.snappy()) + fadeIn(Motion.snappy()), exit = scaleOut(Motion.snappy()) + fadeOut(Motion.snappy()),
        ) {
            CircleButton(Sym.Location, stringResource(R.string.my_location), size = 44.dp, floating = true) {
                askLocation()
                model.recenter()
            }
        }
        VehicleCardLayer(card, sheet, Modifier.align(Alignment.BottomCenter))

        // Leaves the app from the pill; a page is popped by the stack below, which comes later and so goes first.
        BackHandler(model.detent != Detent.COLLAPSED) { model.moveSheet(Detent.COLLAPSED) }
        BottomSheet(sheet, model::moveSheet) {
            PageStack(model.path, model::back) { route -> if (route == null) PanelView() else Page(route) }
        }
        LinesWindow(model.linesOpen, linesButton) { model.linesOpen = false }
    }
}

/** Floats over the sheet while that is low, so a vehicle tapped next to an open page still shows its card. */
@Composable
private fun VehicleCardLayer(vehicle: Vehicle?, sheet: SheetState, modifier: Modifier) {
    // The card keeps its vehicle while it leaves.
    var last by remember { mutableStateOf(vehicle) }
    if (vehicle != null) last = vehicle
    val model = LocalModel.current
    AnimatedVisibility(
        vehicle != null,
        modifier.offset { IntOffset(0, -min(sheet.extent, sheet.metrics.medium).toInt() - 28.dp.roundToPx()) },
        enter = slideInVertically(Motion.snappy()) { it } + fadeIn(Motion.snappy()),
        exit = slideOutVertically(Motion.snappy()) { it } + fadeOut(Motion.snappy()),
    ) {
        last?.let { VehicleCard(it) { model.selectedVehicle = null } }
    }
}

@Composable
private fun Page(route: Route) {
    when (route) {
        is Route.Line -> LineDetailView(route.id)
        is Route.Station -> StationPage(route.id)
        is Route.Stop -> StopPage(route.id)
        is Route.PlacePage -> PlacePage(route.place)
        is Route.Pin -> DroppedPinPage(route.pin)
        is Route.Plan -> TripPlannerPage(route.to)
        is Route.Trip -> ItineraryPage(route.itinerary, route.destination)
        is Route.Indoor -> IndoorPage(route.stopId)
        Route.Alerts -> AlertsView()
        Route.Profile -> ProfileView()
        Route.Whitelist -> WhitelistView()
        Route.About -> AboutView()
    }
}

/** `(Lines)   HyperTransit   (⋯)`; [onLinesButton] reports where the Lines window grows from. */
@Composable
private fun TopBar(onLinesButton: (Rect) -> Unit) {
    val model = LocalModel.current
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).union(WindowInsets.navigationBars).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(start = 16.dp, top = 4.dp, end = 16.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        CircleButton(
            Sym.Lines, stringResource(R.string.all_lines), Modifier.onGloballyPositioned { onLinesButton(it.boundsInRoot()) }, floating = true,
        ) { model.linesOpen = true }
        Push()
        Box(Modifier.floating(CircleShape).height(44.dp).padding(horizontal = 18.dp), Alignment.Center) { Wordmark(19.dp) }
        Push()
        MoreMenu()
    }
}
