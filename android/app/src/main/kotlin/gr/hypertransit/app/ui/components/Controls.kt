package gr.hypertransit.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon
import gr.hypertransit.app.ui.theme.semibold

/** Solid stand-in for a Liquid Glass control floating over the map. */
@Composable
fun Modifier.floating(shape: Shape): Modifier = this
    .shadow(10.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.3f))
    .background(HT.colors.floating, shape)
    .border(1.dp, HT.colors.outline, shape)

/** Tap with the iOS press feedback: the control swells or shrinks to [pressedScale] and [pressed] fills it. */
fun Modifier.pressable(
    shape: Shape,
    pressedScale: Float = 1f,
    color: Color = Color.Transparent,
    pressed: Color? = null,
    enabled: Boolean = true,
    label: String? = null,
    role: Role? = Role.Button,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val down by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) pressedScale else 1f, Motion.snappy(0.2), label = "press")
    val fill by animateColorAsState(if (down) pressed ?: HT.colors.controlPressed else color, Motion.smooth(0.15), label = "fill")
    this
        .scale(scale)
        .clip(shape)
        .drawBehind { drawRect(fill) }
        .clickable(interaction, indication = null, enabled = enabled, onClickLabel = label, role = role, onClick = onClick)
}

/** Round button of the top bar, title bars and the map. */
@Composable
fun CircleButton(
    @DrawableRes sym: Int,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    floating: Boolean = false,
    tint: Color = HT.colors.primary,
    onClick: () -> Unit,
) {
    Box(
        (if (floating) modifier.floating(CircleShape) else modifier)
            .pressable(CircleShape, 1.06f, if (floating) Color.Transparent else HT.colors.control) {
                Haptics.tap()
                onClick()
            }
            .size(size),
        Alignment.Center,
    ) { SymIcon(sym, size = size * 0.46f, tint = tint, label = label) }
}

/** `.glassProminent` / `.glass` button: a capsule around [content]. */
@Composable
fun CapsuleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = HT.colors.control,
    enabled: Boolean = true,
    minHeight: Dp = 58.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val prominent = color != HT.colors.control
    Row(
        modifier
            .alpha(if (enabled) 1f else 0.45f)
            .pressable(CircleShape, 1.02f, color, if (prominent) color.copy(alpha = 0.8f) else null, enabled, onClick = onClick)
            .heightIn(min = minHeight)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        Arrangement.Center,
        Alignment.CenterVertically,
        content,
    )
}

/** Icon and semibold title, as SwiftUI's `Label` looks inside a button. */
@Composable
fun ButtonLabel(@DrawableRes sym: Int, title: String, color: Color = HT.colors.primary) {
    SymIcon(sym, size = 20.dp, tint = color)
    Text(title, Modifier.padding(start = 9.dp), color, style = HT.type.subheadline.semibold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The blue Directions button of station, place and pin pages. */
@Composable
fun DirectionsButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    CapsuleButton(onClick, modifier, HT.colors.accent) {
        ButtonLabel(Sym.Directions, stringResource(R.string.directions), HT.colors.onAccent)
    }
}

/** Star of the title bars. */
@Composable
fun FavoriteButton(on: Boolean, onClick: () -> Unit) {
    CircleButton(if (on) Sym.StarFill else Sym.Star, stringResource(if (on) R.string.remove_from_favorites else R.string.add_to_favorites), size = 44.dp, onClick = onClick)
}

/** Blue text button ("Clear", "See all", "Cancel"). */
@Composable
fun TextAction(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = HT.colors.accent, onClick: () -> Unit) {
    Text(
        text,
        modifier
            .pressable(CircleShape, pressed = HT.colors.primary.copy(alpha = 0.06f), enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        if (enabled) color else HT.colors.tertiary,
        style = HT.type.subheadline,
        maxLines = 1,
    )
}

/** iOS segmented control: a thumb that slides between equal segments. */
@Composable
fun Segmented(count: Int, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, label: @Composable (Int) -> String, content: @Composable (Int) -> Unit) {
    val position by animateFloatAsState(selected.toFloat(), Motion.snappy(0.35), label = "segment")
    val thumb = HT.colors.segment
    Row(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(HT.colors.track)
            .drawBehind {
                val inset = 2.dp.toPx()
                val w = size.width / count
                val h = size.height - 2 * inset
                // Right-to-left layouts count from the other side.
                val at = if (layoutDirection == LayoutDirection.Rtl) count - 1 - position else position
                drawRoundRect(thumb, Offset(at * w + inset, inset), Size(w - 2 * inset, h), CornerRadius(h / 2))
            }
            .selectableGroup(),
    ) {
        repeat(count) { i ->
            val title = label(i)
            Box(
                Modifier
                    .weight(1f)
                    .selectable(i == selected, remember { MutableInteractionSource() }, null, role = Role.Tab) { onSelect(i) }
                    .semantics { contentDescription = title }
                    .heightIn(min = 32.dp)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                Alignment.Center,
            ) { content(i) }
        }
    }
}

/** Segments with text. */
@Composable
fun Segmented(titles: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Segmented(titles.size, selected, onSelect, modifier, { titles[it] }) {
        Text(
            titles[it], color = HT.colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = if (it == selected) HT.type.footnote.semibold else HT.type.footnote,
        )
    }
}

@Composable
fun HTSwitch(on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    Switch(
        on, onChange, Modifier.semantics { contentDescription = label },
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White, checkedTrackColor = HT.colors.green, checkedBorderColor = HT.colors.green,
            uncheckedThumbColor = Color.White, uncheckedTrackColor = HT.colors.controlPressed, uncheckedBorderColor = HT.colors.controlPressed,
        ),
    )
}

/** Small filled value button, as the compact date picker and menus use. */
@Composable
fun ValueChip(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .pressable(CircleShape, color = HT.colors.track, onClick = onClick)
            .defaultMinSize(minHeight = 34.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        Alignment.Center,
    ) { Text(text, color = HT.colors.primary, style = HT.type.subheadline, maxLines = 1) }
}
