import SwiftUI

/// Stations, stops and lines are matched on-device; places come from the backend's
/// Athens-bounded Nominatim proxy (debounced, cached server-side).
struct SearchResultsView: View {
    @Environment(AppModel.self) private var model
    let query: String
    let dismiss: () -> Void

    @State private var places: [Place] = []
    @State private var placesLoading = false

    private var local: Catalog.Results {
        model.catalog.search(query, near: model.location.coordinate)
    }

    var body: some View {
        let r = local
        List {
            if query.isEmpty {
                Section {
                    Text("Type a station, line number or place")
                        .foregroundStyle(.secondary)
                }
            }
            if !r.lines.isEmpty {
                Section("Lines") {
                    ForEach(r.lines) { line in
                        row { model.openLine(line) } content: {
                            LineBadge(line)
                            Text(line.displayName(greek: Locale.prefersGreek)).lineLimit(1)
                        }
                    }
                }
            }
            if !r.stations.isEmpty {
                Section("Stations") {
                    ForEach(r.stations) { s in
                        row { model.openStop(s) } content: {
                            stationIcon(s)
                            VStack(alignment: .leading) {
                                Text(s.displayName(greek: Locale.prefersGreek))
                                lineBadges(s)
                            }
                        }
                    }
                }
            }
            if !places.isEmpty || placesLoading {
                Section {
                    ForEach(places) { p in
                        row { model.openPlace(p) } content: {
                            Image(systemName: "mappin.circle.fill")
                                .font(.title2)
                                .foregroundStyle(.red)
                                .frame(width: 34)
                            VStack(alignment: .leading) {
                                Text(p.name)
                                Text([p.street, p.area].compactMap { $0 }.joined(separator: " · "))
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                    if placesLoading && places.isEmpty {
                        ProgressView().frame(maxWidth: .infinity)
                    }
                } header: {
                    Text("Places")
                }
            }
            if !r.stops.isEmpty {
                Section("Bus stops") {
                    ForEach(r.stops) { s in
                        row { model.openStop(s) } content: {
                            Image(systemName: "bus.fill").frame(width: 34).foregroundStyle(.blue)
                            VStack(alignment: .leading) {
                                Text(s.displayName(greek: Locale.prefersGreek))
                                lineBadges(s)
                            }
                        }
                    }
                }
            }
            if !query.isEmpty && r.isEmpty && places.isEmpty && !placesLoading {
                ContentUnavailableView.search(text: query)
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .scrollDismissesKeyboard(.immediately)
        .task(id: query) { await searchPlaces() }
    }

    private func row<C: View>(_ action: @escaping () -> Void, @ViewBuilder content: () -> C) -> some View {
        Button {
            action()
            dismiss()
        } label: {
            HStack(spacing: 12) { content() }
        }
        .tint(.primary)
    }

    private func stationIcon(_ s: Stop) -> some View {
        Image(systemName: s.modes.first(where: \.isRail)?.symbol ?? "tram.fill")
            .font(.body.weight(.semibold))
            .foregroundStyle(.white)
            .frame(width: 34, height: 34)
            .background(.tint, in: .rect(cornerRadius: 9, style: .continuous))
    }

    private func lineBadges(_ s: Stop) -> some View {
        HStack(spacing: 4) {
            ForEach(s.lines.prefix(6), id: \.self) { id in
                if let l = model.catalog.line(id) { LineBadge(l, compact: true) }
            }
        }
    }

    /// 350 ms debounce; the task is cancelled on each keystroke.
    private func searchPlaces() async {
        let q = query.trimmingCharacters(in: .whitespaces)
        guard q.count >= 3 else {
            places = []
            return
        }
        placesLoading = true
        defer { placesLoading = false }
        try? await Task.sleep(for: .milliseconds(350))
        guard !Task.isCancelled else { return }
        let found = (try? await APIClient.shared.searchPlaces(q, greek: Locale.prefersGreek)) ?? []
        guard !Task.isCancelled else { return }
        withAnimation(.smooth) { places = found }
    }
}
