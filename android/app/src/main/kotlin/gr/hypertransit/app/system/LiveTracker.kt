package gr.hypertransit.app.system

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gr.hypertransit.app.core.ApiClient
import gr.hypertransit.app.core.Catalog
import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.LocationService
import gr.hypertransit.app.core.Settings
import gr.hypertransit.app.core.Vehicle

/**
 * The trip in progress and the pinned vehicle, shown as ongoing notifications (iOS: Live Activities,
 * Core/LiveActivityManager.swift).
 */
class LiveTracker(
    private val context: Context,
    private val api: ApiClient,
    private val catalog: Catalog,
    private val settings: Settings,
    private val location: LocationService,
) {
    /** The itinerary being followed, or null. Compose state. */
    var trip: Itinerary? by mutableStateOf(null)
        private set

    /** Compose state. */
    var pinnedVehicleId: String? by mutableStateOf(null)
        private set

    /** True while something needs the app alive in the background. */
    val isActive: Boolean get() = trip != null || pinnedVehicleId != null

    fun startTrip(itinerary: Itinerary, destination: String) {}
    fun endTrip() {}
    fun pin(vehicle: Vehicle, line: Line, nextStopName: String?) {}
    fun unpin() {}
}
