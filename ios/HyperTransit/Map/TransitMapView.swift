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
    @State private var bikeStations: [BikeStation] = []
    @State private var selectedBike: BikeStation?
    @State private var tickets = FeatureCollection(features: [])
    /// Rail station markers by every member stop id (a cluster covers a metro + Proastiakos pair).
    @State private var stationsByMember: [String: StationMarker] = [:]
    @State private var lightTick = Date()
    @State private var inertia = CameraInertia()
    @State private var mapHeight: CGFloat = 800

    private let emptyFC = FeatureCollection(features: [])

    var body: some View {
        MapReader { proxy in
            Map(viewport: $viewport) {
                Puck2D(bearing: .heading)
                    .showsAccuracyRing(true)

                MapImages.vehicleArrow
                MapImages.routeArrow
                MapImages.bike

                // Drawing order, bottom to top: lines, then everything that sits on them, so a
                // focused route never covers a station or stop icon.
                networkLineLayers
                focusLineLayers
                itineraryLayers
                focusStopLayers
                if showBikes { bikeLayers }
                if showTickets { ticketLayers }
                stationLayers
                busStopLayers
                vehicleLayers

                // The selected station or stop, grown with its name beside it (its map icon is hidden).
                if let sel = selectedMarker {
                    MapViewAnnotation(coordinate: sel.coordinate) {
                        SelectedStopMarker(icon: MapIcons.cachedImage(for: sel.iconKey, size: sel.isBusStop ? 18 : 22), name: sel.name, baseScale: sel.isBusStop ? 0.85 : 1.1)
                            .id(sel.id)
                    }
                    .allowOverlap(true)
                    .allowOverlapWithPuck(true)
                    .ignoreCameraPadding(true)
                    .variableAnchors([ViewAnnotationAnchorConfig(anchor: .center)])
                }
                // The tapped bike station: its scheme and what it has now.
                if showBikes, let b = selectedBike {
                    MapViewAnnotation(coordinate: b.coordinate) {
                        BikeCallout(station: b).id(b.id)
                    }
                    .allowOverlap(true)
                    .ignoreCameraPadding(true)
                    .variableAnchors([ViewAnnotationAnchorConfig(anchor: .bottom)])
                }
                // A dropped pin or a place from search.
                if let pin = pinCoordinate {
                    MapViewAnnotation(coordinate: pin) {
                        DroppedPinMarker().id("\(pin.latitude),\(pin.longitude)")
                    }
                    .allowOverlap(true)
                    // Mapbox otherwise hides it as soon as its frame touches the location dot,
                    // which zooming out always brings about, or passes under the sheet.
                    .allowOverlapWithPuck(true)
                    .ignoreCameraPadding(true)
                    // The marker's tip is at the center of its frame.
                    .variableAnchors([ViewAnnotationAnchorConfig(anchor: .center)])
                }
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
            .onLayerTapGesture("rail-station-labels") { feature, _ in tapStop(feature) }
            .onLayerTapGesture("bus-stops") { feature, _ in tapStop(feature) }
            .onLayerTapGesture("focus-stops") { feature, _ in tapStop(feature) }
            .onLayerTapGesture("vehicle-body") { feature, _ in tapVehicle(feature) }
            .onLayerTapGesture("bike-stations") { feature, _ in tapBike(feature) }
            .onMapLongPressGesture { ctx in dropPin(ctx, map: proxy.map) }
            .gestureHandlers(MapGestureHandlers(onBegin: { _ in inertia.attach(to: proxy.map) }))
            .onMapTapGesture { _ in
                if selectedBike != nil { selectedBike = nil }
                if selectedVehicle != nil { withAnimation(.snappy) { selectedVehicle = nil } }
            }
            .onStyleLoaded { _ in
                if let map = proxy.map { MapIcons.register(in: map) }
                inertia.attach(to: proxy.map)
            }
            .ignoresSafeArea()
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { mapHeight = $0 }
            .onChange(of: model.vehicles.frame) { _, _ in
                proxy.map?.updateGeoJSONSource(withId: "vehicles", geoJSON: .featureCollection(vehicleFeatures()))
            }
            .onChange(of: model.vehicles.source) { _, _ in
                // The card's vehicle belongs to the page that was just left.
                if selectedVehicle != nil { withAnimation(.snappy) { selectedVehicle = nil } }
            }
            .onChange(of: model.cameraRequest) { _, req in
                guard let req else { return }
                inertia.stop()
                withViewportAnimation(.fly(duration: 1.1)) {
                    viewport = .camera(center: req.center, zoom: req.zoom, bearing: 0, pitch: 45)
                }
            }
            .onChange(of: model.focusRoute?.id) { _, _ in fitFocusLine() }
            .onChange(of: model.recenterToken) { _, _ in recenter() }
            .onChange(of: model.focusItinerary) { _, _ in fitItinerary() }
        }
        .task(id: model.catalog.isLoaded) { rebuildStaticSources() }
        .task(id: showBikes) { await loadBikes() }
        .task(id: "\(showTickets)|\(stationsByMember.count)") { await loadTickets() }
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

    @MapStyleContentBuilder private var networkLineLayers: some MapStyleContent {
        GeoJSONSource(id: "network-lines").data(.featureCollection(network.lines))
        GeoJSONSource(id: "network-stations").data(.featureCollection(network.stations))

        // The focused line is drawn on its own (focus layers); leaving its network copy out keeps
        // a slightly different shape from showing through as a second, offset line.
        LineLayer(id: "rail-casing", source: "network-lines")
            .slot(.middle)
            .filter(Exp(.neq) { Exp(.get) { "id" }; model.focusLine?.line.id ?? "" })
            .lineColor(.white)
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 2.5; 14; 6; 17; 11 })
            .lineOffset(Self.laneOffset)
            .lineOpacity(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 0.5; 13; 0.9 })
            .lineCap(.round)
            .lineJoin(.round)
        LineLayer(id: "rail-lines", source: "network-lines")
            .slot(.middle)
            .filter(Exp(.neq) { Exp(.get) { "id" }; model.focusLine?.line.id ?? "" })
            .lineColor(Exp(.get) { "color" })
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 1.2; 14; 3.5; 17; 7 })
            .lineOffset(Self.laneOffset)
            .lineOpacity(focusDims ? 0.35 : 1)
            .lineCap(.round)
            .lineJoin(.round)
            .lineEmissiveStrength(0.9)
    }

    /// Lines on shared track run side by side: the backend gives each piece its lane (`offset`, in
    /// line widths), and this spaces the lanes a little wider than the lines at every zoom.
    private static var laneOffset: Exp {
        func lane(_ width: Double) -> Exp {
            Exp(.product) { Exp(.coalesce) { Exp(.get) { "offset" }; 0 }; width }
        }
        return Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; lane(1.5); 14; lane(4.3); 17; lane(8.4) }
    }

    @MapStyleContentBuilder private var stationLayers: some MapStyleContent {
        // Logo stack per station (OSE / Proastiakos / Metro / Tram), see MapIcons.
        SymbolLayer(id: "rail-stations", source: "network-stations")
            .slot(.top)
            .minZoom(10.5)
            .filter(Exp(.neq) { Exp(.get) { "id" }; selectedMarker?.id ?? "" })
            .iconImage(Exp(.concat) { "icon-"; Exp(.get) { "icon" } })
            .iconSize(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10.5; 0.55; 13; 0.8; 16; 1.1 })
            .iconAllowOverlap(Exp(.step) { Exp(.zoom); false; 13; true })
            .symbolSortKey(Exp(.length) { Exp(.get) { "logos" } })
        SymbolLayer(id: "rail-station-labels", source: "network-stations")
            .slot(.top)
            .minZoom(13)
            .filter(Exp(.neq) { Exp(.get) { "id" }; selectedMarker?.id ?? "" })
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
            .filter(Exp(.neq) { Exp(.get) { "id" }; selectedMarker?.id ?? "" })
            .iconImage(Exp(.concat) { "icon-"; Exp(.get) { "icon" } })
            .iconSize(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 15; 0.7; 18; 1.1 })
            .iconAllowOverlap(Exp(.step) { Exp(.zoom); false; 17; true })
    }

    /// True while a line or trip is focused: the rest of the network fades back.
    private var focusDims: Bool { model.focusLine != nil || model.focusItinerary != nil }

    @MapStyleContentBuilder private var focusLineLayers: some MapStyleContent {
        GeoJSONSource(id: "focus-line").data(.featureCollection(focusLineFeatures))
        GeoJSONSource(id: "focus-stops").data(.featureCollection(focusStopFeatures))
        // A route that comes back along its own street keeps to the right of travel, so the two
        // passes sit side by side like the real buses do. Others stay on the center line.
        let k = model.focusRoute?.retraces == true ? 1.0 : 0.0

        LineLayer(id: "focus-casing", source: "focus-line")
            .slot(.top)
            .lineColor(.white)
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 5.5; 16; 11.5 })
            .lineOffset(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 11; 0; 13; 3.2 * k; 16; 5.5 * k })
            .lineCap(.round).lineJoin(.round)
        LineLayer(id: "focus-line", source: "focus-line")
            .slot(.top)
            .lineColor(Exp(.get) { "color" })
            .lineWidth(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 3.5; 16; 8 })
            .lineOffset(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 11; 0; 13; 3.2 * k; 16; 5.5 * k })
            .lineCap(.round).lineJoin(.round)
            .lineEmissiveStrength(1)
        // Which way it runs.
        SymbolLayer(id: "focus-arrows", source: "focus-line")
            .slot(.top)
            .minZoom(12.5)
            .symbolPlacement(.line)
            .symbolSpacing(64)
            .iconImage("route-arrow")
            .iconSize(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 12.5; 0.65; 16; 1 })
            // Icon offsets scale with the icon, so these are the line's offsets over its size.
            .iconOffset(Exp(.interpolate) {
                Exp(.linear); Exp(.zoom)
                12.5; Exp(.literal) { [0.0, 2.4 * k / 0.65] }
                16; Exp(.literal) { [0.0, 5.5 * k] }
            })
            .iconRotationAlignment(.map)
            .iconPitchAlignment(.map)
            .iconKeepUpright(false)
            .iconAllowOverlap(true)
            .iconIgnorePlacement(true)
            .iconEmissiveStrength(1)
    }

    @MapStyleContentBuilder private var focusStopLayers: some MapStyleContent {
        CircleLayer(id: "focus-stops", source: "focus-stops")
            .slot(.top)
            .minZoom(12)
            .circleColor(.white)
            .circleRadius(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 12; 2.5; 16; 5.5 })
            .circleStrokeColor(Exp(.get) { "color" })
            .circleStrokeWidth(2)
            .circleEmissiveStrength(1)
        // Where it starts and ends, readable from the whole-route view.
        CircleLayer(id: "focus-terminals", source: "focus-stops")
            .slot(.top)
            .filter(Exp(.eq) { Exp(.get) { "terminal" }; true })
            .circleColor(.white)
            .circleRadius(Exp(.interpolate) { Exp(.linear); Exp(.zoom); 10; 4.5; 16; 7.5 })
            .circleStrokeColor(Exp(.get) { "color" })
            .circleStrokeWidth(3)
            .circleEmissiveStrength(1)
        SymbolLayer(id: "focus-terminal-labels", source: "focus-stops")
            .slot(.top)
            .filter(Exp(.eq) { Exp(.get) { "terminal" }; true })
            .textField(Exp(.get) { "name" })
            .textSize(13)
            .textColor(colorScheme == .dark ? .white : UIColor(white: 0.1, alpha: 1))
            .textHaloColor(colorScheme == .dark ? UIColor(white: 0, alpha: 0.8) : .white)
            .textHaloWidth(1.8)
            .textOffset(x: 0, y: 1.0)
            .textAnchor(.top)
            .textEmissiveStrength(1)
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
            // Green: has bikes. Gray: empty. Blue: nobody publishes its count.
            .circleColor(Exp(.switchCase) { Exp(.lt) { Exp(.get) { "bikes" }; 0 }; "#5B8DEF"; Exp(.gt) { Exp(.get) { "bikes" }; 0 }; "#34C759"; "#8E8E93" })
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

    /// One icon per point (see `MapIcons.posKinds`). A booth right next to a station steps
    /// aside (`offset`, worked out in `loadTickets`) so the station icon stays clear.
    @MapStyleContentBuilder private var ticketLayers: some MapStyleContent {
        GeoJSONSource(id: "tickets").data(.featureCollection(tickets))
        SymbolLayer(id: "ticket-points", source: "tickets")
            .slot(.top)
            .minZoom(13)
            .iconImage(Exp(.concat) { "pos-"; Exp(.get) { "kind" } })
            .iconOffset(Exp(.get) { "offset" })
            .iconAllowOverlap(true)
            .iconIgnorePlacement(true)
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

    /// The focused line in the variant and direction picked on its page: one shape, so 314, 314Β
    /// and 314Γ (or the two directions) never pile up on each other.
    private var focusLineFeatures: FeatureCollection {
        guard let d = model.focusLine, let route = model.focusRoute, route.coordinates.count > 1 else { return emptyFC }
        var f = Feature(geometry: .lineString(LineString(route.coordinates)))
        f.properties = ["color": .string(d.line.color)]
        return FeatureCollection(features: [f])
    }

    private var focusStopFeatures: FeatureCollection {
        guard let d = model.focusLine, let p = model.focusRoute?.pattern else { return emptyFC }
        let greek = Locale.prefersGreek
        return FeatureCollection(features: p.stops.compactMap { d.stops[$0] }.map { s in
            var f = Feature(geometry: .point(Point(s.coordinate)))
            f.properties = [
                "id": .string(s.id),
                "color": .string(d.line.color),
                "name": .string(s.displayName(greek: greek)),
                // Rail stations have their own icon and label on the map already.
                "terminal": .boolean(!s.isStation && (s.id == p.stops.first || s.id == p.stops.last)),
            ]
            return f
        })
    }

    /// What the selected-stop marker shows. Rail stations use their network marker (cluster id,
    /// logo stack, position), so the marker sits exactly where the hidden icon was.
    private var selectedMarker: (id: String, coordinate: CLLocationCoordinate2D, iconKey: String, isBusStop: Bool, name: String)? {
        guard let s = model.focusStop else { return nil }
        let greek = Locale.prefersGreek
        if let st = stationsByMember[s.id] {
            return (st.id, st.coordinate, st.icon, false, greek ? st.name : (st.nameEn ?? st.name))
        }
        if s.isStation { return (s.id, s.coordinate, MapIcons.railKey(for: s), false, s.displayName(greek: greek)) }
        return (s.id, s.coordinate, MapIcons.stopKey(for: s), true, s.displayName(greek: greek))
    }

    private var pinCoordinate: CLLocationCoordinate2D? {
        model.droppedPin?.coordinate ?? model.focusPlace?.coordinate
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
        return FeatureCollection(features: model.vehicles.rendered.filter { model.isShown($0.vehicle) }.map { r in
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
            var byMember: [String: StationMarker] = [:]
            for f in n.stations.features {
                guard let m = StationMarker(f, catalog: model.catalog) else { continue }
                for id in m.members { byMember[id] = m }
            }
            stationsByMember = byMember
        }
        busStops = FeatureCollection(features: model.catalog.stops.filter { !$0.isStation }.map { s in
            var f = Feature(geometry: .point(Point(s.coordinate)))
            f.properties = ["id": .string(s.id), "icon": .string(MapIcons.stopKey(for: s))]
            return f
        })
    }

    private func loadBikes() async {
        guard showBikes, let list = try? await APIClient.shared.bikes() else { return }
        bikeStations = list
        bikes = FeatureCollection(features: list.map { b in
            var f = Feature(geometry: .point(Point(CLLocationCoordinate2D(latitude: b.lat, longitude: b.lon))))
            f.properties = ["id": .string(b.id), "name": .string(b.name), "bikes": .number(b.hasCounts ? Double(b.bikes) : -1)]
            return f
        })
    }

    private func loadTickets() async {
        guard showTickets, let list = try? await APIClient.shared.pointsOfService() else { return }
        let stations = Array(Dictionary(stationsByMember.values.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a }).values)
        tickets = FeatureCollection(features: list.map { p in
            let c = CLLocationCoordinate2D(latitude: p.lat, longitude: p.lon)
            var f = Feature(geometry: .point(Point(c)))
            let offset = Self.ticketOffset(c, stations: stations)
            f.properties = [
                "id": .string(p.id),
                "kind": .string(p.kind.rawValue),
                "name": .string(p.name),
                "offset": .array([.number(Double(offset.dx)), .number(Double(offset.dy))]),
            ]
            return f
        })
    }

    /// Screen offset (px) that moves a booth sitting on a station out from under the station's
    /// icon: away from the station, just past the edge of its logo stack (to the right when they
    /// share the exact spot).
    private static func ticketOffset(_ c: CLLocationCoordinate2D, stations: [StationMarker]) -> CGVector {
        let near = stations
            .map { ($0, Geo.distance(c, $0.coordinate)) }
            .filter { $0.1 < 45 }
            .min { $0.1 < $1.1 }
        guard let (st, _) = near else { return .zero }
        let east = (c.longitude - st.coordinate.longitude) * cos(c.latitude * .pi / 180) * 111_320
        let north = (c.latitude - st.coordinate.latitude) * 110_540
        let len = hypot(east, north)
        let (ux, uy) = len < 3 ? (1.0, 0.0) : (east / len, -north / len)
        // Station icon at z16 (size 1.1) plus half a booth icon and a small gap.
        let logos = Double(st.icon.split(separator: "+").count)
        let halfWidth = (22 * logos - 3.5 * (logos - 1) + 4) * 1.1 / 2
        let halfHeight = 26 * 1.1 / 2
        let reach = abs(ux) * halfWidth + abs(uy) * halfHeight + 13
        return CGVector(dx: CGFloat(ux * reach), dy: CGFloat(uy * reach))
    }

    // MARK: Camera

    private func fitFocusLine() {
        guard let coords = model.focusRoute?.coordinates, coords.count > 1 else { return }
        inertia.stop()
        withViewportAnimation(.fly(duration: 1.0)) {
            viewport = .overview(geometry: MultiPoint(coords), geometryPadding: EdgeInsets(top: 120, leading: 40, bottom: 380, trailing: 40))
        }
    }

    private func fitItinerary() {
        guard let it = model.focusItinerary else { return }
        let coords = it.legs.flatMap { $0.coordinates.isEmpty ? [$0.from.coordinate, $0.to.coordinate] : $0.coordinates }
        guard coords.count > 1 else { return }
        inertia.stop()
        withViewportAnimation(.fly(duration: 1.0)) {
            viewport = .overview(geometry: MultiPoint(coords), geometryPadding: EdgeInsets(top: 120, leading: 40, bottom: 420, trailing: 40))
        }
    }

    private func recenter() {
        inertia.stop()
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

    private func tapBike(_ feature: QueriedFeature) -> Bool {
        guard case .string(let id)? = feature.feature.properties?["id"], let b = bikeStations.first(where: { $0.id == id }) else { return false }
        Haptics.select()
        selectedBike = selectedBike?.id == id ? nil : b
        return true
    }

    private func dropPin(_ ctx: InteractionContext, map: MapboxMap?) {
        // A tilted map shows sky at the top; there is no ground under it to pin.
        guard ctx.isOnSurface else { return }
        Haptics.rigid()
        inertia.stop()
        model.dropPin(at: ctx.coordinate)
        // The pin's page covers the lower part of the map: slide a pin dropped there up into view.
        let lowest = mapHeight * 0.48
        guard let map, ctx.point.y > lowest else { return }
        let camera = map.cameraState
        let middle = map.point(for: camera.center)
        let center = map.coordinate(for: CGPoint(x: middle.x, y: middle.y + ctx.point.y - mapHeight * 0.36))
        withViewportAnimation(.easeOut(duration: 0.45)) {
            viewport = .camera(center: center, zoom: camera.zoom, bearing: camera.bearing, pitch: camera.pitch)
        }
    }
}

/// A rail station marker from `/api/network` (one per cross-operator cluster).
struct StationMarker {
    let id: String
    let members: [String]
    let icon: String
    let name: String
    let nameEn: String?
    let coordinate: CLLocationCoordinate2D

    @MainActor init?(_ f: Feature, catalog: Catalog) {
        guard case .string(let id)? = f.properties?["id"], case .string(let icon)? = f.properties?["icon"] else { return nil }
        var members: [String] = [id]
        if case .array(let arr)? = f.properties?["members"] {
            members = arr.compactMap { v -> String? in
                if case .string(let s)? = v { return s }
                return nil
            }
        }
        var name = catalog.stop(id)?.name ?? ""
        if case .string(let n)? = f.properties?["name"] { name = n }
        var nameEn: String?
        if case .string(let n)? = f.properties?["nameEn"] { nameEn = n }
        var coordinate = catalog.stop(id)?.coordinate
        if case .point(let p)? = f.geometry { coordinate = p.coordinates }
        guard let coordinate else { return nil }
        self.id = id
        self.members = members.contains(id) ? members : members + [id]
        self.icon = icon
        self.name = name
        self.nameEn = nameEn
        self.coordinate = coordinate
    }
}

/// `/api/network` payload.
struct NetworkGeo: Decodable {
    var lines: FeatureCollection
    var stations: FeatureCollection
    static let empty = NetworkGeo(lines: FeatureCollection(features: []), stations: FeatureCollection(features: []))
}
