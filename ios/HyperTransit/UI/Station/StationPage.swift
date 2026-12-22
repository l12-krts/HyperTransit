import CoreLocation
import SwiftUI

/// Rail station full page: live board, exits & accessibility, connections, facilities, indoor map.
struct StationPage: View {
    @Environment(AppModel.self) private var model
    let stopId: String

    @State private var detail: StopDetail?
    @State private var indoor: IndoorMap?
    @State private var points: [PointOfService] = []
    @State private var bikes: [BikeStation] = []

    private var stop: Stop? { detail?.stop ?? model.catalog.stop(stopId) }
    private var greek: Bool { Locale.prefersGreek }
    private var allLines: [String] {
        var seen = Set<String>()
        return ((stop?.lines ?? []) + siblingIds.flatMap { model.catalog.stop($0)?.lines ?? [] }).filter { seen.insert($0).inserted }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                header
                DeparturesBoard(arrivals: detail?.arrivals ?? [], loading: detail == nil)
                exitsSection
                connectionsSection
                facilitiesSection
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 40)
        }
        .sheetHeader(stop?.displayName(greek: greek) ?? "") {
            GlassIconButton(symbol: model.isFavorite(.stop, stopId) ? "star.fill" : "star", label: "Favorite", size: 44) {
                model.toggleFavorite(.stop, stopId)
            }
        }
        .task { await refreshLoop() }
        .task { await loadExtras() }
    }

    // MARK: Header

    private var header: some View {
        VStack(alignment: .leading, spacing: 12) {
            // Wraps: an interchange can have more lines than fit on one row.
            FlowLayout(spacing: 6) {
                ForEach(allLines, id: \.self) { id in
                    if let l = model.catalog.line(id) { LineBadge(l) }
                }
            }
            Text(stop?.displayName(greek: greek) ?? "")
                .font(.largeTitle.weight(.bold))
            if let alt = greek ? stop?.nameEn : stop?.name, alt != stop?.displayName(greek: greek) {
                Text(alt).font(.title3).foregroundStyle(.secondary)
            }
            GlassEffectContainer(spacing: 10) {
                HStack(spacing: 10) {
                    actionButton("Directions", symbol: "arrow.triangle.turn.up.right.diamond.fill", prominent: true) {
                        if let s = stop { model.open(.plan(PlanEndpoint(name: s.displayName(greek: greek), lat: s.lat, lon: s.lon))) }
                    }
                    actionButton("Indoor", symbol: "square.stack.3d.up.fill") {
                        model.open(.indoor(stopId))
                    }
                }
            }
        }
        .padding(.top, 8)
    }

    @ViewBuilder
    private func actionButton(_ title: LocalizedStringKey, symbol: String, prominent: Bool = false, action: @escaping () -> Void) -> some View {
        let button = Button {
            Haptics.tap()
            action()
        } label: {
            Label(title, systemImage: symbol)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(prominent ? AnyShapeStyle(.white) : AnyShapeStyle(.tint))
                .frame(maxWidth: .infinity)
                .frame(height: 44)
        }
        if prominent { button.buttonStyle(.glassProminent) } else { button.buttonStyle(.glass) }
    }

    // MARK: Exits & accessibility

    private var exits: [IndoorFeature] { indoor?.features.filter { $0.properties.kind == "entrance" } ?? [] }
    private var lifts: [IndoorFeature] { indoor?.features.filter { $0.properties.kind == "elevator" } ?? [] }
    private var escalators: [IndoorFeature] { indoor?.features.filter { $0.properties.kind == "escalator" } ?? [] }
    private var nearbyLifts: [PointOfService] {
        guard let s = stop else { return [] }
        return points.filter { $0.kind == .elevator && Geo.distance(s.coordinate, .init(latitude: $0.lat, longitude: $0.lon)) < 400 }
    }

    @ViewBuilder private var exitsSection: some View {
        if !exits.isEmpty || !lifts.isEmpty || !nearbyLifts.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Exits & accessibility")
                Card {
                    ForEach(exits.prefix(8)) { e in
                        infoRow(symbol: "door.left.hand.open", title: e.properties.name ?? e.properties.ref.map { String(localized: "Exit \($0)") } ?? String(localized: "Exit"))
                    }
                    if !lifts.isEmpty || !nearbyLifts.isEmpty {
                        infoRow(symbol: "figure.roll", title: String(localized: "\(lifts.count + nearbyLifts.count) lifts"), detail: nearbyLifts.first?.note)
                    }
                    if !escalators.isEmpty {
                        infoRow(symbol: "escalator", title: String(localized: "\(escalators.count) escalators"))
                    }
                }
            }
        }
    }

    // MARK: Connections

    private struct Connection: Identifiable {
        let stop: Stop
        let lines: [Line]
        var id: String { stop.id }
    }

    private var nearbyConnections: [Connection] {
        guard let s = stop else { return [] }
        let own = Set(s.lines)
        return model.catalog.nearbyStops(to: s.coordinate, radius: 250, limit: 20)
            .map(\.0)
            .filter { $0.id != s.id }
            .compactMap { st -> Connection? in
                let ls = st.lines.filter { !own.contains($0) }.compactMap { model.catalog.line($0) }
                return ls.isEmpty ? nil : Connection(stop: st, lines: ls)
            }
    }

    @ViewBuilder private var connectionsSection: some View {
        let conns = nearbyConnections
        if !conns.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Connections")
                Card {
                    ForEach(conns.prefix(6)) { c in
                        let st = c.stop, ls = c.lines
                        CardRow { model.openStop(st) } content: {
                            Image(systemName: st.isStation ? "tram.fill" : "bus.fill")
                                .frame(width: 30).foregroundStyle(.secondary)
                            VStack(alignment: .leading, spacing: 4) {
                                Text(st.displayName(greek: greek)).font(.subheadline)
                                FlowBadges(lines: Array(ls.prefix(10)))
                            }
                            Spacer(minLength: 0)
                        }
                    }
                }
            }
        }
    }

    // MARK: Facilities

    @ViewBuilder private var facilitiesSection: some View {
        let ticketMachines = indoor?.features.filter { $0.properties.kind == "ticket" }.count ?? 0
        let toilets = indoor?.features.filter { $0.properties.kind == "toilets" }.count ?? 0
        let sales = salesPoints
        if ticketMachines + toilets > 0 || !sales.isEmpty || !bikes.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionTitle(title: "Facilities")
                Card {
                    if ticketMachines > 0 { infoRow(symbol: "ticket", title: String(localized: "\(ticketMachines) ticket machines")) }
                    if toilets > 0 { infoRow(symbol: "toilet", title: String(localized: "Toilets")) }
                    ForEach(sales.prefix(2)) { p in
                        infoRow(symbol: p.kind == .card ? "person.text.rectangle" : "storefront", title: p.name, detail: p.note)
                    }
                    ForEach(bikes.prefix(2)) { b in
                        infoRow(symbol: "bicycle", title: b.name, detail: [b.scheme, b.availability].compactMap(\.self).joined(separator: " · "))
                    }
                }
            }
        }
    }

    private var salesPoints: [PointOfService] {
        guard let s = stop else { return [] }
        return points
            .filter { $0.kind != .elevator }
            .map { ($0, Geo.distance(s.coordinate, .init(latitude: $0.lat, longitude: $0.lon))) }
            .filter { $0.1 < 300 }
            .sorted { $0.1 < $1.1 }
            .map(\.0)
    }

    private func infoRow(symbol: String, title: String, detail: String? = nil) -> some View {
        HStack(spacing: 12) {
            Image(systemName: symbol).frame(width: 30).foregroundStyle(.tint)
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(.subheadline)
                if let detail { Text(detail).font(.caption).foregroundStyle(.secondary).lineLimit(2) }
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
    }

    // MARK: Loading

    /// Co-located stations of other operators (e.g. Larissis metro + Proastiakos "Αθήνα").
    private var siblingIds: [String] {
        guard let s = model.catalog.stop(stopId) else { return [] }
        return model.catalog.nearbyStops(to: s.coordinate, radius: 180, limit: 10)
            .map(\.0)
            .filter { $0.isStation && $0.id != stopId }
            .map(\.id)
    }

    private func refreshLoop() async {
        let ids = [stopId] + siblingIds
        while !Task.isCancelled {
            var merged: [Arrival] = []
            var primary: Stop?
            await withTaskGroup(of: (String, StopDetail?).self) { group in
                for id in ids { group.addTask { (id, try? await APIClient.shared.stop(id)) } }
                for await (id, d) in group {
                    merged += d?.arrivals ?? []
                    if id == stopId { primary = d?.stop }
                }
            }
            let combined = StopDetail(stop: primary ?? model.catalog.stop(stopId), arrivals: merged.sorted { $0.at < $1.at })
            withAnimation(.smooth) { detail = combined }
            try? await Task.sleep(for: .seconds(20))
        }
    }

    private func loadExtras() async {
        async let i = try? APIClient.shared.indoor(stop: stopId)
        async let p = try? APIClient.shared.pointsOfService()
        async let b = try? APIClient.shared.bikes()
        indoor = await i
        points = await p ?? []
        if let s = stop {
            bikes = (await b ?? []).filter { Geo.distance(s.coordinate, .init(latitude: $0.lat, longitude: $0.lon)) < 400 }
        }
    }
}

/// Wrapping row of line badges.
struct FlowBadges: View {
    let lines: [Line]
    var body: some View {
        FlowLayout(spacing: 4, lineSpacing: 4) {
            ForEach(lines) { LineBadge($0, compact: true) }
        }
    }
}

/// Live departures grouped by line + direction.
struct DeparturesBoard: View {
    @Environment(AppModel.self) private var model
    let arrivals: [Arrival]
    let loading: Bool

    private struct DepartureGroup: Identifiable {
        let line: String
        let headsign: String
        let times: [Arrival]
        var id: String { "\(line)|\(headsign)" }
    }

    private func groups(within minutes: Double) -> [DepartureGroup] {
        let horizon = Date().addingTimeInterval(minutes * 60).timeIntervalSince1970
        let soon = arrivals.filter { $0.at < horizon && $0.at > Date().timeIntervalSince1970 - 30 }
        let grouped = Dictionary(grouping: soon) { "\($0.line)|\($0.headsign ?? "")" }
        return grouped.map { key, value in
            let parts = key.split(separator: "|", maxSplits: 1).map(String.init)
            return DepartureGroup(line: parts[0], headsign: parts.count > 1 ? parts[1] : "", times: value.sorted { $0.at < $1.at })
        }
        .sorted { ($0.times.first?.at ?? 0) < ($1.times.first?.at ?? 0) }
    }

    var body: some View {
        let soon = groups(within: 90)
        // A KTEL or municipal stop can go hours without a bus: then the next ones show, with their time.
        let shown = soon.isEmpty ? groups(within: 24 * 60) : soon
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Departures", trailing: AnyView(VehicleKindLegend()))
            Card {
                if loading {
                    ProgressView().frame(maxWidth: .infinity).padding()
                } else {
                    if soon.isEmpty {
                        Text("No departures in the next 90 min")
                            .font(.subheadline).foregroundStyle(.secondary).padding(12)
                    }
                    ForEach(shown) { g in
                        let line = model.catalog.line(g.line)
                        CardRow {
                            if let line { model.openLine(line) }
                        } content: {
                            if let line { LineBadge(line) }
                            VStack(alignment: .leading, spacing: 2) {
                                Text(g.headsign.isEmpty ? (line?.displayName(greek: Locale.prefersGreek) ?? "") : g.headsign)
                                    .font(.subheadline.weight(.medium))
                                    .lineLimit(1)
                                HStack(spacing: 8) {
                                    ForEach(g.times.dropFirst().prefix(2)) { a in
                                        HStack(spacing: 3) {
                                            VehicleKindDot(isGPS: a.isLive, color: line?.tint ?? .accentColor, size: 6)
                                            Text(a.date, style: .time)
                                        }
                                    }
                                }
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            }
                            Spacer(minLength: 4)
                            if let first = g.times.first {
                                HStack(spacing: 6) {
                                    VehicleKindDot(isGPS: first.isLive, color: line?.tint ?? .accentColor, size: 8)
                                    DepartureCountdown(date: first.date, live: first.isLive)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/// Bus stop: compact board + directions.
struct StopView: View {
    @Environment(AppModel.self) private var model
    let stopId: String
    @State private var detail: StopDetail?

    private var stop: Stop? { detail?.stop ?? model.catalog.stop(stopId) }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(stop?.displayName(greek: Locale.prefersGreek) ?? "")
                            .font(.title2.weight(.bold))
                        if let code = stop?.code {
                            Text("Stop \(code)").font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                    Spacer()
                    Button {
                        if let s = stop { model.open(.plan(PlanEndpoint(name: s.displayName(greek: Locale.prefersGreek), lat: s.lat, lon: s.lon))) }
                    } label: {
                        Image(systemName: "arrow.triangle.turn.up.right.diamond.fill")
                            .foregroundStyle(.white)
                            .frame(width: 40, height: 40)
                    }
                    .buttonStyle(.glassProminent)
                    .accessibilityLabel(Text("Directions"))
                }
                .padding(.top, 8)
                DeparturesBoard(arrivals: detail?.arrivals ?? [], loading: detail == nil)
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 32)
        }
        .sheetHeader(stop?.displayName(greek: Locale.prefersGreek) ?? "") {
            GlassIconButton(symbol: model.isFavorite(.stop, stopId) ? "star.fill" : "star", label: "Favorite", size: 44) {
                model.toggleFavorite(.stop, stopId)
            }
        }
        .task {
            while !Task.isCancelled {
                if let d = try? await APIClient.shared.stop(stopId) { withAnimation(.smooth) { detail = d } }
                try? await Task.sleep(for: .seconds(20))
            }
        }
    }
}
