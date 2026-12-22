import ActivityKit
import CoreLocation
import Foundation
import Observation

/// Starts and updates Live Activities locally. Without a paid developer account there is no
/// APNs push, so "live" mode keeps the app alive with background location and updates the
/// activity itself; "timeline" mode relies on the widget's self-updating timers.
@MainActor
@Observable
final class LiveActivityManager {
    private(set) var tripActivity: Activity<TripActivityAttributes>?
    private(set) var vehicleActivity: Activity<VehicleActivityAttributes>?
    private var tripTask: Task<Void, Never>?
    private var vehicleTask: Task<Void, Never>?

    @ObservationIgnored weak var location: LocationService?
    #if DEBUG
    /// CI screenshots: pretend to be somewhere along the trip, at some moment of it.
    @ObservationIgnored var demo: (now: Date, fix: CLLocation?)?
    #endif

    var mode: LiveActivityMode {
        LiveActivityMode(rawValue: UserDefaults.standard.string(forKey: SettingsKey.liveActivityMode) ?? "") ?? .automatic
    }

    init() {
        // Activities outlive the app. Nothing updates one from an earlier run any more, so take it down.
        let trips = Activity<TripActivityAttributes>.activities
        let vehicles = Activity<VehicleActivityAttributes>.activities
        guard !trips.isEmpty || !vehicles.isEmpty else { return }
        Task {
            for a in trips { await a.end(nil, dismissalPolicy: .immediate) }
            for a in vehicles { await a.end(nil, dismissalPolicy: .immediate) }
        }
    }

    var isAvailable: Bool { ActivityAuthorizationInfo().areActivitiesEnabled }
    var pinnedVehicleId: String? { vehicleActivity?.attributes.vehicleId }

    private var now: Date {
        #if DEBUG
        if let demo { return demo.now }
        #endif
        return .now
    }

    private var fix: CLLocation? {
        #if DEBUG
        if let demo, let c = demo.fix?.coordinate {
            return CLLocation(coordinate: c, altitude: 0, horizontalAccuracy: 10, verticalAccuracy: 10, timestamp: .now)
        }
        #endif
        return location?.lastFix
    }

    /// Position moves every few seconds; the network is asked less often.
    private static let tick: TimeInterval = 5
    private static let fetchEvery: TimeInterval = 15
    /// Past this without an update the widget stops trusting its numbers and shows timers.
    private static let staleAfter: TimeInterval = 120

    // MARK: Trip

    func startTrip(_ itinerary: Itinerary, destination: String, catalog: Catalog) {
        endTrip()
        guard isAvailable else { return }
        let tracker = TripTracker(itinerary, destination: destination, catalog: catalog)
        var shown = tracker.state(now: now, location: fix, isUpdating: mode.usesLiveUpdates)
        tripActivity = try? Activity.request(
            attributes: TripActivityAttributes(destination: destination),
            content: .init(state: shown, staleDate: Date().addingTimeInterval(Self.staleAfter)),
            pushType: nil
        )
        refreshBackgroundMode()
        tripTask = Task { [weak self] in
            var fetched = Date.distantPast
            var sent = Date.distantPast
            var arrivedAt: Date?
            while !Task.isCancelled {
                guard let self, let activity = self.tripActivity else { return }
                let live = self.mode.usesLiveUpdates
                if Date().timeIntervalSince(fetched) >= Self.fetchEvery {
                    fetched = Date()
                    await tracker.refresh(now: self.now)
                    guard !Task.isCancelled else { return }
                }
                let state = tracker.state(now: self.now, location: self.fix, isUpdating: live)
                // Unchanged is still worth saying now and then, so it doesn't go stale.
                if state != shown || Date().timeIntervalSince(sent) > 30 {
                    let stale = live ? Date().addingTimeInterval(Self.staleAfter) : itinerary.arriveDate.addingTimeInterval(600)
                    await activity.update(.init(state: state, staleDate: stale))
                    (shown, sent) = (state, Date())
                }
                if state.stage == .arrived { arrivedAt = arrivedAt ?? Date() }
                let isOver = self.now > itinerary.arriveDate.addingTimeInterval(3600)
                if isOver || arrivedAt.map({ Date().timeIntervalSince($0) > 60 }) ?? false {
                    self.endTrip()
                    return
                }
                try? await Task.sleep(for: .seconds(live ? Self.tick : 30))
            }
        }
    }

    func endTrip() {
        tripTask?.cancel()
        tripTask = nil
        if let a = tripActivity { Task { await a.end(nil, dismissalPolicy: .immediate) } }
        tripActivity = nil
        refreshBackgroundMode()
    }

    // MARK: Pinned vehicle

    func pin(_ v: Vehicle, line: Line) {
        unpin()
        guard isAvailable else { return }
        let tracker = VehicleTracker(v, line: line)
        var shown = tracker.state(now: .now, location: fix)
        vehicleActivity = try? Activity.request(
            attributes: VehicleActivityAttributes(
                vehicleId: v.id, lineId: line.id,
                line: LiveLine(label: line.label, colorHex: line.color, textHex: line.textColor, symbol: line.mode.symbol),
                headsign: v.headsign ?? line.name
            ),
            content: .init(state: shown, staleDate: Date().addingTimeInterval(300)),
            pushType: nil
        )
        refreshBackgroundMode()
        vehicleTask = Task { [weak self] in
            while !Task.isCancelled {
                guard let self, let activity = self.vehicleActivity else { return }
                await tracker.refresh(location: self.fix)
                guard !Task.isCancelled else { return }
                let state = tracker.state(now: .now, location: self.fix)
                if state != shown {
                    await activity.update(.init(state: state, staleDate: Date().addingTimeInterval(300)))
                    shown = state
                }
                try? await Task.sleep(for: .seconds(self.mode.usesLiveUpdates ? Self.fetchEvery : 60))
            }
        }
    }

    func unpin() {
        vehicleTask?.cancel()
        vehicleTask = nil
        if let a = vehicleActivity { Task { await a.end(nil, dismissalPolicy: .immediate) } }
        vehicleActivity = nil
        refreshBackgroundMode()
    }

    private func refreshBackgroundMode() {
        let anyLive = (tripActivity != nil || vehicleActivity != nil) && mode.usesLiveUpdates
        location?.setBackgroundLive(anyLive)
    }
}
