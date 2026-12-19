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
    var mode: LiveActivityMode {
        LiveActivityMode(rawValue: UserDefaults.standard.string(forKey: SettingsKey.liveActivityMode) ?? "") ?? .automatic
    }

    var isAvailable: Bool { ActivityAuthorizationInfo().areActivitiesEnabled }
    var pinnedVehicleId: String? { vehicleActivity?.attributes.vehicleId }

    // MARK: Trip

    func startTrip(_ itinerary: Itinerary, destination: String, catalog: Catalog) {
        endTrip()
        guard isAvailable else { return }
        let state = Self.tripState(itinerary, catalog: catalog, now: .now, live: mode.usesLiveUpdates)
        tripActivity = try? Activity.request(
            attributes: TripActivityAttributes(destination: destination),
            content: .init(state: state, staleDate: itinerary.arriveDate.addingTimeInterval(600)),
            pushType: nil
        )
        refreshBackgroundMode()
        tripTask = Task { [weak self] in
            while !Task.isCancelled {
                guard let self, let activity = self.tripActivity else { return }
                let now = Date()
                if now > itinerary.arriveDate.addingTimeInterval(120) {
                    self.endTrip()
                    return
                }
                let live = self.mode.usesLiveUpdates
                let s = Self.tripState(itinerary, catalog: catalog, now: now, live: live)
                await activity.update(.init(state: s, staleDate: itinerary.arriveDate.addingTimeInterval(600)))
                // Timeline mode only needs a refresh at leg boundaries.
                let nextBoundary = itinerary.legs.map(\.arriveDate).first { $0 > now } ?? itinerary.arriveDate
                let sleep = live ? 15 : max(15, nextBoundary.timeIntervalSince(now))
                try? await Task.sleep(for: .seconds(sleep))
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

    static func tripState(_ it: Itinerary, catalog: Catalog, now: Date, live: Bool) -> TripActivityAttributes.ContentState {
        let greek = Locale.prefersGreek
        let total = max(1, it.arriveAt - it.departAt)
        let progress = min(1, max(0, (now.timeIntervalSince1970 - it.departAt) / total))
        let current = it.legs.first { $0.arriveDate > now } ?? it.legs.last
        guard let leg = current else {
            return .init(title: String(localized: "Arrive"), subtitle: nil, symbol: "flag.checkered",
                         nextEvent: it.arriveDate, arrival: it.arriveDate, progress: 1, isLive: live)
        }
        let toName = leg.to.stop.flatMap { catalog.stop($0)?.displayName(greek: greek) } ?? leg.to.name
        switch leg.kind {
        case .walk, .bike:
            let next = it.legs.first { $0.kind == .ride && $0.departDate >= leg.arriveDate }
            let title = toName.map { String(localized: "Walk to \($0)") } ?? String(localized: "Walk to destination")
            return .init(
                title: title,
                subtitle: next.map { "\($0.lineLabel ?? "") \($0.headsign ?? "")".trimmingCharacters(in: .whitespaces) },
                lineLabel: next?.lineLabel, lineColorHex: next?.color, lineTextHex: next?.textColor,
                symbol: leg.kind == .bike ? "bicycle" : "figure.walk",
                nextEvent: next?.departDate ?? leg.arriveDate, arrival: it.arriveDate,
                stopsRemaining: nil, progress: progress, isLive: live
            )
        case .ride:
            let boarded = now >= leg.departDate
            return .init(
                title: boarded ? (toName.map { String(localized: "Get off at \($0)") } ?? String(localized: "Ride")) : String(localized: "Board \(leg.lineLabel ?? "")"),
                subtitle: leg.headsign,
                lineLabel: leg.lineLabel, lineColorHex: leg.color, lineTextHex: leg.textColor,
                symbol: leg.transitMode?.symbol ?? "bus.fill",
                nextEvent: boarded ? leg.arriveDate : leg.departDate, arrival: it.arriveDate,
                stopsRemaining: leg.stops, progress: progress, isLive: live
            )
        }
    }

    // MARK: Pinned vehicle

    func pin(_ v: Vehicle, line: Line, nextStopName: String?) {
        unpin()
        guard isAvailable else { return }
        let attrs = VehicleActivityAttributes(
            vehicleId: v.id, lineId: line.id, lineLabel: line.label, colorHex: line.color,
            textHex: line.textColor, symbol: line.mode.symbol, headsign: v.headsign ?? line.name
        )
        vehicleActivity = try? Activity.request(
            attributes: attrs,
            content: .init(state: vehicleState(v, nextStopName: nextStopName), staleDate: Date().addingTimeInterval(300)),
            pushType: nil
        )
        refreshBackgroundMode()
        vehicleTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(self?.mode.usesLiveUpdates == true ? 15 : 60))
                guard let self, let activity = self.vehicleActivity else { return }
                guard let r = try? await APIClient.shared.vehicles(line: line.id),
                      let fresh = r.vehicles.first(where: { $0.id == v.id })
                else { continue }
                await activity.update(.init(state: self.vehicleState(fresh, nextStopName: nil), staleDate: Date().addingTimeInterval(300)))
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

    private func vehicleState(_ v: Vehicle, nextStopName: String?) -> VehicleActivityAttributes.ContentState {
        let distance = location?.coordinate.map { Geo.distance($0, .init(latitude: v.lat, longitude: v.lon)) }
        let eta: Date? = distance.flatMap { d in
            guard let s = v.speed, s > 0.5 else { return nil }
            return Date().addingTimeInterval(d / s)
        }
        return .init(nextStop: nextStopName, eta: eta, distanceMeters: distance, delaySec: v.delaySec,
                     updatedAt: Date(timeIntervalSince1970: v.at), isGPS: v.isGPS)
    }

    private func refreshBackgroundMode() {
        let anyLive = (tripActivity != nil || vehicleActivity != nil) && mode.usesLiveUpdates
        location?.setBackgroundLive(anyLive)
    }
}
