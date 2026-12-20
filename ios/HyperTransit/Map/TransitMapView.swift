import CoreLocation
// Experimental SPI: the consolidated logo/attribution pill (Mapbox-approved compact form).
@_spi(Experimental) import MapboxMaps
import SwiftUI

/// The main map: Mapbox Standard (Mapbox POIs off), the rail network always on, bus stops
/// from z15, the focused line/stop/trip, and smoothly animated live vehicles.
struct TransitMapView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var colorScheme
    @Binding var selectedVehicle: Vehicle?

    @AppStorage(SettingsKey.mapLight) private var mapLight: MapLight = .auto
    @AppStorage(SettingsKey.showBikes) private var showBikes = false
    @AppStorage(SettingsKey.showTicketPoints) private var showTickets = false
    @AppStorage(SettingsKey.showBusStops) private var showBusStops = true
    @AppStorage(SettingsKey.show3D) private var show3D = true

    @State private var viewport: Viewport = .followPuck(zoom: 15, bearing: .constant(0), pitch: 50)
    @State private var network = NetworkGeo.empty
    @State private var busStops = FeatureCollection(features: [])
    @State private var bikes = FeatureCollection(features: [])
    @State private var tickets = FeatureCollection(features: [])
    @State private var lightTick = Date()

    private let emptyFC = FeatureCollection(features: [])

    var body: some View {
        MapReader { proxy in
            Map(viewport: $viewport) {
                Puck2D(bearing: .heading)
                    .showsAccuracyRing(true)

                MapImages.vehicleArrow
                MapImages.bike
                MapImages.ticket

                networkLayers
                busStopLayers
                focusLayers
                itineraryLayers
                if showBikes { bikeLayers }
                if showTickets { ticketLayers }
                vehicleLayers
            }
            .mapStyle(.standard(
                lightPreset: lightPreset,
                showPointOfInterestLabels: false, // places come from OSM via search
                showTransitLabels: false, // our own network layers
                showPlaceLabels: true,
                showRoadLabels: true,
                showPedestrianRoads: true,
                show3dObjects: show3D,
                show3dBuildings: show3D,
                show3dFacades: show3D,
                show3dLandmarks: show3D,
                show3dTrees: show3D,
                showHdRoads: true, // detailed lanes and street markings
                showIndoor: show3D,
                showIndoorLabels: show3D,
                showLandmarkIconLabels: false,
                showLandmarkIcons: false
            ))
            .ornamentOptions(ornaments)
            .onLayerTapGesture("rail-stations") { feature, _ in tapStop(feature) }
            .onLayerTapGesture("bus-stops") { feature, _ in tapStop(feature) }
            .onLayerTapGesture("focus-stops") { feature, _ in tapStop(feature) }
            .onLayerTapGesture("vehicle-body") { feature, _ in tapVehicle(feature) }
            .onLayerTapGesture("bike-stations") { _, _ in Haptics.tap(); return true }
            .onMapLongPressGesture { ctx in dropPin(ctx.coordinate) }
            .onMapTapGesture { _ in
                if selectedVehicle != nil { withAnimation(.snappy) { selectedVehicle = nil } }
            }
            .onStyleLoaded { _ in
                if let map = proxy.map { MapIcons.register(in: map) }
            }
            .ignoresSafeArea()
            .onChange(of: model.vehicles.frame) { _, _ in
                proxy.map?.updateGeoJSONSource(withId: "vehicles", geoJSON: .featureCollection(vehicleFeatures()))
            }
            .onChange(of: model.cameraRequest) { _, req in
                guard let req else { return }
                withViewportAnimation(.fly(duration: 1.1)) {
                    viewport = .camera(center: req.center, zoom: req.zoom, bearing: 0, pitch: 45)
                }
            }
            .onChange(of: model.focusLine?.line.id) { _, _ in fitFocusLine() }
            .onChange(of: model.recenterToken) { _, _ in recenter() }
            .onChange(of: model.focusItinerary) { _, _ in fitItinerary() }
        }
        .task(id: model.catalog.isLoaded) { rebuildStaticSources() }
        .task(id: showBikes) { await loadBikes() }
        .task(id: showTickets) { await loadTickets() }
        .task {
            // Re-evaluate the sun-driven light preset every few minutes.
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(300))
                lightTick = .now
            }
        }
    }

    // MARK: Style config

    private var lightPreset: StandardLightPreset {
        let center = model.location.coordinate ?? CLLocationCoordinate2D(latitude: Config.athensCenter.lat, longitude: Config.athensCenter.lon)
        var resolved = mapLight.resolved(at: lightTick, coordinate: center)
        // Dark mode always shows the night map.
        if mapLight == .auto, colorScheme == .dark { resolved = .night }
        switch resolved {
        case .dawn: return .dawn
        case .dusk: return .dusk
        case .night: return .night
        default: return .day
        }
    }

    private var ornaments: OrnamentOptions {
        var o = OrnamentOptions()
        o.scaleBar.visibility = .hidden
        o.compass.position = .topRight
        o.compass.margins = CGPoint(x: 18, y: 70)
        // One small translucent pill instead of the separate logo and (i) button;
        // full credits also live in the ⋯ menu.
        o.consolidatedAttribution = ConsolidatedAttributionOptions(
            position: .bottomLeft,
            margins: CGPoint(x: 16, y: 84),
            introExpansion: .once,
            collapsedStyle: .iconAndWordmark,
            material: .translucent
        )
        return o
    }

    // MARK: Layers

    @MapStyleContentBuilder private var networkLayers: some MapStyleContent {
        GeoJSONSource(id: "network-lines").data(.featureCollection(network.lines))
        GeoJSONSource(id: "network-stations").data(.featureCollection(network.stations))

        LineLayer(id: "rail-casing", source: "network-lines")
            .slot(.middle)
            .lineColor(.white)
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 2.5; 14; 6; 17; 11 })
            .lineOpacity(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 0.5; 13; 0.9 })
            .lineCap(.round)
            .lineJoin(.round)
        LineLayer(id: "rail-lines", source: "network-lines")
            .slot(.middle)
            .lineColor(Exp(.get) { "color" })
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 1.2; 14; 3.5; 17; 7 })
            .lineOpacity(focusDims ? 0.35 : 1)
            .lineCap(.round)
            .lineJoin(.round)
            .lineEmissiveStrength(0.9)
        // Logo stack per station (OSE / Proastiakos / Metro / Tram), see MapIcons.
        SymbolLayer(id: "rail-stations", source: "network-stations")
            .slot(.top)
            .minZoom(10.5)
            .iconImage(Exp(.concat) { "icon-"; Exp(.get) { "icon" } })
            .iconSize(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10.5; 0.55; 13; 0.8; 16; 1.1 })
            .iconAllowOverlap(Exp(.step) { Exp(.zoom); false; 13; true })
            .symbolSortKey(Exp(.length) { Exp(.get) { "logos" } })
        SymbolLayer(id: "rail-station-labels", source: "network-stations")
            .slot(.top)
            .minZoom(13)
            .textField(Locale.prefersGreek ? Exp(.get) { "name" } : Exp(.coalesce) { Exp(.get) { "nameEn" }; Exp(.get) { "name" } })
            .textSize(12)
            .textColor(colorScheme == .dark ? .white : UIColor(white: 0.1, alpha: 1))
            .textHaloColor(colorScheme == .dark ? UIColor(white: 0, alpha: 0.8) : .white)
            .textHaloWidth(1.5)
            .textOffset(x: 0, y: 1.5)
            .textAnchor(.top)
            .textOptional(true)
    }

    @MapStyleContentBuilder private var busStopLayers: some MapStyleContent {
        GeoJSONSource(id: "bus-stops").data(.featureCollection(showBusStops ? busStops : emptyFC))
        // Blue bus, purple trolleybus, or a stack of both; KTEL and municipal get their own.
        SymbolLayer(id: "bus-stops", source: "bus-stops")
            .slot(.top)
            .minZoom(15)
            .iconImage(Exp(.concat) { "icon-"; Exp(.get) { "icon" } })
            .iconSize(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 15; 0.7; 18; 1.1 })
            .iconAllowOverlap(Exp(.step) { Exp(.zoom); false; 17; true })
    }

    /// True while a line or trip is focused: the rest of the network fades back.
    private var focusDims: Bool { model.focusLine != nil || model.focusItinerary != nil }

    @MapStyleContentBuilder private var focusLayers: some MapStyleContent {
        GeoJSONSource(id: "focus-line").data(.featureCollection(focusLineFeatures))
        GeoJSONSource(id: "focus-stops").data(.featureCollection(focusStopFeatures))
        GeoJSONSource(id: "focus-point").data(.featureCollection(focusPointFeatures))

        LineLayer(id: "focus-casing", source: "focus-line")
            .slot(.top)
            .lineColor(.white)
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 5; 16; 12 })
            .lineCap(.round).lineJoin(.round)
        LineLayer(id: "focus-line", source: "focus-line")
            .slot(.top)
            .lineColor(Exp(.get) { "color" })
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 3; 16; 8 })
            .lineCap(.round).lineJoin(.round)
            .lineEmissiveStrength(1)
        CircleLayer(id: "focus-stops", source: "focus-stops")
            .slot(.top)
            .minZoom(12)
            .circleColor(.white)
            .circleRadius(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 12; 2.5; 16; 5.5 })
            .circleStrokeColor(Exp(.get) { "color" })
            .circleStrokeWidth(2)
            .circleEmissiveStrength(1)
        CircleLayer(id: "focus-point-halo", source: "focus-point")
            .slot(.top)
            .circleColor(UIColor.systemBlue.withAlphaComponent(0.2))
            .circleRadius(22)
        CircleLayer(id: "focus-point", source: "focus-point")
            .slot(.top)
            .circleColor(.systemBlue)
            .circleRadius(8)
            .circleStrokeColor(.white)
            .circleStrokeWidth(3)
            .circleEmissiveStrength(1)
    }

    @MapStyleContentBuilder private var itineraryLayers: some MapStyleContent {
        GeoJSONSource(id: "itinerary").data(.featureCollection(itineraryFeatures))
        LineLayer(id: "itinerary-ride-casing", source: "itinerary")
            .slot(.top)
            .filter(Exp(.eq) { Exp(.get) { "kind" }; "ride" })
            .lineColor(.white)
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 6; 16; 13 })
            .lineCap(.round).lineJoin(.round)
        LineLayer(id: "itinerary-ride", source: "itinerary")
            .slot(.top)
            .filter(Exp(.eq) { Exp(.get) { "kind" }; "ride" })
            .lineColor(Exp(.get) { "color" })
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 4; 16; 9 })
            .lineCap(.round).lineJoin(.round)
            .lineEmissiveStrength(1)
        LineLayer(id: "itinerary-walk", source: "itinerary")
            .slot(.top)
            .filter(Exp(.neq) { Exp(.get) { "kind" }; "ride" })
            .lineColor(.systemBlue)
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 2.5; 16; 5 })
            .lineDashArray([0.1, 1.8])
            .lineCap(.round)
            .lineEmissiveStrength(1)
    }

    @MapStyleContentBuilder private var bikeLayers: some MapStyleContent {
        GeoJSONSource(id: "bikes").data(.featureCollection(bikes))
        CircleLayer(id: "bike-stations", source: "bikes")
            .slot(.top)
            .minZoom(12)
            .circleColor(Exp(.switchCase) { Exp(.gt) { Exp(.get) { "bikes" }; 0 }; "#34C759"; "#8E8E93" })
            .circleRadius(9)
            .circleStrokeColor(.white)
            .circleStrokeWidth(2)
            .circleEmissiveStrength(1)
        SymbolLayer(id: "bike-glyphs", source: "bikes")
            .slot(.top)
            .minZoom(12)
            .iconImage("bike-glyph")
            .iconColor(.white)
            .iconAllowOverlap(true)
    }

    @MapStyleContentBuilder private var ticketLayers: some MapStyleContent {
        GeoJSONSource(id: "tickets").data(.featureCollection(tickets))
        CircleLayer(id: "ticket-points", source: "tickets")
            .slot(.top)
            .minZoom(13)
            .circleColor(Exp(.match) { Exp(.get) { "kind" }; "card"; "#AF52DE"; "elevator"; "#5AC8FA"; "#FF9500" })
            .circleRadius(8)
            .circleStrokeColor(.white)
            .circleStrokeWidth(2)
            .circleEmissiveStrength(1)
        SymbolLayer(id: "ticket-glyphs", source: "tickets")
            .slot(.top)
            .minZoom(13)
            .iconImage("ticket-glyph")
            .iconColor(.white)
            .iconSize(0.8)
            .iconAllowOverlap(true)
    }

    /// Solid = GPS-tracked (filled with the line color); hollow = schedule estimate (white with a
    /// line-colored ring). Data is pushed every animation frame via `updateGeoJSONSource`.
    @MapStyleContentBuilder private var vehicleLayers: some MapStyleContent {
        GeoJSONSource(id: "vehicles").data(.featureCollection(emptyFC))
        CircleLayer(id: "vehicle-body", source: "vehicles")
            .slot(.top)
            .circleRadius(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 5; 14; 9; 17; 13 })
            .circleColor(Exp(.switchCase) { Exp(.get) { "gps" }; Exp(.get) { "color" }; "#FFFFFF" })
            .circleStrokeColor(Exp(.switchCase) { Exp(.get) { "gps" }; "#FFFFFF"; Exp(.get) { "color" } })
            .circleStrokeWidth(Exp(.switchCase) { Exp(.get) { "gps" }; 2; 3 })
            .circlePitchAlignment(.map)
            .circleEmissiveStrength(1)
        SymbolLayer(id: "vehicle-arrow", source: "vehicles")
            .slot(.top)
            .minZoom(12)
            .iconImage("vehicle-arrow")
            .iconColor(Exp(.switchCase) { Exp(.get) { "gps" }; Exp(.get) { "text" }; Exp(.get) { "color" } })
            .iconSize(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 12; 0.45; 17; 0.75 })
            .iconRotate(Exp(.get) { "bearing" })
            .iconRotationAlignment(.map)
            .iconAllowOverlap(true)
            .iconIgnorePlacement(true)
    }

    // MARK: Feature builders

    private var focusLineFeatures: FeatureCollection {
        guard let d = model.focusLine else { return emptyFC }
        // Draw each distinct shape once (both directions usually overlap).
        var seen = Set<Int>()
        let features = d.patterns.compactMap { p -> Feature? in
            let coords = p.coordinates
            guard coords.count > 1, seen.insert(coords.count).inserted else { return nil }
            var f = Feature(geometry: .lineString(LineString(coords)))
            f.properties = ["color": .string(d.line.color)]
            return f
        }
        return FeatureCollection(features: features)
    }

    private var focusStopFeatures: FeatureCollection {
        guard let d = model.focusLine else { return emptyFC }
        return FeatureCollection(features: d.stops.values.map { s in
            var f = Feature(geometry: .point(Point(s.coordinate)))
            f.properties = ["id": .string(s.id), "color": .string(d.line.color)]
            return f
        })
    }

    private var focusPointFeatures: FeatureCollection {
        let c = model.focusPlace?.coordinate ?? model.focusStop?.coordinate
        guard let c else { return emptyFC }
        return FeatureCollection(features: [Feature(geometry: .point(Point(c)))])
    }

    private var itineraryFeatures: FeatureCollection {
        guard let it = model.focusItinerary else { return emptyFC }
        return FeatureCollection(features: it.legs.compactMap { leg in
            var coords = leg.coordinates
            if coords.count < 2 { coords = [leg.from.coordinate, leg.to.coordinate] }
            var f = Feature(geometry: .lineString(LineString(coords)))
            f.properties = ["kind": .string(leg.kind.rawValue), "color": .string(leg.color ?? "#007AFF")]
            return f
        })
    }

    private func vehicleFeatures() -> FeatureCollection {
        let lines = model.catalog.linesById
        return FeatureCollection(features: model.vehicles.rendered.map { r in
            let line = lines[r.vehicle.line]
            var f = Feature(geometry: .point(Point(r.coordinate)))
            f.identifier = .string(r.id)
            f.properties = [
                "id": .string(r.id),
                "gps": .boolean(r.vehicle.isGPS),
                "color": .string(line?.color ?? "#007AFF"),
                "text": .string(line?.textColor ?? "#FFFFFF"),
                "bearing": .number(r.bearing),
            ]
            return f
        })
    }

    // MARK: Data loading

    private func rebuildStaticSources() {
        if let data = model.catalog.networkGeoJSON, let n = try? JSONDecoder().decode(NetworkGeo.self, from: data) {
            network = n
        }
        busStops = FeatureCollection(features: model.catalog.stops.filter { !$0.isStation }.map { s in
            var f = Feature(geometry: .point(Point(s.coordinate)))
            f.properties = ["id": .string(s.id), "icon": .string(MapIcons.stopKey(for: s))]
            return f
        })
    }

    private func loadBikes() async {
        guard showBikes, let list = try? await APIClient.shared.bikes() else { return }
        bikes = FeatureCollection(features: list.map { b in
            var f = Feature(geometry: .point(Point(CLLocationCoordinate2D(latitude: b.lat, longitude: b.lon))))
            f.properties = ["id": .string(b.id), "name": .string(b.name), "bikes": .number(Double(b.bikes))]
            return f
        })
    }

    private func loadTickets() async {
        guard showTickets, let list = try? await APIClient.shared.pointsOfService() else { return }
        tickets = FeatureCollection(features: list.map { p in
            var f = Feature(geometry: .point(Point(CLLocationCoordinate2D(latitude: p.lat, longitude: p.lon))))
            f.properties = ["id": .string(p.id), "kind": .string(p.kind.rawValue), "name": .string(p.name)]
            return f
        })
    }

    // MARK: Camera

    private func fitFocusLine() {
        guard let d = model.focusLine else { return }
        let coords = d.patterns.flatMap(\.coordinates)
        guard coords.count > 1 else { return }
        withViewportAnimation(.fly(duration: 1.0)) {
            viewport = .overview(geometry: MultiPoint(coords), geometryPadding: EdgeInsets(top: 120, leading: 40, bottom: 380, trailing: 40))
        }
    }

    private func fitItinerary() {
        guard let it = model.focusItinerary else { return }
        let coords = it.legs.flatMap { $0.coordinates.isEmpty ? [$0.from.coordinate, $0.to.coordinate] : $0.coordinates }
        guard coords.count > 1 else { return }
        withViewportAnimation(.fly(duration: 1.0)) {
            viewport = .overview(geometry: MultiPoint(coords), geometryPadding: EdgeInsets(top: 120, leading: 40, bottom: 420, trailing: 40))
        }
    }

    private func recenter() {
        withViewportAnimation(.default(maxDuration: 1)) {
            viewport = .followPuck(zoom: 15.5, bearing: .constant(0), pitch: 50)
        }
    }

    // MARK: Taps

    private func tapStop(_ feature: QueriedFeature) -> Bool {
        guard case .string(let id)? = feature.feature.properties?["id"], let stop = model.catalog.stop(id) else { return false }
        model.openStop(stop)
        return true
    }

    private func tapVehicle(_ feature: QueriedFeature) -> Bool {
        guard case .string(let id)? = feature.feature.properties?["id"],
              let v = model.vehicles.vehicles.first(where: { $0.id == id })
        else { return false }
        Haptics.select()
        withAnimation(.snappy) { selectedVehicle = v }
        return true
    }

    private func dropPin(_ c: CLLocationCoordinate2D) {
        Haptics.rigid()
        model.open(.plan(PlanEndpoint(name: String(localized: "Dropped pin"), lat: c.latitude, lon: c.longitude)))
    }
}

/// `/api/network` payload.
struct NetworkGeo: Decodable {
    var lines: FeatureCollection
    var stations: FeatureCollection
    static let empty = NetworkGeo(lines: FeatureCollection(features: []), stations: FeatureCollection(features: []))
}
