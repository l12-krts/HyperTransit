package gr.hypertransit.app.ui.sheet

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import gr.hypertransit.app.Route
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Motion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** False on pages that are covered by another one: they keep their state but stop loading and refreshing. */
val LocalPageActive = compositionLocalOf { true }

/** SwiftUI's `.task(id:)`: runs while the page is on top and the app is on screen, again on every return. */
@Composable
fun PageEffect(key: Any?, block: suspend CoroutineScope.() -> Unit) {
    val active = LocalPageActive.current
    val lifecycle = LocalLifecycleOwner.current
    val current by rememberUpdatedState(block)
    LaunchedEffect(key, active, lifecycle) {
        if (active) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { current() }
    }
}

private class Entry(val id: Int, val route: Route?)

/**
 * The iOS navigation stack: a new page slides in from the right over the old one, which moves a third of the way
 * out; back is the reverse and follows the system's back gesture. Covered pages stay alive with their scroll
 * position. The root is the entry without a route.
 */
private class PageStackState {
    private var nextId = 1

    /** Oldest first; the last one is on top. */
    var entries by mutableStateOf(listOf(Entry(0, null)))
        private set

    /** A popped page on its way out. */
    var leaving: Entry? by mutableStateOf(null)
        private set

    /** Offset of the moving page (the leaving one, or the top one), as a fraction of the width. */
    val shift = Animatable(0f)

    val moving: Entry get() = leaving ?: entries.last()
    val under: Entry? get() = if (leaving != null) entries.last() else entries.getOrNull(entries.size - 2)

    suspend fun sync(path: List<Route>) {
        val pages = entries.drop(1)
        val kept = pages.zip(path).takeWhile { (page, route) -> page.route == route }.size
        if (kept == pages.size && kept == path.size) return settle()
        val old = entries.last()
        val before = entries.size
        entries = entries.take(1 + kept) + path.drop(kept).map { Entry(nextId++, it) }
        when {
            entries.size < before -> {
                // A page that was still sliding in turns around where it is.
                if (leaving != null) shift.snapTo(0f)
                leaving = old
                settle()
            }
            entries.size > before -> {
                leaving = null
                shift.snapTo(1f)
                settle()
            }
            else -> finish()
        }
    }

    /** Runs the current transition to its end. */
    private suspend fun settle() {
        shift.animateTo(if (leaving != null) 1f else 0f, Motion.smooth(0.42))
        finish()
    }

    /** Drops whatever is still sliding out. */
    suspend fun finish() {
        leaving = null
        shift.snapTo(0f)
    }

    suspend fun cancelBack() {
        shift.animateTo(0f, Motion.smooth(0.3))
    }
}

@Composable
fun PageStack(path: List<Route>, onBack: () -> Unit, content: @Composable (Route?) -> Unit) {
    val state = remember { PageStackState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(path) { state.sync(path) }

    PredictiveBackHandler(enabled = path.isNotEmpty()) { events ->
        try {
            var started = false
            events.collect { event ->
                if (!started) {
                    started = true
                    state.finish()
                }
                state.shift.snapTo(event.progress)
            }
            onBack()
        } catch (e: CancellationException) {
            scope.launch { state.cancelBack() }
            throw e
        }
    }

    Box(Modifier.fillMaxSize()) {
        val leaving = state.leaving
        for (entry in state.entries + listOfNotNull(leaving)) {
            key(entry.id) {
                CompositionLocalProvider(LocalPageActive provides (entry === state.entries.last())) {
                    Box(
                        Modifier
                            .layout { measurable, constraints ->
                                val shift = state.shift.value
                                val moving = entry === state.moving
                                val shown = moving || (entry === state.under && shift > 0f)
                                // Covered pages are neither measured nor placed, so they cost nothing and TalkBack skips them.
                                val page = if (shown) measurable.measure(constraints) else null
                                layout(constraints.maxWidth, constraints.maxHeight) {
                                    page?.placeWithLayer(0, 0) {
                                        translationX = constraints.maxWidth * if (moving) state.shift.value else -0.3f * (1 - state.shift.value)
                                    }
                                }
                            }
                            .drawWithContent {
                                drawContent()
                                val covered = if (entry === state.under) 1 - state.shift.value else 0f
                                if (covered > 0f) drawRect(Color.Black, alpha = 0.1f * covered)
                            }
                            .background(HT.colors.background),
                    ) { content(entry.route) }
                }
            }
        }
    }
}
