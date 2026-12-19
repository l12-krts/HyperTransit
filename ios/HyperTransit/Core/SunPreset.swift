import CoreLocation
import Foundation

/// Picks the Mapbox Standard light preset from the sun's real elevation at the map's location,
/// so the map follows the actual time of day in Athens.
enum MapLight: String, CaseIterable, Identifiable, Codable {
    case auto, dawn, day, dusk, night
    var id: String { rawValue }

    var title: String {
        switch self {
        case .auto: String(localized: "Automatic")
        case .dawn: String(localized: "Dawn")
        case .day: String(localized: "Day")
        case .dusk: String(localized: "Dusk")
        case .night: String(localized: "Night")
        }
    }

    var symbol: String {
        switch self {
        case .auto: "clock"
        case .dawn: "sunrise"
        case .day: "sun.max"
        case .dusk: "sunset"
        case .night: "moon.stars"
        }
    }

    /// Resolves `.auto` for a time and place.
    func resolved(at date: Date = .now, coordinate: CLLocationCoordinate2D) -> MapLight {
        guard self == .auto else { return self }
        let elevation = SolarPosition.elevation(date: date, coordinate: coordinate)
        if elevation > 8 { return .day }
        if elevation < -6 { return .night }
        // Twilight: morning or evening?
        let hour = Calendar(identifier: .gregorian).dateComponents(in: TimeZone(identifier: "Europe/Athens")!, from: date).hour ?? 12
        return hour < 12 ? .dawn : .dusk
    }
}

/// NOAA-style solar elevation (accurate to well under a degree — plenty for lighting).
enum SolarPosition {
    static func elevation(date: Date, coordinate: CLLocationCoordinate2D) -> Double {
        let rad = Double.pi / 180
        let jd = date.timeIntervalSince1970 / 86400 + 2440587.5
        let n = jd - 2451545.0
        let L = (280.460 + 0.9856474 * n).truncatingRemainder(dividingBy: 360)
        let g = (357.528 + 0.9856003 * n).truncatingRemainder(dividingBy: 360) * rad
        let lambda = (L + 1.915 * sin(g) + 0.020 * sin(2 * g)) * rad
        let epsilon = (23.439 - 0.0000004 * n) * rad
        let decl = asin(sin(epsilon) * sin(lambda))
        let ra = atan2(cos(epsilon) * sin(lambda), cos(lambda))
        let gmst = (18.697374558 + 24.06570982441908 * n).truncatingRemainder(dividingBy: 24)
        let lst = (gmst * 15 + coordinate.longitude) * rad
        let hourAngle = lst - ra
        let lat = coordinate.latitude * rad
        let sinAlt = sin(lat) * sin(decl) + cos(lat) * cos(decl) * cos(hourAngle)
        return asin(sinAlt) / rad
    }
}
