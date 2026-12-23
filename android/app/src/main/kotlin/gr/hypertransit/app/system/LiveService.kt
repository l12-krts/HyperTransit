package gr.hypertransit.app.system

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import gr.hypertransit.app.HyperTransitApp

/**
 * Foreground service that carries the ongoing notification of [LiveTracker]. It only keeps the app
 * running; the tracker does the work.
 */
class LiveService : Service() {
    private var isForeground = false
    private val tracker get() = (application as HyperTransitApp).model().live

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        tracker.attach(this)
        return START_STICKY
    }

    override fun onDestroy() {
        tracker.detach(this)
        super.onDestroy()
    }

    /** Makes [n] this service's notification, in place of any other it had. */
    internal fun show(id: Int, n: Notification, usesLocation: Boolean) {
        // The type for location needs the permission, and the app on screen; the other one has no conditions.
        if (usesLocation && foreground(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)) return
        foreground(id, n, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
    }

    /** Whoever was started as a foreground service must become one, even just to stop. */
    internal fun finish(id: Int, n: Notification) {
        if (!isForeground) show(id, n, usesLocation = false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun foreground(id: Int, n: Notification, type: Int): Boolean = try {
        ServiceCompat.startForeground(this, id, n, type)
        isForeground = true
        true
    } catch (e: SecurityException) {
        Log.w("HyperTransit", "Foreground service type $type refused: ${e.message}")
        false
    } catch (e: IllegalStateException) {
        // Not allowed from the background (ForegroundServiceStartNotAllowedException).
        Log.w("HyperTransit", "Foreground service refused: ${e.message}")
        false
    }
}
