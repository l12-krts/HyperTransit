import MapboxMaps
import UIKit

/// Station and stop marker artwork.
///
/// Each mode has a logo. Official artwork (Athens Metro, Proastiakos, Hellenic Train/OSE,
/// KTEL…) is trademarked, so the app draws placeholders — drop a PNG named `logo-<mode>`
/// (e.g. `logo-metro`) into Assets.xcassets and it is used instead, no code change needed.
///
/// Stations served by several modes get a stack (Σταθμός Λαρίσης → OSE + Proastiakos + Metro);
/// bus stops served by trolleys get a blue bus + purple trolleybus stack.
enum MapIcons {
    enum Logo: String, CaseIterable {
        case ose, proastiakos, metro, tram, bus, trolley, ktel, municipal

        var color: UIColor {
            switch self {
            case .metro: UIColor(red: 0.04, green: 0.31, blue: 0.62, alpha: 1)
            case .proastiakos: UIColor(red: 0.93, green: 0.49, blue: 0.0, alpha: 1)
            case .ose: UIColor(red: 0.78, green: 0.06, blue: 0.18, alpha: 1)
            case .tram: UIColor(red: 0.37, green: 0.66, blue: 0.18, alpha: 1)
            case .bus: UIColor(red: 0.08, green: 0.36, blue: 0.86, alpha: 1) // blue
            case .trolley: UIColor(red: 0.55, green: 0.24, blue: 0.75, alpha: 1) // purple
            case .ktel: UIColor(red: 0.0, green: 0.52, blue: 0.45, alpha: 1)
            case .municipal: UIColor(red: 0.85, green: 0.42, blue: 0.10, alpha: 1)
            }
        }

        /// Placeholder glyph: text for the brand logos, SF Symbols for stop types.
        var glyph: (text: String?, symbol: String?) {
            switch self {
            case .metro: ("M", nil)
            case .proastiakos: ("Π", nil)
            case .ose: ("ΟΣΕ", nil)
            case .tram: ("T", nil)
            case .bus: (nil, "bus.fill")
            case .trolley: (nil, "bus.fill") // + poles, drawn below
            case .ktel: (nil, "bus.doubledecker.fill")
            case .municipal: (nil, "bus.fill")
            }
        }
    }

    /// Stacks in drawing order. Rail stations are any ordered subset of these four.
    private static let railOrder: [Logo] = [.ose, .proastiakos, .metro, .tram]
    static let stopKinds = ["bus", "trolley", "bus+trolley", "ktel", "municipal"]

    /// Every icon key the map can ask for ("metro", "ose+proastiakos+metro", "bus+trolley", …).
    static var allKeys: [String] {
        var keys: [String] = []
        for mask in 1..<(1 << railOrder.count) {
            keys.append(railOrder.enumerated().filter { mask & (1 << $0.offset) != 0 }.map(\.element.rawValue).joined(separator: "+"))
        }
        return keys + stopKinds
    }

    /// Registers all marker images with the style (call on every style load).
    static func register(in map: MapboxMap) {
        for key in allKeys {
            let isStop = stopKinds.contains(key)
            try? map.addImage(image(for: key, size: isStop ? 18 : 22), id: "icon-\(key)")
        }
        for kind in posKinds {
            try? map.addImage(posImage(kind), id: "pos-\(kind)")
        }
    }

    @MainActor private static var imageCache: [String: UIImage] = [:]

    /// Same artwork as the map layers, for SwiftUI markers (the selected station).
    @MainActor static func cachedImage(for key: String, size: CGFloat) -> UIImage {
        let k = "\(key)@\(size)"
        if let hit = imageCache[k] { return hit }
        let img = image(for: key, size: size)
        imageCache[k] = img
        return img
    }

    /// Logo stack for a rail station that is not part of the network clusters.
    static func railKey(for stop: Stop) -> String {
        var logos: [String] = []
        if stop.modes.contains(.suburban) { logos.append(Logo.proastiakos.rawValue) }
        if stop.modes.contains(.metro) { logos.append(Logo.metro.rawValue) }
        if stop.modes.contains(.tram) { logos.append(Logo.tram.rawValue) }
        return logos.isEmpty ? Logo.metro.rawValue : logos.joined(separator: "+")
    }

    // MARK: Ticket points

    /// Point-of-service kinds from `/api/pos`.
    static let posKinds = ["ticket", "card", "elevator"]

    /// A colored disc with a white glyph: orange ticket sales, purple personal-card issuing,
    /// light blue lifts.
    private static func posImage(_ kind: String) -> UIImage {
        let (color, symbol): (UIColor, String) = switch kind {
        case "card": (UIColor(red: 0.69, green: 0.32, blue: 0.87, alpha: 1), "person.text.rectangle.fill")
        case "elevator": (UIColor(red: 0.35, green: 0.78, blue: 0.98, alpha: 1), "arrow.up.arrow.down")
        default: (UIColor(red: 1.0, green: 0.58, blue: 0.0, alpha: 1), "ticket.fill")
        }
        let d: CGFloat = 20
        let format = UIGraphicsImageRendererFormat()
        format.scale = 3
        return UIGraphicsImageRenderer(size: CGSize(width: d, height: d), format: format).image { _ in
            UIColor.white.setFill()
            UIBezierPath(ovalIn: CGRect(x: 0, y: 0, width: d, height: d)).fill()
            color.setFill()
            UIBezierPath(ovalIn: CGRect(x: 2, y: 2, width: d - 4, height: d - 4)).fill()
            let cfg = UIImage.SymbolConfiguration(pointSize: 9, weight: .bold)
            if let sym = UIImage(systemName: symbol, withConfiguration: cfg)?.withTintColor(.white, renderingMode: .alwaysOriginal) {
                let sz = sym.size
                sym.draw(in: CGRect(x: (d - sz.width) / 2, y: (d - sz.height) / 2, width: sz.width, height: sz.height))
            }
        }
    }

    // MARK: Drawing

    static func image(for key: String, size: CGFloat) -> UIImage {
        let logos = key.split(separator: "+").compactMap { Logo(rawValue: String($0)) }
        let overlap: CGFloat = logos.count > 1 ? size * 0.16 : 0
        let width = size * CGFloat(logos.count) - overlap * CGFloat(max(0, logos.count - 1)) + 4
        let format = UIGraphicsImageRendererFormat()
        format.scale = 3
        return UIGraphicsImageRenderer(size: CGSize(width: width, height: size + 4), format: format).image { ctx in
            for (i, logo) in logos.enumerated() {
                let rect = CGRect(x: 2 + CGFloat(i) * (size - overlap), y: 2, width: size, height: size)
                draw(logo, in: rect, ctx: ctx.cgContext)
            }
        }
    }

    private static func draw(_ logo: Logo, in rect: CGRect, ctx: CGContext) {
        let radius = rect.width * 0.28
        // White outline so overlapping logos stay legible on any map.
        UIColor.white.setFill()
        UIBezierPath(roundedRect: rect.insetBy(dx: -1.5, dy: -1.5), cornerRadius: radius + 1.5).fill()

        if let custom = UIImage(named: "logo-\(logo.rawValue)") {
            // Official artwork comes in any aspect (Proastiakos is wide): aspect-fit on a white tile.
            UIColor.white.setFill()
            UIBezierPath(roundedRect: rect, cornerRadius: radius).fill()
            let size = custom.size
            let scale = min(rect.width / max(size.width, 1), rect.height / max(size.height, 1))
            let w = size.width * scale, h = size.height * scale
            custom.draw(in: CGRect(x: rect.midX - w / 2, y: rect.midY - h / 2, width: w, height: h))
            return
        }

        logo.color.setFill()
        UIBezierPath(roundedRect: rect, cornerRadius: radius).fill()

        let glyph = logo.glyph
        if let text = glyph.text {
            let fontSize = rect.height * (text.count > 1 ? 0.36 : 0.62)
            let attrs: [NSAttributedString.Key: Any] = [
                .font: UIFont.systemFont(ofSize: fontSize, weight: .heavy),
                .foregroundColor: UIColor.white,
            ]
            let s = NSAttributedString(string: text, attributes: attrs)
            let b = s.size()
            s.draw(at: CGPoint(x: rect.midX - b.width / 2, y: rect.midY - b.height / 2))
        } else if let name = glyph.symbol {
            let inset = rect.width * (logo == .trolley ? 0.26 : 0.2)
            let cfg = UIImage.SymbolConfiguration(pointSize: rect.height * 0.55, weight: .bold)
            if let sym = UIImage(systemName: name, withConfiguration: cfg)?.withTintColor(.white, renderingMode: .alwaysOriginal) {
                var target = rect.insetBy(dx: inset, dy: inset)
                if logo == .trolley { target = target.offsetBy(dx: 0, dy: rect.height * 0.08) }
                let aspect = sym.size.width / max(sym.size.height, 1)
                let w = min(target.width, target.height * aspect)
                let h = w / aspect
                sym.draw(in: CGRect(x: target.midX - w / 2, y: target.midY - h / 2, width: w, height: h))
            }
            if logo == .trolley {
                // Two trolley poles reaching up to the overhead wires.
                let p = UIBezierPath()
                p.lineWidth = max(1, rect.width * 0.07)
                p.lineCapStyle = .round
                p.move(to: CGPoint(x: rect.midX - rect.width * 0.08, y: rect.minY + rect.height * 0.36))
                p.addLine(to: CGPoint(x: rect.midX + rect.width * 0.12, y: rect.minY + rect.height * 0.14))
                p.move(to: CGPoint(x: rect.midX + rect.width * 0.06, y: rect.minY + rect.height * 0.36))
                p.addLine(to: CGPoint(x: rect.midX + rect.width * 0.26, y: rect.minY + rect.height * 0.14))
                UIColor.white.setStroke()
                p.stroke()
            }
        }
    }

    /// Icon key for a bus-type stop from its served modes.
    static func stopKey(for stop: Stop) -> String {
        if stop.id.hasPrefix("ktel:") { return "ktel" }
        if stop.modes.contains(.municipal) { return "municipal" }
        let bus = stop.modes.contains(.bus)
        let trolley = stop.modes.contains(.trolley)
        if bus && trolley { return "bus+trolley" }
        if trolley { return "trolley" }
        return "bus"
    }
}
