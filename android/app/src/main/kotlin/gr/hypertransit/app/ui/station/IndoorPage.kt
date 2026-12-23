package gr.hypertransit.app.ui.station

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.IndoorMap
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.core.userMessage
import gr.hypertransit.app.ui.LocalMapViews
import gr.hypertransit.app.ui.components.HeaderInfoTip
import gr.hypertransit.app.ui.components.Loading
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.components.Unavailable
import gr.hypertransit.app.ui.components.bottomSpace
import gr.hypertransit.app.ui.components.floating
import gr.hypertransit.app.ui.components.pressable
import gr.hypertransit.app.ui.sheet.PageEffect
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.semibold
import kotlinx.coroutines.CancellationException

/** Station indoor map from OpenStreetMap, one level at a time. */
@Composable
fun IndoorPage(stopId: String) {
    val model = LocalModel.current
    val context = LocalContext.current
    val resources = LocalResources.current
    var map by remember { mutableStateOf<IndoorMap?>(null) }
    var level by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    PageEffect(stopId) {
        if (map != null) return@PageEffect
        try {
            val m = model.api.indoor(stopId)
            if (m.features.isEmpty()) {
                error = resources.getString(R.string.openstreetmap_has_no_indoor_data_here_yet)
            } else {
                // Starts on the platform level when there is one, else on the deepest.
                level = m.features.firstOrNull { it.properties.kind == "platform" }?.properties?.level ?: m.levels.lastOrNull()
                map = m
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.userMessage(context)
        }
    }

    val title = map?.station?.let { if (prefersGreek) it.name else it.nameEn ?: it.name } ?: stringResource(R.string.indoor)
    SheetPage(title, { HeaderInfoTip(stringResource(R.string.indoor_data_from_openstreetmap_contributors)) }) {
        val m = map
        val message = error
        when {
            m != null -> Box(Modifier.fillMaxSize()) {
                LocalMapViews.current.indoor(m, level, Modifier.fillMaxSize())
                if (m.levels.size > 1) {
                    Column(
                        Modifier.align(Alignment.TopEnd).verticalScroll(rememberScrollState()).padding(12.dp).selectableGroup(),
                        Arrangement.spacedBy(6.dp),
                    ) {
                        for (l in m.levels) LevelButton(m.levelLabels[l] ?: levelName(l), l == level) {
                            if (l != level) Haptics.select()
                            level = l
                        }
                    }
                }
                Row(
                    Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = bottomSpace(12.dp)).floating(CircleShape).padding(horizontal = 12.dp, vertical = 8.dp),
                    Arrangement.spacedBy(10.dp),
                ) {
                    LegendDot(Color(0xFF34C759), stringResource(R.string.exit))
                    LegendDot(Color(0xFF007AFF), stringResource(R.string.lift))
                    LegendDot(Color(0xFFFF9500), stringResource(R.string.tickets))
                }
            }
            message != null -> Unavailable(Sym.IndoorOff, stringResource(R.string.no_indoor_map), message, Modifier.padding(top = 120.dp))
            else -> Loading(Modifier.padding(top = 200.dp))
        }
    }
}

@Composable
private fun LevelButton(name: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .floating(CircleShape)
            .pressable(CircleShape, 1.06f, if (on) HT.colors.accent else HT.colors.floating, if (on) HT.colors.accent else null, role = Role.Tab, onClick = onClick)
            .semantics { selected = on }
            .defaultMinSize(44.dp, 36.dp)
            .padding(horizontal = 10.dp),
        Alignment.Center,
    ) { Text(name, color = if (on) HT.colors.onAccent else HT.colors.primary, style = HT.type.footnote.semibold, maxLines = 1) }
}

@Composable
private fun LegendDot(color: Color, title: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(title, color = HT.colors.primary, style = HT.type.caption2, maxLines = 1)
    }
}

/** "-2" → "B2", "0" → "G", "1" → "1"; anything else as it is. */
@Composable
private fun levelName(level: String): String {
    val n = level.toDoubleOrNull() ?: return level
    return when {
        n == 0.0 -> stringResource(R.string.level_ground)
        n < 0 -> stringResource(R.string.level_basement, (-n).toInt())
        else -> n.toInt().toString()
    }
}
