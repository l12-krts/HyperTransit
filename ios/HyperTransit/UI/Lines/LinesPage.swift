import SwiftUI

/// Every line, by mode, with line-number search.
struct LinesPage: View {
    @Environment(AppModel.self) private var model
    @State private var mode: Mode = .metro
    @State private var query = ""

    private var lines: [Line] {
        let all = model.catalog.lines(for: mode)
        guard !query.isEmpty else { return all }
        let q = GreekText.fold(query)
        let label = query.uppercased()
        return all.filter { $0.label.uppercased().hasPrefix(label) || GreekText.fold("\($0.name) \($0.nameEn ?? "")").contains(q) }
    }

    var body: some View {
        List {
            Section {
                Picker("Mode", selection: $mode) {
                    ForEach(Mode.tabs) { m in
                        Image(systemName: m.symbol).tag(m).accessibilityLabel(Text(m.title))
                    }
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)
                .listRowInsets(.init(top: 0, leading: 0, bottom: 0, trailing: 0))
            } footer: {
                Text(mode.title).font(.headline).foregroundStyle(.primary).padding(.top, 6)
            }

            if lines.isEmpty {
                ContentUnavailableView {
                    Label(mode == .municipal ? LocalizedStringKey("No municipal lines yet") : LocalizedStringKey("No lines"), systemImage: mode.symbol)
                } description: {
                    if mode == .municipal { Text("Municipal data is being collected") }
                }
            } else {
                Section {
                    ForEach(lines) { line in
                        Button { model.openLine(line) } label: {
                            HStack(spacing: 12) {
                                LineBadge(line)
                                Text(line.displayName(greek: Locale.prefersGreek))
                                    .font(.subheadline)
                                    .lineLimit(2)
                                Spacer(minLength: 0)
                                if model.isFavorite(.line, line.id) {
                                    Image(systemName: "star.fill").font(.caption).foregroundStyle(.yellow)
                                }
                            }
                        }
                        .tint(.primary)
                        .swipeActions {
                            Button {
                                model.toggleFavorite(.line, line.id)
                            } label: {
                                Label("Favorite", systemImage: model.isFavorite(.line, line.id) ? "star.slash" : "star")
                            }
                            .tint(.yellow)
                        }
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .navigationTitle("Lines")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Line number or name")
        .sensoryFeedback(.selection, trigger: mode)
        .animation(.smooth, value: mode)
    }
}

/// One line: its route on the map, live vehicles, and stops per direction.
struct LineDetailView: View {
    @Environment(AppModel.self) private var model
    let lineId: String
    @State private var detail: LineDetail?
    @State private var direction = 0
    @State private var error: String?

    private var line: Line? { detail?.line ?? model.catalog.line(lineId) }

    var body: some View {
        List {
            if let line {
                Section {
                    HStack(spacing: 12) {
                        LineBadge(line)
                        Text(line.displayName(greek: Locale.prefersGreek))
                            .font(.headline)
                            .lineLimit(3)
                    }
                    .listRowBackground(Color.clear)
                    liveRow(line)
                }
            }
            if let detail {
                let patterns = mainPatterns(detail)
                if patterns.count > 1 {
                    Picker("Direction", selection: $direction) {
                        ForEach(Array(patterns.enumerated()), id: \.offset) { i, p in
                            Text(p.headsign).lineLimit(1).tag(i)
                        }
                    }
                    .pickerStyle(.segmented)
                    .listRowBackground(Color.clear)
                }
                if let p = patterns[safe: direction] ?? patterns.first {
                    Section("Stops") {
                        ForEach(Array(p.stops.enumerated()), id: \.offset) { i, sid in
                            if let stop = detail.stops[sid] {
                                StopTimelineRow(
                                    stop: stop,
                                    color: detail.line.tint,
                                    isFirst: i == 0,
                                    isLast: i == p.stops.count - 1,
                                    hasVehicle: vehicleNear(stop)
                                ) { model.openStop(stop) }
                            }
                        }
                    }
                }
            } else if let error {
                ContentUnavailableView("Couldn't load line", systemImage: "wifi.exclamationmark", description: Text(error))
            } else {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .navigationTitle(line?.label ?? "")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    model.toggleFavorite(.line, lineId)
                } label: {
                    Image(systemName: model.isFavorite(.line, lineId) ? "star.fill" : "star")
                        .contentTransition(.symbolEffect(.replace))
                }
                .accessibilityLabel(Text("Favorite"))
            }
        }
        .task {
            do { detail = try await APIClient.shared.line(lineId) } catch { self.error = error.localizedDescription }
        }
    }

    private func liveRow(_ line: Line) -> some View {
        let count = model.vehicles.vehicles.count
        let gps = model.vehicles.vehicles.first?.isGPS ?? !(line.mode == .metro || line.mode == .tram)
        return HStack(spacing: 8) {
            VehicleKindDot(isGPS: gps, color: line.tint)
            if count > 0 {
                Text("^[\(count) vehicle](inflect: true) live")
            } else {
                Text("No vehicles running")
            }
            Spacer()
            if !gps { InfoTip(text: "Positions estimated from the timetable") }
        }
        .font(.subheadline)
        .foregroundStyle(.secondary)
    }

    /// Direction 0 and 1 main patterns (longest of each), skipping short variants.
    private func mainPatterns(_ d: LineDetail) -> [Pattern] {
        let byDir = Dictionary(grouping: d.patterns, by: \.direction)
        return byDir.keys.sorted().compactMap { byDir[$0]?.max { $0.stops.count < $1.stops.count } }
    }

    private func vehicleNear(_ stop: Stop) -> Bool {
        model.vehicles.vehicles.contains { Geo.distance(.init(latitude: $0.lat, longitude: $0.lon), stop.coordinate) < 120 }
    }
}

/// Vertical line-diagram row (Apple Maps transit style).
struct StopTimelineRow: View {
    let stop: Stop
    let color: Color
    let isFirst: Bool
    let isLast: Bool
    let hasVehicle: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 14) {
                ZStack {
                    VStack(spacing: 0) {
                        Rectangle().fill(isFirst ? .clear : color).frame(width: 5)
                        Rectangle().fill(isLast ? .clear : color).frame(width: 5)
                    }
                    Circle()
                        .fill(.background)
                        .stroke(color, lineWidth: 3)
                        .frame(width: 13, height: 13)
                    if hasVehicle {
                        Circle().fill(color).frame(width: 7, height: 7)
                            .transition(.scale)
                    }
                }
                .frame(width: 18)
                Text(stop.displayName(greek: Locale.prefersGreek))
                    .font(isFirst || isLast ? .subheadline.weight(.semibold) : .subheadline)
                Spacer()
            }
            .frame(minHeight: 40)
        }
        .tint(.primary)
        .listRowInsets(.init(top: 0, leading: 16, bottom: 0, trailing: 16))
        .listRowSeparator(.hidden)
        .animation(.smooth, value: hasVehicle)
    }
}

extension Array {
    subscript(safe i: Int) -> Element? { indices.contains(i) ? self[i] : nil }
}
