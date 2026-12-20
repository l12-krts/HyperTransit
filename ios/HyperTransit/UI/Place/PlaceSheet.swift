import CoreLocation
import SwiftUI

/// A place from search: title, street, directions, OSM details and photos when tagged.
struct PlaceSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    let place: Place
    @State private var details: PlaceDetails?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(place.name).font(.title2.weight(.bold))
                    Text([place.street, place.area].compactMap { $0 }.joined(separator: " · "))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
                .padding(.top, 8)

                GlassEffectContainer(spacing: 10) {
                    HStack(spacing: 10) {
                        Button {
                            model.open(.plan(PlanEndpoint(name: place.name, lat: place.lat, lon: place.lon)))
                        } label: {
                            Label("Directions", systemImage: "arrow.triangle.turn.up.right.diamond.fill")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.white)
                                .frame(maxWidth: .infinity, minHeight: 44)
                        }
                        .buttonStyle(.glassProminent)

                        Menu {
                            Button { model.savePlace(.home, name: place.name, address: place.street, coordinate: place.coordinate) } label: { Label("Set as Home", systemImage: "house") }
                            Button { model.savePlace(.work, name: place.name, address: place.street, coordinate: place.coordinate) } label: { Label("Set as Work", systemImage: "briefcase") }
                            Button { model.savePlace(.favorite, name: place.name, address: place.street, coordinate: place.coordinate) } label: { Label("Add to Favorites", systemImage: "star") }
                        } label: {
                            Image(systemName: "plus")
                                .font(.body.weight(.semibold))
                                .frame(width: 44, height: 44)
                        }
                        .buttonStyle(.glass)
                        .accessibilityLabel(Text("Save"))
                    }
                }

                if let images = details?.images.filter({ $0.hasPrefix("http") }), !images.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach(images, id: \.self) { s in
                                AsyncImage(url: URL(string: s)) { phase in
                                    switch phase {
                                    case .success(let img): img.resizable().scaledToFill()
                                    default: Rectangle().fill(.quaternary)
                                    }
                                }
                                .frame(width: 240, height: 160)
                                .clipShape(.rect(cornerRadius: 20, style: .continuous))
                            }
                        }
                    }
                    .scrollClipDisabled()
                }

                if let t = details?.tags {
                    Card {
                        if let h = t.openingHours { detailRow("clock", h) }
                        if let p = t.phone {
                            detailRow("phone", p) { if let u = URL(string: "tel:\(p.filter { !$0.isWhitespace })") { openURL(u) } }
                        }
                        if let w = t.website, let url = URL(string: w) {
                            detailRow("safari", url.host() ?? w) { openURL(url) }
                        }
                        if let wc = t.wheelchair {
                            detailRow("figure.roll", wc == "yes" ? String(localized: "Wheelchair accessible") : wc == "limited" ? String(localized: "Limited access") : String(localized: "Not accessible"))
                        }
                        if let c = t.cuisine { detailRow("fork.knife", c.replacingOccurrences(of: ";", with: ", ").capitalized) }
                    }
                    if let d = t.description {
                        Text(d).font(.subheadline).foregroundStyle(.secondary)
                    }
                }

                NearestStops(coordinate: place.coordinate)

                HStack(spacing: 4) {
                    Text("© OpenStreetMap contributors")
                    InfoTip(text: "Details come from OpenStreetMap")
                }
                .font(.caption2)
                .foregroundStyle(.tertiary)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 32)
        }
        .sheetHeader(place.name)
        .task { details = try? await APIClient.shared.placeDetails(osmType: place.osmType, osmId: place.osmId) }
    }

    private func detailRow(_ symbol: String, _ text: String, action: (() -> Void)? = nil) -> some View {
        CardRow { action?() } content: {
            Image(systemName: symbol).frame(width: 28).foregroundStyle(.tint)
            Text(text).font(.subheadline).foregroundStyle(action == nil ? Color.primary : Color.accentColor)
            Spacer(minLength: 0)
        }
        .disabled(action == nil)
    }
}

/// The closest stops to a coordinate, tappable.
struct NearestStops: View {
    @Environment(AppModel.self) private var model
    let coordinate: CLLocationCoordinate2D

    var body: some View {
        let near = model.catalog.nearbyStops(to: coordinate, radius: 400, limit: 4)
        if !near.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Nearest stops")
                Card {
                    ForEach(near, id: \.0.id) { item in
                        let (stop, dist) = item
                        CardRow { model.openStop(stop) } content: {
                            Image(systemName: stop.isStation ? "tram.fill.tunnel" : "bus.fill").frame(width: 28).foregroundStyle(.secondary)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(stop.displayName(greek: Locale.prefersGreek)).font(.subheadline)
                                FlowBadges(lines: stop.lines.prefix(8).compactMap { model.catalog.line($0) })
                            }
                            Spacer()
                            Text(DepartureFormat.distance(dist)).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
    }
}
