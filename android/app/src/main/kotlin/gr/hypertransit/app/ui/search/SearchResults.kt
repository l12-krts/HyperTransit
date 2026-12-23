package gr.hypertransit.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Stop
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.GROUP_SPACING
import gr.hypertransit.app.ui.components.Group
import gr.hypertransit.app.ui.components.GroupRow
import gr.hypertransit.app.ui.components.LineBadge
import gr.hypertransit.app.ui.components.Loading
import gr.hypertransit.app.ui.components.RowText
import gr.hypertransit.app.ui.components.Unavailable
import gr.hypertransit.app.ui.components.bottomSpace
import gr.hypertransit.app.ui.components.rememberPlaceSearch
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon

/** Lines, stations and stops are matched on the phone; places come from the backend. */
@Composable
fun SearchResults(query: String, onDone: () -> Unit) {
    val model = LocalModel.current
    val catalog = model.catalog
    val here = model.location.coordinate
    val found = remember(query, here, catalog.lines, catalog.stops) { catalog.search(query, here) }
    val search = rememberPlaceSearch(query)
    val scroll = rememberScrollState()
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(scroll.isScrollInProgress) { if (scroll.isScrollInProgress) keyboard?.hide() }

    @Composable
    fun Result(open: () -> Unit, content: @Composable RowScope.() -> Unit) = GroupRow({
        open()
        onDone()
    }, vertical = 9.dp, content)

    @Composable
    fun StopText(stop: Stop) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stop.displayName(prefersGreek), color = HT.colors.primary, style = HT.type.body)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (id in stop.lines.take(6)) catalog.line(id)?.let { LineBadge(it, compact = true) }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = bottomSpace()),
        Arrangement.spacedBy(GROUP_SPACING),
    ) {
        if (query.isEmpty()) Group { GroupRow { Text(stringResource(R.string.type_a_station_line_number_or_place), color = HT.colors.secondary, style = HT.type.body) } }
        if (found.lines.isNotEmpty()) Group(stringResource(R.string.lines), separatorInset = TEXT_INSET) {
            for (line in found.lines) Result({ model.openLine(line) }) {
                LineBadge(line)
                RowText(line.displayName(prefersGreek))
            }
        }
        if (found.stations.isNotEmpty()) Group(stringResource(R.string.stations), separatorInset = TEXT_INSET) {
            for (s in found.stations) Result({ model.openStop(s) }) {
                Box(Modifier.size(34.dp).background(HT.colors.accent, RoundedCornerShape(9.dp)), Alignment.Center) {
                    SymIcon(Sym.of(s.modes.firstOrNull { it.isRail }), size = 22.dp, tint = HT.colors.onAccent)
                }
                StopText(s)
            }
        }
        if (search.places.isNotEmpty() || search.loading) Group(stringResource(R.string.places), separatorInset = TEXT_INSET) {
            for (p in search.places) Result({ model.openPlace(p) }) {
                SymIcon(Sym.PlaceFill, Modifier.width(34.dp), 26.dp, HT.colors.red)
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = HT.colors.primary, style = HT.type.body)
                    val where = listOfNotNull(p.street, p.area).joinToString(" · ")
                    if (where.isNotEmpty()) Text(where, color = HT.colors.secondary, style = HT.type.caption)
                }
            }
            if (search.places.isEmpty()) Loading()
        }
        if (found.stops.isNotEmpty()) Group(stringResource(R.string.bus_stops), separatorInset = TEXT_INSET) {
            for (s in found.stops) Result({ model.openStop(s) }) {
                SymIcon(Sym.Bus, Modifier.width(34.dp), 22.dp, HT.colors.accent)
                StopText(s)
            }
        }
        if (query.isNotEmpty() && found.isEmpty && search.places.isEmpty() && !search.loading) {
            Unavailable(Sym.Search, stringResource(R.string.no_results_for, query))
        }
    }
}

/** Icon or badge, gap, then text. */
private val TEXT_INSET: Dp = 62.dp
