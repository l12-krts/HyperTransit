package gr.hypertransit.app.core

import android.content.Context
import android.text.format.DateFormat
import gr.hypertransit.app.R
import java.util.Date
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** True when the interface is running in Greek. */
val prefersGreek: Boolean get() = Locale.getDefault().language == "el"

fun nowSeconds(): Double = System.currentTimeMillis() / 1000.0

/** Short relative and clock times, durations and distances. All times are unix seconds. */
object Format {
    /** "now", "2 min", or "14:05" once it is an hour away. */
    fun minutesUntil(context: Context, at: Double, now: Double = nowSeconds()): String {
        val m = floor((at - now) / 60).toInt()
        return when {
            m <= 0 -> context.getString(R.string.now)
            m < 60 -> context.getString(R.string.minutes, m)
            else -> time(context, at)
        }
    }

    /** "14:05" or "2:05 PM", as the phone is set. */
    fun time(context: Context, at: Double): String = DateFormat.getTimeFormat(context).format(Date((at * 1000).toLong()))

    fun duration(context: Context, seconds: Double): String {
        val m = max(1, (seconds / 60).roundToInt())
        return if (m < 60) context.getString(R.string.minutes, m) else context.getString(R.string.hours_minutes, m / 60, m % 60)
    }

    /** "+3 min" / "-2 min". */
    fun delay(context: Context, seconds: Double): String {
        val m = (seconds / 60).toInt()
        return if (m > 0) context.getString(R.string.minutes_late, m) else context.getString(R.string.minutes, m)
    }

    /** Like [distance], in steps a walker can tell apart: "70 m", "180 m", "1.2 km". */
    fun roughDistance(meters: Double, locale: Locale = Locale.getDefault()): String {
        val step = if (locale.country in IMPERIAL) 50 / 3.28084 else 10.0
        return distance(max(1.0, (meters / step).roundToInt().toDouble()) * step, locale)
    }

    private val IMPERIAL = setOf("US", "GB", "LR", "MM")

    /** "70 m", "1.2 km"; feet and miles where roads use them. */
    fun distance(meters: Double, locale: Locale = Locale.getDefault()): String {
        val imperial = locale.country in IMPERIAL
        if (!imperial) return if (meters < 1000) "${meters.roundToInt()} m" else String.format(locale, "%.1f km", meters / 1000)
        val feet = meters * 3.28084
        return if (feet < 1000) "${feet.roundToInt()} ft" else String.format(locale, "%.1f mi", meters / 1609.344)
    }
}
