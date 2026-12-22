package gr.hypertransit.app.ui.lines

import gr.hypertransit.app.core.GreekText
import gr.hypertransit.app.core.Line
import gr.hypertransit.app.core.NaturalOrder

/** Filtering and the 0-9 / A-Z / Α-Ω sections of the Lines window. */
object LineIndex {
    data class Section(val key: String, val lines: List<Line>)

    fun filter(lines: List<Line>, query: String): List<Line> {
        if (query.isEmpty()) return lines
        val q = GreekText.fold(query)
        val label = query.uppercase()
        // A query of only punctuation folds to nothing, which every name contains; iOS matches none.
        return lines.filter { it.label.uppercase().startsWith(label) || (q.isNotEmpty() && q in GreekText.fold("${it.name} ${it.nameEn ?: ""}")) }
    }

    /** Lines grouped by the first character of their number: digits, then Latin, then Greek. */
    fun sections(lines: List<Line>): List<Section> = lines
        .sortedWith(compareBy(NaturalOrder) { it.label })
        .groupBy { it.label.take(1).uppercase().ifEmpty { "#" } }
        .map { (key, group) -> Section(key, group) }
        .sortedWith(compareBy({ rank(it.key) }, { it.key }))

    private fun rank(key: String): Int = when {
        key[0].isDigit() -> 0
        key[0].code < 128 -> 1
        else -> 2
    }
}
