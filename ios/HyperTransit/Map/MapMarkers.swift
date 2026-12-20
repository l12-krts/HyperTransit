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

    var body: some View {
        let halfW = icon.size.width / 2, halfH = icon.size.height / 2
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
                // Collapsed: centered under the icon, like the map label. Expanded: starting just
                // right of the grown icon (allowing for the text's own scale-up), vertically centered.
                .alignmentGuide(HorizontalAlignment.center) { d in
                    expanded ? -(halfW * iconScale + 7) - d.width * (textScale - 1) / 2 : d.width / 2
                }
                .alignmentGuide(VerticalAlignment.center) { d in
                    expanded ? d.height / 2 : -(halfH * baseScale + 3)
                }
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

/// A red pin for a dropped point or a place; it drops in with a small bounce. Anchored at the
/// bottom of its stem.
struct DroppedPinMarker: View {
    @State private var landed = false

    var body: some View {
        VStack(spacing: -3) {
            Image(systemName: "mappin.circle.fill")
                .font(.system(size: 34, weight: .semibold))
                .symbolRenderingMode(.palette)
                .foregroundStyle(.white, .red)
                .background(Circle().fill(.white).padding(3))
            Capsule()
                .fill(.red)
                .frame(width: 3, height: 12)
        }
        .shadow(color: .black.opacity(0.25), radius: 4, y: 2)
        .offset(y: landed ? 0 : -50)
        .opacity(landed ? 1 : 0)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onAppear {
            withAnimation(.bouncy(duration: 0.5, extraBounce: 0.25)) { landed = true }
        }
    }
}
