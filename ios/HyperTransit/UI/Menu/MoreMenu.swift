import SwiftUI

/// The ⋯ menu: map layers, tools, about.
struct MoreMenu: View {
    @Environment(AppModel.self) private var model
    @AppStorage(SettingsKey.showBikes) private var showBikes = false
    @AppStorage(SettingsKey.showTicketPoints) private var showTickets = false
    @AppStorage(SettingsKey.showBusStops) private var showBusStops = true
    @AppStorage(SettingsKey.show3D) private var show3D = true
    @AppStorage(SettingsKey.mapLight) private var mapLight: MapLight = .auto

    var body: some View {
        Menu {
            Section("Map layers") {
                Toggle(isOn: $showBusStops) { Label("Bus stops", systemImage: "bus") }
                Toggle(isOn: $showBikes) { Label("Shared bikes", systemImage: "bicycle") }
                Toggle(isOn: $showTickets) { Label("Tickets & lifts", systemImage: "ticket") }
                Toggle(isOn: $show3D) { Label("3D buildings", systemImage: "building.2") }
            }
            Picker(selection: $mapLight) {
                ForEach(MapLight.allCases) { Label($0.title, systemImage: $0.symbol).tag($0) }
            } label: {
                Label("Map lighting", systemImage: mapLight.symbol)
            }
            .pickerStyle(.menu)

            Section("Tools") {
                Button { model.open(.plan(nil)) } label: {
                    Label("Plan a trip", systemImage: "arrow.triangle.turn.up.right.diamond")
                }
                Button { model.open(.alerts) } label: {
                    Label("Service alerts", systemImage: "exclamationmark.triangle")
                }
                Button { showTickets = true } label: {
                    Label("Find ticket points", systemImage: "mappin.and.ellipse")
                }
                Link(destination: URL(string: "https://www.oasa.gr/en/")!) {
                    Label("Fares", systemImage: "eurosign.circle")
                }
            }
            Button { model.open(.about) } label: { Label("About & data", systemImage: "info.circle") }
            Section("Map data") {
                Link(destination: URL(string: "https://www.mapbox.com/about/maps")!) {
                    Label("© Mapbox", systemImage: "map")
                }
                Link(destination: URL(string: "https://www.openstreetmap.org/copyright")!) {
                    Label("© OpenStreetMap", systemImage: "globe.europe.africa")
                }
                Link(destination: URL(string: "https://apps.mapbox.com/feedback/")!) {
                    Label("Improve this map", systemImage: "pencil.and.outline")
                }
            }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 18, weight: .semibold))
                .frame(width: 48, height: 48)
                .contentShape(.circle)
        }
        .menuOrder(.fixed)
        .buttonStyle(.plain)
        .glassEffect(.regular.interactive(), in: .circle)
        .accessibilityLabel(Text("More"))
        .onChange(of: showBikes) { Haptics.select() }
        .onChange(of: showTickets) { Haptics.select() }
        .onChange(of: show3D) { Haptics.select() }
    }
}
