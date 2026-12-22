import CoreLocation

/// City-scale geometry for vehicle interpolation.
enum Geo {
    static func distance(_ a: CLLocationCoordinate2D, _ b: CLLocationCoordinate2D) -> Double {
        let r = 6_371_000.0
        let dLat = (b.latitude - a.latitude) * .pi / 180
        let dLon = (b.longitude - a.longitude) * .pi / 180
        let s = sin(dLat / 2) * sin(dLat / 2)
            + cos(a.latitude * .pi / 180) * cos(b.latitude * .pi / 180) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * asin(min(1, sqrt(s)))
    }

    static func bearing(_ a: CLLocationCoordinate2D, _ b: CLLocationCoordinate2D) -> Double {
        let φ1 = a.latitude * .pi / 180, φ2 = b.latitude * .pi / 180
        let Δλ = (b.longitude - a.longitude) * .pi / 180
        let y = sin(Δλ) * cos(φ2)
        let x = cos(φ1) * sin(φ2) - sin(φ1) * cos(φ2) * cos(Δλ)
        return (atan2(y, x) * 180 / .pi + 360).truncatingRemainder(dividingBy: 360)
    }

    static func lerp(_ a: CLLocationCoordinate2D, _ b: CLLocationCoordinate2D, _ t: Double) -> CLLocationCoordinate2D {
        .init(latitude: a.latitude + (b.latitude - a.latitude) * t, longitude: a.longitude + (b.longitude - a.longitude) * t)
    }

    /// Shortest-arc interpolation between two headings.
    static func lerpAngle(_ a: Double, _ b: Double, _ t: Double) -> Double {
        var d = (b - a).truncatingRemainder(dividingBy: 360)
        if d > 180 { d -= 360 }
        if d < -180 { d += 360 }
        return (a + d * t + 360).truncatingRemainder(dividingBy: 360)
    }

    /// True when a route runs back along its own street for a good part of the way, so drawing it
    /// on the center line would paint both passes on top of each other.
    static func retraces(_ line: [CLLocationCoordinate2D]) -> Bool {
        guard line.count > 2, let origin = line.first else { return false }
        let ky = 111_320.0, kx = ky * cos(origin.latitude * .pi / 180)
        let pts = line.map { SIMD2(($0.longitude - origin.longitude) * kx, ($0.latitude - origin.latitude) * ky) }
        func length(_ v: SIMD2<Double>) -> Double { (v * v).sum().squareRoot() }
        var total = 0.0
        for i in 1..<pts.count { total += length(pts[i] - pts[i - 1]) }
        // Even samples, at most ~600 of them however long the line is.
        let step = max(40, total / 600)
        var samples: [(p: SIMD2<Double>, at: Double)] = []
        var walked = 0.0, next = 0.0
        for i in 1..<pts.count {
            let seg = length(pts[i] - pts[i - 1])
            while seg > 0, next <= walked + seg {
                samples.append((pts[i - 1] + (pts[i] - pts[i - 1]) * ((next - walked) / seg), next))
                next += step
            }
            walked += seg
        }
        guard samples.count > 8 else { return false }
        let near = max(25, step * 0.6)
        var doubled = 0
        for a in samples where samples.contains(where: { abs($0.at - a.at) > 250 && length($0.p - a.p) < near }) { doubled += 1 }
        return Double(doubled) > 0.08 * Double(samples.count)
    }

    /// A polyline with cumulative distances, for "advance N metres along the route".
    struct Polyline: Sendable {
        let points: [CLLocationCoordinate2D]
        let cumulative: [Double]
        var length: Double { cumulative.last ?? 0 }

        init(_ points: [CLLocationCoordinate2D]) {
            self.points = points
            var acc = [0.0]
            for i in 1..<max(points.count, 1) { acc.append(acc[i - 1] + Geo.distance(points[i - 1], points[i])) }
            cumulative = acc
        }

        /// Position and heading after travelling `meters` from the start.
        func point(at meters: Double) -> (CLLocationCoordinate2D, Double)? {
            guard points.count >= 2 else { return points.first.map { ($0, 0) } }
            let d = min(max(0, meters), length)
            var i = 0
            while i < cumulative.count - 2 && cumulative[i + 1] < d { i += 1 }
            let seg = cumulative[i + 1] - cumulative[i]
            let t = seg > 0 ? (d - cumulative[i]) / seg : 0
            return (Geo.lerp(points[i], points[i + 1], t), Geo.bearing(points[i], points[i + 1]))
        }
    }
}
