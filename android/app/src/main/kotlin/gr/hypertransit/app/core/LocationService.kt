package gr.hypertransit.app.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The rider's position and heading. Port of ios Core/LocationService.swift. */
class LocationService(private val context: Context) {
    /** Null until the first fix, or without permission. */
    var coordinate: LatLon? by mutableStateOf(null)
        private set

    /** Degrees clockwise from true north. */
    var heading: Double? by mutableStateOf(null)
        private set

    /** Starts updates if location is allowed; safe to call again (after the permission answer, on every return to the app). */
    fun start() {}

    /** Stops updates. */
    fun stop() {}
}
