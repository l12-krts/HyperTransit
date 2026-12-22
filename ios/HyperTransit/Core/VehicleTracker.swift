import CoreLocation
import Foundation

/// Follows one vehicle along its route and writes what its Live Activity shows.
@MainActor
final class VehicleTracker {
    typealias State = VehicleActivityAttributes.ContentState

    private struct Route {
        var patternId: String
        var path: FlatPath
        var names: [String]
        var ids: [String]
        var points: [FlatPoint]
        var offsets: [Double]
        var drawing: PackedLines
        var toDrawing: (FlatPoint) -> FlatPoint
    }

    private(set) var vehicle: Vehicle
    private let line: Line
    private let map: FlatMap
    private var detail: LineDetail?
    private var route: Route?
    private var lastAt: Double?
    private var nearEta: (stop: String, at: Date)?

    init(_ v: Vehicle, line: Line) {
        vehicle = v
        self.line = line
        map = FlatMap(lat: v.lat, lon: v.lon)
    }

    func refresh(location: CLLocation?) async {
        async let fresh = try? APIClient.shared.vehicles(line: line.id)
        if detail == nil { detail = try? await APIClient.shared.line(line.id) }
        if let v = await fresh?.vehicles.first(where: { $0.id == vehicle.id }) { vehicle = v }
        chooseRoute()
        guard let r = route, let near = nearest(to: location, on: r) else { return }
        let id = r.ids[near]
        guard let arrivals = try? await APIClient.shared.stop(id).arrivals else { return }
        nearEta = arrivals.first { $0.vehicle == vehicle.id && $0.line == line.id }.map { (id, $0.date) }
    }

    /// The pattern the vehicle says it runs, else the one that fits its position, heading and sign best.
    private func chooseRoute() {
        guard let d = detail else { return }
        if let r = route, vehicle.pattern == nil || vehicle.pattern == r.patternId { return }
        let here = map.point(lat: vehicle.lat, lon: vehicle.lon)
        let sign = vehicle.headsign
        var best: (Pattern, FlatPath)?
        var bestCost = Double.infinity
        for p in d.patterns {
            var pts = p.coordinates.map { map.point(lat: $0.latitude, lon: $0.longitude) }
            if pts.count < 2 { pts = p.stops.compactMap { d.stops[$0] }.map { map.point(lat: $0.lat, lon: $0.lon) } }
            let path = FlatPath(pts)
            guard let hit = path.project(here) else { continue }
            var cost = hit.off
            if p.id == vehicle.pattern { cost -= 100_000 }
            if let sign, p.headsign.compare(sign, options: [.caseInsensitive, .diacriticInsensitive]) != .orderedSame { cost += 200 }
            if let b = vehicle.bearing {
                let a = path.point(at: hit.at - 40), z = path.point(at: hit.at + 40)
                let way = atan2(z.x - a.x, z.y - a.y) * 180 / .pi
                let turn = abs((b - way + 540).truncatingRemainder(dividingBy: 360) - 180)
                if turn > 100 { cost += 400 }
            }
            // Between equals, the full route over a short turn.
            cost -= path.length / 1000
            if cost < bestCost { (best, bestCost) = ((p, path), cost) }
        }
        guard let (p, path) = best else { return }
        let stops = p.stops.compactMap { id in d.stops[id].map { (id, $0) } }
        let points = stops.map { map.point(lat: $0.1.lat, lon: $0.1.lon) }
        let xs = path.points.map(\.x), ys = path.points.map(\.y)
        guard let x0 = xs.min(), let x1 = xs.max(), let y0 = ys.min(), let y1 = ys.max() else { return }
        let unit = max(x1 - x0, y1 - y0, 1) / 1000
        let place: (FlatPoint) -> FlatPoint = { FlatPoint(x: ($0.x - x0) / unit, y: (y1 - $0.y) / unit) }
        var tolerance = 4.0
        var drawn = FlatPath.simplify(path.points.map(place), tolerance: tolerance)
        while drawn.count > 150 {
            tolerance *= 1.5
            drawn = FlatPath.simplify(path.points.map(place), tolerance: tolerance)
        }
        lastAt = nil
        nearEta = nil
        route = Route(
            patternId: p.id, path: path, names: stops.map { $0.1.displayName(greek: Locale.prefersGreek) },
            ids: stops.map(\.0), points: points, offsets: path.offsets(of: points),
            drawing: PackedLines(drawn), toDrawing: place
        )
    }

    private func nearest(to location: CLLocation?, on r: Route) -> Int? {
        guard let c = location?.coordinate else { return nil }
        let me = map.point(lat: c.latitude, lon: c.longitude)
        return r.points.indices.min { r.points[$0].distance(to: me) < r.points[$1].distance(to: me) }
    }

    func state(now: Date, location: CLLocation?) -> State {
        let here = CLLocationCoordinate2D(latitude: vehicle.lat, longitude: vehicle.lon)
        let age = now.timeIntervalSince1970 - vehicle.at
        var s = State(updatedAt: Date(timeIntervalSince1970: vehicle.at), isGPS: vehicle.isGPS && age < 180)
        s.metres = location.map { Geo.distance($0.coordinate, here) }
        guard let r = route, let hit = r.path.project(map.point(lat: vehicle.lat, lon: vehicle.lon), hint: lastAt) else { return s }
        lastAt = hit.at
        s.route = r.drawing
        // Measured on the drawn line, whose length differs a little from the real one.
        let drawn = FlatPath(r.drawing.lines.first?.points ?? [])
        if let spot = drawn.project(r.toDrawing(r.path.point(at: hit.at)), hint: drawn.length * hit.at / max(1, r.path.length)) {
            s.progress = spot.at / max(1, drawn.length)
        }
        let passed = r.offsets.lastIndex { $0 <= hit.at + 25 }
        s.lastStop = passed.map { r.names[$0] }
        let next = (passed ?? -1) + 1
        s.isAtEnd = next >= r.names.count
        if !s.isAtEnd { s.nextStop = r.names[next] }
        if let location, let near = nearest(to: location, on: r) {
            s.you = r.toDrawing(map.point(lat: location.coordinate.latitude, lon: location.coordinate.longitude))
            s.nearStop = r.names[near]
            s.isPastNear = r.offsets[near] < hit.at - 60
            if !s.isPastNear, let eta = nearEta, eta.stop == r.ids[near] {
                s.nearMinutes = max(0, Int((eta.at.timeIntervalSince(now) / 60).rounded(.up)))
            }
        }
        return s
    }
}
