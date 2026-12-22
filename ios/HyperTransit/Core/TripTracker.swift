import CoreLocation
import Foundation

/// Follows one trip and writes what its Live Activity shows.
@MainActor
final class TripTracker {
    typealias State = TripActivityAttributes.ContentState

    /// The stops of a ride leg, once its line is loaded.
    private struct Ride {
        var names: [String]
        var offsets: [Double]
        /// The whole pattern, for a vehicle still on its way to you.
        var allNames: [String]
        var allOffsets: [Double]
        var path: FlatPath
        var boardIndex: Int
    }

    private struct Coming {
        var at: Date
        var isLive: Bool
        var vehicle: Vehicle?
    }

    let itinerary: Itinerary
    private let destination: String
    private let catalog: Catalog
    private let map: FlatMap
    private(set) var progress: TripProgress
    private var rides: [Int: Ride] = [:]
    private var streets: [Int: [(width: Int, points: [FlatPoint])]] = [:]
    private var streetTries: [Int: Date] = [:]
    private var coming: [Int: Coming] = [:]
    /// Last distance along the current step, so a route that doubles back isn't misread.
    private var hint: (stage: TripProgress.Stage, at: Double)?

    init(_ itinerary: Itinerary, destination: String, catalog: Catalog) {
        self.itinerary = itinerary
        self.destination = destination
        self.catalog = catalog
        let start = itinerary.legs.first?.from
        let map = FlatMap(lat: start?.lat ?? 37.98, lon: start?.lon ?? 23.73)
        self.map = map
        progress = TripProgress(steps: itinerary.legs.map { leg in
            var points = leg.coordinates.map { map.point(lat: $0.latitude, lon: $0.longitude) }
            if points.count < 2 {
                points = [leg.from, leg.to].map { map.point(lat: $0.lat, lon: $0.lon) }
            }
            return .init(isRide: leg.kind == .ride, start: leg.departDate, end: leg.arriveDate, path: FlatPath(points))
        })
    }

    // MARK: Loading

    private var rideTask: Task<Void, Never>?
    private var streetTask: Task<Void, Never>?
    var isLoading: Bool { rideTask != nil || streetTask != nil }

    /// Fetches what the current step still lacks: the ride's stops, the live arrival, the streets.
    /// On the side, so a slow answer never holds up the position.
    func refresh(now: Date) {
        if rideTask == nil {
            rideTask = Task {
                await loadRide(now: now)
                rideTask = nil
            }
        }
        if streetTask == nil {
            streetTask = Task {
                await loadStreets(now: now)
                streetTask = nil
            }
        }
    }

    /// The ride you are on, wait for or walk to.
    private var rideIndex: Int? {
        switch progress.stage {
        case .walk(let i): itinerary.legs.indices.first { $0 > i && itinerary.legs[$0].kind == .ride }
        case .wait(let i), .ride(let i): i
        case .arrived: nil
        }
    }

    private func loadRide(now: Date) async {
        guard let i = rideIndex, let lineId = itinerary.legs[i].line else { return }
        let leg = itinerary.legs[i]
        if rides[i] == nil, let detail = try? await APIClient.shared.line(lineId) {
            rides[i] = ride(for: leg, detail: detail, path: progress.steps[i].path)
        }
        guard progress.stage != .ride(i), let stop = leg.from.stop else { return }
        guard let arrivals = try? await APIClient.shared.stop(stop).arrivals else { return }
        guard let next = pick(arrivals, leg: leg, now: now) else {
            coming[i] = nil
            return
        }
        var vehicle: Vehicle?
        if let id = next.vehicle {
            vehicle = try? await APIClient.shared.vehicles(line: lineId).vehicles.first { $0.id == id }
        }
        coming[i] = Coming(at: next.date, isLive: next.isLive, vehicle: vehicle)
    }

    /// The arrival you are waiting for: the first one that goes your way and that you can still reach.
    private func pick(_ all: [Arrival], leg: Leg, now: Date) -> Arrival? {
        var earliest = now.addingTimeInterval(-30)
        if case .walk = progress.stage { earliest = max(earliest, leg.departDate.addingTimeInterval(-90)) }
        let mine = all.filter { $0.line == leg.line && $0.date >= earliest }
        let sameWay = mine.filter { a in
            guard let x = a.headsign, let y = leg.headsign else { return false }
            return x.compare(y, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedSame
        }
        if let first = sameWay.min(by: { $0.at < $1.at }) { return first }
        return mine.min { abs($0.at - leg.departAt) < abs($1.at - leg.departAt) }
    }

    private func ride(for leg: Leg, detail: LineDetail, path: FlatPath) -> Ride? {
        guard let from = leg.from.stop, let to = leg.to.stop else { return nil }
        var best: (pattern: Pattern, a: Int, b: Int)?
        for p in detail.patterns {
            guard let a = p.stops.firstIndex(of: from), let b = p.stops[(a + 1)...].firstIndex(of: to) else { continue }
            // Several variants run between your stops: take the one with as many stops as the plan.
            let miss = abs((b - a) - (leg.stops ?? (b - a)))
            if let old = best, abs((old.b - old.a) - (leg.stops ?? (old.b - old.a))) <= miss { continue }
            best = (p, a, b)
        }
        guard let (p, a, b) = best else { return nil }
        let points = p.stops.map { id -> FlatPoint in
            let s = detail.stops[id]
            return map.point(lat: s?.lat ?? leg.from.lat, lon: s?.lon ?? leg.from.lon)
        }
        let names = p.stops.map { detail.stopName($0) ?? "" }
        var line = p.coordinates.map { map.point(lat: $0.latitude, lon: $0.longitude) }
        if line.count < 2 { line = points }
        let whole = FlatPath(line)
        return Ride(
            names: Array(names[a...b]), offsets: path.offsets(of: Array(points[a...b])),
            allNames: names, allOffsets: whole.offsets(of: points), path: whole, boardIndex: a
        )
    }

    private func loadStreets(now: Date) async {
        guard case .walk(let i) = progress.stage, streets[i] == nil else { return }
        if let last = streetTries[i], now.timeIntervalSince(last) < 20 { return }
        streetTries[i] = now
        let line = itinerary.legs[i].coordinates
        guard let first = line.first else { return }
        var (w, s, e, n) = (first.longitude, first.latitude, first.longitude, first.latitude)
        for c in line {
            (w, e) = (min(w, c.longitude), max(e, c.longitude))
            (s, n) = (min(s, c.latitude), max(n, c.latitude))
        }
        // The tile reaches about 200 m around you.
        guard let found = try? await APIClient.shared.streets(west: w - 0.0025, south: s - 0.002, east: e + 0.0025, north: n + 0.002) else { return }
        streets[i] = found.map { street in
            (street.w, street.p.compactMap { $0.count >= 2 ? map.point(lat: $0[1], lon: $0[0]) : nil })
        }
    }

    // MARK: State

    func state(now: Date, location: CLLocation?, isUpdating: Bool) -> State {
        let fix = location.map {
            TripProgress.Fix(
                point: map.point(lat: $0.coordinate.latitude, lon: $0.coordinate.longitude),
                age: Date.now.timeIntervalSince($0.timestamp), accuracy: $0.horizontalAccuracy
            )
        }
        progress.update(now: now, fix: fix, boards: rideIndex.flatMap { coming[$0]?.at })
        switch progress.stage {
        case .walk(let i): return walk(i, now: now, fix: fix, isUpdating: isUpdating)
        case .wait(let i): return wait(i, now: now, isUpdating: isUpdating)
        case .ride(let i): return ride(i, now: now, fix: fix, isUpdating: isUpdating)
        case .arrived:
            return State(stage: .arrived, event: now, arrival: now, minutes: 0, isUpdating: isUpdating, place: destination)
        }
    }

    private func along(_ i: Int, now: Date, fix: TripProgress.Fix?) -> (at: Double, measured: Bool) {
        let known = hint.flatMap { $0.stage == progress.stage ? $0.at : nil }
        let p = progress.position(on: i, now: now, fix: fix, hint: known)
        hint = (progress.stage, p.at)
        return p
    }

    private func liveLine(_ leg: Leg) -> LiveLine {
        LiveLine(
            label: leg.lineLabel ?? "•", colorHex: leg.color ?? "#6B7280", textHex: leg.textColor ?? "#FFFFFF",
            symbol: leg.transitMode?.symbol ?? "bus.fill"
        )
    }

    private func name(_ p: LegPlace) -> String? {
        p.stop.flatMap { catalog.stop($0)?.displayName(greek: Locale.prefersGreek) } ?? p.name
    }

    private static func minutes(from now: Date, to then: Date) -> Int {
        max(0, Int((then.timeIntervalSince(now) / 60).rounded(.up)))
    }

    /// The planned arrival, later if this step runs late.
    private func arrival(late: TimeInterval) -> Date { itinerary.arriveDate.addingTimeInterval(max(0, late)) }

    private func walk(_ i: Int, now: Date, fix: TripProgress.Fix?, isUpdating: Bool) -> State {
        let leg = itinerary.legs[i], step = progress.steps[i]
        let (at, measured) = along(i, now: now, fix: fix)
        let pace = step.path.length / max(1, step.end.timeIntervalSince(step.start))
        let left = pace > 0 ? (step.path.length - at) / pace : 0
        let next = rideIndex
        let goal = next.flatMap { name(itinerary.legs[$0].from) } ?? name(leg.to) ?? destination
        let all = Maneuver.list(
            steps: leg.steps.map { ($0.street, Double($0.distanceM)) }, path: step.path, destination: goal
        )
        let ahead = all.filter { $0.at > at + 5 }
        let shown = Array((ahead.isEmpty ? all.suffix(1) : ahead.prefix(3)))
        let turns = shown.enumerated().map { k, m in
            TripActivityAttributes.Turn(turn: m.turn, street: m.street, metres: max(0, m.at - (k == 0 ? at : shown[k - 1].at)))
        }
        let ends = now.addingTimeInterval(left)
        let leaves = next.map { coming[$0]?.at ?? itinerary.legs[$0].departDate }
        let arrive = arrival(late: next == nil ? ends.timeIntervalSince(step.end) : 0)
        return State(
            stage: .walk, line: next.map { liveLine(itinerary.legs[$0]) }, isLive: measured,
            event: leaves ?? arrive, arrival: arrive, minutes: max(1, Self.minutes(from: now, to: ends)), isUpdating: isUpdating,
            place: goal, turns: turns,
            map: WalkMap(route: step.path, at: at, turnAt: shown.first?.at ?? step.path.length, streets: streets[i] ?? []),
            byBike: leg.kind == .bike
        )
    }

    private func wait(_ i: Int, now: Date, isUpdating: Bool) -> State {
        let leg = itinerary.legs[i]
        let c = coming[i]
        let comes = max(now, c?.at ?? leg.departDate)
        var s = State(
            stage: .wait, line: liveLine(leg), isLive: c?.isLive ?? false,
            event: comes, arrival: arrival(late: comes.timeIntervalSince(leg.departDate)),
            minutes: Self.minutes(from: now, to: comes), isUpdating: isUpdating, place: name(leg.from)
        )
        guard let r = rides[i], r.boardIndex > 0 else { return s }
        var spot: Double?
        if let v = c?.vehicle, let hit = r.path.project(map.point(lat: v.lat, lon: v.lon)), hit.off < 250 {
            let p = StopStrip.position(at: hit.at, offsets: r.allOffsets)
            if p <= Double(r.boardIndex) {
                spot = p
                s.stops = StopStrip.remaining(at: hit.at, offsets: Array(r.allOffsets[...r.boardIndex]))
            }
        }
        let first = max(0, min(spot.map { Int($0) } ?? r.boardIndex, r.boardIndex - 4))
        s.strip = StopStrip(all: Array(r.allNames[first...r.boardIndex]), position: spot.map { $0 - Double(first) })
        return s
    }

    private func ride(_ i: Int, now: Date, fix: TripProgress.Fix?, isUpdating: Bool) -> State {
        let leg = itinerary.legs[i], step = progress.steps[i]
        let (at, measured) = along(i, now: now, fix: fix)
        let share = step.path.length > 0 ? at / step.path.length : 0
        // Measured: what is left of the ride at its usual speed. Otherwise the timetable.
        let ends = measured
            ? now.addingTimeInterval((1 - share) * step.end.timeIntervalSince(step.start))
            : max(now, step.end)
        let offsets = rides[i]?.offsets ?? [0, step.path.length]
        let names = rides[i]?.names ?? [name(leg.from) ?? "", name(leg.to) ?? destination]
        let left = StopStrip.remaining(at: at, offsets: offsets)
        let known = rides[i] != nil
        return State(
            stage: .ride, line: liveLine(leg), isLive: measured,
            event: ends, arrival: arrival(late: ends.timeIntervalSince(step.end)),
            minutes: Self.minutes(from: now, to: ends), isUpdating: isUpdating,
            stops: known ? left : nil,
            strip: StopStrip(all: names, position: StopStrip.position(at: at, offsets: offsets)),
            place: names[max(0, names.count - max(1, left))]
        )
    }
}
