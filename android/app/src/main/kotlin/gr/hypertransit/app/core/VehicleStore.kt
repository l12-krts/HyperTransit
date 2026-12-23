package gr.hypertransit.app.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Polls live vehicles for the current selection and animates them between polls ([VehicleTracks]).
 * Main thread only.
 */
class VehicleStore(private val api: ApiClient, private val scope: CoroutineScope, private val context: Context) {
    sealed interface Source {
        data object None : Source
        data class OfLine(val id: String) : Source
        data class OfStop(val id: String) : Source
    }

    var source: Source by mutableStateOf(Source.None)
        private set
    var vehicles: List<Vehicle> by mutableStateOf(emptyList())
        private set
    var error: String? by mutableStateOf(null)
        private set

    private val tracks = VehicleTracks()
    private val _frame = MutableStateFlow(0L)

    /** Bumped on every animation step (~20/s while vehicles move); the map collects it and redraws from [rendered]. */
    val frame: StateFlow<Long> = _frame

    /** Current animated positions. */
    val rendered: List<RenderedVehicle> get() = tracks.rendered

    private var poll: Job? = null
    private var animation: Job? = null
    private var visible = true

    fun follow(new: Source) {
        if (new == source) return
        source = new
        tracks.clear()
        vehicles = emptyList()
        error = null
        // Redraw now that the tracks are gone, or the last vehicles would stay on the map, frozen.
        _frame.value++
        restart()
    }

    /** Off while the app is in the background: nothing is polled or animated for a map nobody sees. */
    fun setVisible(on: Boolean) {
        if (on == visible) return
        visible = on
        restart()
    }

    private fun restart() {
        poll?.cancel()
        animation?.cancel()
        if (source == Source.None || !visible) return
        poll = scope.launch { pollLoop() }
        animation = scope.launch {
            // 20 fps is plenty for vehicles and keeps the map cheap.
            while (isActive) {
                if (!tracks.isEmpty) {
                    tracks.tick(nowSeconds())
                    _frame.value++
                }
                delay(50)
            }
        }
    }

    private suspend fun pollLoop() {
        while (true) {
            var wait: Double
            try {
                val r = when (val s = source) {
                    Source.None -> return
                    is Source.OfLine -> api.lineVehicles(s.id)
                    is Source.OfStop -> api.stopVehicles(s.id)
                }
                tracks.ingest(r.vehicles, nowSeconds())
                vehicles = r.vehicles
                error = null
                // The animation skips empty track lists; an empty answer still has to clear the map.
                if (tracks.isEmpty) _frame.value++
                // Respect the server's suggested cadence, within sane bounds.
                wait = min(30.0, max(5.0, r.nextUpdateAt - nowSeconds()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.userMessage(context)
                wait = 20.0
            }
            delay((wait * 1000).toLong())
        }
    }
}
