package gr.hypertransit.app.ui.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.BuildConfig
import gr.hypertransit.app.R
import gr.hypertransit.app.ui.components.Group
import gr.hypertransit.app.ui.components.GroupRow
import gr.hypertransit.app.ui.components.GroupedPage
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.components.VehicleKindLegend
import gr.hypertransit.app.ui.components.Wordmark
import gr.hypertransit.app.ui.components.openLink
import gr.hypertransit.app.ui.theme.HT

private class Source(val name: String, @StringRes val what: Int, val url: String)

private val SOURCES = listOf(
    Source("OASA Telematics", R.string.src_oasa, "https://telematics.oasa.gr"),
    Source("staseis-rt", R.string.src_staseis, "https://angelospk.github.io/staseis-rt/"),
    Source("railway.gov.gr", R.string.src_railway, "https://railway.gov.gr"),
    Source("MOTIS", R.string.src_motis, "https://github.com/motis-project/motis"),
    Source("OpenStreetMap", R.string.src_osm, "https://www.openstreetmap.org/copyright"),
    Source("Nominatim", R.string.src_nominatim, "https://nominatim.org"),
    Source("nextbike", R.string.src_nextbike, "https://www.nextbike.net"),
    Source("Growthfund Open Data", R.string.src_growthfund, "https://catalog.growthfund.gr"),
    Source("Mapbox", R.string.src_mapbox, "https://www.mapbox.com/about/maps/"),
)

/** Version, what the vehicle dots mean, and where the data comes from. */
@Composable
fun AboutView() {
    val context = LocalContext.current
    SheetPage(stringResource(R.string.about)) {
        GroupedPage {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                Wordmark(28.dp)
                Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), color = HT.colors.secondary, style = HT.type.caption)
            }
            Group(stringResource(R.string.vehicles)) { GroupRow { VehicleKindLegend() } }
            Group(stringResource(R.string.data)) {
                for (src in SOURCES) GroupRow({ context.openLink(src.url) }, vertical = 9.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(src.name, color = HT.colors.primary, style = HT.type.body)
                        Text(stringResource(src.what), color = HT.colors.secondary, style = HT.type.caption)
                    }
                }
            }
        }
    }
}
