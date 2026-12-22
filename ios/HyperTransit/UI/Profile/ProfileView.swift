import SwiftUI

/// Avatar (U): account, saved places, settings, admin whitelist, sign out.
struct ProfileView: View {
    @Environment(AppModel.self) private var model
    @AppStorage(SettingsKey.mapLight) private var mapLight: MapLight = .auto
    @AppStorage(SettingsKey.liveActivityMode) private var liveMode: LiveActivityMode = .automatic
    @Environment(\.openURL) private var openURL

    var body: some View {
        List {
            Section {
                HStack(spacing: 14) {
                    Avatar(user: model.user, size: 56)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(model.user?.name ?? "").font(.headline)
                        Text(model.user?.email ?? "").font(.subheadline).foregroundStyle(.secondary)
                    }
                }
                .listRowBackground(Color.clear)
            }

            Section("Places") {
                ForEach(model.savedPlaces) { p in
                    Label {
                        VStack(alignment: .leading) {
                            Text(p.name)
                            if let a = p.address { Text(a).font(.caption).foregroundStyle(.secondary) }
                        }
                    } icon: {
                        Image(systemName: p.kind == .home ? "house.fill" : p.kind == .work ? "briefcase.fill" : "star.fill")
                    }
                    .swipeActions { Button("Delete", role: .destructive) { model.deletePlace(p) } }
                }
                if model.savedPlaces.isEmpty {
                    Text("Save places from search").foregroundStyle(.secondary)
                }
            }

            Section {
                Picker(selection: $mapLight) {
                    ForEach(MapLight.allCases) { Label($0.title, systemImage: $0.symbol).tag($0) }
                } label: {
                    HStack {
                        Text("Map lighting")
                        InfoTip(text: "Automatic follows the sun in Athens")
                    }
                }
                Picker(selection: $liveMode) {
                    ForEach(LiveActivityMode.allCases) { Text($0.title).tag($0) }
                } label: {
                    HStack {
                        Text("Live Activities")
                        InfoTip(text: "Live uses more battery than Timeline")
                    }
                }
                Button("Language") { openURL(URL(string: UIApplication.openSettingsURLString)!) }
            } header: {
                Text("Settings")
            }

            if model.user?.isAdmin == true {
                Section("Admin") {
                    NavigationLink(value: Route.whitelist) {
                        Label("Access list", systemImage: "person.2.badge.key")
                    }
                }
            }

            Section {
                NavigationLink(value: Route.about) { Label("About & data", systemImage: "info.circle") }
                Button(role: .destructive) { model.signOut() } label: {
                    Label("Sign out", systemImage: "rectangle.portrait.and.arrow.right")
                }
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .sheetHeader(String(localized: "Account"))
        .onChange(of: mapLight) { Haptics.select() }
    }
}

/// Admin-only: manage who can sign in.
struct WhitelistView: View {
    @State private var entries: [WhitelistResponse.Entry] = []
    @State private var admin: String?
    @State private var newEmail = ""
    @State private var error: String?

    var body: some View {
        List {
            Section {
                HStack {
                    TextField("name@example.com", text: $newEmail)
                        .keyboardType(.emailAddress)
                        .textContentType(.emailAddress)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .onSubmit(add)
                    Button("Add", action: add)
                        .disabled(!newEmail.contains("@"))
                }
            } footer: {
                if let error { Text(error).foregroundStyle(.red) }
            }
            Section("Allowed") {
                if let admin {
                    Label(admin, systemImage: "crown.fill")
                        .foregroundStyle(.secondary)
                }
                ForEach(entries, id: \.email) { e in
                    Text(e.email)
                        .swipeActions {
                            Button("Remove", role: .destructive) { remove(e.email) }
                        }
                }
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .sheetHeader(String(localized: "Access list"))
        .task { await load() }
        .refreshable { await load() }
    }

    private func load() async {
        do {
            let r = try await APIClient.shared.whitelist()
            entries = r.emails
            admin = r.admin
        } catch { self.error = error.localizedDescription }
    }

    private func add() {
        let email = newEmail.trimmingCharacters(in: .whitespaces).lowercased()
        guard email.contains("@") else { return }
        Task {
            do {
                entries = try await APIClient.shared.addToWhitelist(email).emails
                newEmail = ""
                error = nil
                Haptics.success()
            } catch { self.error = error.localizedDescription }
        }
    }

    private func remove(_ email: String) {
        Task {
            if let r = try? await APIClient.shared.removeFromWhitelist(email) {
                entries = r.emails
                Haptics.soft()
            }
        }
    }
}

/// Service alerts.
struct AlertsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        List {
            if model.alerts.isEmpty {
                ContentUnavailableView("No alerts", systemImage: "checkmark.circle")
            }
            ForEach(model.alerts) { a in
                Button {
                    if let s = a.url, let u = URL(string: s) { openURL(u) }
                } label: {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(a.title).font(.subheadline.weight(.medium))
                        HStack(spacing: 4) {
                            ForEach(a.lines.prefix(8), id: \.self) { id in
                                if let l = model.catalog.line(id) { LineBadge(l, compact: true) }
                            }
                        }
                        if let from = a.from {
                            Text(a.until.map { "\(from) – \($0)" } ?? from)
                                .font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
                .tint(.primary)
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .sheetHeader(String(localized: "Alerts"))
        .refreshable { await model.refreshAlerts() }
    }
}

/// Data sources and attribution.
struct AboutView: View {
    private struct Source: Identifiable {
        let name: String, what: LocalizedStringKey, url: String
        var id: String { name }
        init(_ name: String, _ what: LocalizedStringKey, _ url: String) { self.name = name; self.what = what; self.url = url }
    }

    private let sources: [Source] = [
        Source("OASA Telematics", "Live buses & trolleys", "https://telematics.oasa.gr"),
        Source("staseis-rt", "Lines, metro estimates, alerts", "https://angelospk.github.io/staseis-rt/"),
        Source("railway.gov.gr", "Live trains", "https://railway.gov.gr"),
        Source("MOTIS", "Trip planning", "https://github.com/motis-project/motis"),
        Source("OpenStreetMap", "Places, indoor maps", "https://www.openstreetmap.org/copyright"),
        Source("Nominatim", "Place search", "https://nominatim.org"),
        Source("AMCO / nextbike", "Bike sharing", "https://www.nextbike.net"),
        Source("Municipalities of Attica", "Municipal bus timetables", "https://www.openstreetmap.org/copyright"),
        Source("KTEL Attikis", "Regional bus timetables", "http://ktelattikis.gr"),
        Source("Growthfund Open Data", "Ticket points, lifts (CC BY 4.0)", "https://catalog.growthfund.gr"),
        Source("Mapbox", "Base map", "https://www.mapbox.com/about/maps/"),
    ]

    var body: some View {
        List {
            Section {
                VStack(spacing: 6) {
                    Wordmark(size: 28)
                    Text("Version \(Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "")")
                        .font(.caption).foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity)
                .listRowBackground(Color.clear)
            }
            Section {
                VehicleKindLegend()
            } header: {
                Text("Vehicles")
            }
            Section("Data") {
                ForEach(sources) { src in
                    Link(destination: URL(string: src.url)!) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(verbatim: src.name).foregroundStyle(.primary)
                            Text(src.what).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .listStyle(.insetGrouped)
        .scrollContentBackground(.hidden)
        .sheetHeader(String(localized: "About"))
    }
}
