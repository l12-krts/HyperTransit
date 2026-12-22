import SwiftUI

/// Map with a floating glass top bar and a persistent bottom sheet (search + panel).
struct HomeView: View {
    @Environment(AppModel.self) private var model
    @State private var selectedVehicle: Vehicle?

    var body: some View {
        @Bindable var model = model

        TransitMapView(selectedVehicle: $selectedVehicle)
            .overlay(alignment: .top) { TopBar() }
            .overlay(alignment: .bottomTrailing) {
                if selectedVehicle == nil {
                    GlassIconButton(symbol: "location.fill", label: "My location", size: 44) {
                        model.recenterToken += 1
                    }
                    .padding(.trailing, 16)
                    .padding(.bottom, 92)
                    .transition(.scale.combined(with: .opacity))
                }
            }
            .overlay(alignment: .bottom) {
                if let v = selectedVehicle {
                    VehicleCard(vehicle: v) { withAnimation(.snappy) { selectedVehicle = nil } }
                        .padding(.horizontal, 12)
                        .padding(.bottom, 88)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(.snappy, value: selectedVehicle?.id)
            .sheet(isPresented: .constant(true)) {
                SheetRoot()
                    .presentationDetents([SheetDetent.collapsed, SheetDetent.medium, SheetDetent.large], selection: $model.detent)
                    .presentationBackgroundInteraction(.enabled(upThrough: SheetDetent.medium))
                    // The handle shows only on the collapsed pill.
                    .presentationDragIndicator(model.detent == SheetDetent.collapsed ? .visible : .hidden)
                    .interactiveDismissDisabled()
                    .sensoryFeedback(.selection, trigger: model.detent)
            }
    }
}

/// `(Lines)   HyperTransit   (⋯)`
private struct TopBar: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        GlassEffectContainer(spacing: 12) {
            HStack(spacing: 12) {
                GlassIconButton(symbol: "point.topleft.down.to.point.bottomright.curvepath", label: "All lines") {
                    model.showLines()
                }
                .background(LinesZoomSource())
                Spacer(minLength: 0)
                Wordmark(size: 19)
                    .padding(.horizontal, 18)
                    .frame(height: 44)
                    .glassEffect(.regular, in: .capsule)
                Spacer(minLength: 0)
                MoreMenu()
            }
            .padding(.horizontal, 16)
            .padding(.top, 4)
        }
    }
}

/// Floating card for a tapped vehicle: line, headsign, GPS vs estimate, pin to Dynamic Island.
struct VehicleCard: View {
    @Environment(AppModel.self) private var model
    let vehicle: Vehicle
    let close: () -> Void

    private var line: Line? { model.catalog.line(vehicle.line) }
    private var pinned: Bool { model.liveActivities.pinnedVehicleId == vehicle.id }

    var body: some View {
        HStack(spacing: 12) {
            if let line { LineBadge(line) }
            VStack(alignment: .leading, spacing: 2) {
                Text(vehicle.headsign ?? line?.displayName(greek: Locale.prefersGreek) ?? "")
                    .font(.headline)
                    .lineLimit(1)
                HStack(spacing: 6) {
                    VehicleKindDot(isGPS: vehicle.isGPS, color: line?.tint ?? .accentColor, size: 8)
                    Text(vehicle.isGPS ? "Live GPS" : "Scheduled estimate")
                    if let d = vehicle.delaySec, abs(d) >= 60 {
                        Text(d > 0 ? "+\(d / 60) min" : "\(d / 60) min")
                            .foregroundStyle(d > 0 ? .orange : .green)
                    }
                    if !vehicle.isGPS { InfoTip(text: "No live GPS for this line") }
                }
                .font(.caption)
                .foregroundStyle(.secondary)
            }
            Spacer(minLength: 4)
            Button {
                if pinned { model.liveActivities.unpin(); Haptics.soft() }
                else if let line {
                    model.liveActivities.pin(vehicle, line: line, nextStopName: vehicle.nextStop.flatMap { model.catalog.stop($0)?.displayName(greek: Locale.prefersGreek) })
                    Haptics.success()
                }
            } label: {
                Image(systemName: pinned ? "pin.slash.fill" : "pin.fill")
                    .font(.body.weight(.semibold))
                    .frame(width: 40, height: 40)
                    .contentTransition(.symbolEffect(.replace))
            }
            .buttonStyle(.glass)
            .accessibilityLabel(pinned ? Text("Unpin") : Text("Pin to Dynamic Island"))
            Button(action: close) {
                Image(systemName: "xmark").font(.footnote.weight(.bold)).frame(width: 30, height: 30)
            }
            .buttonStyle(.glass)
            .accessibilityLabel(Text("Close"))
        }
        .padding(12)
        .glassEffect(.regular, in: .rect(cornerRadius: 28, style: .continuous))
    }
}

/// Navigation inside the bottom sheet.
struct SheetRoot: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        NavigationStack(path: $model.path) {
            PanelView()
                .toolbar(.hidden, for: .navigationBar)
                // Each page's content fades when collapsed; its title bar stays (see `sheetHeader`).
                .navigationDestination(for: Route.self) { route in
                    destination(route)
                }
        }
    }

    @ViewBuilder private func destination(_ route: Route) -> some View {
        switch route {
        case .line(let id): LineDetailView(lineId: id)
        case .station(let id): StationPage(stopId: id)
        case .stop(let id): StopView(stopId: id)
        case .place(let p): PlaceSheet(place: p)
        case .pin(let p): DroppedPinPage(pin: p).id(p)
        case .plan(let to): TripPlannerView(destination: to)
        case .itinerary(let it, let dest): ItineraryDetailView(itinerary: it, destination: dest)
        case .indoor(let id): IndoorMapView(stopId: id)
        case .alerts: AlertsView()
        case .profile: ProfileView()
        case .whitelist: WhitelistView()
        case .about: AboutView()
        }
    }
}

/// When the sheet is collapsed to its pill, the page content underneath fades out so
/// only the search row or the page's title bar shows.
private struct CollapsedHidden: ViewModifier {
    @Environment(AppModel.self) private var model

    func body(content: Content) -> some View {
        let collapsed = model.detent == SheetDetent.collapsed
        content
            .opacity(collapsed ? 0 : 1)
            .allowsHitTesting(!collapsed)
            .animation(.smooth(duration: 0.2), value: collapsed)
    }
}

extension View {
    func collapsedHidden() -> some View { modifier(CollapsedHidden()) }
}
