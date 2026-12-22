// Checks for ios/Shared/LiveGeometry.swift and TripProgress.swift, run on Linux by .github/workflows/ios-logic.yml:
// swiftc ios/Shared/LiveGeometry.swift ios/Shared/TripProgress.swift ios/LogicTests/main.swift -o t && ./t
import Foundation

var failed = 0, ran = 0
func check(_ ok: Bool, _ what: String, line: Int = #line) {
    ran += 1
    if !ok { failed += 1; print("FAIL line \(line): \(what)") }
}
func near(_ a: Double, _ b: Double, _ by: Double = 0.5) -> Bool { abs(a - b) <= by }
func p(_ x: Double, _ y: Double) -> FlatPoint { FlatPoint(x: x, y: y) }

// Measuring along a line
let bend = FlatPath([p(0, 0), p(0, 0), p(100, 0), p(100, 100)])
check(bend.length == 200 && bend.points.count == 3, "doubled points are dropped")
check(bend.point(at: 150) == p(100, 50) && bend.point(at: -5) == p(0, 0) && bend.point(at: 999) == p(100, 100), "point(at:)")
check(near(bend.project(p(110, 50))!.at, 150) && near(bend.project(p(110, 50))!.off, 10), "project")
check(bend.slice(50, 150) == [p(50, 0), p(100, 0), p(100, 50)], "slice")
check(FlatPath([]).project(p(0, 0)) == nil && FlatPath([p(1, 1)]).point(at: 5) == p(1, 1), "empty lines")

// A route that comes back along its own street
let back = FlatPath([p(0, 0), p(1000, 0), p(1000, 5), p(0, 5)])
check(near(back.project(p(300, 2), hint: 250)!.at, 300), "outbound pass")
check(near(back.project(p(300, 2), hint: 1600)!.at, 1705), "return pass")
let o = back.offsets(of: [p(0, 0), p(500, 0), p(1000, 2), p(500, 5), p(0, 5)])
check(zip(o, o.dropFirst()).allSatisfy(<) && near(o[3], 1505), "stops never go backwards: \(o)")

// Packing
var packed = PackedLines([p(0, 0), p(12.34, -7.5)])
packed.add((0..<450).map { p(Double($0), 1) }, width: 3)
check(packed.lines[0].points == [p(0, 0), p(12.3, -7.5)], "tenths survive")
check(packed.lines.dropFirst().allSatisfy { $0.width == 3 } && packed.lines.last!.points.last == p(449, 1), "long lines are split")
let copy = try JSONDecoder().decode(PackedLines.self, from: JSONEncoder().encode(packed))
check(copy == packed, "coding")

// The walking map: heading up, whichever way the street runs
for angle in stride(from: 0.0, to: 360, by: 30) {
    let a = angle * .pi / 180
    let route = FlatPath([p(0, 0), p(300 * sin(a), 300 * cos(a)), p(300 * sin(a) + 100 * cos(a), 300 * cos(a) - 100 * sin(a))])
    let map = WalkMap(route: route, at: 250, turnAt: 300, streets: [])
    check(map.turn.map { near($0.x, 75) && near($0.y, WalkMap.you.y - 34) } ?? false, "turn is straight up at \(angle)°")
    let after = map.ahead.lines.last!.points.last!
    check(after.x > 100 && near(after.y, WalkMap.you.y - 34), "a right turn goes right at \(angle)°")
}
check(WalkMap.clip([p(-500, 48), p(500, 48)]) == [[p(-8, 48), p(158, 48)]], "clip across")
check(WalkMap.clip([p(-500, -50), p(500, -50)]).isEmpty, "clip outside")
let city = (0..<200).map { i in (width: i % 3 + 1, points: [p(Double(i) - 100, -200), p(Double(i) - 100, 200)]) }
let dense = WalkMap(route: bend, at: 60, turnAt: 100, streets: city)
check(dense.streets.byteCount <= 1300 && dense.streets.lines.first!.width == 3, "streets fit, main roads first")
let bytes = try JSONEncoder().encode(dense).count
check(bytes < 2600, "map is \(bytes) bytes")

// Stops
let ten = (0..<10).map { "Stop \($0)" }
check(StopStrip(all: ten, position: 4.4).names.compactMap { $0 }.count == 10, "ten stops all named")
let thirty = (0..<30).map { "S\($0)" }
let late = StopStrip(all: thirty, position: 22.5)
check(late.names.first == "S17" && late.names.last == "S29" && near(late.position!, 5.5, 0.001), "passed stops fold: \(late)")
let early = StopStrip(all: thirty, position: 0)
check(early.names.count == 30 && early.names[1] == "S1" && early.names[29] == "S29", "all dots stay, next and yours are named")
let named = early.names.indices.filter { early.names[$0] != nil }
check(zip(named, named.dropFirst()).dropFirst().allSatisfy { $1 - $0 >= 3 }, "thinned names keep their distance: \(named)")
check(StopStrip(all: thirty, position: 29).names.count == 13 && StopStrip(all: thirty, position: 3).names.first == "S3", "at the last stop")
check(StopStrip(all: ["A", "B"], position: nil).position == nil, "unknown position")
let at = [0.0, 400, 900]
check(near(StopStrip.position(at: 650, offsets: at), 1.5, 0.001) && StopStrip.position(at: 2000, offsets: at) == 2, "position")
check(StopStrip.remaining(at: 390, offsets: at) == 1 && StopStrip.remaining(at: 100, offsets: at) == 2 && StopStrip.remaining(at: 890, offsets: at) == 0, "remaining")

// Turns, from the shape alone
let walk = FlatPath([p(0, 0), p(0, 60), p(5, 100), p(120, 100), p(128, 106), p(128, 112), p(240, 112), p(300, 170), p(300, 300)])
let list = Maneuver.list(steps: [("", 58), ("A", 44), ("B", 130), ("B", 115), ("", 80), ("C", 130)], path: walk, destination: "Stop")
check(list.map(\.turn) == [.right, .slightLeft, .slightLeft, .arrive], "turns: \(list)")
check(list.map(\.street) == ["B", "", "C", "Stop"] && list.last!.at == walk.length, "streets: \(list.map(\.street))")
let square = FlatPath([p(0, 0), p(100, 0), p(100, 100), p(0, 100), p(0, 20)])
check(Maneuver.list(steps: [], path: square, destination: "X").map(\.turn) == [.left, .left, .left, .arrive], "round the block")
let curve = FlatPath((0...30).map { p(200 * sin(Double($0) * .pi / 90), 200 - 200 * cos(Double($0) * .pi / 90)) })
check(Maneuver.list(steps: [], path: curve, destination: "X").count == 1, "a long gentle curve is no turn")
check(Maneuver.list(steps: [], path: FlatPath([p(0, 0), p(0, 90), p(4, 90), p(4, 0)]), destination: "X").first?.turn == .uTurn, "turning back")
check([(-350, "right"), (350, "none"), (-90, "left"), (180, "uTurn")].allSatisfy { d, w in (Maneuver.Turn(degrees: Double(d))?.rawValue ?? "none") == (d == -350 ? "none" : w) }, "angles wrap")

// Which step of the trip
let t0 = Date(timeIntervalSince1970: 1_800_000_000)
func m(_ minutes: Double) -> Date { t0.addingTimeInterval(minutes * 60) }
func fix(_ x: Double, _ y: Double, age: TimeInterval = 2) -> TripProgress.Fix { .init(point: p(x, y), age: age, accuracy: 10) }
let steps: [TripProgress.Step] = [
    .init(isRide: false, start: m(0), end: m(5), path: FlatPath([p(0, 0), p(400, 0)])),
    .init(isRide: true, start: m(8), end: m(20), path: FlatPath([p(400, 0), p(400, 4000)])),
    .init(isRide: false, start: m(20), end: m(23), path: FlatPath([p(400, 4000), p(600, 4000)])),
]
var trip = TripProgress(steps: steps)
trip.update(now: m(3), fix: fix(200, 5), boards: nil); check(trip.stage == .walk(0), "walking")
trip.update(now: m(7), fix: fix(300, 0), boards: nil); check(trip.stage == .walk(0), "late, but still walking")
trip.update(now: m(7), fix: fix(390, 0), boards: nil); check(trip.stage == .wait(1), "at the stop")
trip.update(now: m(12), fix: fix(395, 10), boards: m(8)); check(trip.stage == .wait(1), "bus is late: still waiting")
trip.update(now: m(14), fix: fix(400, 500), boards: m(13)); check(trip.stage == .ride(1), "on board")
let spot = trip.position(on: 1, now: m(14), fix: fix(405, 1000))
check(spot.measured && near(spot.at, 1000), "measured position")
let guess = trip.position(on: 1, now: m(14), fix: fix(405, 1000, age: 300))
check(!guess.measured && near(guess.at, 2000), "timetable position")
trip.update(now: m(26), fix: fix(400, 3000), boards: nil); check(trip.stage == .ride(1), "slow bus: still on board")
trip.update(now: m(27), fix: fix(400, 3980), boards: nil); check(trip.stage == .walk(2), "got off")
trip.update(now: m(30), fix: fix(595, 4000), boards: nil); check(trip.stage == .arrived, "arrived")

var blind = TripProgress(steps: steps)
for (min, want) in [(1.0, TripProgress.Stage.walk(0)), (6, .wait(1)), (9, .ride(1)), (21, .walk(2)), (24, .arrived)] {
    blind.update(now: m(min), fix: nil, boards: nil)
    check(blind.stage == want, "without GPS at minute \(min): \(blind.stage)")
}
var early2 = TripProgress(steps: steps)
early2.update(now: m(4), fix: fix(400, 800), boards: nil); check(early2.stage == .ride(1), "caught an earlier one")
var over = TripProgress(steps: steps)
over.update(now: m(99), fix: nil, boards: nil); check(over.stage == .arrived, "opened long after")
check(TripProgress(steps: []).stage == .arrived, "empty trip")

print("\(ran - failed) of \(ran) checks passed")
exit(failed == 0 ? 0 : 1)
