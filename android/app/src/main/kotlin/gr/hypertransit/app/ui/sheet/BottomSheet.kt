package gr.hypertransit.app.ui.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.Detent
import gr.hypertransit.app.R
import gr.hypertransit.app.ui.theme.HT
import kotlin.math.roundToInt

/** The persistent sheet over the map: a floating pill, a floating card, or a page below the status bar. */
@Composable
fun BottomSheet(state: SheetState, onMove: (Detent) -> Unit, content: @Composable () -> Unit) {
    val covering by remember(state) { derivedStateOf { state.look.scrim > 0.1f } }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Color.Black, alpha = state.look.scrim) }
            // A large sheet leaves a strip of map at the top; it is only decoration.
            .then(if (covering) Modifier.pointerInput(Unit) {} else Modifier),
    )
    val drag = rememberDraggableState { state.drag(-it * state.look.scale) }
    val description = stringResource(R.string.resize_panel)
    Box(
        Modifier
            .layout { measurable, constraints ->
                val look = state.look
                val page = measurable.measure(
                    Constraints.fixed(look.contentWidth.roundToInt(), look.contentHeight.roundToInt().coerceAtLeast(0)),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    page.placeWithLayer(0, 0) {
                        translationX = look.x
                        translationY = look.y
                        scaleX = look.scale
                        scaleY = look.scale
                        transformOrigin = TransformOrigin(0f, 0f)
                        shape = RoundedCornerShape(look.topRadius, look.topRadius, look.bottomRadius, look.bottomRadius)
                        // Below 1 the shadow is also drawn under the sheet; without it a light gap shows along the bottom edge.
                        alpha = 0.999f
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        shadowElevation = 14.dp.toPx()
                        ambientShadowColor = Color.Black.copy(alpha = 0.5f)
                        spotShadowColor = Color.Black.copy(alpha = 0.35f)
                    }
                }
            }
            .graphicsLayer {
                shape = state.look.let { RoundedCornerShape(it.topRadius, it.topRadius, it.bottomRadius, it.bottomRadius) }
                clip = true
            }
            .background(HT.colors.background)
            .nestedScroll(state.nestedScroll)
            .draggable(drag, Orientation.Vertical, onDragStopped = { state.release(-it * state.look.scale) }),
    ) {
        CompositionLocalProvider(LocalSheet provides state, content = content)
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .semantics {
                    contentDescription = description
                    role = Role.Button
                    onClick {
                        onMove(if (state.target == Detent.MEDIUM) Detent.LARGE else if (state.target == Detent.LARGE) Detent.COLLAPSED else Detent.MEDIUM)
                        true
                    }
                }
                .padding(top = 5.dp)
                .size(36.dp, 5.dp)
                .graphicsLayer { alpha = state.look.handleAlpha }
                .background(HT.colors.tertiary, CircleShape),
        )
    }
}

/**
 * The part of a page under its title bar. It keeps the full width of the screen (see [SheetMetrics.look]) and
 * fades out on the way to the pill.
 */
@Composable
fun SheetBody(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val sheet = LocalSheet.current
    if (sheet == null) {
        Box(modifier) { content() }
        return
    }
    Box(
        modifier
            .graphicsLayer { alpha = sheet.look.bodyAlpha }
            .layout { measurable, constraints ->
                val width = sheet.look.bodyWidth.roundToInt()
                val body = measurable.measure(Constraints.fixed(width, constraints.maxHeight))
                layout(constraints.maxWidth, constraints.maxHeight) { body.place((constraints.maxWidth - width) / 2, 0) }
            },
    ) { content() }
}
