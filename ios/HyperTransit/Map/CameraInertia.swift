import MapboxMaps
import UIKit

/// Lets the map coast after a two-finger rotate or tilt, the way Apple and Google Maps do.
/// The SDK only does this for panning: its rotate and tilt stop dead when the fingers lift.
///
/// It listens to the SDK's own recognizers and measures how fast the *camera* was turning (not
/// the fingers), so a twist too small for the SDK to rotate on leaves nothing to coast on.
@MainActor
final class CameraInertia: NSObject, UIGestureRecognizerDelegate {
    /// One camera angle that can keep moving on its own.
    private struct Axis {
        /// Time in seconds for the speed to fall to about a third.
        let decay: Double
        let maxSpeed: Double // degrees/s
        let minStartSpeed: Double
        var speed = 0.0
        private var samples: [(time: Double, value: Double)] = []

        init(decay: Double, maxSpeed: Double, minStartSpeed: Double) {
            (self.decay, self.maxSpeed, self.minStartSpeed) = (decay, maxSpeed, minStartSpeed)
        }

        mutating func reset() {
            speed = 0
            samples = []
        }

        /// `value` must be continuous (a bearing unwrapped past 360°).
        mutating func track(_ value: Double, at time: Double) {
            samples.append((time, value))
            samples.removeAll { time - $0.time > 0.1 }
        }

        var last: Double? { samples.last?.value }

        /// Speed over the last tenth of a second; none if the fingers rested before lifting.
        mutating func release(at time: Double) {
            defer { samples = [] }
            guard let a = samples.first, let b = samples.last, time - b.time < 0.06, b.time - a.time > 0.015 else { return }
            let v = (b.value - a.value) / (b.time - a.time)
            speed = abs(v) >= minStartSpeed ? min(max(v, -maxSpeed), maxSpeed) : 0
        }

        /// Distance covered in `dt`, slowing down exponentially.
        mutating func step(_ dt: Double) -> Double {
            guard speed != 0 else { return 0 }
            let k = exp(-dt / decay)
            let moved = speed * decay * (1 - k)
            speed *= k
            if abs(speed) < 1.5 { speed = 0 }
            return moved
        }
    }

    private weak var mapView: MapView?
    private var rotation = Axis(decay: 0.24, maxSpeed: 320, minStartSpeed: 14)
    private var tilt = Axis(decay: 0.2, maxSpeed: 220, minStartSpeed: 10)
    /// The point the fingers turned the map around; coasting keeps turning around it.
    private var anchor: CGPoint?
    private var link: CADisplayLink?
    private var lastTick = 0.0

    /// Hooks into the map view that draws `map`. Safe to call again; it attaches once.
    func attach(to map: MapboxMap?) {
        guard mapView == nil, let map else { return }
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        guard let view = windows.lazy.compactMap({ Self.find(map, in: $0) }).first else { return }
        mapView = view
        view.gestures.rotateGestureRecognizer.addTarget(self, action: #selector(rotated))
        view.gestures.pitchGestureRecognizer.addTarget(self, action: #selector(tilted))
        // Any new touch catches the map.
        let touch = UILongPressGestureRecognizer(target: self, action: #selector(touched))
        touch.minimumPressDuration = 0
        touch.cancelsTouchesInView = false
        touch.delaysTouchesEnded = false
        touch.delegate = self
        view.addGestureRecognizer(touch)
    }

    /// Ends any coasting: a touch, or the app moving the camera itself.
    func stop() {
        link?.invalidate()
        link = nil
        rotation.reset()
        tilt.reset()
    }

    private static func find(_ map: MapboxMap, in view: UIView) -> MapView? {
        if let m = view as? MapView, m.mapboxMap === map { return m }
        for v in view.subviews {
            if let hit = find(map, in: v) { return hit }
        }
        return nil
    }

    // MARK: Gestures

    @objc private func touched(_ g: UIGestureRecognizer) {
        if g.state == .began { stop() }
    }

    nonisolated func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }

    @objc private func rotated(_ g: UIRotationGestureRecognizer) {
        guard let mapView else { return }
        let now = CACurrentMediaTime()
        switch g.state {
        case .began:
            rotation.reset()
        case .changed:
            // Unwrap 359° → 0° so the speed doesn't see a full turn.
            var bearing = Double(mapView.mapboxMap.cameraState.bearing)
            if let last = rotation.last { bearing = last + (bearing - last).remainder(dividingBy: 360) }
            rotation.track(bearing, at: now)
            if g.numberOfTouches >= 2 { anchor = g.location(in: mapView) }
        case .ended:
            rotation.release(at: now)
            coast()
        default:
            rotation.reset()
        }
    }

    @objc private func tilted(_ g: UIPanGestureRecognizer) {
        guard let mapView else { return }
        let now = CACurrentMediaTime()
        switch g.state {
        case .began:
            tilt.reset()
        case .changed:
            tilt.track(Double(mapView.mapboxMap.cameraState.pitch), at: now)
        case .ended:
            tilt.release(at: now)
            coast()
        default:
            tilt.reset()
        }
    }

    // MARK: Coasting

    private func coast() {
        guard link == nil, rotation.speed != 0 || tilt.speed != 0, !UIAccessibility.isReduceMotionEnabled else { return }
        lastTick = CACurrentMediaTime()
        let link = CADisplayLink(target: self, selector: #selector(tick))
        link.preferredFrameRateRange = CAFrameRateRange(minimum: 60, maximum: 120, preferred: 120)
        link.add(to: .main, forMode: .common)
        self.link = link
    }

    @objc private func tick() {
        guard let map = mapView?.mapboxMap else { return stop() }
        let now = CACurrentMediaTime()
        let dt = min(now - lastTick, 0.05)
        lastTick = now

        // Read the camera every frame and nudge it, so a pan coasting at the same time carries on.
        let turned = rotation.step(dt)
        if turned != 0 {
            let bearing = (Double(map.cameraState.bearing) + turned + 360).truncatingRemainder(dividingBy: 360)
            map.setCamera(to: CameraOptions(anchor: anchor, bearing: bearing))
        }
        let tilted = tilt.step(dt)
        if tilted != 0 {
            let before = map.cameraState.pitch
            map.setCamera(to: CameraOptions(pitch: max(0, before + CGFloat(tilted))))
            // Flat, or as steep as the map goes.
            if map.cameraState.pitch == before { tilt.speed = 0 }
        }
        if rotation.speed == 0, tilt.speed == 0 { stop() }
    }
}
