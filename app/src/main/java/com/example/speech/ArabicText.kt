package com.example.speech

/**
 * Arabic text handling for the live keyword watcher.
 *
 * Speech recognisers return the same word in several spellings (أ/ا/إ, ى/ي, ة/ه, with or
 * without diacritics or tatweel). Both the user's keyword and the recognised text go through
 * [normalize] before they are compared, so "فيزا" matches "فِيزَا" and "البنك" matches "بنك".
 */
object ArabicText {
    private val DIACRITICS = Regex("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]")

    fun normalize(raw: String): String {
        if (raw.isEmpty()) return ""
        val noDiacritics = DIACRITICS.replace(raw, "")
        val sb = StringBuilder(noDiacritics.length)
        for (ch in noDiacritics) {
            val mapped = when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                'ى' -> 'ي'
                'ة' -> 'ه'
                'ؤ' -> 'و'
                'ئ' -> 'ي'
                'ـ' -> continue
                '\u200f', '\u200e', '\u061c' -> continue
                else -> ch
            }
            if (mapped.isWhitespace()) {
                if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
            } else if (!mapped.isLetterOrDigit() && mapped != ' ' && mapped != '#') {
                // punctuation and symbols only separate words
                if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
            } else {
                sb.append(mapped.lowercaseChar())
            }
        }
        return sb.toString().trim()
    }

    /** True when [haystack] (already normalised) contains [needle] as whole words. */
    fun containsKeyword(normalizedHaystack: String, normalizedNeedle: String): Boolean {
        if (normalizedNeedle.isEmpty()) return false
        var from = 0
        while (true) {
            val at = normalizedHaystack.indexOf(normalizedNeedle, from)
            if (at < 0) return false
            val before = if (at == 0) ' ' else normalizedHaystack[at - 1]
            val afterIndex = at + normalizedNeedle.length
            val after = if (afterIndex >= normalizedHaystack.length) ' ' else normalizedHaystack[afterIndex]
            if (before == ' ' && after == ' ') return true
            from = at + 1
        }
    }
}
