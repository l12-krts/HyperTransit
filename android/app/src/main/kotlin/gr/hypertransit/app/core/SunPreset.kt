package gr.hypertransit.app.core

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** The Mapbox Standard light preset, by default from the sun's real elevation. Port of ios Core/SunPreset.swift. */
enum class MapLight(val key: String) {
    AUTO("auto"), DAWN("dawn"), DAY("day"), DUSK("dusk"), NIGHT("night");

    /** Resolves [AUTO] for a time (unix seconds) and place. */
    fun resolved(at: Double, coordinate: LatLon): MapLight {
        if (this != AUTO) return this
        val elevation = SolarPosition.elevation(at, coordinate)
        if (elevation > 8) return DAY
        if (elevation < -6) return NIGHT
        // Twilight: morning or evening?
        val hour = Calendar.getInstance(TimeZone.getTimeZone("Europe/Athens"))
            .apply { timeInMillis = (at * 1000).toLong() }
            .get(Calendar.HOUR_OF_DAY)
        return if (hour < 12) DAWN else DUSK
    }

    companion object {
        fun of(key: String?): MapLight = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

/** NOAA-style solar elevation (accurate to well under a degree, plenty for lighting). */
object SolarPosition {
    fun elevation(unixSeconds: Double, coordinate: LatLon): Double {
        val rad = Math.PI / 180
        val n = unixSeconds / 86400 + 2440587.5 - 2451545.0
        val l = (280.460 + 0.9856474 * n) % 360
        val g = (357.528 + 0.9856003 * n) % 360 * rad
        val lambda = (l + 1.915 * sin(g) + 0.020 * sin(2 * g)) * rad
        val epsilon = (23.439 - 0.0000004 * n) * rad
        val decl = asin(sin(epsilon) * sin(lambda))
        val ra = atan2(cos(epsilon) * sin(lambda), cos(lambda))
        val gmst = (18.697374558 + 24.06570982441908 * n) % 24
        val lst = (gmst * 15 + coordinate.lon) * rad
        val hourAngle = lst - ra
        val lat = coordinate.lat * rad
        return asin(sin(lat) * sin(decl) + cos(lat) * cos(decl) * cos(hourAngle)) / rad
    }
}
