package gr.hypertransit.app.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lines, stops and the rail network, cached on disk and searched on the phone. Port of ios Core/Catalog.swift. */
class Catalog(private val api: ApiClient, private val dir: File) {
    var lines: List<Line> by mutableStateOf(emptyList())
        private set
    var stops: List<Stop> by mutableStateOf(emptyList())
        private set
    var network: RailNetwork by mutableStateOf(RailNetwork.EMPTY)
        private set
    var isLoaded: Boolean by mutableStateOf(false)
        private set

    var linesById: Map<String, Line> by mutableStateOf(emptyMap())
        private set
    private var stopsById: Map<String, Stop> by mutableStateOf(emptyMap())
    private var foldedLines: List<Pair<Line, String>> = emptyList()
    private var foldedStops: List<Pair<Stop, String>> = emptyList()

    // Loading

    /** Shows cached data at once, then refreshes whatever is older than six hours. */
    suspend fun load() {
        read("lines.json")?.let { t -> attempt { applyLines(parse { AppJson.decodeFromString<List<Line>>(t) }) } }
        read("stops.json")?.let { t -> attempt { applyStops(parse { StopIndex.parse(t) }) } }
        read("network.json")?.let { t -> attempt { network = parse { RailNetwork.parse(t) } } }
        isLoaded = lines.isNotEmpty() && stops.isNotEmpty()

        if (!isFresh("lines.json") || lines.isEmpty()) attempt {
            val fresh = api.lines()
            applyLines(fresh)
            write("lines.json", parse { AppJson.encodeToString(fresh) })
        }
        if (!isFresh("stops.json") || stops.isEmpty()) attempt {
            val text = api.stopIndexJson()
            applyStops(parse { StopIndex.parse(text) })
            write("stops.json", text)
        }
        if (!isFresh("network.json") || network.lines.isEmpty()) attempt {
            val text = api.networkJson()
            network = parse { RailNetwork.parse(text) }
            write("network.json", text)
        }
        isLoaded = lines.isNotEmpty()
    }

    private suspend fun applyLines(new: List<Line>) {
        foldedLines = parse { new.map { it to GreekText.fold("${it.label} ${it.name} ${it.nameEn ?: ""}") } }
        linesById = new.byId { it.id }
        lines = new
    }

    private suspend fun applyStops(new: List<Stop>) {
        foldedStops = parse { new.map { it to GreekText.fold("${it.name} ${it.nameEn ?: ""}") } }
        stopsById = new.byId { it.id }
        stops = new
    }

    // Lookup

    fun line(id: String): Line? = linesById[id]
    fun stop(id: String): Stop? = stopsById[id]

    fun lines(mode: Mode): List<Line> = lines.filter { it.mode == mode }.sortedWith(compareBy(NaturalOrder) { it.label })

    fun nearbyStops(to: LatLon, radius: Double = 500.0, limit: Int = 8): List<Pair<Stop, Double>> {
        val d = radius / 111_000
        return stops.asSequence()
            .filter { abs(it.lat - to.lat) < d && abs(it.lon - to.lon) < d * 1.3 }
            .map { it to Geo.distance(to, it.coordinate) }
            .filter { it.second <= radius }
            .sortedBy { it.second }
            .take(limit)
            .toList()
    }

    // Search

    data class Results(
        val stations: List<Stop> = emptyList(),
        val stops: List<Stop> = emptyList(),
        val lines: List<Line> = emptyList(),
    ) {
        val isEmpty: Boolean get() = stations.isEmpty() && stops.isEmpty() && lines.isEmpty()
    }

    fun search(raw: String, near: LatLon?): Results = search(raw, near, foldedLines, foldedStops)

    // Disk cache

    private fun isFresh(name: String) = System.currentTimeMillis() - File(dir, name).lastModified() < MAX_AGE_MS

    private suspend fun read(name: String): String? = withContext(Dispatchers.IO) {
        File(dir, name).takeIf { it.exists() }?.let { f -> runCatching { f.readText() }.getOrNull() }
    }

    private suspend fun write(name: String, text: String) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        tmp.renameTo(File(dir, name))
    }

    private suspend fun <T> parse(block: () -> T): T = withContext(Dispatchers.Default) { block() }

    companion object {
        private const val MAX_AGE_MS = 6 * 3600 * 1000L

        /** Pairs of an item and its folded text ([GreekText.fold]). */
        fun search(raw: String, near: LatLon?, foldedLines: List<Pair<Line, String>>, foldedStops: List<Pair<Stop, String>>): Results {
            val q = GreekText.fold(raw)
            if (q.isEmpty()) return Results()

            // Lines: exact label match first ("040", "Α1", "M3").
            val label = raw.trim().uppercase()
            val lines = foldedLines
                .map { (line, key) -> line to if (line.label.uppercase() == label) 200 else GreekText.score(q, key) }
                .filter { it.second > 0 }
                .sortedWith(compareByDescending<Pair<Line, Int>> { it.second }.thenBy { it.first.label })
                .take(8).map { it.first }
            if (q.length < 2) return Results(lines = lines)

            // Nearer stops win ties; distance only nudges the score.
            val scored = foldedStops.mapNotNull { (stop, key) ->
                val s = GreekText.score(q, key)
                if (s == 0) null else stop to s - min(near?.let { Geo.distance(it, stop.coordinate) / 1000 } ?: 0.0, 20.0)
            }.sortedByDescending { it.second }.map { it.first }

            // Metro and tram share station names, bus stops share names along a street: keep the best of each.
            return Results(
                stations = scored.filter { it.isStation }.distinctBy { GreekText.fold(it.name) }.take(6),
                stops = scored.filter { !it.isStation }.distinctBy { GreekText.fold(it.name) }.take(10),
                lines = lines,
            )
        }
    }
}

/** The first of two equal ids wins. */
private fun <T> List<T>.byId(id: (T) -> String): Map<String, T> = LinkedHashMap<String, T>(size * 2).also { map -> forEach { map.putIfAbsent(id(it), it) } }
