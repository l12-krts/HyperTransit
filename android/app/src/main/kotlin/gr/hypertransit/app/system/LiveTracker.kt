package gr.hypertransit.app.system

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.app.AlarmManager
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import gr.hypertransit.app.core.ApiClient
import gr.hypertransit.app.core.AppJson
import gr.hypertransit.app.core.Catalog
import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.LocationService
import gr.hypertransit.app.core.Settings
import gr.hypertransit.app.core.Vehicle
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.core.nowSeconds
import gr.hypertransit.app.core.prefersGreek
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The trip in progress and the pinned vehicle, shown as ongoing notifications (iOS: Live Activities,
 * Core/LiveActivityManager.swift). [LiveService] keeps the app running meanwhile; "live" mode
 * refreshes them every few seconds, "timeline" mode only when the timetable says something changes,
 * which is enough because the countdowns run by themselves.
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

    /** False while notifications are turned off: there is nowhere to show a trip or a vehicle then. */
    val isAvailable: Boolean get() = notifications.areAllowed

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications = LiveNotifications(context)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val prefs = context.getSharedPreferences("live", Context.MODE_PRIVATE)
    private val tripLoop = Loop()
    private val vehicleLoop = Loop()

    private var currentTrip: LiveTrip? = null
    private var currentPin: LivePin? = null
    private var service: LiveService? = null

    /** What the service shows as its own notification. */
    private var hosted: Int? = null

    init {
        notifications.createChannels()
        restore()
    }

    // Trip

    fun startTrip(itinerary: Itinerary, destination: String) {
        if (!isAvailable) return
        follow(LiveTrip(itinerary, destination))
        store(TRIP, AppJson.encodeToString(currentTrip))
    }

    fun endTrip() {
        if (currentTrip == null) return
        tripLoop.stop()
        currentTrip = null
        trip = null
        store(TRIP, null)
        alarms.cancel(notifications.action(LiveReceiver.TICK))
        clear(TRIP_ID)
    }

    private fun follow(t: LiveTrip) {
        currentTrip = t
        trip = t.itinerary
        host()
        tripLoop.start {
            val now = nowSeconds()
            if (tripIsOver(t.itinerary, now)) {
                endTrip()
                return@start null
            }
            notifications.show(TRIP_ID, tripNotification(t))
            val boundary = nextBoundary(t.itinerary, now)
            wakeAt(boundary)
            val wait = max(1.0, boundary - now)
            if (settings.usesLiveUpdates) min(15.0, wait) else wait
        }
    }

    private fun tripNotification(t: LiveTrip) = notifications.trip(t, nowSeconds(), settings.usesLiveUpdates, ::stopName)

    // Pinned vehicle

    fun pin(vehicle: Vehicle, line: Line, nextStopName: String?) {
        if (!isAvailable) return
        follow(LivePin(vehicle, line, nextStopName, nowSeconds()))
        store(PIN, AppJson.encodeToString(currentPin))
    }

    fun unpin() {
        if (currentPin == null) return
        vehicleLoop.stop()
        currentPin = null
        pinnedVehicleId = null
        location.setBackgroundLive(false)
        store(PIN, null)
        clear(VEHICLE_ID)
    }

    private fun follow(first: LivePin) {
        currentPin = first
        pinnedVehicleId = first.vehicle.id
        host()
        var fresh = true
        vehicleLoop.start {
            // The first round shows what the app already knew.
            if (!fresh) refresh()
            fresh = false
            val pin = currentPin ?: return@start null
            if (pinIsLost(pin, nowSeconds())) {
                unpin()
                return@start null
            }
            val live = settings.usesLiveUpdates
            location.setBackgroundLive(live)
            notifications.show(VEHICLE_ID, vehicleNotification(pin))
            if (live) 15.0 else 60.0
        }
    }

    private suspend fun refresh() {
        val pin = currentPin ?: return
        val seen = attempt { api.lineVehicles(pin.line.id) }?.vehicles?.firstOrNull { it.id == pin.vehicle.id } ?: return
        // Unpinned, or another one pinned, while the answer was on its way.
        if (currentPin !== pin) return
        currentPin = LivePin(seen, pin.line, seen.nextStop?.let(::stopName), nowSeconds())
        store(PIN, AppJson.encodeToString(currentPin))
    }

    private fun vehicleNotification(p: LivePin): Notification {
        val now = nowSeconds()
        return notifications.vehicle(p, vehicleReach(p.vehicle, location.coordinate, now), now, settings.usesLiveUpdates)
    }

    private fun stopName(id: String): String? = catalog.stop(id)?.displayName(prefersGreek)

    // Service

    /** The service has started, on request or again after Android had to stop the app. */
    internal fun attach(s: LiveService) {
        service = s
        host()
    }

    internal fun detach(s: LiveService) {
        if (service !== s) return
        service = null
        hosted = null
    }

    /** A moment planned with [wakeAt] has come. */
    internal fun tick() {
        tripLoop.wake()
        vehicleLoop.wake()
    }

    /** Gives the service the notification it must show, or starts or stops it. */
    private fun host() {
        val t = currentTrip
        val p = currentPin
        val s = service
        when {
            s == null -> if (isActive) startService()
            // Position is only needed in the background to tell how far the vehicle is.
            t != null -> s.show(TRIP_ID, tripNotification(t), usesLocation = p != null && hasLocation)
            p != null -> s.show(VEHICLE_ID, vehicleNotification(p), usesLocation = hasLocation)
            else -> {
                s.finish(TRIP_ID, notifications.placeholder())
                // It is on its way out; the next trip needs a new one.
                service = null
            }
        }
        hosted = if (t != null) TRIP_ID else if (p != null) VEHICLE_ID else null
    }

    private val hasLocation: Boolean
        get() = ContextCompat.checkSelfPermission(context, ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED

    private fun startService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, LiveService::class.java))
        } catch (e: IllegalStateException) {
            // Android refuses this from the background. The notifications still show and their
            // countdowns still run; they are refreshed whenever the app gets to run.
            Log.w("HyperTransit", "Live service not started: ${e.message}")
        }
    }

    /** Takes down one notification, handing the service over to the other one if it carried this one. */
    private fun clear(id: Int) {
        if (hosted == id || !isActive) host()
        notifications.cancel(id)
    }

    /** While the phone sleeps no timer of ours runs, so the system is asked to call. */
    private fun wakeAt(at: Double) {
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, (at * 1000).toLong(), notifications.action(LiveReceiver.TICK))
    }

    // Surviving a restart of the process

    private fun restore() {
        if (!isAvailable) return
        val t = stored<LiveTrip>(TRIP)?.takeIf { !tripIsOver(it.itinerary, nowSeconds()) }
        val p = stored<LivePin>(PIN)?.takeIf { !pinIsLost(it, nowSeconds()) }
        if (t == null) store(TRIP, null)
        if (p == null) store(PIN, null)
        t?.let(::follow)
        p?.let(::follow)
    }

    private inline fun <reified T> stored(key: String): T? =
        prefs.getString(key, null)?.let { runCatching { AppJson.decodeFromString<T>(it) }.getOrNull() }

    private fun store(key: String, value: String?) = prefs.edit { putString(key, value) }

    /** Runs a round, sleeps for as many seconds as it says, and again, until a round returns null. */
    private inner class Loop {
        private val wake = Channel<Unit>(Channel.CONFLATED)
        private var job: Job? = null

        fun start(round: suspend () -> Double?) {
            job?.cancel()
            job = scope.launch {
                while (true) {
                    val seconds = round() ?: break
                    withTimeoutOrNull((seconds * 1000).toLong()) { wake.receive() }
                }
            }
        }

        fun stop() {
            job?.cancel()
        }

        fun wake() {
            wake.trySend(Unit)
        }
    }

    private companion object {
        const val TRIP_ID = 1
        const val VEHICLE_ID = 2
        const val TRIP = "trip"
        const val PIN = "pin"
    }
}
