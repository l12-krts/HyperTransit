import CoreLocation
import SwiftUI

/// From / to, depart-at / arrive-by, mode filters, bike + transit; results from MOTIS.
struct TripPlannerView: View {
    @Environment(AppModel.self) private var model
    @State private var from: PlanEndpoint?
    @State private var to: PlanEndpoint?
    @State private var options = APIClient.PlanOptions()
    @State private var leaveNow = true
    @State private var when = Date()
    @State private var result: PlanResult?
    @State private var loading = false
    @State private var error: String?
    @State private var picking: Field?

    enum Field: Identifiable { case from, to; var id: Self { self } }

    init(destination: PlanEndpoint?) {
        // Known from the start: setting it once the page is up would restart the first search.
        _to = State(initialValue: destination)
    }

    var body: some View {
        List {
            Section {
                // One row holds both ends: on the section, the swap button would show up in each row.
                VStack(spacing: 10) {
                    endpointRow(symbol: "circle.fill", tint: .blue, label: "From", value: from?.name ?? String(localized: "My Location")) { picking = .from }
                    Divider().padding(.leading, 32).padding(.trailing, 60)
                    endpointRow(symbol: "mappin.circle.fill", tint: .red, label: "To", value: to?.name ?? String(localized: "Choose destination")) { picking = .to }
                }
                .padding(.vertical, 4)
                .overlay(alignment: .trailing) {
                    Button {
                        Haptics.tap()
                        let f = from ?? currentLocation
                        from = to
                        to = f
                    } label: {
                        Image(systemName: "arrow.up.arrow.down").font(.footnote.weight(.bold)).frame(width: 34, height: 34)
                    }
                    .buttonStyle(.glass)
                    .accessibilityLabel(Text("Swap"))
                }
            }

            Section {
                Picker("When", selection: $leaveNow) {
                    Text("Leave now").tag(true)
                    Text("Schedule").tag(false)
                }
                .pickerStyle(.segmented)
                if !leaveNow {
                    Picker("Mode", selection: $options.arriveBy) {
                        Text("Depart at").tag(false)
                        Text("Arrive by").tag(true)
                    }
                    DatePicker("Time", selection: $when, in: Date().addingTimeInterval(-3600)..., displayedComponents: [.date, .hourAndMinute])
                }
                modeFilters
                Toggle(isOn: $options.bike) {
                    HStack {
                        Label("Shared bike legs", systemImage: "bicycle")
                        InfoTip(text: "Ride shared bikes to or from stops")
                    }
                }
            }

            if loading {
                Section { ProgressView().frame(maxWidth: .infinity) }
            } else if let error {
                Section { Text(error).foregroundStyle(.secondary) }
            } else if let result {
                Section {
                    if result.itineraries.isEmpty {
                        Text("No routes found").foregroundStyle(.secondary)
                    }
                    ForEach(result.itineraries) { it in
                        Button { openItinerary(it) } label: { ItineraryRow(itinerary: it) }
                            .tint(.primary)
                    }
                } header: {
                    HStack {
                        Text("Routes")
                        if result.planner != "motis" { InfoTip(text: "Backup planner — filters may not apply") }
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .sheetHeader(String(localized: "Directions"))
        .sheet(item: $picking) { field in
            EndpointPicker { picked in
                if field == .from { from = picked } else { to = picked }
                picking = nil
            }
            .presentationDetents([.large])
        }
        .task(id: planKey) { await plan() }
    }

    private var currentLocation: PlanEndpoint? {
        model.location.coordinate.map { PlanEndpoint(name: String(localized: "My Location"), lat: $0.latitude, lon: $0.longitude) }
    }

    /// Search again when any of this changes, including the first location fix.
    private var planKey: String {
        let start = from == nil ? "here:\(currentLocation != nil)" : ""
        return "\(start)|\(from?.lat ?? 0),\(from?.lon ?? 0)|\(to?.lat ?? 0),\(to?.lon ?? 0)|\(leaveNow)|\(when.timeIntervalSince1970)|\(options.hashValue)"
    }

    private var modeFilters: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach([Mode.metro, .tram, .suburban, .bus, .trolley], id: \.self) { m in
                    let excluded = !options.modes.isEmpty && !options.modes.contains(m)
                    Button {
                        Haptics.select()
                        toggle(m)
                    } label: {
                        Label { Text(m.title) } icon: { Image(systemName: m.symbol) }
                            .font(.footnote.weight(.semibold))
                            .padding(.horizontal, 12)
                            .frame(height: 34)
                            .opacity(excluded ? 0.4 : 1)
                    }
                    .buttonStyle(.plain)
                    .glassEffect(excluded ? .regular.interactive() : .regular.tint(.accentColor.opacity(0.25)).interactive(), in: .capsule)
                }
            }
        }
        .listRowInsets(.init(top: 8, leading: 12, bottom: 8, trailing: 12))
    }

    /// Empty set = all modes. Tapping excludes/includes a mode.
    private func toggle(_ m: Mode) {
        let all: Set<Mode> = [.metro, .tram, .suburban, .bus, .trolley]
        var current = options.modes.isEmpty ? all : options.modes
        if current.contains(m) { current.remove(m) } else { current.insert(m) }
        if current.isEmpty { current = all }
        options.modes = current == all ? [] : current
    }

    private func endpointRow(symbol: String, tint: Color, label: LocalizedStringKey, value: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: symbol).foregroundStyle(tint).frame(width: 20)
                VStack(alignment: .leading, spacing: 1) {
                    Text(label).font(.caption).foregroundStyle(.secondary)
                    Text(value).lineLimit(1)
                }
                Spacer(minLength: 60)
            }
            .contentShape(.rect)
        }
        // Plain: each half of the shared row takes its own taps.
        .buttonStyle(.plain)
    }

    private func plan() async {
        guard let to, let from = from ?? currentLocation else {
            loading = false
            guard to != nil else { return }
            error = String(localized: "Waiting for your location…")
            return
        }
        loading = true
        error = nil
        var opts = options
        opts.time = leaveNow ? nil : when
        if leaveNow { opts.arriveBy = false }
        do {
            let r = try await APIClient.shared.plan(from: (from.lat, from.lon), to: (to.lat, to.lon), options: opts)
            guard !Task.isCancelled else { return }
            withAnimation(.smooth) { result = r }
        } catch {
            // Replaced by a newer search, which owns the page's state from here on.
            guard !Task.isCancelled else { return }
            self.error = error.localizedDescription
        }
        loading = false
    }

    private func openItinerary(_ it: Itinerary) {
        let dest = to?.name ?? ""
        model.recordTrip(.init(title: dest, subtitle: from?.name, lat: to?.lat, lon: to?.lon))
        model.open(.itinerary(it, destination: dest), detent: SheetDetent.medium)
    }
}

/// One route option: leg strip + times.
struct ItineraryRow: View {
    let itinerary: Itinerary

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Text(DepartureFormat.duration(itinerary.durationSec))
                    .font(.title3.weight(.semibold))
                Spacer()
                Text("\(itinerary.departDate.formatted(date: .omitted, time: .shortened)) – \(itinerary.arriveDate.formatted(date: .omitted, time: .shortened))")
                    .font(.subheadline.monospacedDigit())
                    .foregroundStyle(.secondary)
            }
            LegStrip(legs: itinerary.legs)
            HStack(spacing: 10) {
                if let first = itinerary.rideLegs.first {
                    Text("Leaves \(first.departDate.formatted(date: .omitted, time: .shortened))")
                    if first.realtime { VehicleKindDot(isGPS: true, color: .green, size: 6) }
                }
                Label(DepartureFormat.distance(Double(itinerary.walkM)), systemImage: "figure.walk")
            }
            .font(.caption)
            .foregroundStyle(.secondary)
        }
        .padding(.vertical, 4)
    }
}

/// Compact sequence of walk / line badges.
struct LegStrip: View {
    let legs: [Leg]
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 4) {
                ForEach(Array(legs.enumerated()), id: \.offset) { i, leg in
                    if i > 0 { Image(systemName: "chevron.compact.right").font(.caption).foregroundStyle(.tertiary) }
                    switch leg.kind {
                    case .walk:
                        HStack(spacing: 2) {
                            Image(systemName: "figure.walk")
                            Text("\(max(1, Int((leg.arriveAt - leg.departAt) / 60)))").font(.caption2)
                        }
                        .foregroundStyle(.secondary)
                    case .bike:
                        Image(systemName: "bicycle").foregroundStyle(.green)
                    case .ride:
                        HStack(spacing: 3) {
                            Image(systemName: leg.transitMode?.symbol ?? "bus.fill").font(.caption)
                            LineBadge(label: leg.lineLabel ?? "?", color: leg.tint, text: leg.textColor.map { Color(hex: $0) } ?? .white, compact: true)
                        }
                    }
                }
            }
        }
    }
}

/// Pick an endpoint: my location, saved places, or search.
struct EndpointPicker: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let onPick: (PlanEndpoint) -> Void
    @State private var query = ""
    @State private var places: [Place] = []

    var body: some View {
        NavigationStack {
            List {
                if query.isEmpty {
                    if let c = model.location.coordinate {
                        Button { onPick(.init(name: String(localized: "My Location"), lat: c.latitude, lon: c.longitude)) } label: {
                            Label("My Location", systemImage: "location.fill")
                        }
                    }
                    ForEach(model.savedPlaces) { p in
                        Button { onPick(.init(name: p.name, lat: p.lat, lon: p.lon)) } label: {
                            Label(p.name, systemImage: p.kind == .home ? "house.fill" : p.kind == .work ? "briefcase.fill" : "star.fill")
                        }
                    }
                } else {
                    let r = model.catalog.search(query, near: model.location.coordinate)
                    ForEach(r.stations + r.stops.prefix(5)) { s in
                        Button { onPick(.init(name: s.displayName(greek: Locale.prefersGreek), lat: s.lat, lon: s.lon)) } label: {
                            Label(s.displayName(greek: Locale.prefersGreek), systemImage: s.isStation ? "tram.fill" : "bus.fill")
                        }
                    }
                    ForEach(places) { p in
                        Button { onPick(.init(name: p.name, lat: p.lat, lon: p.lon)) } label: {
                            Label { VStack(alignment: .leading) { Text(p.name); if let s = p.street { Text(s).font(.caption).foregroundStyle(.secondary) } } } icon: { Image(systemName: "mappin.circle.fill") }
                        }
                    }
                }
            }
            .tint(.primary)
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search")
            .navigationTitle("Choose")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            .task(id: query) {
                guard query.count >= 3 else { places = []; return }
                try? await Task.sleep(for: .milliseconds(350))
                guard !Task.isCancelled else { return }
                places = (try? await APIClient.shared.searchPlaces(query, greek: Locale.prefersGreek)) ?? []
            }
        }
    }
}
