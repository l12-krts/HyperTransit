import Foundation

// Geometry behind the Live Activities, free of Apple-only frameworks so CI can test it on Linux
// (ios/LogicTests). The app works out what to draw; the widget only draws it.

/// A point in metres on a local flat map (x east, y north), or in drawing units once projected.
struct FlatPoint: Codable, Hashable, Sendable {
    var x: Double
    var y: Double

    func distance(to p: FlatPoint) -> Double { ((x - p.x) * (x - p.x) + (y - p.y) * (y - p.y)).squareRoot() }
}

/// Turns latitude and longitude into metres around an origin. City scale only.
struct FlatMap: Sendable {
    let lat: Double
    let lon: Double
    private let kx: Double
    private static let ky = 111_320.0

    init(lat: Double, lon: Double) {
        self.lat = lat
        self.lon = lon
        kx = Self.ky * cos(lat * .pi / 180)
    }

    func point(lat: Double, lon: Double) -> FlatPoint {
        FlatPoint(x: (lon - self.lon) * kx, y: (lat - self.lat) * Self.ky)
    }
}

/// A line you can measure along.
struct FlatPath: Sendable {
    let points: [FlatPoint]
    /// Metres from the start to each point.
    let along: [Double]
    var length: Double { along.last ?? 0 }

    init(_ raw: [FlatPoint]) {
        var pts: [FlatPoint] = []
        var acc: [Double] = []
        for p in raw where pts.last.map({ $0.distance(to: p) > 0.01 }) ?? true {
            acc.append(pts.isEmpty ? 0 : acc[acc.count - 1] + pts[pts.count - 1].distance(to: p))
            pts.append(p)
        }
        points = pts
        along = acc
    }

    func point(at metres: Double) -> FlatPoint {
        guard let first = points.first, points.count > 1 else { return points.first ?? FlatPoint(x: 0, y: 0) }
        if metres <= 0 { return first }
        if metres >= length { return points[points.count - 1] }
        let i = segment(at: metres)
        let a = points[i], b = points[i + 1]
        let t = (metres - along[i]) / (along[i + 1] - along[i])
        return FlatPoint(x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t)
    }

    /// The segment that holds a distance strictly inside the line.
    private func segment(at metres: Double) -> Int {
        var lo = 0, hi = along.count - 1
        while hi - lo > 1 {
            let mid = (lo + hi) / 2
            if along[mid] <= metres { lo = mid } else { hi = mid }
        }
        return lo
    }

    /// The nearest spot on the line. Routes that come back along the same street pass a point
    /// twice: `hint` (the last known distance along) then settles which pass it is.
    func project(_ p: FlatPoint, from start: Double = 0, hint: Double? = nil) -> (at: Double, off: Double)? {
        guard points.count > 1 else { return nil }
        var best: (at: Double, off: Double)?
        var bestCost = Double.infinity
        for i in 0..<(points.count - 1) where along[i + 1] >= start {
            let a = points[i], b = points[i + 1]
            let dx = b.x - a.x, dy = b.y - a.y
            let seg = along[i + 1] - along[i]
            var t = ((p.x - a.x) * dx + (p.y - a.y) * dy) / (seg * seg)
            t = min(1, max(0, t))
            if along[i] + t * seg < start { t = min(1, max(0, (start - along[i]) / seg)) }
            let q = FlatPoint(x: a.x + dx * t, y: a.y + dy * t)
            let at = along[i] + t * seg
            let off = q.distance(to: p)
            let cost = off + (hint.map { min(80, abs(at - $0) * 0.05) } ?? 0)
            if cost < bestCost { (best, bestCost) = ((at, off), cost) }
        }
        return best
    }

    /// Where stops sit along the line, never going backwards.
    func offsets(of stops: [FlatPoint]) -> [Double] {
        var last = 0.0
        return stops.enumerated().map { i, s in
            if i == 0 { last = 0 }
            let hit = project(s, from: last, hint: last)
            last = max(last, hit?.at ?? last)
            return last
        }
    }

    func slice(_ from: Double, _ to: Double) -> [FlatPoint] {
        guard to > from, points.count > 1 else { return [] }
        let inner = zip(points, along).filter { $0.1 > from && $0.1 < to }.map(\.0)
        return [point(at: from)] + inner + [point(at: to)]
    }

    /// Drops points that stray less than `tolerance` from the line (Douglas-Peucker).
    static func simplify(_ p: [FlatPoint], tolerance: Double) -> [FlatPoint] {
        guard p.count > 2 else { return p }
        var keep = [Bool](repeating: false, count: p.count)
        keep[0] = true
        keep[p.count - 1] = true
        var todo = [(0, p.count - 1)]
        while let (a, b) = todo.popLast() {
            let dx = p[b].x - p[a].x, dy = p[b].y - p[a].y
            let len2 = dx * dx + dy * dy
            var worst = tolerance, index = -1
            for i in (a + 1)..<max(b, a + 1) {
                var t = 0.0
                if len2 > 0 { t = min(1, max(0, ((p[i].x - p[a].x) * dx + (p[i].y - p[a].y) * dy) / len2)) }
                let off = p[i].distance(to: FlatPoint(x: p[a].x + dx * t, y: p[a].y + dy * t))
                if off > worst { (worst, index) = (off, i) }
            }
            if index > 0 {
                keep[index] = true
                todo.append((a, index))
                todo.append((index, b))
            }
        }
        return zip(p, keep).filter(\.1).map(\.0)
    }
}

// MARK: - Drawings sent to the widget

/// Lines packed into 4 bytes a point: an activity's data may not pass 4 KB in total.
struct PackedLines: Codable, Hashable, Sendable {
    /// Per line: width class, point count, then x and y as 16-bit tenths of a unit.
    private(set) var data = Data()

    var byteCount: Int { data.count }

    init() {}
    init(_ line: [FlatPoint]) { add(line) }

    mutating func add(_ line: [FlatPoint], width: Int = 1) {
        guard line.count > 1 else { return }
        for part in stride(from: 0, to: line.count - 1, by: 199) {
            let pts = line[part..<min(part + 200, line.count)]
            data.append(UInt8(clamping: width))
            data.append(UInt8(pts.count))
            for p in pts { append(p.x); append(p.y) }
        }
    }

    private mutating func append(_ v: Double) {
        let n = UInt16(bitPattern: Int16(max(-32_000, min(32_000, (v * 10).rounded()))))
        data.append(UInt8(n & 0xFF))
        data.append(UInt8(n >> 8))
    }

    var lines: [(width: Int, points: [FlatPoint])] {
        let b = [UInt8](data)
        var out: [(width: Int, points: [FlatPoint])] = []
        var i = 0
        while i + 2 <= b.count {
            let width = Int(b[i]), n = Int(b[i + 1])
            i += 2
            guard i + n * 4 <= b.count else { break }
            var pts: [FlatPoint] = []
            for k in 0..<n {
                let x = Int16(bitPattern: UInt16(b[i + k * 4]) | UInt16(b[i + k * 4 + 1]) << 8)
                let y = Int16(bitPattern: UInt16(b[i + k * 4 + 2]) | UInt16(b[i + k * 4 + 3]) << 8)
                pts.append(FlatPoint(x: Double(x) / 10, y: Double(y) / 10))
            }
            out.append((width, pts))
            i += n * 4
        }
        return out
    }
}

/// The walking map: heading up, you a little below the middle, already cut to the tile.
struct WalkMap: Codable, Hashable, Sendable {
    static let width = 150.0, height = 96.0
    /// Where you stand on the tile.
    static let you = FlatPoint(x: width / 2, y: height * 0.68)
    private static let pointsPerMetre = 0.68

    var streets = PackedLines()
    var ahead = PackedLines()
    var behind = PackedLines()
    var turn: FlatPoint?

    /// `you` is where the marker is; `at` its distance along the route; `turnAt` that of the next turn.
    init(route: FlatPath, at: Double, turnAt: Double, streets: [(width: Int, points: [FlatPoint])]) {
        let here = route.point(at: at)
        // Look a little ahead, so a wiggle in the line doesn't swing the whole map.
        let next = route.point(at: min(route.length, at + 18))
        let back = route.point(at: max(0, at - 18))
        let (from, to) = next.distance(to: here) > 4 ? (here, next) : (back, here)
        let up = atan2(to.x - from.x, to.y - from.y)
        let s = sin(up), c = cos(up)
        func onTile(_ p: FlatPoint) -> FlatPoint {
            let dx = p.x - here.x, dy = p.y - here.y
            return FlatPoint(
                x: Self.you.x + (dx * c - dy * s) * Self.pointsPerMetre,
                y: Self.you.y - (dx * s + dy * c) * Self.pointsPerMetre
            )
        }
        func pack(_ line: [FlatPoint], into out: inout PackedLines, width: Int = 1) {
            for part in Self.clip(line.map(onTile)) { out.add(FlatPath.simplify(part, tolerance: 0.6), width: width) }
        }
        pack(route.slice(at, min(route.length, at + 400)), into: &ahead)
        pack(route.slice(max(0, at - 250), at), into: &behind)
        // Main roads first: they say the most, and the space runs out.
        for street in streets.sorted(by: { $0.width > $1.width }) {
            var more = self.streets
            pack(street.points, into: &more, width: street.width)
            if more.byteCount > 1300 { continue }
            self.streets = more
        }
        let t = onTile(route.point(at: turnAt))
        if (6...(Self.width - 6)).contains(t.x), (6...(Self.height - 6)).contains(t.y) { turn = t }
    }

    /// Cuts a line to the tile, with room to spare for its width.
    static func clip(_ line: [FlatPoint]) -> [[FlatPoint]] {
        let lo = FlatPoint(x: -8, y: -8), hi = FlatPoint(x: width + 8, y: height + 8)
        var out: [[FlatPoint]] = []
        guard line.count > 1 else { return out }
        for i in 1..<line.count {
            let a = line[i - 1], b = line[i]
            let dx = b.x - a.x, dy = b.y - a.y
            var t0 = 0.0, t1 = 1.0, inside = true
            for (p, q) in [(-dx, a.x - lo.x), (dx, hi.x - a.x), (-dy, a.y - lo.y), (dy, hi.y - a.y)] {
                if p == 0 {
                    if q < 0 { inside = false }
                } else if p < 0 {
                    t0 = max(t0, q / p)
                } else {
                    t1 = min(t1, q / p)
                }
            }
            guard inside, t0 <= t1 else { continue }
            let from = FlatPoint(x: a.x + dx * t0, y: a.y + dy * t0)
            let to = FlatPoint(x: a.x + dx * t1, y: a.y + dy * t1)
            if let last = out.last?.last, last.distance(to: from) < 0.01 {
                out[out.count - 1].append(to)
            } else {
                out.append([from, to])
            }
        }
        return out
    }
}

/// The stops of a ride on one line, cut down to what fits.
struct StopStrip: Codable, Hashable, Sendable {
    /// nil draws the dot without its name.
    var names: [String?]
    /// 3.4 = 40% of the way from stop 3 to stop 4; nil when nobody knows.
    var position: Double?

    private static let fits = 13

    /// `position` counts along `all`. The last stop is always yours.
    init(all: [String], position: Double?) {
        let last = all.count - 1
        let passed = position.map { min(last, max(0, Int($0 + 0.02))) } ?? 0
        // Too many to read: fold away the oldest ones behind you, keeping as many as fit.
        let first = min(passed, max(0, all.count - Self.fits))
        let shown = Array(all[max(0, first)...])
        // Still too many: keep every dot, name every second or third.
        let every = max(1, Int((Double(shown.count) / Double(Self.fits)).rounded(.up)))
        let next = passed + 1 - first
        names = shown.enumerated().map { i, name in
            if i == shown.count - 1 || i == next { return name }
            if every == 1 { return name }
            // Clear of the two that always show.
            let free = (i - next) % every == 0 && shown.count - 1 - i >= every
            return free && i > next ? name : nil
        }
        self.position = position.map { min(Double(shown.count - 1), max(0, $0 - Double(max(0, first)))) }
    }

    /// Where a distance falls between stops, given each stop's distance.
    static func position(at metres: Double, offsets: [Double]) -> Double {
        guard let first = offsets.first, offsets.count > 1, metres > first else { return 0 }
        for i in 1..<offsets.count where metres < offsets[i] {
            let gap = offsets[i] - offsets[i - 1]
            return Double(i - 1) + (gap > 0 ? (metres - offsets[i - 1]) / gap : 0)
        }
        return Double(offsets.count - 1)
    }

    /// Stops still ahead: standing at a stop (within 25 m past it) counts as reached.
    static func remaining(at metres: Double, offsets: [Double]) -> Int {
        offsets.filter { $0 > metres + 25 }.count
    }
}

// MARK: - Walking directions

struct Maneuver: Hashable, Sendable {
    enum Turn: String, Codable, Sendable { case left, right, slightLeft, slightRight, uTurn, arrive }
    var turn: Turn
    /// Empty when the map has no name for it.
    var street: String
    /// Metres from the start of the walk.
    var at: Double

    /// The turns of a walk, read off its shape: the planners name the streets but call every step
    /// "continue". Bends a few metres apart count as one, so a crossing isn't two turns.
    static func list(steps: [(street: String, metres: Double)], path: FlatPath, destination: String) -> [Maneuver] {
        let length = path.length
        var out: [Maneuver] = []
        let corners = FlatPath.simplify(path.points, tolerance: 4)
        var spots: [Double] = []
        for c in corners.dropFirst().dropLast() {
            // On the line itself, and never before the last one.
            if let i = path.points.firstIndex(of: c), path.along[i] > (spots.last ?? 0) { spots.append(path.along[i]) }
        }
        var k = 0
        while k < spots.count {
            let first = spots[k]
            while k + 1 < spots.count, spots[k + 1] - spots[k] < 18 { k += 1 }
            let last = spots[k]
            k += 1
            guard first > 5, last < length - 8 else { continue }
            let a = path.point(at: first - 14), b = path.point(at: first)
            let c = path.point(at: last), d = path.point(at: last + 14)
            guard let turn = Turn(degrees: heading(c, d) - heading(a, b)) else { continue }
            out.append(Maneuver(turn: turn, street: street(at: last, steps: steps, length: length), at: first))
        }
        out.append(Maneuver(turn: .arrive, street: destination, at: length))
        return out
    }

    private static func heading(_ a: FlatPoint, _ b: FlatPoint) -> Double { atan2(b.x - a.x, b.y - a.y) * 180 / .pi }

    /// The street you are on soon after a turn.
    private static func street(at metres: Double, steps: [(street: String, metres: Double)], length: Double) -> String {
        let total = steps.reduce(0) { $0 + $1.metres }
        guard total > 0 else { return "" }
        let from = metres / length * total
        var end = 0.0
        for s in steps {
            end += s.metres
            // The planner's step may start a little before or after the corner.
            if end > from + 6, !s.street.isEmpty { return end - s.metres < from + 40 ? s.street : "" }
        }
        return ""
    }
}

extension Maneuver.Turn {
    /// nil below 35 degrees: following a bend is not a turn.
    init?(degrees raw: Double) {
        let d = (raw + 540).truncatingRemainder(dividingBy: 360) - 180
        switch abs(d) {
        case ..<35: return nil
        case ..<55: self = d < 0 ? .slightLeft : .slightRight
        case ..<155: self = d < 0 ? .left : .right
        default: self = .uTurn
        }
    }
}
