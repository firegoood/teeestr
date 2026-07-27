package ir.sectstream.data.source.holysect

/**
 * The single, versioned home for every CSS selector and markup assumption about the source.
 *
 * The brief requires: "Centralize selectors in a versioned ParserContract. Do not duplicate
 * selector strings across repositories and screens." Nothing outside this file may contain a
 * selector string for this source.
 *
 * When the source's markup changes, [VERSION] is incremented and the fixtures are refreshed, so
 * parser-health telemetry can attribute failures to a specific contract revision.
 *
 * Evidence levels for each entry are recorded in docs/SOURCE_CONTRACT.md.
 */
public object ParserContract {

    /** Increment whenever a selector or extraction rule changes. Recorded in parser health. */
    public const val VERSION: Int = 1

    // ---------------------------------------------------------------------
    // Catalog & search cards
    // ---------------------------------------------------------------------
    public object Card {
        /** Candidate anchors for catalog and search results. */
        public const val CANDIDATES: String = "a[href*=/series/], a[href*=/movies/]"

        /** Title fallback order. */
        public val TITLE_SELECTORS: List<String> = listOf("h2", "h3", "h4", ".title", ".name")

        /** Poster attribute fallback order. `src` is last: it is often a placeholder. */
        public val POSTER_ATTRIBUTES: List<String> = listOf("data-src", "data-lazy-src", "data-original")

        public const val POSTER_SRCSET_ATTRIBUTE: String = "srcset"
        public const val POSTER_SRC_ATTRIBUTE: String = "src"
        public const val IMAGE_SELECTOR: String = "img"

        /** Latest-episode / status fallback order. */
        public val STATUS_SELECTORS: List<String> = listOf(".ep-num", ".badge", ".status")

        /** Observed on real cards: a completion percentage and dub/sub chips. */
        public val PERCENT_SELECTORS: List<String> = listOf(".percent", ".pcnt", ".rating-percent")
        public val SCORE_SELECTORS: List<String> = listOf(".imdb-rate", ".rating", ".score", ".mal-rate")
    }

    // ---------------------------------------------------------------------
    // Detail page
    // ---------------------------------------------------------------------
    public object Detail {
        public val TITLE_SELECTORS: List<String> = listOf("h1", ".entry-title")
        public const val OG_TITLE: String = "meta[property=og:title]"

        public val POSTER_SELECTORS: List<String> = listOf(
            "img.attachment-post_cover",
            "img.wp-post-image",
        )
        public const val OG_IMAGE: String = "meta[property=og:image]"

        public val SYNOPSIS_SELECTORS: List<String> = listOf(
            "p.post-excerpt",
            ".wae-excerpt-content p",
            ".entry-content > p",
        )
        public const val META_DESCRIPTION: String = "meta[name=description]"

        /**
         * Genre links.
         *
         * IMPORTANT: the source splits this taxonomy by content type -
         * series use `/seriegenre/`, movies use `/genre/`. Matching only `/genre/` silently
         * loses every series genre. See docs/SOURCE_CONTRACT.md section 4.1.
         */
        public const val GENRE_LINKS: String = "a[href*=/genre/], a[href*=/seriegenre/]"

        /** Distinct taxonomies that must NOT be treated as genres. */
        public const val CATEGORY_LINKS: String = "a[href*=/movie_cats/]"
        public const val COUNTRY_LINKS: String = "a[href*=/country/]"
        public const val RELEASE_LINKS: String = "a[href*=/release/]"

        public val RATING_SELECTORS: List<String> = listOf(".imdb-rate", ".rating", ".score")

        /** postId fallback order. */
        public const val SHORTLINK: String = "link[rel=shortlink]"
        public const val DATA_POST_ATTRIBUTE: String = "data-post"
        public const val DATA_POST_SELECTOR: String = "[data-post]"

        /** Season / episode markup. */
        public const val SEASON_BLOCK: String = "details.season"
        public const val SEASON_SUMMARY: String = "summary.season__summary"
        public const val EPISODE_ROW: String = ".ep-row"

        public const val DATA_SEASON_ATTRIBUTE: String = "data-season"
        public const val DATA_EPISODE_ATTRIBUTE: String = "data-episode"
        public const val DATA_MODE_ATTRIBUTE: String = "data-mode"

        /** Movie download box, used when no season markup exists. */
        public val MOVIE_DOWNLOAD_BOX: List<String> = listOf(".download-box", ".dl-box", "#download")
    }

    // ---------------------------------------------------------------------
    // Regular expressions - all bounded to prevent catastrophic backtracking
    // ---------------------------------------------------------------------
    public object Patterns {
        /** `postid-12345` on the body element. Bounded digit count. */
        public val BODY_POST_ID: Regex = Regex("""\bpostid-(\d{1,12})\b""")

        /** `?p=12345` inside a shortlink. */
        public val SHORTLINK_POST_ID: Regex = Regex("""[?&]p=(\d{1,12})\b""")

        /** Season number from a label such as «فصل 2» or "Season 2". */
        public val SEASON_NUMBER: Regex = Regex("""(?:فصل|season)\s*(\d{1,3})""", RegexOption.IGNORE_CASE)

        /** Episode number from a label such as «قسمت 151». */
        public val EPISODE_NUMBER: Regex = Regex("""(?:قسمت|episode|ep)\s*[.:]?\s*(\d{1,5})""", RegexOption.IGNORE_CASE)

        /** A score in `x/10` form. */
        public val SCORE_OUT_OF_TEN: Regex = Regex("""(\d{1,2}(?:\.\d{1,2})?)\s*/\s*10""")

        /** A bare score, e.g. "9.9". */
        public val BARE_SCORE: Regex = Regex("""^\s*(\d{1,2}(?:\.\d{1,2})?)\s*$""")

        /** A percentage, e.g. "84%". */
        public val PERCENT: Regex = Regex("""(\d{1,3})\s*%""")
    }

    // ---------------------------------------------------------------------
    // Mode labels observed on the live source
    // ---------------------------------------------------------------------
    public object ModeLabels {
        public const val SOFTSUB: String = "سافت‌ساب"
        public const val SOFTSUB_ALT: String = "سافت ساب"
        public const val HARDSUB: String = "چسبیده"
        public const val DUB: String = "دوبله"
        public const val SUB: String = "زیرنویس"
    }

    // ---------------------------------------------------------------------
    // Authorization gate markers (CAPTURED verbatim from the live source)
    // ---------------------------------------------------------------------
    public object AuthGate {
        public const val PLAYER_BLOCKED: String = "لینک پخش یافت نشد یا دسترسی مسدود است"
        public const val LOGIN_REQUIRED: String = "برای دانلود/پخش باید ثبت‌نام کنید یا وارد شوید"
        public const val SIGN_IN_PATH: String = "/sign-in"

        public val ALL: List<String> = listOf(PLAYER_BLOCKED, LOGIN_REQUIRED, SIGN_IN_PATH)
    }

    // ---------------------------------------------------------------------
    // Path segments
    // ---------------------------------------------------------------------
    public object Paths {
        public const val SERIES: String = "series"
        public const val MOVIES: String = "movies"
        public const val PLAYER: String = "player.php"
        public const val REST_TYPES: String = "/wp-json/wp/v2/types"

        /** Archive roots that must never be treated as detail URLs. */
        public val ARCHIVE_ROOTS: Set<String> = setOf("/series/", "/movies/", "/series", "/movies")
    }
}
