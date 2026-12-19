import Foundation

/// Folding for on-device search: case-, accent- and script-insensitive, so "syntagma",
/// "Σύνταγμα", "ΣΥΝΤΑΓΜΑ" and "sintagma" all match.
enum GreekText {
    /// Greek → Latin (ELOT 743-ish, simplified for matching).
    private static let map: [Character: String] = [
        "α": "a", "β": "v", "γ": "g", "δ": "d", "ε": "e", "ζ": "z", "η": "i", "θ": "th",
        "ι": "i", "κ": "k", "λ": "l", "μ": "m", "ν": "n", "ξ": "x", "ο": "o", "π": "p",
        "ρ": "r", "σ": "s", "ς": "s", "τ": "t", "υ": "y", "φ": "f", "χ": "ch", "ψ": "ps", "ω": "o",
    ]

    /// Lowercased, accents stripped, Greek transliterated, punctuation collapsed.
    static func fold(_ s: String) -> String {
        let base = s.folding(options: [.diacriticInsensitive, .caseInsensitive, .widthInsensitive], locale: Locale(identifier: "el"))
            .lowercased()
        var out = ""
        out.reserveCapacity(base.count)
        for ch in base {
            if let latin = map[ch] { out += latin }
            else if ch.isLetter || ch.isNumber { out.append(ch) }
            else { out.append(" ") }
        }
        return normalizeLatin(out).split(separator: " ").joined(separator: " ")
    }

    /// Collapses common Greeklish spelling variants so either spelling matches.
    private static func normalizeLatin(_ s: String) -> String {
        s.replacingOccurrences(of: "ch", with: "h")
            .replacingOccurrences(of: "y", with: "i")
            .replacingOccurrences(of: "ou", with: "u")
            .replacingOccurrences(of: "ei", with: "i")
            .replacingOccurrences(of: "oi", with: "i")
            .replacingOccurrences(of: "ai", with: "e")
            .replacingOccurrences(of: "mp", with: "b")
            .replacingOccurrences(of: "nt", with: "d")
            .replacingOccurrences(of: "gk", with: "g")
            .replacingOccurrences(of: "kk", with: "k")
            .replacingOccurrences(of: "ss", with: "s")
            .replacingOccurrences(of: "ll", with: "l")
            .replacingOccurrences(of: "w", with: "o")
    }

    /// Match score: 0 = no match, higher is better (prefix of the name beats a substring).
    static func score(query: String, in haystack: String) -> Int {
        guard !query.isEmpty else { return 0 }
        if haystack == query { return 100 }
        if haystack.hasPrefix(query) { return 80 }
        if haystack.contains(" " + query) { return 60 }
        if haystack.contains(query) { return 30 }
        // Every query word appears somewhere.
        let words = query.split(separator: " ")
        if words.count > 1, words.allSatisfy({ haystack.contains($0) }) { return 20 }
        return 0
    }
}
