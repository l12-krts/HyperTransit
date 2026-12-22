import Foundation

enum APIError: LocalizedError {
    case unauthorized
    case notWhitelisted
    case server(Int, String)
    case transport(Error)

    var errorDescription: String? {
        switch self {
        case .unauthorized: String(localized: "Session expired")
        case .notWhitelisted: String(localized: "This account isn't on the access list")
        case .server(_, let m): m
        case .transport(let e): e.localizedDescription
        }
    }
}

/// Talks to the HyperTransit backend. Every route except auth requires the session token.
actor APIClient {
    static let shared = APIClient()

    private let session: URLSession
    private let decoder = JSONDecoder()
    private var token: String?
    /// Called on the main actor when the backend rejects the session.
    private var onUnauthorized: (@MainActor @Sendable () -> Void)?

    init() {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 25
        config.requestCachePolicy = .useProtocolCachePolicy
        config.urlCache = URLCache(memoryCapacity: 16 << 20, diskCapacity: 128 << 20)
        session = URLSession(configuration: config)
    }

    func setToken(_ token: String?) { self.token = token }
    func setUnauthorizedHandler(_ handler: @escaping @MainActor @Sendable () -> Void) { onUnauthorized = handler }

    // MARK: Core

    private func request(
        _ path: String,
        method: String = "GET",
        query: [String: String] = [:],
        body: (any Encodable)? = nil
    ) throws -> URLRequest {
        var comps = URLComponents(url: Config.backendURL.appending(path: "api" + path), resolvingAgainstBaseURL: false)!
        if !query.isEmpty { comps.queryItems = query.sorted { $0.key < $1.key }.map { URLQueryItem(name: $0.key, value: $0.value) } }
        var req = URLRequest(url: comps.url!)
        req.httpMethod = method
        req.setValue("application/json", forHTTPHeaderField: "accept")
        if let token { req.setValue("Bearer \(token)", forHTTPHeaderField: "authorization") }
        if let body {
            req.httpBody = try JSONEncoder().encode(body)
            req.setValue("application/json", forHTTPHeaderField: "content-type")
        }
        return req
    }

    func send<T: Decodable & Sendable>(
        _ path: String,
        method: String = "GET",
        query: [String: String] = [:],
        body: (any Encodable)? = nil,
        fresh: Bool = false,
        as: T.Type = T.self
    ) async throws -> T {
        var req = try request(path, method: method, query: query, body: body)
        if fresh { req.cachePolicy = .reloadIgnoringLocalCacheData }
        let (data, response): (Data, URLResponse)
        do {
            (data, response) = try await session.data(for: req)
        } catch {
            throw APIError.transport(error)
        }
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        switch status {
        case 200..<300:
            return try decoder.decode(T.self, from: data)
        case 401:
            if let onUnauthorized { await onUnauthorized() }
            throw APIError.unauthorized
        case 403:
            throw APIError.notWhitelisted
        default:
            let message = (try? JSONDecoder().decode([String: String].self, from: data))?["error"] ?? "HTTP \(status)"
            throw APIError.server(status, message)
        }
    }

    /// Path segment escaping for ids like "stasy:συνταγμα-metro".
    nonisolated static func seg(_ id: String) -> String {
        id.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed.subtracting(CharacterSet(charactersIn: "/"))) ?? id
    }
}

extension Error {
    /// The request was dropped because its page closed or asked again, not because it failed.
    var isCancellation: Bool {
        if self is CancellationError { return true }
        if case .transport(let inner)? = self as? APIError { return inner.isCancellation }
        return (self as? URLError)?.code == .cancelled
    }
}

// MARK: Endpoints

struct AuthResponse: Decodable, Sendable { let token: String; let user: User }
private struct LinesResponse: Decodable, Sendable { let lines: [Line] }
private struct AlertsResponse: Decodable, Sendable { let alerts: [ServiceAlert] }
private struct BikesResponse: Decodable, Sendable { let stations: [BikeStation] }
private struct PosResponse: Decodable, Sendable { let points: [PointOfService] }
private struct PlacesResponse: Decodable, Sendable { let places: [Place] }
private struct StreetsResponse: Decodable, Sendable { let streets: [Street] }
private struct MeResponse: Decodable, Sendable { let user: User }
struct SavedPlacesResponse: Decodable, Sendable { let places: [SavedPlace] }
struct FavoritesResponse: Decodable, Sendable { let favorites: [Favorite] }
struct HistoryResponse: Decodable, Sendable { let history: [HistoryEntry] }
struct WhitelistResponse: Decodable, Sendable {
    struct Entry: Decodable, Hashable, Sendable { let email: String; let addedAt: TimeInterval }
    let admin: String?
    let emails: [Entry]
}

/// The compact stop index ships rows: [id, name, lat, lon, modes, lines].
struct StopIndexResponse: Decodable, Sendable {
    let stops: [Stop]

    private enum Keys: String, CodingKey { case stops }
    init(from decoder: Decoder) throws {
        var rows = try decoder.container(keyedBy: Keys.self).nestedUnkeyedContainer(forKey: .stops)
        var out: [Stop] = []
        out.reserveCapacity(rows.count ?? 9000)
        while !rows.isAtEnd {
            var r = try rows.nestedUnkeyedContainer()
            let id = try r.decode(String.self)
            let name = try r.decode(String.self)
            let lat = try r.decode(Double.self)
            let lon = try r.decode(Double.self)
            let modes = try r.decode([String].self).compactMap(Mode.init(rawValue:))
            let lines = try r.decode([String].self)
            out.append(Stop(id: id, name: name, nameEn: nil, code: nil, lat: lat, lon: lon, modes: modes, lines: lines))
        }
        stops = out
    }
}

extension APIClient {
    func signIn(idToken: String) async throws -> AuthResponse {
        struct Body: Encodable { let idToken: String }
        return try await send("/auth/google", method: "POST", body: Body(idToken: idToken))
    }

    func me() async throws -> User { try await send("/me", as: MeResponse.self).user }

    func lines() async throws -> [Line] { try await send("/lines", fresh: true, as: LinesResponse.self).lines }
    func line(_ id: String) async throws -> LineDetail { try await send("/lines/\(Self.seg(id))") }
    func vehicles(line id: String) async throws -> VehiclesResponse { try await send("/lines/\(Self.seg(id))/vehicles") }

    func stopIndex() async throws -> [Stop] { try await send("/stops", fresh: true, as: StopIndexResponse.self).stops }
    func stop(_ id: String) async throws -> StopDetail { try await send("/stops/\(Self.seg(id))") }
    func vehicles(stop id: String) async throws -> VehiclesResponse { try await send("/stops/\(Self.seg(id))/vehicles") }

    func networkGeoJSON() async throws -> Data {
        let req = try request("/network")
        let (data, _) = try await session.data(for: req)
        return data
    }

    /// Street lines in a box, for the walking map in Live Activities.
    func streets(west: Double, south: Double, east: Double, north: Double) async throws -> [Street] {
        let box = [west, south, east, north].map { String(format: "%.4f", locale: Locale(identifier: "en_US_POSIX"), $0) }
        return try await send("/streets", query: ["bbox": box.joined(separator: ",")], as: StreetsResponse.self).streets
    }

    func trains() async throws -> VehiclesResponse { try await send("/trains") }
    func alerts() async throws -> [ServiceAlert] { try await send("/alerts", as: AlertsResponse.self).alerts }
    func bikes() async throws -> [BikeStation] { try await send("/bikes", query: ["all": "1"], as: BikesResponse.self).stations }
    func pointsOfService() async throws -> [PointOfService] { try await send("/pos", as: PosResponse.self).points }

    func searchPlaces(_ q: String, greek: Bool) async throws -> [Place] {
        try await send("/search/places", query: ["q": q, "lang": greek ? "el" : "en"], as: PlacesResponse.self).places
    }

    func nearestAddress(lat: Double, lon: Double, greek: Bool) async throws -> NearestAddress {
        try await send("/search/reverse", query: ["lat": String(format: "%.5f", lat), "lon": String(format: "%.5f", lon), "lang": greek ? "el" : "en"])
    }

    func placeDetails(osmType: String, osmId: Int) async throws -> PlaceDetails {
        try await send("/places/\(osmType):\(osmId)")
    }

    func indoor(stop id: String) async throws -> IndoorMap { try await send("/indoor/\(Self.seg(id))") }

    struct PlanOptions: Sendable, Hashable {
        var time: Date?
        var arriveBy = false
        var modes: Set<Mode> = []
        var bike = false
    }

    func plan(from: (Double, Double), to: (Double, Double), options: PlanOptions) async throws -> PlanResult {
        var q = ["from": "\(from.0),\(from.1)", "to": "\(to.0),\(to.1)"]
        if let t = options.time { q["time"] = String(Int(t.timeIntervalSince1970)) }
        if options.arriveBy { q["arriveBy"] = "1" }
        if !options.modes.isEmpty { q["modes"] = options.modes.map(\.rawValue).sorted().joined(separator: ",") }
        if options.bike { q["bike"] = "1" }
        return try await send("/plan", query: q)
    }

    // Account
    func savedPlaces() async throws -> [SavedPlace] { try await send("/me/places", as: SavedPlacesResponse.self).places }
    func savePlace(kind: SavedPlace.Kind, name: String, address: String?, lat: Double, lon: Double) async throws -> [SavedPlace] {
        struct Body: Encodable { let kind: String; let name: String; let address: String?; let lat: Double; let lon: Double }
        return try await send("/me/places", method: "POST", body: Body(kind: kind.rawValue, name: name, address: address, lat: lat, lon: lon), as: SavedPlacesResponse.self).places
    }
    func deletePlace(id: String) async throws -> [SavedPlace] {
        try await send("/me/places", method: "DELETE", query: ["id": id], as: SavedPlacesResponse.self).places
    }

    func favorites() async throws -> [Favorite] { try await send("/me/favorites", as: FavoritesResponse.self).favorites }
    func setFavorite(_ f: Favorite, on: Bool) async throws -> [Favorite] {
        if on {
            return try await send("/me/favorites", method: "POST", body: f, as: FavoritesResponse.self).favorites
        }
        return try await send("/me/favorites", method: "DELETE", query: ["kind": f.kind.rawValue, "ref": f.ref], as: FavoritesResponse.self).favorites
    }

    func history() async throws -> [HistoryEntry] { try await send("/me/history", as: HistoryResponse.self).history }
    func addHistory(kind: HistoryEntry.Kind, payload: HistoryPayload) async throws -> [HistoryEntry] {
        struct Body: Encodable { let kind: String; let payload: HistoryPayload }
        return try await send("/me/history", method: "POST", body: Body(kind: kind.rawValue, payload: payload), as: HistoryResponse.self).history
    }
    func clearHistory() async throws -> [HistoryEntry] {
        try await send("/me/history", method: "DELETE", as: HistoryResponse.self).history
    }

    // Admin
    func whitelist() async throws -> WhitelistResponse { try await send("/admin/whitelist") }
    func addToWhitelist(_ email: String) async throws -> WhitelistResponse {
        try await send("/admin/whitelist", method: "POST", body: ["email": email])
    }
    func removeFromWhitelist(_ email: String) async throws -> WhitelistResponse {
        try await send("/admin/whitelist", method: "DELETE", query: ["email": email])
    }
}
