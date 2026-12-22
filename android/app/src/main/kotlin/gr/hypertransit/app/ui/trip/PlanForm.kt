package gr.hypertransit.app.ui.trip

import gr.hypertransit.app.PlanEndpoint
import gr.hypertransit.app.core.Mode
import gr.hypertransit.app.core.PlanOptions

/** What the rider asked for. A null [from] is where they stand. */
data class PlanForm(
    val from: PlanEndpoint? = null,
    val to: PlanEndpoint? = null,
    /** Unix seconds; null leaves now. */
    val at: Double? = null,
    val options: PlanOptions = PlanOptions(),
) {
    /** What the planner is sent: "arrive by now" makes no sense. */
    val query: PlanOptions get() = options.copy(time = at, arriveBy = at != null && options.arriveBy)

    fun swapped(here: PlanEndpoint?): PlanForm = copy(from = to, to = from ?: here)

    /** Empty means every mode, so taking the last one out brings all back. */
    fun toggling(m: Mode): PlanForm {
        val current = options.modes.ifEmpty { MODES.toSet() }
        val next = if (m in current) current - m else current + m
        return copy(options = options.copy(modes = if (next.size == MODES.size) emptySet() else next))
    }

    fun uses(m: Mode): Boolean = options.modes.isEmpty() || m in options.modes

    companion object {
        val MODES = listOf(Mode.METRO, Mode.TRAM, Mode.SUBURBAN, Mode.BUS, Mode.TROLLEY)
    }
}
