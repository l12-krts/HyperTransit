package gr.hypertransit.app.ui.place

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Format
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.Card
import gr.hypertransit.app.ui.components.CardRow
import gr.hypertransit.app.ui.components.LineBadges
import gr.hypertransit.app.ui.components.Section
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon

/** The closest stops to a coordinate. */
@Composable
fun NearestStops(at: LatLon) {
    val model = LocalModel.current
    val near = remember(at, model.catalog.stops) { model.catalog.nearbyStops(at, 400.0, 4) }
    if (near.isEmpty()) return
    Section(stringResource(R.string.nearest_stops)) {
        Card {
            for ((stop, distance) in near) CardRow({ model.openStop(stop) }) {
                SymIcon(if (stop.isStation) Sym.Metro else Sym.Bus, Modifier.width(28.dp), 22.dp, HT.colors.secondary)
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    Text(stop.displayName(prefersGreek), color = HT.colors.primary, style = HT.type.subheadline)
                    LineBadges(stop.lines.take(8))
                }
                Text(Format.distance(distance), color = HT.colors.secondary, style = HT.type.caption, maxLines = 1)
            }
        }
    }
}
