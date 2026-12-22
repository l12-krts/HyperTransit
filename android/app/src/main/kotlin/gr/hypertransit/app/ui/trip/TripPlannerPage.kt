package gr.hypertransit.app.ui.trip

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.Detent
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.PlanEndpoint
import gr.hypertransit.app.R
import gr.hypertransit.app.Route
import gr.hypertransit.app.core.Format
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.HistoryPayload
import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.PlanResult
import gr.hypertransit.app.core.nowSeconds
import gr.hypertransit.app.core.userMessage
import gr.hypertransit.app.ui.components.CircleButton
import gr.hypertransit.app.ui.components.Group
import gr.hypertransit.app.ui.components.GroupRow
import gr.hypertransit.app.ui.components.GroupedPage
import gr.hypertransit.app.ui.components.HTSwitch
import gr.hypertransit.app.ui.components.InfoTip
import gr.hypertransit.app.ui.components.Loading
import gr.hypertransit.app.ui.components.Push
import gr.hypertransit.app.ui.components.RowText
import gr.hypertransit.app.ui.components.Segmented
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.components.TipLabel
import gr.hypertransit.app.ui.components.VehicleKindDot
import gr.hypertransit.app.ui.components.title
import gr.hypertransit.app.ui.sheet.PageEffect
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.monospacedDigit
import gr.hypertransit.app.ui.theme.semibold
import kotlinx.coroutines.CancellationException

private enum class Field { FROM, TO }

/** From and to, leave now or at a time, modes, bikes; routes from the backend's planner. */
@Composable
fun TripPlannerPage(destination: PlanEndpoint?) {
    val model = LocalModel.current
    val context = LocalContext.current
    val myLocation = stringResource(R.string.my_location)
    val waiting = stringResource(R.string.waiting_for_your_location)
    var form by remember { mutableStateOf(PlanForm(to = destination)) }
    var result by remember { mutableStateOf<PlanResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<Field?>(null) }
    var planned by remember { mutableStateOf<Pair<PlanForm, Double>?>(null) }
    val here = model.location.coordinate?.let { PlanEndpoint(myLocation, it.lat, it.lon) }

    // Also runs when the first location fix arrives, if the trip starts there.
    PageEffect(form to (form.from == null && here == null)) {
        val to = form.to ?: return@PageEffect
        val from = form.from ?: here
        if (from == null) {
            error = waiting
            return@PageEffect
        }
        // Back from a route: the list and its scroll position are still good.
        if (planned?.first == form && nowSeconds() - planned!!.second < 60) return@PageEffect
        loading = true
        error = null
        try {
            result = model.api.plan(from.coordinate, to.coordinate, form.query)
            planned = form to nowSeconds()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.userMessage(context)
        } finally {
            loading = false
        }
    }

    SheetPage(stringResource(R.string.directions)) {
        GroupedPage {
            Box(contentAlignment = Alignment.CenterEnd) {
                Group(separatorInset = 48.dp) {
                    EndpointRow(Sym.Dot, HT.colors.accent, stringResource(R.string.from), form.from?.name ?: myLocation) { picking = Field.FROM }
                    EndpointRow(Sym.PlaceCircle, HT.colors.red, stringResource(R.string.to), form.to?.name ?: stringResource(R.string.choose_destination)) { picking = Field.TO }
                }
                CircleButton(Sym.Swap, stringResource(R.string.swap), Modifier.padding(end = 8.dp), 48.dp) { form = form.swapped(here) }
            }
            Group {
                GroupRow {
                    Segmented(listOf(stringResource(R.string.leave_now), stringResource(R.string.schedule)), if (form.at == null) 0 else 1) {
                        form = form.copy(at = if (it == 0) null else form.at ?: nowSeconds())
                    }
                }
                form.at?.let { at ->
                    GroupRow {
                        Segmented(listOf(stringResource(R.string.depart_at), stringResource(R.string.arrive_by)), if (form.options.arriveBy) 1 else 0) {
                            form = form.copy(options = form.options.copy(arriveBy = it == 1))
                        }
                    }
                    GroupRow(vertical = 8.dp) {
                        RowText(stringResource(R.string.time))
                        DateTimeChips(at) { form = form.copy(at = it) }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                    for (m in PlanForm.MODES) ModeChip(Sym.of(m), stringResource(m.title), form.uses(m)) {
                        Haptics.select()
                        form = form.toggling(m)
                    }
                }
                GroupRow(vertical = 6.dp) {
                    SymIcon(Sym.Bicycle, size = 22.dp, tint = HT.colors.accent)
                    TipLabel(stringResource(R.string.nextbike_legs), stringResource(R.string.ride_shared_bikes_to_or_from_stops))
                    HTSwitch(form.options.bike, stringResource(R.string.nextbike_legs)) { form = form.copy(options = form.options.copy(bike = it)) }
                }
            }
            val message = error
            val found = result
            when {
                loading -> Group { Loading() }
                message != null -> Group { GroupRow { Text(message, color = HT.colors.secondary, style = HT.type.body) } }
                found != null -> Group(
                    stringResource(R.string.routes),
                    { if (found.planner != "motis") InfoTip(stringResource(R.string.backup_planner_filters_may_not_apply)) },
                ) {
                    if (found.itineraries.isEmpty()) GroupRow { Text(stringResource(R.string.no_routes_found), color = HT.colors.secondary, style = HT.type.body) }
                    for (it in found.itineraries) GroupRow({
                        val name = form.to?.name ?: ""
                        model.recordTrip(HistoryPayload(name, form.from?.name, lat = form.to?.lat, lon = form.to?.lon))
                        model.open(Route.Trip(it, name), Detent.MEDIUM)
                    }) { ItinerarySummary(it) }
                }
            }
        }
    }

    picking?.let { field ->
        EndpointPicker({ picking = null }) {
            form = if (field == Field.FROM) form.copy(from = it) else form.copy(to = it)
            picking = null
        }
    }
}

@Composable
private fun EndpointRow(@DrawableRes sym: Int, tint: Color, label: String, value: String, onClick: () -> Unit) {
    GroupRow(onClick, vertical = 8.dp) {
        SymIcon(sym, size = 20.dp, tint = tint)
        Column(Modifier.weight(1f).padding(end = 48.dp), Arrangement.spacedBy(1.dp)) {
            Text(label, color = HT.colors.secondary, style = HT.type.caption)
            Row { RowText(value) }
        }
    }
}

@Composable
private fun ModeChip(@DrawableRes sym: Int, title: String, on: Boolean, onToggle: () -> Unit) {
    val fill by animateColorAsState(if (on) HT.colors.accent.copy(alpha = 0.25f) else HT.colors.control, label = "mode")
    Row(
        Modifier
            .clip(CircleShape)
            .drawBehind { drawRect(fill) }
            .toggleable(on, role = Role.Checkbox) { onToggle() }
            .heightIn(min = 36.dp)
            .padding(horizontal = 12.dp)
            .alpha(if (on) 1f else 0.4f),
        Arrangement.spacedBy(6.dp),
        Alignment.CenterVertically,
    ) {
        SymIcon(sym, size = 18.dp)
        Text(title, color = HT.colors.primary, style = HT.type.footnote.semibold, maxLines = 1)
    }
}

/** One route option: duration, times, legs, first departure and walking. */
@Composable
private fun ItinerarySummary(it: Itinerary) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Text(Format.duration(context, it.durationSec), Modifier.alignByBaseline(), HT.colors.primary, style = HT.type.title3.semibold, maxLines = 1)
            Push()
            Text(
                "${Format.time(context, it.departAt)} – ${Format.time(context, it.arriveAt)}", Modifier.alignByBaseline(),
                HT.colors.secondary, style = HT.type.subheadline.monospacedDigit, maxLines = 1,
            )
        }
        LegStrip(it.legs)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            it.rideLegs.firstOrNull()?.let { first ->
                Text(stringResource(R.string.leaves, Format.time(context, first.departAt)), color = HT.colors.secondary, style = HT.type.caption, maxLines = 1)
                if (first.realtime) VehicleKindDot(true, HT.colors.green, 6.dp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                SymIcon(Sym.Walk, size = 16.dp, tint = HT.colors.secondary)
                Text(Format.distance(it.walkM), color = HT.colors.secondary, style = HT.type.caption, maxLines = 1)
            }
        }
    }
}
