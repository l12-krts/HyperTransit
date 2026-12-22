package gr.hypertransit.app.ui.station

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Arrival
import gr.hypertransit.app.core.Format
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.Card
import gr.hypertransit.app.ui.components.CardNote
import gr.hypertransit.app.ui.components.CardRow
import gr.hypertransit.app.ui.components.DepartureCountdown
import gr.hypertransit.app.ui.components.LineBadge
import gr.hypertransit.app.ui.components.Loading
import gr.hypertransit.app.ui.components.Section
import gr.hypertransit.app.ui.components.VehicleKindDot
import gr.hypertransit.app.ui.components.VehicleKindLegend
import gr.hypertransit.app.ui.components.rememberNow
import gr.hypertransit.app.ui.components.tint
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.weight

/** The next departures of one line in one direction. */
data class DepartureGroup(val line: String, val headsign: String, val times: List<Arrival>) {
    companion object {
        /** What leaves in the next 90 minutes, soonest first. */
        fun of(arrivals: List<Arrival>, now: Double): List<DepartureGroup> = arrivals
            .filter { it.at > now - 30 && it.at < now + 90 * 60 }
            .sortedBy { it.at }
            .groupBy { it.line to (it.headsign ?: "") }
            .map { (key, times) -> DepartureGroup(key.first, key.second, times) }
    }
}

/** Live departures grouped by line and direction; null while loading. */
@Composable
fun DeparturesBoard(arrivals: List<Arrival>?) {
    val model = LocalModel.current
    val context = LocalContext.current
    val now = rememberNow()
    val groups = remember(arrivals, now) { DepartureGroup.of(arrivals.orEmpty(), now) }
    Section(stringResource(R.string.departures), { VehicleKindLegend() }) {
        Card {
            when {
                arrivals == null -> Loading()
                groups.isEmpty() -> CardNote(stringResource(R.string.no_departures_in_the_next_90_min))
                else -> for (g in groups) {
                    val line = model.catalog.line(g.line)
                    val tint = line?.tint ?: HT.colors.accent
                    CardRow(line?.let { { model.openLine(it) } }) {
                        if (line != null) LineBadge(line)
                        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                            Text(
                                g.headsign.ifEmpty { line?.displayName(prefersGreek) ?: g.line.substringAfter(':') }, color = HT.colors.primary,
                                style = HT.type.subheadline.weight(FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (g.times.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (a in g.times.drop(1).take(2)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                                        VehicleKindDot(a.isLive, tint, 6.dp)
                                        Text(Format.time(context, a.at), color = HT.colors.secondary, style = HT.type.caption, maxLines = 1)
                                    }
                                }
                            }
                        }
                        val first = g.times.first()
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            VehicleKindDot(first.isLive, tint, 8.dp)
                            DepartureCountdown(first.at, first.isLive)
                        }
                    }
                }
            }
        }
    }
}
