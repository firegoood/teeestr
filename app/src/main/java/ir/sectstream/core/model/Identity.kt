package ir.sectstream.core.model

/**
 * Stable, opaque identity for a catalog entry.
 *
 * Derived deterministically from the source id and the canonical detail URL **path**, so the
 * same title always yields the same id across refreshes, devices and app versions.
 *
 * This type is what travels through navigation. A raw URL never does, and a numeric `postId`
 * is never substituted for one - see docs/adr/0003-navigation.md.
 */
@JvmInline
public value class AnimeId(public val value: String) {
    init {
        require(value.isNotBlank()) { "AnimeId must not be blank" }
    }

    override fun toString(): String = value

    public companion object {
        /**
         * Derives an id from a canonical absolute detail URL.
         *
         * Uses the URL path only: query strings and fragments are volatile and must not affect
         * identity. The path is lower-cased and stripped of surrounding slashes, then prefixed
         * with the source id so two sources can never collide.
         */
        public fun from(sourceId: String, canonicalDetailUrl: String): AnimeId {
            val path = UrlPolicy.pathOf(canonicalDetailUrl)
                .trim('/')
                .lowercase()
            require(path.isNotEmpty()) { "cannot derive AnimeId from URL without a path: $canonicalDetailUrl" }
            return AnimeId("$sourceId:$path")
        }
    }
}

/**
 * Stable identity for a single playable unit.
 *
 * For a series this is a season/episode pair. For a movie the season key is
 * [SeasonKey.MOVIE] and the episode number is 1, so movies and episodes share one code path
 * without pretending a movie has seasons.
 */
@JvmInline
public value class EpisodeId(public val value: String) {
    init {
        require(value.isNotBlank()) { "EpisodeId must not be blank" }
    }

    override fun toString(): String = value

    public companion object {
        public fun from(
            animeId: AnimeId,
            seasonKey: String,
            episodeNumber: Int,
            mode: PlaybackMode,
        ): EpisodeId {
            require(seasonKey.isNotBlank()) { "seasonKey must not be blank" }
            require(episodeNumber >= 1) { "episodeNumber must be >= 1, was $episodeNumber" }
            return EpisodeId("${animeId.value}|$seasonKey|$episodeNumber|${mode.wire}")
        }
    }
}

public object SeasonKey {
    /** Season key used for the single synthetic playback unit of a movie. */
    public const val MOVIE: String = "movie"

    public fun forSeason(seasonNumber: Int): String {
        require(seasonNumber >= 1) { "seasonNumber must be >= 1, was $seasonNumber" }
        return "s$seasonNumber"
    }
}

/**
 * Composite key for watch progress.
 *
 * The brief requires progress to be independent per episode and forbids an empty global key
 * during offline playback, so every component is validated as non-blank here rather than
 * being allowed to default to "".
 */
public data class WatchKey(
    val sourceId: String,
    val animeId: AnimeId,
    val seasonKey: String,
    val episodeNumber: Int,
    val mode: PlaybackMode,
) {
    init {
        require(sourceId.isNotBlank()) { "sourceId must not be blank" }
        require(seasonKey.isNotBlank()) { "seasonKey must not be blank" }
        require(episodeNumber >= 1) { "episodeNumber must be >= 1, was $episodeNumber" }
    }

    /** Stable string rendering, used as a Room primary key component and for logging (safe: no URLs). */
    public fun asString(): String = "$sourceId|${animeId.value}|$seasonKey|$episodeNumber|${mode.wire}"
}
