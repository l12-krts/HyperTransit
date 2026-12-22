package gr.hypertransit.app.map

import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mapbox.maps.MapView
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.ViewAnnotationAnchor
import com.mapbox.maps.viewannotation.OnViewAnnotationUpdatedListener
import com.mapbox.maps.viewannotation.annotationAnchor
import com.mapbox.maps.viewannotation.geometry
import com.mapbox.maps.viewannotation.viewAnnotationOptions
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.LocalReduceMotion
import gr.hypertransit.app.ui.theme.Motion
import kotlin.math.ceil
import kotlin.math.max
import kotlinx.coroutines.delay

/** iOS `.easeOut` */
internal val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)

private const val GROWN = 1.45f
private const val TEXT_GROWN = 1.25f

/**
 * The selected station or stop, drawn over the map in place of its icon. It starts as the map draws
 * it (icon, name underneath), then the icon grows with a bounce while the name slides up beside it,
 * larger. Port of `SelectedStopMarker` in ios Map/MapMarkers.swift.
 */
@Composable
internal fun SelectedStopMarker(view: MapView, marker: SelectedMarker) {
    val context = LocalContext.current
    // Sized like the map's own labels, which don't follow the font size setting.
    val density = Density(LocalDensity.current.density)
    val dark = HT.colors.isDark
    val reduceMotion = LocalReduceMotion.current
    // The icon's scale in the map layer at the zoom the map flies to (z16).
    val base = if (marker.isBusStop) 0.85f else 1.1f
    val iconSize = if (marker.isBusStop) MapIcons.STOP_SIZE else MapIcons.RAIL_SIZE

    // Drawn at its grown size, so it is sharp where it comes to rest.
    val sharp = density.density * base * GROWN
    val icon = remember(marker.icon, sharp) { MapIcons.stack(context, marker.icon, iconSize, sharp) }
    val shadow = remember(icon) { MapIcons.shadow(icon, 6 * density.density) }
    val measurer = rememberTextMeasurer()
    val text = remember(marker.name, density) {
        val style = with(density) { TextStyle(fontSize = 12.dp.toSp(), fontWeight = FontWeight.SemiBold) }
        measurer.measure(marker.name, style, softWrap = false, maxLines = 1, density = density)
    }

    // Everything below is px. `icon` is the grown icon.
    val dp = density.density
    val halfW = icon.width / 2f
    val halfH = icon.height / 2f
    val gap = 7 * dp
    // Big enough for the grown icon plus the label on either side, so the icon stays centered on
    // the coordinate whatever the label does.
    val size = IntSize(
        ceil(2 * (halfW + gap + text.size.width * TEXT_GROWN) + 8 * dp).toInt(),
        ceil(2 * max(halfH + 12 * dp, halfH / GROWN + 3 * dp + text.size.height * TEXT_GROWN) + 8 * dp).toInt(),
    )

    MapAnnotation(view, marker.coordinate, size) { placed ->
        val grown = remember { Animatable(if (reduceMotion) 1f else 0f) }
        LaunchedEffect(placed) {
            if (!placed) return@LaunchedEffect
            delay(40)
            grown.animateTo(1f, Motion.bouncy(0.55, extraBounce = 0.22))
        }
        Canvas(Modifier.size(with(density) { DpSize(size.width.toDp(), size.height.toDp()) })) {
            val t = grown.value
            val iconScale = lerp(1 / GROWN, 1f, t)
            image(shadow, center + Offset(0f, 2 * dp), iconScale, 0.25f * t.coerceIn(0f, 1f))
            image(icon, center, iconScale, 1f)
            // Under the icon like the map's label, then beside it.
            val under = Offset(0f, halfH / GROWN + 3 * dp + text.size.height / 2f)
            val beside = Offset(halfW + gap + text.size.width * TEXT_GROWN / 2, 0f)
            label(text, center + under + (beside - under) * t, lerp(1f, TEXT_GROWN, t), dark, 3 * dp)
        }
    }
}

private fun DrawScope.label(text: TextLayoutResult, at: Offset, scale: Float, dark: Boolean, halo: Float) = withTransform({
    translate(at.x - text.size.width / 2f, at.y - text.size.height / 2f)
    scale(scale, scale, Offset(text.size.width / 2f, text.size.height / 2f))
}) {
    drawText(text, if (dark) Color.Black.copy(alpha = 0.8f) else Color.White, drawStyle = Stroke(halo, join = StrokeJoin.Round))
    drawText(text, if (dark) Color.White else Color(0xFF1A1A1A), drawStyle = Fill)
}

/** Draws [bitmap] around [at]. */
private fun DrawScope.image(bitmap: Bitmap, at: Offset, scale: Float, alpha: Float) = withTransform({
    translate(at.x - bitmap.width / 2f, at.y - bitmap.height / 2f)
    scale(scale, scale, Offset(bitmap.width / 2f, bitmap.height / 2f))
}) {
    drawImage(bitmap.asImageBitmap(), alpha = alpha)
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

/**
 * The red pin for a dropped point or a place. It springs up out of the spot it marks, then wiggles
 * on its tip until it settles. Port of `DroppedPinMarker` in ios Map/MapMarkers.swift.
 *
 * The tip is at the exact center of the frame, so both the scale and the wiggle turn around the
 * marked point.
 */
@Composable
internal fun DroppedPinMarker(view: MapView, at: LatLon) {
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val pin = remember(density) { MapIcons.pin(density.density) }
    val ground = remember(density) { MapIcons.pinGround(density.density) }
    val frame = DpSize(120.dp, 150.dp)
    val size = with(density) { IntSize(frame.width.roundToPx(), frame.height.roundToPx()) }

    MapAnnotation(view, at, size) { placed ->
        val scale = remember { Animatable(if (reduceMotion) 1f else 0.01f) }
        val angle = remember { Animatable(0f) }
        val opacity = remember { Animatable(0f) }
        LaunchedEffect(placed) {
            if (!placed) return@LaunchedEffect
            delay(30)
            if (reduceMotion) {
                opacity.animateTo(1f, tween(200, easing = EaseOut))
                return@LaunchedEffect
            }
            opacity.snapTo(1f)
            scale.animateTo(1f, Motion.spring(duration = 0.42, bounce = 0.52))
        }
        LaunchedEffect(placed) {
            if (!placed || reduceMotion) return@LaunchedEffect
            // As it overshoots, tip it to one side and let a loose spring swing it back upright.
            delay(30 + 130)
            angle.animateTo(-9f, tween(90, easing = EaseOut))
            angle.animateTo(0f, Motion.interpolating(stiffness = 420.0, damping = 9.5))
        }
        val margin = with(density) { MapIcons.PIN_MARGIN.dp.toPx() }
        Canvas(Modifier.size(frame)) {
            if (opacity.value == 0f) return@Canvas
            // Contact shadow on the ground; it stays put while the pin moves.
            image(ground, center, scale.value, opacity.value)
            withTransform({
                rotate(angle.value, center)
                scale(scale.value, scale.value, center)
                translate(center.x - pin.width / 2f, center.y - pin.height + margin)
            }) {
                drawImage(pin.asImageBitmap(), alpha = opacity.value)
            }
        }
    }
}

/**
 * Compose content centered on a coordinate, moved by the map itself in step with its own frames.
 * The content is told once the map has put it in place: started earlier, an animation would play
 * its first frames unseen. Decoration only, so TalkBack skips it and touches reach the map.
 */
@Composable
private fun MapAnnotation(view: MapView, at: LatLon, size: IntSize, content: @Composable (placed: Boolean) -> Unit) {
    val parent = rememberCompositionContext()
    val current by rememberUpdatedState(content)
    DisposableEffect(view, at, size) {
        val manager = view.viewAnnotationManager
        var placed by mutableStateOf(false)
        val host = ComposeView(view.context).apply {
            layoutParams = FrameLayout.LayoutParams(size.width, size.height)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            // The map detaches and re-attaches annotations; their state must live through that.
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setParentCompositionContext(parent)
            // Tells the SDK to attach the view before measuring it, which Compose needs.
            setTag(com.mapbox.maps.R.id.composeView, true)
            setContent { current(placed) }
        }
        val listener = object : OnViewAnnotationUpdatedListener {
            override fun onViewAnnotationPositionUpdated(view: View, leftTopCoordinate: ScreenCoordinate, width: Double, height: Double) {
                if (view === host) placed = true
            }
        }
        manager.addOnViewAnnotationUpdatedListener(listener)
        manager.addViewAnnotation(
            host,
            viewAnnotationOptions {
                geometry(at.point)
                width(size.width.toDouble())
                height(size.height.toDouble())
                allowOverlap(true)
                allowOverlapWithPuck(true)
                ignoreCameraPadding(true)
                annotationAnchor { anchor(ViewAnnotationAnchor.CENTER) }
            },
        )
        onDispose {
            manager.removeOnViewAnnotationUpdatedListener(listener)
            manager.removeViewAnnotation(host)
            // Replacing the strategy unhooks the old one from the activity's lifecycle, which would keep the view alive.
            host.setViewCompositionStrategy(NoStrategy)
            host.disposeComposition()
        }
    }
}

private object NoStrategy : ViewCompositionStrategy {
    override fun installFor(view: AbstractComposeView): () -> Unit = {}
}
