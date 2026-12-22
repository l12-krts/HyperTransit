package gr.hypertransit.app.core

import android.content.Context
import gr.hypertransit.app.R
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

sealed class ApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Unauthorized : ApiException("Session expired")
    class NotWhitelisted : ApiException("Not on the access list")
    class Server(val status: Int, message: String) : ApiException(message)

    /** No answer from the backend at all: offline, DNS, timeout. */
    class Transport(cause: Throwable) : ApiException(cause.localizedMessage ?: cause.toString(), cause)
}

/** What to tell the rider, in their language. */
fun Throwable.userMessage(context: Context): String = when (this) {
    is ApiException.Unauthorized -> context.getString(R.string.session_expired)
    is ApiException.NotWhitelisted -> context.getString(R.string.this_account_isnt_on_the_access_list)
    is ApiException.Transport -> context.getString(R.string.no_connection)
    else -> localizedMessage ?: toString()
}

data class PlanOptions(
    /** Unix seconds; null leaves now. */
    val time: Double? = null,
    val arriveBy: Boolean = false,
    /** Empty = every mode. */
    val modes: Set<Mode> = emptySet(),
    val bike: Boolean = false,
)

@Serializable
data class AuthResponse(val token: String, val user: User)

@Serializable
data class WhitelistResponse(val admin: String? = null, val emails: List<Entry> = emptyList()) {
    @Serializable
    data class Entry(val email: String, val addedAt: Double = 0.0)
}

/** Talks to the HyperTransit backend. Every route except auth needs the session token. */
class ApiClient(baseUrl: String, cacheDir: File?) {
    private val base: HttpUrl = baseUrl.toHttpUrl()
    val host: String get() = base.host

    @Volatile var token: String? = null

    /** Called (on any thread) when the backend rejects the session. */
    @Volatile var onUnauthorized: (() -> Unit)? = null

    private val http = OkHttpClient.Builder()
        .callTimeout(40, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .apply { cacheDir?.let { cache(Cache(File(it, "http"), 128L shl 20)) } }
        .build()

    // Core

    /** [segments] are path pieces under /api, unescaped: ids like "stasy:συνταγμα-metro" are encoded here. */
    private suspend fun raw(
        vararg segments: String,
        method: String = "GET",
        query: Map<String, String> = emptyMap(),
        body: String? = null,
    ): String {
        val url = base.newBuilder().addPathSegment("api").apply {
            segments.forEach { addPathSegment(it) }
            query.toSortedMap().forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        val request = Request.Builder().url(url)
            .header("accept", "application/json")
            .apply { token?.let { header("authorization", "Bearer $it") } }
            .method(method, body?.toRequestBody(JSON))
            .build()
        val (status, text) = try {
            withContext(Dispatchers.IO) { http.newCall(request).await().use { it.code to it.body.string() } }
        } catch (e: IOException) {
            throw ApiException.Transport(e)
        }
        return when (status) {
            in 200..299 -> text
            401 -> {
                onUnauthorized?.invoke()
                throw ApiException.Unauthorized()
            }
            403 -> throw ApiException.NotWhitelisted()
            else -> {
                val message = runCatching { (AppJson.parseToJsonElement(text).jsonObject["error"] as JsonPrimitive).content }.getOrNull()
                throw ApiException.Server(status, message ?: "HTTP $status")
            }
        }
    }

    private suspend inline fun <reified T> get(vararg segments: String, query: Map<String, String> = emptyMap()): T =
        decode(raw(*segments, query = query))

    private suspend inline fun <reified T> decode(text: String): T = withContext(Dispatchers.Default) { AppJson.decodeFromString<T>(text) }

    // Sign-in

    suspend fun signIn(idToken: String): AuthResponse =
        decode(raw("auth", "google", method = "POST", body = AppJson.encodeToString(mapOf("idToken" to idToken))))

    suspend fun me(): User = get<MeResponse>("me").user

    // Network

    suspend fun lines(): List<Line> = get<LinesResponse>("lines").lines
    suspend fun line(id: String): LineDetail = get("lines", id)
    suspend fun lineVehicles(id: String): VehiclesResponse = get("lines", id, "vehicles")
    suspend fun stopIndexJson(): String = raw("stops")
    suspend fun stop(id: String): StopDetail = get("stops", id)
    suspend fun stopVehicles(id: String): VehiclesResponse = get("stops", id, "vehicles")
    suspend fun networkJson(): String = raw("network")
    suspend fun trains(): VehiclesResponse = get("trains")
    suspend fun alerts(): List<ServiceAlert> = get<AlertsResponse>("alerts").alerts
    suspend fun bikes(): List<BikeStation> = get<BikesResponse>("bikes").stations
    suspend fun pointsOfService(): List<PointOfService> = get<PosResponse>("pos").points
    suspend fun indoor(stopId: String): IndoorMap = get("indoor", stopId)

    // Search and places

    suspend fun searchPlaces(q: String, greek: Boolean): List<Place> =
        get<PlacesResponse>("search", "places", query = mapOf("q" to q, "lang" to lang(greek))).places

    suspend fun nearestAddress(at: LatLon, greek: Boolean): NearestAddress = get(
        "search", "reverse",
        query = mapOf("lat" to String.format(Locale.ROOT, "%.5f", at.lat), "lon" to String.format(Locale.ROOT, "%.5f", at.lon), "lang" to lang(greek)),
    )

    suspend fun placeDetails(osmType: String, osmId: Long): PlaceDetails = get("places", "$osmType:$osmId")

    /** The streets inside a box, for the map of a walk. Older backends don't have it. */
    suspend fun streets(south: Double, west: Double, north: Double, east: Double): List<StreetLine> = get<StreetsResponse>(
        "streets",
        query = mapOf("bbox" to listOf(west, south, east, north).joinToString(",") { String.format(Locale.ROOT, "%.5f", it) }),
    ).streets

    // Trips

    suspend fun plan(from: LatLon, to: LatLon, options: PlanOptions): PlanResult = get(
        "plan",
        query = buildMap {
            put("from", "${from.lat},${from.lon}")
            put("to", "${to.lat},${to.lon}")
            options.time?.let { put("time", it.toLong().toString()) }
            if (options.arriveBy) put("arriveBy", "1")
            if (options.modes.isNotEmpty()) put("modes", options.modes.map { it.key }.sorted().joinToString(","))
            if (options.bike) put("bike", "1")
        },
    )

    // Account

    suspend fun savedPlaces(): List<SavedPlace> = get<SavedPlacesResponse>("me", "places").places

    suspend fun savePlace(kind: SavedPlace.Kind, name: String, address: String?, at: LatLon): List<SavedPlace> =
        decode<SavedPlacesResponse>(
            raw("me", "places", method = "POST", body = AppJson.encodeToString(SavePlaceBody(kind, name, address, at.lat, at.lon))),
        ).places

    suspend fun deletePlace(id: String): List<SavedPlace> =
        decode<SavedPlacesResponse>(raw("me", "places", method = "DELETE", query = mapOf("id" to id))).places

    suspend fun favorites(): List<Favorite> = get<FavoritesResponse>("me", "favorites").favorites

    suspend fun setFavorite(f: Favorite, on: Boolean): List<Favorite> = decode<FavoritesResponse>(
        if (on) raw("me", "favorites", method = "POST", body = AppJson.encodeToString(f))
        else raw("me", "favorites", method = "DELETE", query = mapOf("kind" to f.kind.key, "ref" to f.ref)),
    ).favorites

    suspend fun history(): List<HistoryEntry> = get<HistoryResponse>("me", "history").history

    suspend fun addHistory(kind: HistoryEntry.Kind, payload: HistoryPayload): List<HistoryEntry> =
        decode<HistoryResponse>(raw("me", "history", method = "POST", body = AppJson.encodeToString(HistoryBody(kind, payload)))).history

    suspend fun clearHistory(): List<HistoryEntry> = decode<HistoryResponse>(raw("me", "history", method = "DELETE")).history

    // Admin

    suspend fun whitelist(): WhitelistResponse = get("admin", "whitelist")

    suspend fun addToWhitelist(email: String): WhitelistResponse =
        decode(raw("admin", "whitelist", method = "POST", body = AppJson.encodeToString(mapOf("email" to email))))

    suspend fun removeFromWhitelist(email: String): WhitelistResponse =
        decode(raw("admin", "whitelist", method = "DELETE", query = mapOf("email" to email)))

    private fun lang(greek: Boolean) = if (greek) "el" else "en"

    @Serializable private data class MeResponse(val user: User)
    @Serializable private data class LinesResponse(val lines: List<Line>)
    @Serializable private data class AlertsResponse(val alerts: List<ServiceAlert>)
    @Serializable private data class BikesResponse(val stations: List<BikeStation>)
    @Serializable private data class PosResponse(val points: List<PointOfService>)
    @Serializable private data class PlacesResponse(val places: List<Place>)
    @Serializable private data class StreetsResponse(val streets: List<StreetLine>)
    @Serializable private data class SavedPlacesResponse(val places: List<SavedPlace>)
    @Serializable private data class FavoritesResponse(val favorites: List<Favorite>)
    @Serializable private data class HistoryResponse(val history: List<HistoryEntry>)
    @Serializable private data class SavePlaceBody(val kind: SavedPlace.Kind, val name: String, val address: String?, val lat: Double, val lon: Double)
    @Serializable private data class HistoryBody(val kind: HistoryEntry.Kind, val payload: HistoryPayload)

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}

/** Like `try?` in the iOS app, but a cancelled coroutine still stops. */
inline fun <T> attempt(block: () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, r, _ -> r.close() }
        override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)
    })
}
