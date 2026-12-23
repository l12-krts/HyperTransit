package gr.hypertransit.app.ui.sheet

import androidx.compose.animation.core.animate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import gr.hypertransit.app.Detent
import gr.hypertransit.app.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Moves the sheet: finger, flick, or a programmatic change. Every animation can be caught mid-way and starts
 * with the speed the sheet already has. [onRelease] tells the model where a drag is taking it.
 */
class SheetState(private val scope: CoroutineScope, metrics: SheetMetrics, initial: Detent, private val onRelease: (Detent) -> Unit) {
    var metrics: SheetMetrics by mutableStateOf(metrics)
        private set
    var extent: Float by mutableFloatStateOf(metrics.anchor(initial))
        private set

    val look: SheetLook get() = metrics.look(extent)

    /** Where the sheet is, or is heading. */
    var target: Detent = initial
        private set

    private var dragging = false
    private var raw = extent

    /** px/s, positive upward. */
    private var speed = 0f
    private var settling: Job? = null

    /** The screen or its insets changed: stay at the same height. */
    fun resize(new: SheetMetrics) {
        if (new == metrics) return
        metrics = new
        if (dragging) return
        settling?.cancel()
        speed = 0f
        extent = new.anchor(target)
    }

    /** Moves by [up] px, positive upward. */
    fun drag(up: Float) {
        if (!dragging) {
            settling?.cancel()
            dragging = true
            raw = metrics.unbanded(extent)
        }
        raw += up
        extent = metrics.banded(raw)
    }

    /** The finger left with [velocity] px/s, positive upward. */
    fun release(velocity: Float) {
        if (!dragging) return
        dragging = false
        speed = velocity
        animateTo(metrics.target(extent, velocity))
        onRelease(target)
    }

    fun animateTo(detent: Detent) {
        target = detent
        dragging = false
        settling?.cancel()
        settling = scope.launch {
            animate(extent, metrics.anchor(detent), speed, Motion.snappy()) { value, velocity ->
                extent = value
                speed = velocity
            }
            speed = 0f
        }
    }

    /**
     * Shares vertical drags with whatever scrolls inside: dragging up grows the sheet first, and only a full-height
     * sheet scrolls; dragging down at the top of the content moves the sheet.
     */
    val nestedScroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y >= 0) return Offset.Zero
            val position = if (dragging) raw else extent
            // Within half a pixel counts as full height, or rounding would swallow the scroll.
            val room = metrics.large - position
            if (room < 0.5f) return Offset.Zero
            val scale = look.scale
            val up = minOf(-available.y * scale, room)
            drag(up)
            return Offset(0f, -up / scale)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
            drag(-available.y * look.scale)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!dragging) return Velocity.Zero
            // Pulled up to full height, after which the content scrolled: the fling is the content's.
            val full = raw > metrics.large - 0.5f
            release(if (full) 0f else -available.y * look.scale)
            return if (full) Velocity.Zero else available
        }
    }
}

/** The sheet a page is shown in; null in a window of its own. */
val LocalSheet = staticCompositionLocalOf<SheetState?> { null }
