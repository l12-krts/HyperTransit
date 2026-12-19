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
