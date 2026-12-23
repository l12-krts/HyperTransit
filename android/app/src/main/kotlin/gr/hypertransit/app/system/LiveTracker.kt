package gr.hypertransit.app.system

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.app.AlarmManager
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.PowerManager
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
import gr.hypertransit.app.core.nowSeconds
import gr.hypertransit.app.core.prefersGreek
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The trip in progress and the pinned vehicle, shown as ongoing notifications (iOS: Live Activities,
 * Core/LiveActivityManager.swift). [LiveService] keeps the app running meanwhile; "live" mode
 * follows positions and live arrivals and refreshes every few seconds while the screen is on, "timeline"
 * mode goes by the timetable, once a minute. [TripFollower] and [PinFollower] know what to show.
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

    private val power = context.getSystemService(PowerManager::class.java)
    private val source = ApiSource(api)

    private var currentTrip: TripFollower? = null
    private var currentPin: PinFollower? = null
    private val shown = HashMap<Int, Shown>()
    private var sample: LiveCard? = null

    /** What a notification says at the moment, so that it is only drawn again for something new. */
    private class Shown(val card: LiveCard, val locale: Locale, val notification: Notification)

    /** A phone that was asleep shows the present at once when it lights up. */
    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = tick()
    }
    private var service: LiveService? = null

    /** What the service shows as its own notification. */
    private var hosted: Int? = null

    init {
        notifications.createChannels()
        ContextCompat.registerReceiver(context, screenOn, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED)
        restore()
    }

    // Trip

    fun startTrip(itinerary: Itinerary, destination: String) {
        if (!isAvailable || itinerary.legs.isEmpty()) return
        val t = LiveTrip(itinerary, destination)
        follow(t)
        store(TRIP, AppJson.encodeToString(t))
    }

    fun endTrip() {
        if (currentTrip == null) return
        tripLoop.stop()
        currentTrip = null
        trip = null
        listen()
        store(TRIP, null)
        alarms.cancel(notifications.action(LiveReceiver.TICK))
        clear(TRIP_ID)
    }

    private fun follow(t: LiveTrip) {
        val f = TripFollower(t, source, ::stopName)
        currentTrip = f
        trip = t.itinerary
        shown.remove(TRIP_ID)
        host()
        tripLoop.start {
            val live = settings.usesLiveUpdates
            listen()
            f.load(nowSeconds(), live)
            val now = nowSeconds()
            val card = f.card(now, position(live))
            if (f.isOver(now)) {
                endTrip()
                return@start null
            }
            update(TRIP_ID, card)
            val boundary = nextBoundary(f.itinerary, now)
            wakeAt(boundary)
            min(pause(live), max(1.0, boundary - now))
        }
    }

    // Pinned vehicle

    fun pin(vehicle: Vehicle, line: Line, nextStopName: String?) {
        if (!isAvailable) return
        val p = LivePin(vehicle, line, nextStopName, nowSeconds())
        follow(p)
        store(PIN, AppJson.encodeToString(p))
    }

    fun unpin() {
        if (currentPin == null) return
        vehicleLoop.stop()
        currentPin = null
        pinnedVehicleId = null
        listen()
        store(PIN, null)
        clear(VEHICLE_ID)
    }

    private fun follow(first: LivePin) {
        val f = PinFollower(first, source)
        currentPin = f
        pinnedVehicleId = first.vehicle.id
        shown.remove(VEHICLE_ID)
        host()
        vehicleLoop.start {
            val live = settings.usesLiveUpdates
            listen()
            f.load(nowSeconds(), location.coordinate, live)
            val now = nowSeconds()
            if (pinIsLost(f.pin, now)) {
                unpin()
                return@start null
            }
            store(PIN, AppJson.encodeToString(f.pin))
            update(VEHICLE_ID, f.card(now, location.coordinate))
            if (live) 15.0 else 60.0
        }
    }

    // Both

    /** Nobody sees a dark screen; a trip still has to notice where the rider is. */
    private fun pause(live: Boolean) = if (!live) 60.0 else if (power.isInteractive) 5.0 else 30.0

    /** An old or vague position says nothing about where on the trip the rider is. */
    private fun position(live: Boolean) = if (live) location.recent(45.0)?.takeIf { (location.accuracy ?: 999.0) <= 100 } else null

    /** Has the phone's position followed in the background as closely as needed now. */
    private fun listen() = location.keepInBackground(
        when {
            !settings.usesLiveUpdates -> LocationService.Background.NOTHING
            currentTrip != null -> LocationService.Background.PRECISE
            currentPin != null -> LocationService.Background.ROUGH
            else -> LocationService.Background.NOTHING
        },
    )

    private suspend fun update(id: Int, card: LiveCard) {
        val old = shown[id]
        if (old?.card == card && old.locale == Locale.getDefault()) return
        val new = withContext(Dispatchers.Default) { draw(id, card) }
        shown[id] = new
        notifications.show(id, new.notification)
    }

    private fun draw(id: Int, card: LiveCard) =
        Shown(card, Locale.getDefault(), if (id == VEHICLE_ID && card is LiveCard.Track) notifications.vehicle(card) else notifications.trip(card))

    private fun current(id: Int, card: () -> LiveCard): Notification = (shown[id] ?: draw(id, card()).also { shown[id] = it }).notification

    /** Shows a made-up [card], for CI screenshots. */
    internal fun show(card: LiveCard) {
        sample = card
        shown.clear()
        host()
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
            s == null -> if (isActive || sample != null) startService()
            sample != null -> s.show(TRIP_ID, current(TRIP_ID) { sample!! }, usesLocation = false)
            t != null -> s.show(TRIP_ID, current(TRIP_ID) { t.card(nowSeconds(), position(settings.usesLiveUpdates)) }, hasLocation)
            p != null -> s.show(VEHICLE_ID, current(VEHICLE_ID) { p.card(nowSeconds(), location.coordinate) }, hasLocation)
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
        shown.remove(id)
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
