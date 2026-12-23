package gr.hypertransit.app.ui

import java.net.URLDecoder
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

/** Answers the app's requests with a small, made-up slice of Athens. Times are relative to now. */
class FakeBackend : Dispatcher(), AutoCloseable {
    private val server = MockWebServer()
    val url: String get() = server.url("/").toString().trimEnd('/')

    /** Answers for single paths that replace the ones below; null fails with a 500. */
    val overrides = HashMap<String, String?>()

    fun start() {
        server.dispatcher = this
        server.start()
    }

    override fun close() = server.close()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = URLDecoder.decode(request.url.encodedPath, "UTF-8").removePrefix("/api/")
        val body = if (path in overrides) overrides[path] else answer(path)
        return if (body == null) MockResponse.Builder().code(500).body("""{"error":"broken"}""").build() else MockResponse.Builder().body(body).build()
    }

    private val now get() = System.currentTimeMillis() / 1000

    private fun answer(path: String): String? = when {
        path == "me" -> """{"user":{"email":"rider@example.com","name":"Test Rider","isAdmin":true}}"""
        path == "lines" -> """{"lines":[${LINES.joinToString(",")}]}"""
        path == "stops" -> """{"stops":[${STOPS.joinToString(",")}]}"""
        path == "network" -> """{"lines":{"features":[]},"stations":{"features":[]}}"""
        path == "lines/oasa:314" -> LINE_314
        path.startsWith("lines/") && path.endsWith("/vehicles") || path.startsWith("stops/") && path.endsWith("/vehicles") || path == "trains" ->
            """{"updatedAt":$now,"nextUpdateAt":${now + 20},"vehicles":[]}"""
        path.startsWith("stops/") -> arrivals(path.removePrefix("stops/"))
        path.startsWith("indoor/") -> INDOOR
        path == "alerts" -> """{"alerts":[
            {"id":"1","title":"Temporary diversion of lines 021 and 040 because of road works","url":"https://example.com","from":"12/12/2026","until":"24/12/2026","lines":["oasa:021","oasa:040"]},
            {"id":"2","title":"Metro line 3: reduced service after midnight","from":"20/12/2026","lines":["stasy:M3"]}]}"""
        path == "bikes" -> """{"stations":[{"id":"b","name":"Syntagma Square","lat":37.9757,"lon":23.7350,"bikes":6,"docks":9}]}"""
        path == "pos" -> """{"points":[{"id":"p","kind":"ticket","name":"Kiosk","lat":37.9756,"lon":23.7352,"note":"Ermou 2"},
            {"id":"e","kind":"elevator","name":"Lift","lat":37.9755,"lon":23.7349,"note":"To the concourse, Amalias Avenue side"}]}"""
        path == "search/places" -> """{"places":[
            {"id":"osm:N:1","name":"Syntagma Square","street":"Syntagma","area":"Athens","lat":37.9755,"lon":23.7348,"osmType":"N","osmId":1},
            {"id":"osm:W:2","name":"Hotel Grande Bretagne","street":"Vasileos Georgiou A 1","area":"Athens","lat":37.9764,"lon":23.7353,"osmType":"W","osmId":2}]}"""
        path == "search/reverse" -> """{"street":"Tositsa 1","houseNumber":"1","area":"Athens"}"""
        path.startsWith("places/") -> """{"id":"osm:N:1","tags":{"openingHours":"Mo-Su 08:00-22:00","phone":"+30 210 000 0000","website":"https://www.example.com/x","wheelchair":"yes","cuisine":"greek;coffee_shop","description":"A square in front of the parliament."}}"""
        path == "plan" -> plan()
        path == "me/places" -> """{"places":[{"id":"h","kind":"home","name":"Tositsa 1","address":"Athens","lat":37.9871,"lon":23.7318},{"id":"f","kind":"favorite","name":"Gym","lat":37.98,"lon":23.73}]}"""
        path == "me/favorites" -> """{"favorites":[{"kind":"line","ref":"stasy:M3"},{"kind":"stop","ref":"$SYNTAGMA"}]}"""
        path == "me/history" -> """{"history":[
            {"id":"1","kind":"search","payload":{"title":"314","subtitle":"Pallini - Rafina","lineId":"oasa:314"}},
            {"id":"2","kind":"search","payload":{"title":"Syntagma","stopId":"$SYNTAGMA"}},
            {"id":"3","kind":"trip","payload":{"title":"Syntagma Square","subtitle":"My Location","lat":37.9755,"lon":23.7348}}]}"""
        path == "admin/whitelist" -> """{"admin":"admin@example.com","emails":[{"email":"one@example.com"},{"email":"two@example.com"}]}"""
        else -> null
    }

    private fun arrivals(stop: String): String {
        fun a(line: String, headsign: String, minutes: Int, kind: String) =
            """{"line":"$line","stop":"$stop","headsign":"$headsign","at":${now + minutes * 60 + 20},"kind":"$kind"}"""
        val list = if (stop == SYNTAGMA) listOf(
            a("stasy:M3", "Airport", 2, "timetable"), a("stasy:M3", "Airport", 12, "timetable"), a("stasy:M3", "Airport", 22, "timetable"),
            a("stasy:M3", "Dimotiko Theatro", 4, "timetable"), a("stasy:M3", "Dimotiko Theatro", 14, "timetable"),
            a("stasy:M2", "Elliniko", 1, "timetable"), a("stasy:M2", "Elliniko", 7, "timetable"), a("stasy:T6", "Pikrodafni", 9, "gps"),
        ) else listOf(
            a("oasa:040", "Piraeus", 3, "gps"), a("oasa:040", "Piraeus", 18, "timetable"), a("oasa:021", "Guizi", 8, "gps"), a("oasa:11", "Neo Psychiko", 25, "timetable"),
        )
        return """{"arrivals":[${list.joinToString(",")}]}"""
    }

    private fun plan(): String {
        fun place(name: String) = """{"name":"$name","lat":37.98,"lon":23.73}"""
        fun walk(to: String, from: Int, minutes: Int) =
            """{"kind":"walk","mode":"walk","from":${place("Start")},"to":${place(to)},"departAt":${now + from * 60},"arriveAt":${now + (from + minutes) * 60},"distanceM":${minutes * 80},
            "steps":[{"turn":"depart","street":"Tositsa","distanceM":120},{"turn":"left","street":"Patision","distanceM":240}]}"""
        fun ride(line: String, mode: String, color: String, headsign: String, from: Int, minutes: Int, live: Boolean) =
            """{"kind":"ride","mode":"$mode","line":"$line","lineLabel":"${line.substringAfter(":")}","color":"$color","textColor":"#FFFFFF","headsign":"$headsign","from":${place("Omonia")},"to":${place("Syntagma")},
            "departAt":${now + from * 60},"arriveAt":${now + (from + minutes) * 60},"realtime":$live,"delaySec":${if (live) 130 else 0},"stops":4}"""
        fun trip(minutes: Int, vararg legs: String) = """{"departAt":$now,"arriveAt":${now + minutes * 60},"durationSec":${minutes * 60},"walkM":640,"legs":[${legs.joinToString(",")}]}"""
        return """{"planner":"motis","itineraries":[
            ${trip(23, walk("Omonia", 0, 6), ride("stasy:M2", "metro", "#EF3E33", "Elliniko", 7, 4, false), walk("Syntagma Square", 12, 2))},
            ${trip(74, walk("Kaniggos", 0, 3), ride("oasa:040", "bus", "#007AC9", "Piraeus", 5, 22, true), walk("Syntagma Square", 27, 4))}]}"""
    }

    companion object {
        const val SYNTAGMA = "stasy:syntagma-metro"
        const val BUS_STOP = "oasa:400075"

        private fun line(id: String, mode: String, name: String, nameEn: String, color: String, text: String = "#FFFFFF") =
            """{"id":"$id","mode":"$mode","label":"${id.substringAfter(":")}","name":"$name","nameEn":"$nameEn","color":"$color","textColor":"$text"}"""

        private val LINES = listOf(
            line("stasy:M1", "metro", "Πειραιάς - Κηφισιά", "Piraeus - Kifisia", "#00A651"),
            line("stasy:M2", "metro", "Ανθούπολη - Ελληνικό", "Anthoupoli - Elliniko", "#EF3E33"),
            line("stasy:M3", "metro", "Δημοτικό Θέατρο - Αεροδρόμιο", "Dimotiko Theatro - Airport", "#007AC9"),
            line("stasy:T6", "tram", "Σύνταγμα - Πικροδάφνη", "Syntagma - Pikrodafni", "#6AB023"),
            line("ose:P1", "suburban", "Πειραιάς - Αεροδρόμιο", "Piraeus - Airport", "#FFD200", "#000000"),
            line("oasa:11", "trolley", "Κολιάτσου - Νέο Παγκράτι - Νέο Ψυχικό", "Koliatsou - Neo Pagkrati - Neo Psychiko", "#F19A1E"),
        ) + listOf("021" to "Kaniggos - Guizi", "022" to "Marasleio - Kypseli", "040" to "Piraeus - Syntagma (24 hours)", "314" to "Pallini - Rafina", "608" to "Galatsi - Akadimia - Zografou nekrotafeio, by way of the hospitals", "Α1" to "Piraeus - Voula", "Β2" to "Ag. Kosmas - Akadimia", "Ε14" to "Syntagma - Neos Kosmos", "Χ95" to "Syntagma - Airport (express)")
            .map { (id, name) -> line("oasa:$id", "bus", name, name, "#007AC9") }

        private fun stop(id: String, name: String, lat: Double, lon: Double, modes: String, vararg lines: String) =
            """["$id","$name",$lat,$lon,[$modes],[${lines.joinToString(",") { "\"$it\"" }}]]"""

        private val STOPS = listOf(
            stop(SYNTAGMA, "Σύνταγμα", 37.9755, 23.7348, "\"metro\"", "stasy:M2", "stasy:M3"),
            stop("stasy:syntagma-tram", "Σύνταγμα", 37.9750, 23.7345, "\"tram\"", "stasy:T6"),
            stop(BUS_STOP, "Πλ. Συντάγματος", 37.9760, 23.7340, "\"bus\"", "oasa:040", "oasa:021", "oasa:11", "oasa:608", "oasa:Α1", "oasa:Β2", "oasa:Ε14", "oasa:Χ95"),
            stop("oasa:400076", "Ζάππειο", 37.9735, 23.7360, "\"bus\"", "oasa:040", "oasa:Α1"),
            stop("oasa:400077", "Πανεπιστήμιο", 37.9790, 23.7330, "\"bus\"", "oasa:021", "oasa:022"),
        )

        private val LINE_314 = run {
            val names = listOf("Stathmos Pallinis", "Platia Pallinis", "Gymnasio", "Diastavrosi Rafinas", "Kallitechnoupoli", "Neos Voutzas", "Ag. Triada", "Plateia Rafinas", "Limani Rafinas")
            val stops = names.mapIndexed { i, n -> """"s$i":{"id":"s$i","name":"$n","lat":${38.0 + i * 0.003},"lon":${23.88 + i * 0.013}}""" }
            fun pattern(id: String, headsign: String, dir: Int, ids: IntProgression) = """{"id":"$id","headsign":"$headsign","direction":$dir,"stops":[${ids.joinToString(",") { "\"s$it\"" }}],"shape":[[23.88,38.0],[23.98,38.02]]}"""
            """{"line":${line("oasa:314", "bus", "Παλλήνη - Ραφήνα", "Pallini - Rafina", "#007AC9")},
            "patterns":[${pattern("a", "Rafina", 0, 0..8)},${pattern("b", "Pallini", 1, 8 downTo 0)},${pattern("c", "Neos Voutzas", 0, 0..5)}],
            "variants":[{"id":"1","label":"314","title":"Pallini - Rafina","patterns":["a","b"]},
            {"id":"2","label":"314","title":"Pallini - Rafina","note":"ΜΕΣΩ ΠΑΝΟΡΑΜΑΤΟΣ","patterns":["a"]},
            {"id":"3","label":"314Β","title":"Pallini - Neos Voutzas","patterns":["c"]}],
            "stops":{${stops.joinToString(",")}}}"""
        }

        private val INDOOR = run {
            fun f(kind: String, level: String?, name: String? = null, ref: String? = null) =
                """{"id":"$kind$level$ref","properties":{"kind":"$kind","level":${level?.let { "\"$it\"" }},"name":${name?.let { "\"$it\"" }},"ref":${ref?.let { "\"$it\"" }}},"geometry":{"type":"Point","coordinates":[23.7348,37.9755]}}"""
            val features = listOf(f("entrance", null, "Amalias Avenue"), f("entrance", null, null, "3"), f("elevator", "0;-1"), f("escalator", "-1"), f("escalator", "-2"), f("ticket", "-1"), f("toilets", "-1"), f("platform", "-2"))
            """{"station":{"id":"$SYNTAGMA","name":"Σύνταγμα","nameEn":"Syntagma","lat":37.9755,"lon":23.7348},"levels":["0","-1","-2","-3"],"features":[${features.joinToString(",")}]}"""
        }
    }
}
