package gr.hypertransit.app.system

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import gr.hypertransit.app.MainActivity
import gr.hypertransit.app.R
import gr.hypertransit.app.ui.theme.Sym
import kotlin.math.min

private const val TRIP_CHANNEL = "trip"
private const val VEHICLE_CHANNEL = "vehicle"

/**
 * The trip and the pinned vehicle as ongoing notifications (iOS: the Live Activity views in
 * Widgets/HyperTransitWidgets.swift): one line when closed, the drawn card of [LiveCardArt] when open.
 */
internal class LiveNotifications(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)
    private val text = LiveText(context)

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

    fun trip(card: LiveCard): Notification {
        val symbol = when (card) {
            is LiveCard.Walk -> if (card.bike) Sym.Bicycle else Sym.Walk
            is LiveCard.Wait -> Sym.of(card.badge.mode)
            is LiveCard.Ride -> Sym.of(card.badge.mode)
            is LiveCard.Track -> Sym.of(card.badge.mode)
            is LiveCard.Arrived -> Sym.Flag
        }
        return build(card, TRIP_CHANNEL, symbol, NotificationCompat.CATEGORY_NAVIGATION, R.string.end, LiveReceiver.END_TRIP)
    }

    fun vehicle(card: LiveCard.Track): Notification =
        build(card, VEHICLE_CHANNEL, Sym.of(card.badge.mode), NotificationCompat.CATEGORY_TRANSPORT, R.string.live_stop_tracking, LiveReceiver.UNPIN)

    private fun build(
        card: LiveCard, channel: String, @DrawableRes symbol: Int, category: String, @StringRes stop: Int, onStop: String,
    ): Notification {
        val art = LiveCardArt(context, text)
        val title = text.title(card)
        val subtitle = text.subtitle(card)
        // One line of a notification is 48 dp high, whatever the size of the letters.
        val scale = min(context.resources.configuration.fontScale, 1.15f)
        val small = RemoteViews(context.packageName, R.layout.live_small).apply {
            setImageViewBitmap(R.id.lead, art.lead(card))
            setTextViewText(R.id.title, title)
            setTextViewText(R.id.subtitle, subtitle)
            setTextViewTextSize(R.id.title, TypedValue.COMPLEX_UNIT_DIP, 15 * scale)
            setTextViewTextSize(R.id.subtitle, TypedValue.COMPLEX_UNIT_DIP, 13 * scale)
        }
        val large = RemoteViews(context.packageName, R.layout.live_large).apply {
            setImageViewBitmap(R.id.card, art.large(card))
            setContentDescription(R.id.card, text.spoken(card))
        }
        return builder(channel, symbol, onStop)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setCategory(category)
            .setCustomContentView(small)
            .setCustomBigContentView(large)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .addAction(0, context.getString(stop), action(onStop))
            .build()
    }

    /** Shown for the moment it takes a service that has nothing to do to stop again. */
    fun placeholder(): Notification = builder(TRIP_CHANNEL, Sym.Bus, LiveReceiver.TICK)
        .setContentTitle(context.getString(R.string.app_name))
        .build()

    private fun builder(channel: String, @DrawableRes symbol: Int, onDismiss: String) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(symbol)
        // The frame Android draws around the card takes its color where the phone allows that. Where it
        // doesn't, the card brings its own background, so the text on it can be read either way.
        .setColor(LiveCardArt.CARD)
        .setColorized(true)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(openApp())
        // Android 14 lets people swipe it away; bringing it back would ignore them.
        .setDeleteIntent(action(onDismiss))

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
}
