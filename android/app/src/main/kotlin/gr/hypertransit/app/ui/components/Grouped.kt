package gr.hypertransit.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.semibold

/** iOS inset-grouped list: sections of rows with hairlines between them. */
@Composable
fun GroupedPage(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(PaddingValues(16.dp, GROUP_TOP, 16.dp, bottomSpace())),
        Arrangement.spacedBy(GROUP_SPACING),
    ) { content() }
}

val GROUP_TOP = 33.dp
val GROUP_SPACING = 35.dp
val GROUP_RADIUS = 26.dp

@Composable
fun GroupHeader(title: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.padding(16.dp, 0.dp, 16.dp, 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(title, Modifier.semantics { heading() }, HT.colors.secondary, style = HT.type.headline)
        trailing()
    }
}

/** One section. Hairlines start [separatorInset] in, under the rows' text; null draws none. */
@Composable
fun Group(
    header: String? = null,
    headerTrailing: @Composable () -> Unit = {},
    background: Color = HT.colors.groupedRow,
    separatorInset: Dp? = 16.dp,
    rows: @Composable () -> Unit,
) {
    Column {
        if (header != null) GroupHeader(header, trailing = headerTrailing)
        val line = HT.colors.separator
        val tops = ArrayList<Int>()
        Layout(
            rows,
            Modifier.fillMaxWidth().clip(RoundedCornerShape(GROUP_RADIUS)).background(background).drawWithContent {
                drawContent()
                if (separatorInset == null) return@drawWithContent
                val from = separatorInset.toPx()
                val to = size.width - 16.dp.toPx()
                for (y in tops.drop(1)) drawLine(line, Offset(from, y.toFloat()), Offset(to, y.toFloat()), 0.6.dp.toPx())
            },
        ) { measurables, constraints ->
            val rowConstraints = constraints.copy(minHeight = 0)
            val placeables = measurables.map { it.measure(rowConstraints) }
            tops.clear()
            layout(constraints.maxWidth, placeables.sumOf { it.height }) {
                var y = 0
                for (p in placeables) {
                    if (p.height > 0) tops += y
                    p.place(0, y)
                    y += p.height
                }
            }
        }
    }
}

@Composable
fun GroupRow(onClick: (() -> Unit)? = null, vertical: Dp = 15.dp, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.pressable(RectangleShape, pressed = HT.colors.primary.copy(alpha = 0.08f), onClick = onClick) else Modifier)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = vertical),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
        content,
    )
}

/** Row with an icon, a title and an optional second line, as a SwiftUI `Label` in a list. */
@Composable
fun GroupLabel(
    @DrawableRes sym: Int,
    title: String,
    subtitle: String? = null,
    iconTint: Color = HT.colors.accent,
    color: Color = HT.colors.primary,
    onClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    GroupRow(onClick, vertical = if (subtitle == null) 15.dp else 9.dp) {
        SymIcon(sym, Modifier.width(26.dp), 22.dp, iconTint)
        Column(Modifier.weight(1f)) {
            Text(title, color = color, style = HT.type.body)
            if (subtitle != null) Text(subtitle, color = HT.colors.secondary, style = HT.type.caption)
        }
        trailing()
    }
}

/** A row's title with an (i) right after it; takes the room its neighbours leave. */
@Composable
fun RowScope.TipLabel(title: String, tip: String) {
    Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f, fill = false), HT.colors.primary, style = HT.type.body)
        InfoTip(tip)
    }
}

/** Separator inset of rows that start with an icon ([GroupLabel]). */
val LABEL_INSET = 54.dp

/** Section heading of a plain list ("0", "Α"). */
@Composable
fun ListSectionHeader(text: String) {
    Text(text, Modifier.fillMaxWidth().background(HT.colors.background).padding(horizontal = 16.dp, vertical = 5.dp).semantics { heading() }, HT.colors.secondary, style = HT.type.subheadline.semibold)
}
