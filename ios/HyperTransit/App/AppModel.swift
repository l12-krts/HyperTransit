import CoreLocation
import Foundation
import Observation
import SwiftUI

/// What the bottom sheet's navigation stack can show. (All lines opens as its own window.)
enum Route: Hashable {
    case line(String)
    case station(String) // rail station: full page
    case stop(String) // bus stop
    case place(Place)
    case pin(PlanEndpoint) // a long-pressed spot on the map
    case plan(PlanEndpoint?)
    case itinerary(Itinerary, destination: String)
    case indoor(String)
    case alerts
    case profile
    case whitelist
    case about

    /// Pages that draw on the map (a line, a dropped pin, directions, a trip) stay open as a title bar when the
    /// sheet is swiped down; the rest close back to the search pill.
    var staysWhenCollapsed: Bool {
        switch self {
        case .line, .pin, .plan, .itinerary: true
        default: false
        }
    }
}

/// A trip endpoint: current location, a stop, a place, or a dropped coordinate.
struct PlanEndpoint: Hashable {
    var name: String
    var lat: Double
    var lon: Double
    var coordinate: CLLocationCoordinate2D { .init(latitude: lat, longitude: lon) }
}

enum SheetDetent {
    /// Just the search pill (or a page's title bar); nothing of the content peeks through.
    static let collapsed = PresentationDetent.height(72)
    static let medium = PresentationDetent.fraction(0.45)
    static let large = PresentationDetent.large
}

@MainActor
@Observable
final class AppModel {
    enum AuthState: Equatable { case checking, signedOut, signedIn(User) }

    var auth: AuthState = .checking
    var authError: String?

    // Navigation
    var path: [Route] = [] {
        didSet { syncSelectionFromPath() }
    }
    var detent: PresentationDetent = SheetDetent.collapsed {
        didSet {
            guard detent == SheetDetent.collapsed, oldValue != detent else { return }
            // Swiped down: close pages that have nothing on the map, down to the search pill or
            // the map page underneath them.
            var p = path
            while let top = p.last, !top.staysWhenCollapsed { p.removeLast() }
            if p != path { path = p }
        }
    }

    // Map focus
    var focusLine: LineDetail? {
        didSet { updateFocusRoute() }
    }
    /// Which of the focused line's variants is shown (314, 314Β…), picked on the line page.
    var focusVariant = 0 {
        didSet {
            guard focusVariant != oldValue else { return }
            focusDirection = 0
            updateFocusRoute()
        }
    }
    /// Which direction of that variant is shown (the line page's direction picker).
    var focusDirection = 0 {
        didSet { if focusDirection != oldValue { updateFocusRoute() } }
    }
    /// The one route the map draws for the focused line.
    private(set) var focusRoute: FocusRoute?
    /// A long-pressed spot on the map; shown as a pin while its page is open (or under directions).
    var droppedPin: PlanEndpoint?
    @ObservationIgnored private var directionLineId: String?
    var focusStop: Stop?
    var focusPlace: Place?
    var focusItinerary: Itinerary?
    /// Bumped to ask the map to fly somewhere.
    var cameraRequest: CameraRequest?
    /// Bumped to snap the camera back to the user.
    var recenterToken = 0

    // Account data
    var savedPlaces: [SavedPlace] = []
    var favorites: [Favorite] = []
    var history: [HistoryEntry] = []
    var alerts: [ServiceAlert] = []

    let catalog = Catalog()
    let vehicles = VehicleStore()
    let location = LocationService()
    let liveActivities = LiveActivityManager()
    private let authService = AuthService()

    /// What the map draws for the focused line: one variant, one direction.
    struct FocusRoute {
        /// Changes with the line or variant (not the direction): the camera refits on it.
        let id: String
        let pattern: Pattern
        let coordinates: [CLLocationCoordinate2D]
        /// Runs back along its own street, so the two passes are drawn side by side.
        let retraces: Bool
        /// Patterns whose vehicles belong on this route.
        let vehiclePatterns: Set<String>
    }

    struct CameraRequest: Equatable {
        let id = UUID()
        var center: CLLocationCoordinate2D
        var zoom: Double
        static func == (a: Self, b: Self) -> Bool { a.id == b.id }
    }

    init() {
        liveActivities.location = location
    }

    var user: User? {
        if case .signedIn(let u) = auth { return u }
        return nil
    }

    // MARK: Auth

    func bootstrap() async {
        await APIClient.shared.setUnauthorizedHandler { [weak self] in self?.signOut() }
        var stored = Keychain.get("session")
        #if DEBUG
        // CI screenshots: a throwaway session minted on the runner's own backend (-HTDemoToken launch argument).
        // Used directly, so it works even where an unsigned simulator build has no keychain access.
        if let demo = UserDefaults.standard.string(forKey: "HTDemoToken"), !demo.isEmpty { stored = demo }
        #endif
        guard let token = stored else {
            auth = .signedOut
            return
        }
        await APIClient.shared.setToken(token)
        do {
            auth = .signedIn(try await APIClient.shared.me())
            await afterSignIn()
            #if DEBUG
            openScreenshotRoute()
            #endif
        } catch APIError.transport {
            // Offline: trust the stored session and use cached data.
            auth = .signedIn(User(email: "", name: nil, picture: nil, isAdmin: false))
            await catalog.load()
        } catch {
            signOut()
        }
    }

    func signIn() async {
        authError = nil
        do {
            let r = try await authService.signInWithGoogle()
            Keychain.set(r.token, for: "session")
            await APIClient.shared.setToken(r.token)
            Haptics.success()
            withAnimation(.smooth) { auth = .signedIn(r.user) }
            await afterSignIn()
        } catch AuthService.AuthError.cancelled {
            // user closed the sheet
        } catch {
            Haptics.warning()
            authError = error.localizedDescription
        }
    }

    func signOut() {
        Keychain.set(nil, for: "session")
        Task { await APIClient.shared.setToken(nil) }
        liveActivities.endTrip()
        liveActivities.unpin()
        vehicles.follow(.none)
        path = []
        withAnimation(.smooth) { auth = .signedOut }
    }

    private func afterSignIn() async {
        location.start()
        await catalog.load()
        async let p = try? APIClient.shared.savedPlaces()
        async let f = try? APIClient.shared.favorites()
        async let h = try? APIClient.shared.history()
        async let a = try? APIClient.shared.alerts()
        savedPlaces = await p ?? []
        favorites = await f ?? []
        history = await h ?? []
        alerts = await a ?? []
    }

    // MARK: Navigation

    func open(_ route: Route, detent: PresentationDetent? = nil) {
        Haptics.tap()
        if path.last != route { path.append(route) }
        withAnimation(.snappy) { self.detent = detent ?? Self.defaultDetent(for: route) }
    }

    func openStop(_ stop: Stop) {
        recordSearch(.init(title: stop.displayName(greek: Locale.prefersGreek), subtitle: nil, stopId: stop.id))
        open(stop.isStation ? .station(stop.id) : .stop(stop.id))
    }

    func openLine(_ line: Line) {
        recordSearch(.init(title: line.label, subtitle: line.displayName(greek: Locale.prefersGreek), lineId: line.id))
        open(.line(line.id))
    }

    func openPlace(_ place: Place) {
        recordSearch(.init(title: place.name, subtitle: place.street, lat: place.lat, lon: place.lon, osmType: place.osmType, osmId: place.osmId))
        open(.place(place))
    }

    func back() {
        if !path.isEmpty { path.removeLast() }
    }

    /// Drops a pin and opens its page. A second long press moves on to the new spot instead of
    /// stacking another page.
    func dropPin(at c: CLLocationCoordinate2D) {
        let pin = PlanEndpoint(name: String(localized: "Dropped pin"), lat: c.latitude, lon: c.longitude)
        var p = path
        if let i = p.firstIndex(where: { if case .pin = $0 { true } else { false } }) { p.removeSubrange(i...) }
        p.append(.pin(pin))
        droppedPin = pin
        path = p
        withAnimation(.snappy) { detent = SheetDetent.medium }
    }

    /// The variant's route and everything the map needs to draw it, worked out once per choice.
    private func updateFocusRoute() {
        guard let d = focusLine else {
            focusRoute = nil
            return
        }
        let variants = d.allVariants
        guard let v = variants[safe: focusVariant] ?? variants.first else {
            focusRoute = nil
            return
        }
        let patterns = d.patterns(of: v)
        guard let p = patterns[safe: focusDirection] ?? patterns.first else {
            focusRoute = nil
            return
        }
        let coordinates = p.coordinates
        focusRoute = FocusRoute(
            id: "\(d.line.id)|\(v.id)",
            pattern: p,
            coordinates: coordinates,
            retraces: Geo.retraces(coordinates),
            vehiclePatterns: d.patternIds(along: v)
        )
    }

    /// Whether a live vehicle runs on the route being shown.
    func isShown(_ v: Vehicle) -> Bool {
        guard let route = focusRoute, let pattern = v.pattern else { return true }
        return route.vehiclePatterns.contains(pattern)
    }

    /// All lines, as a full-screen window zooming out of the top bar's Lines button.
    func showLines() {
        LinesWindowPresenter.present(model: self)
    }

    func popToRoot() {
        path = []
        withAnimation(.snappy) { detent = SheetDetent.collapsed }
    }

    private static func defaultDetent(for route: Route) -> PresentationDetent {
        switch route {
        case .station, .profile, .whitelist, .about, .alerts, .indoor: SheetDetent.large
        default: SheetDetent.medium
        }
    }

    func fly(to c: CLLocationCoordinate2D, zoom: Double = 15.5) {
        cameraRequest = .init(center: c, zoom: zoom)
    }

    /// Map focus and live vehicles follow whatever is on top of the sheet.
    private func syncSelectionFromPath() {
        if let pin = droppedPin, !path.contains(.pin(pin)) { droppedPin = nil }
        let top = path.last
        switch top {
        case .line(let id):
            focusStop = nil; focusPlace = nil; focusItinerary = nil
            if directionLineId != id {
                // The old line's route must not flash in the new line's variant.
                focusLine = nil
                focusVariant = 0
                focusDirection = 0
                directionLineId = id
            }
            vehicles.follow(.line(id))
            Task {
                if let d = try? await APIClient.shared.line(id), case .line(id)? = path.last {
                    withAnimation(.smooth) { focusLine = d }
                }
            }
        case .station(let id), .stop(let id):
            focusLine = nil; focusPlace = nil; focusItinerary = nil
            focusStop = catalog.stop(id)
            vehicles.follow(.stop(id))
            if let s = focusStop { fly(to: s.coordinate, zoom: 16) }
        case .place(let p):
            focusLine = nil; focusStop = nil; focusItinerary = nil
            focusPlace = p
            vehicles.follow(.none)
            fly(to: p.coordinate, zoom: 16.5)
        case .pin(let p):
            focusLine = nil; focusStop = nil; focusPlace = nil; focusItinerary = nil
            droppedPin = p
            vehicles.follow(.none)
        case .itinerary(let it, _):
            focusLine = nil; focusStop = nil
            focusItinerary = it
            vehicles.follow(.none)
        case .plan, .indoor:
            break
        default:
            focusLine = nil; focusStop = nil; focusPlace = nil; focusItinerary = nil
            vehicles.follow(.none)
        }
    }

    // MARK: Account data

    func isFavorite(_ kind: Favorite.Kind, _ ref: String) -> Bool {
        favorites.contains { $0.kind == kind && $0.ref == ref }
    }

    func toggleFavorite(_ kind: Favorite.Kind, _ ref: String) {
        let on = !isFavorite(kind, ref)
        let f = Favorite(kind: kind, ref: ref)
        // Optimistic update.
        if on { favorites.append(f) } else { favorites.removeAll { $0 == f } }
        on ? Haptics.success() : Haptics.soft()
        Task { if let fresh = try? await APIClient.shared.setFavorite(f, on: on) { favorites = fresh } }
    }

    func savePlace(_ kind: SavedPlace.Kind, name: String, address: String?, coordinate: CLLocationCoordinate2D) {
        Haptics.success()
        // Shown at once; the server's list (or, if it fails, the old one) replaces it.
        let before = savedPlaces
        let draft = SavedPlace(id: "draft-\(UUID().uuidString)", kind: kind, name: name, address: address, lat: coordinate.latitude, lon: coordinate.longitude)
        if kind != .favorite { savedPlaces.removeAll { $0.kind == kind } }
        savedPlaces.append(draft)
        Task {
            if let fresh = try? await APIClient.shared.savePlace(kind: kind, name: name, address: address, lat: coordinate.latitude, lon: coordinate.longitude) {
                savedPlaces = fresh
            } else {
                Haptics.warning()
                if savedPlaces.contains(where: { $0.id == draft.id }) { savedPlaces = before }
            }
        }
    }

    /// The favorite saved at this spot, if any.
    func favoritePlace(at c: CLLocationCoordinate2D) -> SavedPlace? {
        savedPlaces.first { $0.kind == .favorite && Geo.distance($0.coordinate, c) < 5 }
    }

    func deletePlace(_ p: SavedPlace) {
        savedPlaces.removeAll { $0.id == p.id }
        Task { if let fresh = try? await APIClient.shared.deletePlace(id: p.id) { savedPlaces = fresh } }
    }

    func recordSearch(_ payload: HistoryPayload) {
        Task { if let fresh = try? await APIClient.shared.addHistory(kind: .search, payload: payload) { history = fresh } }
    }

    func recordTrip(_ payload: HistoryPayload) {
        Task { if let fresh = try? await APIClient.shared.addHistory(kind: .trip, payload: payload) { history = fresh } }
    }

    func clearHistory() {
        history = []
        Task { _ = try? await APIClient.shared.clearHistory() }
    }

    func refreshAlerts() async {
        if let a = try? await APIClient.shared.alerts() { alerts = a }
    }
}

#if DEBUG
extension AppModel {
    /// Starts a real activity on real data, placed at the asked moment of the trip.
    private func startLiveDemo(_ what: String) async {
        if what.hasPrefix("track") {
            let id = what == "tracktall" ? "oasa:550" : "oasa:314"
            guard let line = catalog.line(id),
                  let found = try? await APIClient.shared.vehicles(line: id).vehicles,
                  let v = found.first(where: \.isGPS) ?? found.first
            else { return print("HTLIVE no vehicle on \(id)") }
            // Near the route, so the map shows you too.
            let stop = try? await APIClient.shared.line(id).patterns.first.flatMap { p in p.stops[safe: p.stops.count / 2].flatMap { catalog.stop($0) } }
            liveActivities.demo = (.now, stop.map { CLLocation(latitude: $0.lat + 0.002, longitude: $0.lon + 0.002) })
            liveActivities.pin(v, line: line)
            return
        }
        var options = APIClient.PlanOptions()
        options.modes = [.bus, .trolley]
        guard let plan = try? await APIClient.shared.plan(from: (37.9755, 23.7348), to: (38.0030, 23.7480), options: options) else { return print("HTLIVE no plan") }
        let long = plan.itineraries.first { $0.legs.contains { $0.kind == .ride && ($0.stops ?? 0) >= 6 } }
        guard let trip = long ?? plan.itineraries.first(where: { !$0.rideLegs.isEmpty }) else { return print("HTLIVE no ride") }
        let kind: Leg.Kind = what == "walk" ? .walk : .ride
        guard let leg = trip.legs.first(where: { $0.kind == kind }), !leg.coordinates.isEmpty else { return print("HTLIVE no \(what)") }
        let share = what == "wait" ? 0 : (what == "walk" ? 0.35 : 0.5)
        let spot = Geo.Polyline(leg.coordinates).point(at: Geo.Polyline(leg.coordinates).length * share)?.0 ?? leg.from.coordinate
        let now = what == "wait" ? Date.now : leg.departDate.addingTimeInterval(leg.arriveDate.timeIntervalSince(leg.departDate) * share)
        liveActivities.demo = (now, CLLocation(latitude: spot.latitude, longitude: spot.longitude))
        liveActivities.startTrip(trip, destination: "Κυψέλη", catalog: catalog)
        print("HTLIVE started \(what): \(leg.lineLabel ?? "walk"), \(leg.stops ?? 0) stops")
    }

    /// CI screenshots: `-HTScreen <name>` opens a screen right after launch.
    /// `live:walk`, `live:wait`, `live:ride`, `live:track`, `live:tracktall` start a Live Activity.
    /// Names: home, panel, lines, profile, alerts, plan, line:<id>, station:<id>, stop:<id>; plan:<lat>,<lon>; pin:<lat>,<lon>[,<zoom out to>]; add @collapsed to collapse after,
    /// or @closed to go back to the map after.
    /// `line:<id>~1` opens a line on its second variant.
    func openScreenshotRoute() {
        guard var screen = UserDefaults.standard.string(forKey: "HTScreen"), !screen.isEmpty else { return }
        // A trailing "@collapsed" opens the screen, then drops the sheet to its pill.
        let collapse = screen.hasSuffix("@collapsed")
        if collapse { screen.removeLast("@collapsed".count) }
        // "@large" pulls the sheet all the way up.
        if screen.hasSuffix("@large") {
            screen.removeLast("@large".count)
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(2))
                withAnimation(.snappy) { self.detent = SheetDetent.large }
            }
        }
        // "@closed" opens it, lets live data arrive, then goes back to the plain map.
        if screen.hasSuffix("@closed") {
            screen.removeLast("@closed".count)
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(9))
                self.popToRoot()
            }
        }
        defer {
            if collapse {
                Task { @MainActor in
                    try? await Task.sleep(for: .seconds(2))
                    withAnimation(.snappy) { self.detent = SheetDetent.collapsed }
                }
            }
        }
        let parts = screen.split(separator: ":", maxSplits: 1).map(String.init)
        let arg = parts.count > 1 ? parts[1] : ""
        // Same entry point as a tap, so the sheet rises to the route's own height.
        switch parts[0] {
        case "panel": withAnimation(.snappy) { detent = SheetDetent.medium }
        case "lines":
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(1))
                self.showLines()
            }
        case "profile": open(.profile)
        case "alerts": open(.alerts)
        case "plan":
            let c = arg.split(separator: ",").compactMap { Double($0) }
            open(.plan(c.count == 2 ? PlanEndpoint(name: String(localized: "Dropped pin"), lat: c[0], lon: c[1]) : nil))
        case "line":
            let bits = arg.split(separator: "~").map(String.init)
            open(.line(bits.first ?? arg))
            if bits.count > 1, let v = Int(bits[1]) { focusVariant = v }
        case "live": Task { await startLiveDemo(arg) }
        case "pin":
            let c = arg.split(separator: ",").compactMap { Double($0) }
            guard c.count >= 2 else { break }
            Task { @MainActor in
                // Once the map is up, so a recording shows the pin land.
                try? await Task.sleep(for: .seconds(7))
                let spot = CLLocationCoordinate2D(latitude: c[0], longitude: c[1])
                self.dropPin(at: spot)
                // A third number zooms out to that level, bringing the location dot up to the pin.
                guard c.count == 3 else { return }
                try? await Task.sleep(for: .seconds(3))
                self.fly(to: spot, zoom: c[2])
            }
        case "station": open(.station(arg))
        case "stop": open(.stop(arg))
        default: break
        }
    }
}
#endif
