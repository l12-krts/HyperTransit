package gr.hypertransit.app.ui.trip

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.core.Leg
import gr.hypertransit.app.ui.components.LineBadge
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.hexColor

val Leg.durationSec: Double get() = arriveAt - departAt

val Leg.tint: Color @Composable get() = color?.let(::hexColor) ?: HT.colors.secondary

@Composable
fun LegBadge(leg: Leg) = LineBadge(leg.lineLabel ?: "?", leg.tint, leg.textColor?.let(::hexColor) ?: Color.White, compact = true)

/** Compact sequence of walks and line badges. */
@Composable
fun LegStrip(legs: List<Leg>) {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        legs.forEachIndexed { i, leg ->
            if (i > 0) SymIcon(Sym.ChevronRight, size = 14.dp, tint = HT.colors.tertiary)
            when (leg.kind) {
                Leg.Kind.WALK -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    SymIcon(Sym.Walk, size = 20.dp, tint = HT.colors.secondary)
                    Text("${maxOf(1, (leg.durationSec / 60).toInt())}", color = HT.colors.secondary, style = HT.type.caption2)
                }
                Leg.Kind.BIKE -> SymIcon(Sym.Bicycle, size = 20.dp, tint = HT.colors.green)
                Leg.Kind.RIDE -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    SymIcon(Sym.of(leg.transitMode), size = 16.dp)
                    LegBadge(leg)
                }
            }
        }
    }
}
