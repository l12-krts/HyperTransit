package gr.hypertransit.app.map

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import com.mapbox.android.gestures.RotateGestureDetector
import com.mapbox.android.gestures.ShoveGestureDetector
import com.mapbox.maps.MapView
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.dsl.cameraOptions
import com.mapbox.maps.plugin.gestures.OnRotateListener
import com.mapbox.maps.plugin.gestures.OnShoveListener
import com.mapbox.maps.plugin.gestures.gestures
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** One camera angle that can keep moving on its own. Times are seconds, speeds degrees per second. */
internal class InertiaAxis(
    /** Time for the speed to fall to about a third. */
    private val decay: Double,
    private val maxSpeed: Double,
    private val minStartSpeed: Double,
) {
    private class Sample(val time: Double, val value: Double)

    private val samples = ArrayDeque<Sample>()

    var speed = 0.0
        private set
    val last: Double? get() = samples.lastOrNull()?.value

    fun reset() {
        speed = 0.0
        samples.clear()
    }

    /** [value] must be continuous (a bearing unwrapped past 360°). */
    fun track(value: Double, at: Double) {
        samples += Sample(at, value)
        while (at - samples.first().time > 0.1) samples.removeFirst()
    }

    /** Speed over the last tenth of a second; none if the fingers rested before lifting. */
    fun release(at: Double) {
        val a = samples.firstOrNull()
        val b = samples.lastOrNull()
        samples.clear()
        if (a == null || b == null || at - b.time >= 0.06 || b.time - a.time <= 0.015) return
        val v = (b.value - a.value) / (b.time - a.time)
        speed = if (abs(v) >= minStartSpeed) v.coerceIn(-maxSpeed, maxSpeed) else 0.0
    }

    /** Distance covered in [dt], slowing down exponentially. */
    fun step(dt: Double): Double {
        if (speed == 0.0) return 0.0
        val k = exp(-dt / decay)
        val moved = speed * decay * (1 - k)
        speed *= k
        if (abs(speed) < 1.5) speed = 0.0
        return moved
    }

    companion object {
        /** [bearing] as the turn closest to [last], so 359° → 0° doesn't read as a full turn. */
        fun unwrap(bearing: Double, last: Double?): Double = if (last == null) bearing else last + Math.IEEEremainder(bearing - last, 360.0)
    }
}

/**
 * Lets the map coast after a two-finger rotate or tilt, the way Apple and Google Maps do. Port of
 * ios Map/CameraInertia.swift.
 *
 * The Android SDK has a fling for panning and zooming, which stays on, and one for rotation, which
 * this replaces: that one takes its speed from the fingers' position on screen, so equal twists
 * coast differently in different places. It has none for tilting. Here the speed is how fast the
 * *camera* was turning, so a twist too small to rotate the map leaves nothing to coast on.
 */
internal class CameraInertia(private val view: MapView, private val reduceMotion: Boolean) :
    OnRotateListener, OnShoveListener, Choreographer.FrameCallback {
    private val map = view.mapboxMap
    private val rotation = InertiaAxis(decay = 0.24, maxSpeed = 320.0, minStartSpeed = 14.0)
    private val tilt = InertiaAxis(decay = 0.2, maxSpeed = 220.0, minStartSpeed = 10.0)

    /** The point the fingers turned the map around; coasting keeps turning around it. */
    private var anchor: ScreenCoordinate? = null
    private var coasting = false
    private var lastTick = 0L

    @SuppressLint("ClickableViewAccessibility")
    fun attach() {
        view.gestures.rotateDecelerationEnabled = false
        view.gestures.addOnRotateListener(this)
        view.gestures.addOnShoveListener(this)
        // Any new touch catches the map. The map itself still handles the event.
        view.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) stop()
            false
        }
    }

    /** Ends any coasting: a touch, or the app moving the camera itself. */
    fun stop() {
        coasting = false
        Choreographer.getInstance().removeFrameCallback(this)
        rotation.reset()
        tilt.reset()
    }

    override fun onRotateBegin(detector: RotateGestureDetector) = rotation.reset()

    override fun onRotate(detector: RotateGestureDetector) {
        rotation.track(InertiaAxis.unwrap(map.cameraState.bearing, rotation.last), now())
        anchor = detector.focalPoint.let { ScreenCoordinate(it.x.toDouble(), it.y.toDouble()) }
    }

    override fun onRotateEnd(detector: RotateGestureDetector) {
        rotation.release(now())
        coast()
    }

    override fun onShoveBegin(detector: ShoveGestureDetector) = tilt.reset()

    override fun onShove(detector: ShoveGestureDetector) = tilt.track(map.cameraState.pitch, now())

    override fun onShoveEnd(detector: ShoveGestureDetector) {
        tilt.release(now())
        coast()
    }

    private fun now() = SystemClock.uptimeMillis() / 1000.0

    private fun coast() {
        if (coasting || reduceMotion || (rotation.speed == 0.0 && tilt.speed == 0.0)) return
        coasting = true
        lastTick = System.nanoTime()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!coasting) return
        val dt = min(max(0L, frameTimeNanos - lastTick) / 1e9, 0.05)
        lastTick = max(lastTick, frameTimeNanos)

        // Read the camera every frame and nudge it, so a pan coasting at the same time carries on.
        val turned = rotation.step(dt)
        if (turned != 0.0) {
            val bearing = (map.cameraState.bearing + turned + 360) % 360
            map.setCamera(cameraOptions { anchor(anchor).bearing(bearing) })
        }
        val tilted = tilt.step(dt)
        if (tilted != 0.0) {
            val before = map.cameraState.pitch
            map.setCamera(cameraOptions { pitch(max(0.0, before + tilted)) })
            // Flat, or as steep as the map goes.
            if (map.cameraState.pitch == before) tilt.reset()
        }
        if (rotation.speed == 0.0 && tilt.speed == 0.0) stop() else Choreographer.getInstance().postFrameCallback(this)
    }
}
