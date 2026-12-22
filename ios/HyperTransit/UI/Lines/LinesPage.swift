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
        return all.filter { $0.label.uppercased().hasPrefix(label) || GreekText.fold("\($0.name) \($0.nameEn ?? "") \($0.operator ?? "") \($0.operatorEn ?? "")").contains(q) }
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
                        Label(mode == .municipal ? LocalizedStringKey("No municipal lines found") : LocalizedStringKey("No lines"), systemImage: mode.symbol)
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
                VStack(alignment: .leading, spacing: 2) {
                    Text(line.displayName(greek: Locale.prefersGreek))
                        .font(.subheadline)
                        .lineLimit(2)
                    // Many municipalities have a line 1.
                    if let op = line.displayOperator(greek: Locale.prefersGreek) {
                        Text(op).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    }
                }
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
                    if let note = line.displayNote(greek: Locale.prefersGreek) {
                        Label(note, systemImage: "info.circle").font(.footnote).foregroundStyle(.secondary)
                    }
                } footer: {
                    if let op = line.displayOperator(greek: Locale.prefersGreek) { Text(op) }
                }
            }
            if let detail {
                let variants = detail.allVariants
                let variant = variants[safe: model.focusVariant] ?? variants[0]
                let patterns = detail.patterns(of: variant)
                if variants.count > 1 {
                    // Also picks which variant the map draws.
                    VariantPicker(detail: detail, variants: variants, selection: $model.focusVariant)
                        .listRowInsets(.init(top: 4, leading: 0, bottom: 4, trailing: 0))
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                }
                if patterns.count > 1 {
                    // Also picks which direction the map draws.
                    Picker("Direction", selection: $model.focusDirection) {
                        ForEach(Array(patterns.enumerated()), id: \.offset) { i, p in
                            // The full route name never fits here; where it's going does.
                            Text("→ \(detail.stopName(p.stops.last) ?? p.headsign)").lineLimit(1).tag(i)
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
        .sheetHeader(shownLabel) {
            GlassIconButton(symbol: model.isFavorite(.line, lineId) ? "star.fill" : "star", label: "Favorite", size: 44) {
                model.toggleFavorite(.line, lineId)
            }
        }
        .sensoryFeedback(.selection, trigger: model.focusDirection)
        .task {
            do { detail = try await APIClient.shared.line(lineId) } catch { if !error.isCancellation { self.error = error.localizedDescription } }
        }
    }

    /// The variant on the map ("314Β"), so the collapsed title bar says which one is drawn.
    private var shownLabel: String {
        let variants = detail?.allVariants ?? []
        let i = model.focusVariant
        return variants.indices.contains(i) ? variants[i].label : (line?.label ?? "")
    }

    private func liveRow(_ line: Line) -> some View {
        let count = model.vehicles.vehicles.filter(model.isShown).count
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
        model.vehicles.vehicles.contains { model.isShown($0) && Geo.distance(.init(latitude: $0.lat, longitude: $0.lon), stop.coordinate) < 120 }
    }
}

/// The routes filed under one line number (314, 314Β, 314Γ, "via Panorama"…), one chip each.
struct VariantPicker: View {
    let detail: LineDetail
    let variants: [LineVariant]
    @Binding var selection: Int

    var body: some View {
        ScrollViewReader { scroll in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(Array(variants.enumerated()), id: \.element.id) { i, v in
                        chip(v, selected: i == selection) {
                            withAnimation(.snappy) {
                                selection = i
                                scroll.scrollTo(v.id, anchor: .center)
                            }
                        }
                    }
                }
                .padding(.horizontal, 16)
            }
        }
        .sensoryFeedback(.selection, trigger: selection)
    }

    private func chip(_ v: LineVariant, selected: Bool, action: @escaping () -> Void) -> some View {
        let color = detail.line.tint
        return Button(action: action) {
            HStack(spacing: 8) {
                LineBadge(label: v.label, color: color, text: detail.line.foreground, compact: true)
                VStack(alignment: .leading, spacing: 1) {
                    Text(destination(v)).font(.subheadline.weight(.semibold)).lineLimit(1)
                    if let note = v.note {
                        Text(note).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                    }
                }
            }
            .frame(maxWidth: 230)
            .fixedSize(horizontal: true, vertical: false)
            .padding(.horizontal, 12)
            .frame(height: 48)
            .background(selected ? color.opacity(0.16) : Color.primary.opacity(0.06), in: .rect(cornerRadius: 16, style: .continuous))
            .overlay {
                RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(selected ? color : .clear, lineWidth: 2)
            }
            .contentShape(.rect(cornerRadius: 16, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    /// The far end of the route; a round trip shows its own name.
    private func destination(_ v: LineVariant) -> String {
        guard let p = detail.patterns(of: v).first else { return v.title }
        return p.stops.first == p.stops.last ? v.title : (detail.stopName(p.stops.last) ?? v.title)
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
