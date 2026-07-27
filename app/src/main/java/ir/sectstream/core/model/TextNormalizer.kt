package ir.sectstream.core.model

/**
 * Persian-aware text normalisation for search and identity.
 *
 * WHY THIS IS NOT TRIVIAL: Persian text on the web mixes Arabic and Persian codepoints for the
 * same visual letter. The Arabic YEH (ي U+064A) and PERSIAN YEH (ی U+06CC) look nearly identical
 * but are different characters, as are Arabic KAF (ك U+0643) and Persian KEHEH (ک U+06A9). The
 * live source contains both spellings - its own country filter lists «چين» (Arabic yeh) and
 * «چین» (Persian yeh) as two separate entries for China.
 *
 * Without unification, a user searching «چین» would never match a title stored as «چين».
 * Everything here is pure and unit-tested.
 */
public object TextNormalizer {

    // Arabic -> Persian letter unification.
    private const val ARABIC_YEH = '\u064A'
    private const val ARABIC_ALEF_MAKSURA = '\u0649'
    private const val PERSIAN_YEH = '\u06CC'
    private const val ARABIC_KAF = '\u0643'
    private const val PERSIAN_KEHEH = '\u06A9'
    private const val ARABIC_HEH_GOAL = '\u06C1'
    private const val ARABIC_HEH = '\u0647'

    /** Zero-width and directional marks that are invisible but break equality. */
    private val INVISIBLE = charArrayOf(
        '\u200B', // zero width space
        '\u200C', // ZWNJ - common inside Persian words
        '\u200D', // ZWJ
        '\u200E', // LRM
        '\u200F', // RLM
        '\u061C', // Arabic letter mark
        '\uFEFF', // BOM
    )

    /** Arabic and Persian combining diacritics, which are usually omitted when typing. */
    private val DIACRITICS = '\u064B'..'\u065F'
    private const val SUPERSCRIPT_ALEF = '\u0670'
    private const val TATWEEL = '\u0640'

    private val WHITESPACE = Regex("""\s+""")
    private val PUNCTUATION = Regex("""[\p{Punct}\u060C\u061B\u061F\u00AB\u00BB\u2018\u2019\u201C\u201D]""")

    /**
     * Normalises a title for search matching and duplicate detection.
     *
     * Steps: unify Arabic/Persian letters, fold Persian and Arabic-Indic digits to ASCII, strip
     * diacritics, tatweel and invisible marks, drop punctuation, collapse whitespace, lower-case.
     */
    public fun normalizeTitle(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val unified = unifyCharacters(raw)
        val withoutPunctuation = PUNCTUATION.replace(unified, " ")
        return WHITESPACE.replace(withoutPunctuation, " ").trim().lowercase()
    }

    /** Letter/digit unification without punctuation or whitespace changes. */
    public fun unifyCharacters(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch in INVISIBLE -> Unit
                ch in DIACRITICS -> Unit
                ch == SUPERSCRIPT_ALEF -> Unit
                ch == TATWEEL -> Unit
                ch == ARABIC_YEH || ch == ARABIC_ALEF_MAKSURA -> sb.append(PERSIAN_YEH)
                ch == ARABIC_KAF -> sb.append(PERSIAN_KEHEH)
                ch == ARABIC_HEH_GOAL -> sb.append(ARABIC_HEH)
                else -> sb.append(foldDigit(ch))
            }
        }
        return sb.toString()
    }

    /** Folds Persian (۰-۹) and Arabic-Indic (٠-٩) digits to ASCII. */
    public fun foldDigit(ch: Char): Char = when (ch) {
        in '\u06F0'..'\u06F9' -> ('0' + (ch - '\u06F0'))
        in '\u0660'..'\u0669' -> ('0' + (ch - '\u0660'))
        else -> ch
    }

    /** Folds every digit in a string. Used before parsing numbers out of Persian markup. */
    public fun foldDigits(text: String): String = buildString(text.length) {
        for (ch in text) append(foldDigit(ch))
    }

    /**
     * Extracts the first integer in a string after digit folding.
     * Returns null rather than 0 when nothing is present, so callers cannot mistake
     * "no episode number" for "episode 0".
     */
    public fun firstIntOrNull(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val folded = foldDigits(text)
        val match = Regex("""\d{1,9}""").find(folded) ?: return null
        return match.value.toIntOrNull()
    }

    /**
     * Wraps mixed-direction text so it renders correctly inside an RTL paragraph.
     *
     * Filenames, URLs and Latin titles embedded in Persian UI need isolation, otherwise trailing
     * punctuation and digits visually jump to the wrong side of the string.
     */
    public fun isolateBidi(text: String): String {
        if (text.isEmpty()) return text
        return "$FIRST_STRONG_ISOLATE$text$POP_DIRECTIONAL_ISOLATE"
    }

    private const val FIRST_STRONG_ISOLATE = '\u2068'
    private const val POP_DIRECTIONAL_ISOLATE = '\u2069'

    /** True when the string contains at least one RTL letter. */
    public fun containsRtl(text: String): Boolean = text.any { ch ->
        ch in '\u0590'..'\u08FF' || ch in '\uFB1D'..'\uFDFF' || ch in '\uFE70'..'\uFEFC'
    }
}
