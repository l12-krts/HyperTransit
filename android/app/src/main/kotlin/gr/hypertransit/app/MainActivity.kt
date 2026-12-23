package gr.hypertransit.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import gr.hypertransit.app.ui.RootView
import gr.hypertransit.app.ui.theme.HyperTransitTheme

/** The app's state, available to every screen. */
val LocalModel = staticCompositionLocalOf<AppModel> { error("No AppModel") }

class MainActivity : ComponentActivity() {
    private lateinit var model: AppModel

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val args = if (BuildConfig.LAUNCH_ARGS) {
            LaunchArgs(intent.getStringExtra("HTBackendURL"), intent.getStringExtra("HTDemoToken"), intent.getStringExtra("HTScreen"), intent.getStringExtra("HTMapLight"))
        } else {
            LaunchArgs()
        }
        model = (application as HyperTransitApp).model(args)
        setContent {
            CompositionLocalProvider(LocalModel provides model) {
                HyperTransitTheme { RootView() }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.setVisible(true)
    }

    override fun onStop() {
        model.setVisible(false)
        super.onStop()
    }
}
