package gr.hypertransit.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.SymIcon

/** A small (i) with a 4-8 word explanation that closes on the next tap anywhere. */
@Composable
fun InfoTip(text: String, modifier: Modifier = Modifier) {
    val shown = remember { MutableTransitionState(false) }
    var origin by remember { mutableStateOf(TransformOrigin.Center) }
    Box(
        modifier
            .clip(CircleShape)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = text) {
                Haptics.select()
                shown.targetState = !shown.targetState
            },
        Alignment.Center,
    ) {
        SymIcon(Sym.Info, size = 16.dp, tint = HT.colors.secondary, label = stringResource(R.string.more_info))
        if (shown.currentState || shown.targetState) {
            val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
            Popup(remember(gap) { AboveAnchor(gap) { origin = it } }, { shown.targetState = false }, PopupProperties(focusable = true)) {
                AnimatedVisibility(
                    shown,
                    // Room for the shadow, which the popup's window would clip.
                    Modifier.padding(12.dp),
                    enter = scaleIn(Motion.snappy(0.3), 0.4f, origin) + fadeIn(Motion.smooth(0.2)),
                    exit = scaleOut(Motion.smooth(0.2), 0.6f, origin) + fadeOut(Motion.smooth(0.15)),
                ) {
                    Text(
                        text, Modifier.floating(RoundedCornerShape(20.dp)).widthIn(max = 260.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        HT.colors.primary, style = HT.type.footnote, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** [InfoTip] as a round button of a title bar. */
@Composable
fun HeaderInfoTip(text: String) {
    Box(Modifier.background(HT.colors.control, CircleShape), Alignment.Center) { InfoTip(text, Modifier.size(44.dp)) }
}

/** Centered above the anchor, or under it when there is no room. */
private class AboveAnchor(private val gap: Int, private val onOrigin: (TransformOrigin) -> Unit) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val above = anchorBounds.top - gap - popupContentSize.height + gap
        val y = if (above >= 0) above else anchorBounds.bottom
        onOrigin(TransformOrigin((anchorBounds.center.x - x).toFloat() / maxOf(1, popupContentSize.width), if (above >= 0) 1f else 0f))
        return IntOffset(x, y)
    }
}
