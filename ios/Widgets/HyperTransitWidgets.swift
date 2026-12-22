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

private extension View {
    /// The header's two halves sit either side of the camera, on the shared margin.
    func islandHeader(_ edge: Edge.Set) -> some View {
        frame(height: LiveLayout.headerHeight)
            .offset(y: LiveHost.island.headerDrop)
            .padding(edge, LiveHost.island.margin)
    }

    /// A dark card in light mode too: the lines and the map are drawn for it.
    func lockScreenCard() -> some View {
        environment(\.colorScheme, .dark)
            .activityBackgroundTint(Color(red: 0.09, green: 0.09, blue: 0.11).opacity(0.82))
            .activitySystemActionForegroundColor(.white)
    }
}

// MARK: - Trip

struct TripLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: TripActivityAttributes.self) { ctx in
            VStack(spacing: 0) {
                HStack(spacing: 8) {
                    TripHeaderLeading(state: ctx.state)
                    Spacer(minLength: 8)
                    TripHeaderTrailing(state: ctx.state, isStale: ctx.isStale)
                }
                .frame(height: LiveLayout.headerHeight)
                .padding(.horizontal, LiveHost.lockScreen.margin)
                TripBody(state: ctx.state, destination: ctx.attributes.destination, host: .lockScreen)
            }
            .lockScreenCard()
        } dynamicIsland: { ctx in
            let s = ctx.state
            let tint = s.stage == .walk ? Color.liveBlue : (s.line?.stroke ?? .liveBlue)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    TripHeaderLeading(state: s).islandHeader(.leading)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    TripHeaderTrailing(state: s, isStale: ctx.isStale).islandHeader(.trailing)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    TripBody(state: s, destination: ctx.attributes.destination, host: .island)
                }
            } compactLeading: {
                TripGlyph(state: s).padding(.leading, 2)
            } compactTrailing: {
                TripValue(state: s, isStale: ctx.isStale)
                    .font(.system(size: 14, weight: .bold).monospacedDigit())
                    .foregroundStyle(.white)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .padding(.trailing, 2)
            } minimal: {
                TripGlyph(state: s, isMinimal: true)
            }
            .contentMargins(.all, 0, for: .expanded)
            .keylineTint(tint)
        }
    }
}

/// The small island: the next turn while walking, the line's badge otherwise.
private struct TripGlyph: View {
    let state: TripActivityAttributes.ContentState
    var isMinimal = false

    var body: some View {
        if state.stage == .arrived {
            Image(systemName: "flag.checkered").foregroundStyle(Color.liveGreen)
        } else if state.stage == .walk {
            Image(systemName: state.turns.first?.turn.symbol ?? "figure.walk")
                .font(.system(size: 15, weight: .heavy))
                .foregroundStyle(Color.liveBlue)
        } else if let line = state.line {
            if isMinimal {
                Text(line.label).font(.system(size: 12, weight: .heavy)).minimumScaleFactor(0.6).foregroundStyle(line.stroke)
            } else {
                LineChip(line: line, height: 22)
            }
        }
    }
}

// MARK: - Followed vehicle

struct VehicleLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: VehicleActivityAttributes.self) { ctx in
            VStack(spacing: 0) {
                HStack(spacing: 8) {
                    VehicleHeaderLeading(line: ctx.attributes.line, isGPS: ctx.state.isGPS && !ctx.isStale)
                    Spacer(minLength: 8)
                    VehicleHeaderTrailing(state: ctx.state, headsign: ctx.attributes.headsign)
                }
                .frame(height: LiveLayout.headerHeight)
                .padding(.horizontal, LiveHost.lockScreen.margin)
                VehicleBody(state: ctx.state, line: ctx.attributes.line, headsign: ctx.attributes.headsign, host: .lockScreen)
            }
            .lockScreenCard()
        } dynamicIsland: { ctx in
            let line = ctx.attributes.line, s = ctx.state
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    VehicleHeaderLeading(line: line, isGPS: s.isGPS && !ctx.isStale).islandHeader(.leading)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    VehicleHeaderTrailing(state: s, headsign: ctx.attributes.headsign).islandHeader(.trailing)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    VehicleBody(state: s, line: line, headsign: ctx.attributes.headsign, host: .island)
                }
            } compactLeading: {
                LineChip(line: line, height: 22).padding(.leading, 2)
            } compactTrailing: {
                Group {
                    if let m = s.metres {
                        Text(m.roadDistance)
                    } else {
                        Image(systemName: line.symbol).foregroundStyle(line.stroke)
                    }
                }
                .font(.system(size: 14, weight: .bold).monospacedDigit())
                .foregroundStyle(.white)
                .lineLimit(1)
                .padding(.trailing, 2)
            } minimal: {
                Text(line.label).font(.system(size: 12, weight: .heavy)).minimumScaleFactor(0.6).foregroundStyle(line.stroke)
            }
            .contentMargins(.all, 0, for: .expanded)
            .keylineTint(line.stroke)
        }
    }
}
