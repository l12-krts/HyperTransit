package gr.hypertransit.app.ui.trip

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.PlanEndpoint
import gr.hypertransit.app.R
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.FixedTextScale
import gr.hypertransit.app.ui.components.Group
import gr.hypertransit.app.ui.components.GroupLabel
import gr.hypertransit.app.ui.components.LABEL_INSET
import gr.hypertransit.app.ui.components.SearchField
import gr.hypertransit.app.ui.components.TextAction
import gr.hypertransit.app.ui.components.bottomSpace
import gr.hypertransit.app.ui.components.rememberPlaceSearch
import gr.hypertransit.app.ui.components.sym
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym

/** Picks an endpoint: my location, a saved place, or a search result. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EndpointPicker(onDismiss: () -> Unit, onPick: (PlanEndpoint) -> Unit) {
    val model = LocalModel.current
    val here = model.location.coordinate
    val text = rememberTextFieldState()
    val query = text.text.toString()
    val search = rememberPlaceSearch(query)

    ModalBottomSheet(onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)), containerColor = HT.colors.background) {
        Column(Modifier.fillMaxSize()) {
            FixedTextScale {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(44.dp), Alignment.Center) {
                    Text(stringResource(R.string.choose), Modifier.semantics { heading() }, HT.colors.primary, style = HT.type.headline)
                    TextAction(stringResource(R.string.cancel), Modifier.align(Alignment.CenterStart), onClick = onDismiss)
                }
                SearchField(text, stringResource(R.string.search), Modifier.fillMaxWidth().padding(16.dp, 8.dp), 44.dp)
            }
            Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = bottomSpace())) {
                Group(background = HT.colors.card, separatorInset = LABEL_INSET) {
                    @Composable
                    fun Choice(@DrawableRes sym: Int, name: String, subtitle: String?, lat: Double, lon: Double) =
                        GroupLabel(sym, name, subtitle, HT.colors.primary, onClick = { onPick(PlanEndpoint(name, lat, lon)) })

                    if (query.isEmpty()) {
                        if (here != null) Choice(Sym.Location, stringResource(R.string.my_location), null, here.lat, here.lon)
                        for (p in model.savedPlaces) Choice(p.kind.sym, p.name, null, p.lat, p.lon)
                    } else {
                        val found = remember(query, model.catalog.stops) { model.catalog.search(query, here) }
                        for (s in found.stations + found.stops.take(5)) Choice(if (s.isStation) Sym.Metro else Sym.Bus, s.displayName(prefersGreek), null, s.lat, s.lon)
                        for (p in search.places) Choice(Sym.PlaceCircle, p.name, p.street, p.lat, p.lon)
                    }
                }
            }
        }
    }
}
