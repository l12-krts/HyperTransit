package gr.hypertransit.app.ui.lines

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Favorite
import gr.hypertransit.app.core.Geo
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.LineDetail
import gr.hypertransit.app.core.LineVariant
import gr.hypertransit.app.core.Mode
import gr.hypertransit.app.core.Stop
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.core.userMessage
import gr.hypertransit.app.ui.components.FavoriteButton
import gr.hypertransit.app.ui.components.GROUP_RADIUS
import gr.hypertransit.app.ui.components.GROUP_SPACING
import gr.hypertransit.app.ui.components.GROUP_TOP
import gr.hypertransit.app.ui.components.Group
import gr.hypertransit.app.ui.components.GroupHeader
import gr.hypertransit.app.ui.components.GroupRow
import gr.hypertransit.app.ui.components.InfoTip
import gr.hypertransit.app.ui.components.LineBadge
import gr.hypertransit.app.ui.components.Loading
import gr.hypertransit.app.ui.components.RowText
import gr.hypertransit.app.ui.components.Segmented
import gr.hypertransit.app.ui.components.SheetPage
import gr.hypertransit.app.ui.components.Unavailable
import gr.hypertransit.app.ui.components.VehicleKindDot
import gr.hypertransit.app.ui.components.bottomSpace
import gr.hypertransit.app.ui.components.foreground
import gr.hypertransit.app.ui.components.pressable
import gr.hypertransit.app.ui.components.tint
import gr.hypertransit.app.ui.sheet.PageEffect
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.semibold
import kotlinx.coroutines.CancellationException

/** One line: which of its routes the map shows, live vehicles, and the stops of the shown direction. */
@Composable
fun LineDetailView(lineId: String) {
    val model = LocalModel.current
    val context = LocalContext.current
    var detail by remember { mutableStateOf<LineDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    PageEffect(lineId) {
        try {
            detail = model.api.line(lineId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.userMessage(context)
        }
    }
    val line = detail?.line ?: model.catalog.line(lineId)
    val variants = detail?.allVariants.orEmpty()
    // The variant on the map ("314Β"), so the collapsed title bar says which one is drawn.
    val title = variants.getOrNull(model.focusVariant)?.label ?: line?.label ?: ""

    SheetPage(title, { FavoriteButton(model.isFavorite(Favorite.Kind.LINE, lineId)) { model.toggleFavorite(Favorite.Kind.LINE, lineId) } }) {
        val d = detail
        val variant = variants.getOrNull(model.focusVariant) ?: variants.firstOrNull()
        val patterns = if (d != null && variant != null) d.patternsOf(variant) else emptyList()
        val pattern = patterns.getOrNull(model.focusDirection) ?: patterns.firstOrNull()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = GROUP_TOP, bottom = bottomSpace())) {
            // No keys here: a line that arrives after the spinner must not push it (and the scroll position) down.
            if (line != null) item {
                Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = GROUP_SPACING)) {
                    Group(separatorInset = 24.dp) {
                        GroupRow {
                            LineBadge(line)
                            RowText(line.displayName(prefersGreek), HT.type.headline, maxLines = 3)
                        }
                        LiveRow(line)
                    }
                }
            }
            if (d != null) {
                if (variants.size > 1) item(key = "variants") { VariantPicker(d, variants, model.focusVariant, model::selectVariant) }
                if (patterns.size > 1) item(key = "directions") {
                    Segmented(
                        patterns.map { "→ ${d.stopName(it.stops.lastOrNull(), prefersGreek) ?: it.headsign}" },
                        patterns.indexOf(pattern), Modifier.padding(32.dp, 15.dp),
                    ) {
                        if (it != model.focusDirection) Haptics.select()
                        model.selectDirection(it)
                    }
                }
                if (pattern != null) {
                    // Stops the backend did not describe are left out, as on iOS.
                    val stops = pattern.stops.mapNotNull { d.stops[it] }
                    item(key = "stops") { GroupHeader(stringResource(R.string.stops), Modifier.padding(start = 16.dp, top = 20.dp)) }
                    itemsIndexed(stops) { i, stop ->
                        val here = model.vehicles.vehicles.any { model.isShown(it) && Geo.distance(it.coordinate, stop.coordinate) < 120 }
                        StopTimelineRow(stop, d.line.tint, i == 0, i == stops.lastIndex, here) { model.openStop(stop) }
                    }
                }
            } else {
                item {
                    val message = error
                    if (message != null) Unavailable(Sym.Offline, stringResource(R.string.couldnt_load_line), message) else Loading()
                }
            }
        }
    }
}

@Composable
private fun LiveRow(line: Line) {
    val model = LocalModel.current
    val vehicles = model.vehicles.vehicles
    val count = vehicles.count(model::isShown)
    val gps = vehicles.firstOrNull()?.isGps ?: !(line.mode == Mode.METRO || line.mode == Mode.TRAM)
    GroupRow {
        VehicleKindDot(gps, line.tint)
        RowText(
            if (count > 0) pluralStringResource(R.plurals.vehicles_live, count, count) else stringResource(R.string.no_vehicles_running),
            HT.type.subheadline, HT.colors.secondary, maxLines = 2,
        )
        if (!gps) InfoTip(stringResource(R.string.positions_estimated_from_the_timetable))
    }
}

/** The routes filed under one line number (314, 314Β, 314Γ, "via Panorama"…), one chip each. */
@Composable
private fun VariantPicker(detail: LineDetail, variants: List<LineVariant>, selected: Int, onSelect: (Int) -> Unit) {
    val list = rememberLazyListState(maxOf(0, selected))
    LaunchedEffect(selected) {
        // Centers the chosen chip.
        val info = list.layoutInfo
        val chip = info.visibleItemsInfo.firstOrNull { it.index == selected }
        if (chip == null) list.animateScrollToItem(selected)
        else list.animateScrollBy(chip.offset + chip.size / 2f - (info.viewportStartOffset + info.viewportEndOffset) / 2f, Motion.snappy())
    }
    LazyRow(Modifier.fillMaxWidth().padding(vertical = 4.dp).selectableGroup(), list, PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(variants, key = { _, v -> v.id }) { i, v ->
            VariantChip(detail, v, i == selected) {
                if (i != selected) Haptics.select()
                onSelect(i)
            }
        }
    }
}

@Composable
private fun VariantChip(detail: LineDetail, v: LineVariant, selected: Boolean, onClick: () -> Unit) {
    val color = detail.line.tint
    val shape = RoundedCornerShape(16.dp)
    val fill by animateColorAsState(if (selected) color.copy(alpha = 0.16f) else HT.colors.primary.copy(alpha = 0.06f), Motion.snappy(), label = "chip")
    val border by animateColorAsState(if (selected) color else color.copy(alpha = 0f), Motion.snappy(), label = "border")
    Row(
        Modifier
            .clip(shape)
            .background(fill)
            .border(2.dp, border, shape)
            .selectable(selected, remember { MutableInteractionSource() }, null, role = Role.Tab, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .widthIn(max = 230.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        LineBadge(v.label, color, detail.line.foreground, compact = true)
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            // The far end of the route; a round trip shows its own name.
            val p = detail.patternsOf(v).firstOrNull()
            val destination = if (p == null || p.stops.firstOrNull() == p.stops.lastOrNull()) v.title else detail.stopName(p.stops.last(), prefersGreek) ?: v.title
            Text(destination, color = HT.colors.primary, style = HT.type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            v.note?.let { Text(it, color = HT.colors.secondary, style = HT.type.caption2, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Row of the vertical line diagram. */
@Composable
private fun StopTimelineRow(stop: Stop, color: Color, first: Boolean, last: Boolean, hasVehicle: Boolean, onClick: () -> Unit) {
    val shape: Shape = when {
        first && last -> RoundedCornerShape(GROUP_RADIUS)
        first -> RoundedCornerShape(topStart = GROUP_RADIUS, topEnd = GROUP_RADIUS)
        last -> RoundedCornerShape(bottomStart = GROUP_RADIUS, bottomEnd = GROUP_RADIUS)
        else -> RectangleShape
    }
    val row = HT.colors.groupedRow
    val vehicle = stringResource(R.string.live)
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .pressable(shape, color = row, pressed = HT.colors.controlPressed, onClick = onClick)
            .semantics { if (hasVehicle) stateDescription = vehicle }
            // The rails run edge to edge, so the rows join into one line.
            .drawBehind {
                val w = 5.dp.toPx()
                val x = (16.dp + 9.dp).toPx() - w / 2
                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - x - w else x
                if (!first) drawRect(color, Offset(left, 0f), Size(w, size.height / 2))
                if (!last) drawRect(color, Offset(left, size.height / 2), Size(w, size.height / 2))
            }
            .heightIn(min = 40.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp), Alignment.Center) {
            Box(Modifier.size(16.dp).background(color, CircleShape), Alignment.Center) {
                Box(Modifier.size(10.dp).background(row, CircleShape))
            }
            // By full name: the short one resolves to the RowScope version here.
            androidx.compose.animation.AnimatedVisibility(hasVehicle, enter = scaleIn(Motion.smooth()), exit = scaleOut(Motion.smooth())) {
                Box(Modifier.size(7.dp).background(color, CircleShape))
            }
        }
        RowText(stop.displayName(prefersGreek), if (first || last) HT.type.subheadline.semibold else HT.type.subheadline, maxLines = 2)
    }
}
