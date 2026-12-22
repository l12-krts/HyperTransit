package gr.hypertransit.app.system

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import androidx.core.graphics.withTranslation
import gr.hypertransit.app.map.MapIcons
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.hexColor
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws a [LiveCard] (the "Android" state of the chosen design, on its 371 × 160 points). Android puts
 * a custom notification inside its own frame, which leaves about 290 dp, so everything is placed from
 * the edges rather than scaled down. All sizes are in dp.
 */
internal class LiveCardArt(private val context: Context, private val text: LiveText) {
    private val density = context.resources.displayMetrics.density

    /** As wide as a notification leaves its content: the shade's margins, the icon's column and the end margin off the screen. */
    private val width = (context.resources.configuration.smallestScreenWidthDp - 104).coerceIn(288, 320).toFloat()
    private val right get() = width - M

    fun large(card: LiveCard): Bitmap = MapIcons.bitmap(width, HEIGHT, density) {
        drawRoundRect(RectF(0f, 0f, this@LiveCardArt.width, HEIGHT), CORNER, CORNER, fill(CARD))
        when (card) {
            is LiveCard.Walk -> walk(card)
            is LiveCard.Wait -> wait(card)
            is LiveCard.Ride -> ride(card)
            is LiveCard.Track -> track(card)
            is LiveCard.Arrived -> arrived(card)
        }
    }

    /** What stands at the start of the one-line form: the turn to take or the line. */
    fun lead(card: LiveCard): Bitmap {
        val badge = when (card) {
            is LiveCard.Wait -> card.badge
            is LiveCard.Ride -> card.badge
            is LiveCard.Track -> card.badge
            is LiveCard.Walk, is LiveCard.Arrived -> null
        }
        if (badge != null) return MapIcons.bitmap(badgeWidth(badge.label, 23f), 24f, density) { badge(badge, 0f, 12f, 23f) }
        return MapIcons.bitmap(24f, 24f, density) { arrow(12f, 12f, 21f, (card as? LiveCard.Walk)?.turns?.first()?.degrees, WHITE) }
    }

    // The five cards

    private fun Canvas.walk(c: LiveCard.Walk) {
        drawRoundRect(RectF(M, 16f, M + 24, 40f), 8f, 8f, fill(BLUE))
        icon(if (c.bike) Sym.Bicycle else Sym.Walk, M + 12, 28f, 18f, 0xFF001A3A.toInt())
        val minutes = text.minutes(c.minutes)
        text(M + 32, 33.5f, minutes, 15f, 700)
        if (!c.position.isLive) text(M + 38 + measure(minutes, 15f, 700), 33f, text.timetable, 12f, 500, DIM, max = 62f)
        headline(text.leavesAt(c), text.time(c.at))

        val tile = RectF(INSET, 52f, INSET + 126, HEIGHT - INSET)
        withClip(Path().apply { addRoundRect(tile, CORNER - INSET, CORNER - INSET, Path.Direction.CW) }) { walkMap(c, tile) }

        val x = tile.right + 14
        val turn = c.turns.first()
        arrow(x + 15, 74f, 32f, turn.degrees, WHITE)
        text(x + 38, 84.5f, text.distance(c.toNext), 28f, 800, max = right - x - 38)
        text(x, 112f, turn.name ?: text.turn(turn), 15f, 700, max = right - x)
        var at = x
        for ((i, next) in c.turns.drop(1).take(2).withIndex()) {
            val far = text.distance(next.s - c.turns[i].s)
            // The second one only where it fits.
            if (at + 18 + measure(far, 13f, 600) > right) break
            arrow(at + 7, 135f, 13f, next.degrees, DIM)
            text(at + 18, 139.5f, far, 13f, 600, DIM)
            at += 18 + measure(far, 13f, 600) + 12
        }
        if (c.turns.size == 1) text(x, 139.5f, text.almostThere, 13f, 600, DIM, max = right - x)
    }

    private fun Canvas.wait(c: LiveCard.Wait) {
        top(c.badge, c.isLive)
        headline(text.arrivesIn, text.minutesOrNow(c.minutes))
        strip(c.strip, c.badge, hollow = !c.isLive)
        foot(c.stopsAway?.let(text::stopsAway) ?: text.byTimetable, null, text.youArrive, text.time(c.arriveAt))
    }

    private fun Canvas.ride(c: LiveCard.Ride) {
        top(c.badge, c.isLive)
        headline(text.getOffIn, text.stopsOrNow(c.stopsLeft))
        strip(c.strip, c.badge, hollow = !c.isLive)
        foot(text.next, c.next, text.offAt, text.time(c.offAt))
    }

    private fun Canvas.track(c: LiveCard.Track) {
        top(c.badge, c.isLive)
        if (c.distance != null) headline(text.fromYou, text.distance(c.distance)) else headline(text.lastSeen, text.time(c.seenAt))
        val line = lineColor(c.badge)
        val stops = listOfNotNull(
            c.last?.let { Triple(text.lastStop, it, line) },
            Triple(text.nextStop, c.next ?: text.endOfLine, WHITE),
            c.near?.let { Triple(text.nearYou(c.nearMinutes), it, BLUE) },
        )
        // North stays up, so a route that runs that way gets the height of the card instead of its width.
        val wide = RectF(M + 10, 58f, right - 10, 100f)
        val tall = RectF(right - 108, 60f, right - 12, HEIGHT - 20)
        val isTall = scaleInto(c, tall) > scaleInto(c, wide)
        routeMap(c, if (isTall) tall else wide, line)
        if (isTall) {
            val room = tall.left - 14 - M
            stops.forEachIndexed { i, (label, name, color) ->
                val y = 66f + i * 33
                drawCircle(M + 3, y - 4, 3f, fill(color))
                text(M + 11, y, label, 12f, 500, DIM, max = room - 11)
                text(M + 11, y + 15, name, 14f, 700, max = room - 11)
            }
        } else {
            val columns = share(right - M - 10 * (stops.size - 1), stops.map { (label, name, _) -> max(measure(label, 12f, 500) + 11, measure(name, 14f, 700)) })
            var x = M
            stops.forEachIndexed { i, (label, name, color) ->
                drawCircle(x + 3, 122f, 3f, fill(color))
                text(x + 11, 126f, label, 12f, 500, DIM, max = columns[i] - 11)
                text(x, 143f, name, 14f, 700, max = columns[i])
                x += columns[i] + 10
            }
        }
    }

    /** Splits [room] so that what needs less than an even part leaves the rest to the others. */
    private fun share(room: Float, needs: List<Float>): List<Float> {
        var left = room
        val out = needs.toMutableList()
        needs.withIndex().sortedBy { it.value }.forEachIndexed { done, (i, need) ->
            val even = left / (needs.size - done)
            // The biggest gets all that remains.
            out[i] = if (done == needs.lastIndex) left else min(need, even)
            left -= out[i]
        }
        // Spare room goes between the columns, not after the last one.
        val spare = out.sum() - needs.sum()
        return if (spare > 0) needs.map { it + spare / needs.size } else out
    }

    private fun Canvas.arrived(c: LiveCard.Arrived) {
        drawRoundRect(RectF(M, 16f, M + 24, 40f), 8f, 8f, fill(BLUE))
        icon(Sym.Flag, M + 12, 28f, 17f, 0xFF001A3A.toInt())
        headline(text.arrivedAt, text.time(c.at))
        text(M, 100f, text.arrived, 24f, 800, max = right - M)
        text(M, 126f, c.destination, 15f, 600, DIM, max = right - M)
    }

    // Parts

    private fun Canvas.top(badge: LineBadge, isLive: Boolean) {
        val x = M + badge(badge, M, 28f, 24f) + 8
        // Only a position that was measured is called live.
        drawCircle(x + 4, 28f, 3.5f, if (isLive) fill(GREEN) else stroke(DIM, 1.6f))
        text(x + 12, 32.5f, if (isLive) text.live else text.timetable, 13f, 500, DIM, max = width / 2 - x + 8)
    }

    /** The number that matters most, always in the same corner. */
    private fun Canvas.headline(label: String, value: String) {
        text(right, 22f, label, 12f, 500, DIM, Paint.Align.RIGHT, max = width / 2 - M)
        text(right, 42f, value, 20f, 800, WHITE, Paint.Align.RIGHT, max = width / 2 - M)
    }

    private fun Canvas.foot(label: String, value: String?, endLabel: String, end: String) {
        val endStart = right - measure(end, 13f, 700)
        text(right, 148f, end, 13f, 700, WHITE, Paint.Align.RIGHT)
        text(endStart - 5, 148f, endLabel, 13f, 500, DIM, Paint.Align.RIGHT)
        val room = endStart - 5 - measure(endLabel, 13f, 500) - 12 - M
        text(M, 148f, label, 13f, 500, DIM, max = room)
        if (value != null) {
            val x = measure(label, 13f, 500) + 5
            text(M + x, 148f, value, 13f, 700, max = room - x)
        }
    }

    private fun badgeWidth(label: String, h: Float) = max(h * 1.3f, measure(label, h * 0.64f, 800) + h * 0.6f)

    private fun Canvas.badge(b: LineBadge, x: Float, y: Float, h: Float): Float {
        val w = badgeWidth(b.label, h)
        drawRoundRect(RectF(x, y - h / 2, x + w, y + h / 2), h * 0.32f, h * 0.32f, fill(argb(b.color)))
        text(x + w / 2, y + h * 0.23f, b.label, h * 0.64f, 800, argb(b.textColor), Paint.Align.CENTER)
        return w
    }

    /** Every stop to the rider's: a tube filled up to the vehicle, with the names standing on it. */
    private fun Canvas.strip(s: Strip, badge: LineBadge, hollow: Boolean) {
        val y = 122f
        val x0 = M + 8
        val x1 = right - 58
        val last = s.names.lastIndex
        val gap = (x1 - x0) / max(1, last)
        val line = lineColor(badge)
        val vehicle = s.marker?.let { x0 + gap * it.toFloat() }
        drawLine(x0, y, x1, y, stroke(ColorUtils.setAlphaComponent(line, 77), 9f))
        if (vehicle != null) drawLine(x0, y, vehicle, y, stroke(line, 9f))
        val named = namedStops(s.names.size, s.next, gap.toDouble(), NAME_ROOM)
        s.names.forEachIndexed { i, name ->
            val x = x0 + gap * i
            val isEnd = i == last
            val isNext = s.marker != null && i == s.next
            val isPassed = s.marker != null && i < s.next && !isEnd
            if (isEnd) {
                drawCircle(x, y, 8.5f, fill(BLACK))
                drawCircle(x, y, 8.5f, stroke(WHITE, 4f))
            } else {
                drawCircle(x, y, 2.2f, fill(WHITE))
            }
            if (i !in named) return@forEachIndexed
            val strong = isEnd || isNext
            val color = ColorUtils.setAlphaComponent(if (isPassed) line else WHITE, if (isPassed) 217 else if (strong) 255 else 204)
            withTranslation(x + 2, y - 15) {
                withRotation(-38f) { text(0f, 0f, name, if (strong) 12f else 11f, if (strong) 800 else 600, color, max = 76f) }
            }
        }
        if (vehicle != null) marker(vehicle, y, badge, 12f, hollow)
    }

    /** The vehicle: its mode on a white disc, cut out of the line below; only an outline where the timetable puts it. */
    private fun Canvas.marker(x: Float, y: Float, badge: LineBadge, r: Float, hollow: Boolean) {
        drawCircle(x, y, r + 3, fill(CARD))
        if (hollow) drawCircle(x, y, r - 1, stroke(WHITE, 2f)) else drawCircle(x, y, r, fill(WHITE))
        val size = r * if (hollow) 1.05f else 1.3f
        icon(Sym.of(badge.mode), x, y, size, if (hollow) WHITE else readable(argb(badge.color), WHITE, BLACK, 3.0))
    }

    /** The streets around the walker, turned so that the way ahead is up. */
    private fun Canvas.walkMap(c: LiveCard.Walk, tile: RectF) {
        drawRect(tile, fill(0xFF262B36.toInt()))
        val path = RoutePath(c.path)
        val here = path.at(c.position.s)
        val turn = headingUp(path.heading(c.position.s))
        val cosT = cos(turn).toFloat()
        val sinT = sin(turn).toFloat()
        val scale = if (c.bike) 0.34f else 0.68f
        val cx = tile.centerX()
        val cy = tile.top + tile.height() * 0.66f
        fun x(p: Pt) = cx + ((p.x - here.x).toFloat() * cosT + (p.y - here.y).toFloat() * sinT) * scale
        fun y(p: Pt) = cy - (-(p.x - here.x).toFloat() * sinT + (p.y - here.y).toFloat() * cosT) * scale
        fun line(points: List<Pt>) = Path().apply {
            points.forEachIndexed { i, p -> if (i == 0) moveTo(x(p), y(p)) else lineTo(x(p), y(p)) }
        }
        for (street in c.streets.sortedBy { it.width }) {
            val main = street.width > 1
            val meters = when (street.width) { 1 -> 6f; 2 -> 9f; else -> 12f }
            drawPath(line(street.points), stroke(if (main) 0xFF5B6475.toInt() else 0xFF454D5C.toInt(), meters * 0.68f * 1.3f))
        }
        drawPath(line(path.between(0.0, c.position.s)), stroke(0xFF8D97A8.toInt(), 4f))
        drawPath(line(path.between(c.position.s, path.length)), stroke(BLUE, 5.5f))
        val end = path.points.last()
        drawCircle(x(end), y(end), 5f, fill(BLACK))
        drawCircle(x(end), y(end), 5f, stroke(c.line?.let(::lineColor) ?: WHITE, 3.5f))
        if (c.turns.size > 1) path.at(c.turns.first().s).let { drawCircle(x(it), y(it), 4.5f, fill(WHITE)) }
        val me = Path().apply {
            moveTo(cx, cy - 13)
            lineTo(cx + 8, cy + 4)
            lineTo(cx, cy)
            lineTo(cx - 8, cy + 4)
            close()
        }
        drawPath(me, fill(if (c.position.isLive) WHITE else 0xFF262B36.toInt()))
        drawPath(me, stroke(if (c.position.isLive) 0xFF1668D8.toInt() else WHITE, 2.5f))
    }

    private fun bounds(c: LiveCard.Track): RectF? {
        val all = c.path + listOfNotNull(c.me)
        if (c.path.size < 2) return null
        return RectF(all.minOf { it.x }.toFloat(), all.minOf { it.y }.toFloat(), all.maxOf { it.x }.toFloat(), all.maxOf { it.y }.toFloat())
    }

    private fun scaleInto(c: LiveCard.Track, box: RectF): Float {
        val b = bounds(c) ?: return 0f
        return min(box.width() / max(1f, b.width()), box.height() / max(1f, b.height()))
    }

    private fun Canvas.routeMap(c: LiveCard.Track, box: RectF, color: Int) {
        val b = bounds(c) ?: return
        val scale = scaleInto(c, box)
        fun x(p: Pt) = box.centerX() + (p.x.toFloat() - b.centerX()) * scale
        fun y(p: Pt) = box.centerY() - (p.y.toFloat() - b.centerY()) * scale
        fun line(points: List<Pt>) = Path().apply {
            points.forEachIndexed { i, p -> if (i == 0) moveTo(x(p), y(p)) else lineTo(x(p), y(p)) }
        }
        val path = RoutePath(c.path)
        // Mixed, not see-through: a route that doubles back would show its joints.
        drawPath(line(c.path), stroke(ColorUtils.blendARGB(CARD, color, 0.38f), 5f))
        if (c.s > 1) drawPath(line(path.between(0.0, c.s)), stroke(color, 5f))
        if (c.me != null) {
            drawCircle(x(c.me), y(c.me), 9f, fill(ColorUtils.setAlphaComponent(BLUE, 77)))
            drawCircle(x(c.me), y(c.me), 5f, fill(BLUE))
            drawCircle(x(c.me), y(c.me), 5f, stroke(WHITE, 2f))
        }
        val at = path.at(c.s)
        marker(x(at), y(at), c.badge, 10f, hollow = !c.isLive)
    }

    /** [degrees] clockwise from straight on; null is the end of the way. */
    private fun Canvas.arrow(x: Float, y: Float, size: Float, degrees: Int?, color: Int) = withTranslation(x, y) {
        scale(size / 24, size / 24)
        if (degrees == null) {
            drawCircle(0f, 0f, 9f, stroke(color, 3f))
            drawCircle(0f, 0f, 3.5f, fill(color))
            return@withTranslation
        }
        val bent = degrees == 90 || degrees == -90
        val p = Path()
        if (bent) {
            val side = if (degrees > 0) 1f else -1f
            p.moveTo(-6 * side, 10f)
            p.lineTo(-6 * side, 1f)
            p.quadTo(-6 * side, -4f, -1 * side, -4f)
            p.lineTo(9 * side, -4f)
            p.moveTo(4 * side, -9f)
            p.lineTo(9 * side, -4f)
            p.lineTo(4 * side, 1f)
        } else {
            p.moveTo(0f, 10f)
            p.lineTo(0f, -9f)
            p.moveTo(-6f, -3f)
            p.lineTo(0f, -9f)
            p.lineTo(6f, -3f)
            rotate(degrees.toFloat())
        }
        drawPath(p, stroke(color, 3.2f))
    }

    private fun Canvas.icon(@DrawableRes id: Int, cx: Float, cy: Float, size: Float, color: Int) {
        val d = context.getDrawable(id)!!.mutate()
        d.setTint(color)
        d.setBounds(0, 0, 512, 512)
        withTranslation(cx - size / 2, cy - size / 2) {
            scale(size / 512, size / 512)
            d.draw(this)
        }
    }

    // Text

    private fun paint(size: Float, weight: Int, color: Int = WHITE) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        this.color = color
        textSize = size
        typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.SANS_SERIF, weight, false)
        else if (weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    // Measured large: a paint of a few pixels rounds every letter.
    private fun measure(s: String, size: Float, weight: Int) = paint(size * 10, weight).measureText(s) / 10

    /** Text that doesn't fit in [max] gets up to a quarter smaller before it is cut off. */
    private fun Canvas.text(
        x: Float, y: Float, s: String, size: Float, weight: Int, color: Int = WHITE, align: Paint.Align = Paint.Align.LEFT, max: Float = Float.MAX_VALUE,
    ) {
        val fitted = size * (max / measure(s, size, weight).coerceAtLeast(0.1f)).coerceIn(0.75f, 1f)
        val p = paint(fitted, weight, color).apply { textAlign = align }
        val shown = if (measure(s, fitted, weight) <= max + 0.5f) s
        else TextUtils.ellipsize(s, paint(fitted * 10, weight), max * 10, TextUtils.TruncateAt.END).toString()
        drawText(shown, x, y, p)
    }

    // Color

    private fun fill(color: Int) = MapIcons.fill(color)

    private fun stroke(color: Int, width: Float) = MapIcons.fill(color).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun argb(hex: String): Int = hexColor(hex).toArgb()

    /** The line's color, light enough to read as text on the card. */
    private fun lineColor(b: LineBadge): Int = readable(argb(b.color), CARD, WHITE, 5.0)

    /** [color] moved toward [toward] until it stands out from [on]. */
    private fun readable(color: Int, on: Int, toward: Int, contrast: Double): Int {
        var c = color
        var i = 0
        while (ColorUtils.calculateContrast(c, on) < contrast && i++ < 20) c = ColorUtils.blendARGB(c, toward, 0.08f)
        return c
    }

    companion object {
        /** The card's own color, in light and dark alike. */
        const val CARD = 0xFF24232B.toInt()
        const val HEIGHT = 160f
        private const val M = 14f
        private const val CORNER = 20f
        private const val INSET = 8f
        private const val NAME_ROOM = 19.0
        private const val WHITE = Color.WHITE
        private const val BLACK = Color.BLACK
        private const val DIM = 0xB0FFFFFF.toInt()
        private const val BLUE = 0xFF5AA9FF.toInt()
        private const val GREEN = 0xFF6FE08A.toInt()
    }
}
