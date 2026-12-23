package gr.hypertransit.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import gr.hypertransit.app.AppModel
import gr.hypertransit.app.LocalModel
import gr.hypertransit.app.core.IndoorMap
import gr.hypertransit.app.map.IndoorMapCanvas
import gr.hypertransit.app.map.TransitMap
import gr.hypertransit.app.ui.auth.SignInView
import gr.hypertransit.app.ui.components.Wordmark
import gr.hypertransit.app.ui.home.HomeView
import gr.hypertransit.app.ui.theme.HT
import gr.hypertransit.app.ui.theme.Motion

/** The two Mapbox views. Tests swap them for flat colors, since Mapbox needs a real GPU. */
class MapViews(
    val main: @Composable (Modifier) -> Unit = { TransitMap(it) },
    val indoor: @Composable (IndoorMap, String?, Modifier) -> Unit = { map, level, modifier -> IndoorMapCanvas(map, level, modifier) },
)

val LocalMapViews = staticCompositionLocalOf { MapViews() }

/** Sign-in, or the map with its sheet: the whole app is behind sign-in. */
@Composable
fun RootView() {
    val model = LocalModel.current
    AnimatedContent(
        model.auth,
        Modifier.fillMaxSize().background(HT.colors.background),
        contentKey = { it::class },
        contentAlignment = Alignment.Center,
        transitionSpec = {
            val spring = Motion.smooth<Float>(0.45)
            val signIn = AppModel.AuthState.SignedOut
            (if (targetState == signIn) fadeIn(spring) + scaleIn(spring, 1.02f) else fadeIn(spring)) togetherWith
                (if (initialState == signIn) fadeOut(spring) + scaleOut(spring, 1.02f) else fadeOut(spring))
        },
        label = "auth",
    ) { auth ->
        when (auth) {
            AppModel.AuthState.Checking -> Box(Modifier.fillMaxSize(), Alignment.Center) { Wordmark(34.dp) }
            AppModel.AuthState.SignedOut -> SignInView()
            is AppModel.AuthState.SignedIn -> HomeView()
        }
    }
}
