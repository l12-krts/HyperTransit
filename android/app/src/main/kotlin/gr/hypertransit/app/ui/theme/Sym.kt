package gr.hypertransit.app.ui.theme

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Mode

/** Material Symbols closest to the SF Symbols of the iOS app (SF Symbols are licensed for Apple platforms only). */
object Sym {
    val Account = R.drawable.sym_account
    val Add = R.drawable.sym_add
    val Back = R.drawable.sym_back
    val Bicycle = R.drawable.sym_bicycle
    val Building = R.drawable.sym_building
    val Bus = R.drawable.sym_bus
    val BusOutline = R.drawable.sym_bus_outline
    val Card = R.drawable.sym_card
    val CardFill = R.drawable.sym_card_fill
    val Check = R.drawable.sym_check
    val CheckCircle = R.drawable.sym_check_circle
    val ChevronRight = R.drawable.sym_chevron_right
    val Clear = R.drawable.sym_clear
    val Clock = R.drawable.sym_clock
    val Close = R.drawable.sym_close
    val Crown = R.drawable.sym_crown
    val Dawn = R.drawable.sym_dawn
    val Delete = R.drawable.sym_delete
    val Directions = R.drawable.sym_directions
    val DirectionsOutline = R.drawable.sym_directions_outline
    val Door = R.drawable.sym_door
    val Dot = R.drawable.sym_dot
    val Edit = R.drawable.sym_edit
    val Escalator = R.drawable.sym_escalator
    val Euro = R.drawable.sym_euro
    val Flag = R.drawable.sym_flag
    val Globe = R.drawable.sym_globe
    val History = R.drawable.sym_history
    val Home = R.drawable.sym_home
    val HomeFill = R.drawable.sym_home_fill
    val Indoor = R.drawable.sym_indoor
    val IndoorOff = R.drawable.sym_indoor_off
    val Info = R.drawable.sym_info
    val Lines = R.drawable.sym_lines
    val Live = R.drawable.sym_live
    val Location = R.drawable.sym_location
    val Logout = R.drawable.sym_logout
    val Map = R.drawable.sym_map
    val Metro = R.drawable.sym_metro
    val Moon = R.drawable.sym_moon
    val More = R.drawable.sym_more
    val Offline = R.drawable.sym_offline
    val People = R.drawable.sym_people
    val Phone = R.drawable.sym_phone
    val PinFill = R.drawable.sym_pin_fill
    val PinOff = R.drawable.sym_pin_off
    val PlaceCircle = R.drawable.sym_place_circle
    val PlaceFill = R.drawable.sym_place_fill
    val Play = R.drawable.sym_play
    val Restaurant = R.drawable.sym_restaurant
    val Search = R.drawable.sym_search
    val Star = R.drawable.sym_star
    val StarFill = R.drawable.sym_star_fill
    val StarOff = R.drawable.sym_star_off
    val Stop = R.drawable.sym_stop
    val Store = R.drawable.sym_store
    val Straight = R.drawable.sym_straight
    val Sun = R.drawable.sym_sun
    val Sunset = R.drawable.sym_sunset
    val Swap = R.drawable.sym_swap
    val Ticket = R.drawable.sym_ticket
    val TicketFill = R.drawable.sym_ticket_fill
    val TicketPlace = R.drawable.sym_ticket_place
    val Toilet = R.drawable.sym_toilet
    val Train = R.drawable.sym_train
    val Tram = R.drawable.sym_tram
    val TurnLeft = R.drawable.sym_turn_left
    val TurnRight = R.drawable.sym_turn_right
    val UpDown = R.drawable.sym_up_down
    val Walk = R.drawable.sym_walk
    val Warning = R.drawable.sym_warning
    val WarningFill = R.drawable.sym_warning_fill
    val Web = R.drawable.sym_web
    val Wheelchair = R.drawable.sym_wheelchair
    val Work = R.drawable.sym_work
    val WorkFill = R.drawable.sym_work_fill

    @DrawableRes
    fun of(mode: Mode?): Int = when (mode) {
        Mode.METRO -> Metro
        Mode.TRAM -> Tram
        Mode.SUBURBAN, Mode.RAIL -> Train
        // Next to Bus in the mode tabs, so it has to look different.
        Mode.TROLLEY -> BusOutline
        else -> Bus
    }
}

/** An icon sized like an SF Symbol next to text; [label] is read by TalkBack (null when the text says it already). */
@Composable
fun SymIcon(@DrawableRes sym: Int, modifier: Modifier = Modifier, size: Dp = 20.dp, tint: Color = HT.colors.primary, label: String? = null) {
    Icon(painterResource(sym), label, modifier.size(size), tint)
}
