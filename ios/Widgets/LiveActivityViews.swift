import SwiftUI
import WidgetKit

// The "line map" design, one set of views for the Lock Screen and the expanded island.
// Everything sits on one margin; the walking map follows the corner around it.

enum LiveLayout {
    static let headerHeight: CGFloat = 48
    static let tileInset: CGFloat = 13
}

/// What differs between the two places.
struct LiveHost {
    /// Painted around markers so they lift off the line.
    var ground: Color
    /// The card's own corner, which the map tile follows.
    var corner: CGFloat
    /// Text margin.
    var margin: CGFloat
    var bodyHeight: CGFloat
    /// Room under the last line of text.
    var bottom: CGFloat
    /// Pushes the header down, clear of the edge.
    var headerDrop: CGFloat
    /// Stop names: how far they lean and how long they may get.
    var tilt: Double
    var nameLength: CGFloat
    var tileHeight: CGFloat
    /// The island is lower: its facts go on one line each.
    var isCompact: Bool

    /// iOS cuts off whatever comes within 13 pt of the island's edge, corners included, and puts
    /// 8 pt between header and body. The whole island may be 160 pt high.
    static let island = LiveHost(
        ground: .black, corner: 44, margin: 28, bodyHeight: 104, bottom: 17, headerDrop: 11,
        tilt: 32, nameLength: 72, tileHeight: 91, isCompact: true
    )
    static let lockScreen = LiveHost(
        ground: Color(white: 0.11), corner: 26, margin: 24, bodyHeight: 112, bottom: 9, headerDrop: 0,
        tilt: 38, nameLength: 78, tileHeight: WalkMap.height, isCompact: false
    )
}

extension Color {
    static let liveBlue = Color(red: 0.31, green: 0.64, blue: 1)
    static let liveGreen = Color(red: 0.44, green: 0.88, blue: 0.54)
}

extension LiveLine {
    private static func rgb(_ hex: String) -> (r: Double, g: Double, b: Double) {
        var s = hex.trimmingCharacters(in: .whitespaces)
        if s.hasPrefix("#") { s.removeFirst() }
        guard s.count == 6, let v = UInt32(s, radix: 16) else { return (0.42, 0.45, 0.5) }
        return (Double((v >> 16) & 0xFF) / 255, Double((v >> 8) & 0xFF) / 255, Double(v & 0xFF) / 255)
    }

    var color: Color {
        let c = Self.rgb(colorHex)
        return Color(red: c.r, green: c.g, blue: c.b)
    }

    var text: Color {
        let c = Self.rgb(textHex)
        return Color(red: c.r, green: c.g, blue: c.b)
    }

    /// The line's colour, lightened until it reads on black (metro blue, bus blue).
    var stroke: Color {
        let c = Self.rgb(colorHex)
        let light = 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b
        let mix = max(0, min(0.55, (0.5 - light) * 1.9))
        return Color(red: c.r + (1 - c.r) * mix, green: c.g + (1 - c.g) * mix, blue: c.b + (1 - c.b) * mix)
    }
}

extension Double {
    /// Metres as a road distance in the reader's units.
    var roadDistance: String {
        Measurement(value: self, unit: UnitLength.meters).formatted(.measurement(width: .abbreviated, usage: .road))
    }
}

extension Maneuver.Turn {
    var symbol: String {
        switch self {
        case .left: "arrow.turn.up.left"
        case .right: "arrow.turn.up.right"
        case .slightLeft: "arrow.up.left"
        case .slightRight: "arrow.up.right"
        case .uTurn: "arrow.uturn.down"
        case .arrive: "mappin.circle.fill"
        }
    }
}

extension Maneuver.Turn {
    /// For streets without a name.
    var words: Text {
        switch self {
        case .left, .slightLeft: Text("Turn left")
        case .right, .slightRight: Text("Turn right")
        case .uTurn: Text("Turn around")
        case .arrive: Text("Your stop")
        }
    }
}

// MARK: - Small parts

struct LineChip: View {
    let line: LiveLine
    var height: CGFloat = 24

    var body: some View {
        Text(line.label)
            .font(.system(size: height * 0.62, weight: .heavy))
            .lineLimit(1)
            .foregroundStyle(line.text)
            .padding(.horizontal, height * 0.3)
            .frame(minWidth: height * 1.3)
            .frame(height: height)
            .background(line.color, in: .rect(cornerRadius: height * 0.32, style: .continuous))
            .fixedSize()
    }
}

private struct LiveTag: View {
    let isLive: Bool

    var body: some View {
        HStack(spacing: 5) {
            if isLive {
                Circle().fill(Color.liveGreen).frame(width: 7, height: 7)
                Text("Live")
            } else {
                Circle().strokeBorder(.white.opacity(0.6), lineWidth: 1.5).frame(width: 7, height: 7)
                Text("Timetable")
            }
        }
        .font(.system(size: 13, weight: .medium))
        .foregroundStyle(.white.opacity(0.7))
        .lineLimit(1)
    }
}

/// The key number, always top right: a small caption over a heavy value.
private struct KeyNumber<Value: View>: View {
    let caption: Text
    @ViewBuilder let value: Value

    var body: some View {
        VStack(alignment: .trailing, spacing: 0) {
            caption
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(.white.opacity(0.7))
            value
                .font(.system(size: 20, weight: .heavy).monospacedDigit())
                .foregroundStyle(.white)
        }
        .lineLimit(1)
        .minimumScaleFactor(0.8)
    }
}

/// The vehicle: a white disc with its icon; hollow when the spot is only estimated.
private struct VehicleMark: View {
    let line: LiveLine
    let isLive: Bool
    let ground: Color
    var size: CGFloat = 24

    var body: some View {
        Image(systemName: line.symbol)
            .font(.system(size: size * 0.5, weight: .bold))
            .foregroundStyle(isLive ? line.color : line.stroke)
            .frame(width: size, height: size)
            .background(isLive ? Color.white : ground, in: .circle)
            .overlay { if !isLive { Circle().strokeBorder(line.stroke, lineWidth: 2) } }
            .padding(3)
            .background(ground, in: .circle)
    }
}

private extension View {
    /// Centers a view on a point of a top-leading ZStack.
    func centered(x: CGFloat, y: CGFloat) -> some View { position(x: x, y: y) }
}

// MARK: - Trip

struct TripHeaderLeading: View {
    let state: TripActivityAttributes.ContentState

    var body: some View {
        HStack(spacing: 8) {
            switch state.stage {
            case .walk:
                Image(systemName: state.byBike ? "bicycle" : "figure.walk")
                    .font(.system(size: 14, weight: .bold))
                    .foregroundStyle(.black)
                    .frame(width: 24, height: 24)
                    .background(Color.liveBlue, in: .rect(cornerRadius: 8, style: .continuous))
                Text("\(state.minutes) min")
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(.white)
            case .wait, .ride:
                if let line = state.line { LineChip(line: line) }
                LiveTag(isLive: state.isLive)
            case .arrived:
                Image(systemName: "flag.checkered")
                    .font(.system(size: 15, weight: .bold))
                    .foregroundStyle(Color.liveGreen)
                    .frame(height: 24)
            }
        }
        .lineLimit(1)
    }
}

struct TripHeaderTrailing: View {
    let state: TripActivityAttributes.ContentState
    let isStale: Bool

    /// "Arrives in: now" reads wrong.
    private var isNow: Bool {
        guard state.isUpdating, !isStale else { return false }
        return state.stage == .ride && state.stops != nil ? state.stops == 0 : state.minutes == 0
    }

    var body: some View {
        switch state.stage {
        case .walk:
            if let line = state.line {
                KeyNumber(caption: Text("\(line.label) leaves at")) { Text(state.event, style: .time) }
            } else {
                KeyNumber(caption: Text("You arrive")) { Text(state.arrival, style: .time) }
            }
        case .wait:
            KeyNumber(caption: isNow ? Text("Arriving") : Text("Arrives in")) { TripValue(state: state, isStale: isStale) }
        case .ride:
            KeyNumber(caption: isNow ? Text("Get off") : Text("Get off in")) { TripValue(state: state, isStale: isStale) }
        case .arrived:
            EmptyView()
        }
    }
}

/// "4 min", "5 stops", "Now"; a running timer when nobody is left to update those.
struct TripValue: View {
    let state: TripActivityAttributes.ContentState
    let isStale: Bool

    var body: some View {
        if state.stage == .walk, let turn = state.turns.first {
            Text(turn.metres.roadDistance)
        } else if state.stage == .arrived {
            Text("Arrived")
        } else if isStale || !state.isUpdating {
            Text(timerInterval: Date.now...max(state.event, Date.now), countsDown: true)
                .multilineTextAlignment(.trailing)
                .frame(maxWidth: 74)
        } else if state.stage == .ride, let stops = state.stops {
            if stops > 0 { Text("\(stops) stops") } else { Text("Now") }
        } else if state.minutes > 0 {
            Text("\(state.minutes) min")
        } else {
            Text("Now")
        }
    }
}

struct TripBody: View {
    let state: TripActivityAttributes.ContentState
    let destination: String
    let host: LiveHost

    var body: some View {
        Group {
            switch state.stage {
            case .walk: WalkBody(state: state, host: host)
            case .wait, .ride: StripBody(state: state, host: host)
            case .arrived:
                VStack(alignment: .leading, spacing: 4) {
                    Text("You have arrived").font(.system(size: 24, weight: .heavy)).foregroundStyle(.white)
                    Text(destination).font(.system(size: 15, weight: .semibold)).foregroundStyle(.white.opacity(0.7))
                }
                .lineLimit(1)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                .padding(.horizontal, host.margin)
            }
        }
        .frame(height: host.bodyHeight)
    }
}

private struct WalkBody: View {
    let state: TripActivityAttributes.ContentState
    let host: LiveHost

    var body: some View {
        HStack(alignment: .center, spacing: 16) {
            if let map = state.map { WalkTile(map: map, corner: host.corner, height: host.tileHeight) }
            if let turn = state.turns.first {
                VStack(alignment: .leading, spacing: 5) {
                    HStack(spacing: 8) {
                        Image(systemName: turn.turn.symbol).font(.system(size: 25, weight: .heavy))
                        Text(turn.metres.roadDistance).font(.system(size: 29, weight: .heavy).monospacedDigit())
                    }
                    .foregroundStyle(.white)
                    (turn.street.isEmpty ? turn.turn.words : Text(turn.street))
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(.white)
                    after
                }
                .lineLimit(1)
                .minimumScaleFactor(0.75)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .padding(.leading, LiveLayout.tileInset)
        .padding(.trailing, host.margin)
        .padding(.bottom, LiveLayout.tileInset)
        .frame(maxHeight: .infinity, alignment: .bottom)
    }

    @ViewBuilder private var after: some View {
        let next = state.turns.dropFirst()
        HStack(spacing: 14) {
            if next.isEmpty {
                Text("Almost there")
            } else {
                ForEach(Array(next.enumerated()), id: \.offset) { _, t in
                    HStack(spacing: 4) {
                        Image(systemName: t.turn.symbol)
                        Text(t.metres.roadDistance)
                    }
                }
            }
        }
        .font(.system(size: 13, weight: .semibold))
        .foregroundStyle(.white.opacity(0.7))
    }
}

/// Lines from the app, drawn at their own scale.
private struct PackedShape: Shape {
    let lines: [[FlatPoint]]
    var fit: (FlatPoint) -> CGPoint = { CGPoint(x: $0.x, y: $0.y) }

    func path(in rect: CGRect) -> Path {
        var path = Path()
        for line in lines { path.addLines(line.map(fit)) }
        return path
    }
}

private struct WalkTile: View {
    let map: WalkMap
    let corner: CGFloat
    let height: CGFloat

    var body: some View {
        let streets = map.streets.lines
        let outer = max(10, corner - LiveLayout.tileInset)
        ZStack(alignment: .topLeading) {
            Color(red: 0.15, green: 0.165, blue: 0.21)
            ForEach(1...3, id: \.self) { w in
                PackedShape(lines: streets.filter { $0.width == w }.map(\.points))
                    .stroke(Color(white: 1, opacity: 0.12 + 0.05 * Double(w)), style: round([3, 5.5, 8][w - 1]))
            }
            PackedShape(lines: map.behind.lines.map(\.points)).stroke(Color(white: 0.62), style: round(5))
            PackedShape(lines: map.ahead.lines.map(\.points)).stroke(Color.liveBlue, style: round(5.5))
            if let t = map.turn {
                Circle().fill(.white).frame(width: 9, height: 9).centered(x: t.x, y: t.y)
            }
            Image(systemName: "location.north.fill")
                .font(.system(size: 17, weight: .black))
                .foregroundStyle(Color(red: 0.05, green: 0.36, blue: 0.86))
                .background { Image(systemName: "location.north.fill").font(.system(size: 24, weight: .black)).foregroundStyle(.white) }
                .centered(x: WalkMap.you.x, y: WalkMap.you.y)
        }
        .frame(width: WalkMap.width, height: WalkMap.height)
        .frame(height: height, alignment: .top)
        .clipShape(.rect(topLeadingRadius: 16, bottomLeadingRadius: outer, bottomTrailingRadius: 16, topTrailingRadius: 16, style: .continuous))
        .accessibilityHidden(true)
    }

    private func round(_ width: CGFloat) -> StrokeStyle { StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round) }
}

private struct StripBody: View {
    let state: TripActivityAttributes.ContentState
    let host: LiveHost

    var body: some View {
        VStack(spacing: 0) {
            if let line = state.line, let strip = state.strip, strip.names.count > 1 {
                StopStripView(strip: strip, line: line, isLive: state.isLive, host: host)
            } else {
                Text(state.place ?? "")
                    .font(.system(size: 22, weight: .heavy))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                    .padding(.horizontal, host.margin)
            }
            footer
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(.white.opacity(0.7))
                .lineLimit(1)
                .padding(.horizontal, host.margin + 4)
                .padding(.bottom, host.bottom)
        }
    }

    private var footer: some View {
        HStack(spacing: 5) {
            if state.stage == .ride {
                Text("Next")
                Text(state.place ?? "").fontWeight(.bold).foregroundStyle(.white)
                Spacer(minLength: 8)
                Text("Off at").layoutPriority(1)
                Text(state.event, style: .time).fontWeight(.bold).foregroundStyle(.white).layoutPriority(1)
            } else {
                if let n = state.stops {
                    if n > 0 { Text("\(n) stops away") } else { Text("At your stop") }
                }
                Spacer(minLength: 8)
                Text("You arrive")
                Text(state.arrival, style: .time).fontWeight(.bold).foregroundStyle(.white)
            }
        }
    }
}

/// Every stop as a dot with its name rising at an angle, like the map above a metro door.
private struct StopStripView: View {
    let strip: StopStrip
    let line: LiveLine
    let isLive: Bool
    let host: LiveHost

    var body: some View {
        GeometryReader { g in
            let y = g.size.height - 13
            let x0: CGFloat = 34
            let gap = (g.size.width - 85 - x0) / CGFloat(max(1, strip.names.count - 1))
            let reached = strip.position ?? -1
            ZStack(alignment: .topLeading) {
                bar(from: x0, to: x0 + gap * CGFloat(strip.names.count - 1), y: y).opacity(0.3)
                if let p = strip.position { bar(from: x0, to: x0 + gap * p, y: y) }
                ForEach(Array(strip.names.enumerated()), id: \.offset) { i, name in
                    let x = x0 + gap * CGFloat(i)
                    let isLast = i == strip.names.count - 1
                    if isLast {
                        Circle().strokeBorder(.white, lineWidth: 4).background(host.ground, in: .circle)
                            .frame(width: 21, height: 21).centered(x: x, y: y)
                    } else {
                        Circle().fill(.white).frame(width: 4.4, height: 4.4).centered(x: x, y: y)
                    }
                    if let name { label(name, index: i, isLast: isLast, reached: reached).offset(x: x + 1, y: y - 24) }
                }
                if let p = strip.position {
                    VehicleMark(line: line, isLive: isLive, ground: host.ground).centered(x: x0 + gap * p, y: y)
                }
            }
        }
        .accessibilityHidden(true)
    }

    private func bar(from: CGFloat, to: CGFloat, y: CGFloat) -> some View {
        Capsule().fill(line.stroke).frame(width: max(9, to - from + 9), height: 9).offset(x: from - 4.5, y: y - 4.5)
    }

    private func label(_ name: String, index: Int, isLast: Bool, reached: Double) -> some View {
        let isPassed = !isLast && Double(index) <= reached + 0.02
        let isNext = Double(index) > reached + 0.02 && Double(index) <= reached + 1.02
        let strong = isLast || (isNext && reached >= 0)
        let size: CGFloat = host.isCompact && strip.names.count > 11 ? 10 : 11
        return Text(name)
            .font(.system(size: strong ? size + 1 : size, weight: strong ? .heavy : .semibold))
            .foregroundStyle(isPassed ? line.stroke : .white)
            .opacity(isPassed ? 0.85 : (strong ? 1 : 0.8))
            .lineLimit(1)
            .minimumScaleFactor(0.72)
            .frame(width: host.nameLength, height: 14, alignment: .leading)
            .rotationEffect(.degrees(-host.tilt), anchor: .leading)
    }
}

// MARK: - Followed vehicle

struct VehicleHeaderLeading: View {
    let line: LiveLine
    let isGPS: Bool

    var body: some View {
        HStack(spacing: 8) {
            LineChip(line: line)
            LiveTag(isLive: isGPS)
        }
    }
}

struct VehicleHeaderTrailing: View {
    let state: VehicleActivityAttributes.ContentState
    let headsign: String

    var body: some View {
        if let m = state.metres {
            KeyNumber(caption: Text("From you")) { Text(m.roadDistance) }
        } else {
            Text(headsign).font(.system(size: 14, weight: .bold)).foregroundStyle(.white).lineLimit(1)
        }
    }
}

struct VehicleBody: View {
    let state: VehicleActivityAttributes.ContentState
    let line: LiveLine
    let headsign: String
    let host: LiveHost

    var body: some View {
        let points = state.route.lines.first?.points ?? []
        let high = points.map(\.y).max() ?? 0, wide = points.map(\.x).max() ?? 0
        Group {
            if points.count < 2 {
                Text(headsign)
                    .font(.system(size: 20, weight: .heavy))
                    .foregroundStyle(.white)
                    .lineLimit(2)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                    .padding(.horizontal, host.margin)
            } else if high > wide * 0.55 {
                // A north-south route would shrink to nothing across the top: stand it on the right.
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: host.isCompact ? 8 : 5) { facts(inline: host.isCompact) }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    RouteMap(points: points, state: state, line: line, ground: host.ground).frame(width: 124)
                }
                .padding(.leading, host.margin + 4)
                .padding(.trailing, host.margin)
                .padding(.top, host.isCompact ? 0 : 4)
                .padding(.bottom, host.isCompact ? 15 : 14)
            } else {
                VStack(spacing: host.isCompact ? 2 : 4) {
                    RouteMap(points: points, state: state, line: line, ground: host.ground)
                        .padding(.horizontal, host.margin + 10)
                    HStack(alignment: .top, spacing: 8) { facts(inline: false) }
                        .padding(.horizontal, host.margin + 4)
                }
                .padding(.top, host.isCompact ? 0 : 8)
                .padding(.bottom, host.isCompact ? host.bottom : 12)
            }
        }
        .frame(height: host.bodyHeight)
    }

    @ViewBuilder private func facts(inline: Bool) -> some View {
        fact(Text("Last stop"), state.lastStop, line.stroke, inline)
        if state.isAtEnd {
            fact(Text("Next stop"), String(localized: "End of line"), .white, inline)
        } else {
            fact(Text("Next stop"), state.nextStop, .white, inline)
        }
        if let near = state.nearStop { fact(nearCaption, near, .liveBlue, inline) }
    }

    private var nearCaption: Text {
        if state.isPastNear { return Text("Near you, passed") }
        if let m = state.nearMinutes { return Text("Near you, \(m) min") }
        return Text("Near you")
    }

    private func fact(_ caption: Text, _ value: String?, _ dot: Color, _ inline: Bool) -> some View {
        let layout = inline ? AnyLayout(HStackLayout(spacing: 6)) : AnyLayout(VStackLayout(alignment: .leading, spacing: 1))
        return layout {
            HStack(spacing: 5) {
                Circle().fill(dot).frame(width: 6, height: 6)
                caption.font(.system(size: 12, weight: .medium)).foregroundStyle(.white.opacity(0.7))
            }
            Text(value ?? "–").font(.system(size: 14, weight: .bold)).foregroundStyle(.white)
        }
        .lineLimit(1)
        .minimumScaleFactor(0.75)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}

/// The whole route, where the vehicle is on it, and you.
private struct RouteMap: View {
    let points: [FlatPoint]
    let state: VehicleActivityAttributes.ContentState
    let line: LiveLine
    let ground: Color

    var body: some View {
        GeometryReader { g in
            let fit = Self.fit(points + (nearby.map { [$0] } ?? []), into: g.size)
            let shape = PackedShape(lines: [points], fit: fit)
            let whole = shape.path(in: .zero)
            let progress = state.progress ?? 0
            let style = StrokeStyle(lineWidth: 5, lineCap: .round, lineJoin: .round)
            ZStack(alignment: .topLeading) {
                shape.stroke(line.stroke.opacity(0.35), style: style)
                if progress > 0.002 { whole.trimmedPath(from: 0, to: progress).stroke(line.stroke, style: style) }
                if let you = nearby.map(fit) {
                    Circle().fill(Color.liveBlue).frame(width: 9, height: 9)
                        .padding(2).background(.white, in: .circle)
                        .padding(3).background(Color.liveBlue.opacity(0.35), in: .circle)
                        .centered(x: you.x, y: you.y)
                }
                if state.progress != nil {
                    let end = whole.trimmedPath(from: 0, to: max(0.002, progress)).currentPoint ?? fit(points[0])
                    VehicleMark(line: line, isLive: state.isGPS, ground: ground, size: 20).centered(x: end.x, y: end.y)
                }
            }
        }
        .accessibilityHidden(true)
    }

    /// You, unless you are so far off that the route would shrink to fit you in.
    private var nearby: FlatPoint? {
        guard let you = state.you else { return nil }
        let w = points.map(\.x).max() ?? 0, h = points.map(\.y).max() ?? 0
        let room = 250.0
        return you.x > -room && you.y > -room && you.x < w + room && you.y < h + room ? you : nil
    }

    private static func fit(_ p: [FlatPoint], into size: CGSize) -> (FlatPoint) -> CGPoint {
        let xs = p.map(\.x), ys = p.map(\.y)
        let x0 = xs.min() ?? 0, x1 = xs.max() ?? 1, y0 = ys.min() ?? 0, y1 = ys.max() ?? 1
        let inset = 6.0
        let scale = min((size.width - inset * 2) / max(1, x1 - x0), (size.height - inset * 2) / max(1, y1 - y0))
        let dx = (size.width - (x1 - x0) * scale) / 2, dy = (size.height - (y1 - y0) * scale) / 2
        return { CGPoint(x: dx + ($0.x - x0) * scale, y: dy + ($0.y - y0) * scale) }
    }
}
