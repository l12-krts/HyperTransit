import CoreLocation
import Foundation
import Observation

/// Lines + stops, cached on disk, searched entirely on-device (no geocoding API cost).
@MainActor
@Observable
final class Catalog {
    private(set) var lines: [Line] = []
    private(set) var stops: [Stop] = []
    private(set) var linesById: [String: Line] = [:]
    private(set) var stopsById: [String: Stop] = [:]
    private(set) var networkGeoJSON: Data?
    private(set) var isLoaded = false

    private var foldedStops: [(stop: Stop, key: String)] = []
    private var foldedLines: [(line: Line, key: String)] = []

    private let cacheDir = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        .appending(path: "catalog", directoryHint: .isDirectory)
    /// Opening the app asks the server again after this long, so new lines and stops show the same day.
    private let maxAge: TimeInterval = 15 * 60
    /// The rail map only changes when a metro or tram line does.
    private let networkMaxAge: TimeInterval = 6 * 3600

    // MARK: Loading

    func load() async {
        try? FileManager.default.createDirectory(at: cacheDir, withIntermediateDirectories: true)
        // Show cached data instantly, then refresh if stale.
        if let cachedLines: [Line] = read("lines.json") { apply(lines: cachedLines) }
        if let cachedStops: [CachedStop] = read("stops.json") { apply(stops: cachedStops.map(\.stop)) }
        networkGeoJSON = try? Data(contentsOf: cacheDir.appending(path: "network.geojson"))
        isLoaded = !lines.isEmpty && !stops.isEmpty

        if !isFresh("lines.json") || lines.isEmpty {
            if let fresh = try? await APIClient.shared.lines() {
                apply(lines: fresh)
                write(fresh, "lines.json")
            }
        }
        if !isFresh("stops.json") || stops.isEmpty {
            if let fresh = try? await APIClient.shared.stopIndex() {
                apply(stops: fresh)
                write(fresh.map(CachedStop.init), "stops.json")
            }
        }
        if !isFresh("network.geojson", for: networkMaxAge) || networkGeoJSON == nil {
            if let data = try? await APIClient.shared.networkGeoJSON(), !data.isEmpty {
                networkGeoJSON = data
                try? data.write(to: cacheDir.appending(path: "network.geojson"))
            }
        }
        isLoaded = !lines.isEmpty
    }

    private func apply(lines new: [Line]) {
        lines = new
        linesById = Dictionary(new.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        foldedLines = new.map { ($0, GreekText.fold("\($0.label) \($0.name) \($0.nameEn ?? "") \($0.operator ?? "") \($0.operatorEn ?? "")")) }
    }

    private func apply(stops new: [Stop]) {
        stops = new
        stopsById = Dictionary(new.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        foldedStops = new.map { ($0, GreekText.fold("\($0.name) \($0.nameEn ?? "")")) }
    }

    // MARK: Lookup

    func line(_ id: String) -> Line? { linesById[id] }
    func stop(_ id: String) -> Stop? { stopsById[id] }

    func lines(for mode: Mode) -> [Line] {
        lines.filter { $0.mode == mode }.sorted { $0.label.localizedStandardCompare($1.label) == .orderedAscending }
    }

    func nearbyStops(to c: CLLocationCoordinate2D, radius: CLLocationDistance = 500, limit: Int = 8) -> [(Stop, CLLocationDistance)] {
        let here = CLLocation(latitude: c.latitude, longitude: c.longitude)
        let dLat = radius / 111_000
        return stops
            .lazy
            .filter { abs($0.lat - c.latitude) < dLat && abs($0.lon - c.longitude) < dLat * 1.3 }
            .map { ($0, here.distance(from: CLLocation(latitude: $0.lat, longitude: $0.lon))) }
            .filter { $0.1 <= radius }
            .sorted { $0.1 < $1.1 }
            .prefix(limit)
            .map { $0 }
    }

    // MARK: Search

    struct Results {
        var stations: [Stop] = []
        var stops: [Stop] = []
        var lines: [Line] = []
        var isEmpty: Bool { stations.isEmpty && stops.isEmpty && lines.isEmpty }
    }

    func search(_ raw: String, near: CLLocationCoordinate2D?) -> Results {
        let q = GreekText.fold(raw)
        guard q.count >= 1 else { return Results() }
        var r = Results()

        // Lines: exact label match first ("040", "Α1", "M3").
        let labelQ = raw.trimmingCharacters(in: .whitespaces).uppercased()
        r.lines = foldedLines
            .compactMap { item -> (Line, Int)? in
                let s = item.line.label.uppercased() == labelQ ? 200 : GreekText.score(query: q, in: item.key)
                return s > 0 ? (item.line, s) : nil
            }
            .sorted { $0.1 > $1.1 || ($0.1 == $1.1 && $0.0.label < $1.0.label) }
            .prefix(8).map(\.0)

        guard q.count >= 2 else { return r }
        let here = near.map { CLLocation(latitude: $0.latitude, longitude: $0.longitude) }
        let scored = foldedStops.compactMap { item -> (Stop, Double)? in
            let s = GreekText.score(query: q, in: item.key)
            guard s > 0 else { return nil }
            // Nearer stops win ties; distance only nudges the score.
            let km = here.map { $0.distance(from: CLLocation(latitude: item.stop.lat, longitude: item.stop.lon)) / 1000 } ?? 0
            return (item.stop, Double(s) - min(km, 20))
        }
        .sorted { $0.1 > $1.1 }

        // Rail stations, de-duplicated by name (metro + tram share names).
        var seen = Set<String>()
        r.stations = scored.map(\.0).filter(\.isStation).filter { seen.insert(GreekText.fold($0.name)).inserted }.prefix(6).map { $0 }
        // Bus stops share names along a street; keep the nearest of each name.
        var seenStops = Set<String>()
        r.stops = scored.map(\.0).filter { !$0.isStation }.filter { seenStops.insert(GreekText.fold($0.name)).inserted }.prefix(10).map { $0 }
        return r
    }

    // MARK: Disk cache

    private func isFresh(_ name: String, for age: TimeInterval? = nil) -> Bool {
        let url = cacheDir.appending(path: name)
        guard let date = (try? FileManager.default.attributesOfItem(atPath: url.path()))?[.modificationDate] as? Date else { return false }
        return Date().timeIntervalSince(date) < (age ?? maxAge)
    }

    private func read<T: Decodable>(_ name: String) -> T? {
        guard let data = try? Data(contentsOf: cacheDir.appending(path: name)) else { return nil }
        return try? JSONDecoder().decode(T.self, from: data)
    }

    private func write<T: Encodable>(_ value: T, _ name: String) {
        guard let data = try? JSONEncoder().encode(value) else { return }
        try? data.write(to: cacheDir.appending(path: name), options: .atomic)
    }
}

/// Stops are decoded from compact rows over the wire but cached as objects.
private struct CachedStop: Codable {
    let stop: Stop
    init(_ s: Stop) { stop = s }
    init(from decoder: Decoder) throws { stop = try Stop(from: decoder) }
    func encode(to encoder: Encoder) throws { try stop.encode(to: encoder) }
}
