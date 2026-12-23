package gr.hypertransit.app.ui.place

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.PlanEndpoint
import gr.hypertransit.app.R
import gr.hypertransit.app.Route
import gr.hypertransit.app.core.Place
import gr.hypertransit.app.core.PlaceDetails
import gr.hypertransit.app.core.SavedPlace
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.ui.components.CapsuleButton
import gr.hypertransit.app.ui.components.Card
import gr.hypertransit.app.ui.components.CardRow
import gr.hypertransit.app.ui.components.DirectionsButton
import gr.hypertransit.app.ui.components.HTMenu
import gr.hypertransit.app.ui.components.InfoTip
import gr.hypertransit.app.ui.components.MenuItem
import gr.hypertransit.app.ui.components.RowText
import gr.hypertransit.app.ui.components.ScrollPage
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.components.openLink
import gr.hypertransit.app.ui.sheet.PageEffect
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.bold

/** A place from search: street, directions, and OpenStreetMap details and photos when it has them. */
@Composable
fun PlacePage(place: Place) {
    val model = LocalModel.current
    var details by remember { mutableStateOf<PlaceDetails?>(null) }
    PageEffect(place.id) { if (details == null) details = attempt { model.api.placeDetails(place.osmType, place.osmId) } }

    SheetPage(place.name) {
        ScrollPage(18.dp) {
            Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(4.dp)) {
                Text(place.name, color = HT.colors.primary, style = HT.type.title2.bold)
                val where = listOfNotNull(place.street, place.area).joinToString(" · ")
                if (where.isNotEmpty()) Text(where, color = HT.colors.secondary, style = HT.type.subheadline)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                DirectionsButton(Modifier.weight(1f)) { model.open(Route.Plan(PlanEndpoint(place.name, place.lat, place.lon))) }
                SaveMenu(place)
            }
            Photos(details?.images.orEmpty().filter { it.startsWith("http") })
            details?.tags?.let { Details(it) }
            NearestStops(place.coordinate)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.osm_contributors), color = HT.colors.tertiary, style = HT.type.caption2)
                InfoTip(stringResource(R.string.details_come_from_openstreetmap))
            }
        }
    }
}

@Composable
private fun SaveMenu(place: Place) {
    val model = LocalModel.current
    var open by remember { mutableStateOf(false) }
    fun save(kind: SavedPlace.Kind) {
        open = false
        model.savePlace(kind, place.name, place.street, place.coordinate)
    }
    Box {
        CapsuleButton({ open = true }, Modifier.width(68.dp)) { SymIcon(Sym.Add, size = 22.dp, label = stringResource(R.string.save)) }
        HTMenu(open, { open = false }) {
            MenuItem(stringResource(R.string.set_as_home), Sym.Home) { save(SavedPlace.Kind.HOME) }
            MenuItem(stringResource(R.string.set_as_work), Sym.Work) { save(SavedPlace.Kind.WORK) }
            MenuItem(stringResource(R.string.add_to_favorites), Sym.Star) { save(SavedPlace.Kind.FAVORITE) }
        }
    }
}

@Composable
private fun Photos(images: List<String>) {
    if (images.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for (url in images) {
            AsyncImage(url, null, Modifier.size(240.dp, 160.dp).clip(RoundedCornerShape(20.dp)).background(HT.colors.control), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun Details(t: PlaceDetails.Tags) {
    val context = LocalContext.current
    if (listOf(t.openingHours, t.phone, t.website, t.wheelchair, t.cuisine).any { it != null }) Card {
        t.openingHours?.let { DetailRow(Sym.Clock, it) }
        t.phone?.let { phone -> DetailRow(Sym.Phone, phone) { context.openLink("tel:" + phone.filterNot(Char::isWhitespace)) } }
        // The address comes from OpenStreetMap, where anyone can write: only web pages are opened.
        t.website?.takeIf { it.startsWith("http://") || it.startsWith("https://") }?.let { url -> DetailRow(Sym.Web, url.toUri().host ?: url) { context.openLink(url) } }
        t.wheelchair?.let {
            DetailRow(
                Sym.Wheelchair,
                stringResource(
                    when (it) {
                        "yes" -> R.string.wheelchair_accessible
                        "limited" -> R.string.limited_access
                        else -> R.string.not_accessible
                    },
                ),
            )
        }
        t.cuisine?.let { c -> DetailRow(Sym.Restaurant, c.replace('_', ' ').split(";").joinToString(", ") { it.trim().replaceFirstChar(Char::titlecase) }) }
    }
    t.description?.let { Text(it, color = HT.colors.secondary, style = HT.type.subheadline) }
}

@Composable
private fun DetailRow(@DrawableRes sym: Int, text: String, onClick: (() -> Unit)? = null) {
    CardRow(onClick) {
        SymIcon(sym, Modifier.width(28.dp), 22.dp, HT.colors.accent)
        RowText(text, HT.type.subheadline, if (onClick == null) HT.colors.primary else HT.colors.accent, maxLines = 6)
    }
}
