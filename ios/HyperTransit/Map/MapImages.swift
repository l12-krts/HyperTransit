import MapboxMaps
import UIKit

/// Map icons drawn at runtime (SDF so the map can tint them per line).
enum MapImages {
    /// Upward chevron, rotated by the vehicle's bearing.
    static let vehicleArrow: StyleImage = {
        let size = CGSize(width: 24, height: 24)
        let img = UIGraphicsImageRenderer(size: size).image { _ in
            let p = UIBezierPath()
            p.move(to: CGPoint(x: 12, y: 4))
            p.addLine(to: CGPoint(x: 19, y: 17))
            p.addLine(to: CGPoint(x: 12, y: 13.5))
            p.addLine(to: CGPoint(x: 5, y: 17))
            p.close()
            UIColor.black.setFill()
            p.fill()
        }
        return StyleImage(id: "vehicle-arrow", image: img, sdf: true)
    }()

    /// Chevron pointing along a route (to the right: line-placed icons follow the line's direction).
    static let routeArrow: StyleImage = {
        let size = CGSize(width: 12, height: 12)
        let img = UIGraphicsImageRenderer(size: size).image { _ in
            let p = UIBezierPath()
            p.move(to: CGPoint(x: 4.2, y: 2.8))
            p.addLine(to: CGPoint(x: 7.8, y: 6))
            p.addLine(to: CGPoint(x: 4.2, y: 9.2))
            p.lineWidth = 1.9
            p.lineCapStyle = .round
            p.lineJoinStyle = .round
            UIColor.white.setStroke()
            p.stroke()
        }
        return StyleImage(id: "route-arrow", image: img, sdf: false)
    }()

    static let bike: StyleImage = symbol("bicycle", id: "bike-glyph")
    static let ticket: StyleImage = symbol("ticket.fill", id: "ticket-glyph")
    static let elevator: StyleImage = symbol("arrow.up.arrow.down.square.fill", id: "elevator-glyph")

    private static func symbol(_ name: String, id: String) -> StyleImage {
        let cfg = UIImage.SymbolConfiguration(pointSize: 11, weight: .bold)
        let img = (UIImage(systemName: name, withConfiguration: cfg) ?? UIImage())
            .withTintColor(.black, renderingMode: .alwaysOriginal)
        return StyleImage(id: id, image: img, sdf: true)
    }
}
