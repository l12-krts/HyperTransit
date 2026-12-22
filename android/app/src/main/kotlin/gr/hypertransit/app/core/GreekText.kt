package gr.hypertransit.app.core

import java.text.Normalizer
import java.util.Locale

/**
 * Folding for on-device search: case-, accent- and script-insensitive, so "syntagma", "Σύνταγμα",
 * "ΣΥΝΤΑΓΜΑ" and "sintagma" all match. Port of ios Core/GreekText.swift.
 */
object GreekText {
    /** Greek → Latin (ELOT 743-ish, simplified for matching). */
    private val latin = mapOf(
        'α' to "a", 'β' to "v", 'γ' to "g", 'δ' to "d", 'ε' to "e", 'ζ' to "z", 'η' to "i", 'θ' to "th",
        'ι' to "i", 'κ' to "k", 'λ' to "l", 'μ' to "m", 'ν' to "n", 'ξ' to "x", 'ο' to "o", 'π' to "p",
        'ρ' to "r", 'σ' to "s", 'ς' to "s", 'τ' to "t", 'υ' to "y", 'φ' to "f", 'χ' to "ch", 'ψ' to "ps", 'ω' to "o",
    )

    private val marks = Regex("\\p{Mn}+")
    private val spaces = Regex(" +")

    /** Common Greeklish spelling variants, collapsed in this order so either spelling matches. */
    private val variants = listOf(
        "ch" to "h", "y" to "i", "ou" to "u", "ei" to "i", "oi" to "i", "ai" to "e", "mp" to "b",
        "nt" to "d", "gk" to "g", "kk" to "k", "ss" to "s", "ll" to "l", "w" to "o",
    )

    /** Lowercased, accents stripped, Greek transliterated, punctuation collapsed. */
    fun fold(s: String): String {
        val base = Normalizer.normalize(s, Normalizer.Form.NFKD).replace(marks, "").lowercase(Locale.ROOT)
        val out = StringBuilder(base.length)
        for (ch in base) {
            val l = latin[ch]
            when {
                l != null -> out.append(l)
                ch.isLetterOrDigit() -> out.append(ch)
                else -> out.append(' ')
            }
        }
        return variants.fold(out.toString()) { acc, (from, to) -> acc.replace(from, to) }.replace(spaces, " ").trim()
    }

    /** Match score: 0 = no match, higher is better (prefix of the name beats a substring). */
    fun score(query: String, haystack: String): Int {
        if (query.isEmpty()) return 0
        if (haystack == query) return 100
        if (haystack.startsWith(query)) return 80
        if (haystack.contains(" $query")) return 60
        if (haystack.contains(query)) return 30
        // Every query word appears somewhere.
        val words = query.split(" ")
        return if (words.size > 1 && words.all { it in haystack }) 20 else 0
    }
}

/** "2" before "10", "Α1" before "Α10": numbers inside labels compare by value, like Finder names. */
object NaturalOrder : Comparator<String> {
    private val chunks = Regex("\\d+|\\D+")

    override fun compare(a: String, b: String): Int {
        val x = chunks.findAll(a).map { it.value }.toList()
        val y = chunks.findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val bothNumbers = x[i][0].isDigit() && y[i][0].isDigit()
            val c = if (bothNumbers) {
                val n = x[i].trimStart('0')
                val m = y[i].trimStart('0')
                if (n.length != m.length) n.length - m.length else n.compareTo(m)
            } else {
                x[i].compareTo(y[i], ignoreCase = true)
            }
            if (c != 0) return c
        }
        return if (x.size != y.size) x.size - y.size else a.compareTo(b)
    }
}
