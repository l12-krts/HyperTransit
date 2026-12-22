import ActivityKit
import SwiftUI
import WidgetKit

@main
struct HyperTransitWidgetsBundle: WidgetBundle {
    var body: some Widget {
        TripLiveActivity()
        VehicleLiveActivity()
    }
}

// MARK: - Helpers

private extension Color {
    init(hexString: String?) {
        guard var s = hexString?.trimmingCharacters(in: .whitespaces) else { self = .blue; return }
        if s.hasPrefix("#") { s.removeFirst() }
        guard s.count == 6, let v = UInt32(s, radix: 16) else { self = .blue; return }
        self.init(red: Double((v >> 16) & 0xFF) / 255, green: Double((v >> 8) & 0xFF) / 255, blue: Double(v & 0xFF) / 255)
    }
}

private struct Badge: View {
    let label: String
    let color: Color
    let text: Color
    var body: some View {
        Text(label)
            .font(.caption.weight(.heavy))
            .foregroundStyle(text)
            .padding(.horizontal, 6)
            .frame(minWidth: 26, minHeight: 20)
            .background(color, in: .rect(cornerRadius: 6, style: .continuous))
    }
}

/// Solid = GPS, hollow = schedule estimate (same language as the app).
private struct KindDot: View {
    let gps: Bool
    let color: Color
    var body: some View {
        ZStack {
            if gps { Circle().fill(color) } else { Circle().strokeBorder(color, lineWidth: 1.5) }
        }
        .frame(width: 7, height: 7)
    }
}

private extension View {
    /// The expanded island clips its content along its own large corner radius; the Lock Screen
    /// card doesn't. These keep every row clear of the corners, on one shared left and right edge.
    func islandLeading() -> some View { padding(.leading, 10).padding(.top, 2) }
    func islandTrailing() -> some View { padding(.trailing, 10).padding(.top, 2) }
    func islandBottom() -> some View { padding(.horizontal, 10).padding(.bottom, 6) }
}

// MARK: - Trip

struct TripLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: TripActivityAttributes.self) { ctx in
            TripLockScreen(state: ctx.state, destination: ctx.attributes.destination)
                .activityBackgroundTint(nil)
                .activitySystemActionForegroundColor(.primary)
        } dynamicIsland: { ctx in
            let s = ctx.state
            let tint = Color(hexString: s.lineColorHex)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    HStack(spacing: 6) {
                        Image(systemName: s.symbol).foregroundStyle(tint)
                        if let l = s.lineLabel { Badge(label: l, color: tint, text: Color(hexString: s.lineTextHex ?? "#ffffff")) }
                    }
                    .islandLeading()
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Text(timerInterval: Date.now...max(s.nextEvent, .now), countsDown: true)
                        .font(.title3.monospacedDigit().weight(.semibold))
                        .multilineTextAlignment(.trailing)
                        .frame(maxWidth: 80)
                        .islandTrailing()
                }
                DynamicIslandExpandedRegion(.center) {
                    Text(s.title).font(.headline).lineLimit(1)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(spacing: 6) {
                        if let sub = s.subtitle { Text(sub).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
                        ProgressView(value: s.progress).tint(tint)
                        HStack {
                            Text(ctx.attributes.destination).lineLimit(1)
                            Spacer()
                            Text(s.arrival, style: .time)
                        }
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                    }
                    .islandBottom()
                }
            } compactLeading: {
                HStack(spacing: 4) {
                    Image(systemName: s.symbol)
                    if let l = s.lineLabel { Text(l).font(.caption.weight(.heavy)) }
                }
                .foregroundStyle(tint)
            } compactTrailing: {
                Text(timerInterval: Date.now...max(s.nextEvent, .now), countsDown: true)
                    .monospacedDigit()
                    .frame(maxWidth: 46)
            } minimal: {
                Image(systemName: s.symbol).foregroundStyle(tint)
            }
            .keylineTint(tint)
        }
    }
}

private struct TripLockScreen: View {
    let state: TripActivityAttributes.ContentState
    let destination: String

    var body: some View {
        let tint = Color(hexString: state.lineColorHex)
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                Image(systemName: state.symbol)
                    .font(.title2)
                    .foregroundStyle(tint)
                    .frame(width: 32)
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        if let l = state.lineLabel { Badge(label: l, color: tint, text: Color(hexString: state.lineTextHex ?? "#ffffff")) }
                        Text(state.title).font(.headline).lineLimit(1)
                    }
                    if let sub = state.subtitle {
                        Text(sub).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                    }
                }
                Spacer()
                Text(timerInterval: Date.now...max(state.nextEvent, .now), countsDown: true)
                    .font(.title2.monospacedDigit().weight(.bold))
                    .multilineTextAlignment(.trailing)
                    .frame(maxWidth: 90)
            }
            ProgressView(value: state.progress).tint(tint)
            HStack {
                Label(destination, systemImage: "flag.checkered").lineLimit(1)
                Spacer()
                if !state.isLive { Image(systemName: "clock").accessibilityLabel(Text("Timetable")) }
                Text(state.arrival, style: .time)
            }
            .font(.caption)
            .foregroundStyle(.secondary)
        }
        .padding(16)
    }
}

// MARK: - Pinned vehicle

struct VehicleLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: VehicleActivityAttributes.self) { ctx in
            VehicleLockScreen(attrs: ctx.attributes, state: ctx.state)
                .activityBackgroundTint(nil)
        } dynamicIsland: { ctx in
            let a = ctx.attributes, s = ctx.state
            let tint = Color(hexString: a.colorHex)
            let text = Color(hexString: a.textHex)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    HStack(spacing: 6) {
                        Image(systemName: a.symbol).foregroundStyle(tint)
                        Badge(label: a.lineLabel, color: tint, text: text)
                    }
                    .islandLeading()
                }
                DynamicIslandExpandedRegion(.trailing) {
                    Group {
                        if let eta = s.eta {
                            Text(timerInterval: Date.now...max(eta, .now), countsDown: true)
                                .font(.title3.monospacedDigit().weight(.semibold))
                                .multilineTextAlignment(.trailing)
                                .frame(maxWidth: 80)
                        } else if let d = s.distanceMeters {
                            Text(Measurement(value: d, unit: UnitLength.meters).formatted(.measurement(width: .abbreviated, usage: .road)))
                                .font(.headline.monospacedDigit())
                        }
                    }
                    .islandTrailing()
                }
                DynamicIslandExpandedRegion(.center) {
                    Text(a.headsign).font(.headline).lineLimit(1)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    HStack(spacing: 6) {
                        KindDot(gps: s.isGPS, color: tint)
                        Text(s.isGPS ? "Live GPS" : "Scheduled")
                        if let n = s.nextStop { Text("· \(n)").lineLimit(1) }
                        Spacer()
                        Text(s.updatedAt, style: .relative)
                    }
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .islandBottom()
                }
            } compactLeading: {
                HStack(spacing: 3) {
                    Image(systemName: a.symbol)
                    Text(a.lineLabel).font(.caption.weight(.heavy))
                }
                .foregroundStyle(tint)
            } compactTrailing: {
                if let eta = s.eta {
                    Text(timerInterval: Date.now...max(eta, .now), countsDown: true).monospacedDigit().frame(maxWidth: 46)
                } else {
                    KindDot(gps: s.isGPS, color: tint)
                }
            } minimal: {
                Text(a.lineLabel).font(.caption2.weight(.heavy)).foregroundStyle(tint)
            }
            .keylineTint(tint)
        }
    }
}

private struct VehicleLockScreen: View {
    let attrs: VehicleActivityAttributes
    let state: VehicleActivityAttributes.ContentState

    var body: some View {
        let tint = Color(hexString: attrs.colorHex)
        HStack(spacing: 12) {
            Badge(label: attrs.lineLabel, color: tint, text: Color(hexString: attrs.textHex))
            VStack(alignment: .leading, spacing: 3) {
                Text(attrs.headsign).font(.headline).lineLimit(1)
                HStack(spacing: 5) {
                    KindDot(gps: state.isGPS, color: tint)
                    Text(state.isGPS ? "Live GPS" : "Scheduled")
                    if let n = state.nextStop { Text("· \(n)").lineLimit(1) }
                    if let d = state.delaySec, abs(d) >= 60 {
                        Text(d > 0 ? "+\(d / 60) min" : "\(d / 60) min").foregroundStyle(d > 0 ? .orange : .green)
                    }
                }
                .font(.caption)
                .foregroundStyle(.secondary)
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 2) {
                if let eta = state.eta {
                    Text(timerInterval: Date.now...max(eta, .now), countsDown: true)
                        .font(.title3.monospacedDigit().weight(.bold))
                        .frame(maxWidth: 80)
                } else if let d = state.distanceMeters {
                    Text(Measurement(value: d, unit: UnitLength.meters).formatted(.measurement(width: .abbreviated, usage: .road)))
                        .font(.headline.monospacedDigit())
                }
                Text(state.updatedAt, style: .relative).font(.caption2).foregroundStyle(.secondary)
            }
        }
        .padding(16)
    }
}
