import CoreLocation
import SwiftUI

/// Sheet root: `( Search )(U)` always on top; drag up for nearby departures, favorites,
/// recents and alerts. Typing swaps the panel for search results.
struct PanelView: View {
    @Environment(AppModel.self) private var model
    @State private var query = ""
    @FocusState private var searchFocused: Bool

    var body: some View {
        VStack(spacing: 0) {
            searchRow
                .padding(.horizontal, 16)
                .padding(.top, 12)
                .padding(.bottom, 12)

            if searchFocused || !query.isEmpty {
                SearchResultsView(query: query) {
                    query = ""
                    searchFocused = false
                }
                .transition(.opacity)
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 22) {
                        NearbyDeparturesSection()
                        FavoritesSection()
                        RecentsSection()
                        AlertsSection()
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 32)
                }
                .scrollBounceBehavior(.basedOnSize)
                .collapsedHidden()
                .transition(.opacity)
            }
        }
        .animation(.smooth(duration: 0.25), value: searchFocused)
        .onChange(of: searchFocused) { _, focused in
            if focused { withAnimation(.snappy) { model.detent = SheetDetent.large } }
        }
    }

    private var searchRow: some View {
        HStack(spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass")
                    .foregroundStyle(.secondary)
                TextField("Search stations, lines, places", text: $query)
                    .focused($searchFocused)
                    .submitLabel(.search)
                    .autocorrectionDisabled()
                if !query.isEmpty {
                    Button {
                        query = ""
                        Haptics.select()
                    } label: {
                        Image(systemName: "xmark.circle.fill").foregroundStyle(.tertiary)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(Text("Clear"))
                }
            }
            .padding(.horizontal, 14)
            .frame(height: 48)
            .glassEffect(.regular.interactive(), in: .capsule)

            if searchFocused {
                Button("Cancel") {
                    query = ""
                    searchFocused = false
                    withAnimation(.snappy) { model.detent = SheetDetent.collapsed }
                }
                .transition(.move(edge: .trailing).combined(with: .opacity))
            } else {
                Button { model.open(.profile) } label: {
                    Avatar(user: model.user, size: 48)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("Account"))
                .transition(.scale.combined(with: .opacity))
            }
        }
        .animation(.snappy, value: searchFocused)
    }
}

// MARK: - Nearby departures

private struct Board: Identifiable {
    let stop: Stop
    let arrivals: [Arrival]
    var id: String { stop.id }
}

private struct NearbyDeparturesSection: View {
    @Environment(AppModel.self) private var model
    @State private var boards: [Board] = []
    @State private var loading = true

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Nearby")
            Card {
                if loading && boards.isEmpty {
                    ProgressView().frame(maxWidth: .infinity).padding()
                } else if boards.isEmpty {
                    Text("No stops within walking distance")
                        .font(.subheadline).foregroundStyle(.secondary)
                        .padding(12)
                } else {
                    ForEach(boards) { board in
                        if board.id != boards.first?.id { Divider().padding(.leading, 12) }
                        CardRow { model.openStop(board.stop) } content: {
                            VStack(alignment: .leading, spacing: 6) {
                                HStack {
                                    Image(systemName: board.stop.isStation ? (board.stop.modes.first?.symbol ?? "tram.fill") : "bus.fill")
                                        .foregroundStyle(.secondary)
                                    Text(board.stop.displayName(greek: Locale.prefersGreek)).font(.subheadline.weight(.semibold))
                                    Spacer()
                                    if let here = model.location.coordinate {
                                        Text(DepartureFormat.distance(Geo.distance(here, board.stop.coordinate)))
                                            .font(.caption).foregroundStyle(.secondary)
                                    }
                                }
                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(spacing: 8) {
                                        ForEach(board.arrivals.prefix(4)) { a in
                                            HStack(spacing: 6) {
                                                if let line = model.catalog.line(a.line) { LineBadge(line, compact: true) }
                                                DepartureCountdown(date: a.date, live: a.isLive)
                                                    .font(.subheadline)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        .task(id: coarseLocation) { await load() }
    }

    /// Re-query only when the user moves ~100 m.
    private var coarseLocation: String {
        guard let c = model.location.coordinate else { return "none" }
        return "\((c.latitude * 1000).rounded()),\((c.longitude * 1000).rounded()),\(model.catalog.stops.count)"
    }

    private func load() async {
        guard let here = model.location.coordinate else { loading = false; return }
        let near = model.catalog.nearbyStops(to: here, radius: 600, limit: 12)
        // One board per distinct name (both sides of the street share a name).
        var seen = Set<String>()
        let picks = near.map(\.0).filter { seen.insert($0.name).inserted }.prefix(3)
        var result: [String: [Arrival]] = [:]
        await withTaskGroup(of: (String, [Arrival]).self) { group in
            for s in picks {
                let id = s.id
                group.addTask {
                    let d = try? await APIClient.shared.stop(id)
                    return (id, d?.arrivals ?? [])
                }
            }
            for await (id, arrivals) in group { result[id] = arrivals }
        }
        withAnimation(.smooth) {
            boards = picks.map { Board(stop: $0, arrivals: result[$0.id] ?? []) }
        }
        loading = false
    }
}

// MARK: - Favorites

private struct FavoritesSection: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Favorites")
            ScrollView(.horizontal, showsIndicators: false) {
                GlassEffectContainer(spacing: 10) {
                    HStack(spacing: 10) {
                        placeChip(.home, symbol: "house.fill", title: "Home")
                        placeChip(.work, symbol: "briefcase.fill", title: "Work")
                        ForEach(model.savedPlaces.filter { $0.kind == .favorite }) { p in
                            chip(symbol: "star.fill", title: Text(p.name)) { plan(to: p) }
                        }
                    }
                    .padding(.vertical, 2)
                }
            }

            let lines = model.favorites.filter { $0.kind == .line }.compactMap { model.catalog.line($0.ref) }
            let stops = model.favorites.filter { $0.kind == .stop }.compactMap { model.catalog.stop($0.ref) }
            if !lines.isEmpty || !stops.isEmpty {
                Card {
                    ForEach(lines) { line in
                        CardRow { model.openLine(line) } content: {
                            LineBadge(line)
                            Text(line.displayName(greek: Locale.prefersGreek)).lineLimit(1)
                            Spacer()
                            Image(systemName: "chevron.right").font(.footnote).foregroundStyle(.tertiary)
                        }
                    }
                    ForEach(stops) { stop in
                        CardRow { model.openStop(stop) } content: {
                            Image(systemName: stop.isStation ? "tram.fill.tunnel" : "bus.fill")
                                .frame(width: 34).foregroundStyle(.secondary)
                            Text(stop.displayName(greek: Locale.prefersGreek)).lineLimit(1)
                            Spacer()
                            Image(systemName: "chevron.right").font(.footnote).foregroundStyle(.tertiary)
                        }
                    }
                }
            }
        }
    }

    private func placeChip(_ kind: SavedPlace.Kind, symbol: String, title: LocalizedStringKey) -> some View {
        let saved = model.savedPlaces.first { $0.kind == kind }
        return chip(symbol: symbol, title: Text(title), dimmed: saved == nil) {
            if let saved { plan(to: saved) }
            else { model.open(.profile) }
        }
    }

    private func chip(symbol: String, title: Text, dimmed: Bool = false, action: @escaping () -> Void) -> some View {
        Button {
            Haptics.tap()
            action()
        } label: {
            Label { title.lineLimit(1) } icon: { Image(systemName: symbol) }
                .font(.subheadline.weight(.semibold))
                .padding(.horizontal, 14)
                .frame(height: 40)
                .opacity(dimmed ? 0.55 : 1)
        }
        .buttonStyle(.plain)
        .glassEffect(.regular.interactive(), in: .capsule)
    }

    private func plan(to p: SavedPlace) {
        model.open(.plan(PlanEndpoint(name: p.name, lat: p.lat, lon: p.lon)))
    }
}

// MARK: - Recents

private struct RecentsSection: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if !model.history.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Recents", trailing: AnyView(
                    Button("Clear") { model.clearHistory() }.font(.subheadline)
                ))
                Card {
                    ForEach(model.history.prefix(6)) { h in
                        CardRow { open(h) } content: {
                            Image(systemName: icon(h))
                                .frame(width: 34)
                                .foregroundStyle(.secondary)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(h.payload.title).lineLimit(1)
                                if let s = h.payload.subtitle {
                                    Text(s).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                                }
                            }
                            Spacer()
                        }
                    }
                }
            }
        }
    }

    private func icon(_ h: HistoryEntry) -> String {
        if h.kind == .trip { return "arrow.triangle.turn.up.right.diamond" }
        if h.payload.lineId != nil { return "point.topleft.down.to.point.bottomright.curvepath" }
        if h.payload.stopId != nil { return "mappin.circle" }
        return "clock.arrow.circlepath"
    }

    private func open(_ h: HistoryEntry) {
        let p = h.payload
        if let id = p.stopId, let s = model.catalog.stop(id) { model.openStop(s) }
        else if let id = p.lineId, let l = model.catalog.line(id) { model.openLine(l) }
        else if let lat = p.lat, let lon = p.lon {
            if let type = p.osmType, let osmId = p.osmId {
                model.openPlace(Place(id: "osm:\(type):\(osmId)", name: p.title, street: p.subtitle, area: nil, lat: lat, lon: lon, category: nil, osmType: type, osmId: osmId))
            } else {
                model.open(.plan(PlanEndpoint(name: p.title, lat: lat, lon: lon)))
            }
        }
    }
}

// MARK: - Alerts

private struct AlertsSection: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if !model.alerts.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Alerts", trailing: AnyView(
                    Button("See all") { model.open(.alerts) }.font(.subheadline)
                ))
                Card {
                    ForEach(model.alerts.prefix(2)) { a in
                        CardRow { model.open(.alerts) } content: {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .foregroundStyle(.orange)
                                .frame(width: 34)
                            Text(a.title).font(.subheadline).lineLimit(2)
                            Spacer(minLength: 0)
                        }
                    }
                }
            }
        }
    }
}
