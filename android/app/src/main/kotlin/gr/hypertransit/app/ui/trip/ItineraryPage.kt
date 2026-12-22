package gr.hypertransit.app.ui.trip

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Format
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.Leg
import gr.hypertransit.app.core.LegPlace
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.CapsuleButton
import gr.hypertransit.app.ui.components.Group
import gr.hypertransit.app.ui.components.GroupRow
import gr.hypertransit.app.ui.components.GroupedPage
import gr.hypertransit.app.ui.components.HeaderInfoTip
import gr.hypertransit.app.ui.components.Push
import gr.hypertransit.app.ui.components.RowText
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.components.VehicleKindDot
import gr.hypertransit.app.ui.home.rememberNotificationGate
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.bold
import gr.hypertransit.app.ui.theme.monospacedDigit
import gr.hypertransit.app.ui.theme.semibold
import kotlin.math.abs

/** Step-by-step trip, with a Start that keeps the directions in a live notification. */
@Composable
fun ItineraryPage(itinerary: Itinerary, destination: String) {
    val model = LocalModel.current
    val context = LocalContext.current
    val active = model.live.trip != null
    val withNotifications = rememberNotificationGate()

    SheetPage(destination, { HeaderInfoTip(stringResource(R.string.start_shows_directions_on_the_lock_screen)) }) {
        GroupedPage {
            Column {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 15.dp), Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        Text(Format.duration(context, itinerary.durationSec), Modifier.alignByBaseline(), HT.colors.primary, style = HT.type.title.bold, maxLines = 1)
                        Push()
                        Text(
                            stringResource(R.string.arrive_at, Format.time(context, itinerary.arriveAt)), Modifier.alignByBaseline(),
                            HT.colors.secondary, style = HT.type.headline.monospacedDigit, maxLines = 1,
                        )
                    }
                    LegStrip(itinerary.legs)
                }
                val color by animateColorAsState(if (active) HT.colors.red else HT.colors.accent, Motion.snappy(), label = "start")
                CapsuleButton(
                    {
                        if (active) {
                            model.live.endTrip()
                            Haptics.soft()
                        } else {
                            withNotifications {
                                model.live.startTrip(itinerary, destination)
                                Haptics.success()
                            }
                        }
                    },
                    Modifier.fillMaxWidth(), color, minHeight = 62.dp,
                ) {
                    SymIcon(if (active) Sym.Stop else Sym.Play, size = 22.dp, tint = HT.colors.onAccent)
                    Text(stringResource(if (active) R.string.end else R.string.start), Modifier.padding(start = 9.dp), HT.colors.onAccent, style = HT.type.headline)
                }
            }
            Group(separatorInset = 58.dp) {
                for (leg in itinerary.legs) LegRow(leg)
                GroupRow {
                    SymIcon(Sym.Flag, Modifier.width(30.dp), 22.dp)
                    RowText(destination, HT.type.subheadline.semibold, maxLines = 2)
                    Text(Format.time(context, itinerary.arriveAt), color = HT.colors.secondary, style = HT.type.subheadline.monospacedDigit, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun LegRow(leg: Leg) {
    val model = LocalModel.current
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val steps = leg.steps.filter { it.street.isNotEmpty() }.take(12)
    val yourRoute = stringResource(R.string.your_route)
    fun name(p: LegPlace) = p.stop?.let { model.catalog.stop(it)?.displayName(prefersGreek) } ?: p.name ?: yourRoute

    @Composable
    fun Title(text: String, maxLines: Int = Int.MAX_VALUE) = Text(text, color = HT.colors.primary, style = HT.type.subheadline.semibold, maxLines = maxLines)

    @Composable
    fun Note(text: String) = Text(text, color = HT.colors.secondary, style = HT.type.caption)

    val toggle = {
        Haptics.select()
        expanded = !expanded
    }
    GroupRow(if (steps.isEmpty()) null else toggle) {
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val icon = Modifier.width(30.dp)
                when (leg.kind) {
                    Leg.Kind.WALK -> SymIcon(Sym.Walk, icon, 22.dp, HT.colors.accent)
                    Leg.Kind.BIKE -> SymIcon(Sym.Bicycle, icon, 22.dp, HT.colors.green)
                    Leg.Kind.RIDE -> SymIcon(Sym.of(leg.transitMode), icon, 22.dp, leg.tint)
                }
                Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                    when (leg.kind) {
                        Leg.Kind.WALK -> {
                            Title(stringResource(R.string.walk_to, name(leg.to)))
                            Note("${Format.duration(context, leg.durationSec)} · ${Format.distance(leg.distanceM ?: 0.0)}")
                        }
                        Leg.Kind.BIKE -> {
                            Title(stringResource(R.string.ride_a_nextbike_to, name(leg.to)))
                            Note(Format.duration(context, leg.durationSec))
                        }
                        Leg.Kind.RIDE -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                LegBadge(leg)
                                Row { RowText(leg.headsign ?: "", HT.type.subheadline.semibold) }
                            }
                            Note("${name(leg.from)} → ${name(leg.to)}")
                            leg.stops?.let { Note(pluralStringResource(R.plurals.stops_count, it, it)) }
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(Format.time(context, leg.departAt), color = HT.colors.primary, style = HT.type.subheadline.monospacedDigit, maxLines = 1)
                    if (leg.kind == Leg.Kind.RIDE) Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                        VehicleKindDot(leg.realtime, HT.colors.green, 6.dp)
                        leg.delaySec?.takeIf { abs(it) >= 60 }?.let {
                            val m = (it / 60).toInt()
                            Text(if (m > 0) "+$m" else "$m", color = if (m > 0) HT.colors.orange else HT.colors.green, style = HT.type.caption2)
                        }
                    }
                }
            }
            AnimatedVisibility(expanded, enter = expandVertically(Motion.snappy()) + fadeIn(Motion.snappy()), exit = shrinkVertically(Motion.snappy()) + fadeOut(Motion.snappy())) {
                Column(Modifier.padding(start = 42.dp, top = 8.dp), Arrangement.spacedBy(4.dp)) {
                    for (s in steps) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val turn = when {
                            "left" in s.turn -> Sym.TurnLeft
                            "right" in s.turn -> Sym.TurnRight
                            else -> Sym.Straight
                        }
                        SymIcon(turn, Modifier.width(20.dp), 16.dp, HT.colors.secondary)
                        RowText(s.street, HT.type.caption, HT.colors.secondary)
                        Note(Format.distance(s.distanceM))
                    }
                }
            }
        }
    }
}
