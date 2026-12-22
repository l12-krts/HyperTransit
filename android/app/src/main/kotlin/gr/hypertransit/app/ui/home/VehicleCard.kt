package gr.hypertransit.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Format
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.Vehicle
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.components.CapsuleButton
import gr.hypertransit.app.ui.components.InfoTip
import gr.hypertransit.app.ui.components.LineBadge
import gr.hypertransit.app.ui.components.VehicleKindDot
import gr.hypertransit.app.ui.components.floating
import gr.hypertransit.app.ui.components.tint
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import kotlin.math.abs

/** Card for a tapped vehicle: line, headsign, GPS or estimate, and a pin that keeps it as a notification. */
@Composable
fun VehicleCard(vehicle: Vehicle, onClose: () -> Unit) {
    val model = LocalModel.current
    val line = model.catalog.line(vehicle.line)
    val pinned = model.live.pinnedVehicleId == vehicle.id
    val withNotifications = rememberNotificationGate()
    Row(
        Modifier.padding(horizontal = 12.dp).widthIn(max = 560.dp).fillMaxWidth().floating(RoundedCornerShape(28.dp)).padding(12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        if (line != null) LineBadge(line)
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Text(
                vehicle.headsign ?: line?.displayName(prefersGreek) ?: "", color = HT.colors.primary, style = HT.type.headline,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                VehicleKindDot(vehicle.isGps, line?.tint ?: HT.colors.accent, 8.dp)
                Text(
                    stringResource(if (vehicle.isGps) R.string.live_gps else R.string.scheduled_estimate), Modifier.weight(1f, fill = false),
                    HT.colors.secondary, style = HT.type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                vehicle.delaySec?.takeIf { abs(it) >= 60 }?.let {
                    Text(Format.delay(LocalContext.current, it), color = if (it > 0) HT.colors.orange else HT.colors.green, style = HT.type.caption, maxLines = 1)
                }
                if (!vehicle.isGps) InfoTip(stringResource(R.string.no_live_gps_for_this_line))
            }
        }
        CapsuleButton(
            {
                if (pinned) {
                    model.live.unpin()
                    Haptics.soft()
                } else if (line != null) {
                    withNotifications {
                        model.live.pin(vehicle, line, vehicle.nextStop?.let { model.catalog.stop(it) }?.displayName(prefersGreek))
                        Haptics.success()
                    }
                }
            },
            Modifier.widthIn(min = 56.dp), minHeight = 48.dp,
        ) { SymIcon(if (pinned) Sym.PinOff else Sym.PinFill, size = 20.dp, label = stringResource(if (pinned) R.string.unpin else R.string.pin_to_notifications)) }
        CapsuleButton(onClose, Modifier.widthIn(min = 48.dp), minHeight = 44.dp) { SymIcon(Sym.Close, size = 16.dp, label = stringResource(R.string.close)) }
    }
}
