package gr.hypertransit.app.core

import android.content.Context
import android.content.SharedPreferences
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** How the ongoing trip / pinned vehicle notification stays fresh (iOS: Live Activity mode). */
enum class LiveMode(val key: String) {
    /** Live in normal power, precomputed timeline in Battery Saver. */
    AUTOMATIC("automatic"),
    LIVE("live"),
    TIMELINE("timeline");

    companion object {
        fun of(key: String?): LiveMode = entries.firstOrNull { it.key == key } ?: AUTOMATIC
    }
}

/** Preferences on this phone. Every property is Compose state: reading one in a composable follows it. */
class Settings(private val context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var mapLight: MapLight by stored("mapLight", { MapLight.of(it) }, { it.key })
    var liveMode: LiveMode by stored("liveActivity.mode", { LiveMode.of(it) }, { it.key })
    var showBikes: Boolean by flag("layer.bikes", false)
    var showTickets: Boolean by flag("layer.tickets", false)
    var showBusStops: Boolean by flag("layer.busStops", true)
    var show3D: Boolean by flag("layer.3d", true)

    val usesLiveUpdates: Boolean
        get() = when (liveMode) {
            LiveMode.LIVE -> true
            LiveMode.TIMELINE -> false
            LiveMode.AUTOMATIC -> !context.getSystemService(PowerManager::class.java).isPowerSaveMode
        }

    private fun flag(key: String, default: Boolean) = stored(key, { it?.toBoolean() ?: default }, { it.toString() })

    private fun <T> stored(key: String, read: (String?) -> T, write: (T) -> String) = object : ReadWriteProperty<Any?, T> {
        private var state by mutableStateOf(read(prefs.getString(key, null)))
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            state = value
            prefs.edit { putString(key, write(value)) }
        }
    }
}
