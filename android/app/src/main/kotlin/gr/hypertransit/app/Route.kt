package gr.hypertransit.app

import gr.hypertransit.app.core.Itinerary
import gr.hypertransit.app.core.LatLon
import gr.hypertransit.app.core.Place

/** A trip endpoint: current location, a stop, a place, or a dropped coordinate. */
data class PlanEndpoint(val name: String, val lat: Double, val lon: Double) {
    val coordinate: LatLon get() = LatLon(lat, lon)
}

/** What the bottom sheet's navigation stack can show. (All lines opens as its own window.) */
sealed interface Route {
    data class Line(val id: String) : Route

    /** Rail station: full page. */
    data class Station(val id: String) : Route

    /** Bus stop. */
    data class Stop(val id: String) : Route
    data class PlacePage(val place: Place) : Route

    /** A long-pressed spot on the map. */
    data class Pin(val pin: PlanEndpoint) : Route
    data class Plan(val to: PlanEndpoint?) : Route
    data class Trip(val itinerary: Itinerary, val destination: String) : Route
    data class Indoor(val stopId: String) : Route
    data object Alerts : Route
    data object Profile : Route
    data object Whitelist : Route
    data object About : Route

    /**
     * Pages that draw on the map (a line, a dropped pin, directions, a trip) stay open as a title bar
     * when the sheet is swiped down; the rest close back to the search pill.
     */
    val staysWhenCollapsed: Boolean get() = this is Line || this is Pin || this is Plan || this is Trip

    val defaultDetent: Detent
        get() = when (this) {
            is Station, Profile, Whitelist, About, Alerts, is Indoor -> Detent.LARGE
            else -> Detent.MEDIUM
        }
}

/** The sheet's three heights. */
enum class Detent {
    /** Just the search pill (or a page's title bar), 72 dp; nothing of the content peeks through. */
    COLLAPSED,

    /** 45 % of the screen. */
    MEDIUM,
    LARGE,
}
