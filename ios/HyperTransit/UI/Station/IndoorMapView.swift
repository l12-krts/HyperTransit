import CoreLocation
import MapboxMaps
import SwiftUI

/// Station indoor map from OSM (platforms, corridors, exits, lifts, escalators, ticket machines),
/// one level at a time.
struct IndoorMapView: View {
    @Environment(AppModel.self) private var model
    let stopId: String

    @State private var map: IndoorMap?
    @State private var level: String?
    @State private var error: String?
    @State private var viewport: Viewport = .styleDefault

    var body: some View {
        ZStack(alignment: .topTrailing) {
            if let map {
                Map(viewport: $viewport) {
                    GeoJSONSource(id: "indoor").data(.featureCollection(features(map)))
                    FillLayer(id: "indoor-areas", source: "indoor")
                        .filter(Exp(.eq) { Exp(.geometryType); "Polygon" })
                        .fillColor(Exp(.match) {
                            Exp(.get) { "kind" }
                            "platform"; "#5AC8FA"
                            "corridor"; "#D1D1D6"
                            "room"; "#E5E5EA"
                            "#F2F2F7"
                        })
                        .fillOpacity(0.85)
                        .fillOutlineColor(.systemGray)
                    LineLayer(id: "indoor-lines", source: "indoor")
                        .filter(Exp(.eq) { Exp(.geometryType); "LineString" })
                        .lineColor(Exp(.match) {
                            Exp(.get) { "kind" }
                            "platform"; "#007AFF"
                            "stairs"; "#8E8E93"
                            "escalator"; "#34C759"
                            "#AEAEB2"
                        })
                        .lineWidth(Exp(.match) { Exp(.get) { "kind" }; "platform"; 6; 3 })
                        .lineCap(.round)
                    CircleLayer(id: "indoor-points", source: "indoor")
                        .filter(Exp(.eq) { Exp(.geometryType); "Point" })
                        .circleRadius(7)
                        .circleColor(Exp(.match) {
                            Exp(.get) { "kind" }
                            "entrance"; "#34C759"
                            "elevator"; "#007AFF"
                            "ticket"; "#FF9500"
                            "validator"; "#FF9500"
                            "toilets"; "#AF52DE"
                            "#8E8E93"
                        })
                        .circleStrokeColor(.white)
                        .circleStrokeWidth(2)
                        .circleEmissiveStrength(1)
                    SymbolLayer(id: "indoor-labels", source: "indoor")
                        .minZoom(17)
                        .textField(Exp(.coalesce) { Exp(.get) { "name" }; Exp(.get) { "ref" }; "" })
                        .textSize(11)
                        .textOffset(x: 0, y: 1.2)
                        .textHaloColor(.white)
                        .textHaloWidth(1.2)
                }
                .mapStyle(.standard(lightPreset: .day, showPointOfInterestLabels: false, showTransitLabels: true, show3dObjects: false))
                .ignoresSafeArea(edges: .bottom)

                if map.levels.count > 1 {
                    levelPicker(map)
                        .padding(12)
                }
                legend
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
                    .padding(12)
            } else if let error {
                ContentUnavailableView("No indoor map", systemImage: "square.stack.3d.up.slash", description: Text(error))
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .navigationTitle(map.map { Locale.prefersGreek ? $0.station.name : ($0.station.nameEn ?? $0.station.name) } ?? String(localized: "Indoor"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                InfoTip(text: "Indoor data from OpenStreetMap contributors")
            }
        }
        .task { await load() }
        .sensoryFeedback(.selection, trigger: level)
    }

    private func levelPicker(_ map: IndoorMap) -> some View {
        GlassEffectContainer(spacing: 6) {
            VStack(spacing: 6) {
                ForEach(map.levels, id: \.self) { l in
                    Button {
                        withAnimation(.snappy) { level = l }
                    } label: {
                        Text(map.levelLabels[l] ?? levelName(l))
                            .font(.footnote.weight(.semibold))
                            .frame(minWidth: 44, minHeight: 36)
                    }
                    .buttonStyle(.plain)
                    .glassEffect(level == l ? .regular.tint(.accentColor).interactive() : .regular.interactive(), in: .capsule)
                    .foregroundStyle(level == l ? .white : .primary)
                }
            }
        }
    }

    private var legend: some View {
        HStack(spacing: 10) {
            legendDot("#34C759", "Exit")
            legendDot("#007AFF", "Lift")
            legendDot("#FF9500", "Tickets")
        }
        .font(.caption2)
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .glassEffect(.regular, in: .capsule)
    }

    private func legendDot(_ hex: String, _ title: LocalizedStringKey) -> some View {
        HStack(spacing: 4) {
            Circle().fill(Color(hex: hex)).frame(width: 8, height: 8)
            Text(title)
        }
    }

    /// "-2" → "B2", "0" → "G", "1" → "1".
    private func levelName(_ l: String) -> String {
        guard let n = Double(l) else { return l }
        if n == 0 { return "G" }
        return n < 0 ? "B\(Int(-n))" : "\(Int(n))"
    }

    private func features(_ map: IndoorMap) -> FeatureCollection {
        FeatureCollection(features: map.features.compactMap { f in
            // Features without a level show on every level (entrances at street, lifts spanning).
            if let level, let fl = f.properties.level, !fl.split(separator: ";").map({ $0.trimmingCharacters(in: .whitespaces) }).contains(level) {
                return nil
            }
            let geometry: Geometry
            switch f.geometry.coordinates {
            case .point(let p) where p.count >= 2:
                geometry = .point(Point(.init(latitude: p[1], longitude: p[0])))
            case .line(let l):
                geometry = .lineString(LineString(l.compactMap { $0.count >= 2 ? .init(latitude: $0[1], longitude: $0[0]) : nil }))
            case .polygon(let rings):
                geometry = .polygon(Polygon(rings.map { $0.compactMap { $0.count >= 2 ? .init(latitude: $0[1], longitude: $0[0]) : nil } }))
            default:
                return nil
            }
            var out = Feature(geometry: geometry)
            out.properties = [
                "kind": .string(f.properties.kind),
                "name": f.properties.name.map { JSONValue.string($0) },
                "ref": f.properties.ref.map { JSONValue.string($0) },
            ]
            return out
        })
    }

    private func load() async {
        do {
            let m = try await APIClient.shared.indoor(stop: stopId)
            if m.features.isEmpty {
                error = String(localized: "OpenStreetMap has no indoor data here yet")
                return
            }
            map = m
            // Start on the platform level if we can find it, else the deepest level.
            level = m.features.first { $0.properties.kind == "platform" }?.properties.level ?? m.levels.last
            viewport = .camera(center: .init(latitude: m.station.lat, longitude: m.station.lon), zoom: 17.6, bearing: 0, pitch: 0)
        } catch {
            self.error = error.localizedDescription
        }
    }
}
