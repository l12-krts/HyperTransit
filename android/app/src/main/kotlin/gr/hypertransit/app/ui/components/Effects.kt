package gr.hypertransit.app.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.R
import gr.hypertransit.app.core.LiveMode
import gr.hypertransit.app.core.MapLight
import gr.hypertransit.app.core.Mode
import gr.hypertransit.app.core.Place
import gr.hypertransit.app.core.SavedPlace
import gr.hypertransit.app.core.attempt
import gr.hypertransit.app.core.prefersGreek
import gr.hypertransit.app.ui.sheet.PageEffect
import gr.hypertransit.app.ui.theme.Sym
import kotlinx.coroutines.delay

/** Opens a web page, or the dialler for `tel:`. */
fun Context.openLink(uri: String) {
    val u = uri.toUri()
    start(Intent(if (u.scheme == "tel") Intent.ACTION_DIAL else Intent.ACTION_VIEW, u))
}

/** The system page where the app's language is picked. */
fun Context.openLanguageSettings() {
    val app = Uri.fromParts("package", packageName, null)
    start(Intent(if (Build.VERSION.SDK_INT >= 33) Settings.ACTION_APP_LOCALE_SETTINGS else Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
}

private fun Context.start(intent: Intent) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // No app for it: nothing to open.
    }
}

/** Places found for a query, and whether an answer is still on its way. */
data class PlaceSearch(val places: List<Place> = emptyList(), val loading: Boolean = false)

/** Asks the backend 350 ms after the last keystroke. */
@Composable
fun rememberPlaceSearch(query: String): PlaceSearch {
    val api = LocalModel.current.api
    val q = query.trim()
    var state by remember { mutableStateOf(PlaceSearch()) }
    PageEffect(q) {
        if (q.length < 3) {
            state = PlaceSearch()
            return@PageEffect
        }
        state = state.copy(loading = true)
        delay(350)
        state = PlaceSearch(attempt { api.searchPlaces(q, prefersGreek) }.orEmpty())
    }
    return state
}

@get:StringRes
val Mode.title: Int
    get() = when (this) {
        Mode.METRO -> R.string.metro
        Mode.TRAM -> R.string.tram
        Mode.SUBURBAN -> R.string.suburban
        Mode.RAIL -> R.string.trains
        Mode.BUS -> R.string.bus
        Mode.TROLLEY -> R.string.trolley
        Mode.MUNICIPAL -> R.string.municipal
    }

@get:StringRes
val MapLight.title: Int
    get() = when (this) {
        MapLight.AUTO -> R.string.automatic
        MapLight.DAWN -> R.string.dawn
        MapLight.DAY -> R.string.day
        MapLight.DUSK -> R.string.dusk
        MapLight.NIGHT -> R.string.night
    }

val MapLight.sym: Int
    get() = when (this) {
        MapLight.AUTO -> Sym.Clock
        MapLight.DAWN -> Sym.Dawn
        MapLight.DAY -> Sym.Sun
        MapLight.DUSK -> Sym.Sunset
        MapLight.NIGHT -> Sym.Moon
    }

@get:StringRes
val LiveMode.title: Int
    get() = when (this) {
        LiveMode.AUTOMATIC -> R.string.automatic
        LiveMode.LIVE -> R.string.live
        LiveMode.TIMELINE -> R.string.timeline
    }

val SavedPlace.Kind.sym: Int
    get() = when (this) {
        SavedPlace.Kind.HOME -> Sym.HomeFill
        SavedPlace.Kind.WORK -> Sym.WorkFill
        SavedPlace.Kind.FAVORITE -> Sym.StarFill
    }
