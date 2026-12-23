package gr.hypertransit.app.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring

/**
 * SwiftUI's springs in Compose terms. SwiftUI describes a spring by its duration (the period) and
 * bounce; with unit mass that is stiffness (2π / duration)² and damping ratio 1 − bounce.
 */
object Motion {
    fun <T> spring(duration: Double = 0.5, bounce: Double = 0.0): SpringSpec<T> {
        val w = 2 * Math.PI / duration
        return spring(dampingRatio = (1 - bounce).toFloat(), stiffness = (w * w).toFloat())
    }

    /** `.smooth` */
    fun <T> smooth(duration: Double = 0.5): FiniteAnimationSpec<T> = spring(duration, 0.0)

    /** `.snappy` */
    fun <T> snappy(duration: Double = 0.5): FiniteAnimationSpec<T> = spring(duration, 0.15)

    /** `.bouncy` */
    fun <T> bouncy(duration: Double = 0.5, extraBounce: Double = 0.0): FiniteAnimationSpec<T> = spring(duration, 0.3 + extraBounce)

    /** `.interpolatingSpring(mass: 1, stiffness:, damping:)` */
    fun <T> interpolating(stiffness: Double, damping: Double): FiniteAnimationSpec<T> =
        spring(dampingRatio = (damping / (2 * Math.sqrt(stiffness))).toFloat(), stiffness = stiffness.toFloat())
}
