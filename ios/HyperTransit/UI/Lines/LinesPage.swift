import SwiftUI
import UIKit

/// Every line, by mode, with line-number search and an A–Z / 0–9 index down the side.
/// Shown as its own full-screen window that zooms out of the top bar's Lines button.
struct LinesWindow: View {
    @Environment(AppModel.self) private var model
    let close: () -> Void
    @State private var mode: Mode = .metro
    @State private var query = ""

    private var lines: [Line] {
        let all = model.catalog.lines(for: mode)
        guard !query.isEmpty else { return all }
        let q = GreekText.fold(query)
        let label = query.uppercased()
        return all.filter { $0.label.uppercased().hasPrefix(label) || GreekText.fold("\($0.name) \($0.nameEn ?? "")").contains(q) }
    }

    /// Lines grouped by the first character of their number: digits, then Latin, then Greek.
    private var sections: [(key: String, lines: [Line])] {
        let sorted = lines.sorted { $0.label.localizedStandardCompare($1.label) == .orderedAscending }
        var groups: [String: [Line]] = [:]
        for line in sorted { groups[Self.indexKey(line.label), default: []].append(line) }
        return groups.keys.sorted(by: Self.keyOrder).map { ($0, groups[$0] ?? []) }
    }

    private static func indexKey(_ label: String) -> String {
        label.first.map { String($0).uppercased() } ?? "#"
    }

    private static func keyOrder(_ a: String, _ b: String) -> Bool {
        func rank(_ s: String) -> Int {
            guard let c = s.unicodeScalars.first else { return 3 }
            if CharacterSet.decimalDigits.contains(c) { return 0 }
            if c.isASCII { return 1 }
            return 2
        }
        return rank(a) != rank(b) ? rank(a) < rank(b) : a < b
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Picker("Mode", selection: $mode) {
                        ForEach(Mode.tabs) { m in
                            Image(systemName: m.symbol).tag(m).accessibilityLabel(Text(m.title))
                        }
                    }
                    .pickerStyle(.segmented)
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                } footer: {
                    Text(mode.title).font(.headline).foregroundStyle(.primary).padding(.top, 6)
                }

                if lines.isEmpty {
                    ContentUnavailableView {
                        Label(mode == .municipal ? LocalizedStringKey("No municipal lines yet") : LocalizedStringKey("No lines"), systemImage: mode.symbol)
                    } description: {
                        if mode == .municipal { Text("Municipal data is being collected") }
                    }
                    .listRowSeparator(.hidden)
                } else {
                    let groups = sections
                    let indexed = groups.count > 3
                    ForEach(groups, id: \.key) { group in
                        Section {
                            ForEach(group.lines) { line in row(line) }
                        } header: {
                            if indexed { Text(verbatim: group.key) }
                        }
                        .sectionIndexLabel(indexed ? Text(verbatim: group.key) : nil)
                    }
                }
            }
            .listStyle(.plain)
            .listSectionIndexVisibility(.visible)
            .navigationTitle("Lines")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "Line number or name")
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button {
                        Haptics.tap()
                        close()
                    } label: {
                        Image(systemName: "xmark")
                    }
                    .accessibilityLabel(Text("Close"))
                }
            }
            .sensoryFeedback(.selection, trigger: mode)
            .animation(.smooth, value: mode)
        }
    }

    private func row(_ line: Line) -> some View {
        Button {
            close()
            model.openLine(line)
        } label: {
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

/// Presents `LinesWindow` full screen with UIKit's zoom transition out of the Lines button.
/// (The map's bottom sheet is already a presentation, so the window is presented on top of it.)
@MainActor
enum LinesWindowPresenter {
    /// The top bar's Lines button: where the window zooms out of and back into.
    static weak var source: UIView?

    static func present(model: AppModel) {
        let windows = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }
        guard var top = windows.first?.rootViewController else { return }
        while let next = top.presentedViewController { top = next }
        guard !(top is LinesHostingController) else { return }

        let host = LinesHostingController(rootView: AnyView(EmptyView()))
        host.rootView = AnyView(LinesWindow { [weak host] in host?.dismiss(animated: true) }.environment(model))
        host.modalPresentationStyle = .fullScreen
        let zoomSource = WeakViewBox(source)
        host.preferredTransition = .zoom { _ in zoomSource.view }
        top.present(host, animated: true)
    }
}

final class LinesHostingController: UIHostingController<AnyView> {}

/// Weak handle the zoom transition reads its source view through (the closure runs later, on
/// UIKit's terms).
final class WeakViewBox {
    weak var view: UIView?
    init(_ view: UIView?) { self.view = view }
}

/// An invisible view behind the Lines button that UIKit zooms the window from.
struct LinesZoomSource: UIViewRepresentable {
    func makeUIView(context: Context) -> UIView {
        let v = UIView()
        v.isUserInteractionEnabled = false
        LinesWindowPresenter.source = v
        return v
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        LinesWindowPresenter.source = uiView
    }
}

/// One line: its route on the map, live vehicles, and stops per direction.
struct LineDetailView: View {
    @Environment(AppModel.self) private var model
    let lineId: String
    @State private var detail: LineDetail?
    @State private var error: String?

    private var line: Line? { detail?.line ?? model.catalog.line(lineId) }

    var body: some View {
        @Bindable var model = model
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
                let patterns = detail.mainPatterns
                if patterns.count > 1 {
                    // Also picks which direction the map draws.
                    Picker("Direction", selection: $model.focusDirection) {
                        ForEach(Array(patterns.enumerated()), id: \.offset) { i, p in
                            Text(p.headsign).lineLimit(1).tag(i)
                        }
                    }
                    .pickerStyle(.segmented)
                    .listRowBackground(Color.clear)
                }
                if let p = patterns[safe: model.focusDirection] ?? patterns.first {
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
        .sheetHeader(line?.label ?? "") {
            GlassIconButton(symbol: model.isFavorite(.line, lineId) ? "star.fill" : "star", label: "Favorite", size: 44) {
                model.toggleFavorite(.line, lineId)
            }
        }
        .sensoryFeedback(.selection, trigger: model.focusDirection)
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
