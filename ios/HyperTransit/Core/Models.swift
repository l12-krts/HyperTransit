import CoreLocation
import Foundation
import SwiftUI

// Mirrors backend/src/lib/types.ts.

enum Mode: String, Codable, CaseIterable, Identifiable, Sendable {
    case metro, tram, suburban, rail, bus, trolley, municipal
    var id: String { rawValue }

    var title: LocalizedStringKey {
        switch self {
        case .metro: "Metro"
        case .tram: "Tram"
        case .suburban: "Suburban"
        case .rail: "Trains"
        case .bus: "Bus"
        case .trolley: "Trolley"
        case .municipal: "Municipal"
        }
    }

    var symbol: String {
        switch self {
        case .metro: "tram.fill.tunnel"
        case .tram: "lightrail.fill"
        case .suburban, .rail: "train.side.front.car"
        case .bus, .municipal: "bus.fill"
        case .trolley: "bus.doubledecker.fill"
        }
    }

    /// Rail modes are always drawn on the map.
    var isRail: Bool { [.metro, .tram, .suburban, .rail].contains(self) }

    /// Order of the Lines page tabs.
    static let tabs: [Mode] = [.metro, .tram, .suburban, .bus, .trolley, .municipal]
}

struct Line: Codable, Identifiable, Hashable, Sendable {
    let id: String
    let mode: Mode
    let label: String
    let name: String
    let nameEn: String?
    let color: String
    let textColor: String
    let source: String

    init(id: String, mode: Mode, label: String, name: String, nameEn: String?, color: String, textColor: String, source: String) {
        (self.id, self.mode, self.label, self.name, self.nameEn) = (id, mode, label, name, nameEn)
        (self.color, self.textColor, self.source) = (color, textColor, source)
    }

    /// Tolerant: one odd line upstream (missing label, unknown mode) must not empty the whole list.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        mode = (try? c.decode(Mode.self, forKey: .mode)) ?? .bus
        let name = (try? c.decodeIfPresent(String.self, forKey: .name)) ?? nil
        label = ((try? c.decodeIfPresent(String.self, forKey: .label)) ?? nil).flatMap { $0.isEmpty ? nil : $0 }
            ?? id.split(separator: ":").last.map(String.init) ?? id
        self.name = name ?? label
        nameEn = (try? c.decodeIfPresent(String.self, forKey: .nameEn)) ?? nil
        color = ((try? c.decodeIfPresent(String.self, forKey: .color)) ?? nil) ?? "#6B7280"
        textColor = ((try? c.decodeIfPresent(String.self, forKey: .textColor)) ?? nil) ?? "#FFFFFF"
        source = ((try? c.decodeIfPresent(String.self, forKey: .source)) ?? nil) ?? ""
    }

    func displayName(greek: Bool) -> String { greek ? name : (nameEn ?? name) }
    var tint: Color { Color(hex: color) }
    var foreground: Color { Color(hex: textColor) }
}

struct Pattern: Codable, Identifiable, Hashable, Sendable {
    let id: String
    let headsign: String
    let direction: Int
    let stops: [String]
    /// [lon, lat]
    let shape: [[Double]]

    var coordinates: [CLLocationCoordinate2D] {
        shape.compactMap { $0.count >= 2 ? CLLocationCoordinate2D(latitude: $0[1], longitude: $0[0]) : nil }
    }
}

struct Stop: Codable, Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    let nameEn: String?
    let code: String?
    let lat: Double
    let lon: Double
    let modes: [Mode]
    let lines: [String]

    var coordinate: CLLocationCoordinate2D { .init(latitude: lat, longitude: lon) }
    func displayName(greek: Bool) -> String { greek ? name : (nameEn ?? name) }
    var isStation: Bool { modes.contains(where: \.isRail) }
}

struct LineDetail: Codable, Sendable {
    let line: Line
    let patterns: [Pattern]
    let stops: [String: Stop]

    /// The longest pattern of each direction (0, then 1): the line as riders know it, without
    /// short-turn variants. The direction picker and the map both use these.
    var mainPatterns: [Pattern] {
        let byDir = Dictionary(grouping: patterns, by: \.direction)
        return byDir.keys.sorted().compactMap { byDir[$0]?.max { $0.stops.count < $1.stops.count } }
    }
}

enum PositionKind: String, Codable, Sendable {
    case gps, estimate, timetable
}

struct Vehicle: Codable, Identifiable, Hashable, Sendable {
    let id: String
    let line: String
    let mode: Mode
    let label: String?
    let headsign: String?
    let lat: Double
    let lon: Double
    let bearing: Double?
    let at: TimeInterval
    let kind: PositionKind
    let delaySec: Int?
    let speed: Double?
    let nextStop: String?
    /// [lon, lat] ahead of the vehicle, for smooth interpolation between polls.
    let path: [[Double]]?

    var isGPS: Bool { kind == .gps }
}

struct VehiclesResponse: Codable, Sendable {
    let updatedAt: TimeInterval
    let nextUpdateAt: TimeInterval
    let vehicles: [Vehicle]
}

struct Arrival: Codable, Identifiable, Hashable, Sendable {
    let line: String
    let stop: String
    let headsign: String?
    let at: TimeInterval
    let scheduledAt: TimeInterval?
    let delaySec: Int?
    let kind: PositionKind
    let vehicle: String?
    let platform: String?

    var id: String { "\(line)|\(vehicle ?? "")|\(Int(at))" }
    var date: Date { Date(timeIntervalSince1970: at) }
    var isLive: Bool { kind == .gps }
}

struct StopDetail: Codable, Sendable {
    let stop: Stop?
    let arrivals: [Arrival]
}

struct ServiceAlert: Codable, Identifiable, Hashable, Sendable {
    let id: String
    let title: String
    let url: String?
    let published: TimeInterval
    let from: String?
    let until: String?
    let modes: [Mode]
    let lines: [String]
}

struct BikeStation: Codable, Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    let lat: Double
    let lon: Double
    let bikes: Int
    let docks: Int
    let capacity: Int?
}

struct PointOfService: Codable, Identifiable, Hashable, Sendable {
    enum Kind: String, Codable, Sendable { case ticket, card, elevator }
    let id: String
    let kind: Kind
    let name: String
    let lat: Double
    let lon: Double
    let note: String?
}

struct Place: Codable, Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    let street: String?
    let area: String?
    let lat: Double
    let lon: Double
    let category: String?
    let osmType: String
    let osmId: Int

    var coordinate: CLLocationCoordinate2D { .init(latitude: lat, longitude: lon) }
}

struct PlaceDetails: Codable, Sendable {
    struct Tags: Codable, Sendable {
        let openingHours: String?
        let phone: String?
        let website: String?
        let wheelchair: String?
        let cuisine: String?
        let description: String?
    }
    let id: String
    let name: String?
    let tags: Tags
    let images: [String]
}

struct User: Codable, Hashable, Sendable {
    let email: String
    let name: String?
    let picture: String?
    let isAdmin: Bool
}

// MARK: Account data

struct SavedPlace: Codable, Identifiable, Hashable, Sendable {
    enum Kind: String, Codable, Sendable { case home, work, favorite }
    let id: String
    let kind: Kind
    let name: String
    let address: String?
    let lat: Double
    let lon: Double

    var coordinate: CLLocationCoordinate2D { .init(latitude: lat, longitude: lon) }
}

struct Favorite: Codable, Hashable, Sendable {
    enum Kind: String, Codable, Sendable { case line, stop }
    let kind: Kind
    let ref: String
}

struct HistoryEntry: Codable, Identifiable, Hashable, Sendable {
    enum Kind: String, Codable, Sendable { case search, trip }
    let id: String
    let kind: Kind
    let payload: HistoryPayload
    let createdAt: TimeInterval
}

/// What a recent search or trip points at.
struct HistoryPayload: Codable, Hashable, Sendable {
    var title: String
    var subtitle: String?
    var stopId: String?
    var lineId: String?
    var lat: Double?
    var lon: Double?
    var osmType: String?
    var osmId: Int?
}

// MARK: Trip planning

struct LegPlace: Codable, Hashable, Sendable {
    let name: String?
    let stop: String?
    let lat: Double
    let lon: Double
    var coordinate: CLLocationCoordinate2D { .init(latitude: lat, longitude: lon) }
}

struct Leg: Codable, Hashable, Identifiable, Sendable {
    enum Kind: String, Codable, Sendable { case walk, ride, bike }
    struct Step: Codable, Hashable, Sendable {
        let turn: String
        let street: String
        let distanceM: Int
    }
    let kind: Kind
    let mode: String
    let line: String?
    let lineLabel: String?
    let color: String?
    let textColor: String?
    let headsign: String?
    let from: LegPlace
    let to: LegPlace
    let departAt: TimeInterval
    let arriveAt: TimeInterval
    let realtime: Bool
    let delaySec: Int?
    let distanceM: Double?
    let stops: Int?
    let shape: [[Double]]
    let steps: [Step]

    var id: String { "\(kind.rawValue)-\(Int(departAt))-\(line ?? "")" }
    var transitMode: Mode? { Mode(rawValue: mode) }
    var departDate: Date { Date(timeIntervalSince1970: departAt) }
    var arriveDate: Date { Date(timeIntervalSince1970: arriveAt) }
    var tint: Color { color.map { Color(hex: $0) } ?? .secondary }
    var coordinates: [CLLocationCoordinate2D] {
        shape.compactMap { $0.count >= 2 ? .init(latitude: $0[1], longitude: $0[0]) : nil }
    }
}

struct Itinerary: Codable, Hashable, Identifiable, Sendable {
    let departAt: TimeInterval
    let arriveAt: TimeInterval
    let durationSec: Int
    let transfers: Int
    let walkM: Int
    let legs: [Leg]

    var id: String { "\(Int(departAt))-\(Int(arriveAt))-\(legs.map(\.id).joined())" }
    var departDate: Date { Date(timeIntervalSince1970: departAt) }
    var arriveDate: Date { Date(timeIntervalSince1970: arriveAt) }
    var rideLegs: [Leg] { legs.filter { $0.kind == .ride } }
}

struct PlanResult: Codable, Sendable {
    let planner: String
    let itineraries: [Itinerary]
}

// MARK: Indoor

struct IndoorMap: Decodable, Sendable {
    struct Station: Decodable, Sendable {
        let id: String
        let name: String
        let nameEn: String?
        let lat: Double
        let lon: Double
    }
    let station: Station
    let curated: Bool
    let levelLabels: [String: String]
    let levels: [String]
    /// Raw GeoJSON features, rendered by Mapbox.
    let features: [IndoorFeature]
}

struct IndoorFeature: Decodable, Sendable, Identifiable {
    struct Properties: Decodable, Sendable {
        let kind: String
        let level: String?
        let name: String?
        let ref: String?
    }
    struct Geometry: Decodable, Sendable {
        let type: String
        let coordinates: GeoCoordinates
    }
    let id: String
    let properties: Properties
    let geometry: Geometry
}

/// Point / LineString / Polygon coordinates, decoded by shape.
enum GeoCoordinates: Decodable, Sendable {
    case point([Double])
    case line([[Double]])
    case polygon([[[Double]]])

    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        if let p = try? c.decode([Double].self) { self = .point(p) }
        else if let l = try? c.decode([[Double]].self) { self = .line(l) }
        else { self = .polygon(try c.decode([[[Double]]].self)) }
    }
}

// MARK: Helpers

extension Color {
    /// "#rrggbb" → Color. Falls back to gray.
    init(hex: String) {
        var s = hex.trimmingCharacters(in: .whitespaces)
        if s.hasPrefix("#") { s.removeFirst() }
        guard s.count == 6, let v = UInt32(s, radix: 16) else {
            self = .gray
            return
        }
        self.init(
            red: Double((v >> 16) & 0xFF) / 255,
            green: Double((v >> 8) & 0xFF) / 255,
            blue: Double(v & 0xFF) / 255
        )
    }
}
