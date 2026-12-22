package gr.hypertransit.app.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.annotation.DrawableRes
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import com.mapbox.maps.extension.style.image.ImageExtensionImpl
import com.mapbox.maps.extension.style.image.image
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Mode
import gr.hypertransit.app.core.PointOfService
import gr.hypertransit.app.core.Stop
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Station, stop and vehicle artwork, drawn at the screen's density. Port of ios Map/MapIcons.swift
 * and Map/MapImages.swift; sizes are dp.
 *
 * Stations served by several modes get a stack (Σταθμός Λαρίσης → OSE + Proastiakos + Metro); bus
 * stops served by trolleys get a blue bus + purple trolleybus stack.
 */
internal object MapIcons {
    const val RAIL_SIZE = 22f
    const val STOP_SIZE = 18f

    /** Operator artwork where there is any; buses and trolleys get a colored tile with a glyph. */
    private enum class Logo(val key: String, @param:DrawableRes val artwork: Int?, val color: Int = Color.WHITE) {
        OSE("ose", R.drawable.logo_ose),
        PROASTIAKOS("proastiakos", R.drawable.logo_proastiakos),
        METRO("metro", R.drawable.logo_metro),
        TRAM("tram", R.drawable.logo_tram),
        BUS("bus", null, Color.rgb(20, 92, 219)),
        TROLLEY("trolley", null, Color.rgb(140, 61, 191)),
        KTEL("ktel", R.drawable.logo_ktel),
        MUNICIPAL("municipal", R.drawable.logo_municipal),
    }

    /** Rail stations are any ordered subset of these four. */
    private val railOrder = listOf(Logo.OSE, Logo.PROASTIAKOS, Logo.METRO, Logo.TRAM)
    val stopKeys = listOf("bus", "trolley", "bus+trolley", "ktel", "municipal")

    /** Every rail stack the map can ask for ("metro", "ose+proastiakos+metro", …). */
    val railKeys: List<String> = (1 until (1 shl railOrder.size)).map { mask ->
        railOrder.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString("+") { it.key }
    }

    /** Icon key for a bus-type stop from its served modes. */
    fun stopKey(stop: Stop): String {
        if (stop.id.startsWith("ktel:")) return "ktel"
        if (Mode.MUNICIPAL in stop.modes) return "municipal"
        val trolley = Mode.TROLLEY in stop.modes
        return if (trolley && Mode.BUS in stop.modes) "bus+trolley" else if (trolley) "trolley" else "bus"
    }

    /** Logo stack for a rail station that is not part of the network clusters. */
    fun railKey(stop: Stop): String = buildList {
        if (Mode.SUBURBAN in stop.modes) add("proastiakos")
        if (Mode.METRO in stop.modes) add("metro")
        if (Mode.TRAM in stop.modes) add("tram")
    }.joinToString("+").ifEmpty { "metro" }

    /** Everything the main map's layers refer to by name. */
    fun styleImages(context: Context): List<ImageExtensionImpl> {
        val density = context.resources.displayMetrics.density
        return buildList {
            railKeys.forEach { add(image("icon-$it", stack(context, it, RAIL_SIZE, density))) }
            stopKeys.forEach { add(image("icon-$it", stack(context, it, STOP_SIZE, density))) }
            PointOfService.Kind.entries.forEach { add(image("pos-${it.key}", pointOfService(context, it, density))) }
            add(image("bike-glyph", glyph(context, R.drawable.sym_bicycle, 15f, density)))
            add(image("route-arrow", routeArrow(density)))
            // A mask the map tints per line.
            add(image("vehicle-arrow", vehicleArrow(density)) { sdf(true) })
        }
    }

    /** The logo stack for [key]: tiles of [size] with a 2 dp margin for their white outline. */
    fun stack(context: Context, key: String, size: Float, density: Float): Bitmap {
        val logos = key.split("+").mapNotNull { k -> Logo.entries.firstOrNull { it.key == k } }
        val overlap = if (logos.size > 1) size * 0.16f else 0f
        return bitmap(size * logos.size - overlap * max(0, logos.size - 1) + 4, size + 4, density) {
            logos.forEachIndexed { i, logo ->
                val x = 2 + i * (size - overlap)
                draw(context, logo, RectF(x, 2f, x + size, 2 + size))
            }
        }
    }

    private fun Canvas.draw(context: Context, logo: Logo, r: RectF) {
        val radius = r.width() * 0.28f
        // White outline so overlapping logos stay legible on any map.
        drawRoundRect(RectF(r).apply { inset(-1.5f, -1.5f) }, radius + 1.5f, radius + 1.5f, fill(Color.WHITE))
        drawRoundRect(r, radius, radius, fill(logo.color))
        if (logo.artwork != null) {
            // Official artwork comes in any aspect (Proastiakos is wide): aspect-fit on a white tile.
            val art = context.getDrawable(logo.artwork)!!
            val scale = min(r.width() / art.intrinsicWidth, r.height() / art.intrinsicHeight)
            drawable(context, logo.artwork, r.centerX(), r.centerY(), art.intrinsicWidth * scale, art.intrinsicHeight * scale)
            return
        }
        val trolley = logo == Logo.TROLLEY
        // The symbol fills about 5/6 of its 24 dp box, hence the box is larger than the glyph should be.
        val box = r.width() * (if (trolley) 0.48f else 0.6f) * 1.2f
        drawable(context, R.drawable.sym_bus, r.centerX(), r.centerY() + if (trolley) r.height() * 0.08f else 0f, box, box)
        if (!trolley) return
        // Two trolley poles reaching up to the overhead wires.
        val poles = stroke(Color.WHITE, max(1f, r.width() * 0.07f))
        val top = r.top + r.height() * 0.14f
        val bottom = r.top + r.height() * 0.36f
        drawLine(r.centerX() - r.width() * 0.08f, bottom, r.centerX() + r.width() * 0.12f, top, poles)
        drawLine(r.centerX() + r.width() * 0.06f, bottom, r.centerX() + r.width() * 0.26f, top, poles)
    }

    /** A colored disc with a white glyph: orange ticket sales, purple personal-card issuing, light blue lifts. */
    private fun pointOfService(context: Context, kind: PointOfService.Kind, density: Float): Bitmap {
        val (color, symbol) = when (kind) {
            PointOfService.Kind.TICKET -> Color.rgb(255, 148, 0) to R.drawable.sym_ticket_fill
            PointOfService.Kind.CARD -> Color.rgb(176, 82, 222) to R.drawable.sym_card_fill
            PointOfService.Kind.ELEVATOR -> Color.rgb(89, 199, 250) to R.drawable.sym_swap
        }
        return bitmap(20f, 20f, density) {
            drawCircle(10f, 10f, 10f, fill(Color.WHITE))
            drawCircle(10f, 10f, 8f, fill(color))
            drawable(context, symbol, 10f, 10f, 12f, 12f)
        }
    }

    private fun glyph(context: Context, @DrawableRes symbol: Int, size: Float, density: Float): Bitmap =
        bitmap(size, size, density) { drawable(context, symbol, size / 2, size / 2, size, size) }

    /** Upward chevron, rotated by the vehicle's bearing. */
    private fun vehicleArrow(density: Float): Bitmap = bitmap(24f, 24f, density) {
        val p = Path().apply {
            moveTo(12f, 4f)
            lineTo(19f, 17f)
            lineTo(12f, 13.5f)
            lineTo(5f, 17f)
            close()
        }
        drawPath(p, fill(Color.BLACK))
    }

    /** Chevron pointing along a route (to the right: line-placed icons follow the line's direction). */
    private fun routeArrow(density: Float): Bitmap = bitmap(12f, 12f, density) {
        val p = Path().apply {
            moveTo(4.2f, 2.8f)
            lineTo(7.8f, 6f)
            lineTo(4.2f, 9.2f)
        }
        drawPath(p, stroke(Color.WHITE, 1.9f))
    }

    /** The soft shadow of [icon], [blur] px around it on every side. */
    fun shadow(icon: Bitmap, blur: Float): Bitmap {
        val margin = ceil(blur).toInt()
        return createBitmap(icon.width + 2 * margin, icon.height + 2 * margin).also {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            }
            Canvas(it).drawBitmap(icon.extractAlpha(), margin.toFloat(), margin.toFloat(), paint)
        }
    }

    // The dropped pin

    const val PIN_HEAD = 38f
    const val PIN_HEIGHT = 52f

    /** Room around the pin for its shadow. */
    const val PIN_MARGIN = 10f

    /** The red pin, its tip at the bottom center of the area inside [PIN_MARGIN]. */
    fun pin(density: Float): Bitmap = bitmap(PIN_HEAD + 2 * PIN_MARGIN, PIN_HEIGHT + 2 * PIN_MARGIN, density) {
        translate(PIN_MARGIN, PIN_MARGIN)
        val shape = pinShape(PIN_HEAD, PIN_HEIGHT)
        drawPath(
            shape,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = gradient(0f, PIN_HEIGHT, Color.rgb(255, 107, 94), Color.rgb(237, 43, 43), Color.rgb(194, 18, 28))
                setShadowLayer(6f, 0f, 2f, Color.argb(71, 0, 0, 0))
            },
        )
        // Light catching the top edge.
        drawPath(
            shape,
            stroke(Color.WHITE, 1.2f).apply { shader = gradient(0f, PIN_HEIGHT / 2, Color.argb(166, 255, 255, 255), Color.argb(13, 255, 255, 255)) },
        )
        drawCircle(PIN_HEAD / 2, PIN_HEAD / 2, 7.5f, fill(Color.WHITE).apply { setShadowLayer(1.7f, 0f, 0.5f, Color.argb(89, 128, 0, 13)) })
    }

    /** The pin's contact shadow on the ground. */
    fun pinGround(density: Float): Bitmap = bitmap(27f, 18f, density) {
        val paint = fill(Color.argb(82, 0, 0, 0)).apply { maskFilter = BlurMaskFilter(3f, BlurMaskFilter.Blur.NORMAL) }
        drawOval(RectF(6f, 6f, 21f, 12f), paint)
    }

    /** A round head running down into a point at the bottom center. */
    private fun pinShape(width: Float, height: Float): Path {
        val r = width / 2
        // The sides leave the head along its tangent at this angle below the horizontal.
        val a = 32.0
        val sinA = sin(Math.toRadians(a)).toFloat()
        val cosA = cos(Math.toRadians(a)).toFloat()
        val rightX = r + r * cosA
        val leftX = r - r * cosA
        val sideY = r + r * sinA
        val reach = (height - sideY) * 0.5f
        val dx = reach * sinA
        val dy = reach * cosA
        val nib = 1.6f // the tip is slightly rounded
        val nibY = height - nib
        val flareX = nib + 2.4f
        val flareY = nibY - reach * 0.55f
        return Path().apply {
            arcTo(RectF(0f, 0f, width, width), (180 - a).toFloat(), (180 + 2 * a).toFloat(), true)
            cubicTo(rightX - dx, sideY + dy, r + flareX, flareY, r + nib, nibY)
            quadTo(r, height + nib * 0.4f, r - nib, nibY)
            cubicTo(r - flareX, flareY, leftX + dx, sideY + dy, leftX, sideY)
            close()
        }
    }

    // Drawing

    /** A bitmap of [width] × [height] dp whose canvas is in dp. */
    fun bitmap(width: Float, height: Float, density: Float, draw: Canvas.() -> Unit): Bitmap =
        createBitmap(ceil(width * density).toInt(), ceil(height * density).toInt()).also {
            Canvas(it).apply {
                scale(density, density)
                draw()
            }
        }

    /** Draws a drawable of [width] × [height] around a center. Bounds are whole numbers, so it is laid out large and scaled. */
    fun Canvas.drawable(context: Context, @DrawableRes id: Int, cx: Float, cy: Float, width: Float, height: Float) {
        val d = context.getDrawable(id)!!.mutate()
        d.setBounds(0, 0, 512, 512)
        withSave {
            translate(cx - width / 2, cy - height / 2)
            scale(width / 512, height / 512)
            d.draw(this)
        }
    }

    fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color }

    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.color = color
        it.style = Paint.Style.STROKE
        it.strokeWidth = width
        it.strokeCap = Paint.Cap.ROUND
        it.strokeJoin = Paint.Join.ROUND
    }

    private fun gradient(top: Float, bottom: Float, vararg colors: Int) =
        LinearGradient(0f, top, 0f, bottom, colors, null, Shader.TileMode.CLAMP)
}
