package gr.hypertransit.app.ui.sheet

import gr.hypertransit.app.Detent
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Everything the sheet's position decides. Positions are "extents": how far the sheet's top edge is above
 * the bottom of the screen, in px, so a finger moves the extent 1:1.
 */
data class SheetMetrics(
    val width: Int,
    val height: Int,
    val density: Float,
    /** Height of the status bar. */
    val top: Float,
    /** Height of on-screen navigation buttons; 0 with gesture navigation, whose thin handle the sheet may cover. */
    val buttons: Float,
) {
    private fun dp(v: Float) = v * density

    /** Gap under the resting pill and under the medium sheet. */
    private val collapsedGap = max(dp(22f), if (buttons > 0) buttons + dp(8f) else 0f)
    private val mediumGap = max(dp(6f), if (buttons > 0) buttons + dp(6f) else 0f)
    private val pill = dp(PILL_HEIGHT)

    /** Tablets and landscape keep a phone-sized sheet in the middle. */
    private val sheetWidth = min(width.toFloat(), dp(640f))

    val collapsed: Float = collapsedGap + pill
    val large: Float = height - top
    val medium: Float = (height * 0.45f).coerceIn(collapsed, max(collapsed, large))

    fun anchor(d: Detent): Float = when (d) {
        Detent.COLLAPSED -> collapsed
        Detent.MEDIUM -> medium
        Detent.LARGE -> large
    }

    /** Where the edge shows for a finger that asks for [raw]: past either end it follows less and less. */
    fun banded(raw: Float): Float = when {
        raw > large -> large + rubberBand(raw - large, dp(STRETCH_TOP))
        raw < collapsed -> collapsed - rubberBand(collapsed - raw, dp(STRETCH_BOTTOM))
        else -> raw
    }

    /** Inverse of [banded], to pick up a sheet that is past an end. */
    fun unbanded(shown: Float): Float = when {
        shown > large -> large + unRubberBand(shown - large, dp(STRETCH_TOP))
        shown < collapsed -> collapsed - unRubberBand(collapsed - shown, dp(STRETCH_BOTTOM))
        else -> shown
    }

    /**
     * Where a released sheet goes. [velocity] is in px/s, positive upward. A slow release takes the nearest
     * height to where the sheet would coast; a flick always leaves for the next one in its direction.
     */
    fun target(extent: Float, velocity: Float): Detent {
        val projected = extent + velocity * COAST_SECONDS
        val nearest = Detent.entries.minBy { abs(anchor(it) - projected) }
        if (abs(velocity) < dp(FLICK)) return nearest
        val up = velocity > 0
        val ahead = Detent.entries.filter { if (up) anchor(it) > extent else anchor(it) < extent }
        // Already past the last height in that direction.
        if (ahead.isEmpty()) return if (up) Detent.LARGE else Detent.COLLAPSED
        return if (nearest in ahead) nearest else if (up) ahead.first() else ahead.last()
    }

    /** Insets, corners and content for a position; every value changes continuously. */
    fun look(extent: Float): SheetLook {
        val toMedium = fraction(collapsed, medium, extent)
        val toLarge = fraction(medium, large, extent)
        val inset = lerp(lerp(dp(22f), dp(6f), toMedium), 0f, toLarge)
        // Pulled below its resting place, the pill keeps its shape and sinks.
        val gap = if (extent < collapsed) extent - pill else lerp(lerp(collapsedGap, mediumGap, toMedium), 0f, toLarge)
        val shownWidth = sheetWidth - 2 * inset
        // Like UIKit, a floating sheet is the full-width page scaled down a little, so text never reflows during
        // a drag. Only the title bar is laid out again on the way to the pill, which it fills at its real size.
        val contentWidth = lerp(sheetWidth - 2 * dp(22f), sheetWidth, toMedium)
        val scale = shownWidth / contentWidth
        return SheetLook(
            x = (width - shownWidth) / 2,
            y = height - extent,
            scale = scale,
            contentWidth = contentWidth,
            bodyWidth = sheetWidth,
            contentHeight = (extent - gap) / scale,
            topRadius = lerp(lerp(dp(36f), dp(40f), toMedium), dp(38f), toLarge) / scale,
            bottomRadius = lerp(lerp(dp(36f), dp(40f), toMedium), 0f, toLarge) / scale,
            bodyAlpha = fraction(collapsed + dp(12f), min(collapsed + dp(110f), medium), extent),
            handleAlpha = 1 - fraction(collapsed, collapsed + dp(60f), extent),
            scrim = toLarge * 0.2f,
        )
    }

    companion object {
        /** The search row or a page's title bar: 48 dp with 12 dp above and below. */
        const val PILL_HEIGHT = 72f
        private const val STRETCH_TOP = 40f
        private const val STRETCH_BOTTOM = 60f

        /** dp/s; anything faster is a flick. */
        private const val FLICK = 450f

        /** How long a released sheet would coast (UIScrollView's fast deceleration, 0.99 per ms). */
        private const val COAST_SECONDS = 0.099f

        /** UIKit's rubber band: starts at about half the finger's speed, never moves further than [limit]. */
        fun rubberBand(over: Float, limit: Float): Float = limit * (1 - 1 / (over * 0.55f / limit + 1))

        fun unRubberBand(shown: Float, limit: Float): Float {
            val s = min(shown / limit, 0.98f)
            return s / (1 - s) * limit / 0.55f
        }

        private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

        private fun fraction(from: Float, to: Float, v: Float) = if (to <= from) (if (v >= to) 1f else 0f) else ((v - from) / (to - from)).coerceIn(0f, 1f)
    }
}

/** How the sheet is drawn at one position. Sizes are px; content sizes are before [scale]. */
data class SheetLook(
    val x: Float,
    val y: Float,
    val scale: Float,
    val contentWidth: Float,
    val bodyWidth: Float,
    val contentHeight: Float,
    val topRadius: Float,
    val bottomRadius: Float,
    /** Page content fades out on the way to the pill; the title bar stays. */
    val bodyAlpha: Float,
    val handleAlpha: Float,
    /** Dims the map behind a large sheet. */
    val scrim: Float,
)
