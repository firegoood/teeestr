package ir.sectstream.core.model

/**
 * Whether a catalog entry is a multi-episode series or a single-unit movie.
 *
 * Derived from the canonical detail URL path, never from the title and never hard-coded.
 * The brief is explicit: "Derive CONTENT_TYPE from the canonical detail URL or normalized
 * model. Never hard-code series for a movie."
 */
public enum class ContentType(
    /** Value sent as the `type` parameter of the player request. */
    public val playerWireValue: String,
    /** Value used in catalog `type=` filters. */
    public val catalogWireValue: String,
) {
    SERIES(playerWireValue = "series", catalogWireValue = "series"),
    MOVIE(playerWireValue = "movie", catalogWireValue = "movies"),
    ;

    public companion object {
        private const val SERIES_SEGMENT = "series"
        private const val MOVIES_SEGMENT = "movies"

        /**
         * Derives the content type from a detail URL.
         *
         * Returns `null` when the URL is not a recognisable detail URL, so callers must handle
         * the unknown case explicitly instead of silently defaulting to SERIES.
         */
        public fun fromCanonicalUrl(url: String): ContentType? {
            val segments = UrlPolicy.pathOf(url)
                .split('/')
                .filter { it.isNotEmpty() }
            if (segments.size < 2) return null // archive root such as /series/ is not a detail URL
            return when (segments.first().lowercase()) {
                SERIES_SEGMENT -> SERIES
                MOVIES_SEGMENT -> MOVIE
                else -> null
            }
        }

        /** Parses a persisted wire value back into a content type. */
        public fun fromWire(value: String): ContentType? = when (value.lowercase()) {
            "series" -> SERIES
            "movie", "movies" -> MOVIE
            else -> null
        }
    }
}

/**
 * Audio/subtitle presentation of a playable unit.
 *
 * Values map to the labels the source actually renders on episode rows and download boxes.
 * See docs/SOURCE_CONTRACT.md section 4.4 for the observed label table.
 */
public enum class PlaybackMode(public val wire: String) {
    /** Subtitled, specific kind unspecified. Documented default fallback. */
    SUB("sub"),

    /** Soft (selectable) subtitles - «زیرنویس سافت‌ساب». */
    SOFTSUB("softsub"),

    /** Hard (burned-in) subtitles - «زیرنویس چسبیده». */
    HARDSUB("hardsub"),

    /** Persian dub - «دوبله». */
    DUB("dub"),
    ;

    public companion object {
        /** The documented fallback when no trusted signal is available. */
        public val DEFAULT: PlaybackMode = SUB

        public fun fromWire(value: String?): PlaybackMode? = when (value?.trim()?.lowercase()) {
            "sub" -> SUB
            "softsub", "soft-sub", "soft_sub" -> SOFTSUB
            "hardsub", "hard-sub", "hard_sub" -> HARDSUB
            "dub" -> DUB
            else -> null
        }
    }
}
