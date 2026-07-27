package ir.sectstream.data.source.holysect

import ir.sectstream.core.model.PlaybackMode
import ir.sectstream.core.model.TextNormalizer
import ir.sectstream.core.model.UrlPolicy

/**
 * The fiddly, high-risk extraction rules, deliberately separated from Jsoup.
 *
 * These are the decisions that silently corrupt data when they are wrong - picking the largest
 * srcset candidate, refusing to invent a rating from a percentage, telling a genre taxonomy from
 * a category taxonomy, deriving a playback mode from a Persian label. Keeping them free of Jsoup
 * means they are executed by `tools/verify-logic-core.sh` rather than merely reviewed.
 *
 * [HolySectParser] holds the DOM traversal and delegates every judgement call here.
 */
public object HolySectExtractors {

    /**
     * Picks the highest-resolution candidate from a `srcset`.
     *
     * Splitting naively on `,` is WRONG and was caught by a test: a `data:` URI legitimately
     * contains commas (`data:image/gif;base64,R0lGOD...`), so comma splitting shreds it into
     * fragments and the base64 tail is then mistaken for a real image URL.
     *
     * This follows the HTML srcset parsing algorithm instead: a URL runs until whitespace, and
     * only a comma that terminates a candidate separates entries. Supports `w` and `x`
     * descriptors, rejects `data:` placeholders, and returns null when nothing is usable.
     */
    public fun bestSrcsetCandidate(srcset: String): String? {
        var bestUrl: String? = null
        var bestScore = -1.0
        for ((url, descriptor) in parseSrcsetCandidates(srcset)) {
            if (!isUsableImageUrl(url)) continue
            val score = when {
                descriptor.endsWith("w") -> descriptor.dropLast(1).toDoubleOrNull() ?: 0.0
                // Density descriptors rank against each other but never outrank a real width.
                descriptor.endsWith("x") -> descriptor.dropLast(1).toDoubleOrNull() ?: 0.0
                else -> 0.0
            }
            if (score > bestScore) {
                bestScore = score
                bestUrl = url
            }
        }
        return bestUrl
    }

    /**
     * Tokenises a `srcset` into (url, descriptor) pairs without breaking comma-bearing URLs.
     *
     * Algorithm, per the HTML specification:
     *  1. skip leading whitespace and commas,
     *  2. read the URL up to the next whitespace character,
     *  3. if the URL ends with commas, strip them - the candidate had no descriptor,
     *  4. otherwise read the descriptor up to the next comma.
     */
    internal fun parseSrcsetCandidates(srcset: String): List<Pair<String, String>> {
        val candidates = mutableListOf<Pair<String, String>>()
        var index = 0
        val length = srcset.length

        while (index < length) {
            while (index < length && (srcset[index].isWhitespace() || srcset[index] == ',')) index++
            if (index >= length) break

            val urlStart = index
            while (index < length && !srcset[index].isWhitespace()) index++
            var url = srcset.substring(urlStart, index)

            if (url.endsWith(",")) {
                // Candidate with no descriptor; the trailing commas are separators.
                candidates += url.trimEnd(',') to ""
                continue
            }

            while (index < length && srcset[index].isWhitespace()) index++
            val descriptorStart = index
            while (index < length && srcset[index] != ',') index++
            val descriptor = srcset.substring(descriptorStart, index).trim()
            if (index < length) index++ // consume the separating comma

            url = url.trim()
            if (url.isNotEmpty()) candidates += url to descriptor
        }
        return candidates
    }

    /** Rejects empty values and `data:` placeholder images. */
    public fun isUsableImageUrl(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.isNotEmpty() && !trimmed.startsWith("data:", ignoreCase = true)
    }

    /**
     * Extracts an out-of-ten score.
     *
     * CRITICAL: this must never derive a score from the site's approval percentage. The source
     * shows both "84%" and "9.9/10" and they are independent scales; converting one into the
     * other would be fabricating a rating, which the brief forbids.
     */
    public fun extractScoreOutOfTen(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        val folded = TextNormalizer.foldDigits(text)
        ParserContract.Patterns.SCORE_OUT_OF_TEN.find(folded)?.let { match ->
            return match.groupValues[1].toDoubleOrNull()?.takeIf { it in 0.0..MAX_SCORE }
        }
        return null
    }

    /** Extracts a bare score from an isolated rating element, e.g. `<span class="score">9.9</span>`. */
    public fun extractBareScore(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        val folded = TextNormalizer.foldDigits(text).trim()
        // A percentage must never be read as a score.
        if (folded.contains('%')) return null
        ParserContract.Patterns.BARE_SCORE.find(folded)?.let { match ->
            return match.groupValues[1].toDoubleOrNull()?.takeIf { it in 0.0..MAX_SCORE }
        }
        return null
    }

    /** Extracts the site approval percentage. A separate scale from the score. */
    public fun extractApprovalPercent(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val folded = TextNormalizer.foldDigits(text)
        return ParserContract.Patterns.PERCENT.find(folded)
            ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..MAX_PERCENT }
    }

    /**
     * Resolves a taxonomy link to a genre slug, accepting BOTH taxonomies the source uses.
     *
     * Series expose `/seriegenre/{slug}/`, movies expose `/genre/{slug}/`. Category
     * (`/movie_cats/`), country, release and language links are rejected: they are different
     * taxonomies and treating them as genres would pollute the model.
     */
    public fun genreSlugOf(href: String): String? {
        val segments = UrlPolicy.pathOf(href).trim('/').split('/').filter { it.isNotEmpty() }
        if (segments.size < 2) return null
        val taxonomy = segments[segments.size - 2].lowercase()
        if (taxonomy != GENRE_TAXONOMY && taxonomy != SERIES_GENRE_TAXONOMY) return null
        return segments.last().takeIf { it.isNotEmpty() }
    }

    /** True when the path is an archive root such as `/series/`, never a detail page. */
    public fun isArchiveRoot(url: String): Boolean =
        UrlPolicy.pathOf(url) in ParserContract.Paths.ARCHIVE_ROOTS

    /**
     * Derives the playback mode.
     *
     * Order: explicit `data-mode` attribute, then the trusted Persian labels the source renders,
     * then the documented default. Checked most-specific-first so «زیرنویس سافت‌ساب» is not
     * matched by the broader «زیرنویس» rule.
     */
    public fun deriveMode(text: String?, dataMode: String? = null): PlaybackMode {
        PlaybackMode.fromWire(dataMode)?.let { return it }
        if (text.isNullOrBlank()) return PlaybackMode.DEFAULT
        return when {
            text.contains(ParserContract.ModeLabels.SOFTSUB) ||
                text.contains(ParserContract.ModeLabels.SOFTSUB_ALT) -> PlaybackMode.SOFTSUB
            text.contains(ParserContract.ModeLabels.HARDSUB) -> PlaybackMode.HARDSUB
            text.contains(ParserContract.ModeLabels.DUB) -> PlaybackMode.DUB
            text.contains(ParserContract.ModeLabels.SUB) -> PlaybackMode.SUB
            else -> PlaybackMode.DEFAULT
        }
    }

    /** Season number from an explicit attribute, then a validated label, then an ordinal fallback. */
    public fun deriveSeasonNumber(dataSeason: String?, label: String?, ordinalFallback: Int): Int {
        dataSeason?.trim()?.toIntOrNull()?.takeIf { it >= 1 }?.let { return it }
        if (!label.isNullOrBlank()) {
            ParserContract.Patterns.SEASON_NUMBER.find(TextNormalizer.foldDigits(label))
                ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it >= 1 }
                ?.let { return it }
        }
        return ordinalFallback.coerceAtLeast(1)
    }

    /**
     * Episode number from an explicit attribute, then a validated label.
     *
     * Returns null rather than a guess: an episode row whose number cannot be established is
     * dropped, because inventing one would create a broken playback key.
     */
    public fun deriveEpisodeNumber(dataEpisode: String?, label: String?): Int? {
        dataEpisode?.trim()?.toIntOrNull()?.takeIf { it >= 1 }?.let { return it }
        if (label.isNullOrBlank()) return null
        val folded = TextNormalizer.foldDigits(label)
        ParserContract.Patterns.EPISODE_NUMBER.find(folded)?.groupValues?.get(1)?.toIntOrNull()
            ?.takeIf { it >= 1 }
            ?.let { return it }
        return null
    }

    /** True when a document or response body shows the source's sign-in gate. */
    public fun requiresAuthorization(body: String): Boolean =
        ParserContract.AuthGate.ALL.any { marker -> body.contains(marker) }

    private val WHITESPACE = Regex("""\s+""")
    private const val GENRE_TAXONOMY = "genre"
    private const val SERIES_GENRE_TAXONOMY = "seriegenre"
    private const val MAX_SCORE = 10.0
    private const val MAX_PERCENT = 100
}
