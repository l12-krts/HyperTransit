package gr.hypertransit.app.ui.station

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.PlanEndpoint
import gr.hypertransit.app.R
import gr.hypertransit.app.Route
import gr.hypertransit.app.core.BikeStation
import gr.hypertransit.app.core.Favorite
import gr.hypertransit.app.core.Geo
import gr.hypertransit.app.core.IndoorMap
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.PointOfService
import gr.hypertransit.app.core.Stop
import gr.hypertransit.app.core.StopDetail
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.ButtonLabel
import gr.hypertransit.app.ui.components.CapsuleButton
import gr.hypertransit.app.ui.components.Card
import gr.hypertransit.app.ui.components.CardRow
import gr.hypertransit.app.ui.components.DirectionsButton
import gr.hypertransit.app.ui.components.FavoriteButton
import gr.hypertransit.app.ui.components.LineBadges
import gr.hypertransit.app.ui.components.ScrollPage
import gr.hypertransit.app.ui.components.Section
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.sheet.PageEffect
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.bold
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Rail station: live board, exits and accessibility, connections, facilities, indoor map. */
@Composable
fun StationPage(stopId: String) {
    val model = LocalModel.current
    val catalog = model.catalog
    var detail by remember { mutableStateOf<StopDetail?>(null) }
    var indoor by remember { mutableStateOf<IndoorMap?>(null) }
    var points by remember { mutableStateOf(emptyList<PointOfService>()) }
    var bikes by remember { mutableStateOf(emptyList<BikeStation>()) }

    // Co-located stations of other operators (Larissis metro + the "Αθήνα" train station).
    val siblings = remember(stopId, catalog.stops) {
        catalog.stop(stopId)?.let { s -> catalog.nearbyStops(s.coordinate, 180.0, 10).map { it.first }.filter { it.isStation && it.id != stopId } }.orEmpty()
    }
    PageEffect(siblings.map { it.id }) {
        while (true) {
            val boards = coroutineScope { (listOf(stopId) + siblings.map { it.id }).map { id -> async { attempt { model.api.stop(id) } } }.awaitAll() }
            detail = StopDetail(boards.first()?.stop ?: catalog.stop(stopId), boards.flatMap { it?.arrivals.orEmpty() }.sortedBy { it.at })
            delay(20_000)
        }
    }
    PageEffect(stopId) {
        if (indoor == null) launch { indoor = attempt { model.api.indoor(stopId) } }
        if (points.isEmpty()) launch { points = attempt { model.api.pointsOfService() }.orEmpty() }
        launch { attempt { model.api.bikes() }?.let { bikes = it } }
    }

    val stop = detail?.stop ?: catalog.stop(stopId)
    val name = stop?.displayName(prefersGreek) ?: ""

    SheetPage(name, { FavoriteButton(model.isFavorite(Favorite.Kind.STOP, stopId)) { model.toggleFavorite(Favorite.Kind.STOP, stopId) } }) {
        ScrollPage(22.dp) {
            Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
                LineBadges((stop?.lines.orEmpty() + siblings.flatMap { it.lines }).distinct(), compact = false)
                Text(name, color = HT.colors.primary, style = HT.type.largeTitle.bold)
                (if (prefersGreek) stop?.nameEn else stop?.name)?.takeIf { it != name }?.let {
                    Text(it, color = HT.colors.secondary, style = HT.type.title3)
                }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    DirectionsButton(Modifier.weight(1f)) { if (stop != null) model.open(Route.Plan(PlanEndpoint(name, stop.lat, stop.lon))) }
                    CapsuleButton({ model.open(Route.Indoor(stopId)) }, Modifier.weight(1f)) {
                        ButtonLabel(Sym.Indoor, stringResource(R.string.indoor), HT.colors.accent)
                    }
                }
            }
            DeparturesBoard(detail?.arrivals)
            if (stop != null) {
                fun count(kind: String) = indoor?.features?.count { it.properties.kind == kind } ?: 0
                Exits(indoor, points.filter { it.kind == PointOfService.Kind.ELEVATOR && it.distanceTo(stop) < 400 }, count("elevator"), count("escalator"))
                Connections(stop)
                Facilities(
                    count("ticket"), count("toilets"),
                    points.filter { it.kind != PointOfService.Kind.ELEVATOR && it.distanceTo(stop) < 300 }.sortedBy { it.distanceTo(stop) }.take(2),
                    bikes.filter { Geo.distance(stop.coordinate, LatLon(it.lat, it.lon)) < 400 }.take(2),
                )
            }
        }
    }
}

private fun PointOfService.distanceTo(stop: Stop) = Geo.distance(stop.coordinate, LatLon(lat, lon))

@Composable
private fun Exits(indoor: IndoorMap?, nearbyLifts: List<PointOfService>, lifts: Int, escalators: Int) {
    val exits = indoor?.features?.filter { it.properties.kind == "entrance" }.orEmpty()
    val allLifts = lifts + nearbyLifts.size
    if (exits.isEmpty() && allLifts == 0) return
    Section(stringResource(R.string.exits_accessibility)) {
        Card {
            for (e in exits.take(8)) {
                InfoRow(Sym.Door, e.properties.name ?: e.properties.ref?.let { stringResource(R.string.exit_named, it) } ?: stringResource(R.string.exit))
            }
            if (allLifts > 0) InfoRow(Sym.Wheelchair, pluralStringResource(R.plurals.lifts_count, allLifts, allLifts), nearbyLifts.firstOrNull()?.note)
            if (escalators > 0) InfoRow(Sym.Escalator, pluralStringResource(R.plurals.escalators_count, escalators, escalators))
        }
    }
}

/** Stops around the corner with lines this station does not have. */
@Composable
private fun Connections(stop: Stop) {
    val model = LocalModel.current
    val catalog = model.catalog
    val connections = remember(stop, catalog.stops, catalog.linesById) {
        catalog.nearbyStops(stop.coordinate, 250.0, 20).map { it.first }
            .filter { it.id != stop.id }
            .map { s -> s to s.lines.filter { it !in stop.lines && catalog.line(it) != null } }
            .filter { it.second.isNotEmpty() }
    }
    if (connections.isEmpty()) return
    Section(stringResource(R.string.connections)) {
        Card {
            for ((s, lines) in connections.take(6)) CardRow({ model.openStop(s) }) {
                SymIcon(if (s.isStation) Sym.Metro else Sym.Bus, Modifier.width(30.dp), 22.dp, HT.colors.secondary)
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Text(s.displayName(prefersGreek), color = HT.colors.primary, style = HT.type.subheadline)
                    LineBadges(lines.take(10))
                }
            }
        }
    }
}

@Composable
private fun Facilities(machines: Int, toilets: Int, sales: List<PointOfService>, bikes: List<BikeStation>) {
    if (machines + toilets == 0 && sales.isEmpty() && bikes.isEmpty()) return
    Section(stringResource(R.string.facilities)) {
        Card {
            if (machines > 0) InfoRow(Sym.Ticket, pluralStringResource(R.plurals.ticket_machines_count, machines, machines))
            if (toilets > 0) InfoRow(Sym.Toilet, stringResource(R.string.toilets))
            for (p in sales) InfoRow(if (p.kind == PointOfService.Kind.CARD) Sym.Card else Sym.Store, p.name, p.note)
            for (b in bikes) InfoRow(Sym.Bicycle, b.name, stringResource(R.string.bikes_docks, b.bikes, b.docks))
        }
    }
}

@Composable
private fun InfoRow(@DrawableRes sym: Int, title: String, detail: String? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        SymIcon(sym, Modifier.width(30.dp), 22.dp, HT.colors.accent)
        Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
            Text(title, color = HT.colors.primary, style = HT.type.subheadline)
            if (detail != null) Text(detail, color = HT.colors.secondary, style = HT.type.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
