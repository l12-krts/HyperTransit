package gr.hypertransit.app

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import gr.hypertransit.app.core.ApiClient
import gr.hypertransit.app.core.ApiException
import gr.hypertransit.app.core.Catalog
import gr.hypertransit.app.core.Favorite
import gr.hypertransit.app.core.Geo
import gr.hypertransit.app.core.GoogleSignIn
import gr.hypertransit.app.core.Haptics
import gr.hypertransit.app.core.HistoryEntry
import gr.hypertransit.app.core.HistoryPayload
import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.LineDetail
import gr.hypertransit.app.core.LocationService
import gr.hypertransit.app.core.MapLight
import gr.hypertransit.app.core.Pattern
import gr.hypertransit.app.core.Place
import gr.hypertransit.app.core.SavedPlace
import gr.hypertransit.app.core.ServiceAlert
import gr.hypertransit.app.core.SessionStore
import gr.hypertransit.app.core.Settings
import gr.hypertransit.app.core.Stop
import gr.hypertransit.app.core.User
import gr.hypertransit.app.core.Vehicle
import gr.hypertransit.app.core.VehicleStore
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.core.userMessage
import gr.hypertransit.app.system.LiveSamples
import gr.hypertransit.app.system.LiveTracker
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the map draws for the focused line: one variant, one direction. */
data class FocusRoute(
    /** Changes with the line or variant (not the direction): the camera refits on it. */
    val id: String,
    val pattern: Pattern,
    val coordinates: List<LatLon>,
    /** Runs back along its own street, so the two passes are drawn side by side. */
    val retraces: Boolean,
    /** Patterns whose vehicles belong on this route. */
    val vehiclePatterns: Set<String>,
) {
    companion object {
        /** The route for a variant and direction; either falls back to the first when out of range. */
        fun of(d: LineDetail, variant: Int, direction: Int): FocusRoute? {
            val variants = d.allVariants
            val v = variants.getOrNull(variant) ?: variants.firstOrNull() ?: return null
            val patterns = d.patternsOf(v)
            val p = patterns.getOrNull(direction) ?: patterns.firstOrNull() ?: return null
            val coordinates = p.coordinates
            return FocusRoute("${d.line.id}|${v.id}", p, coordinates, Geo.retraces(coordinates), d.patternIdsAlong(v))
        }
    }
}

/** Asks the map to fly somewhere. A new instance is a new request. */
class CameraRequest(val center: LatLon, val zoom: Double)

/**
 * All app state: session, sheet navigation, what the map focuses on, and account data. Port of
 * ios App/AppModel.swift. Everything public is Compose state; main thread only.
 */
class AppModel(private val context: Context, private val args: LaunchArgs = LaunchArgs()) {
    sealed interface AuthState {
        data object Checking : AuthState
        data object SignedOut : AuthState
        data class SignedIn(val user: User) : AuthState
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val session = SessionStore(context)
    private val google = GoogleSignIn(context)

    val api = ApiClient(args.backendUrl ?: BuildConfig.BACKEND_URL, context.cacheDir)
    val settings = Settings(context)
    val catalog = Catalog(api, File(context.cacheDir, "catalog"))
    val vehicles = VehicleStore(api, scope, context)
    val location = LocationService(context)
    val live = LiveTracker(context, api, catalog, settings, location)

    var auth: AuthState by mutableStateOf(AuthState.Checking)
        private set
    var authError: String? by mutableStateOf(null)
        private set
    val user: User? get() = (auth as? AuthState.SignedIn)?.user

    // Navigation

    /** The sheet's navigation stack; empty is the search panel. */
    var path: List<Route> by mutableStateOf(emptyList())
        private set
    var detent: Detent by mutableStateOf(Detent.COLLAPSED)
        private set

    /** What is typed in the panel's search field. */
    val searchText = TextFieldState()

    /** The full-screen Lines window. */
    var linesOpen: Boolean by mutableStateOf(false)

    // Map focus

    var focusLine: LineDetail? by mutableStateOf(null)
        private set

    /** Which of the focused line's variants is shown (314, 314Β…), picked on the line page. */
    var focusVariant: Int by mutableIntStateOf(0)
        private set

    /** Which direction of that variant is shown (the line page's direction picker). */
    var focusDirection: Int by mutableIntStateOf(0)
        private set

    /** The one route the map draws for the focused line. */
    var focusRoute: FocusRoute? by mutableStateOf(null)
        private set

    /** A long-pressed spot; shown as a pin while its page is open (or under directions). */
    var droppedPin: PlanEndpoint? by mutableStateOf(null)
        private set
    var focusStop: Stop? by mutableStateOf(null)
        private set
    var focusPlace: Place? by mutableStateOf(null)
        private set
    var focusItinerary: Itinerary? by mutableStateOf(null)
        private set
    var cameraRequest: CameraRequest? by mutableStateOf(null)
        private set

    /** Bumped to snap the camera back to the rider. */
    var recenterToken: Int by mutableIntStateOf(0)
        private set

    /** The tapped vehicle, shown as a card over the map. */
    var selectedVehicle: Vehicle? by mutableStateOf(null)

    // Account data

    var savedPlaces: List<SavedPlace> by mutableStateOf(emptyList())
        private set
    var favorites: List<Favorite> by mutableStateOf(emptyList())
        private set
    var history: List<HistoryEntry> by mutableStateOf(emptyList())
        private set
    var alerts: List<ServiceAlert> by mutableStateOf(emptyList())
        private set

    private var directionLineId: String? = null
    private var lineLoad: Job? = null

    // Session

    fun bootstrap() {
        args.mapLight?.let { settings.mapLight = MapLight.of(it) }
        api.onUnauthorized = { scope.launch { signOut() } }
        val token = args.demoToken?.takeIf { it.isNotEmpty() } ?: session.token
        if (token == null || args.screen == "signin") {
            auth = AuthState.SignedOut
            return
        }
        api.token = token
        scope.launch {
            try {
                auth = AuthState.SignedIn(api.me())
                launch { afterSignIn() }
                openScreenshotRoute()
            } catch (_: ApiException.Transport) {
                // Offline: trust the stored session and use cached data.
                auth = AuthState.SignedIn(User(email = ""))
                location.start()
                catalog.load()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                signOut()
            }
        }
    }

    /** Runs Google's account sheet over [activity]; returns when signed in, cancelled or failed ([authError]). */
    suspend fun signIn(activity: Activity) {
        authError = null
        try {
            val idToken = google.idToken(activity) ?: return
            val r = api.signIn(idToken)
            session.token = r.token
            api.token = r.token
            Haptics.success()
            auth = AuthState.SignedIn(r.user)
            scope.launch { afterSignIn() }
        } catch (e: ApiException.Transport) {
            Haptics.warning()
            authError = "${context.getString(R.string.server_named, api.host)}: ${e.message}"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Haptics.warning()
            authError = e.userMessage(context)
        }
    }

    fun signOut() {
        session.token = null
        api.token = null
        live.endTrip()
        live.unpin()
        // Forgets the picked account, so the next sign-in asks again.
        scope.launch { google.clear() }
        linesOpen = false
        selectedVehicle = null
        searchText.clearText()
        navigate(emptyList())
        detent = Detent.COLLAPSED
        savedPlaces = emptyList()
        favorites = emptyList()
        history = emptyList()
        auth = AuthState.SignedOut
    }

    private suspend fun afterSignIn() {
        location.start()
        catalog.load()
        coroutineScope {
            val p = async { attempt { api.savedPlaces() } }
            val f = async { attempt { api.favorites() } }
            val h = async { attempt { api.history() } }
            val a = async { attempt { api.alerts() } }
            savedPlaces = p.await().orEmpty()
            favorites = f.await().orEmpty()
            history = h.await().orEmpty()
            alerts = a.await().orEmpty()
        }
    }

    /** The app came to the front or left it. */
    fun setVisible(on: Boolean) {
        vehicles.setVisible(on)
        if (on) {
            if (user != null) location.start()
        } else if (!live.isActive) {
            location.stop()
        }
    }

    // Navigation

    fun open(route: Route, at: Detent = route.defaultDetent) {
        Haptics.tap()
        if (path.lastOrNull() != route) navigate(path + route)
        detent = at
    }

    fun openStop(stop: Stop) {
        recordSearch(HistoryPayload(title = stop.displayName(prefersGreek), stopId = stop.id))
        open(if (stop.isStation) Route.Station(stop.id) else Route.Stop(stop.id))
    }

    fun openLine(line: Line) {
        recordSearch(HistoryPayload(title = line.label, subtitle = line.displayName(prefersGreek), lineId = line.id))
        open(Route.Line(line.id))
    }

    fun openPlace(place: Place) {
        recordSearch(HistoryPayload(place.name, place.street, lat = place.lat, lon = place.lon, osmType = place.osmType, osmId = place.osmId))
        open(Route.PlacePage(place))
    }

    fun back() {
        if (path.isNotEmpty()) navigate(path.dropLast(1))
    }

    fun popToRoot() {
        navigate(emptyList())
        detent = Detent.COLLAPSED
    }

    /** Moves the sheet: a drag that settled, or a page asking for room. */
    fun moveSheet(to: Detent) {
        if (to == detent) return
        detent = to
        if (to != Detent.COLLAPSED) return
        // Swiped down: close pages that have nothing on the map, down to the search pill or the map
        // page underneath them.
        val kept = path.dropLastWhile { !it.staysWhenCollapsed }
        if (kept != path) navigate(kept)
    }

    /** Drops a pin and opens its page. A second long press moves on to the new spot instead of stacking another page. */
    fun dropPin(at: LatLon) {
        val pin = PlanEndpoint(context.getString(R.string.dropped_pin), at.lat, at.lon)
        val below = path.indexOfFirst { it is Route.Pin }.let { if (it >= 0) path.take(it) else path }
        droppedPin = pin
        navigate(below + Route.Pin(pin))
        detent = Detent.MEDIUM
    }

    fun recenter() {
        recenterToken++
    }

    fun selectVariant(index: Int) {
        if (index == focusVariant) return
        focusVariant = index
        focusDirection = 0
        updateFocusRoute()
    }

    fun selectDirection(index: Int) {
        if (index == focusDirection) return
        focusDirection = index
        updateFocusRoute()
    }

    /** Whether a live vehicle runs on the route being shown. */
    fun isShown(v: Vehicle): Boolean {
        val route = focusRoute ?: return true
        val pattern = v.pattern ?: return true
        return pattern in route.vehiclePatterns
    }

    private fun fly(to: LatLon, zoom: Double = 15.5) {
        cameraRequest = CameraRequest(to, zoom)
    }

    private fun follow(source: VehicleStore.Source) {
        // The card's vehicle belongs to the page that was just left.
        if (source != vehicles.source) selectedVehicle = null
        vehicles.follow(source)
    }

    private fun updateFocusRoute() {
        focusRoute = focusLine?.let { FocusRoute.of(it, focusVariant, focusDirection) }
    }

    private fun showLine(d: LineDetail?) {
        focusLine = d
        updateFocusRoute()
    }

    private fun clearFocus() {
        showLine(null)
        focusStop = null
        focusPlace = null
        focusItinerary = null
    }

    /** Map focus and live vehicles follow whatever is on top of the sheet. */
    private fun navigate(new: List<Route>) {
        path = new
        droppedPin?.let { if (Route.Pin(it) !in new) droppedPin = null }
        when (val top = new.lastOrNull()) {
            is Route.Line -> {
                focusStop = null
                focusPlace = null
                focusItinerary = null
                if (directionLineId != top.id) {
                    // The old line's route must not flash in the new line's variant.
                    showLine(null)
                    focusVariant = 0
                    focusDirection = 0
                    directionLineId = top.id
                }
                follow(VehicleStore.Source.OfLine(top.id))
                lineLoad?.cancel()
                lineLoad = scope.launch {
                    val d = attempt { api.line(top.id) } ?: return@launch
                    if (path.lastOrNull() == top) showLine(d)
                }
            }
            is Route.Station -> focusStop(top.id)
            is Route.Stop -> focusStop(top.id)
            is Route.PlacePage -> {
                clearFocus()
                focusPlace = top.place
                follow(VehicleStore.Source.None)
                fly(top.place.coordinate, 16.5)
            }
            is Route.Pin -> {
                clearFocus()
                droppedPin = top.pin
                follow(VehicleStore.Source.None)
            }
            is Route.Trip -> {
                showLine(null)
                focusStop = null
                focusItinerary = top.itinerary
                follow(VehicleStore.Source.None)
            }
            is Route.Plan, is Route.Indoor -> Unit
            else -> {
                clearFocus()
                follow(VehicleStore.Source.None)
            }
        }
    }

    private fun focusStop(id: String) {
        clearFocus()
        focusStop = catalog.stop(id)
        follow(VehicleStore.Source.OfStop(id))
        focusStop?.let { fly(it.coordinate, 16.0) }
    }

    // Account data

    fun isFavorite(kind: Favorite.Kind, ref: String): Boolean = Favorite(kind, ref) in favorites

    fun toggleFavorite(kind: Favorite.Kind, ref: String) {
        val f = Favorite(kind, ref)
        val on = f !in favorites
        // Optimistic update.
        favorites = if (on) favorites + f else favorites - f
        if (on) Haptics.success() else Haptics.soft()
        scope.launch { attempt { api.setFavorite(f, on) }?.let { favorites = it } }
    }

    fun savePlace(kind: SavedPlace.Kind, name: String, address: String?, at: LatLon) {
        Haptics.success()
        // Shown at once; the server's list (or, if it fails, the old one) replaces it.
        val before = savedPlaces
        val draft = SavedPlace("draft-${UUID.randomUUID()}", kind, name, address, at.lat, at.lon)
        savedPlaces = (if (kind == SavedPlace.Kind.FAVORITE) before else before.filter { it.kind != kind }) + draft
        scope.launch {
            val fresh = attempt { api.savePlace(kind, name, address, at) }
            if (fresh != null) {
                savedPlaces = fresh
            } else {
                Haptics.warning()
                if (savedPlaces.any { it.id == draft.id }) savedPlaces = before
            }
        }
    }

    /** The favorite saved at this spot, if any. */
    fun favoritePlace(at: LatLon): SavedPlace? =
        savedPlaces.firstOrNull { it.kind == SavedPlace.Kind.FAVORITE && Geo.distance(it.coordinate, at) < 5 }

    fun deletePlace(p: SavedPlace) {
        savedPlaces = savedPlaces.filter { it.id != p.id }
        scope.launch { attempt { api.deletePlace(p.id) }?.let { savedPlaces = it } }
    }

    fun recordSearch(payload: HistoryPayload) = record(HistoryEntry.Kind.SEARCH, payload)
    fun recordTrip(payload: HistoryPayload) = record(HistoryEntry.Kind.TRIP, payload)

    private fun record(kind: HistoryEntry.Kind, payload: HistoryPayload) {
        scope.launch { attempt { api.addHistory(kind, payload) }?.let { history = it } }
    }

    fun clearHistory() {
        history = emptyList()
        scope.launch { attempt { api.clearHistory() } }
    }

    suspend fun refreshAlerts() {
        attempt { api.alerts() }?.let { alerts = it }
    }

    // CI screenshots (debug builds)

    /**
     * Opens a screen right after launch, same names as the iOS app's -HTScreen: home, panel, lines,
     * profile, alerts, about, plan, whitelist, line:<id>, line:<id>~1 (second variant), station:<id>,
     * stop:<id>, indoor:<id>, pin:<lat>,<lon>, live:<name> (a notification, see LiveSamples), search:<text>, signin (see [bootstrap]). Add @collapsed
     * to drop the sheet after, or @closed to go back to the plain map after.
     */
    private suspend fun openScreenshotRoute() {
        val name = args.screen?.takeIf { it.isNotEmpty() } ?: return
        val screen = name.removeSuffix("@collapsed").removeSuffix("@closed")
        val arg = screen.substringAfter(":", "")
        // Stops and stations need the catalog; a first launch has to download it.
        if (screen.startsWith("st")) while (!catalog.isLoaded || catalog.stops.isEmpty()) delay(200)
        when (screen.substringBefore(":")) {
            "panel" -> moveSheet(Detent.MEDIUM)
            "search" -> {
                searchText.setTextAndPlaceCursorAtEnd(arg)
                moveSheet(Detent.LARGE)
            }
            "lines" -> {
                delay(1000)
                linesOpen = true
            }
            "profile" -> open(Route.Profile)
            "alerts" -> open(Route.Alerts)
            "about" -> open(Route.About)
            "whitelist" -> open(Route.Whitelist)
            "plan" -> open(Route.Plan(null))
            "line" -> {
                open(Route.Line(arg.substringBefore("~")))
                arg.substringAfter("~", "").toIntOrNull()?.let { selectVariant(it) }
            }
            "live" -> LiveSamples.card(arg, System.currentTimeMillis() / 1000.0)?.let(live::show)
            "station" -> open(Route.Station(arg))
            "stop" -> open(Route.Stop(arg))
            "indoor" -> open(Route.Indoor(arg))
            "pin" -> {
                val c = arg.split(",").mapNotNull { it.toDoubleOrNull() }
                // Once the map is up, so a recording shows the pin land.
                delay(7000)
                if (c.size == 2) dropPin(LatLon(c[0], c[1]))
            }
        }
        if (name.endsWith("@collapsed")) {
            delay(2000)
            moveSheet(Detent.COLLAPSED)
        } else if (name.endsWith("@closed")) {
            delay(9000)
            popToRoot()
        }
    }
}
