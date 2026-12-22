package gr.hypertransit.app.core

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator

/** The iOS app's haptic vocabulary on Android's predefined effects. Follows the phone's touch-feedback setting. */
object Haptics {
    private var vibrator: Vibrator? = null

    fun init(context: Context) {
        vibrator = context.getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() }
    }

    fun tap() = play(VibrationEffect.EFFECT_CLICK, 12, 90)
    fun soft() = play(VibrationEffect.EFFECT_TICK, 10, 60)
    fun rigid() = play(VibrationEffect.EFFECT_HEAVY_CLICK, 16, 200)
    fun select() = play(VibrationEffect.EFFECT_TICK, 8, 60)
    fun success() = wave(longArrayOf(0, 14, 90, 20), intArrayOf(0, 110, 0, 200))
    fun warning() = wave(longArrayOf(0, 20, 110, 14), intArrayOf(0, 200, 0, 110))

    private fun play(effect: Int, ms: Long, amplitude: Int) = vibrate(
        if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(effect) else VibrationEffect.createOneShot(ms, amplitude),
    )

    private fun wave(timings: LongArray, amplitudes: IntArray) = vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))

    @SuppressLint("MissingPermission")
    private fun vibrate(effect: VibrationEffect) {
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)) else v.vibrate(effect)
    }
}
