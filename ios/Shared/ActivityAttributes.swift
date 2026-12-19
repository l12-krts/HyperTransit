import ActivityKit
import Foundation

/// Directions shown on the Lock Screen / Dynamic Island during a trip.
struct TripActivityAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        /// "Walk to Σύνταγμα", "M3 → Δ. Πλακεντίας", "Arrive".
        var title: String
        var subtitle: String?
        var lineLabel: String?
        var lineColorHex: String?
        var lineTextHex: String?
        var symbol: String
        /// Next departure / alighting moment — the widget counts down to it without updates.
        var nextEvent: Date
        var arrival: Date
        var stopsRemaining: Int?
        var progress: Double
        /// false = precomputed timeline (Low Power Mode), true = being updated live.
        var isLive: Bool
    }

    var destination: String
}

/// A bus / train / tram / metro pinned to the Dynamic Island.
struct VehicleActivityAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var nextStop: String?
        var eta: Date?
        var distanceMeters: Double?
        var delaySec: Int?
        var updatedAt: Date
        /// GPS-tracked vs schedule-estimated (metro has no public GPS).
        var isGPS: Bool
    }

    var vehicleId: String
    var lineId: String
    var lineLabel: String
    var colorHex: String
    var textHex: String
    var symbol: String
    var headsign: String
}
