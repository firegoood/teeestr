package ir.sectstream.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entities. Room is the persistent source of truth for catalog metadata, favorites, watch
 * history and - critically - the download queue, progress and segment state.
 *
 * Design notes that are load-bearing:
 *  - Every URI column stores a **content URI or absolute http(s) URL string**, never a
 *    filesystem path (ADR 0001).
 *  - Nullable columns stay nullable. Missing source data is never defaulted to a fabricated
 *    value; the UI renders «نامشخص».
 *  - Indexes are declared deliberately for the queries the app actually issues.
 */

@Entity(
    tableName = "anime",
    indices = [
        Index(value = ["canonical_detail_url"], unique = true),
        Index(value = ["normalized_title"]),
        Index(value = ["content_type"]),
        Index(value = ["updated_at"]),
    ],
)
public data class AnimeEntity(
    @PrimaryKey
    @ColumnInfo(name = "anime_id")
    val animeId: String,

    @ColumnInfo(name = "source_id")
    val sourceId: String,

    /** Absolute canonical detail URL. Favorites resolve through this - never through a postId. */
    @ColumnInfo(name = "canonical_detail_url")
    val canonicalDetailUrl: String,

    /** Numeric WordPress post id, null until a detail page has been parsed. */
    @ColumnInfo(name = "post_id")
    val postId: Long?,

    /** "series" or "movie", derived from the URL path. */
    @ColumnInfo(name = "content_type")
    val contentType: String,

    @ColumnInfo(name = "title")
    val title: String,

    /** Search-normalised title (Persian/Arabic characters unified, digits folded, case folded). */
    @ColumnInfo(name = "normalized_title")
    val normalizedTitle: String,

    @ColumnInfo(name = "poster_url")
    val posterUrl: String?,

    @ColumnInfo(name = "synopsis")
    val synopsis: String?,

    /** 0..10 score when the source published one. Never derived from the approval percentage. */
    @ColumnInfo(name = "rating")
    val rating: Double?,

    /** 0..100 site approval percentage. A separate scale from [rating]; never conflated. */
    @ColumnInfo(name = "approval_percent")
    val approvalPercent: Int?,

    @ColumnInfo(name = "latest_episode_label")
    val latestEpisodeLabel: String?,

    @ColumnInfo(name = "has_dub")
    val hasDub: Boolean?,

    @ColumnInfo(name = "has_sub")
    val hasSub: Boolean?,

    @ColumnInfo(name = "fetched_at")
    val fetchedAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,

    /** True once a full detail parse has populated seasons/episodes. */
    @ColumnInfo(name = "details_loaded")
    val detailsLoaded: Boolean = false,
)

@Entity(
    tableName = "genre",
    primaryKeys = ["anime_id", "slug"],
    foreignKeys = [
        ForeignKey(
            entity = AnimeEntity::class,
            parentColumns = ["anime_id"],
            childColumns = ["anime_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["slug"])],
)
public data class GenreEntity(
    @ColumnInfo(name = "anime_id") val animeId: String,
    /** Taxonomy slug. Both /genre/ and /seriegenre/ normalise into this one table. */
    @ColumnInfo(name = "slug") val slug: String,
    @ColumnInfo(name = "label") val label: String,
)

@Entity(
    tableName = "season",
    primaryKeys = ["anime_id", "season_key"],
    foreignKeys = [
        ForeignKey(
            entity = AnimeEntity::class,
            parentColumns = ["anime_id"],
            childColumns = ["anime_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["anime_id", "sort_order"])],
)
public data class SeasonEntity(
    @ColumnInfo(name = "anime_id") val animeId: String,
    /** Stable key: "s1", "s2", ... or "movie" for the synthetic movie unit. */
    @ColumnInfo(name = "season_key") val seasonKey: String,
    @ColumnInfo(name = "season_number") val seasonNumber: Int,
    @ColumnInfo(name = "label") val label: String,
    @ColumnInfo(name = "mode") val mode: String,
    @ColumnInfo(name = "episode_count") val episodeCount: Int,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

@Entity(
    tableName = "episode",
    foreignKeys = [
        ForeignKey(
            entity = AnimeEntity::class,
            parentColumns = ["anime_id"],
            childColumns = ["anime_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["anime_id", "season_key", "episode_number"], unique = true),
        Index(value = ["anime_id", "season_key"]),
    ],
)
public data class EpisodeEntity(
    @PrimaryKey
    @ColumnInfo(name = "episode_id") val episodeId: String,
    @ColumnInfo(name = "anime_id") val animeId: String,
    @ColumnInfo(name = "season_key") val seasonKey: String,
    @ColumnInfo(name = "episode_number") val episodeNumber: Int,
    @ColumnInfo(name = "mode") val mode: String,
    @ColumnInfo(name = "title") val title: String?,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
)

@Entity(
    tableName = "favorite",
    foreignKeys = [
        ForeignKey(
            entity = AnimeEntity::class,
            parentColumns = ["anime_id"],
            childColumns = ["anime_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["created_at"])],
)
public data class FavoriteEntity(
    @PrimaryKey
    @ColumnInfo(name = "anime_id") val animeId: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Opt-in per-title new-episode notifications (F-09). */
    @ColumnInfo(name = "notify_new_episodes") val notifyNewEpisodes: Boolean = false,
    /** Latest episode label seen by the notification worker, for change detection. */
    @ColumnInfo(name = "last_seen_episode_label") val lastSeenEpisodeLabel: String? = null,
)

/**
 * Watch progress, keyed by the full composite so every episode - and every mode of that episode -
 * resumes independently. Offline playback uses the same key; there is no global fallback key.
 */
@Entity(
    tableName = "watch_progress",
    primaryKeys = ["source_id", "anime_id", "season_key", "episode_number", "mode"],
    indices = [
        Index(value = ["last_watched_at"]),
        Index(value = ["anime_id"]),
        Index(value = ["completed", "last_watched_at"]),
    ],
)
public data class WatchProgressEntity(
    @ColumnInfo(name = "source_id") val sourceId: String,
    @ColumnInfo(name = "anime_id") val animeId: String,
    @ColumnInfo(name = "season_key") val seasonKey: String,
    @ColumnInfo(name = "episode_number") val episodeNumber: Int,
    @ColumnInfo(name = "mode") val mode: String,
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "completed") val completed: Boolean,
    @ColumnInfo(name = "last_watched_at") val lastWatchedAt: Long,
)

/**
 * The download queue. This table - not a singleton map, not Compose state - is the source of
 * truth, which is what makes recovery after process death, reboot and app update possible.
 */
@Entity(
    tableName = "download",
    indices = [
        // Prevents duplicate enqueue of the same rendition; the UI offers Keep or Replace.
        Index(value = ["episode_id", "quality_label"], unique = true),
        Index(value = ["status", "priority", "created_at"]),
        Index(value = ["batch_id"]),
        Index(value = ["anime_id"]),
        Index(value = ["status"]),
    ],
)
public data class DownloadEntity(
    @PrimaryKey
    @ColumnInfo(name = "download_id") val downloadId: String,

    @ColumnInfo(name = "batch_id") val batchId: String?,
    @ColumnInfo(name = "episode_id") val episodeId: String,
    @ColumnInfo(name = "anime_id") val animeId: String,

    // --- metadata captured AT ENQUEUE TIME -----------------------------------
    // Persisted here so the Downloads screen renders posters and titles from local data and
    // never issues a network search per row (the N+1 the brief prohibits).
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "poster_url") val posterUrl: String?,
    @ColumnInfo(name = "season_key") val seasonKey: String,
    @ColumnInfo(name = "episode_number") val episodeNumber: Int,
    @ColumnInfo(name = "mode") val mode: String,
    @ColumnInfo(name = "content_type") val contentType: String,

    // --- rendition -----------------------------------------------------------
    @ColumnInfo(name = "quality_label") val qualityLabel: String,
    @ColumnInfo(name = "mime_type") val mimeType: String?,

    /** Temporary, possibly signed URL. Never logged, never shown, never auto-copied. */
    @ColumnInfo(name = "source_url") val sourceUrl: String?,
    @ColumnInfo(name = "source_url_fetched_at") val sourceUrlFetchedAt: Long?,

    // --- destinations (content URIs, never filesystem paths) -----------------
    @ColumnInfo(name = "destination_uri") val destinationUri: String?,
    @ColumnInfo(name = "temporary_uri") val temporaryUri: String?,

    // --- state ---------------------------------------------------------------
    @ColumnInfo(name = "status") val status: String,
    /** Non-null while an executor owns this row. Enables single-owner compare-and-set claiming. */
    @ColumnInfo(name = "owner_token") val ownerToken: String?,

    @ColumnInfo(name = "downloaded_bytes") val downloadedBytes: Long,
    @ColumnInfo(name = "total_bytes") val totalBytes: Long?,
    @ColumnInfo(name = "speed_bytes_per_second") val speedBytesPerSecond: Long,
    @ColumnInfo(name = "eta_seconds") val etaSeconds: Long?,

    @ColumnInfo(name = "etag") val etag: String?,
    @ColumnInfo(name = "last_modified") val lastModified: String?,
    @ColumnInfo(name = "checksum") val checksum: String?,

    @ColumnInfo(name = "segment_count") val segmentCount: Int,
    @ColumnInfo(name = "supports_range") val supportsRange: Boolean,

    @ColumnInfo(name = "retry_count") val retryCount: Int,
    @ColumnInfo(name = "link_refresh_count") val linkRefreshCount: Int,
    /** Safe, non-sensitive error category. Never contains a URL. */
    @ColumnInfo(name = "safe_error_code") val safeErrorCode: String?,
    @ColumnInfo(name = "safe_error_message") val safeErrorMessage: String?,

    @ColumnInfo(name = "priority") val priority: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "completed_at") val completedAt: Long?,
)

@Entity(
    tableName = "download_segment",
    primaryKeys = ["download_id", "segment_index"],
    foreignKeys = [
        ForeignKey(
            entity = DownloadEntity::class,
            parentColumns = ["download_id"],
            childColumns = ["download_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["download_id", "status"])],
)
public data class DownloadSegmentEntity(
    @ColumnInfo(name = "download_id") val downloadId: String,
    @ColumnInfo(name = "segment_index") val segmentIndex: Int,
    @ColumnInfo(name = "start_byte") val startByte: Long,
    @ColumnInfo(name = "end_byte") val endByte: Long,
    @ColumnInfo(name = "downloaded_bytes") val downloadedBytes: Long,
    /** Validator observed when this segment started, so a mid-transfer change is detectable. */
    @ColumnInfo(name = "validator_snapshot") val validatorSnapshot: String?,
    @ColumnInfo(name = "status") val status: String,
)

@Entity(
    tableName = "download_batch",
    indices = [Index(value = ["created_at"])],
)
public data class DownloadBatchEntity(
    @PrimaryKey
    @ColumnInfo(name = "batch_id") val batchId: String,
    @ColumnInfo(name = "anime_id") val animeId: String,
    @ColumnInfo(name = "season_key") val seasonKey: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "requested_count") val requestedCount: Int,
    @ColumnInfo(name = "skipped_count") val skippedCount: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Paging 3 remote keys plus cache-freshness metadata for stale-while-revalidate. */
@Entity(
    tableName = "catalog_remote_key",
    primaryKeys = ["filter_identity", "anime_id"],
    indices = [Index(value = ["filter_identity", "position"])],
)
public data class CatalogRemoteKeyEntity(
    /** Stable hash of the full filter set; distinct filters keep distinct pagination. */
    @ColumnInfo(name = "filter_identity") val filterIdentity: String,
    @ColumnInfo(name = "anime_id") val animeId: String,
    @ColumnInfo(name = "position") val position: Int,
    @ColumnInfo(name = "prev_page") val prevPage: Int?,
    @ColumnInfo(name = "next_page") val nextPage: Int?,
)

@Entity(tableName = "catalog_cache_state")
public data class CatalogCacheStateEntity(
    @PrimaryKey
    @ColumnInfo(name = "filter_identity") val filterIdentity: String,
    @ColumnInfo(name = "last_successful_refresh_at") val lastSuccessfulRefreshAt: Long?,
    @ColumnInfo(name = "last_attempt_at") val lastAttemptAt: Long?,
    /** Safe error category from the last failed refresh; drives the stale banner. */
    @ColumnInfo(name = "last_error_code") val lastErrorCode: String?,
    @ColumnInfo(name = "etag") val etag: String?,
    @ColumnInfo(name = "last_modified") val lastModified: String?,
)

@Entity(
    tableName = "search_history",
    indices = [Index(value = ["searched_at"])],
)
public data class SearchHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "query") val query: String,
    @ColumnInfo(name = "searched_at") val searchedAt: Long,
    @ColumnInfo(name = "result_count") val resultCount: Int,
)

/** Cached resolved renditions, with explicit expiry metadata. Never a fixed six-hour assumption. */
@Entity(
    tableName = "resolved_link",
    primaryKeys = ["episode_id", "quality_label"],
    indices = [Index(value = ["fetched_at"])],
)
public data class ResolvedLinkEntity(
    @ColumnInfo(name = "episode_id") val episodeId: String,
    @ColumnInfo(name = "quality_label") val qualityLabel: String,
    @ColumnInfo(name = "url") val url: String,
    @ColumnInfo(name = "mime_type") val mimeType: String?,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long?,
    @ColumnInfo(name = "is_default") val isDefault: Boolean,
    @ColumnInfo(name = "height_px") val heightPx: Int?,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
    /** Server-declared or policy-derived expiry. Null means "unknown, revalidate on use". */
    @ColumnInfo(name = "expires_at") val expiresAt: Long?,
)

/** Structured parser health. Contains no URLs, no query strings and no tokens. */
@Entity(
    tableName = "parser_health",
    indices = [Index(value = ["recorded_at"])],
)
public data class ParserHealthEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "parser_version") val parserVersion: Int,
    @ColumnInfo(name = "document_kind") val documentKind: String,
    @ColumnInfo(name = "selector_failures") val selectorFailures: String,
    @ColumnInfo(name = "missing_fields") val missingFields: String,
    @ColumnInfo(name = "item_count") val itemCount: Int,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "recorded_at") val recordedAt: Long,
)
