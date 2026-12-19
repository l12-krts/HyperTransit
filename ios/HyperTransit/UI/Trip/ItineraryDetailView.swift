import SwiftUI

/// Step-by-step trip with a "Start" that launches the Live Activity.
struct ItineraryDetailView: View {
    @Environment(AppModel.self) private var model
    let itinerary: Itinerary
    let destination: String

    private var isActive: Bool { model.liveActivities.tripActivity != nil }

    var body: some View {
        List {
            Section {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(alignment: .firstTextBaseline) {
                        Text(DepartureFormat.duration(itinerary.durationSec)).font(.title.weight(.bold))
                        Spacer()
                        Text("Arrive \(itinerary.arriveDate.formatted(date: .omitted, time: .shortened))")
                            .font(.headline.monospacedDigit())
                            .foregroundStyle(.secondary)
                    }
                    LegStrip(legs: itinerary.legs)
                }
                .listRowBackground(Color.clear)

                Button {
                    if isActive {
                        model.liveActivities.endTrip()
                        Haptics.soft()
                    } else {
                        model.liveActivities.startTrip(itinerary, destination: destination, catalog: model.catalog)
                        Haptics.success()
                    }
                } label: {
                    Label(isActive ? LocalizedStringKey("End") : LocalizedStringKey("Start"), systemImage: isActive ? "stop.fill" : "location.north.line.fill")
                        .font(.headline)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .contentTransition(.symbolEffect(.replace))
                }
                .buttonStyle(.glassProminent)
                .tint(isActive ? .red : .accentColor)
                .listRowBackground(Color.clear)
                .listRowInsets(.init())
            }

            Section {
                ForEach(itinerary.legs) { leg in
                    LegRow(leg: leg)
                }
                HStack(spacing: 12) {
                    Image(systemName: "flag.checkered").frame(width: 30)
                    Text(destination).font(.subheadline.weight(.semibold))
                    Spacer()
                    Text(itinerary.arriveDate, style: .time).font(.subheadline.monospacedDigit()).foregroundStyle(.secondary)
                }
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .navigationTitle(destination)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                InfoTip(text: "Start shows directions on the Lock Screen")
            }
        }
    }
}

private struct LegRow: View {
    @Environment(AppModel.self) private var model
    let leg: Leg
    @State private var expanded = false

    private func name(_ p: LegPlace) -> String {
        p.stop.flatMap { model.catalog.stop($0)?.displayName(greek: Locale.prefersGreek) } ?? p.name ?? String(localized: "Your route")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 12) {
                icon.frame(width: 30)
                VStack(alignment: .leading, spacing: 3) {
                    switch leg.kind {
                    case .walk:
                        Text("Walk to \(name(leg.to))").font(.subheadline.weight(.semibold))
                        Text("\(DepartureFormat.duration(Int(leg.arriveAt - leg.departAt))) · \(DepartureFormat.distance(leg.distanceM ?? 0))")
                            .font(.caption).foregroundStyle(.secondary)
                    case .bike:
                        Text("Ride a nextbike to \(name(leg.to))").font(.subheadline.weight(.semibold))
                        Text(DepartureFormat.duration(Int(leg.arriveAt - leg.departAt))).font(.caption).foregroundStyle(.secondary)
                    case .ride:
                        HStack(spacing: 6) {
                            LineBadge(label: leg.lineLabel ?? "?", color: leg.tint, text: leg.textColor.map { Color(hex: $0) } ?? .white, compact: true)
                            Text(leg.headsign ?? "").font(.subheadline.weight(.semibold)).lineLimit(1)
                        }
                        Text("\(name(leg.from)) → \(name(leg.to))").font(.caption).foregroundStyle(.secondary)
                        if let n = leg.stops {
                            Text("^[\(n) stop](inflect: true)").font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
                Spacer(minLength: 4)
                VStack(alignment: .trailing, spacing: 2) {
                    Text(leg.departDate, style: .time).font(.subheadline.monospacedDigit())
                    if leg.kind == .ride {
                        HStack(spacing: 3) {
                            VehicleKindDot(isGPS: leg.realtime, color: .green, size: 6)
                            if let d = leg.delaySec, abs(d) >= 60 {
                                Text(d > 0 ? "+\(d / 60)" : "\(d / 60)").foregroundStyle(d > 0 ? .orange : .green)
                            }
                        }
                        .font(.caption2)
                    }
                }
            }
            if expanded && !leg.steps.isEmpty {
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(Array(leg.steps.filter { !$0.street.isEmpty }.prefix(12).enumerated()), id: \.offset) { _, s in
                        HStack {
                            Image(systemName: turnSymbol(s.turn)).frame(width: 20)
                            Text(s.street)
                            Spacer()
                            Text(DepartureFormat.distance(Double(s.distanceM)))
                        }
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    }
                }
                .padding(.leading, 42)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .contentShape(.rect)
        .onTapGesture {
            guard !leg.steps.isEmpty else { return }
            Haptics.select()
            withAnimation(.snappy) { expanded.toggle() }
        }
    }

    @ViewBuilder private var icon: some View {
        switch leg.kind {
        case .walk: Image(systemName: "figure.walk").foregroundStyle(.blue)
        case .bike: Image(systemName: "bicycle").foregroundStyle(.green)
        case .ride: Image(systemName: leg.transitMode?.symbol ?? "bus.fill").foregroundStyle(leg.tint)
        }
    }

    private func turnSymbol(_ t: String) -> String {
        if t.contains("left") { return "arrow.turn.up.left" }
        if t.contains("right") { return "arrow.turn.up.right" }
        return "arrow.up"
    }
}
