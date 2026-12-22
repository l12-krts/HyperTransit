import SwiftUI
import UIKit

/// The selected station or stop, drawn over the map in place of its icon (replacing the old blue
/// focus dot). It starts as the map draws it — icon, name underneath — then the icon grows with a
/// bounce while the name slides up beside it, larger.
struct SelectedStopMarker: View {
    let icon: UIImage
    let name: String
    /// The icon's scale in the map layer at the zoom the map flies to (z16).
    var baseScale: CGFloat = 1.1

    @Environment(\.colorScheme) private var colorScheme
    @State private var expanded = false

    private var iconScale: CGFloat { expanded ? baseScale * 1.45 : baseScale }
    private let textScale: CGFloat = 1.25
    /// Big enough for the expanded icon plus the scaled label on either side, so the icon stays
    /// centered on the coordinate whatever the label does (see `body`).
    private var canvas: CGSize {
        let font = UIFont.systemFont(ofSize: 12, weight: .semibold)
        let text = (name as NSString).size(withAttributes: [.font: font])
        let halfW = icon.size.width / 2, halfH = icon.size.height / 2
        let big = baseScale * 1.45
        let width = 2 * (halfW * big + 7 + text.width * textScale) + 8
        let height = 2 * max(halfH * big + 6, halfH * baseScale + 3 + text.height * textScale) + 8
        return CGSize(width: ceil(width), height: ceil(height))
    }

    /// Where the label's own center guides sit. Collapsed: centered under the icon, like the map
    /// label. Expanded: starting just right of the grown icon (allowing for the text's own
    /// scale-up), vertically centered.
    private func labelX(width: CGFloat) -> CGFloat {
        guard expanded else { return width / 2 }
        let iconEdge: CGFloat = icon.size.width / 2 * iconScale + 7
        let growth: CGFloat = width * (textScale - 1) / 2
        return -iconEdge - growth
    }

    private func labelY(height: CGFloat) -> CGFloat {
        guard !expanded else { return height / 2 }
        return -(icon.size.height / 2 * baseScale + 3)
    }

    var body: some View {
        ZStack {
            // A fixed, symmetric canvas: the ZStack is always this size with the icon at its center,
            // so the annotation (anchored at its center) keeps the icon on the station.
            Color.clear.frame(width: canvas.width, height: canvas.height)

            Image(uiImage: icon)
                .scaleEffect(iconScale)
                .shadow(color: .black.opacity(expanded ? 0.25 : 0), radius: 4, y: 2)

            Text(name)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(colorScheme == .dark ? Color.white : Color(white: 0.1))
                .shadow(color: halo, radius: 0.6)
                .shadow(color: halo, radius: 0.6)
                .shadow(color: halo, radius: 1.2)
                .lineLimit(1)
                .fixedSize()
                .scaleEffect(expanded ? textScale : 1)
                .alignmentGuide(HorizontalAlignment.center) { d in labelX(width: d.width) }
                .alignmentGuide(VerticalAlignment.center) { d in labelY(height: d.height) }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .task {
            try? await Task.sleep(for: .milliseconds(40))
            withAnimation(.bouncy(duration: 0.55, extraBounce: 0.22)) { expanded = true }
        }
    }

    private var halo: Color {
        colorScheme == .dark ? Color.black.opacity(0.8) : .white
    }
}

/// The map pin's outline: a round head running down into a point at the bottom center.
struct PinShape: Shape {
    func path(in rect: CGRect) -> Path {
        let r = rect.width / 2
        let c = CGPoint(x: rect.midX, y: rect.minY + r)
        let tip = CGPoint(x: rect.midX, y: rect.maxY)
        // The sides leave the head along its tangent at this angle below the horizontal.
        let a = 32 * CGFloat.pi / 180
        let sinA: CGFloat = sin(a), cosA: CGFloat = cos(a)
        let right = CGPoint(x: c.x + r * cosA, y: c.y + r * sinA)
        let left = CGPoint(x: c.x - r * cosA, y: right.y)
        let reach: CGFloat = (tip.y - right.y) * 0.5
        let dx: CGFloat = reach * sinA, dy: CGFloat = reach * cosA
        let nib: CGFloat = 1.6 // the tip is slightly rounded
        let nibY: CGFloat = tip.y - nib
        let flareX: CGFloat = nib + 2.4, flareY: CGFloat = nibY - reach * 0.55

        var p = Path()
        p.move(to: left)
        p.addArc(center: c, radius: r, startAngle: .radians(.pi - a), endAngle: .radians(a), clockwise: false)
        p.addCurve(
            to: CGPoint(x: tip.x + nib, y: nibY),
            control1: CGPoint(x: right.x - dx, y: right.y + dy),
            control2: CGPoint(x: tip.x + flareX, y: flareY)
        )
        p.addQuadCurve(to: CGPoint(x: tip.x - nib, y: nibY), control: CGPoint(x: tip.x, y: tip.y + nib * 0.4))
        p.addCurve(
            to: left,
            control1: CGPoint(x: tip.x - flareX, y: flareY),
            control2: CGPoint(x: left.x + dx, y: left.y + dy)
        )
        p.closeSubpath()
        return p
    }
}

/// The red pin for a dropped point or a place. It springs up out of the spot it marks, then
/// wiggles on its tip until it settles.
///
/// The tip is at the exact center of the frame, so the annotation is anchored at its center and
/// both the scale and the wiggle turn around the marked point.
struct DroppedPinMarker: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var scale: CGFloat = 0.01
    @State private var angle: Double = 0
    @State private var visible = false

    private let head: CGFloat = 38
    private let height: CGFloat = 52

    var body: some View {
        ZStack {
            Color.clear.frame(width: 120, height: 150)

            // Contact shadow on the ground; it stays put while the pin moves.
            Ellipse()
                .fill(.black.opacity(0.32))
                .frame(width: 15, height: 6)
                .blur(radius: 1.8)
                .scaleEffect(scale)

            pin
                .frame(width: head, height: height)
                .scaleEffect(scale, anchor: .bottom)
                .rotationEffect(.degrees(angle), anchor: .bottom)
                .offset(y: -height / 2)
        }
        .opacity(visible ? 1 : 0)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .task { await drop() }
    }

    private var pin: some View {
        ZStack(alignment: .top) {
            PinShape()
                .fill(LinearGradient(
                    colors: [Color(red: 1, green: 0.42, blue: 0.37), Color(red: 0.93, green: 0.17, blue: 0.17), Color(red: 0.76, green: 0.07, blue: 0.11)],
                    startPoint: .top, endPoint: .bottom
                ))
                .overlay {
                    // Light catching the top edge.
                    PinShape().stroke(
                        LinearGradient(colors: [.white.opacity(0.65), .white.opacity(0.05)], startPoint: .top, endPoint: .center),
                        lineWidth: 1.2
                    )
                }
                .shadow(color: .black.opacity(0.28), radius: 3.5, y: 2)
            Circle()
                .fill(.white)
                .frame(width: 15, height: 15)
                .shadow(color: Color(red: 0.5, green: 0, blue: 0.05).opacity(0.35), radius: 1, y: 0.5)
                .padding(.top, (head - 15) / 2)
        }
    }

    private func drop() async {
        // One beat for the annotation to be placed, or the first frames play off-screen.
        try? await Task.sleep(for: .milliseconds(30))
        if reduceMotion {
            scale = 1
            withAnimation(.easeOut(duration: 0.2)) { visible = true }
            return
        }
        visible = true
        withAnimation(.spring(duration: 0.42, bounce: 0.52)) { scale = 1 }
        // As it overshoots, tip it to one side and let a loose spring swing it back upright.
        try? await Task.sleep(for: .milliseconds(130))
        withAnimation(.easeOut(duration: 0.09)) { angle = -9 }
        try? await Task.sleep(for: .milliseconds(90))
        withAnimation(.interpolatingSpring(mass: 1, stiffness: 420, damping: 9.5)) { angle = 0 }
    }
}

/// Bubble over a tapped bike station: its name, the scheme it belongs to, and what it has now.
struct BikeCallout: View {
    let station: BikeStation

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(station.name).font(.subheadline.weight(.semibold))
            if let scheme = station.scheme { Text(scheme).font(.caption).foregroundStyle(.secondary) }
            Label(station.availability, systemImage: "bicycle").font(.caption.weight(.medium))
        }
        .lineLimit(1)
        .fixedSize()
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(.regularMaterial, in: .rect(cornerRadius: 14, style: .continuous))
        .shadow(color: .black.opacity(0.2), radius: 6, y: 2)
        .padding(.bottom, 14) // clears the station's own dot
        .allowsHitTesting(false)
        .accessibilityElement(children: .combine)
    }
}
