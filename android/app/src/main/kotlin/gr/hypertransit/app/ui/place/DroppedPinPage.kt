package gr.hypertransit.app.ui.place

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.PlanEndpoint
import gr.hypertransit.app.R
import gr.hypertransit.app.Route
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.NearestAddress
import gr.hypertransit.app.core.SavedPlace
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.ButtonLabel
import gr.hypertransit.app.ui.components.CapsuleButton
import gr.hypertransit.app.ui.components.DirectionsButton
import gr.hypertransit.app.ui.components.ScrollPage
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.components.sym
import gr.hypertransit.app.ui.sheet.PageEffect
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.bold
import java.util.Locale

/** A long-pressed spot: its closest street number, directions, and saving it as a favorite, Home or Work. */
@Composable
fun DroppedPinPage(pin: PlanEndpoint) {
    val model = LocalModel.current
    var address by remember { mutableStateOf<NearestAddress?>(null) }
    var loading by remember { mutableStateOf(true) }
    PageEffect(pin) {
        if (address == null) address = attempt { model.api.nearestAddress(pin.coordinate, prefersGreek) }
        loading = false
    }
    /** What the spot is called once saved or used in directions. */
    val name = address?.street ?: pin.name
    val favorite = model.favoritePlace(pin.coordinate)
    fun save(kind: SavedPlace.Kind) = model.savePlace(kind, name, address?.area, pin.coordinate)

    SheetPage(stringResource(R.string.dropped_pin)) {
        ScrollPage(18.dp) {
            Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.dropped_pin), color = HT.colors.primary, style = HT.type.title2.bold)
                if (loading) {
                    Box(Modifier.padding(vertical = 3.dp).size(190.dp, 14.dp).background(HT.colors.controlPressed, RoundedCornerShape(5.dp)))
                } else SelectionContainer {
                    val spot = address?.street ?: String.format(Locale.ROOT, "%.5f, %.5f", pin.lat, pin.lon)
                    Text(listOfNotNull(spot, address?.area).joinToString(" · "), color = HT.colors.secondary, style = HT.type.subheadline)
                }
            }
            // Saving stores the street name with the place, so those buttons wait until it is known.
            // Directions only need the spot itself.
            Column {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    DirectionsButton(Modifier.weight(1f)) { model.open(Route.Plan(PlanEndpoint(name, pin.lat, pin.lon))) }
                    CapsuleButton(
                        {
                            if (favorite != null) {
                                Haptics.soft()
                                model.deletePlace(favorite)
                            } else {
                                save(SavedPlace.Kind.FAVORITE)
                            }
                        },
                        Modifier.width(68.dp), enabled = !loading,
                    ) {
                        SymIcon(
                            if (favorite == null) Sym.Star else Sym.StarFill, size = 22.dp, tint = if (favorite == null) HT.colors.primary else HT.colors.yellow,
                            label = stringResource(if (favorite == null) R.string.add_to_favorites else R.string.remove_from_favorites),
                        )
                    }
                }
                val unset = listOf(SavedPlace.Kind.HOME, SavedPlace.Kind.WORK).filter { kind -> model.savedPlaces.none { it.kind == kind } }
                AnimatedVisibility(unset.isNotEmpty(), enter = expandVertically(Motion.snappy()) + fadeIn(), exit = shrinkVertically(Motion.snappy()) + fadeOut()) {
                    Row(Modifier.padding(top = 10.dp).fillMaxWidth().animateContentSize(Motion.snappy()), Arrangement.spacedBy(10.dp)) {
                        for (kind in listOf(SavedPlace.Kind.HOME, SavedPlace.Kind.WORK)) {
                            AnimatedVisibility(
                                kind in unset, Modifier.weight(1f, fill = kind in unset),
                                enter = scaleIn(Motion.snappy(), 0.9f) + fadeIn(), exit = scaleOut(Motion.snappy(), 0.9f) + fadeOut(),
                            ) {
                                CapsuleButton({ save(kind) }, Modifier.fillMaxWidth(), enabled = !loading, minHeight = 54.dp) {
                                    ButtonLabel(kind.sym, stringResource(if (kind == SavedPlace.Kind.HOME) R.string.set_as_home else R.string.set_as_work))
                                }
                            }
                        }
                    }
                }
            }
            NearestStops(pin.coordinate)
            if (address != null) Text(stringResource(R.string.osm_contributors), color = HT.colors.tertiary, style = HT.type.caption2)
        }
    }
}
