import Foundation
import SwiftUI
import UIKit

/// User preferences (device-local).
enum SettingsKey {
    static let mapLight = "mapLight"
    static let showBikes = "layer.bikes"
    static let showTicketPoints = "layer.tickets"
    static let showBusStops = "layer.busStops"
    static let show3D = "layer.3d"
    static let showTrains = "layer.trains"
    static let liveActivityMode = "liveActivity.mode"
    static let units = "units"
}

enum LiveActivityMode: String, CaseIterable, Identifiable {
    /// Live in normal power, precomputed timeline in Low Power Mode.
    case automatic
    case live
    case timeline
    var id: String { rawValue }

    var title: String {
        switch self {
        case .automatic: String(localized: "Automatic")
        case .live: String(localized: "Live")
        case .timeline: String(localized: "Timeline")
        }
    }

    var usesLiveUpdates: Bool {
        switch self {
        case .live: true
        case .timeline: false
        case .automatic: !ProcessInfo.processInfo.isLowPowerModeEnabled
        }
    }
}

enum Haptics {
    static func tap() { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
    static func soft() { UIImpactFeedbackGenerator(style: .soft).impactOccurred(intensity: 0.7) }
    static func rigid() { UIImpactFeedbackGenerator(style: .rigid).impactOccurred(intensity: 0.8) }
    static func select() { UISelectionFeedbackGenerator().selectionChanged() }
    static func success() { UINotificationFeedbackGenerator().notificationOccurred(.success) }
    static func warning() { UINotificationFeedbackGenerator().notificationOccurred(.warning) }
}

extension Locale {
    /// True when the interface is running in Greek.
    static var prefersGreek: Bool {
        (Locale.preferredLanguages.first ?? "en").hasPrefix("el")
    }
}

/// Short relative/clock time for departures: "2 min", "now", or "14:05".
enum DepartureFormat {
    static func minutes(until date: Date, now: Date = .now) -> String {
        let m = Int((date.timeIntervalSince(now) / 60).rounded(.down))
        if m <= 0 { return String(localized: "now") }
        if m < 60 { return String(localized: "\(m) min") }
        return date.formatted(date: .omitted, time: .shortened)
    }

    static func duration(_ seconds: Int) -> String {
        let m = max(1, Int((Double(seconds) / 60).rounded()))
        if m < 60 { return String(localized: "\(m) min") }
        return String(localized: "\(m / 60) h \(m % 60) min")
    }

    static func distance(_ meters: Double) -> String {
        Measurement(value: meters, unit: UnitLength.meters)
            .formatted(.measurement(
                width: .abbreviated, usage: .road,
                // Whole numbers for short walks (70 m, 230 ft); one decimal once it is km / mi.
                numberFormatStyle: .number.precision(.fractionLength(meters < 1000 ? 0...0 : 0...1))
            ))
    }
}
