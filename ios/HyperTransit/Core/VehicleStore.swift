import CoreLocation
import Foundation
import Observation
import QuartzCore

/// Polls live vehicles for the current selection and produces smoothly animated positions.
///
/// OASA fixes arrive every ~30 s and metro positions are estimates, so each vehicle is
/// dead-reckoned along the path ahead that the backend attaches (the route shape), at its
/// reported or inferred speed. When a new fix lands, the marker eases from where it is drawn
/// to the new projected position instead of jumping.
@MainActor
@Observable
final class VehicleStore {
    enum Source: Equatable {
        case none
        case line(String)
        case stop(String)
        case trains
    }

    struct Rendered: Identifiable {
        let id: String
        let vehicle: Vehicle
        var coordinate: CLLocationCoordinate2D
        var bearing: Double
    }

    private(set) var source: Source = .none
    private(set) var vehicles: [Vehicle] = []
    private(set) var lastUpdate: Date?
    private(set) var error: String?
    /// Bumped every animation frame; the map observes it to redraw.
    private(set) var frame: Int = 0

    private var tracks: [String: Track] = [:]
    private var pollTask: Task<Void, Never>?
    private var displayLink: CADisplayLink?

    private struct Track {
        var vehicle: Vehicle
        var path: Geo.Polyline?
        var speed: Double // m/s
        var fixTime: Double // unix seconds of the fix
        // Easing from the previously drawn position.
        var blendFrom: CLLocationCoordinate2D?
        var blendBearing: Double?
        var blendStart: Double = 0
        var drawn: CLLocationCoordinate2D
        var drawnBearing: Double
    }

    // MARK: Selection

    func follow(_ new: Source) {
        guard new != source else { return }
        source = new
        tracks = [:]
        vehicles = []
        error = nil
        pollTask?.cancel()
        // Redraw now that the tracks are gone. The map only updates on a new frame, and the
        // display link is about to stop (or idle until the first response), so without this the
        // last vehicles stayed on the map, frozen.
        frame &+= 1
        guard new != .none else {
            stopAnimating()
            return
        }
        startAnimating()
        pollTask = Task { [weak self] in await self?.pollLoop() }
    }

    private func pollLoop() async {
        while !Task.isCancelled {
            var wait: Double = 15
            do {
                let r: VehiclesResponse
                switch source {
                case .none: return
                case .line(let id): r = try await APIClient.shared.vehicles(line: id)
                case .stop(let id): r = try await APIClient.shared.vehicles(stop: id)
                case .trains: r = try await APIClient.shared.trains()
                }
                guard !Task.isCancelled else { return }
                ingest(r.vehicles)
                lastUpdate = Date()
                error = nil
                // Respect the server's suggested cadence, within sane bounds.
                wait = min(30, max(5, r.nextUpdateAt - Date().timeIntervalSince1970))
            } catch is CancellationError {
                return
            } catch {
                guard !Task.isCancelled else { return }
                self.error = error.localizedDescription
                wait = 20
            }
            try? await Task.sleep(for: .seconds(wait))
        }
    }

    private func ingest(_ fresh: [Vehicle]) {
        let now = Date().timeIntervalSince1970
        var next: [String: Track] = [:]
        for v in fresh {
            let coord = CLLocationCoordinate2D(latitude: v.lat, longitude: v.lon)
            let pathPoints = v.path?.compactMap { $0.count >= 2 ? CLLocationCoordinate2D(latitude: $0[1], longitude: $0[0]) : nil } ?? []
            let path = pathPoints.count >= 2 ? Geo.Polyline(pathPoints) : nil
            var speed = v.speed ?? Self.defaultSpeed(v.mode)
            if let old = tracks[v.id] {
                // Infer speed from consecutive fixes when the source doesn't report it.
                let dt = v.at - old.vehicle.at
                if v.speed == nil, dt > 5 {
                    let observed = Geo.distance(.init(latitude: old.vehicle.lat, longitude: old.vehicle.lon), coord) / dt
                    if observed < 30 { speed = 0.6 * observed + 0.4 * old.speed }
                }
                next[v.id] = Track(
                    vehicle: v, path: path, speed: speed, fixTime: v.at,
                    blendFrom: old.drawn, blendBearing: old.drawnBearing, blendStart: now,
                    drawn: old.drawn, drawnBearing: old.drawnBearing
                )
            } else {
                next[v.id] = Track(
                    vehicle: v, path: path, speed: speed, fixTime: v.at,
                    drawn: coord, drawnBearing: v.bearing ?? 0
                )
            }
        }
        tracks = next
        vehicles = fresh
        // `tick` skips empty track lists; an empty answer still has to clear the map.
        if next.isEmpty { frame &+= 1 }
    }

    private static func defaultSpeed(_ mode: Mode) -> Double {
        switch mode {
        case .metro: 11
        case .suburban, .rail: 18
        case .tram: 6
        default: 4.5
        }
    }

    // MARK: Animation

    private func startAnimating() {
        guard displayLink == nil else { return }
        let link = CADisplayLink(target: DisplayLinkProxy { [weak self] in self?.tick() }, selector: #selector(DisplayLinkProxy.fire))
        // 15–30 fps is plenty for vehicles and keeps the map cheap.
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 10, maximum: 30, preferred: 20)
        link.add(to: .main, forMode: .common)
        displayLink = link
    }

    private func stopAnimating() {
        displayLink?.invalidate()
        displayLink = nil
    }

    private func tick() {
        guard !tracks.isEmpty else { return }
        let now = Date().timeIntervalSince1970
        for (id, var t) in tracks {
            let fix = CLLocationCoordinate2D(latitude: t.vehicle.lat, longitude: t.vehicle.lon)
            var target = fix
            var heading = t.vehicle.bearing ?? t.drawnBearing
            if let path = t.path {
                // Don't extrapolate forever if updates stop: cap at 90 s past the fix.
                let elapsed = min(max(0, now - t.fixTime), 90)
                if let (p, h) = path.point(at: elapsed * t.speed) {
                    target = p
                    heading = h
                }
            }
            if let from = t.blendFrom {
                let k = min(1, (now - t.blendStart) / 1.6)
                let e = k * k * (3 - 2 * k) // smoothstep
                t.drawn = Geo.lerp(from, target, e)
                t.drawnBearing = Geo.lerpAngle(t.blendBearing ?? heading, heading, e)
                if k >= 1 { t.blendFrom = nil }
            } else {
                t.drawn = target
                t.drawnBearing = Geo.lerpAngle(t.drawnBearing, heading, 0.2)
            }
            tracks[id] = t
        }
        frame &+= 1
    }

    /// Current animated positions.
    var rendered: [Rendered] {
        tracks.values.map { Rendered(id: $0.vehicle.id, vehicle: $0.vehicle, coordinate: $0.drawn, bearing: $0.drawnBearing) }
    }

    func position(of id: String) -> CLLocationCoordinate2D? { tracks[id]?.drawn }
}

/// CADisplayLink retains its target; this breaks the cycle.
private final class DisplayLinkProxy: NSObject {
    let action: @MainActor () -> Void
    init(_ action: @escaping @MainActor () -> Void) { self.action = action }
    @objc func fire() { MainActor.assumeIsolated { action() } }
}
