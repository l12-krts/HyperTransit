package gr.hypertransit.app.system

import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Foreground service that carries the ongoing notification of [LiveTracker]. */
class LiveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
