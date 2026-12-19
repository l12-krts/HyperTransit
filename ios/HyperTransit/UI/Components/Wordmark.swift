import CoreText
import SwiftUI
import UIKit

/// "HyperTransit" set in Allo Variable — wght 500, opsz 32, ROND 40.
struct Wordmark: View {
    var size: CGFloat = 20

    var body: some View {
        Text(verbatim: "HyperTransit")
            .font(Font(Self.allo(size: size)))
            .kerning(-0.2)
            .foregroundStyle(.primary)
            .accessibilityLabel("HyperTransit")
    }

    /// Four-character OpenType axis tag → the integer CoreText expects.
    private static func tag(_ s: String) -> Int {
        s.unicodeScalars.reduce(0) { ($0 << 8) | Int($1.value) }
    }

    static func allo(size: CGFloat) -> UIFont {
        let base = UIFont(name: "AlloVariable-Regular", size: size) ?? .systemFont(ofSize: size, weight: .medium)
        let axes: [Int: Double] = [tag("wght"): 500, tag("opsz"): 32, tag("ROND"): 40]
        let descriptor = base.fontDescriptor.addingAttributes([
            UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String): axes,
        ])
        return UIFont(descriptor: descriptor, size: size)
    }
}
