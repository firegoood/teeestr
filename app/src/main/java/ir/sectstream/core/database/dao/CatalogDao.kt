package ir.sectstream.core.database.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import ir.sectstream.core.database.entity.AnimeEntity
import ir.sectstream.core.database.entity.CatalogCacheStateEntity
import ir.sectstream.core.database.entity.CatalogRemoteKeyEntity
import ir.sectstream.core.database.entity.EpisodeEntity
import ir.sectstream.core.database.entity.FavoriteEntity
import ir.sectstream.core.database.entity.GenreEntity
import ir.sectstream.core.database.entity.ParserHealthEntity
import ir.sectstream.core.database.entity.ResolvedLinkEntity
import ir.sectstream.core.database.entity.SearchHistoryEntity
import ir.sectstream.core.database.entity.SeasonEntity
import ir.sectstream.core.database.entity.WatchProgressEntity
import kotlinx.coroutines.flow.Flow

@Dao
public interface AnimeDao {

    @Upsert
    public suspend fun upsertAll(items: List<AnimeEntity>)

    @Upsert
    public suspend fun upsert(item: AnimeEntity)

    @Query("SELECT * FROM anime WHERE anime_id = :animeId")
    public fun observe(animeId: String): Flow<AnimeEntity?>

    @Query("SELECT * FROM anime WHERE anime_id = :animeId")
    public suspend fun find(animeId: String): AnimeEntity?

    @Query("SELECT * FROM anime WHERE canonical_detail_url = :url")
    public suspend fun findByUrl(url: String): AnimeEntity?

    /**
     * Paged catalog read, ordered by the position recorded in the remote-key table so the
     * source's own ordering is preserved rather than being re-sorted locally.
     */
    @Query(
        """
        SELECT anime.* FROM anime
        INNER JOIN catalog_remote_key AS k ON k.anime_id = anime.anime_id
        WHERE k.filter_identity = :filterIdentity
        ORDER BY k.position ASC
        """,
    )
    public fun pagingSource(filterIdentity: String): PagingSource<Int, AnimeEntity>

    @Query(
        """
        SELECT * FROM anime
        WHERE normalized_title LIKE '%' || :normalizedQuery || '%'
        ORDER BY updated_at DESC
        LIMIT :limit
        """,
    )
    public fun observeLocalSearch(normalizedQuery: String, limit: Int): Flow<List<AnimeEntity>>

    @Query("UPDATE anime SET post_id = :postId, updated_at = :now WHERE anime_id = :animeId")
    public suspend fun updatePostId(animeId: String, postId: Long, now: Long)

    @Query("SELECT COUNT(*) FROM anime")
    public suspend fun count(): Int
}

@Dao
public interface GenreDao {
    @Upsert
    public suspend fun upsertAll(genres: List<GenreEntity>)

    @Query("SELECT * FROM genre WHERE anime_id = :animeId")
    public fun observeFor(animeId: String): Flow<List<GenreEntity>>

    @Query("DELETE FROM genre WHERE anime_id = :animeId")
    public suspend fun deleteFor(animeId: String)
}

@Dao
public interface SeasonDao {
    @Upsert
    public suspend fun upsertAll(seasons: List<SeasonEntity>)

    @Query("SELECT * FROM season WHERE anime_id = :animeId ORDER BY sort_order ASC")
    public fun observeFor(animeId: String): Flow<List<SeasonEntity>>

    @Query("SELECT * FROM season WHERE anime_id = :animeId ORDER BY sort_order ASC")
    public suspend fun findFor(animeId: String): List<SeasonEntity>

    @Query("DELETE FROM season WHERE anime_id = :animeId")
    public suspend fun deleteFor(animeId: String)
}

@Dao
public interface EpisodeDao {
    @Upsert
    public suspend fun upsertAll(episodes: List<EpisodeEntity>)

    @Query("SELECT * FROM episode WHERE anime_id = :animeId AND season_key = :seasonKey ORDER BY sort_order ASC")
    public fun observeFor(animeId: String, seasonKey: String): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episode WHERE anime_id = :animeId AND season_key = :seasonKey ORDER BY sort_order ASC")
    public suspend fun findFor(animeId: String, seasonKey: String): List<EpisodeEntity>

    @Query("SELECT * FROM episode WHERE episode_id = :episodeId")
    public suspend fun find(episodeId: String): EpisodeEntity?

    @Query("DELETE FROM episode WHERE anime_id = :animeId")
    public suspend fun deleteFor(animeId: String)
}

@Dao
public interface FavoriteDao {

    /**
     * Favorites join to [AnimeEntity] so a favorite always resolves to a real canonical detail
     * URL. It is structurally impossible for a numeric postId to be used as a detail URL here.
     */
    @Transaction
    @Query(
        """
        SELECT anime.* FROM anime
        INNER JOIN favorite ON favorite.anime_id = anime.anime_id
        ORDER BY favorite.created_at DESC
        """,
    )
    public fun observeFavoriteAnime(): Flow<List<AnimeEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorite WHERE anime_id = :animeId)")
    public fun observeIsFavorite(animeId: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    public suspend fun add(favorite: FavoriteEntity)

    @Query("DELETE FROM favorite WHERE anime_id = :animeId")
    public suspend fun remove(animeId: String)

    @Query("SELECT * FROM favorite WHERE notify_new_episodes = 1")
    public suspend fun findNotifyEnabled(): List<FavoriteEntity>

    @Query("UPDATE favorite SET notify_new_episodes = :enabled WHERE anime_id = :animeId")
    public suspend fun setNotify(animeId: String, enabled: Boolean)

    @Query("UPDATE favorite SET last_seen_episode_label = :label WHERE anime_id = :animeId")
    public suspend fun updateLastSeenEpisode(animeId: String, label: String?)
}

@Dao
public interface WatchProgressDao {

    @Upsert
    public suspend fun upsert(progress: WatchProgressEntity)

    @Query(
        """
        SELECT * FROM watch_progress
        WHERE source_id = :sourceId AND anime_id = :animeId AND season_key = :seasonKey
          AND episode_number = :episodeNumber AND mode = :mode
        """,
    )
    public suspend fun find(
        sourceId: String,
        animeId: String,
        seasonKey: String,
        episodeNumber: Int,
        mode: String,
    ): WatchProgressEntity?

    @Query("SELECT * FROM watch_progress WHERE anime_id = :animeId")
    public fun observeForAnime(animeId: String): Flow<List<WatchProgressEntity>>

    /** Continue Watching: most recent unfinished item per title. */
    @Query(
        """
        SELECT wp.* FROM watch_progress AS wp
        INNER JOIN (
            SELECT anime_id, MAX(last_watched_at) AS newest
            FROM watch_progress WHERE completed = 0 GROUP BY anime_id
        ) AS latest ON latest.anime_id = wp.anime_id AND latest.newest = wp.last_watched_at
        WHERE wp.completed = 0 AND wp.position_ms >= :minPositionMs
        ORDER BY wp.last_watched_at DESC
        LIMIT :limit
        """,
    )
    public fun observeContinueWatching(minPositionMs: Long, limit: Int): Flow<List<WatchProgressEntity>>

    @Query("SELECT * FROM watch_progress ORDER BY last_watched_at DESC LIMIT :limit OFFSET :offset")
    public fun observeHistory(limit: Int, offset: Int): Flow<List<WatchProgressEntity>>

    @Query("DELETE FROM watch_progress WHERE anime_id = :animeId")
    public suspend fun clearForAnime(animeId: String)

    @Query("DELETE FROM watch_progress")
    public suspend fun clearAll()
}

@Dao
public interface CatalogKeyDao {

    @Upsert
    public suspend fun upsertKeys(keys: List<CatalogRemoteKeyEntity>)

    @Query("SELECT * FROM catalog_remote_key WHERE filter_identity = :filterIdentity ORDER BY position DESC LIMIT 1")
    public suspend fun lastKey(filterIdentity: String): CatalogRemoteKeyEntity?

    @Query("SELECT MAX(position) FROM catalog_remote_key WHERE filter_identity = :filterIdentity")
    public suspend fun maxPosition(filterIdentity: String): Int?

    @Query("DELETE FROM catalog_remote_key WHERE filter_identity = :filterIdentity")
    public suspend fun clearKeys(filterIdentity: String)

    @Upsert
    public suspend fun upsertCacheState(state: CatalogCacheStateEntity)

    @Query("SELECT * FROM catalog_cache_state WHERE filter_identity = :filterIdentity")
    public suspend fun cacheState(filterIdentity: String): CatalogCacheStateEntity?

    @Query("SELECT * FROM catalog_cache_state WHERE filter_identity = :filterIdentity")
    public fun observeCacheState(filterIdentity: String): Flow<CatalogCacheStateEntity?>
}

@Dao
public interface SearchHistoryDao {
    @Upsert
    public suspend fun upsert(entry: SearchHistoryEntity)

    @Query("SELECT * FROM search_history ORDER BY searched_at DESC LIMIT :limit")
    public fun observeRecent(limit: Int): Flow<List<SearchHistoryEntity>>

    @Delete
    public suspend fun delete(entry: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    public suspend fun deleteByQuery(query: String)

    @Query("DELETE FROM search_history")
    public suspend fun clear()
}

@Dao
public interface ResolvedLinkDao {
    @Upsert
    public suspend fun upsertAll(links: List<ResolvedLinkEntity>)

    @Query("SELECT * FROM resolved_link WHERE episode_id = :episodeId")
    public suspend fun findFor(episodeId: String): List<ResolvedLinkEntity>

    @Query("DELETE FROM resolved_link WHERE episode_id = :episodeId")
    public suspend fun deleteFor(episodeId: String)

    /** Purges expired links so a stale URL is never handed to the player or downloader. */
    @Query("DELETE FROM resolved_link WHERE expires_at IS NOT NULL AND expires_at < :now")
    public suspend fun purgeExpired(now: Long)

    @Query("DELETE FROM resolved_link")
    public suspend fun clear()
}

@Dao
public interface ParserHealthDao {
    @Insert
    public suspend fun insert(health: ParserHealthEntity)

    @Query("SELECT * FROM parser_health ORDER BY recorded_at DESC LIMIT :limit")
    public fun observeRecent(limit: Int): Flow<List<ParserHealthEntity>>

    @Query("SELECT * FROM parser_health ORDER BY recorded_at DESC LIMIT :limit")
    public suspend fun recent(limit: Int): List<ParserHealthEntity>

    /** Keeps diagnostics bounded; health rows are observability, not archival data. */
    @Query("DELETE FROM parser_health WHERE recorded_at < :cutoff")
    public suspend fun purgeOlderThan(cutoff: Long)
}
