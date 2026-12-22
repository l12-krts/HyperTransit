import CoreLocation
import SwiftUI

/// A long-pressed spot: its closest street number, directions, and saving it as a favorite,
/// Home or Work.
struct DroppedPinPage: View {
    @Environment(AppModel.self) private var model
    let pin: PlanEndpoint
    @State private var address: NearestAddress?
    @State private var loading = true

    /// What the spot is called once saved or used in directions.
    private var name: String { address?.street ?? pin.name }

    /// "38.01950, 24.00650", for spots without an address.
    private var coordinates: String { String(format: "%.5f, %.5f", pin.lat, pin.lon) }

    private var favorite: SavedPlace? { model.favoritePlace(at: pin.coordinate) }

    private var unsetKinds: [SavedPlace.Kind] {
        [.home, .work].filter { kind in !model.savedPlaces.contains { $0.kind == kind } }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Dropped pin").font(.title2.weight(.bold))
                    Group {
                        if loading {
                            Text(verbatim: "Street name 00 · Area").redacted(reason: .placeholder)
                        } else if let street = address?.street {
                            Text([street, address?.area].compactMap { $0 }.joined(separator: " · "))
                        } else {
                            Text([coordinates, address?.area].compactMap { $0 }.joined(separator: " · "))
                        }
                    }
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .textSelection(.enabled)
                }
                .padding(.top, 8)

                // Saving stores the street name with the place, so those buttons wait until it is
                // known. Directions only need the spot itself.
                GlassEffectContainer(spacing: 10) {
                    VStack(spacing: 10) {
                        HStack(spacing: 10) {
                            Button {
                                model.open(.plan(PlanEndpoint(name: name, lat: pin.lat, lon: pin.lon)))
                            } label: {
                                Label("Directions", systemImage: "arrow.triangle.turn.up.right.diamond.fill")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.white)
                                    .frame(maxWidth: .infinity, minHeight: 44)
                            }
                            .buttonStyle(.glassProminent)

                            Button(action: toggleFavorite) {
                                Image(systemName: favorite == nil ? "star" : "star.fill")
                                    .font(.body.weight(.semibold))
                                    .foregroundStyle(favorite == nil ? Color.primary : Color.yellow)
                                    .contentTransition(.symbolEffect(.replace))
                                    .frame(width: 44, height: 44)
                            }
                            .buttonStyle(.glass)
                            .disabled(loading)
                            .accessibilityLabel(favorite == nil ? Text("Add to Favorites") : Text("Remove from Favorites"))
                        }
                        if !unsetKinds.isEmpty {
                            HStack(spacing: 10) {
                                ForEach(unsetKinds, id: \.self) { kind in setButton(kind) }
                            }
                            .disabled(loading)
                        }
                    }
                }

                NearestStops(coordinate: pin.coordinate)

                if address != nil {
                    Text("© OpenStreetMap contributors")
                        .font(.caption2)
                        .foregroundStyle(.tertiary)
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 32)
        }
        .animation(.snappy, value: unsetKinds)
        .animation(.smooth, value: loading)
        .sheetHeader(String(localized: "Dropped pin"))
        .task {
            address = try? await APIClient.shared.nearestAddress(lat: pin.lat, lon: pin.lon, greek: Locale.prefersGreek)
            loading = false
        }
    }

    private func setButton(_ kind: SavedPlace.Kind) -> some View {
        Button {
            model.savePlace(kind, name: name, address: address?.area, coordinate: pin.coordinate)
        } label: {
            Label(kind == .home ? LocalizedStringKey("Set as Home") : LocalizedStringKey("Set as Work"), systemImage: kind == .home ? "house.fill" : "briefcase.fill")
                .font(.subheadline.weight(.semibold))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .frame(maxWidth: .infinity, minHeight: 40)
        }
        .buttonStyle(.glass)
        .transition(.scale(scale: 0.9).combined(with: .opacity))
    }

    private func toggleFavorite() {
        if let favorite {
            Haptics.soft()
            model.deletePlace(favorite)
        } else {
            model.savePlace(.favorite, name: name, address: address?.area, coordinate: pin.coordinate)
        }
    }
}
