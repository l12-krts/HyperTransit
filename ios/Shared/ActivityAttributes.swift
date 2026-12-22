import ActivityKit
import Foundation

/// A line's badge.
struct LiveLine: Codable, Hashable, Sendable {
    var label: String
    var colorHex: String
    var textHex: String
    var symbol: String
}

/// Directions on the Lock Screen and in the Dynamic Island: the step you are on now.
struct TripActivityAttributes: ActivityAttributes {
    enum Stage: String, Codable, Sendable { case walk, wait, ride, arrived }

    struct Turn: Codable, Hashable, Sendable {
        var turn: Maneuver.Turn
        var street: String
        /// From you for the next turn, from the turn before for the ones after it.
        var metres: Double
    }

    struct ContentState: Codable, Hashable, Sendable {
        var stage: Stage
        /// The line you wait for or ride; on a walk, the one you walk to.
        var line: LiveLine?
        /// Measured by GPS, not read from the timetable.
        var isLive = false
        /// Walk: when the line leaves (or you arrive). Wait: when it comes. Ride: when you get off.
        var event: Date
        var arrival: Date
        /// Whole minutes to `event` when the app wrote this (to the end of the walk on a walk).
        var minutes: Int
        /// false = nothing will refresh this until the next step: show running timers instead.
        var isUpdating: Bool
        /// Stops until the vehicle reaches you, or until you get off.
        var stops: Int?
        var strip: StopStrip?
        /// Your stop, or the next one on board.
        var place: String?
        var turns: [Turn] = []
        var map: WalkMap?
        var byBike = false
    }

    var destination: String
}

/// A bus, train, tram or metro you follow.
struct VehicleActivityAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable, Sendable {
        /// The whole route, drawn 1000 units on its long side, north up; empty until it loads.
        var route = PackedLines()
        /// How far along the route it is, 0...1.
        var progress: Double?
        /// You, in the route's units; may lie outside them.
        var you: FlatPoint?
        var metres: Double?
        var lastStop: String?
        var nextStop: String?
        var isAtEnd = false
        /// The stop of this line closest to you.
        var nearStop: String?
        var nearMinutes: Int?
        var isPastNear = false
        var updatedAt: Date
        /// GPS-tracked, or estimated from the schedule (metro has no public GPS).
        var isGPS: Bool
    }

    var vehicleId: String
    var lineId: String
    var line: LiveLine
    var headsign: String
}
