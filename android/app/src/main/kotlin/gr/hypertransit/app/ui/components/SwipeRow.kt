package gr.hypertransit.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.ui.theme.Motion
import gr.hypertransit.app.ui.theme.SymIcon
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** iOS `swipeActions` with one button: a short swipe to the left reveals it, a long one runs it. */
@Composable
fun SwipeRow(@DrawableRes sym: Int, label: String, color: Color, background: Color, onAction: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(1) }
    val button = with(LocalDensity.current) { 74.dp.toPx() }
    val flick = with(LocalDensity.current) { 400.dp.toPx() }
    fun close() = scope.launch { offset.animateTo(0f, Motion.snappy(0.35)) }
    fun run() {
        close()
        onAction()
    }

    Box(
        Modifier
            .onSizeChanged { width = it.width }
            .semantics(mergeDescendants = true) { customActions = listOf(CustomAccessibilityAction(label) { onAction(); true }) }
            .draggable(
                rememberDraggableState { d -> scope.launch { offset.snapTo((offset.value + d).coerceIn(-width.toFloat(), 0f)) } },
                Orientation.Horizontal,
                onDragStopped = { velocity ->
                    when {
                        offset.value < -width * 0.55f -> {
                            Haptics.rigid()
                            run()
                        }
                        velocity < -flick || (velocity < flick && offset.value < -button / 2) -> offset.animateTo(-button, Motion.snappy(0.35), velocity)
                        else -> offset.animateTo(0f, Motion.snappy(0.35), velocity)
                    }
                },
            ),
    ) {
        Box(Modifier.matchParentSize().clearAndSetSemantics {}) {
            if (offset.value < 0f) {
                val revealed = with(LocalDensity.current) { (-offset.value).toDp() }
                Box(
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(revealed).pressable(RectangleShape, color = color, pressed = color) { run() },
                    Alignment.Center,
                ) { SymIcon(sym, size = 22.dp, tint = Color.White) }
            }
        }
        Box(Modifier.offset { IntOffset(offset.value.roundToInt(), 0) }.background(background)) { content() }
    }
}
