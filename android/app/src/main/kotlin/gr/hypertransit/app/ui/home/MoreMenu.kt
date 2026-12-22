package gr.hypertransit.app.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.Route
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.MapLight
import gr.hypertransit.app.ui.components.CircleButton
import gr.hypertransit.app.ui.components.HTMenu
import gr.hypertransit.app.ui.components.MenuDivider
import gr.hypertransit.app.ui.components.MenuItem
import gr.hypertransit.app.ui.components.MenuTitle
import gr.hypertransit.app.ui.components.openLink
import gr.hypertransit.app.ui.components.sym
import gr.hypertransit.app.ui.components.title
import gr.hypertransit.app.ui.theme.Sym

private enum class MenuPage { MAIN, LIGHTING }

/** The ⋯ menu: map layers, tools, about. */
@Composable
fun MoreMenu() {
    val model = LocalModel.current
    val settings = model.settings
    val context = LocalContext.current
    var page by remember { mutableStateOf<MenuPage?>(null) }

    /** Like the iOS menu, it closes on every choice. */
    fun pick(action: () -> Unit) {
        page = null
        action()
    }

    Box {
        CircleButton(Sym.More, stringResource(R.string.more), floating = true) { page = MenuPage.MAIN }
        HTMenu(page == MenuPage.MAIN, { if (page == MenuPage.MAIN) page = null }) {
            MenuTitle(stringResource(R.string.map_layers))
            MenuItem(stringResource(R.string.bus_stops), Sym.BusOutline, settings.showBusStops) { pick { settings.showBusStops = !settings.showBusStops } }
            MenuItem(stringResource(R.string.nextbike), Sym.Bicycle, settings.showBikes) {
                pick {
                    settings.showBikes = !settings.showBikes
                    Haptics.select()
                }
            }
            MenuItem(stringResource(R.string.tickets_lifts), Sym.Ticket, settings.showTickets) {
                pick {
                    settings.showTickets = !settings.showTickets
                    Haptics.select()
                }
            }
            MenuItem(stringResource(R.string.buildings_3d), Sym.Building, settings.show3D) {
                pick {
                    settings.show3D = !settings.show3D
                    Haptics.select()
                }
            }
            MenuDivider()
            MenuItem(stringResource(R.string.map_lighting), settings.mapLight.sym, value = stringResource(settings.mapLight.title)) { page = MenuPage.LIGHTING }
            MenuDivider()
            MenuTitle(stringResource(R.string.tools))
            MenuItem(stringResource(R.string.plan_a_trip), Sym.DirectionsOutline) { pick { model.open(Route.Plan(null)) } }
            MenuItem(stringResource(R.string.service_alerts), Sym.Warning) { pick { model.open(Route.Alerts) } }
            MenuItem(stringResource(R.string.find_ticket_points), Sym.TicketPlace) { pick { settings.showTickets = true } }
            MenuItem(stringResource(R.string.fares), Sym.Euro) { pick { context.openLink("https://www.oasa.gr/en/") } }
            MenuDivider()
            MenuItem(stringResource(R.string.about_data), Sym.Info) { pick { model.open(Route.About) } }
            MenuDivider()
            MenuTitle(stringResource(R.string.map_data))
            MenuItem(stringResource(R.string.copyright_mapbox), Sym.Map) { pick { context.openLink("https://www.mapbox.com/about/maps") } }
            MenuItem(stringResource(R.string.copyright_osm), Sym.Globe) { pick { context.openLink("https://www.openstreetmap.org/copyright") } }
            MenuItem(stringResource(R.string.improve_map), Sym.Edit) { pick { context.openLink("https://apps.mapbox.com/feedback/") } }
        }
        HTMenu(page == MenuPage.LIGHTING, { if (page == MenuPage.LIGHTING) page = null }) {
            MenuTitle(stringResource(R.string.map_lighting))
            for (light in MapLight.entries) {
                MenuItem(stringResource(light.title), light.sym, light == settings.mapLight) { pick { settings.mapLight = light } }
            }
        }
    }
}
