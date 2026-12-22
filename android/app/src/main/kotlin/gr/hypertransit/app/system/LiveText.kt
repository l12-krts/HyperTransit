package gr.hypertransit.app.system

import android.content.Context
import androidx.annotation.StringRes
import gr.hypertransit.app.R
import gr.hypertransit.app.core.Format
import gr.hypertransit.app.core.Mode

/** The words of a [LiveCard]. */
internal class LiveText(private val context: Context) {
    val live get() = get(R.string.live)
    val timetable get() = get(R.string.timetable)
    val byTimetable get() = get(R.string.live_by_timetable)
    val arrivesIn get() = get(R.string.live_arrives_in)
    val getOffIn get() = get(R.string.live_get_off_in)
    val fromYou get() = get(R.string.live_from_you)
    val lastSeen get() = get(R.string.live_last_seen)
    val lastStop get() = get(R.string.live_last_stop)
    val nextStop get() = get(R.string.live_next_stop)
    val endOfLine get() = get(R.string.live_end_of_line)
    val youArrive get() = get(R.string.live_you_arrive)
    val next get() = get(R.string.live_next)
    val offAt get() = get(R.string.live_off_at)
    val almostThere get() = get(R.string.live_almost_there)
    val arrived get() = get(R.string.live_arrived)
    val arrivedAt get() = get(R.string.live_arrived_at)

    fun time(at: Double) = Format.time(context, at)
    fun distance(meters: Double) = Format.roughDistance(meters)
    fun minutes(m: Int): String = context.getString(R.string.minutes, m)
    fun minutesOrNow(m: Int) = if (m == 0) get(R.string.live_now) else minutes(m)
    fun stopsOrNow(n: Int) = if (n == 0) get(R.string.live_now) else context.resources.getQuantityString(R.plurals.live_stops, n, n)
    fun stopsAway(n: Int) = if (n == 0) get(R.string.live_at_your_stop) else context.resources.getQuantityString(R.plurals.live_stops_away, n, n)
    fun leavesAt(c: LiveCard.Walk) = c.line?.let { get(R.string.live_leaves_at, it.label) } ?: get(R.string.live_you_arrive_at)
    fun nearYou(minutes: Int?) = get(R.string.live_near_you, minutes?.let(::minutesOrNow) ?: get(R.string.live_passed))

    fun turn(t: Turn) = get(
        when (t.degrees) {
            null -> R.string.live_arrive
            0 -> R.string.live_continue
            in -44..44 -> R.string.live_continue
            45 -> R.string.live_bear_right
            -45 -> R.string.live_bear_left
            180, -180 -> R.string.live_turn_back
            else -> if (t.degrees > 0) R.string.live_turn_right else R.string.live_turn_left
        },
    )

    /** The one-line form. */
    fun title(c: LiveCard): String = when (c) {
        is LiveCard.Walk -> get(R.string.live_in, turn(c.turns.first()), distance(c.toNext))
        is LiveCard.Wait -> name(c.badge).let { if (c.minutes == 0) get(R.string.live_is_here, it) else get(R.string.live_in, it, minutes(c.minutes)) }
        is LiveCard.Ride -> if (c.stopsLeft == 0) get(R.string.live_get_off_now) else "$getOffIn ${stopsOrNow(c.stopsLeft)}"
        is LiveCard.Track -> c.distance?.let { get(R.string.live_is_away, c.badge.label, distance(it)) } ?: name(c.badge)
        is LiveCard.Arrived -> arrived
    }

    fun subtitle(c: LiveCard): String = when (c) {
        is LiveCard.Walk -> c.turns.first().name ?: "${leavesAt(c)} ${time(c.at)}"
        is LiveCard.Wait -> c.stopsAway?.let(::stopsAway) ?: byTimetable
        is LiveCard.Ride -> get(R.string.live_next_is, c.next)
        is LiveCard.Track -> c.next?.let { get(R.string.live_next_is, it) } ?: endOfLine
        is LiveCard.Arrived -> c.destination
    }

    /** What a screen reader says for the picture. */
    fun spoken(c: LiveCard): String = listOfNotNull(
        title(c),
        subtitle(c),
        when (c) {
            is LiveCard.Walk -> "${leavesAt(c)} ${time(c.at)}"
            is LiveCard.Wait -> "$youArrive ${time(c.arriveAt)}"
            is LiveCard.Ride -> "$offAt ${time(c.offAt)}"
            is LiveCard.Track -> c.near?.let { "${nearYou(c.nearMinutes)}: $it" }
            is LiveCard.Arrived -> null
        },
        timetable.takeIf {
            when (c) {
                is LiveCard.Walk -> !c.position.isLive
                is LiveCard.Wait -> !c.isLive && c.stopsAway != null
                is LiveCard.Ride -> !c.isLive
                is LiveCard.Track -> !c.isLive
                is LiveCard.Arrived -> false
            }
        },
    ).joinToString(". ")

    /** "Trolley 15", "Metro M3". */
    private fun name(b: LineBadge): String {
        val mode = when (b.mode) {
            Mode.METRO -> R.string.metro
            Mode.TRAM -> R.string.tram
            Mode.SUBURBAN, Mode.RAIL -> R.string.live_train
            Mode.TROLLEY -> R.string.trolley
            Mode.BUS, Mode.MUNICIPAL -> R.string.bus
        }
        return "${get(mode)} ${b.label}".trim()
    }

    private fun get(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)
}
