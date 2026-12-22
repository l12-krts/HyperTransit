package gr.hypertransit.app.ui.station

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.PlanEndpoint
import gr.hypertransit.app.R
import gr.hypertransit.app.Route
import gr.hypertransit.app.core.Favorite
import gr.hypertransit.app.core.StopDetail
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.CapsuleButton
import gr.hypertransit.app.ui.components.FavoriteButton
import gr.hypertransit.app.ui.components.ScrollPage
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.sheet.PageEffect
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.bold
import kotlinx.coroutines.delay

/** Bus stop: compact board and directions. */
@Composable
fun StopPage(stopId: String) {
    val model = LocalModel.current
    var detail by remember { mutableStateOf<StopDetail?>(null) }
    PageEffect(stopId) {
        while (true) {
            attempt { model.api.stop(stopId) }?.let { detail = it }
            delay(20_000)
        }
    }
    val stop = detail?.stop ?: model.catalog.stop(stopId)
    val name = stop?.displayName(prefersGreek) ?: ""

    SheetPage(name, { FavoriteButton(model.isFavorite(Favorite.Kind.STOP, stopId)) { model.toggleFavorite(Favorite.Kind.STOP, stopId) } }) {
        ScrollPage(18.dp) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Text(name, color = HT.colors.primary, style = HT.type.title2.bold)
                    stop?.code?.let { Text(stringResource(R.string.stop_code, it), color = HT.colors.secondary, style = HT.type.subheadline) }
                }
                CapsuleButton({ if (stop != null) model.open(Route.Plan(PlanEndpoint(name, stop.lat, stop.lon))) }, color = HT.colors.accent, minHeight = 54.dp) {
                    SymIcon(Sym.Directions, Modifier.padding(horizontal = 8.dp), 24.dp, HT.colors.onAccent, stringResource(R.string.directions))
                }
            }
            DeparturesBoard(detail?.arrivals)
        }
    }
}
