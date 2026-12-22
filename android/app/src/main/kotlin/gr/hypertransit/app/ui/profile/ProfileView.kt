package gr.hypertransit.app.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.Route
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.LiveMode
import gr.hypertransit.app.core.MapLight
import gr.hypertransit.app.ui.components.Avatar
import gr.hypertransit.app.ui.components.Group
import gr.hypertransit.app.ui.components.GroupLabel
import gr.hypertransit.app.ui.components.GroupRow
import gr.hypertransit.app.ui.components.GroupedPage
import gr.hypertransit.app.ui.components.HTMenu
import gr.hypertransit.app.ui.components.LABEL_INSET
import gr.hypertransit.app.ui.components.MenuItem
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.components.SwipeRow
import gr.hypertransit.app.ui.components.TipLabel
import gr.hypertransit.app.ui.components.openLanguageSettings
import gr.hypertransit.app.ui.components.sym
import gr.hypertransit.app.ui.components.title
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon

/** Account, saved places, settings, the admin's access list, sign-out. */
@Composable
fun ProfileView() {
    val model = LocalModel.current
    val settings = model.settings
    val context = LocalContext.current
    SheetPage(stringResource(R.string.account)) {
        GroupedPage {
            Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Avatar(model.user, 56.dp)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    model.user?.name?.let { Text(it, color = HT.colors.primary, style = HT.type.headline) }
                    Text(model.user?.email ?: "", color = HT.colors.secondary, style = HT.type.subheadline)
                }
            }
            Group(stringResource(R.string.places), separatorInset = LABEL_INSET) {
                for (p in model.savedPlaces) key(p.id) {
                    SwipeRow(Sym.Delete, stringResource(R.string.delete), HT.colors.red, HT.colors.groupedRow, { model.deletePlace(p) }) {
                        GroupLabel(p.kind.sym, p.name, p.address)
                    }
                }
                if (model.savedPlaces.isEmpty()) GroupRow { Text(stringResource(R.string.save_places_from_search), color = HT.colors.secondary, style = HT.type.body) }
            }
            Group(stringResource(R.string.settings)) {
                PickerRow(stringResource(R.string.map_lighting), stringResource(R.string.automatic_follows_the_sun_in_athens), stringResource(settings.mapLight.title)) { close ->
                    for (light in MapLight.entries) MenuItem(stringResource(light.title), light.sym, light == settings.mapLight) {
                        close()
                        if (light != settings.mapLight) Haptics.select()
                        settings.mapLight = light
                    }
                }
                PickerRow(stringResource(R.string.live_notifications), stringResource(R.string.live_uses_more_battery_than_timeline), stringResource(settings.liveMode.title)) { close ->
                    for (mode in LiveMode.entries) MenuItem(stringResource(mode.title), checked = mode == settings.liveMode) {
                        close()
                        settings.liveMode = mode
                    }
                }
                GroupRow(context::openLanguageSettings) { Text(stringResource(R.string.language), color = HT.colors.accent, style = HT.type.body) }
            }
            if (model.user?.isAdmin == true) Group(stringResource(R.string.admin)) {
                GroupLabel(Sym.People, stringResource(R.string.access_list), onClick = { model.open(Route.Whitelist) }) { Chevron() }
            }
            Group(separatorInset = LABEL_INSET) {
                GroupLabel(Sym.Info, stringResource(R.string.about_data), onClick = { model.open(Route.About) }) { Chevron() }
                GroupLabel(Sym.Logout, stringResource(R.string.sign_out), iconTint = HT.colors.red, color = HT.colors.red, onClick = model::signOut)
            }
        }
    }
}

@Composable
private fun Chevron() = SymIcon(Sym.ChevronRight, size = 18.dp, tint = HT.colors.tertiary)

/** A setting with its value on the right, which opens a menu of [choices]. */
@Composable
private fun PickerRow(title: String, tip: String, value: String, choices: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    GroupRow({ open = true }) {
        TipLabel(title, tip)
        Box {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(value, color = HT.colors.secondary, style = HT.type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SymIcon(Sym.UpDown, size = 16.dp, tint = HT.colors.secondary)
            }
            HTMenu(open, { open = false }) { choices { open = false } }
        }
    }
}
