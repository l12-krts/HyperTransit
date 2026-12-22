package gr.hypertransit.app.ui.panel

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.Detent
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.PlanEndpoint
import gr.hypertransit.app.R
import gr.hypertransit.app.Route
import gr.hypertransit.app.core.Arrival
import gr.hypertransit.app.core.Favorite
import gr.hypertransit.app.core.Format
import gr.hypertransit.app.core.Geo
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.HistoryEntry
import gr.hypertransit.app.core.Place
import gr.hypertransit.app.core.SavedPlace
import gr.hypertransit.app.core.Stop
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.Avatar
import gr.hypertransit.app.ui.components.Card
import gr.hypertransit.app.ui.components.CardNote
import gr.hypertransit.app.ui.components.CardRow
import gr.hypertransit.app.ui.components.DepartureCountdown
import gr.hypertransit.app.ui.components.FixedTextScale
import gr.hypertransit.app.ui.components.LineBadge
import gr.hypertransit.app.ui.components.Loading
import gr.hypertransit.app.ui.components.RowText
import gr.hypertransit.app.ui.components.ScrollPage
import gr.hypertransit.app.ui.components.SearchField
import gr.hypertransit.app.ui.components.Section
import gr.hypertransit.app.ui.components.TextAction
import gr.hypertransit.app.ui.components.pressable
import gr.hypertransit.app.ui.search.SearchResults
import gr.hypertransit.app.ui.sheet.LocalPageActive
import gr.hypertransit.app.ui.sheet.PageEffect
import gr.hypertransit.app.ui.sheet.SheetBody
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.semibold
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Sheet root: search and avatar on top; under them the panel, or the results while searching. */
@Composable
fun PanelView() {
    val model = LocalModel.current
    val focus = LocalFocusManager.current
    val query = model.searchText.text.toString()
    var focused by remember { mutableStateOf(false) }

    fun endSearch() {
        model.searchText.clearText()
        focus.clearFocus()
    }

    LaunchedEffect(focused) { if (focused) model.moveSheet(Detent.LARGE) }
    // The keyboard goes with the field: swiped down, or covered by a page opened from the map.
    val active = LocalPageActive.current
    LaunchedEffect(active, model.detent) { if (!active || model.detent == Detent.COLLAPSED) focus.clearFocus() }
    val searching = focused || query.isNotEmpty()
    BackHandler(active && searching) {
        endSearch()
        model.moveSheet(Detent.COLLAPSED)
    }

    Column(Modifier.fillMaxSize()) {
        FixedTextScale {
            Row(Modifier.fillMaxWidth().padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchField(
                    model.searchText, stringResource(R.string.search_stations_lines_places),
                    Modifier.weight(1f).onFocusChanged { focused = it.hasFocus },
                )
                AnimatedVisibility(
                    focused, enter = expandHorizontally(Motion.snappy()) + fadeIn(Motion.snappy()), exit = shrinkHorizontally(Motion.snappy()) + fadeOut(Motion.snappy()),
                ) {
                    TextAction(stringResource(R.string.cancel), Modifier.padding(start = 6.dp)) {
                        endSearch()
                        model.moveSheet(Detent.COLLAPSED)
                    }
                }
                AnimatedVisibility(
                    !focused, enter = expandHorizontally(Motion.snappy()) + fadeIn(Motion.snappy()), exit = shrinkHorizontally(Motion.snappy()) + fadeOut(Motion.snappy()),
                ) {
                    val account = stringResource(R.string.account)
                    Box(Modifier.padding(start = 10.dp).pressable(CircleShape, 0.95f) { model.open(Route.Profile) }.semantics { contentDescription = account }) {
                        Avatar(model.user)
                    }
                }
            }
        }
        SheetBody(Modifier.fillMaxSize().imePadding()) {
            AnimatedContent(searching, transitionSpec = { fadeIn(Motion.smooth(0.25)) togetherWith fadeOut(Motion.smooth(0.25)) }, label = "panel") { results ->
                if (results) SearchResults(query, ::endSearch) else {
                    ScrollPage(22.dp) {
                        NearbyDepartures()
                        Favorites()
                        Recents()
                        Alerts()
                    }
                }
            }
        }
    }
}

private data class Board(val stop: Stop, val arrivals: List<Arrival>)

@Composable
private fun NearbyDepartures() {
    val model = LocalModel.current
    var boards by remember { mutableStateOf(emptyList<Board>()) }
    var loading by remember { mutableStateOf(true) }
    val here = model.location.coordinate
    // Asks again only after about 100 m.
    val spot = here?.let { Triple((it.lat * 1000).roundToInt(), (it.lon * 1000).roundToInt(), model.catalog.stops.size) }
    PageEffect(spot) {
        val at = model.location.coordinate
        // Still downloading the stops: nothing can be said about them yet.
        if (at != null && model.catalog.stops.isEmpty()) return@PageEffect
        if (at != null) {
            // One board per name: both sides of a street share it.
            val picks = model.catalog.nearbyStops(at, 600.0, 12).map { it.first }.distinctBy { it.name }.take(3)
            boards = coroutineScope { picks.map { async { Board(it, attempt { model.api.stop(it.id) }?.arrivals.orEmpty().filter { a -> !a.isNameless }) } }.awaitAll() }
        }
        loading = false
    }

    Section(stringResource(R.string.nearby)) {
        Card {
            when {
                loading && boards.isEmpty() -> Loading()
                boards.isEmpty() -> CardNote(stringResource(R.string.no_stops_within_walking_distance))
                else -> boards.forEachIndexed { i, board ->
                    if (i > 0) HorizontalDivider(Modifier.padding(start = 12.dp), 0.6.dp, HT.colors.separator)
                    CardRow({ model.openStop(board.stop) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                SymIcon(if (board.stop.isStation) Sym.of(board.stop.modes.firstOrNull()) else Sym.Bus, size = 20.dp, tint = HT.colors.secondary)
                                RowText(board.stop.displayName(prefersGreek), HT.type.subheadline.semibold)
                                if (here != null) {
                                    Text(Format.distance(Geo.distance(here, board.stop.coordinate)), color = HT.colors.secondary, style = HT.type.caption, maxLines = 1)
                                }
                            }
                            if (board.arrivals.isNotEmpty()) {
                                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                                    for (a in board.arrivals.take(4)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            model.catalog.line(a.line)?.let { LineBadge(it, compact = true) }
                                            DepartureCountdown(a.at, a.isLive)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Favorites() {
    val model = LocalModel.current

    fun plan(p: SavedPlace) = model.open(Route.Plan(PlanEndpoint(p.name, p.lat, p.lon)))

    @Composable
    fun PlaceChip(kind: SavedPlace.Kind, sym: Int, title: String) {
        val saved = model.savedPlaces.firstOrNull { it.kind == kind }
        Chip(sym, title, dimmed = saved == null) { if (saved != null) plan(saved) else model.open(Route.Profile) }
    }

    Section(stringResource(R.string.favorites)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 2.dp), Arrangement.spacedBy(10.dp)) {
            PlaceChip(SavedPlace.Kind.HOME, Sym.HomeFill, stringResource(R.string.home))
            PlaceChip(SavedPlace.Kind.WORK, Sym.WorkFill, stringResource(R.string.work))
            for (p in model.savedPlaces) if (p.kind == SavedPlace.Kind.FAVORITE) Chip(Sym.StarFill, p.name) { plan(p) }
        }
        val lines = model.favorites.filter { it.kind == Favorite.Kind.LINE }.mapNotNull { model.catalog.line(it.ref) }
        val stops = model.favorites.filter { it.kind == Favorite.Kind.STOP }.mapNotNull { model.catalog.stop(it.ref) }
        if (lines.isNotEmpty() || stops.isNotEmpty()) Card {
            for (line in lines) CardRow({ model.openLine(line) }) {
                LineBadge(line)
                RowText(line.displayName(prefersGreek))
                Chevron()
            }
            for (stop in stops) CardRow({ model.openStop(stop) }) {
                SymIcon(if (stop.isStation) Sym.Metro else Sym.Bus, Modifier.width(34.dp), 22.dp, HT.colors.secondary)
                RowText(stop.displayName(prefersGreek))
                Chevron()
            }
        }
    }
}

@Composable
private fun Chevron() = SymIcon(Sym.ChevronRight, size = 18.dp, tint = HT.colors.tertiary)

@Composable
private fun Chip(sym: Int, title: String, dimmed: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .pressable(CircleShape, 1.03f, HT.colors.control) {
                Haptics.tap()
                onClick()
            }
            .heightIn(min = 40.dp)
            .padding(horizontal = 14.dp)
            .alpha(if (dimmed) 0.55f else 1f),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        SymIcon(sym, size = 19.dp)
        Text(title, color = HT.colors.primary, style = HT.type.subheadline.semibold, maxLines = 1)
    }
}

@Composable
private fun Recents() {
    val model = LocalModel.current
    if (model.history.isEmpty()) return

    fun open(h: HistoryEntry) {
        val p = h.payload
        val stop = p.stopId?.let(model.catalog::stop)
        val line = p.lineId?.let(model.catalog::line)
        when {
            stop != null -> model.openStop(stop)
            line != null -> model.openLine(line)
            p.lat == null || p.lon == null -> Unit
            p.osmType != null && p.osmId != null ->
                model.openPlace(Place("osm:${p.osmType}:${p.osmId}", p.title, p.subtitle, lat = p.lat, lon = p.lon, osmType = p.osmType, osmId = p.osmId))
            else -> model.open(Route.Plan(PlanEndpoint(p.title, p.lat, p.lon)))
        }
    }

    Section(stringResource(R.string.recents), { TextAction(stringResource(R.string.clear)) { model.clearHistory() } }) {
        Card {
            for (h in model.history.take(6)) CardRow({ open(h) }) {
                val sym = when {
                    h.kind == HistoryEntry.Kind.TRIP -> Sym.DirectionsOutline
                    h.payload.lineId != null -> Sym.Lines
                    h.payload.stopId != null -> Sym.PlaceCircle
                    else -> Sym.History
                }
                SymIcon(sym, Modifier.width(34.dp), 22.dp, HT.colors.secondary)
                Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
                    Text(h.payload.title, color = HT.colors.primary, style = HT.type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    h.payload.subtitle?.let { Text(it, color = HT.colors.secondary, style = HT.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

@Composable
private fun Alerts() {
    val model = LocalModel.current
    if (model.alerts.isEmpty()) return
    Section(stringResource(R.string.alerts), { TextAction(stringResource(R.string.see_all)) { model.open(Route.Alerts) } }) {
        Card {
            for (a in model.alerts.take(2)) CardRow({ model.open(Route.Alerts) }) {
                SymIcon(Sym.WarningFill, Modifier.width(34.dp), 22.dp, HT.colors.orange)
                RowText(a.title, HT.type.subheadline, maxLines = 2)
            }
        }
    }
}
