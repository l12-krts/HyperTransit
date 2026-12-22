package gr.hypertransit.app

import android.app.Application
import gr.hypertransit.app.core.Haptics

/** Values a debug or screenshot build takes from its launch intent; CI screenshots point the app at their own backend. */
data class LaunchArgs(val backendUrl: String? = null, val demoToken: String? = null, val screen: String? = null, val mapLight: String? = null)

class HyperTransitApp : Application() {
    private var created: AppModel? = null

    /** One model for the process: the live notification service shares it with the activity. */
    fun model(args: LaunchArgs = LaunchArgs()): AppModel = created ?: AppModel(this, args).also {
        created = it
        it.bootstrap()
    }

    override fun onCreate() {
        super.onCreate()
        Haptics.init(this)
    }
}
