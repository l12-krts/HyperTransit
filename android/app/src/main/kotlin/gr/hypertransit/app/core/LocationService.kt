package gr.hypertransit.app.core

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.location.LocationRequestCompat
import kotlin.math.abs
import kotlin.math.atan2

/** The rider's position and heading. Port of ios Core/LocationService.swift. */
class LocationService(private val context: Context) {
    /** Null until the first fix, or without permission. */
    var coordinate: LatLon? by mutableStateOf(null)
        private set

    /** Radius around [coordinate], in meters. */
    var accuracy: Double? by mutableStateOf(null)
        private set

    /** Degrees clockwise from true north. */
    var heading: Double? by mutableStateOf(null)
        private set

    /** What to keep listening for after the app has left the screen. */
    enum class Background { NOTHING, ROUGH, PRECISE }

    private enum class Running { OFF, FULL, ROUGH, PRECISE }

    private val manager = context.getSystemService(LocationManager::class.java)
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)

    /** What is being listened to: how closely, and with precise location or not. */
    private var running = Running.OFF
    private var precise = false
    private var visibleActivities = 0
    private var background = Background.NOTHING
    private var seenAt = 0L
    private var last: Location? = null
    private var declination = 0.0
    private var headingAt = 0L

    init {
        (context.applicationContext as Application).registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                visibleActivities++
                if (running != Running.OFF) start()
            }

            override fun onActivityStopped(activity: Activity) {
                visibleActivities--
                // A recreated activity starts before the old one stops counting; the new one keeps things on.
                if (visibleActivities == 0 && running != Running.OFF && !activity.isChangingConfigurations) leaveScreen()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** Starts updates if location is allowed; safe to call again (after the permission answer, on every return to the app). */
    fun start() {
        run(Running.FULL)
    }

    /** Stops updates. */
    fun stop() {
        running = Running.OFF
        sensors.unregisterListener(compass)
        try {
            LocationManagerCompat.removeUpdates(manager, fixes)
        } catch (_: SecurityException) {
            // Permission was taken away, and the updates with it.
        }
    }

    /** Keeps updates coming, less often, while the app is in the background with a trip or a vehicle followed. */
    fun keepInBackground(what: Background) {
        if (background == what) return
        background = what
        if (visibleActivities == 0 && running != Running.OFF) leaveScreen()
    }

    private fun leaveScreen() = when (background) {
        Background.NOTHING -> stop()
        Background.ROUGH -> run(Running.ROUGH)
        Background.PRECISE -> run(Running.PRECISE)
    }

    /** The position, unless nothing has been heard for longer than [seconds], as in a tunnel. */
    fun recent(seconds: Double): LatLon? = coordinate?.takeIf { (SystemClock.elapsedRealtimeNanos() - seenAt) / 1e9 <= seconds }

    private fun run(level: Running) {
        val fine = granted(ACCESS_FINE_LOCATION)
        if (!fine && !granted(ACCESS_COARSE_LOCATION)) {
            stop()
            return
        }
        if (running == level && precise == fine) return
        stop()
        running = level
        precise = fine
        val full = level == Running.FULL
        val request = LocationRequestCompat.Builder(if (full) 1_000L else 10_000L)
            .setQuality(if (level == Running.ROUGH) LocationRequestCompat.QUALITY_BALANCED_POWER_ACCURACY else LocationRequestCompat.QUALITY_HIGH_ACCURACY)
            .build()
        for (provider in providers(fine)) {
            try {
                // Something to show until the first fix.
                manager.getLastKnownLocation(provider)?.takeIf { age(it) < 300 }?.let(::take)
                LocationManagerCompat.requestLocationUpdates(manager, provider, request, fixes, Looper.getMainLooper())
            } catch (_: SecurityException) {
                // Permission was taken away since the check above.
            }
        }
        if (full) startCompass()
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PERMISSION_GRANTED

    /** Android's own blend where there is one, otherwise satellites and networks side by side. */
    private fun providers(fine: Boolean): List<String> {
        val all = manager.allProviders
        if (Build.VERSION.SDK_INT >= 31 && LocationManager.FUSED_PROVIDER in all) return listOf(LocationManager.FUSED_PROVIDER)
        return listOfNotNull(LocationManager.GPS_PROVIDER.takeIf { fine }, LocationManager.NETWORK_PROVIDER).filter { it in all }
    }

    private val fixes = LocationListenerCompat { take(it) }

    private fun take(l: Location) {
        val old = last
        if (old != null && !supersedes(l.accuracy, old.accuracy, (l.elapsedRealtimeNanos - old.elapsedRealtimeNanos) / 1e9)) return
        seenAt = l.elapsedRealtimeNanos
        // Standing still is news for [recent] alone.
        if (old != null && l.distanceTo(old) < 10 && l.accuracy > old.accuracy * 0.7f) return
        last = l
        coordinate = LatLon(l.latitude, l.longitude)
        accuracy = if (l.hasAccuracy()) l.accuracy.toDouble() else null
        declination = GeomagneticField(l.latitude.toFloat(), l.longitude.toFloat(), l.altitude.toFloat(), System.currentTimeMillis())
            .declination.toDouble()
    }

    private fun age(l: Location) = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1e9

    // Compass

    private fun startCompass() {
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensors.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
            ?: return
        sensors.registerListener(compass, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    private val compass = object : SensorEventListener {
        private val matrix = FloatArray(9)

        override fun onSensorChanged(event: SensorEvent) {
            if (event.timestamp - headingAt < 80_000_000) return
            // Some phones send a fifth value older Android versions choke on.
            SensorManager.getRotationMatrixFromVector(matrix, event.values.copyOf(minOf(4, event.values.size)))
            val new = trueHeading(matrix, display?.rotation ?: Surface.ROTATION_0, declination) ?: return
            val old = heading
            if (old != null && abs(Math.IEEEremainder(new - old, 360.0)) < 1) return
            headingAt = event.timestamp
            heading = new
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
    }
}

/** Whether a fix replaces the last one, [seconds] older: a rough one must not undo a good recent one. */
internal fun supersedes(accuracy: Float, lastAccuracy: Float, seconds: Double): Boolean =
    seconds >= 0 && (accuracy <= lastAccuracy * 1.5f || seconds > 20)

/**
 * Where the phone points, in degrees from true north, or null when that has no direction.
 *
 * [m] turns device axes into east, north and up. The top of the screen says it for a phone lying
 * flat and the back camera for one held upright; their sum is right for both and everything between.
 */
internal fun trueHeading(m: FloatArray, rotation: Int, declination: Double): Double? {
    fun up(row: Int) = when (rotation) {
        Surface.ROTATION_90 -> -m[row]
        Surface.ROTATION_180 -> -m[row + 1]
        Surface.ROTATION_270 -> m[row]
        else -> m[row + 1]
    }
    val east = (up(0) - m[2]).toDouble()
    val north = (up(3) - m[5]).toDouble()
    if (east * east + north * north < 0.01) return null
    return (Math.toDegrees(atan2(east, north)) + declination + 360) % 360
}
