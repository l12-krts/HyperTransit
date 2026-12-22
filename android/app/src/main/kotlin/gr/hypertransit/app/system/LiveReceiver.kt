package gr.hypertransit.app.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import gr.hypertransit.app.HyperTransitApp

/** The buttons of the ongoing notifications, their dismissal, and the alarms of [LiveTracker]. */
class LiveReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val tracker = (context.applicationContext as HyperTransitApp).model().live
        when (intent.action) {
            END_TRIP -> tracker.endTrip()
            UNPIN -> tracker.unpin()
            TICK -> tracker.tick()
        }
    }

    internal companion object {
        const val END_TRIP = "gr.hypertransit.app.END_TRIP"
        const val UNPIN = "gr.hypertransit.app.UNPIN"
        const val TICK = "gr.hypertransit.app.TICK"
    }
}
