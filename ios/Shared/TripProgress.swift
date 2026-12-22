import Foundation

/// Which step of a trip you are on. GPS decides when there is a good fix; the timetable does
/// otherwise (underground, no permission).
struct TripProgress: Sendable {
    struct Step: Sendable {
        var isRide: Bool
        var start: Date
        var end: Date
        var path: FlatPath
    }

    struct Fix: Sendable {
        var point: FlatPoint
        var age: TimeInterval
        var accuracy: Double
        /// An old or vague position says nothing about whether you have boarded.
        var isGood: Bool { age < 45 && accuracy > 0 && accuracy <= 100 }
    }

    enum Stage: Hashable, Sendable { case walk(Int), wait(Int), ride(Int), arrived }

    let steps: [Step]
    private(set) var stage: Stage

    init(steps: [Step]) {
        self.steps = steps
        stage = steps.isEmpty ? .arrived : (steps[0].isRide ? .wait(0) : .walk(0))
    }

    /// `boards` is when the vehicle leaves your stop, live if known.
    mutating func update(now: Date, fix raw: Fix?, boards: Date?) {
        let fix = raw.flatMap { $0.isGood ? $0 : nil }
        for _ in 0...(steps.count * 2) {
            let before = stage
            switch stage {
            case .walk(let i): if walked(i, now: now, fix: fix) { advance(from: i) }
            case .wait(let i): if boarded(i, now: now, fix: fix, boards: boards) { stage = .ride(i) }
            case .ride(let i): if alighted(i, now: now, fix: fix) { advance(from: i) }
            case .arrived: return
            }
            if stage == before { return }
        }
    }

    private mutating func advance(from i: Int) {
        guard i + 1 < steps.count else { stage = .arrived; return }
        stage = steps[i + 1].isRide ? .wait(i + 1) : .walk(i + 1)
    }

    private func walked(_ i: Int, now: Date, fix: Fix?) -> Bool {
        let s = steps[i]
        guard let fix, s.path.points.count > 1 else { return now >= s.end }
        if fix.point.distance(to: s.path.point(at: s.path.length)) < 30 { return true }
        // Already riding: far from the walk and well along the next line.
        if i + 1 < steps.count, steps[i + 1].isRide, let walk = s.path.project(fix.point), walk.off > 80 {
            return isOnBoard(steps[i + 1], fix)
        }
        return false
    }

    private func boarded(_ i: Int, now: Date, fix: Fix?, boards: Date?) -> Bool {
        guard let fix else { return now >= (boards ?? steps[i].start) }
        return isOnBoard(steps[i], fix)
    }

    private func isOnBoard(_ s: Step, _ fix: Fix) -> Bool {
        guard let hit = s.path.project(fix.point) else { return false }
        return hit.off < 70 && hit.at > 120 && fix.point.distance(to: s.path.point(at: 0)) > 100
    }

    private func alighted(_ i: Int, now: Date, fix: Fix?) -> Bool {
        let s = steps[i]
        guard let fix, let hit = s.path.project(fix.point) else { return now >= s.end }
        if hit.off < 80 && s.path.length - hit.at < 40 { return true }
        return hit.off > 300 && now >= s.end
    }

    /// How far along a step you are, and whether that was measured or taken from the timetable.
    func position(on i: Int, now: Date, fix: Fix?, hint: Double? = nil) -> (at: Double, measured: Bool) {
        let s = steps[i]
        if let fix, fix.isGood, let hit = s.path.project(fix.point, hint: hint), hit.off < 150 { return (hit.at, true) }
        let total = max(1, s.end.timeIntervalSince(s.start))
        return (s.path.length * min(1, max(0, now.timeIntervalSince(s.start) / total)), false)
    }
}
