package gr.hypertransit.app.system

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.IconCompat
import gr.hypertransit.app.MainActivity
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Format
import gr.hypertransit.app.map.MapIcons
import gr.hypertransit.app.map.MapIcons.drawable
import gr.hypertransit.app.ui.theme.Sym
import gr.hypertransit.app.ui.theme.hexColor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val TRIP_CHANNEL = "trip"
private const val VEHICLE_CHANNEL = "vehicle"
private const val NEUTRAL = 0xFF8E8E93.toInt()

/**
 * The trip and the pinned vehicle as ongoing notifications (iOS: the Live Activity views in
 * Widgets/HyperTransitWidgets.swift). Android 16 shows them as Live Updates: on top of the lock
 * screen and as a chip in the status bar.
 */
internal class LiveNotifications(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    val areAllowed: Boolean get() = manager.areNotificationsEnabled()

    /** Silent: they change all the time. */
    fun createChannels() = manager.createNotificationChannelsCompat(
        listOf(TRIP_CHANNEL to R.string.channel_trip, VEHICLE_CHANNEL to R.string.channel_vehicle).map { (id, name) ->
            NotificationChannelCompat.Builder(id, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(name))
                .setSound(null, null)
                .setVibrationEnabled(false)
                .setShowBadge(false)
                .build()
        },
    )

    fun show(id: Int, n: Notification) {
        try {
            manager.notify(id, n)
        } catch (_: SecurityException) {
            // Notifications were turned off in the meantime.
        }
    }

    fun cancel(id: Int) = manager.cancel(id)

    /** [live] is false when the times come from the timetable alone. */
    fun trip(t: LiveTrip, now: Double, live: Boolean, stopName: (String) -> String?): Notification {
        val it = t.itinerary
        val s = tripState(it, now, stopName)
        val tint = s.color?.let(::argb) ?: NEUTRAL
        val symbol = when (s.step) {
            TripStep.WALK -> Sym.Walk
            TripStep.BIKE -> Sym.Bicycle
            TripStep.BOARD, TripStep.RIDE -> s.mode?.let(Sym::of) ?: Sym.Bus
            TripStep.ARRIVE -> Sym.Flag
        }
        val arrival = listOfNotNull(
            t.destination,
            Format.time(context, it.arriveAt),
            context.getString(R.string.timetable).takeIf { !live },
        ).joinToString(" · ")
        return builder(TRIP_CHANNEL, symbol, tint, LiveReceiver.END_TRIP)
            .setContentTitle(title(s))
            .setContentText(s.subtitle ?: arrival)
            .setSubText(arrival.takeIf { s.subtitle != null })
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setLargeIcon(s.lineLabel?.let { l -> badge(l, tint, argb(s.textColor ?: "#FFFFFF")) })
            .setTripProgress(t, now, symbol, tint)
            .countDown(s.nextEvent, now, live)
            .addAction(0, context.getString(R.string.end), action(LiveReceiver.END_TRIP))
            .build()
    }

    private fun title(s: TripState): String = when (s.step) {
        TripStep.WALK, TripStep.BIKE -> s.place?.let { context.getString(R.string.walk_to, it) } ?: context.getString(R.string.walk_to_destination)
        TripStep.BOARD -> context.getString(R.string.board, s.lineLabel.orEmpty()).trim()
        TripStep.RIDE -> s.place?.let { context.getString(R.string.get_off_at, it) } ?: context.getString(R.string.ride)
        TripStep.ARRIVE -> context.getString(R.string.arrive)
    }

    private fun NotificationCompat.Builder.setTripProgress(t: LiveTrip, now: Double, @DrawableRes symbol: Int, tint: Int): NotificationCompat.Builder {
        val segments = tripSegments(t.itinerary)
        val length = segments.sumOf { it.seconds }
        val progress = (tripProgress(t.itinerary, now) * length).roundToInt()
        // Before Android 16 the styled bar does not exist; the plain one stands in.
        setProgress(length, progress, false)
        return setStyle(
            NotificationCompat.ProgressStyle()
                .setProgress(progress)
                .setStyledByProgress(true)
                .setProgressTrackerIcon(IconCompat.createWithBitmap(tracker(symbol, tint)))
                .setProgressSegments(segments.map { NotificationCompat.ProgressStyle.Segment(it.seconds).setColor(it.color?.let(::argb) ?: NEUTRAL) })
                .setProgressPoints(
                    // The system draws no more than four.
                    transferPoints(t.itinerary).filter { it in 1 until length }.take(4)
                        .map { NotificationCompat.ProgressStyle.Point(it).setColor(NEUTRAL) },
                ),
        )
    }

    fun vehicle(p: LivePin, reach: VehicleReach?, now: Double, live: Boolean): Notification {
        val v = p.vehicle
        val tint = argb(p.line.color)
        val text = listOfNotNull(
            context.getString(if (v.isGps) R.string.live_gps else R.string.scheduled),
            p.nextStop,
            v.delaySec?.takeIf { abs(it) >= 60 }?.let { Format.delay(context, it) },
        ).joinToString(" · ")
        val b = builder(VEHICLE_CHANNEL, Sym.of(p.line.mode), tint, LiveReceiver.UNPIN)
            .setContentTitle(v.headsign ?: p.line.name)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setLargeIcon(badge(p.line.label, tint, argb(p.line.textColor)))
            .addAction(0, context.getString(R.string.unpin), action(LiveReceiver.UNPIN))
        if (reach?.eta != null) return b.countDown(reach.eta, now, live).build()
        // Without a time of arrival: how far it is, and when it was last seen.
        return b.setSubText(reach?.let { Format.distance(it.distance) })
            .setShortCriticalText(reach?.let { Format.distance(it.distance) } ?: p.line.label)
            .setWhen((v.at * 1000).toLong())
            .setShowWhen(true)
            .build()
    }

    /** Shown for the moment it takes a service that has nothing to do to stop again. */
    fun placeholder(): Notification = builder(TRIP_CHANNEL, Sym.Bus, NEUTRAL, LiveReceiver.TICK)
        .setContentTitle(context.getString(R.string.app_name))
        .build()

    private fun builder(channel: String, @DrawableRes symbol: Int, tint: Int, onDismiss: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(symbol)
        .setColor(tint)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setRequestPromotedOngoing(true)
        .setContentIntent(openApp())
        // Android 14 lets people swipe it away; bringing it back would ignore them.
        .setDeleteIntent(action(onDismiss))

    /**
     * Counts down to [at]. The status bar chip shows whole minutes while they are kept fresh, and
     * otherwise the running clock, which needs nobody to update it.
     */
    private fun NotificationCompat.Builder.countDown(at: Double, now: Double, live: Boolean): NotificationCompat.Builder {
        if (at <= now) return setShowWhen(false).setShortCriticalText(context.getString(R.string.now))
        if (live) setShortCriticalText(Format.minutesUntil(context, at, now))
        return setWhen((at * 1000).toLong()).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun action(name: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, LiveReceiver::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    // Artwork

    private val density get() = context.resources.displayMetrics.density

    /** The line badge of the app, as wide as its label, in a square the system can't crop into. */
    private fun badge(label: String, color: Int, textColor: Int): Bitmap = MapIcons.bitmap(48f, 48f, density) {
        val text = MapIcons.fill(textColor).apply {
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            textSize = 18f
        }
        // Long labels ("Χ95", "ΕΧΠΡΕΣ") shrink to fit.
        text.textSize = min(18f, 18f * 38f / max(1f, text.measureText(label)))
        val half = max(15f, text.measureText(label) / 2 + 5)
        drawRoundRect(RectF(24 - half, 11f, 24 + half, 37f), 8f, 8f, MapIcons.fill(color))
        drawText(label, 24f, 24 - (text.ascent() + text.descent()) / 2, text)
    }

    /** The mode in a disc of the line's color, riding along the progress bar. */
    private fun tracker(@DrawableRes symbol: Int, tint: Int): Bitmap = MapIcons.bitmap(24f, 24f, density) {
        drawCircle(12f, 12f, 12f, MapIcons.fill(tint))
        drawable(context, symbol, 12f, 12f, 16f, 16f)
    }

    private fun argb(hex: String): Int = hexColor(hex).toArgb()
}
