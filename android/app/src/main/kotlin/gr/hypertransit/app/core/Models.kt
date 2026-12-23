package gr.hypertransit.app.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Mirrors backend/src/lib/types.ts (and ios/HyperTransit/Core/Models.swift).

/** Unknown keys are fine (the backend may be newer); nulls are left out of what we send, like iOS. */
val AppJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

data class LatLon(val lat: Double, val lon: Double)

/** [lon, lat] pairs, as the backend sends shapes. */
fun List<List<Double>>.toLatLon(): List<LatLon> = mapNotNull { if (it.size >= 2) LatLon(it[1], it[0]) else null }

@Serializable(with = ModeSerializer::class)
enum class Mode(val key: String) {
    METRO("metro"), TRAM("tram"), SUBURBAN("suburban"), RAIL("rail"), BUS("bus"), TROLLEY("trolley"), MUNICIPAL("municipal");

    /** Rail modes are always drawn on the map. */
    val isRail: Boolean get() = this == METRO || this == TRAM || this == SUBURBAN || this == RAIL

    companion object {
        fun of(key: String?): Mode? = entries.firstOrNull { it.key == key }

        /** Order of the Lines page tabs. */
        val tabs = listOf(METRO, TRAM, SUBURBAN, BUS, TROLLEY, MUNICIPAL)
    }
}

/** An unknown mode reads as a bus rather than failing the whole answer. */
object ModeSerializer : KSerializer<Mode> {
    override val descriptor = PrimitiveSerialDescriptor("Mode", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder) = Mode.of(decoder.decodeString()) ?: Mode.BUS
    override fun serialize(encoder: Encoder, value: Mode) = encoder.encodeString(value.key)
}

@Serializable(with = LineSerializer::class)
data class Line(
    val id: String,
    val mode: Mode,
    val label: String,
    val name: String,
    val nameEn: String?,
    val color: String,
    val textColor: String,
    val source: String,
) {
    fun displayName(greek: Boolean): String = if (greek) name else nameEn ?: name
}

/** Tolerant: one odd line upstream (missing label, unknown mode) must not empty the whole list. */
object LineSerializer : KSerializer<Line> {
    override val descriptor = JsonObject.serializer().descriptor

    override fun deserialize(decoder: Decoder): Line {
        val o = JsonObject.serializer().deserialize(decoder)
        fun str(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val id = str("id") ?: throw kotlinx.serialization.SerializationException("line without id")
        val label = str("label")?.takeIf { it.isNotEmpty() } ?: id.split(":").last { it.isNotEmpty() }
        return Line(
            id = id,
            mode = Mode.of(str("mode")) ?: Mode.BUS,
            label = label,
            name = str("name") ?: label,
            nameEn = str("nameEn"),
            color = str("color") ?: "#6B7280",
            textColor = str("textColor") ?: "#FFFFFF",
            source = str("source") ?: "",
        )
    }

    override fun serialize(encoder: Encoder, value: Line) {
        JsonObject.serializer().serialize(
            encoder,
            JsonObject(
                buildMap {
                    put("id", JsonPrimitive(value.id))
                    put("mode", JsonPrimitive(value.mode.key))
                    put("label", JsonPrimitive(value.label))
                    put("name", JsonPrimitive(value.name))
                    value.nameEn?.let { put("nameEn", JsonPrimitive(it)) }
                    put("color", JsonPrimitive(value.color))
                    put("textColor", JsonPrimitive(value.textColor))
                    put("source", JsonPrimitive(value.source))
                },
            ),
        )
    }
}

@Serializable
data class Pattern(
    val id: String,
    val headsign: String = "",
    val direction: Int = 0,
    val stops: List<String> = emptyList(),
    /** [lon, lat] */
    val shape: List<List<Double>> = emptyList(),
) {
    val coordinates: List<LatLon> get() = shape.toLatLon()
}

@Serializable
data class Stop(
    val id: String,
    val name: String,
    val nameEn: String? = null,
    val code: String? = null,
    val lat: Double,
    val lon: Double,
    val modes: List<Mode> = emptyList(),
    val lines: List<String> = emptyList(),
) {
    val coordinate: LatLon get() = LatLon(lat, lon)
    val isStation: Boolean get() = modes.any { it.isRail }
    fun displayName(greek: Boolean): String = if (greek) name else nameEn ?: name
}

/**
 * One real route of a line. OASA files the 314 (Rafina), 314Β (Neos Voutzas) and 314Γ (Nea Makri)
 * under one number, each with a "via Panorama" version; every one of those is a variant.
 */
@Serializable
data class LineVariant(
    val id: String,
    /** The line number with its letter: "314Β". */
    val label: String,
    val title: String,
    /** What sets the run apart: "ΜΕΣΩ ΠΑΝΟΡΑΜΑΤΟΣ", "22:00-06:00". */
    val note: String? = null,
    /** Market-day, school or temporary routing. */
    val occasional: Boolean = false,
    /** Pattern ids, one per direction. */
    val patterns: List<String> = emptyList(),
)

@Serializable
data class LineDetail(
    val line: Line,
    val patterns: List<Pattern> = emptyList(),
    val variants: List<LineVariant>? = null,
    val stops: Map<String, Stop> = emptyMap(),
) {
    /**
     * Every variant, the everyday route first. An older backend sends none: then the longest
     * pattern of each direction stands in for the whole line.
     */
    val allVariants: List<LineVariant>
        get() = variants?.takeIf { it.isNotEmpty() }
            ?: listOf(LineVariant("main", line.label, line.name, patterns = mainPatterns.map { it.id }))

    /** A variant's patterns, one per direction. */
    fun patternsOf(v: LineVariant): List<Pattern> = v.patterns.mapNotNull { id -> patterns.firstOrNull { it.id == id } }

    /**
     * Patterns that run along a variant: its own, and short turns that stay on its stops. Vehicles
     * on any other pattern would float next to the drawn line.
     */
    fun patternIdsAlong(v: LineVariant): Set<String> {
        val own = patternsOf(v).flatMapTo(HashSet()) { it.stops }
        return patterns
            .filter { p -> p.id in v.patterns || p.stops.count { it in own } >= 0.9 * maxOf(p.stops.size, 1) }
            .mapTo(HashSet()) { it.id }
    }

    fun stopName(id: String?, greek: Boolean): String? = id?.let { stops[it] }?.displayName(greek)

    /** The longest pattern of each direction (0, then 1), without short-turn variants. */
    private val mainPatterns: List<Pattern>
        get() = patterns.groupBy { it.direction }.toSortedMap().values.mapNotNull { g -> g.maxByOrNull { it.stops.size } }
}

/** "gps": a real fix. Everything else is worked out from the timetable. */
@Serializable
enum class PositionKind {
    @SerialName("gps") GPS,
    @SerialName("estimate") ESTIMATE,
    @SerialName("timetable") TIMETABLE,
}

@Serializable
data class Vehicle(
    val id: String,
    val line: String,
    val mode: Mode,
    val label: String? = null,
    val headsign: String? = null,
    /** The pattern it is running, when the source says (OASA buses). */
    val pattern: String? = null,
    val lat: Double,
    val lon: Double,
    val bearing: Double? = null,
    /** Unix seconds of the fix. */
    val at: Double,
    val kind: PositionKind = PositionKind.ESTIMATE,
    val delaySec: Double? = null,
    /** m/s */
    val speed: Double? = null,
    val nextStop: String? = null,
    /** [lon, lat] ahead of the vehicle, for smooth interpolation between polls. */
    val path: List<List<Double>>? = null,
) {
    val isGps: Boolean get() = kind == PositionKind.GPS
    val coordinate: LatLon get() = LatLon(lat, lon)
}

@Serializable
data class VehiclesResponse(val updatedAt: Double = 0.0, val nextUpdateAt: Double = 0.0, val vehicles: List<Vehicle> = emptyList())

@Serializable
data class Arrival(
    val line: String,
    val stop: String,
    val headsign: String? = null,
    val at: Double,
    val scheduledAt: Double? = null,
    val delaySec: Double? = null,
    val kind: PositionKind = PositionKind.TIMETABLE,
    val vehicle: String? = null,
    val platform: String? = null,
) {
    val id: String get() = "$line|${vehicle ?: ""}|${at.toLong()}"
    val isLive: Boolean get() = kind == PositionKind.GPS

    /** OASA sometimes predicts a route the backend has no line for: there is no number or destination to show. */
    val isNameless: Boolean get() = ":route:" in line && headsign.isNullOrEmpty()
}

@Serializable
data class StopDetail(val stop: Stop? = null, val arrivals: List<Arrival> = emptyList())

@Serializable
data class ServiceAlert(
    val id: String,
    val title: String,
    val url: String? = null,
    val published: Double = 0.0,
    val from: String? = null,
    val until: String? = null,
    val modes: List<Mode> = emptyList(),
    val lines: List<String> = emptyList(),
)

@Serializable
data class BikeStation(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val bikes: Int = 0,
    val docks: Int = 0,
    val capacity: Int? = null,
)

@Serializable
data class PointOfService(
    val id: String,
    val kind: Kind,
    val name: String,
    val lat: Double,
    val lon: Double,
    val note: String? = null,
) {
    @Serializable
    enum class Kind(val key: String) {
        @SerialName("ticket") TICKET("ticket"),
        @SerialName("card") CARD("card"),
        @SerialName("elevator") ELEVATOR("elevator"),
    }
}

@Serializable
data class Place(
    val id: String,
    val name: String,
    val street: String? = null,
    val area: String? = null,
    val lat: Double,
    val lon: Double,
    val category: String? = null,
    val osmType: String,
    val osmId: Long,
) {
    val coordinate: LatLon get() = LatLon(lat, lon)
}

/** The closest address to a point on the map. */
@Serializable
data class NearestAddress(
    /** "Τοσίτσα 1", or just the street when nothing nearby has a number. */
    val street: String? = null,
    val houseNumber: String? = null,
    val area: String? = null,
)

@Serializable
data class PlaceDetails(val id: String, val name: String? = null, val tags: Tags = Tags(), val images: List<String> = emptyList()) {
    @Serializable
    data class Tags(
        val openingHours: String? = null,
        val phone: String? = null,
        val website: String? = null,
        val wheelchair: String? = null,
        val cuisine: String? = null,
        val description: String? = null,
    )
}

@Serializable
data class User(val email: String, val name: String? = null, val picture: String? = null, val isAdmin: Boolean = false)

// Account data

@Serializable
data class SavedPlace(
    val id: String,
    val kind: Kind,
    val name: String,
    val address: String? = null,
    val lat: Double,
    val lon: Double,
) {
    val coordinate: LatLon get() = LatLon(lat, lon)

    @Serializable
    enum class Kind(val key: String) {
        @SerialName("home") HOME("home"),
        @SerialName("work") WORK("work"),
        @SerialName("favorite") FAVORITE("favorite"),
    }
}

@Serializable
data class Favorite(val kind: Kind, val ref: String) {
    @Serializable
    enum class Kind(val key: String) {
        @SerialName("line") LINE("line"),
        @SerialName("stop") STOP("stop"),
    }
}

@Serializable
data class HistoryEntry(val id: String, val kind: Kind, val payload: HistoryPayload, val createdAt: Double = 0.0) {
    @Serializable
    enum class Kind(val key: String) {
        @SerialName("search") SEARCH("search"),
        @SerialName("trip") TRIP("trip"),
    }
}

/** What a recent search or trip points at. */
@Serializable
data class HistoryPayload(
    val title: String,
    val subtitle: String? = null,
    val stopId: String? = null,
    val lineId: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val osmType: String? = null,
    val osmId: Long? = null,
)

// Trip planning

@Serializable
data class LegPlace(val name: String? = null, val stop: String? = null, val lat: Double, val lon: Double) {
    val coordinate: LatLon get() = LatLon(lat, lon)
}

@Serializable
data class Leg(
    val kind: Kind,
    val mode: String = "",
    val line: String? = null,
    val lineLabel: String? = null,
    val color: String? = null,
    val textColor: String? = null,
    val headsign: String? = null,
    val from: LegPlace,
    val to: LegPlace,
    val departAt: Double,
    val arriveAt: Double,
    val realtime: Boolean = false,
    val delaySec: Double? = null,
    val distanceM: Double? = null,
    val stops: Int? = null,
    val shape: List<List<Double>> = emptyList(),
    val steps: List<Step> = emptyList(),
) {
    @Serializable
    enum class Kind(val key: String) {
        @SerialName("walk") WALK("walk"),
        @SerialName("ride") RIDE("ride"),
        @SerialName("bike") BIKE("bike"),
    }

    @Serializable
    data class Step(val turn: String = "", val street: String = "", val distanceM: Double = 0.0)

    val id: String get() = "${kind.key}-${departAt.toLong()}-${line ?: ""}"
    val transitMode: Mode? get() = Mode.of(mode)
    val coordinates: List<LatLon> get() = shape.toLatLon()

    /** The leg's shape, or a straight line when the planner sent none. */
    val drawnCoordinates: List<LatLon> get() = coordinates.takeIf { it.size >= 2 } ?: listOf(from.coordinate, to.coordinate)
}

@Serializable
data class Itinerary(
    val departAt: Double,
    val arriveAt: Double,
    val durationSec: Double,
    val transfers: Int = 0,
    val walkM: Double = 0.0,
    val legs: List<Leg> = emptyList(),
) {
    val id: String get() = "${departAt.toLong()}-${arriveAt.toLong()}-${legs.joinToString("") { it.id }}"
    val rideLegs: List<Leg> get() = legs.filter { it.kind == Leg.Kind.RIDE }
}

@Serializable
data class PlanResult(val planner: String = "", val itineraries: List<Itinerary> = emptyList())

// Indoor

@Serializable
data class IndoorMap(
    val station: Station,
    val curated: Boolean = false,
    val levelLabels: Map<String, String> = emptyMap(),
    val levels: List<String> = emptyList(),
    /** GeoJSON features, drawn by Mapbox. */
    val features: List<IndoorFeature> = emptyList(),
) {
    @Serializable
    data class Station(val id: String, val name: String, val nameEn: String? = null, val lat: Double, val lon: Double)
}

@Serializable
data class IndoorFeature(val id: String = "", val properties: Properties, val geometry: Geometry) {
    @Serializable
    data class Properties(val kind: String, val level: String? = null, val name: String? = null, val ref: String? = null)

    /** `coordinates` stays raw: its depth depends on `type` (Point, LineString, Polygon). */
    @Serializable
    data class Geometry(val type: String, val coordinates: JsonElement)

    /** Features without a level show on every level (entrances at street, lifts spanning). */
    fun isOn(level: String?): Boolean {
        val own = properties.level ?: return true
        return level == null || own.split(";").any { it.trim() == level }
    }
}

// Rail network (GET /api/network)

/** One piece of a rail line; `offset` is its sideways lane in line widths where lines share a track. */
data class NetworkLine(val id: String, val color: String, val offset: Double, val coordinates: List<LatLon>)

/** A rail station marker: one per cross-operator cluster. */
data class StationMarker(
    val id: String,
    val members: List<String>,
    /** Logo stack key: "ose+proastiakos+metro". */
    val icon: String,
    val name: String,
    val nameEn: String?,
    val coordinate: LatLon,
) {
    fun displayName(greek: Boolean): String = if (greek) name else nameEn ?: name
}

data class RailNetwork(val lines: List<NetworkLine>, val stations: List<StationMarker>) {
    companion object {
        val EMPTY = RailNetwork(emptyList(), emptyList())

        fun parse(json: String): RailNetwork {
            val root = AppJson.parseToJsonElement(json).jsonObject
            fun features(key: String) = root[key]?.jsonObject?.get("features")?.jsonArray.orEmpty().map { it.jsonObject }
            fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
            fun JsonArray.point() = LatLon(this[1].jsonPrimitive.content.toDouble(), this[0].jsonPrimitive.content.toDouble())

            val lines = features("lines").mapNotNull { f ->
                val p = f["properties"]?.jsonObject ?: return@mapNotNull null
                val coords = f["geometry"]?.jsonObject?.get("coordinates")?.jsonArray?.map { it.jsonArray.point() } ?: return@mapNotNull null
                NetworkLine(
                    id = p.text("id") ?: return@mapNotNull null,
                    color = p.text("color") ?: "#6B7280",
                    offset = (p["offset"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                    coordinates = coords,
                )
            }
            val stations = features("stations").mapNotNull { f ->
                val p = f["properties"]?.jsonObject ?: return@mapNotNull null
                val id = p.text("id") ?: return@mapNotNull null
                val members = (p["members"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                StationMarker(
                    id = id,
                    members = if (id in members) members else members + id,
                    icon = p.text("icon") ?: return@mapNotNull null,
                    name = p.text("name") ?: "",
                    nameEn = p.text("nameEn"),
                    coordinate = f["geometry"]?.jsonObject?.get("coordinates")?.jsonArray?.point() ?: return@mapNotNull null,
                )
            }
            return RailNetwork(lines, stations)
        }
    }
}

// Compact stop index (GET /api/stops): rows of [id, name, lat, lon, modes, lines]

object StopIndex {
    private val strings = ListSerializer(String.serializer())

    fun parse(json: String): List<Stop> =
        AppJson.parseToJsonElement(json).jsonObject["stops"]!!.jsonArray.map { row ->
            val r = row.jsonArray
            Stop(
                id = r[0].jsonPrimitive.content,
                name = r[1].jsonPrimitive.content,
                lat = r[2].jsonPrimitive.content.toDouble(),
                lon = r[3].jsonPrimitive.content.toDouble(),
                modes = AppJson.decodeFromJsonElement(strings, r[4]).mapNotNull(Mode::of),
                lines = AppJson.decodeFromJsonElement(strings, r[5]),
            )
        }
}

/** A piece of a street: [width] is 3 for main roads, 1 for the smallest. */
@Serializable
data class StreetLine(@SerialName("w") val width: Int = 1, @SerialName("p") val points: List<List<Double>> = emptyList()) {
    val coordinates: List<LatLon> get() = points.toLatLon()
}
